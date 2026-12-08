package dev.jeremiah.zik2;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class HeadsetTest {
  private static void equal(String expected, String actual) {
    if (!expected.equals(actual)) throw new AssertionError(expected + " != " + actual);
  }

  private static Headset.Feature feature(String id) {
    for (Headset.Feature item : Headset.features()) if (item.id.equals(id)) return item;
    throw new AssertionError(id);
  }

  private static final class Capture implements Headset.Link {
    String last;
    Map<String, String> answer = Collections.emptyMap();

    @Override
    public Map<String, String> get(String endpoint, String tag) {
      return answer;
    }

    @Override
    public void set(String endpoint, String arg) {
      last = endpoint + "?arg=" + arg;
    }
  }

  public static void main(String[] args) throws Exception {
    quickNoiseWritesAndReadback();
    Headset demo = new Headset(new DemoLink());
    equal("72%", demo.battery());
    equal("2.05", demo.firmware());
    int count = 0;
    for (Headset.Feature f : Headset.features()) {
      String starting = demo.read(f);
      if (starting.isEmpty()) throw new AssertionError(f.id);
      for (Headset.Choice c : f.choices) {
        equal(c.id, demo.apply(f, c));
        count++;
      }
    }

    Capture capture = new Capture();
    Headset device = new Headset(capture);
    Map<String, String> response = new HashMap<String, String>();
    response.put("r", "50");
    response.put("theta", "180");
    capture.answer = response;
    equal("50,180", device.setThumb(50, 180));
    equal("/api/audio/thumb_equalizer/value/set?arg=4.0,1.5,1.0,0.0,0.0,50,180", capture.last);
    response.put("r", "0");
    response.put("theta", "145");
    equal("0,0", device.readThumb());
    response.clear();
    response.put("type", "off");
    response.put("value", "0");
    boolean mismatch = false;
    try {
      device.apply(feature("noise_mode"), feature("noise_mode").choices.get(0));
    } catch (IOException expected) {
      mismatch = expected.getMessage().contains("off,0");
    }
    if (!mismatch) throw new AssertionError("Failed to detect untouched noise control");
    equal("/api/audio/noise_control/set?arg=anc&value=2", capture.last);

    response.clear();
    response.put("state", "charging");
    equal("Charging", device.battery());
    response.put("percent", "-1");
    equal("Charging", device.battery());
    response.put("state", "in_use");
    response.put("percent", "80");
    equal("80%", device.battery());
    response.clear();
    response.put("phone_mode", "off");
    equal(
        "off,0",
        device.apply(feature("noise_phone_mode"), feature("noise_phone_mode").choices.get(2)));
    equal("/api/audio/noise_control/phone_mode/set?arg=off&value=0", capture.last);
    response.clear();
    response.put("enabled", "true");
    equal("true", device.apply(feature("eq_smart_tune"), feature("eq_smart_tune").choices.get(1)));
    equal("/api/audio/smart_audio_tune/set?arg=true", capture.last);

    System.out.println(
        "Headset features passed: " + count + " choices, readback, calibrated gains, mismatch");
  }

  private static void quickNoiseWritesAndReadback() throws IOException {
    DemoLink backend = new DemoLink();
    List<String> transactions = new ArrayList<>();
    Headset device =
        new Headset(
            new Headset.Link() {
              public Map<String, String> get(String endpoint, String tag) throws IOException {
                transactions.add(endpoint);
                return backend.get(endpoint, tag);
              }

              public void set(String endpoint, String arg) throws IOException {
                transactions.add(endpoint);
                backend.set(endpoint, arg);
              }
            });
    NoiseShortcuts.State reading = NoiseShortcuts.apply(device, "aoc,2");
    equal("aoc,2", reading.mode);
    equal("true", reading.enabled);
    if (transactions.size() != 4) throw new AssertionError("Expected four focused noise commands");
    reading = NoiseShortcuts.apply(device, "off,0");
    equal("false", reading.enabled);
    equal("aoc,2", reading.mode); // Disabling the effect preserves its remembered setting.
    reading = NoiseShortcuts.apply(device, "anc,1");
    equal("true", reading.enabled);
    equal("anc,1", reading.mode);
    for (String endpoint : transactions) {
      if (!endpoint.startsWith("/api/audio/noise_control/") || endpoint.contains("/phone_mode/"))
        throw new AssertionError("Shortcut touched an unrelated setting " + endpoint);
    }
  }
}
