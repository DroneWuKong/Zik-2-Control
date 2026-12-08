package dev.jeremiah.zik2;

import java.io.IOException;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/** Local controls supported by the Parrot Zik 2.0 command service. */
public final class Headset {
  public interface Link {
    Map<String, String> get(String endpoint, String tag) throws IOException;

    void set(String endpoint, String argument) throws IOException;

    default void activatePreset(int id) throws IOException {
      throw new IOException("This connection does not support headset preset recall");
    }

    default Map<String, String> saveNewPreset(String name) throws IOException {
      throw new IOException("This connection does not support onboard preset creation");
    }

    default void action(String endpoint) throws IOException {
      throw new IOException("This connection does not support device actions");
    }
  }

  public static final class Choice {
    public final String id;
    public final String label;
    private final String argument;

    private Choice(String id, String label, String argument) {
      this.id = id;
      this.label = label;
      this.argument = argument;
    }

    @Override
    public String toString() {
      return label;
    }
  }

  public static final class Feature {
    public final String id;
    public final String label;
    public final List<Choice> choices;
    private final String query;
    private final String setter;
    private final String tag;
    private final String attribute;

    private Feature(
        String id,
        String label,
        String query,
        String setter,
        String tag,
        String attribute,
        List<Choice> choices) {
      this.id = id;
      this.label = label;
      this.query = "/api/" + query + "/get";
      this.setter = "/api/" + setter + "/set";
      this.tag = tag;
      this.attribute = attribute;
      this.choices = choices;
    }
  }

  private static Choice choice(String id, String label) {
    return new Choice(id, label, id);
  }

  private static List<Choice> options(Choice... choices) {
    return Collections.unmodifiableList(Arrays.asList(choices));
  }

  private static final List<Choice> SWITCH = options(choice("false", "Off"), choice("true", "On"));

  private static Feature toggle(String id, String label, String key, String tag) {
    return new Feature(id, label, key, key, tag, "enabled", SWITCH);
  }

  private static Choice noise(String type, int level, String label) {
    return new Choice(type + "," + level, label, type + "&value=" + level);
  }

  private static Choice thumb(int radius, int angle, String label) {
    return new Choice(ThumbWheel.id(radius, angle), label, ThumbWheel.argument(radius, angle));
  }

  private static final Feature NOISE_MODE =
      new Feature(
          "noise_mode",
          "Noise control mode",
          "audio/noise_control",
          "audio/noise_control",
          "noise_control",
          "type",
          options(
              noise("anc", 2, "Maximum cancellation"),
              noise("anc", 1, "Cancellation"),
              noise("off", 0, "Off"),
              noise("aoc", 1, "Street mode"),
              noise("aoc", 2, "Maximum street mode")));

  private static final Feature PHONE_NOISE =
      new Feature(
          "noise_phone_mode",
          "Noise control during calls",
          "audio/noise_control/phone_mode",
          "audio/noise_control/phone_mode",
          "noise_control",
          "phone_mode",
          NOISE_MODE.choices);

  private static final Feature THUMB =
      new Feature(
          "thumb",
          "EQ profile",
          "audio/thumb_equalizer/value",
          "audio/thumb_equalizer/value",
          "thumb_equalizer",
          "r",
          options(
              thumb(0, 0, "Flat"),
              thumb(50, 0, "Treble lift"),
              thumb(50, 60, "Upper-mid lift"),
              thumb(50, 120, "Midrange lift"),
              thumb(50, 180, "Bass lift"),
              thumb(50, 240, "Bass and treble lift"),
              thumb(50, 300, "Midrange scoop")));

  private static final List<Feature> FEATURES =
      Collections.unmodifiableList(
          Arrays.asList(
              toggle(
                  "noise_enabled", "Noise control", "audio/noise_control/enabled", "noise_control"),
              NOISE_MODE,
              PHONE_NOISE,
              toggle("eq_enabled", "Equalizer", "audio/equalizer/enabled", "equalizer"),
              THUMB,
              toggle(
                  "eq_smart_tune",
                  "Smart Audio Tuning",
                  "audio/smart_audio_tune",
                  "smart_audio_tune"),
              toggle(
                  "concert_enabled", "Concert Hall", "audio/sound_effect/enabled", "sound_effect"),
              new Feature(
                  "concert_room",
                  "Room",
                  "audio/sound_effect",
                  "audio/sound_effect/room_size",
                  "sound_effect",
                  "room_size",
                  options(
                      choice("silent", "Silent room"),
                      choice("living", "Living room"),
                      choice("jazz", "Jazz club"),
                      choice("concert", "Concert hall"))),
              new Feature(
                  "concert_angle",
                  "Speaker angle",
                  "audio/sound_effect",
                  "audio/sound_effect/angle",
                  "sound_effect",
                  "angle",
                  options(
                      choice("30", "30°"),
                      choice("60", "60°"),
                      choice("90", "90°"),
                      choice("120", "120°"),
                      choice("150", "150°"),
                      choice("180", "180°"))),
              toggle(
                  "head_detection",
                  "Head detection",
                  "system/head_detection/enabled",
                  "head_detection"),
              toggle(
                  "auto_connect",
                  "Bluetooth auto-connect",
                  "system/auto_connection/enabled",
                  "auto_connection"),
              new Feature(
                  "auto_off",
                  "Auto power off",
                  "system/auto_power_off",
                  "system/auto_power_off",
                  "auto_power_off",
                  "value",
                  options(
                      choice("0", "Never"),
                      choice("5", "5 minutes"),
                      choice("10", "10 minutes"),
                      choice("15", "15 minutes"),
                      choice("30", "30 minutes"),
                      choice("60", "60 minutes")))));

