package dev.jeremiah.zik2;

import static org.junit.Assert.*;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.junit.Test;

public class ConnectionTraceTest {
  private static final String BATTERY = "/api/system/battery/get";
  private static final String TITLE = "/api/audio/track/metadata/get";
  private static final String PRIVATE = "Private playlist — Jeremiahs headphones";
  private static final String ADDRESS = "AA:BB:CC:DD:EE:FF";

  private static void frame(ByteArrayOutputStream stream, int type, byte[] body) {
    int size = body.length + 3;
    stream.write(size >>> 8);
    stream.write(size & 255);
    stream.write(type);
    stream.write(body, 0, body.length);
  }

  private static void xml(ByteArrayOutputStream stream, String text) {
    byte[] xml = text.getBytes(StandardCharsets.UTF_8);
    ByteArrayOutputStream body = new ByteArrayOutputStream();
    body.write(1);
    body.write(1);
    body.write(xml.length >>> 8);
    body.write(xml.length & 255);
    body.write(xml, 0, xml.length);
    frame(stream, 0x80, body.toByteArray());
  }

  private static ByteArrayOutputStream hello() {
    ByteArrayOutputStream input = new ByteArrayOutputStream();
    frame(input, 2, new byte[0]);
    return input;
  }

  @Test
  public void retainsFirstFailureAcrossRollingHistoryAndOmitsPersonalData() throws Exception {
    ByteArrayOutputStream in = hello();
    frame(in, 2, new byte[0]);
    xml(in, "<answer path='" + BATTERY + "' error='" + PRIVATE + "'/>");
    xml(in, "<answer path='" + BATTERY + "' error='-42'/>");
    for (int i = 0; i < 50; i++)
      xml(
          in,
          "<answer path='"
              + TITLE
              + "'><metadata title='"
              + PRIVATE
              + "' artist='"
              + ADDRESS
              + "'/></answer>");
    BluetoothLink link = new BluetoothLink();
    try {
      link.openSession(new ByteArrayInputStream(in.toByteArray()), new ByteArrayOutputStream());
      try {
        link.get(BATTERY, "battery");
        fail("rejected battery query");
      } catch (ZikProtocol.Rejected expected) {
        assertFalse(expected.getMessage().contains(PRIVATE));
      }
      assertTrue(link.firstFailure(), link.firstFailure().contains("Headset rejected"));
      assertTrue(link.firstFailure(), link.firstFailure().contains("frame 0x80"));
      assertTrue(link.firstFailure(), link.firstFailure().contains("XML after four-byte prefix"));
      try {
        link.get(BATTERY, "battery");
        fail("rejected numeric error");
      } catch (ZikProtocol.Rejected rejected) {
        assertTrue(rejected.getMessage(), rejected.getMessage().contains("code -42"));
      }
      for (int i = 0; i < 50; i++) {
        Map<String, String> track = link.get(TITLE, "metadata");
        assertEquals(PRIVATE, track.get("title"));
        assertEquals(ADDRESS, track.get("artist"));
      }
      String report = link.diagnostics();
      assertTrue(report.startsWith("First failed exchange\nRead " + BATTERY));
      assertFalse(report.contains(PRIVATE));
      assertFalse(report.contains(ADDRESS));
      assertTrue(report.length() < 6000);
    } finally {
      link.close();
    }
  }

  @Test
  public void reportsMalformedXmlAndPeerEofIndependently() throws Exception {
    ByteArrayOutputStream in = hello();
    xml(in, "<answer");
    BluetoothLink link = new BluetoothLink();
    try {
      link.openSession(new ByteArrayInputStream(in.toByteArray()), new ByteArrayOutputStream());
      try {
        link.get(BATTERY, "battery");
        fail();
      } catch (IOException expected) {
      }
      assertTrue(link.firstFailure(), link.firstFailure().contains("XML"));
      assertFalse(link.isClosed());
      try {
        link.get(BATTERY, "battery");
        fail();
      } catch (IOException expected) {
      }
      assertTrue(link.isClosed());
      assertTrue(
          link.diagnostics(),
          link.diagnostics()
              .contains("closed the connection before a complete reply [0 bytes received]"));
      assertFalse(link.diagnostics().contains("Timed out"));
    } finally {
      link.close();
    }
  }

  @Test(timeout = 12000)
  public void deadlineIsDistinctFromAHeadsetDisconnect() throws Exception {
    BluetoothLink link = new BluetoothLink();
    ByteArrayInputStream opened = new ByteArrayInputStream(hello().toByteArray());
    InputStream slow =
        new InputStream() {
          @Override
          public int read() throws IOException {
            int first = opened.read();
            if (first >= 0) return first;
            while (!link.isClosed()) {
              try {
                Thread.sleep(10);
              } catch (InterruptedException interrupted) {
                throw new IOException(interrupted);
              }
            }
            return -1;
          }
        };
    try {
      link.openSession(slow, new ByteArrayOutputStream());
      try {
        link.get(BATTERY, "battery");
        fail("deadline expected");
      } catch (IOException expected) {
        assertTrue(expected.getMessage(), expected.getMessage().contains("Timed out after 6 s"));
      }
      assertTrue(link.firstFailure(), link.firstFailure().contains("0 bytes received"));
      assertTrue(link.isClosed());
    } finally {
      link.close();
    }
  }
}
