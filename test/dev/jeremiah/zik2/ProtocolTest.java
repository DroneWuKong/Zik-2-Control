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
    presetActivationUsesTypedQueryAndExactPath();
    presetCreationReturnsOnlyAnIdFromTheMatchingSave();
    wrappedAnswersStayIsolated();
    directXmlAndUtf8Marker();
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

  private static void presetActivationUsesTypedQueryAndExactPath() throws Exception {
    String path = "/api/audio/preset/activate";
    ByteArrayOutputStream output = new ByteArrayOutputStream();
    ZikProtocol protocol =
        new ZikProtocol(
            fragmented(
                join(
                    ACK,
                    xml("<answer path='/api/audio/preset' error='true'/>"),
                    xml("<answer path='/api/audio/preset/save' error='true'/>"),
                    xml("<notify path='" + path + "'/>"),
                    xml("<answer path='" + path + "?id=73&amp;enable=1'/>"),
                    xml("<answer path='" + path + "' error='true'/>"))),
            output);
    protocol.open();
    expectIo("positive", () -> protocol.activatePreset(0));
    expectIo("positive", () -> protocol.activatePreset(-1));
    protocol.activatePreset(73);
    expectIo("rejected", () -> protocol.activatePreset(9));
    check(
        Arrays.equals(
            output.toByteArray(),
            join(
                new byte[] {0, 3, 0},
                request("GET /api/audio/preset/activate?id=73&enable=1"),
                request("GET /api/audio/preset/activate?id=9&enable=1"))),
        "exact activation frames");
    expectIo(null, () -> opened(ACK).activatePreset(1));
  }

  private static void presetCreationReturnsOnlyAnIdFromTheMatchingSave() throws Exception {
    String path = "/api/audio/preset/save";
    String payload =
        "GET " + path + "?name=Reference 02&album=&link_album=0&artist=&link_artist=0"
            + "&genre=&link_genre=0&song=&link_song=0";
    ByteArrayOutputStream output = new ByteArrayOutputStream();
    ZikProtocol protocol = new ZikProtocol(fragmented(join(ACK,
        xml("<answer path='/api/audio/preset/current/get'><preset id='19'/></answer>"),
        xml("<answer path='" + path + "?name=Earlier' error='true'/>"),
        xml("<answer path='" + path + "?name=Earlier'><preset id='18'/></answer>"),
        xml("<answer path='" + path + "?name=Reference 02&amp;link_album=0'><audio><preset id='21' counter='5'/></audio></answer>"))), output);
    protocol.open();
    expectIo(null, () -> protocol.saveNewPreset("Test&id=8"));
    Map<String, String> reply = protocol.saveNewPreset("Reference 02");
    check("21".equals(reply.get("id")) && "5".equals(reply.get("counter")), "assigned save ID and counter");
    check(Arrays.equals(output.toByteArray(), join(new byte[] {0, 3, 0}, request(payload))),
        "exact create-only query, no id field or retry");
    for (String body : new String[] {"", "<preset id='3'/><preset id='8'/>",
        "<notify><preset id='99'/></notify>"}) {
      expectIo("one assigned preset", () -> opened(xml("<answer path='" + path + "'>" + body
          + "</answer>")).saveNewPreset("test"));
    }
    expectIo("rejected", () -> opened(xml("<answer path='" + path + "' error='true'/>"))
        .saveNewPreset("test"));
  }

  private static void wrappedAnswersStayIsolated() throws Exception {
    String rejected = "<answer path='" + NOISE + "/set' error='unsupported'/>";
    String pretend = "<answer path='" + BATTERY + "/get'><battery percent='1'/></answer>";
    String unrelated = "<answer path='" + NOISE + "/get'>" + pretend + "</answer>";
    String notification = "<notify path='" + BATTERY + "/get'>" + pretend + "</notify>";
    String matching =
        "<answer path='"
            + BATTERY
            + "/get?sequence=2'><system>"
            + "<notify><battery percent='0'/></notify><battery percent='74'/></system></answer>";
    ZikProtocol single = opened(xml("<envelope>" + BATTERY_OK + "</envelope>"));
    check("74".equals(single.get(BATTERY, "battery").get("percent")), "single enveloped answer");
    ZikProtocol session =
        opened(
            join(
                xml("<envelope>" + unrelated + notification + "</envelope>"),
                xml("<push>" + notification + "<result>" + matching + "</result></push>"),
                frame(("<envelope>" + rejected + "</envelope>").getBytes(StandardCharsets.UTF_8)),
                xml("<envelope>" + matching + BATTERY_OK + "</envelope>"),
                xml("<answer path='" + NOISE + "/set'>" + rejected + "</answer>"),
                xml(BATTERY_OK)));
    check("74".equals(session.get(BATTERY, "battery").get("percent")), "wrapped matching answer");
    expectIo("rejected", () -> session.set(NOISE, "anc&value=2"));
    expectIo("Ambiguous", () -> session.get(BATTERY, "battery"));
    expectIo("Ambiguous", () -> session.set(NOISE, "anc&value=2"));
    check("74".equals(session.get(BATTERY, "battery").get("percent")), "stream stays usable");
    String deeplyNested = BATTERY_OK;
    for (int i = 0; i < 33; i++) deeplyNested = "<wrapper>" + deeplyNested + "</wrapper>";
    ZikProtocol deep = opened(xml(deeplyNested));
    expectIo("nesting exceeds limit", () -> deep.get(BATTERY, "battery"));
  }

  private static void directXmlAndUtf8Marker() throws Exception {
    String meta = "/api/audio/track/metadata/get";
    // Structure preserved from assets/1.xml in the original Android application.
    String metadata =
        "<?xml version='1.0' encoding='UTF-8'?><answer path='"
            + meta
            + "'><audio><track><metadata playing='true' title=' ' artist='' album=''"
            + " genre=''/></track></audio></answer>";
    byte[] raw = frame(("\ufeff" + metadata).getBytes(StandardCharsets.UTF_8));
    ZikProtocol session =
        opened(
            join(
                frame("<x/>".getBytes(StandardCharsets.UTF_8)),
                frame(
                    "  \r\n<notify path='/api/system/battery/get'/>"
                        .getBytes(StandardCharsets.UTF_8)),
                frame(("<answer path='" + NOISE + "/get'/>").getBytes(StandardCharsets.UTF_8)),
                raw,
                xml("\ufeff" + BATTERY_OK),
                frame(
                    ("<answer path='" + NOISE + "/set' error='unsupported'/>")
                        .getBytes(StandardCharsets.UTF_8)),
                frame(BATTERY_OK.getBytes(StandardCharsets.UTF_8))));
    check("true".equals(session.get(meta, "metadata").get("playing")), "direct XML with UTF-8 BOM");
    check("74".equals(session.get(BATTERY, "battery").get("percent")), "wrapped UTF-8 BOM");
    expectIo("rejected", () -> session.set(NOISE, "anc&value=2"));
    check(
        "74".equals(session.get(BATTERY, "battery").get("percent")),
        "direct XML after peer rejection");
    expectIo(
        "document type",
        () ->
            opened(frame(("\ufeff<!DOCTYPE answer><answer/>").getBytes(StandardCharsets.UTF_8)))
                .get(BATTERY, "battery"));
    expectIo(
        "fragment sequence",
        () ->
            opened(frame(("xx<?xml version='1.0'?>" + BATTERY_OK).getBytes(StandardCharsets.UTF_8)))
                .get(BATTERY, "battery"));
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
            frame("<notify path='/api/system/battery/get'/>".getBytes(StandardCharsets.UTF_8)),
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
