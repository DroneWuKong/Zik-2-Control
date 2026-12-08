package dev.jeremiah.zik2;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

public final class PresetBypassTest {
  private static final String GET = "/api/audio/preset/bypass/get";
  private static final String SET = "/api/audio/preset/bypass/set";

  private static class RecordingLink implements Headset.Link {
    String result;
    final List<String> commands = new ArrayList<>();

    public void set(String endpoint, String argument) {
      commands.add(endpoint + "?arg=" + argument);
    }

    public Map<String, String> get(String endpoint, String tag) {
      if (!tag.equals("preset")) throw new AssertionError(tag);
      commands.add(endpoint);
      if (result == null) return Collections.emptyMap();
      return Collections.singletonMap("bypass", result);
    }
  }

  public static void main(String[] args) throws Exception {
    RecordingLink link = new RecordingLink();
    HeadsetInspector inspector = new HeadsetInspector(link);
    for (boolean state : new boolean[] {true, false}) {
      link.commands.clear();
      link.result = Boolean.toString(state);
      if (inspector.setPresetBypass(state) != state) throw new AssertionError("Incorrect readback");
      if (!link.commands.equals(Arrays.asList(SET + "?arg=" + state, GET))) {
        throw new AssertionError(link.commands);
      }
    }

    for (String response : Arrays.asList(null, "", "   ", "unknown", "trueish", "false")) {
      link.result = response;
      link.commands.clear();
      try {
        inspector.setPresetBypass(true);
        throw new AssertionError("Accepted unavailable or mismatched readback: " + response);
      } catch (IOException expected) {
        if (!link.commands.equals(Arrays.asList(SET + "?arg=true", GET))) {
          throw new AssertionError(link.commands);
        }
      }
    }
    DemoLink demo = new DemoLink();
    inspector = new HeadsetInspector(demo);
    if (inspector.readPresetBypass() || !inspector.setPresetBypass(true)) {
      throw new AssertionError("Demo did not change to bypass");
    }
    if (!inspector.snapshot().contains("Bypass   On") || inspector.setPresetBypass(false)) {
      throw new AssertionError("Demo preset bypass disagrees with snapshot or restore");
    }
    try {
      demo.set(SET, "standby");
      throw new AssertionError("Invalid demo state accepted");
    } catch (IOException expected) {
      if (inspector.readPresetBypass()) throw new AssertionError("Invalid write changed state");
    }
    System.out.println("Preset comparison passed both directions, strict readback and demo");
  }
}
