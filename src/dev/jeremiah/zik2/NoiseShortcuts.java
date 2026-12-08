package dev.jeremiah.zik2;

import java.io.IOException;

/** Uses the same mode and power settings as the detail screen. */
final class NoiseShortcuts {
  static final Headset.Feature MODE = feature("noise_mode");
  static final Headset.Feature ENABLED = feature("noise_enabled");

  static final class State {
    final String mode;
    final String enabled;

    State(String mode, String enabled) {
      this.mode = mode;
      this.enabled = enabled;
    }
  }

  static State apply(Headset model, String requested) throws IOException {
    if ("off,0".equals(requested)) {
      // Some firmware remembers the last strength while the effect is off.
      String enabled = model.apply(ENABLED, choice(ENABLED, "false"));
      return new State(model.read(MODE), enabled);
    }
    if (!"true".equals(model.read(ENABLED))) {
      model.apply(ENABLED, choice(ENABLED, "true"));
    }
    String mode = model.apply(MODE, choice(MODE, requested));
    String enabled = model.read(ENABLED);
    if (!"true".equals(enabled)) throw new IOException("The headset reports noise control is off");
    return new State(mode, enabled);
  }

  private static Headset.Feature feature(String id) {
    for (Headset.Feature feature : Headset.features()) {
      if (feature.id.equals(id)) return feature;
    }
    throw new IllegalStateException("Missing headset feature " + id);
  }

  private static Headset.Choice choice(Headset.Feature feature, String id) {
    for (Headset.Choice choice : feature.choices) {
      if (choice.id.equals(id)) return choice;
    }
    throw new IllegalArgumentException("Unknown " + feature.label + " choice " + id);
  }

  private NoiseShortcuts() {}
}
