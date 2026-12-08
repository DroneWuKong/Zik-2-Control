package dev.jeremiah.zik2;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Map;

/** JVM fixtures for the RFCOMM byte stream. Run this class with java. */
public final class ProtocolTest {
  private static final byte[] ACK = {0, 3, 2};
  private static final String BATTERY = "/api/system/battery";
  private static final String NOISE = "/api/audio/noise_control";
  private static final String BATTERY_OK =
      "<answer path='"
          + BATTERY
          + "/get'><system><battery percent='74' state='in_use'/></system></answer>";

  public static void main(String[] args) throws Exception {
    readsAndWritesAcrossFragmentedFrames();
    deviceActionsHaveNoArgumentOrSetSuffix();
    assemblesMultipartMessages();
    malformedMultipartSequencesFail();
    errorsDoNotConfirmWrites();
    malformedAndTruncatedFramesFail();
    largeAndUnicodePayloadsUseByteLengths();
    System.out.println("Zik 2 wire protocol fixtures passed");
  }

  private static void readsAndWritesAcrossFragmentedFrames() throws Exception {
    byte[] stream =
        join(
            xml("<push><notify path='" + BATTERY + "/get'/></push>"),
            ACK,
            ACK,
            xml("<notify path='" + BATTERY + "/get'/>"),
            xml("<answer path='" + NOISE + "/get' error='true'/>"),
            xml(BATTERY_OK),
            ACK,
            xml("<answer path='" + NOISE + "/get'/>"),
            xml("<answer path='" + NOISE + "/set?arg=anc&amp;value=2'/>"),
            xml(
                "<answer path='"
                    + NOISE
                    + "' error='false'><audio>"
                    + "<noise_control type='anc' value='2'/></audio></answer>"));
    ByteArrayOutputStream output = new ByteArrayOutputStream();
    ZikProtocol session = new ZikProtocol(fragmented(stream), output);
    session.open();
    session.open();
    Map<String, String> battery = session.get(BATTERY, "battery");
    check("74".equals(battery.get("percent")) && "in_use".equals(battery.get("state")), "battery");
    session.set(NOISE, "anc&value=2");
    Map<String, String> noise = session.get(NOISE, "noise_control");
    check("anc".equals(noise.get("type")) && "2".equals(noise.get("value")), "ANC");
    check(
        Arrays.equals(
            output.toByteArray(),
            join(
                new byte[] {0, 3, 0},
                request("GET " + BATTERY + "/get"),
                request("GET " + NOISE + "/set?arg=anc&value=2"),
                request("GET " + NOISE + "/get"))),
        "request bytes");
  }

  private static void deviceActionsHaveNoArgumentOrSetSuffix() throws Exception {
    String tts = "/api/software/tts", travel = "/api/flight_mode";
    ByteArrayOutputStream output = new ByteArrayOutputStream();
    ZikProtocol session =
        new ZikProtocol(
            fragmented(
                join(
                    ACK,
                    xml("<answer path='" + tts + "/disable'/>"),
                    xml("<answer path='" + tts + "/enable'/>"),
                    xml("<answer path='" + travel + "/enable'/>"),
                    xml("<answer path='" + travel + "/disable' error='unavailable'/>"))),
            output);
    session.open();
    session.action(tts + "/enable");
    session.action(travel + "/enable");
    expectIo("rejected", () -> session.action(travel + "/disable"));
    check(
        Arrays.equals(
            output.toByteArray(),
            join(
                new byte[] {0, 3, 0},
                request("GET " + tts + "/enable"),
                request("GET " + travel + "/enable"),
                request("GET " + travel + "/disable"))),
        "exact bare action frame");
    expectIo(null, () -> opened(ACK).action(travel + "/enable"));
  }

  private static void assemblesMultipartMessages() throws Exception {
    byte[] notification =
        "<notify path='/api/system/battery/get'/>".getBytes(StandardCharsets.UTF_8);
    String reply =
        "<answer path='" + BATTERY + "/get'><battery percent='74' state='café'/></answer>";
    byte[] content = reply.getBytes(StandardCharsets.UTF_8);
    int split = reply.indexOf('é') + 1; // split inside its two-byte UTF-8 encoding
    byte[] stream =
        join(
            part(1, 2, Arrays.copyOfRange(notification, 0, 8)),
            ACK,
            part(2, 2, Arrays.copyOfRange(notification, 8, notification.length)),
            part(1, 3, Arrays.copyOfRange(content, 0, split)),
            xml("<notify path='/api/audio/noise_control/get'/>"),
            ACK,
            part(2, 3, Arrays.copyOfRange(content, split, split + 1)),
            part(3, 3, Arrays.copyOfRange(content, split + 1, content.length)));
    ZikProtocol session = new ZikProtocol(fragmented(stream), new ByteArrayOutputStream());
    session.open();
    check("café".equals(session.get(BATTERY, "battery").get("state")), "multipart XML and UTF-8");
  }

