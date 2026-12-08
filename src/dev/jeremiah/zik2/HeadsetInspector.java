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

  String firmwareReport() {
    return FirmwareInfo.read(link).report();
  }

  PresetRecall presets() {
    return new PresetRecall(link);
  }

  String friendlyName() throws IOException {
    String name = link.get("/api/bluetooth/friendlyname/get", "bluetooth").get("friendlyname");
    if (name == null) throw new IOException("The headphones omitted their name");
    return name;
  }

  static String checkedName(String input) {
    if (input == null || input.trim().isEmpty() || input.length() > 35) {
      throw new IllegalArgumentException("Enter a name between 1 and 35 characters");
    }
    for (int i = 0; i < input.length(); ) {
      int c = input.codePointAt(i);
      // The 1.91 client transmits the argument as literal UTF-8. Query metacharacters
      // cannot be escaped reliably on the Zik 2. Keep spaces and printable Unicode.
      if (Character.isISOControl(c)
          || c >= 0xd800 && c <= 0xdfff
          || c == '&'
          || c == '?'
          || c == '%'
          || c == '#') {
        throw new IllegalArgumentException("Use a name without control characters or &, ?, % or #");
      }
      i += Character.charCount(c);
    }
    return input;
  }

  String rename(String name) throws IOException {
    String valid = checkedName(name);
    link.set("/api/bluetooth/friendlyname/set", valid);
    String actual = friendlyName();
    if (!valid.equals(actual))
      throw new IOException("The headphones returned a different name: " + actual);
    return actual;
  }

  String voicePack() throws IOException {
    String pack = link.get("/api/software/version/get", "software").get("tts");
    if (pack == null || pack.trim().isEmpty()) return "";
    return pack.trim();
  }

  static boolean installedVoice(String pack) {
    return pack != null
        && !pack.trim().isEmpty()
        && !"none".equalsIgnoreCase(pack)
        && !"unknown".equalsIgnoreCase(pack);
  }

  boolean callerAnnouncements() throws IOException {
    return enabled("/api/software/tts/get", "tts");
  }

  boolean setCallerAnnouncements(boolean requested) throws IOException {
    if (requested && !installedVoice(voicePack())) {
      throw new IOException("A caller voice language pack must be installed on these headphones");
    }
    link.action("/api/software/tts/" + (requested ? "enable" : "disable"));
    boolean actual = callerAnnouncements();
    if (actual != requested)
      throw new IOException("The headphones returned a different caller announcement setting");
    return actual;
  }

  boolean travelMode() throws IOException {
    return enabled("/api/flight_mode/get", "flight_mode");
  }

  void setTravelMode(boolean requested) throws IOException {
    link.action("/api/flight_mode/" + (requested ? "enable" : "disable"));
    // Enabling stops the Bluetooth link. Only the original command acknowledgement
    // can establish receipt before transport closes. Never infer success from EOF.
    if (!requested && travelMode()) throw new IOException("Travel mode is still enabled");
  }

  private boolean enabled(String endpoint, String tag) throws IOException {
    String value = link.get(endpoint, tag).get("enabled");
    if ("true".equalsIgnoreCase(value)) return true;
    if ("false".equalsIgnoreCase(value)) return false;
    throw new IOException("The headphones did not report a recognized " + tag + " state");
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
