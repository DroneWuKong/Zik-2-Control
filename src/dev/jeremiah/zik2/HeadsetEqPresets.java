package dev.jeremiah.zik2;

import android.content.Context;
import android.content.SharedPreferences;
import java.io.IOException;
import java.util.UUID;

/** Per-headset shortcuts for the two built-in EQ curves. */
final class HeadsetEqPresets {
  static final String[] NAMES = {"Reference", "Gentle bass"};
  private static final String[] CURVES = {
    "80,180,900,2500,8000,0.8,1,1,1,0.8,0,0,0,0,0", "80,180,900,2500,8000,0.8,1,1,1,0.8,3,0,0,0,0"
  };
  private static final String DEMO_PROCESS = UUID.randomUUID().toString();
  private final Headset.Link link;
  private final SharedPreferences prefs;
  private final String devicePrefix;

  HeadsetEqPresets(Context context, Headset.Link link, boolean demo, String deviceKey) {
    this.link = link;
    // Keep the 0.9.3 store and per-device curve slots so existing headset IDs remain usable.
    prefs =
        context.getSharedPreferences(
            demo ? "demo-onboard-preset-test" : "onboard-preset-test", Context.MODE_PRIVATE);
    if (demo && !DEMO_PROCESS.equals(prefs.getString("run", "")))
      prefs.edit().clear().putString("run", DEMO_PROCESS).apply();
    devicePrefix = (demo ? "demo" : "device/" + deviceKey) + "/";
  }

  int savedId(int curve) {
    return prefs.getInt(devicePrefix + curve + "/id", 0);
  }

  String pending(int curve) {
    return prefs.getString(devicePrefix + curve + "/pending", "");
  }

  String save(int curve, String priorPending) throws IOException {
    String prefix = devicePrefix + curve + "/";
    String name =
        "Zik-"
            + NAMES[curve].replace(' ', '-')
            + "-"
            + UUID.randomUUID().toString().substring(0, 6);
    synchronized (prefs) {
      if (savedId(curve) > 0 || !priorPending.equals(pending(curve)))
        throw new IOException("The saved preset changed. Open Headset EQ presets again.");
      if (!prefs.edit().putString(prefix + "pending", name).commit())
        throw new IOException("Couldn’t record the new preset on this phone.");
      OnboardPreset.Receipt receipt;
      try {
        receipt = OnboardPreset.create(link, name, CURVES[curve]);
      } catch (OnboardPreset.Unconfirmed e) {
        // Preserve the pending name so another attempt needs an explicit duplicate warning.
        throw e;
      } catch (IOException e) {
        prefs.edit().remove(prefix + "pending").commit();
        throw e;
      }
      boolean stored =
          prefs
              .edit()
              .remove(prefix + "pending")
              .putInt(prefix + "id", receipt.id)
              .putString(prefix + "name", name)
              .commit();
      if (!stored)
        return "The headset saved preset #"
            + receipt.id
            + ". Its shortcut could not be stored on this phone.";
      return NAMES[curve]
          + " saved as preset #"
          + receipt.id
          + (receipt.active ? " and active." : ". Active selection unconfirmed.");
    }
  }
}
