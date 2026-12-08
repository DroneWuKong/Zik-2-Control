package dev.jeremiah.zik2;

import java.io.IOException;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

/** In-memory control connection. A shared bank represents one simulated headset across reconnects. */
public final class DemoLink implements Headset.Link {
  private final Map<String, String> values = new HashMap<String, String>();
  private final PresetBank bank;

  static final class PresetBank {
    final Map<Integer, Map<String, String>> presets = new HashMap<>();
    int current = 7, counter = 12, nextId = 8;
  }

  public DemoLink() {
    this(new PresetBank());
  }

  DemoLink(PresetBank bank) {
    this.bank = bank;
    values.put("noise_control.enabled", "true");
    values.put("noise_control.type", "anc");
    values.put("noise_control.value", "1");
    values.put("noise_control.phone_mode", "aoc");
    values.put("noise_control.phone_mode_value", "1");
    values.put("smart_audio_tune.enabled", "false");
    values.put("equalizer.enabled", "true");
    values.put("thumb_equalizer.r", "0");
    values.put("thumb_equalizer.theta", "0");
    values.put("sound_effect.enabled", "false");
    values.put("sound_effect.room_size", "living");
    values.put("sound_effect.angle", "90");
    values.put("head_detection.enabled", "true");
    values.put("auto_connection.enabled", "true");
    values.put("auto_power_off.value", "15");
    values.put("metadata.title", "Studio demo");
    values.put("metadata.artist", "Zik 2 Control");
    values.put("metadata.album", "Sound studio");
    values.put("metadata.genre", "Instrumental");
    values.put("metadata.playing", "true");
    values.put("source.type", "a2dp");
    values.put("preset.id", Integer.toString(bank.current));
    values.put("preset.bypass", "false");
    values.put("preset.counter", Integer.toString(bank.counter));
    values.put("battery.percent", "72");
    values.put("battery.state", "in_use");
    values.put("software.sip6", "2.05");
    values.put("software.pic", "3");
    values.put("volume.value", "365");
    values.put("software.tts", "en-GB");
    values.put("bluetooth.friendlyname", "Parrot Zik 2.0");
    values.put("tts.enabled", "false");
    values.put("flight_mode.enabled", "false");
    values.put("parametric.draft", Parametric.FLAT);
    if (bank.presets.isEmpty()) bank.presets.put(bank.current, presetValues());
    values.putAll(bank.presets.get(bank.current));
  }

  private Map<String, String> presetValues() {
    Map<String, String> saved = new HashMap<>();
    for (String field : new String[] {"parametric.draft", "equalizer.enabled",
        "sound_effect.enabled", "sound_effect.room_size", "sound_effect.angle"}) {
      saved.put(field, values.get(field));
    }
    return saved;
  }

  /** Change the simulated track on the same serial worker used by headset reads. */
  void setDemoTrack(Map<String, String> track) {
    for (String key : new String[] {"title", "artist", "album", "genre", "playing"})
      values.put("metadata." + key, track.get(key));
  }

  @Override
  public Map<String, String> get(String endpoint, String tag) throws IOException {
    String[] keys;
    String expected;
    switch (endpoint) {
      case "/api/audio/track/metadata/get":
        expected = "metadata";
        keys = new String[] {"title", "artist", "album", "genre", "playing"};
        break;
      case "/api/audio/source/get":
        expected = "source";
        keys = new String[] {"type"};
        break;
      case "/api/audio/preset/current/get":
        expected = "preset";
        keys = new String[] {"id"};
        break;
      case "/api/audio/preset/bypass/get":
        expected = "preset";
        keys = new String[] {"bypass"};
        break;
      case "/api/audio/preset/counter/get":
        expected = "preset";
        keys = new String[] {"counter"};
        break;
      case "/api/system/battery/get":
        expected = "battery";
        keys = new String[] {"percent", "state"};
        break;
      case "/api/bluetooth/friendlyname/get":
        expected = "bluetooth";
        keys = new String[] {"friendlyname"};
        break;
      case "/api/software/tts/get":
        expected = "tts";
        keys = new String[] {"enabled"};
        break;
      case "/api/flight_mode/get":
        expected = "flight_mode";
        keys = new String[] {"enabled"};
        break;
      case "/api/software/version/get":
        expected = "software";
        keys = new String[] {"sip6", "pic", "tts"};
        break;
      case "/api/audio/volume/get":
        expected = "volume";
        keys = new String[] {"value"};
        break;
      case "/api/audio/noise_control/phone_mode/get":
        expected = "noise_control";
        keys = new String[] {"phone_mode", "phone_mode_value"};
        break;
      case "/api/audio/smart_audio_tune/get":
        expected = "smart_audio_tune";
        keys = new String[] {"enabled"};
        break;
      case "/api/audio/noise_control/get":
        expected = "noise_control";
        keys = new String[] {"type", "value"};
        break;
      case "/api/audio/thumb_equalizer/value/get":
        expected = "thumb_equalizer";
        keys = new String[] {"r", "theta"};
        break;
      case "/api/audio/sound_effect/get":
        expected = "sound_effect";
        keys = new String[] {"angle", "room_size", "enabled"};
        break;
      case "/api/system/auto_power_off/get":
        expected = "auto_power_off";
        keys = new String[] {"value"};
        break;
      default:
        expected = toggleTag(endpoint, "/get");
        keys = new String[] {"enabled"};
    }
    if (!expected.equals(tag)) throw new IOException("Unexpected tag " + tag + " for " + endpoint);
    Map<String, String> response = new HashMap<String, String>();
    for (String key : keys) response.put(key, values.get(tag + "." + key));
    return response;
  }

