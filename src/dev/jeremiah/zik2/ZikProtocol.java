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
  private static final int MAX_ELEMENT_DEPTH = 32;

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
    Element element = xmlTag.equals(answer.getTagName()) ? answer : firstField(answer, xmlTag, 0);
    if (element == null)
      throw new IOException("Zik reply is missing " + xmlTag + " for " + endpoint);

    return attributes(element);
  }

  private static Map<String, String> attributes(Element element) {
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

  /** The stock app selects a stored preset with id and numeric enable fields. */
  public synchronized void activatePreset(int id) throws IOException {
    if (id <= 0) throw new IOException("Expected a positive headset preset ID");
    String path = "/api/audio/preset/activate";
    exchange(path, path, "?id=" + id + "&enable=1");
  }

  /** The original app parses the assigned ID and counter from this matching save answer. */
  public synchronized Map<String, String> saveNewPreset(String name) throws IOException {
    Element answer = exchange(OnboardPreset.SAVE, OnboardPreset.SAVE, OnboardPreset.query(name));
    Element preset = firstField(answer, "preset", 0);
    if (preset == null || answer.getElementsByTagName("preset").getLength() != 1)
      throw new IOException("The preset save reply did not contain one assigned preset");
    return attributes(preset);
  }

  private Element request(String endpoint, String method, String argument) throws IOException {
    if (endpoint == null || !endpoint.startsWith("/api/") || endpoint.indexOf('?') >= 0) {
      throw new IllegalArgumentException("Expected a Zik API endpoint");
    }
    String suffix = "/" + method;
    String base =
        endpoint.endsWith(suffix)
            ? endpoint.substring(0, endpoint.length() - suffix.length())
            : endpoint;
    String path = base + suffix;
    return exchange(path, base, argument == null ? "" : "?arg=" + argument);
  }

  private Element exchange(String path, String base, String query) throws IOException {
    if (!opened) throw new IOException("Zik session is not open");
    String command = "GET " + path + query;
    writeFrame(DATA, command.getBytes(StandardCharsets.UTF_8));

    while (true) {
      Frame frame = readFrame();
      if (frame.type == ACK) continue;
      if (frame.type != DATA) throw new IOException("Unexpected Zik frame type " + frame.type);
      byte[] xmlBytes = xmlFragments.add(frame.payload);
      if (xmlBytes == null) continue;
      Element reply = matchingAnswer(readXml(xmlBytes), path, base, 0);
      if (reply == null) continue;
      if (OnboardPreset.SAVE.equals(path) && !matchesSaveName(reply.getAttribute("path"), query))
        continue;
      if (reply.hasAttribute("error")) {
        String error = reply.getAttribute("error");
        if (!"false".equalsIgnoreCase(error) && !"0".equals(error)) {
          throw new Rejected("Zik rejected " + path + (error.isEmpty() ? "" : " (" + error + ")"));
        }
      }
      return reply;
    }
  }

  // Canonical replies commonly return just the path. When a peer echoes a
  // save query, do not attribute an earlier uniquely named creation to this one.
  private static boolean matchesSaveName(String replyPath, String query) {
    int question = replyPath.indexOf('?');
    if (question < 0) return true;
    String requested = query.substring(1, query.indexOf('&'));
    boolean found = false;
    for (String parameter : replyPath.substring(question + 1).split("&")) {
      if (parameter.startsWith("name=")) {
        if (found || !parameter.equals(requested)) return false;
        found = true;
      }
    }
    return found;
  }

  // The original Zik client inspected start tags inside an XML envelope. An
  // unrelated answer or a notification owns its children and cannot supply a
  // value for the current command.
  private static Element matchingAnswer(Element node, String path, String base, int depth)
      throws IOException {
    if (depth > MAX_ELEMENT_DEPTH) throw new IOException("Zik XML nesting exceeds limit");
    String name = node.getTagName();
    if ("notify".equals(name)) return null;
    if ("answer".equals(name)) {
      String replyPath = node.getAttribute("path");
      int query = replyPath.indexOf('?');
      if (query >= 0) replyPath = replyPath.substring(0, query);
      if (!(path.equals(replyPath) || base.equals(replyPath))) return null;
      if (firstField(node, "answer", 0) != null) throw new IOException("Ambiguous Zik answers");
      return node;
    }
    Element match = null;
    for (Node child = node.getFirstChild(); child != null; child = child.getNextSibling()) {
      if (!(child instanceof Element)) continue;
      Element answer = matchingAnswer((Element) child, path, base, depth + 1);
      if (answer == null) continue;
      if (match != null) throw new IOException("Ambiguous Zik answers");
      match = answer;
    }
    return match;
  }

  private static Element firstField(Element parent, String tag, int depth) throws IOException {
    if (depth > MAX_ELEMENT_DEPTH) throw new IOException("Zik XML nesting exceeds limit");
    for (Node child = parent.getFirstChild(); child != null; child = child.getNextSibling()) {
      if (!(child instanceof Element)) continue;
      Element field = (Element) child;
      String name = field.getTagName();
      if ("notify".equals(name) || "push".equals(name)) continue;
      if (tag.equals(name)) return field;
      if ("answer".equals(name)) continue;
      Element nested = firstField(field, tag, depth + 1);
      if (nested != null) return nested;
    }
    return null;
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
      // A definite continuation of a multipart message has priority. A direct XML
      // document uses only the outer RFCOMM length/type framing. Keep scanning
      // strictly at document start so a broken fragment cannot masquerade as a reply.
      boolean continuation =
          expected != 0
              && frame.length >= 2
              && (frame[0] & 255) == expected
              && (frame[1] & 255) == total;
      if (!continuation && startsWithXml(frame)) return frame;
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

  private static int utf8Start(byte[] bytes) {
    return bytes.length >= 3
            && bytes[0] == (byte) 0xef
            && bytes[1] == (byte) 0xbb
            && bytes[2] == (byte) 0xbf
        ? 3
        : 0;
  }

  private static boolean startsWithXml(byte[] bytes) {
    int pos = utf8Start(bytes);
    while (pos < bytes.length && xmlSpace(bytes[pos])) pos++;
    if (pos >= bytes.length || bytes[pos] != '<') return false;
    // A direct envelope may have its own root tag. Recognize a complete
    // ASCII tag name at the start of the document, then let the XML parser
    // check its syntax and the answer matcher check the command path.
    int name = pos + 1;
    if (name < bytes.length && nameStart(bytes[name])) {
      for (int i = name + 1; i < bytes.length; i++) {
        byte ch = bytes[i];
        if (xmlSpace(ch) || ch == '/' || ch == '>') return true;
        if (!(nameStart(ch) || ch == '-' || ch == '.' || ch >= '0' && ch <= '9')) return false;
      }
      return false;
    }
    for (String lead : XML_LEADS) {
      if (bytes.length - pos < lead.length()) continue;
      int index = 1;
      while (index < lead.length() && bytes[pos + index] == lead.charAt(index)) index++;
      if (index == lead.length()) return true;
    }
    return false;
  }

  private static boolean nameStart(byte ch) {
    return ch == '_' || ch == ':' || ch >= 'a' && ch <= 'z' || ch >= 'A' && ch <= 'Z';
  }

  private static boolean xmlSpace(byte ch) {
    return ch == ' ' || ch == '\n' || ch == '\r' || ch == '\t';
  }

  private static final String[] XML_LEADS = {"<?xml", "<!--", "<!DOCTYPE"};

  private static Element readXml(byte[] payload) throws IOException {
    int end = payload.length;
    while (end > 0 && payload[end - 1] == 0) end--;
    int start = utf8Start(payload);
    if (end <= start) throw new IOException("Missing Zik XML payload");
    String xml = new String(payload, start, end - start, StandardCharsets.UTF_8);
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
