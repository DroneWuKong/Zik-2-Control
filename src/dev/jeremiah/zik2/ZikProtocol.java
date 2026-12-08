package dev.jeremiah.zik2;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import org.w3c.dom.Element;
import org.w3c.dom.NamedNodeMap;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;
import org.xml.sax.helpers.DefaultHandler;

/**
 * One command at a time over an already-connected Zik 2 RFCOMM socket. Close the underlying socket
 * from another thread to cancel a pending operation.
 */
public final class ZikProtocol {
  private static final int OPEN = 0x00;
  private static final int ACK = 0x02;
  private static final int DATA = 0x80;
  private static final int HEADER_SIZE = 3;
  private static final int XML_HEADER_SIZE = 4;

  /** The peer delivered a complete matching answer and explicitly rejected the command. */
  static final class Rejected extends IOException {
    Rejected(String detail) {
      super(detail);
    }
  }

  private final DataInputStream input;
  private final OutputStream output;
  private final XmlFragments xmlFragments = new XmlFragments();
  private boolean opened;

  public ZikProtocol(InputStream input, OutputStream output) {
    this.input = new DataInputStream(input);
    this.output = output;
  }

  public synchronized void open() throws IOException {
    if (opened) return;
    writeFrame(OPEN, new byte[0]);
    while (true) {
      Frame frame = readFrame();
      if (frame.type == ACK && frame.payload.length == 0) {
        opened = true;
        return;
      }
      if (frame.type != DATA) throw new IOException("Unexpected Zik session reply");
      // A multipart notification can straddle the session acknowledgement.
      xmlFragments.add(frame.payload);
    }
  }

  /** Returns the attributes of a named element from the matching GET answer. */
  public synchronized Map<String, String> get(String endpoint, String xmlTag) throws IOException {
    Element answer = request(endpoint, "get", null);
    NodeList elements = answer.getElementsByTagName(xmlTag);
    Element element = xmlTag.equals(answer.getTagName()) ? answer : (Element) elements.item(0);
    if (element == null)
      throw new IOException("Zik reply is missing " + xmlTag + " for " + endpoint);

    Map<String, String> values = new LinkedHashMap<>();
    NamedNodeMap attributes = element.getAttributes();
    for (int i = 0; i < attributes.getLength(); i++) {
      Node attribute = attributes.item(i);
      values.put(attribute.getNodeName(), attribute.getNodeValue());
    }
    return Collections.unmodifiableMap(values);
  }

  /** Sends an already-formatted Zik argument and waits for the matching SET answer. */
  public synchronized void set(String endpoint, String argument) throws IOException {
    if (argument == null) throw new IllegalArgumentException("Missing Zik argument");
    request(endpoint, "set", argument);
  }

  /** Zik actions use a distinct path and carry no ?arg field. */
  public synchronized void action(String endpoint) throws IOException {
    if (endpoint == null || !(endpoint.endsWith("/enable") || endpoint.endsWith("/disable"))) {
      throw new IllegalArgumentException("Expected a Zik enable or disable action");
    }
    request(endpoint, endpoint.substring(endpoint.lastIndexOf('/') + 1), null);
  }

  private Element request(String endpoint, String method, String argument) throws IOException {
    if (!opened) throw new IOException("Zik session is not open");
    if (endpoint == null || !endpoint.startsWith("/api/") || endpoint.indexOf('?') >= 0) {
      throw new IllegalArgumentException("Expected a Zik API endpoint");
    }
    String suffix = "/" + method;
    String base =
        endpoint.endsWith(suffix)
            ? endpoint.substring(0, endpoint.length() - suffix.length())
            : endpoint;
    String path = base + suffix;
    String command = "GET " + path + (argument == null ? "" : "?arg=" + argument);
    writeFrame(DATA, command.getBytes(StandardCharsets.UTF_8));

    while (true) {
      Frame frame = readFrame();
      if (frame.type == ACK) continue;
      if (frame.type != DATA) throw new IOException("Unexpected Zik frame type " + frame.type);
      byte[] xmlBytes = xmlFragments.add(frame.payload);
      if (xmlBytes == null) continue;
      Element reply = readXml(xmlBytes);
      if (!"answer".equals(reply.getTagName())) continue;
      String replyPath = reply.getAttribute("path");
      int queryStart = replyPath.indexOf('?');
      if (queryStart >= 0) replyPath = replyPath.substring(0, queryStart);
      if (!(path.equals(replyPath) || base.equals(replyPath))) continue;
      if (reply.hasAttribute("error")) {
        String error = reply.getAttribute("error");
        if (!"false".equalsIgnoreCase(error) && !"0".equals(error)) {
          throw new Rejected("Zik rejected " + path + (error.isEmpty() ? "" : " (" + error + ")"));
        }
      }
      return reply;
    }
  }