  @Override
  public void activatePreset(int id) throws IOException {
    Map<String, String> stored = bank.presets.get(id);
    if (stored == null) throw new IOException("This preset is unavailable on the demo headset");
    bank.current = id;
    values.putAll(stored);
    values.put("preset.id", Integer.toString(id));
  }

  @Override
  public Map<String, String> saveNewPreset(String name) throws IOException {
    OnboardPreset.query(name);
    int id = bank.nextId++;
    Map<String, String> state = presetValues();
    state.put("preset.name", name);
    bank.presets.put(id, state);
    activatePreset(id);
    values.put("preset.counter", Integer.toString(++bank.counter));
    Map<String, String> reply = new HashMap<>();
    reply.put("id", values.get("preset.id"));
    reply.put("counter", values.get("preset.counter"));
    return reply;
  }

  @Override
  public void set(String endpoint, String argument) throws IOException {
    switch (endpoint) {
      case Parametric.ENDPOINT:
        values.put("parametric.draft", Parametric.encode(Parametric.rows(argument)));
        break;
      case "/api/bluetooth/friendlyname/set":
        values.put("bluetooth.friendlyname", HeadsetInspector.checkedName(argument));
        break;
      case "/api/audio/preset/bypass/set":
        if (!"true".equals(argument) && !"false".equals(argument)) {
          throw new IOException("Expected a boolean preset bypass state");
        }
        values.put("preset.bypass", argument);
        break;
      case "/api/audio/smart_audio_tune/set":
        values.put("smart_audio_tune.enabled", argument);
        break;
      case "/api/audio/noise_control/phone_mode/set":
      case "/api/audio/noise_control/set":
        {
          String[] mode = argument.split("&value=", -1);
          if (mode.length != 2) throw new IOException("Invalid noise control arguments");
          if (endpoint.endsWith("/phone_mode/set")) {
            values.put("noise_control.phone_mode", mode[0]);
            values.put("noise_control.phone_mode_value", mode[1]);
            break;
          }
          values.put("noise_control.type", mode[0]);
          values.put("noise_control.value", mode[1]);
          values.put("noise_control.enabled", Boolean.toString(!"off".equals(mode[0])));
          break;
        }
      case "/api/audio/thumb_equalizer/value/set":
        {
          String[] bands = argument.split(",", -1);
          if (bands.length != 7) throw new IOException("Expected five gains and two coordinates");
          int[] position = ThumbWheel.parse(bands[5] + "," + bands[6]);
          if (position == null) throw new IOException("Invalid EQ wheel coordinates");
          float[] gains = ThumbWheel.gains(position[0], position[1]);
          try {
            for (int i = 0; i < gains.length; i++) {
              if (Float.parseFloat(bands[i]) != gains[i]) {
                throw new IOException("Unexpected gain for EQ wheel band " + (i + 1));
              }
            }
          } catch (NumberFormatException invalid) {
            throw new IOException("Invalid EQ wheel gain", invalid);
          }
          values.put("thumb_equalizer.r", Integer.toString(position[0]));
          values.put("thumb_equalizer.theta", Integer.toString(position[1]));
          break;
        }
      case "/api/audio/sound_effect/angle/set":
        values.put("sound_effect.angle", argument);
        break;
      case "/api/audio/sound_effect/room_size/set":
        values.put("sound_effect.room_size", argument);
        break;
      case "/api/system/auto_power_off/set":
        values.put("auto_power_off.value", argument);
        break;
      default:
        if (!Arrays.asList("true", "false").contains(argument))
          throw new IOException("Expected switch state");
        values.put(toggleTag(endpoint, "/set") + ".enabled", argument);
    }
  }

  @Override
  public void action(String endpoint) throws IOException {
    switch (endpoint) {
      case "/api/software/tts/enable":
        values.put("tts.enabled", "true");
        return;
      case "/api/software/tts/disable":
        values.put("tts.enabled", "false");
        return;
      case "/api/flight_mode/enable":
        values.put("flight_mode.enabled", "true");
        return;
      case "/api/flight_mode/disable":
        values.put("flight_mode.enabled", "false");
        return;
      default:
        throw new IOException("Unknown device action");
    }
  }

  private static String toggleTag(String endpoint, String operation) throws IOException {
    if (!endpoint.endsWith("/enabled" + operation))
      throw new IOException("Unknown endpoint " + endpoint);
    String path =
        endpoint.substring(0, endpoint.length() - operation.length() - "/enabled".length());
    switch (path) {
      case "/api/audio/noise_control":
        return "noise_control";
      case "/api/audio/equalizer":
        return "equalizer";
      case "/api/audio/sound_effect":
        return "sound_effect";
      case "/api/system/head_detection":
        return "head_detection";
      case "/api/system/auto_connection":
        return "auto_connection";
      default:
        throw new IOException("Unknown switch " + endpoint);
    }
  }
}
