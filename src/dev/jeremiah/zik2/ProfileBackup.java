package dev.jeremiah.zik2;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.util.JsonReader;
import android.util.JsonToken;
import android.widget.Toast;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Local profile transfers through Android's document picker. */
final class ProfileBackup {
  private static final String FORMAT = "zik2-control.profiles";
  private static final int VERSION = 1;
  static final int MAX_BYTES = 1024 * 1024;
  static final int MAX_PROFILES = 512;
  private static final int IMPORT_LIVE = 18740, IMPORT_DEMO = 18741;
  private static final int EXPORT_LIVE = 18742, EXPORT_DEMO = 18743;

  private ProfileBackup() {}

  static void startExport(Activity activity, boolean demo) {
    Intent save =
        new Intent(Intent.ACTION_CREATE_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType("application/json")
            .putExtra(
                Intent.EXTRA_TITLE, demo ? "Zik-2-demo-profiles.json" : "Zik-2-profiles.json");
    start(activity, save, demo ? EXPORT_DEMO : EXPORT_LIVE);
  }

  static void startImport(Activity activity, boolean demo) {
    Intent open =
        new Intent(Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType("*/*");
    start(activity, open, demo ? IMPORT_DEMO : IMPORT_LIVE);
  }

  private static void start(Activity activity, Intent intent, int request) {
    try {
      activity.startActivityForResult(intent, request);
    } catch (ActivityNotFoundException unavailable) {
      toast(activity, "Android’s file picker is unavailable.");
    }
  }

  static boolean handle(
      Activity activity, int request, int resultCode, Intent data, Runnable updated) {
    if (request < IMPORT_LIVE || request > EXPORT_DEMO) return false;
    if (resultCode != Activity.RESULT_OK || data == null || data.getData() == null) return true;
    Uri uri = data.getData();
    if (!"content".equals(uri.getScheme())) {
      toast(activity, "Choose a document in Android’s file picker.");
      return true;
    }
    boolean importing = request == IMPORT_LIVE || request == IMPORT_DEMO;
    boolean demo = request == IMPORT_DEMO || request == EXPORT_DEMO;
    SharedPreferences prefs = ProducerProfiles.store(activity, demo);
    new Thread(
            () -> {
              try {
                if (importing) {
                  final Map<String, JSONObject> profiles;
                  try (InputStream input = activity.getContentResolver().openInputStream(uri)) {
                    if (input == null)
                      throw new IOException("The provider could not open the document");
                    profiles = decode(input);
                  }
                  activity.runOnUiThread(
                      () -> {
                        if (activity.isFinishing() || activity.isDestroyed()) return;
                        confirm(activity, prefs, profiles, demo, updated);
                      });
                } else {
                  byte[] bytes = encode(prefs.getAll(), demo);
                  try (OutputStream out =
                      activity.getContentResolver().openOutputStream(uri, "wt")) {
                    if (out == null)
                      throw new IOException("The provider could not open the destination");
                    out.write(bytes);
                  }
                  activity.runOnUiThread(() -> toast(activity, "Profile backup exported."));
                }
              } catch (IOException | RuntimeException failed) {
                activity.runOnUiThread(
                    () -> toast(activity, "Profile transfer failed. " + failed.getMessage()));
              }
            },
            "zik-profile-document")
        .start();
    return true;
  }

  private static void confirm(
      Activity activity,
      SharedPreferences prefs,
      Map<String, JSONObject> input,
      boolean demo,
      Runnable updated) {
    String destination = demo ? "demo profiles" : "headset profiles";
    new AlertDialog.Builder(activity)
        .setTitle("Import profiles?")
        .setMessage(
            input.size()
                + " in this file. Add them to your "
                + destination
                + ". Different profiles with the same name get a numbered copy.")
        .setNegativeButton("Cancel", null)
        .setPositiveButton(
            "Import",
            (dialog, which) -> {
              Merge result = merge(prefs, input);
              updated.run();
              toast(
                  activity,
                  "Imported " + result.added + ". Already present: " + result.existing + ".");
            })
        .show();
  }

  private static void toast(Activity activity, String value) {
    if (!activity.isDestroyed() && !activity.isFinishing())
      Toast.makeText(activity, value, Toast.LENGTH_LONG).show();
  }

  static byte[] encode(Map<String, ?> local, boolean demo) throws IOException {
    if (local.size() > MAX_PROFILES)
      throw new IOException("A backup supports up to " + MAX_PROFILES + " profiles");
    try {
      List<String> names = new ArrayList<>(local.keySet());
      java.util.Collections.sort(names);
      JSONArray list = new JSONArray();
      for (String name : names) {
        ProducerProfiles.cleanName(name);
        Object stored = local.get(name);
        if (!(stored instanceof String))
          throw new IOException("Unreadable local profile “" + name + "”");
        JSONObject settings = ProducerProfiles.checked(new JSONObject((String) stored));
        list.put(new JSONObject().put("name", name).put("settings", settings));
      }
      JSONObject doc =
          new JSONObject()
              .put("format", FORMAT)
              .put("version", VERSION)
              .put("scope", demo ? "demo" : "headset")
              .put("profiles", list);
      byte[] bytes = doc.toString(2).getBytes(StandardCharsets.UTF_8);
      if (bytes.length > MAX_BYTES) throw new IOException("Profile backup exceeds 1 MiB");
      return bytes;
    } catch (JSONException e) {
      throw new IOException("Could not export an invalid local profile", e);
    }
  }

  static Map<String, JSONObject> decode(InputStream input) throws IOException {
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    byte[] block = new byte[8192];
    for (int n; (n = input.read(block)) != -1; ) {
      if (n > MAX_BYTES - bytes.size()) throw new IOException("Profile backup exceeds 1 MiB");
      bytes.write(block, 0, n);
    }
    InputStreamReader characters =
        new InputStreamReader(
            new java.io.ByteArrayInputStream(bytes.toByteArray()),
            StandardCharsets.UTF_8
                .newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT));
    try (JsonReader reader = new JsonReader(characters)) {
      reader.setLenient(false);
      reader.beginObject();
      Set<String> fields = new HashSet<>();
      Map<String, JSONObject> profiles = new LinkedHashMap<>();
      while (reader.hasNext()) {
        String field = uniqueField(reader, fields);
        switch (field) {
          case "format":
            if (!FORMAT.equals(string(reader)))
              throw new IOException("Choose a Zik 2 profile backup");
            break;
          case "version":
            if (reader.peek() != JsonToken.NUMBER || !"1".equals(reader.nextString()))
              throw new IOException("Unsupported profile backup version");
            break;
          case "scope":
            String scope = string(reader);
            if (!"headset".equals(scope) && !"demo".equals(scope))
              throw new IOException("Unrecognized backup scope");
            break;
          case "profiles":
            reader.beginArray();
            while (reader.hasNext()) {
              if (profiles.size() >= MAX_PROFILES)
                throw new IOException("Too many profiles in the backup");
              readProfile(reader, profiles);
            }
            reader.endArray();
            break;
          default:
            throw new IOException("Unrecognized backup field “" + field + "”");
        }
      }
      reader.endObject();
      if (fields.size() != 4 || reader.peek() != JsonToken.END_DOCUMENT)
        throw new IOException("Incomplete profile backup or unexpected trailing data");
      return profiles;
    } catch (IllegalStateException | JSONException malformed) {
      throw new IOException("Invalid profile backup", malformed);
    }
  }

  private static void readProfile(JsonReader reader, Map<String, JSONObject> profiles)
      throws IOException, JSONException {
    reader.beginObject();
    Set<String> fields = new HashSet<>();
    String name = null;
    JSONObject settings = null;
    while (reader.hasNext()) {
      String field = uniqueField(reader, fields);
      if ("name".equals(field)) {
        name = ProducerProfiles.cleanName(string(reader));
      } else if ("settings".equals(field)) {
        settings = new JSONObject();
        reader.beginObject();
        Set<String> keys = new HashSet<>();
        while (reader.hasNext()) {
          String key = uniqueField(reader, keys);
          settings.put(key, string(reader));
        }
        reader.endObject();
        settings = ProducerProfiles.checked(settings);
      } else {
        throw new IOException("Unrecognized profile field “" + field + "”");
      }
    }
    reader.endObject();
    if (name == null || settings == null) throw new IOException("Incomplete profile");
    if (profiles.put(name, settings) != null)
      throw new IOException("Duplicate profile name “" + name + "”");
  }

  private static String uniqueField(JsonReader reader, Set<String> seen) throws IOException {
    String key = reader.nextName();
    if (!seen.add(key)) throw new IOException("Duplicate field “" + key + "”");
    return key;
  }

  private static String string(JsonReader reader) throws IOException {
    if (reader.peek() != JsonToken.STRING)
      throw new IOException("Expected a text value in the profile backup");
    return reader.nextString();
  }

  static final class Merge {
    int added, existing;
  }

  /** Runs on the main thread with the other local profile edits, committing one complete batch. */
  static Merge merge(SharedPreferences prefs, Map<String, JSONObject> imports) {
    Map<String, Object> local = new java.util.HashMap<>(prefs.getAll());
    SharedPreferences.Editor editor = prefs.edit();
    Merge result = new Merge();
    for (Map.Entry<String, JSONObject> entry : imports.entrySet()) {
      String base = entry.getKey();
      String name = base;
      int suffix = 1;
      while (local.containsKey(name) && !equivalent(local.get(name), entry.getValue())
          || !name.equals(base) && imports.containsKey(name)) {
        name = base + " (" + (++suffix) + ")";
      }
      if (local.containsKey(name)) {
        result.existing++;
      } else {
        String data = entry.getValue().toString();
        editor.putString(name, data);
        local.put(name, data);
        result.added++;
      }
    }
    if (result.added > 0) editor.apply();
    return result;
  }

  private static boolean equivalent(Object local, JSONObject right) {
    if (!(local instanceof String)) return false;
    try {
      JSONObject left = ProducerProfiles.checked(new JSONObject((String) local));
      if (left.length() != right.length()) return false;
      for (Iterator<String> keys = right.keys(); keys.hasNext(); ) {
        String key = keys.next();
        if (!right.get(key).equals(left.opt(key))) return false;
      }
      return true;
    } catch (IOException | JSONException malformed) {
      return false;
    }
  }
}