  private final Link link;

  public Headset(Link link) {
    this.link = link;
  }

  public static List<Feature> features() {
    return FEATURES;
  }

  /** The stock 1.91 app sends its app_version_name resource over the control channel. */
  void announceClientVersion() throws IOException {
    link.set("/api/appli_version/set", "1.71");
  }

  public String battery() throws IOException {
    Map<String, String> data = link.get("/api/system/battery/get", "battery");
    String state = data.get("state");
    String status =
        "charging".equals(state) ? "Charging" : "charged".equals(state) ? "Charged" : "";
    String percent = data.get("percent");
    try {
      int level = Integer.parseInt(percent);
      if (level >= 0 && level <= 100) return level + "%" + (status.isEmpty() ? "" : " · " + status);
    } catch (NumberFormatException ignored) {
      // Firmware can report a charging state without a valid percentage.
    }
    if (!status.isEmpty()) return status;
    if ("in_use".equals(state)) return "In use";
    return "Level unavailable";
  }

  public String firmware() throws IOException {
    Map<String, String> data = link.get("/api/software/version/get", "software");
    String sip = data.get("sip6");
    if (sip != null && !sip.isEmpty()) return sip;
    return required(data, "version");
  }

  /** Reads actual state, including custom thumb positions set by another controller. */
  public String read(Feature feature) throws IOException {
    Map<String, String> data = link.get(feature.query, feature.tag);
    String value = required(data, feature.attribute);
    if (feature == NOISE_MODE || feature == PHONE_NOISE) {
      if ("off".equals(value)) return "off,0";
      return value + "," + required(data, feature == PHONE_NOISE ? "phone_mode_value" : "value");
    }
    if (feature == THUMB) {
      if ("0".equals(value)) return "0,0";
      String angle = required(data, "theta");
      int[] position = ThumbWheel.parse(value + "," + ("360".equals(angle) ? "0" : angle));
      if (position == null) throw new IOException("Invalid EQ wheel position from headphones");
      return ThumbWheel.id(position[0], position[1]);
    }
    return value;
  }

  /** Resolves a saved setting. Custom tone wheel positions can also be saved and restored. */
  public static Choice choiceFor(Feature feature, String id) {
    for (Choice choice : feature.choices) {
      if (choice.id.equals(id)) return choice;
    }
    if (feature == THUMB) {
      int[] position = ThumbWheel.parse(id);
      if (position != null) {
        return thumb(position[0], position[1], position[0] + "% · " + position[1] + "°");
      }
    }
    return null;
  }

  /** Writes a choice, then requires independent readback of its actual value. */
  public String apply(Feature feature, Choice choice) throws IOException {
    if (choice == null
        || (!feature.choices.contains(choice)
            && (feature != THUMB || ThumbWheel.parse(choice.id) == null))) {
      throw new IllegalArgumentException("Unknown choice for " + feature.label);
    }
    link.set(feature.setter, choice.argument);
    String actual = read(feature);
    if (!choice.id.equals(actual)) {
      throw new IOException(
          feature.label + " read back as " + actual + " after requesting " + choice.label);
    }
    return actual;
  }

  public void setParametricCurve(String argument) throws IOException {
    link.set(Parametric.ENDPOINT, Parametric.encode(Parametric.rows(argument)));
  }

  public String readThumb() throws IOException {
    return read(THUMB);
  }

  public String setThumb(int radius, int angle) throws IOException {
    return apply(THUMB, choiceFor(THUMB, ThumbWheel.id(radius, angle)));
  }

  private static String required(Map<String, String> values, String key) throws IOException {
    String value = values.get(key);
    if (value == null || value.isEmpty()) throw new IOException("The headphones omitted " + key);
    return value;
  }
}
