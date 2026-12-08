package dev.jeremiah.zik2;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.fail;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/** Uses the real byte-stream protocol, without DemoLink or prerecorded model return values. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public final class AndroidProtocolTest {
  private static final String FACTORY_PROPERTY = "javax.xml.parsers.DocumentBuilderFactory";
  private static final String ANDROID_FACTORY =
      "org.apache.harmony.xml.parsers.DocumentBuilderFactoryImpl";
  private String originalFactory;

  @Before
  public void selectAndroidXmlProvider() {
    // Robolectric shares the host JDK's JAXP selector. Exercise the provider
    // supplied by Android's libcore, including its character-stream behavior.
    originalFactory = System.getProperty(FACTORY_PROPERTY);
    System.setProperty(FACTORY_PROPERTY, ANDROID_FACTORY);
    assertEquals(ANDROID_FACTORY, DocumentBuilderFactory.newInstance().getClass().getName());
  }

  @After
  public void restoreXmlProvider() {
    if (originalFactory == null) System.clearProperty(FACTORY_PROPERTY);
    else System.setProperty(FACTORY_PROPERTY, originalFactory);
  }

  @Test
  public void handshakeThenTwoXmlFormatsReturnHeadsetFields() throws Exception {
    ByteArrayOutputStream wire = start();
    String metadata =
        "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
            + "<answer path=\"/api/audio/track/metadata/get\"><audio><track>"
            + "<metadata playing=\"true\" title=\" \" artist=\"\" album=\"\" genre=\"\"/>"
            + "</track></audio></answer>";
    reply(wire, "\ufeff" + metadata, false);
    reply(
        wire,
        "<envelope><notify path='/api/system/battery/get'/><answer"
            + " path='/api/system/battery/get'><system><battery state='in_use'"
            + " percent='75'/></system></answer></envelope>",
        true);
    ZikProtocol connection = open(wire);
    assertEquals(
        "true", connection.get("/api/audio/track/metadata/get", "metadata").get("playing"));
    assertEquals("75", connection.get("/api/system/battery/get", "battery").get("percent"));
  }

  @Test
  public void directXmlStillRejectsDocumentType() throws Exception {
    ByteArrayOutputStream wire = start();
    reply(wire, "<!DOCTYPE answer><answer path='/api/system/battery/get'/>", false);
    try {
      open(wire).get("/api/system/battery/get", "battery");
      fail("Unexpected document type accepted");
    } catch (IOException expected) {
      assertEquals("Unexpected Zik XML document type", expected.getMessage());
    }
  }

  private static ByteArrayOutputStream start() throws IOException {
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    bytes.write(new byte[] {0, 3, 2});
    return bytes;
  }

  private static ZikProtocol open(ByteArrayOutputStream bytes) throws IOException {
    ZikProtocol connection =
        new ZikProtocol(new ByteArrayInputStream(bytes.toByteArray()), new ByteArrayOutputStream());
    connection.open();
    return connection;
  }

  private static void reply(ByteArrayOutputStream bytes, String xml, boolean wrapped)
      throws IOException {
    byte[] content = xml.getBytes(StandardCharsets.UTF_8);
    DataOutputStream data = new DataOutputStream(bytes);
    data.writeShort(3 + content.length + (wrapped ? 4 : 0));
    data.writeByte(0x80);
    if (wrapped) {
      data.writeShort(0x0101);
      data.writeShort(content.length);
    }
    data.write(content);
  }
}
