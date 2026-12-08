package dev.jeremiah.zik2;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

public final class DeviceToolsTest {
  private static final String NAME = "/api/bluetooth/friendlyname";
  private static final String VOICE = "/api/software/tts";
  private static final String TRAVEL = "/api/flight_mode";
  private static final String VERSION = "/api/software/version/get";

  private static final class Spy implements Headset.Link {
    final DemoLink demo = new DemoLink();
    final List<String> events = new ArrayList<>();
    String wrongEndpoint, wrongKey, wrongValue, failedAction;

    public Map<String, String> get(String path, String tag) throws IOException {
      events.add(path);
      Map<String, String> result = demo.get(path, tag);
      if (path.equals(wrongEndpoint)) {
        if (wrongValue == null) result.remove(wrongKey);
        else result.put(wrongKey, wrongValue);
      }
      return result;
    }

    public void set(String path, String argument) throws IOException {
      events.add(path + "?arg=" + argument);
      demo.set(path, argument);
    }

    public void action(String path) throws IOException {
      events.add(path);
      if (path.equals(failedAction))
        throw new IOException("Connection closed before acknowledgement");
      demo.action(path);
    }

    void expected(String... expected) {
      if (!events.equals(Arrays.asList(expected)))
        throw new AssertionError("Wrong transactions: " + events);
      events.clear();
    }

    void override(String path, String key, String value) {
      wrongEndpoint = path;
      wrongKey = key;
      wrongValue = value;
    }
  }

  public static void main(String[] args) throws Exception {
    Spy spy = new Spy();
    HeadsetInspector model = new HeadsetInspector(spy);
    String name = "Jeremiah’s Zik 🎧";
    check(name.equals(model.rename(name)), "Unicode rename readback");
    spy.expected(NAME + "/set?arg=" + name, NAME + "/get");
    for (String invalid :
        new String[] {
          "",
          "  ",
          "a&b",
          "a\nb",
          "a%25",
          "a" + Character.MIN_HIGH_SURROGATE,
          "123456789012345678901234567890123456"
        }) {
      try {
        model.rename(invalid);
        throw new AssertionError("Invalid name accepted");
      } catch (IllegalArgumentException expected) {
        spy.expected();
      }
    }
    spy.override(NAME + "/get", "friendlyname", "Different");
    expectError(() -> model.rename(name));
    spy.expected(NAME + "/set?arg=" + name, NAME + "/get");

    check(model.setCallerAnnouncements(true), "voice on");
    spy.expected(VERSION, VOICE + "/enable", VOICE + "/get");
    check(!model.setCallerAnnouncements(false), "voice off");
    spy.expected(VOICE + "/disable", VOICE + "/get");
    spy.override(VOICE + "/get", "enabled", "false");
    expectError(() -> model.setCallerAnnouncements(true));
    spy.expected(VERSION, VOICE + "/enable", VOICE + "/get");
    for (String empty : new String[] {"none", "", null}) {
      spy.override(VERSION, "tts", empty);
      expectError(() -> model.setCallerAnnouncements(true));
      spy.expected(VERSION);
    }
    spy.override(VOICE + "/get", "enabled", null);
    expectError(model::callerAnnouncements);
    spy.expected(VOICE + "/get");

    spy.override(null, null, null);
    model.setTravelMode(true);
    spy.expected(TRAVEL + "/enable");
    check(model.travelMode(), "demo travel mode on");
    spy.expected(TRAVEL + "/get");
    model.setTravelMode(false);
    spy.expected(TRAVEL + "/disable", TRAVEL + "/get");
    spy.failedAction = TRAVEL + "/enable";
    expectError(() -> model.setTravelMode(true));
    spy.expected(TRAVEL + "/enable");
    spy.override(TRAVEL + "/get", "enabled", "true");
    expectError(() -> model.setTravelMode(false));
    spy.expected(TRAVEL + "/disable", TRAVEL + "/get");
    System.out.println(
        "Device tools passed rename, voice-pack handling, travel acknowledgement and readbacks");
  }

  private interface Operation {
    void run() throws IOException;
  }

  private static void expectError(Operation op) throws Exception {
    try {
      op.run();
      throw new AssertionError("Expected headset error");
    } catch (IOException expected) {
    }
  }

  private static void check(boolean condition, String label) {
    if (!condition) throw new AssertionError(label);
  }
}
