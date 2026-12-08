package dev.jeremiah.zik2;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.ShortcutInfo;
import android.content.pm.ShortcutManager;
import android.graphics.drawable.Icon;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Explicit, read-only navigation entries. Opening a shortcut never writes headset settings. */
final class StudioShortcuts {
  static final String PROFILES = "dev.jeremiah.zik2.PROFILES";
  static final String NOISE = "dev.jeremiah.zik2.NOISE";
  static final String STAGE = "dev.jeremiah.zik2.STAGE";

  static void install(Activity owner) {
    ShortcutManager manager = owner.getSystemService(ShortcutManager.class);
    if (manager == null) return;
    String[] actions = {NOISE, PROFILES, STAGE};
    String[] labels = {"Noise control", "Saved profiles", "Soundstage"};
    try {
      Set<String> present = new HashSet<>();
      for (ShortcutInfo current : manager.getDynamicShortcuts()) present.add(current.getId());
      if (present.containsAll(java.util.Arrays.asList(actions))) return;
      List<ShortcutInfo> entries = new ArrayList<>();
      for (int i = 0; i < actions.length; i++) {
        Intent intent =
            new Intent(owner, MainActivity.class)
                .setAction(actions[i])
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        entries.add(
            new ShortcutInfo.Builder(owner, actions[i])
                .setShortLabel(labels[i])
                .setRank(i)
                .setIcon(Icon.createWithResource(owner, owner.getApplicationInfo().icon))
                .setIntent(intent)
                .build());
      }
      manager.setDynamicShortcuts(entries);
    } catch (IllegalStateException | SecurityException ignored) {
      // The launcher can be unavailable before the user unlocks their profile.
    }
  }

  private StudioShortcuts() {}
}
