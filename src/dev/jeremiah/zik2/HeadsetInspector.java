package dev.jeremiah.zik2;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** An on-demand snapshot of the Zik 2 media and preset services. */
final class HeadsetInspector {
  private final Headset.Link link;

  HeadsetInspector(Headset.Link link) {
    this.link = link;
  }

  boolean readPresetBypass() throws IOException {
    String value = link.get("/api/audio/preset/bypass/get", "preset").get("bypass");
    if (value == null || value.trim().isEmpty()) {
      throw new IOException("The headphones omitted the preset bypass state");
    }
    String state = value.trim();
    if ("true".equalsIgnoreCase(state)) return true;
    if ("false".equalsIgnoreCase(state)) return false;
    throw new IOException("Unrecognized preset bypass state: " + state);
  }

  boolean setPresetBypass(boolean requested) throws IOException {
    link.set("/api/audio/preset/bypass/set", Boolean.toString(requested));
    boolean actual = readPresetBypass();
    if (actual != requested) {
      throw new IOException(
          "Preset bypass read back as " + actual + " after requesting " + requested);
    }
    return actual;
  }

  String snapshot() {
    List<String> sections = new ArrayList<>();
    try {
      Map<String, String> track = link.get("/api/audio/track/metadata/get", "metadata");
      List<String> lines = new ArrayList<>();
      append(lines, "Title", track.get("title"));
      append(lines, "Artist", track.get("artist"));
      append(lines, "Album", track.get("album"));
      append(lines, "Genre", track.get("genre"));
      append(lines, "Playback", switchText(track.get("playing"), "Playing", "Paused"));
      sections.add(
          "Track\n" + (lines.isEmpty() ? "No track details reported" : String.join("\n", lines)));
    } catch (IOException ex) {
      sections.add("Track\nUnavailable");
    }
    sections.add("Audio input\n" + read("/api/audio/source/get", "source", "type"));
    String preset = read("/api/audio/preset/current/get", "preset", "id");
    String bypass = read("/api/audio/preset/bypass/get", "preset", "bypass");
    String counter = read("/api/audio/preset/counter/get", "preset", "counter");
    List<String> lines = new ArrayList<>();
    append(lines, "Active ID", preset);
    append(lines, "Bypass", switchText(bypass, "On", "Off"));
    append(lines, "Sync counter", counter);
    sections.add("Headset preset\n" + String.join("\n", lines));
    return String.join("\n\n", sections);
  }

  private String read(String endpoint, String tag, String key) {
    try {
      String value = link.get(endpoint, tag).get(key);
      if (value != null && !value.trim().isEmpty()) return value.trim();
    } catch (IOException ignored) {
      // Each firmware service can be unavailable independently.
    }
    return "Unavailable";
  }

  private static String switchText(String value, String on, String off) {
    if ("true".equalsIgnoreCase(value) || "1".equals(value)) return on;
    if ("false".equalsIgnoreCase(value) || "0".equals(value)) return off;
    return value;
  }

  private static void append(List<String> lines, String label, String value) {
    if (value != null && !value.trim().isEmpty()) lines.add(label + "   " + value.trim());
  }
}
