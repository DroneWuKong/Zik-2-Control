package dev.jeremiah.zik2;

import java.io.IOException;
import java.util.Map;
import java.util.regex.Pattern;

/** Read-only observations from an explicitly requested firmware inspection. */
final class FirmwareInfo {
  private static final String NOT_REPORTED = "Not reported";
  private static final String UNRECOGNIZED = "Unrecognized format";
  private static final Pattern VERSION = Pattern.compile("[vV]?[0-9]{1,4}(?:\\.[0-9]{1,4}){0,3}");
  private static final Pattern LANGUAGE = Pattern.compile("[a-z]{2,3}(?:[-_][A-Za-z]{2})?");
  private final String text;

  private FirmwareInfo(String text) {
    this.text = text;
  }

  static FirmwareInfo read(Headset.Link link) {
    StringBuilder text = new StringBuilder("Installed software");
    try {
      Map<String, String> software = link.get("/api/software/version/get", "software");
      String main = value(software, "sip6");
      if (main.isEmpty()) main = value(software, "version");
      text.append("\nMain firmware   ").append(version(main));
      text.append("\nPIC firmware   ").append(version(value(software, "pic")));
      text.append("\nVoice pack   ").append(voicePack(value(software, "tts")));
      if (main.matches("[vV]?2\\.[0-9]{2}")) {
        int minor = Integer.parseInt(main.substring(main.indexOf('.') + 1));
        if (minor < 5) text.append("\nParrot lists a newer Zik 2 release, 2.05.");
        else if (minor == 5) text.append("\nMatches Parrot’s listed Zik 2 release, 2.05.");
        else text.append("\nThis version is newer than Parrot’s listed Zik 2 release, 2.05.");
      }
    } catch (IOException e) {
      text.append('\n').append(readFailure(e));
    }
    text.append("\n\nOnboard preset");
    try {
      Map<String, String> preset = link.get("/api/audio/preset/current/get", "preset");
      String raw = value(preset, "id");
      if (raw.isEmpty()) text.append("\nActive ID   ").append(NOT_REPORTED);
      else if ("-1".equals(raw)) text.append("\nThe headset returned −1 for its active preset ID.");
      else if (!raw.matches("[0-9]{1,10}") || Long.parseLong(raw) > Integer.MAX_VALUE)
        text.append("\nActive ID   ").append(UNRECOGNIZED);
      else text.append("\nActive ID   ").append(Integer.parseInt(raw));
    } catch (IOException e) {
      text.append('\n').append(readFailure(e));
    }
    text.append("\n\nHeadset volume (raw)");
    try {
      Map<String, String> volume = link.get("/api/audio/volume/get", "volume");
      text.append('\n').append(rawVolume(value(volume, "value")));
    } catch (IOException e) {
      text.append('\n').append(readFailure(e));
    }
    return new FirmwareInfo(text.toString());
  }

  String report() {
    return text;
  }

  private static String value(Map<String, String> reply, String key) {
    String value = reply.get(key);
    return value == null ? "" : value.trim();
  }

  private static String version(String value) {
    if (value.isEmpty()) return NOT_REPORTED;
    return VERSION.matcher(value).matches() ? value : UNRECOGNIZED;
  }

  private static String voicePack(String value) {
    if (value.isEmpty() || value.equalsIgnoreCase("unknown")) return NOT_REPORTED;
    if (value.equalsIgnoreCase("none")) return "None";
    return LANGUAGE.matcher(value).matches() ? value : UNRECOGNIZED;
  }

  private static String readFailure(IOException e) {
    // A rejected request does not establish the reason or what the entire firmware supports.
    return e instanceof ZikProtocol.Rejected ? "Headset declined this query" : "Could not read";
  }

  private static String rawVolume(String value) {
    if (value.isEmpty()) return NOT_REPORTED;
    if ("-1".equals(value)) return "Unavailable";
    // The legacy client reads this attribute as a raw unsigned integer.
    if (!value.matches("[0-9]{1,10}")) return UNRECOGNIZED;
    long number = Long.parseLong(value);
    return number <= 0xffffffffL ? Long.toString(number) : UNRECOGNIZED;
  }
}