  private void writeFrame(int type, byte[] payload) throws IOException {
    if (payload.length > 0xffff - HEADER_SIZE) throw new IOException("Zik command is too large");
    int size = HEADER_SIZE + payload.length;
    byte[] frame = new byte[size];
    frame[0] = (byte) (size >>> 8);
    frame[1] = (byte) size;
    frame[2] = (byte) type;
    System.arraycopy(payload, 0, frame, HEADER_SIZE, payload.length);
    output.write(frame);
    output.flush();
  }

  private Frame readFrame() throws IOException {
    int size = input.readUnsignedShort();
    if (size < HEADER_SIZE) throw new IOException("Invalid Zik frame length " + size);
    int type = input.readUnsignedByte();
    byte[] payload = new byte[size - HEADER_SIZE];
    input.readFully(payload);
    return new Frame(type, payload);
  }

  private static final class XmlFragments {
    private static final int MAX_XML_BYTES = 1 << 20;
    private final ByteArrayOutputStream body = new ByteArrayOutputStream();
    private int expected;
    private int total;

    byte[] add(byte[] frame) throws IOException {
      if (frame.length <= XML_HEADER_SIZE) throw new IOException("Missing Zik XML payload");
      // Zik 1.91's original parser takes the piece length from the outer
      // frame. The first two inner bytes identify this fragment and the total.
      int part = frame[0] & 255;
      int count = frame[1] & 255;
      if (count <= 1) {
        return Arrays.copyOfRange(frame, XML_HEADER_SIZE, frame.length);
      }
      if (part == 1) {
        body.reset();
        total = count;
        expected = 1;
      }
      if (part != expected || count != total || part < 1 || part > count) {
        reset();
        throw new IOException("Unexpected Zik XML fragment sequence");
      }
      int length = frame.length - XML_HEADER_SIZE;
      if (length > MAX_XML_BYTES - body.size()) {
        reset();
        throw new IOException("Zik XML message exceeds size limit");
      }
      body.write(frame, XML_HEADER_SIZE, length);
      expected++;
      if (part < total) return null;
      byte[] complete = body.toByteArray();
      reset();
      return complete;
    }

    private void reset() {
      body.reset();
      expected = 0;
      total = 0;
    }
  }

  private static Element readXml(byte[] payload) throws IOException {
    int end = payload.length;
    while (end > 0 && payload[end - 1] == 0) end--;
    if (end == 0) throw new IOException("Missing Zik XML payload");
    String xml = new String(payload, 0, end, StandardCharsets.UTF_8);
    if (xml.indexOf("<!DOCTYPE") >= 0) throw new IOException("Unexpected Zik XML document type");
    try {
      DocumentBuilder builder = DocumentBuilderFactory.newInstance().newDocumentBuilder();
      builder.setEntityResolver(
          (publicId, systemId) -> {
            throw new SAXException("External XML reference");
          });
      builder.setErrorHandler(new DefaultHandler());
      return builder.parse(new InputSource(new StringReader(xml))).getDocumentElement();
    } catch (ParserConfigurationException | SAXException e) {
      throw new IOException("Invalid Zik XML reply", e);
    }
  }

  private static final class Frame {
    final int type;
    final byte[] payload;

    Frame(int type, byte[] payload) {
      this.type = type;
      this.payload = payload;
    }
  }
}
