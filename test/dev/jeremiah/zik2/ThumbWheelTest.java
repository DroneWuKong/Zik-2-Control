package dev.jeremiah.zik2;

import java.io.IOException;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

public final class ThumbWheelTest {
  private static final String GRID_SHA256 =
      "e98df0710ee7b4c374f0747ea66459466b57b52bffdf0c6aa3dcae34718f2a11";

  public static void main(String[] args) throws Exception {
    // Fingerprint of the original signed half-dB observations in radius/angle/band order.
    MessageDigest digest = MessageDigest.getInstance("SHA-256");
    for (int radius = 0; radius <= 100; radius++) {
      for (int angle = 0; angle < 360; angle++) {
        float[] bands = ThumbWheel.gains(radius, angle);
        if (bands.length != 5) throw new AssertionError("Expected five gains per position");
        for (float band : bands) {
          if (band * 2 != (byte) (band * 2)) throw new AssertionError("Unquantized dB value");
          digest.update((byte) (band * 2));
        }
      }
    }
    StringBuilder hex = new StringBuilder();
    for (byte value : digest.digest()) hex.append(String.format("%02x", value & 255));
    equal(GRID_SHA256, hex.toString());

    equal("-1.5,1.5,3.5,4.0,4.5,100,30", ThumbWheel.argument(100, 30));
    equal("5.0,1.5,0.5,0.5,3.0,83,227", ThumbWheel.argument(83, 227));
    equal("0.0,0.0,0.0,0.0,0.0,0,0", ThumbWheel.argument(0, 241));
    for (String bad : Arrays.asList(null, "", "x", "22,", "-1,0", "101,180", "50,-1", "12,360", "2,3,4")) {
      if (ThumbWheel.parse(bad) != null) throw new AssertionError("Parsed invalid " + bad);
    }

    Headset.Feature wheel = null;
    for (Headset.Feature f : Headset.features()) if (f.id.equals("thumb")) wheel = f;
    DemoLink simulator = new DemoLink();
    Headset device = new Headset(simulator);
    Headset.Choice custom = Headset.choiceFor(wheel, "83,227");
    equal("83,227", device.apply(wheel, custom));
    equal("83,227", device.readThumb());
    try {
      simulator.set("/api/audio/thumb_equalizer/value/set", "0,0,0,0,0,83,227");
      throw new AssertionError("Simulator accepted gains inconsistent with the wheel position");
    } catch (IOException expected) {
      equal("83,227", device.readThumb());
    }

    // The headphones report coordinates only. Acknowledgement alone cannot confirm a write.
    final String[] written = new String[1];
    Headset different =
        new Headset(
            new Headset.Link() {
              public Map<String, String> get(String endpoint, String tag) {
                if (!endpoint.equals("/api/audio/thumb_equalizer/value/get")
                    || !tag.equals("thumb_equalizer")) throw new AssertionError(endpoint);
                Map<String, String> data = new HashMap<>();
                data.put("r", "80");
                data.put("theta", "220");
                return data;
              }

              public void set(String endpoint, String argument) {
                if (!endpoint.equals("/api/audio/thumb_equalizer/value/set")) {
                  throw new AssertionError(endpoint);
                }
                written[0] = argument;
              }
            });
    try {
      different.setThumb(83, 227);
      throw new AssertionError("Expected mismatched readback");
    } catch (IOException expected) {
      equal("5.0,1.5,0.5,0.5,3.0,83,227", written[0]);
      if (!expected.getMessage().contains("80,220")) throw expected;
    }
    written[0] = null;
    try {
      different.setThumb(20, 360);
      throw new AssertionError("Invalid user input accepted");
    } catch (IllegalArgumentException expected) {
      if (written[0] != null) throw new AssertionError("Invalid position sent over wire");
    }
    System.out.println("EQ wheel passed all 36,360 positions, custom restore, arguments and readback");
  }

  private static void equal(String expected, String actual) {
    if (!expected.equals(actual)) throw new AssertionError(expected + " != " + actual);
  }
}
