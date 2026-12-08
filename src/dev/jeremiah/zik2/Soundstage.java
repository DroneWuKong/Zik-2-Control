package dev.jeremiah.zik2;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;

/** The room, stereo angle and enable switch exposed by the Zik 2 sound-effect service. */
final class Soundstage {
  static final Headset.Feature ROOM = feature("concert_room");
  static final Headset.Feature ANGLE = feature("concert_angle");
  static final Headset.Feature ENABLED = feature("concert_enabled");

  static Headset.Feature feature(String id) {
    for (Headset.Feature item : Headset.features()) if (id.equals(item.id)) return item;
    throw new IllegalArgumentException(id);
  }

  static boolean recognized(Map<String, String> state) {
    return Headset.choiceFor(ROOM, state.get(ROOM.id)) != null
        && Headset.choiceFor(ANGLE, state.get(ANGLE.id)) != null
        && Headset.choiceFor(ENABLED, state.get(ENABLED.id)) != null;
  }

  static Map<String, String> apply(Headset model, String room, String angle, boolean enabled)
      throws IOException {
    Headset.Choice targetRoom = Headset.choiceFor(ROOM, room);
    Headset.Choice targetAngle = Headset.choiceFor(ANGLE, angle);
    if (targetRoom == null || targetAngle == null)
      throw new IOException("Unknown room or speaker angle");
    Map<String, String> actual = new LinkedHashMap<>();
    // Read the headset again in case it changed while the user was adjusting the preview.
    for (Headset.Feature part : new Headset.Feature[] {ROOM, ANGLE}) {
      Headset.Choice target = part == ROOM ? targetRoom : targetAngle;
      String before = model.read(part);
      actual.put(part.id, target.id.equals(before) ? before : model.apply(part, target));
    }
    String on = Boolean.toString(enabled);
    String after = model.read(ENABLED);
    actual.put(
        ENABLED.id,
        on.equals(after) ? after : model.apply(ENABLED, Headset.choiceFor(ENABLED, on)));
    return actual;
  }

  private Soundstage() {}
}
