package dev.jeremiah.zik2;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Toast;
import java.io.IOException;
import java.util.Iterator;
import org.json.JSONException;
import org.json.JSONObject;

/** Named local profiles reuse the original setting keys, with an optional explicit EQ draft. */
final class ProducerProfiles {
  static final String CURVE = "parametric_curve";

  interface CurveWriter {
    void set(String argument) throws IOException;
  }

  private ProducerProfiles() {}

  static boolean isSound(Headset.Feature f) {
    return f.id.startsWith("noise_")
        || f.id.startsWith("eq_")
        || f.id.equals("thumb")
        || f.id.startsWith("concert_");
  }

  static boolean hasCurve(JSONObject profile) {
    return profile.has(CURVE);
  }

  static SharedPreferences store(Context context, boolean demo) {
    return context.getSharedPreferences(
        demo ? "demo-sound-profiles" : "sound-profiles", Context.MODE_PRIVATE);
  }

  static String canonicalCurve(String value) throws IOException {
    try {
      return Parametric.encode(Parametric.rows(value));
    } catch (IllegalArgumentException e) {
      throw new IOException("Invalid five-band EQ. " + e.getMessage(), e);
    }
  }

  private static String savedCurve(Context context, boolean demo, String deviceKey) {
    SharedPreferences drafts =
        context.getSharedPreferences(
            demo ? "parametric-demo" : "parametric-drafts", Context.MODE_PRIVATE);
    Object draft = drafts.getAll().get(deviceKey);
    if (!(draft instanceof String)) return null;
    try {
      return canonicalCurve((String) draft);
    } catch (IOException invalid) {
      return null;
    }
  }

  static String cleanName(String value) throws IOException {
    if (value == null || value.trim().isEmpty()) throw new IOException("Enter a profile name");
    for (int i = 0; i < value.length(); i++) {
      if (Character.isISOControl(value.charAt(i)))
        throw new IOException("Use a single-line profile name");
    }
    return value;
  }

  static JSONObject checked(JSONObject profile) throws IOException {
    if (profile.length() == 0) throw new IOException("The profile contains no sound settings");
    if (profile.has("thumb") && hasCurve(profile))
      throw new IOException("Choose either the sound wheel or the five-band EQ for this profile");
    JSONObject clean = new JSONObject();
    try {
      for (Iterator<String> keys = profile.keys(); keys.hasNext(); ) {
        String key = keys.next();
        Object raw = profile.get(key);
        if (!(raw instanceof String)) throw new IOException("Invalid value for " + key);
        String value = (String) raw;
        if (CURVE.equals(key)) {
          clean.put(key, canonicalCurve(value));
          continue;
        }
        Headset.Choice choice = null;
        for (Headset.Feature f : Headset.features()) {
          if (f.id.equals(key) && isSound(f)) {
            choice = Headset.choiceFor(f, value);
            break;
          }
        }
        if (choice == null) throw new IOException("Unknown sound setting or value for " + key);
        clean.put(key, choice.id);
      }
    } catch (JSONException e) {
      throw new IOException("Invalid profile", e);
    }
    return clean;
  }

  static JSONObject capture(JSONObject settings, String explicitDraft) throws IOException {
    try {
      JSONObject snapshot = new JSONObject(settings.toString());
      if (explicitDraft != null) {
        snapshot.remove("thumb");
        snapshot.put(CURVE, canonicalCurve(explicitDraft));
      }
      return checked(snapshot);
    } catch (JSONException e) {
      throw new IOException("Could not capture the sound settings", e);
    }
  }

  static int apply(JSONObject stored, Headset headset, CurveWriter writer) throws IOException {
    JSONObject clean = checked(stored);
    int completed = 0;
    try {
      for (int pass = 0; pass < 2; pass++) {
        if (pass == 1 && hasCurve(clean)) {
          writer.set(clean.getString(CURVE));
          completed++;
        }
        // Some edits turn an effect on. Restore all enable flags after the sound parameters.
        for (Headset.Feature f : Headset.features()) {
          if (!clean.has(f.id) || f.id.endsWith("_enabled") != (pass == 1)) continue;
          Headset.Choice choice = Headset.choiceFor(f, clean.getString(f.id));
          headset.apply(f, choice);
          completed++;
        }
      }
    } catch (IOException | JSONException e) {
      throw new IOException(
          completed + " settings applied before the profile stopped. " + e.getMessage(), e);
    }
    return completed;
  }

  static void save(
      Activity context,
      SharedPreferences profiles,
      JSONObject settings,
      boolean demo,
      String deviceKey,
      Runnable updated) {
    String draft = savedCurve(context, demo, deviceKey);
    if (settings.length() == 0 && draft == null) {
      Toast.makeText(context, "Read the sound settings first", Toast.LENGTH_SHORT).show();
      return;
    }
    LinearLayout form = new LinearLayout(context);
    form.setOrientation(LinearLayout.VERTICAL);
    int pad = Math.round(20 * context.getResources().getDisplayMetrics().density);
    form.setPadding(pad, 0, pad, 0);
    EditText name = new EditText(context);
    name.setSingleLine(true);
    name.setHint("Profile name");
    form.addView(name);
    CheckBox include = new CheckBox(context);
    if (draft != null) {
      include.setText("Use my saved five-band EQ draft");
      include.setChecked(false);
      form.addView(include);
    }
    AlertDialog dialog =
        new AlertDialog.Builder(context)
            .setTitle("Save sound profile")
            .setMessage(
                draft == null
                    ? settings.length() + " recognized sound settings will be saved."
                    : "Include the saved draft to recall those five bands in place of the sound"
                          + " wheel.")
            .setView(form)
            .setPositiveButton("Save", null)
            .setNegativeButton("Cancel", null)
            .create();
    dialog.setOnShowListener(
        ignored ->
            dialog
                .getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(
                    v -> {
                      String key = name.getText().toString().trim();
                      final JSONObject snap;
                      try {
                        cleanName(key);
                        snap = capture(settings, include.isChecked() ? draft : null);
                      } catch (IOException invalid) {
                        name.setError(invalid.getMessage());
                        return;
                      }
                      Runnable commit =
                          () -> {
                            profiles.edit().putString(key, snap.toString()).apply();
                            updated.run();
                          };
                      dialog.dismiss();
                      if (profiles.contains(key)) {
                        new AlertDialog.Builder(context)
                            .setTitle("Replace “" + key + "”?")
                            .setPositiveButton("Replace", (d, w) -> commit.run())
                            .setNegativeButton("Cancel", null)
                            .show();
                      } else commit.run();
                    }));
    dialog.show();
  }
}