  private static void malformedMultipartSequencesFail() throws Exception {
    byte[] piece = {'<', 'a'};
    expectIo("sequence", () -> opened(part(2, 2, piece)).get(BATTERY, "battery"));
    expectIo(
        "sequence",
        () -> opened(join(part(1, 3, piece), part(3, 3, piece))).get(BATTERY, "battery"));
    expectIo(
        "sequence",
        () -> opened(join(part(1, 2, piece), part(2, 3, piece))).get(BATTERY, "battery"));
    byte[][] parts = new byte[17][];
    for (int i = 0; i < parts.length; i++) parts[i] = part(i + 1, parts.length, new byte[65000]);
    expectIo("size limit", () -> opened(join(parts)).get(BATTERY, "battery"));
  }

  private static byte[] part(int index, int total, byte[] data) throws IOException {
    return frame(
        join(
            new byte[] {(byte) index, (byte) total, (byte) (data.length >>> 8), (byte) data.length},
            data));
  }

  private static void errorsDoNotConfirmWrites() throws Exception {
    ZikProtocol session =
        opened(
            join(
                ACK,
                xml("<answer path='" + NOISE + "/get' error='true'/>"),
                xml("<answer path='" + NOISE + "/set' error='unsupported'/>"),
                xml(BATTERY_OK)));
    expectIo("rejected", () -> session.set(NOISE, "aoc&value=1"));
    check("74".equals(session.get(BATTERY, "battery").get("percent")), "usable after rejected set");
    expectIo(null, () -> opened(ACK).set(NOISE, "anc&value=2"));
    expectIo("missing", () -> opened(xml(BATTERY_OK)).get(BATTERY, "software"));
    expectIo(
        "not open",
        () ->
            new ZikProtocol(fragmented(ACK), new ByteArrayOutputStream()).get(BATTERY, "battery"));
  }

  private static void malformedAndTruncatedFramesFail() throws Exception {
    expectIo("length", () -> opened(new byte[] {0, 2}).get(BATTERY, "battery"));
    expectIo(null, () -> opened(new byte[] {0, 9, (byte) 0x80, 1}).get(BATTERY, "battery"));
    expectIo("Missing", () -> opened(new byte[] {0, 3, (byte) 0x80}).get(BATTERY, "battery"));
    expectIo("XML", () -> opened(xml("<answer ")).get(BATTERY, "battery"));
    expectIo(
        "document type", () -> opened(xml("<!DOCTYPE answer><answer/>")).get(BATTERY, "battery"));
    expectIo(
        "session",
        () ->
            new ZikProtocol(fragmented(new byte[] {0, 3, 1}), new ByteArrayOutputStream()).open());
  }

  private static void largeAndUnicodePayloadsUseByteLengths() throws Exception {
    StringBuilder value = new StringBuilder();
    for (int i = 0; i < 160; i++) value.append('é');
    String endpoint = "/api/bluetooth/friendlyname";
    ByteArrayOutputStream output = new ByteArrayOutputStream();
    ZikProtocol session =
        new ZikProtocol(
            fragmented(join(ACK, xml("<answer path='" + endpoint + "/set'/>"))), output);
    session.open();
    session.set(endpoint, value.toString());
    check(
        Arrays.equals(
            output.toByteArray(),
            join(new byte[] {0, 3, 0}, request("GET " + endpoint + "/set?arg=" + value))),
        "UTF-8 request frame length");
  }

  private static ZikProtocol opened(byte[] following) throws Exception {
    ZikProtocol p = new ZikProtocol(fragmented(join(ACK, following)), new ByteArrayOutputStream());
    p.open();
    return p;
  }

  private static ByteArrayInputStream fragmented(byte[] data) {
    return new ByteArrayInputStream(data) {
      @Override
      public synchronized int read(byte[] buffer, int offset, int length) {
        return super.read(buffer, offset, Math.min(length, 2));
      }
    };
  }

  private static byte[] request(String text) throws IOException {
    return frame(text.getBytes(StandardCharsets.UTF_8));
  }

  private static byte[] xml(String text) throws IOException {
    byte[] data = text.getBytes(StandardCharsets.UTF_8);
    return frame(join(new byte[] {1, 1, (byte) (data.length >> 8), (byte) data.length}, data));
  }

  private static byte[] frame(byte[] data) throws IOException {
    ByteArrayOutputStream stream = new ByteArrayOutputStream();
    DataOutputStream out = new DataOutputStream(stream);
    out.writeShort(3 + data.length);
    out.writeByte(0x80);
    out.write(data);
    return stream.toByteArray();
  }

  private static byte[] join(byte[]... blocks) throws IOException {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    for (byte[] block : blocks) out.write(block);
    return out.toByteArray();
  }

  private interface IoCall {
    void run() throws Exception;
  }

  private static void expectIo(String fragment, IoCall call) throws Exception {
    try {
      call.run();
    } catch (IOException e) {
      check(
          fragment == null || (e.getMessage() != null && e.getMessage().contains(fragment)),
          "unexpected IOException " + e);
      return;
    }
    throw new AssertionError("missing IOException");
  }

  private static void check(boolean ok, String label) {
    if (!ok) throw new AssertionError(label);
  }
}
