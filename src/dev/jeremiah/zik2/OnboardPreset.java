package dev.jeremiah.zik2;

import java.io.IOException;
import java.util.Map;

/** The owner's explicit, create-only variant of the Zik 2 Producer save. */
final class OnboardPreset {
  static final String SAVE = "/api/audio/preset/save";
  private static final String CURRENT = "/api/audio/preset/current/get";
  private static final Headset.Feature EQ = Soundstage.feature("eq_enabled");

  static final class Receipt {
    final int id, counter, previous;
    final boolean active;

    Receipt(int id, int counter, int previous, boolean active) {
      this.id = id;
      this.counter = counter;
      this.previous = previous;
      this.active = active;
    }
  }

  /** A save was attempted. A second save might create a duplicate. */
  static final class Unconfirmed extends IOException {
    Unconfirmed(String message, IOException cause) {
      super(message, cause);
    }
  }

  static String query(String name) throws IOException {
    if (name == null || !name.matches("[A-Za-z0-9][A-Za-z0-9 _-]{0,31}"))
      throw new IOException("Use 1–32 letters, numbers, spaces, hyphens or underscores for the test name");
    // PresetConfig.toZikStringSave in Parrot 1.91 sends id only when editing.
    return "?name=" + name
        + "&album=&link_album=0&artist=&link_artist=0&genre=&link_genre=0&song=&link_song=0";
  }

  static boolean supported(String main) {
    return main != null && main.trim().matches("[vV]?2\\.0[15]");
  }

  static Receipt create(Headset.Link link, String name, String curve) throws IOException {
    query(name);
    try {
      if (curve == null) throw new IllegalArgumentException();
      curve = Parametric.encode(Parametric.rows(curve));
    } catch (IllegalArgumentException invalid) {
      throw new IOException("The five-band preset curve is invalid", invalid);
    }
    Headset headset = new Headset(link);
    if (!supported(headset.firmware()))
      throw new IOException("This preset test needs a 2.01 or 2.05 firmware reading");
    String previous = link.get(CURRENT, "preset").get("id");
    int oldId = nonnegative(previous);
    if (oldId < 0 && !"-1".equals(previous)) throw new IOException("Could not read the starting preset ID");

    try {
      headset.setParametricCurve(curve);
      headset.apply(EQ, Headset.choiceFor(EQ, "true"));
    } catch (IOException failure) {
      throw new IOException("EQ setup was incomplete. No preset save was sent.", failure);
    }
    Map<String, String> reply;
    try {
      reply = link.saveNewPreset(name);
    } catch (ZikProtocol.Rejected rejected) {
      throw new IOException("The headset declined the preset save. The EQ adjustment may still be active.", rejected);
    } catch (IOException lost) {
      throw new Unconfirmed("The save reply was unavailable. Reconnect and read the headset before another save.", lost);
    }
    int assigned = nonnegative(reply.get("id"));
    if (assigned <= 0 || assigned == oldId) {
      throw new Unconfirmed("The save reply did not identify a new positive ID. Read the headset before saving again.", null);
    }
    int counter = nonnegative(reply.get("counter"));
    // Keep the ID from the save even if an independent read times out or another preset is active.
    // A later current/get alone cannot establish which name the device saved.
    boolean active;
    try {
      active = nonnegative(link.get(CURRENT, "preset").get("id")) == assigned;
    } catch (IOException unavailable) {
      active = false;
    }
    return new Receipt(assigned, counter, oldId, active);
  }

  private static int nonnegative(String raw) {
    if (raw == null || !raw.matches("[0-9]{1,10}")) return -1;
    try {
      return Integer.parseInt(raw);
    } catch (NumberFormatException outsideRange) {
      return -1;
    }
  }

  private OnboardPreset() {}
}
