package dev.jeremiah.zik2;

import java.io.IOException;

/** Recalls an existing preset identified by a previous reading from this headset. */
final class PresetRecall {
  private final Headset.Link link;

  PresetRecall(Headset.Link link) {
    this.link = link;
  }

  int current() throws IOException {
    String value = link.get("/api/audio/preset/current/get", "preset").get("id");
    if (value == null || value.isEmpty() || "0".equals(value) || "-1".equals(value)) {
      throw new IOException("The headset reported no active preset ID");
    }
    if (value.matches("[0-9]{1,10}")) {
      try {
        int id = Integer.parseInt(value);
        if (id > 0) return id;
      } catch (NumberFormatException ignored) {
        // An out-of-range headset ID cannot be recalled by the original client.
      }
    }
    throw new IOException("The headset returned an invalid preset ID");
  }

  void activate(int observedId) throws IOException {
    if (observedId <= 0) throw new IOException("Expected a positive headset preset ID");
    link.activatePreset(observedId);
    if (current() != observedId)
      throw new IOException("The headset reported a different active preset");
  }
}
