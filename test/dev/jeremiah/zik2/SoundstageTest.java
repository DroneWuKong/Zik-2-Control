package dev.jeremiah.zik2;

import java.io.IOException;
import java.util.*;

public final class SoundstageTest {
  private static final class Recording implements Headset.Link {
    final DemoLink demo = new DemoLink();
    final List<String> writes = new ArrayList<>();
    boolean mismatch;

    public Map<String, String> get(String path, String tag) throws IOException {
      Map<String, String> state = demo.get(path, tag);
      if (mismatch && tag.equals("sound_effect")) state.put("angle", "30");
      return state;
    }

    public void set(String path, String arg) throws IOException {
      writes.add(path + " " + arg);
      demo.set(path, arg);
      if (path.contains("/room_size/") || path.contains("/angle/"))
        demo.set("/api/audio/sound_effect/enabled/set", "true");
    }
  }

  public static void main(String[] args) throws Exception {
    Recording link = new Recording();
    Headset model = new Headset(link);
    Map<String, String> current = Soundstage.apply(model, "living", "90", false);
    if (!link.writes.isEmpty() || !Soundstage.recognized(current))
      throw new AssertionError(link.writes);
    current = Soundstage.apply(model, "jazz", "120", false);
    if (!link.writes.equals(
        Arrays.asList(
            "/api/audio/sound_effect/room_size/set jazz",
            "/api/audio/sound_effect/angle/set 120",
            "/api/audio/sound_effect/enabled/set false"))) throw new AssertionError(link.writes);
    if (!"false".equals(current.get("concert_enabled"))
        || !"120".equals(current.get("concert_angle"))) throw new AssertionError(current);
    link.writes.clear();
    try {
      Soundstage.apply(model, "stadium", "59", true);
      throw new AssertionError("invalid settings accepted");
    } catch (IOException expected) {
      if (!link.writes.isEmpty()) throw new AssertionError(link.writes);
    }
    link.mismatch = true;
    try {
      Soundstage.apply(model, "jazz", "90", true);
      throw new AssertionError("wrong speaker angle accepted");
    } catch (IOException expected) {
      if (!expected.getMessage().contains("read back")) throw expected;
    }
    System.out.println(
        "Soundstage verified room, speaker angle, effect state and mismatch handling");
  }
}
