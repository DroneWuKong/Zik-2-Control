package dev.jeremiah.zik2;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.widget.*;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.Executor;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Owns one foreground metadata observer for a single demo or paired headset session. */
final class SmartRulesController {
  private static final String TRACK = "/api/audio/track/metadata/get";
  private static final long INTERVAL_MS = 12_000L;
  private final Activity activity;
  private final SharedPreferences store, profiles;
  private final Headset.Link link;
  private final boolean demo;
  private final Executor io;
  private final BooleanSupplier idle;
  private final Consumer<String> applyProfile;
  private final Runnable onRulesChanged;
  private final Handler main = new Handler(Looper.getMainLooper());
  private final SmartRules.Playback playback = new SmartRules.Playback();
  private final Runnable tick = this::poll;
  private final List<SmartRules.Rule> rules = new ArrayList<>();
  private volatile int generation;
  private boolean enabled, running, closed, reading;
  private AlertDialog dialog;

  SmartRulesController(
      Activity activity,
      boolean demo,
      String deviceKey,
      Headset.Link link,
      Executor io,
      SharedPreferences profiles,
      BooleanSupplier idle,
      Consumer<String> applyProfile,
      Runnable onRulesChanged) {
    this.activity = activity;
    this.link = link;
    this.demo = demo;
    this.io = io;
    this.profiles = profiles;
    this.idle = idle;
    this.applyProfile = applyProfile;
    this.onRulesChanged = onRulesChanged;
    store =
        activity.getSharedPreferences(
            demo ? "track-rules-demo" : "track-rules-" + deviceKey, Context.MODE_PRIVATE);
    enabled = store.getBoolean("enabled", false);
    try {
      JSONArray saved = new JSONArray(store.getString("rules", "[]"));
      for (int i = 0; i < saved.length(); i++) {
        JSONObject item = saved.optJSONObject(i);
        if (item == null) continue;
        List<String> conditions = new ArrayList<>();
        for (String field : SmartRules.FIELDS) conditions.add(item.optString(field, ""));
        try {
          rules.add(new SmartRules.Rule(item.optString("profile", ""), conditions));
        } catch (IllegalArgumentException ignored) {
          // Preserve other usable rules if one record is damaged.
        }
      }
    } catch (JSONException ignored) {
      // An absent or damaged list means there are no automatic operations.
    }
  }

  String summary() {
    return (enabled ? "On" : "Off")
        + " · "
        + rules.size()
        + (rules.size() == 1 ? " rule" : " rules");
  }

  void resume() {
    if (closed || running) return;
    running = true;
    schedule(350);
  }

  void pause() {
    if (!running) return;
    running = false;
    generation++;
    main.removeCallbacks(tick);
  }

  void close() {
    pause();
    closed = true;
    if (dialog != null) dialog.dismiss();
  }

  void manualChange() {
    if (enabled) playback.manualChange();
  }

  private void schedule(long delay) {
    main.removeCallbacks(tick);
    if (running && enabled && !rules.isEmpty() && !closed && !reading)
      main.postDelayed(tick, delay);
  }

  private void poll() {
    if (!running || !enabled || closed || reading || rules.isEmpty()) return;
    if (dialog != null || !idle.getAsBoolean()) {
      schedule(2_000L);
      return;
    }
    final int token = generation;
    reading = true;
    io.execute(
        () -> {
          Map<String, String> result = Collections.emptyMap();
          if (generation == token) {
            try {
              result = link.get(TRACK, "metadata");
            } catch (IOException ignored) {
              // Intermittent Bluetooth failures must never trigger a write.
            }
          }
          final Map<String, String> track = result;
          main.post(
              () -> {
                reading = false;
                if (running
                    && enabled
                    && !closed
                    && token == generation
                    && dialog == null
                    && idle.getAsBoolean()) {
                  String selected = playback.nextProfile(rules, track, profiles.getAll().keySet());
                  if (selected != null) applyProfile.accept(selected);
                }
                schedule(token == generation ? INTERVAL_MS : 350L);
              });
        });
  }

  private void persist() {
    JSONArray saved = new JSONArray();
    for (SmartRules.Rule rule : rules) {
      JSONObject object = new JSONObject();
      try {
        object.put("profile", rule.profile);
        for (int i = 0; i < SmartRules.FIELDS.length; i++)
          object.put(SmartRules.FIELDS[i], rule.conditions.get(i));
      } catch (JSONException impossible) {
        throw new IllegalStateException(impossible);
      }
      saved.put(object);
    }
    store.edit().putBoolean("enabled", enabled).putString("rules", saved.toString()).apply();
    playback.reset();
    generation++;
    schedule(350);
    onRulesChanged.run();
  }

  private AlertDialog.Builder builder() {
    int style =
        activity.getResources().getIdentifier("ZikDialog", "style", activity.getPackageName());
    return new AlertDialog.Builder(
        activity, style == 0 ? android.R.style.Theme_Material_Dialog_Alert : style);
  }

  private AlertDialog show(AlertDialog.Builder builder) {
    if (dialog != null) dialog.dismiss();
    AlertDialog next = builder.create();
    dialog = next;
    next.setOnDismissListener(
        d -> {
          if (dialog == next) {
            dialog = null;
            schedule(350);
          }
        });
    next.show();
    return next;
  }

  private int dp(int value) {
    return Math.round(value * activity.getResources().getDisplayMetrics().density);
  }

  private LinearLayout panel() {
    LinearLayout body = new LinearLayout(activity);
    body.setOrientation(LinearLayout.VERTICAL);
    body.setPadding(dp(20), dp(6), dp(20), dp(8));
    return body;
  }

  private ScrollView scroll(LinearLayout body) {
    ScrollView scroll = new ScrollView(activity);
    scroll.addView(body);
    return scroll;
  }

  private TextView note(LinearLayout parent, String text) {
    TextView note = new TextView(activity);
    note.setText(text);
    note.setTextSize(14);
    note.setTextColor(0xffb1bdc7);
    note.setPadding(0, dp(5), 0, dp(6));
    parent.addView(note);
    return note;
  }

  private Button button(LinearLayout parent, String label, Runnable action) {
    Button button = new Button(activity);
    button.setAllCaps(false);
    button.setText(label);
    button.setMinHeight(dp(48));
    button.setTextSize(15);
    button.setGravity(android.view.Gravity.CENTER_VERTICAL | android.view.Gravity.START);
    button.setPadding(dp(14), dp(8), dp(14), dp(8));
    button.setTextColor(
        new android.content.res.ColorStateList(
            new int[][] {{-android.R.attr.state_enabled}, {}}, new int[] {0xff80909b, 0xffedf2f6}));
    android.graphics.drawable.GradientDrawable fill =
        new android.graphics.drawable.GradientDrawable();
    fill.setColor(0xff202c36);
    fill.setCornerRadius(dp(9));
    fill.setStroke(dp(1), 0xff344650);
    button.setStateListAnimator(null);
    button.setBackgroundTintList(null);
    button.setBackground(
        new android.graphics.drawable.RippleDrawable(
            android.content.res.ColorStateList.valueOf(0x3065e0c2), fill, null));
    button.setOnClickListener(view -> action.run());
    LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
    params.topMargin = dp(5);
    parent.addView(button, params);
    return button;
  }

  private List<String> profileNames() {
    List<String> names = new ArrayList<>(profiles.getAll().keySet());
    names.sort(String.CASE_INSENSITIVE_ORDER.thenComparing(Comparator.naturalOrder()));
    return names;
  }

  void open() {
    if (closed) return;
    LinearLayout body = panel();
    Switch toggle = new Switch(activity);
    toggle.setText("Automatic profile switching");
    toggle.setChecked(enabled);
    toggle.setMinimumHeight(dp(50));
    body.addView(toggle);
    toggle.setOnCheckedChangeListener(
        (v, on) -> {
          enabled = on;
          persist();
        });
    note(body, "Switch profiles as tracks change while Zik 2 Control is open.");
    if (rules.isEmpty()) {
      note(
          body,
          profiles.getAll().isEmpty()
              ? "Save a sound profile first, then add a rule here."
              : "Add a rule to match an artist, album, title or genre.");
    }
    for (int i = 0; i < rules.size(); i++) {
      final int index = i;
      SmartRules.Rule rule = rules.get(i);
      String missing = profiles.contains(rule.profile) ? "" : " · profile missing";
      button(body, rule.profile + missing + "\n" + rule.description(), () -> editor(index));
    }
    button(body, "Check current track", this::previewTrack);
    if (demo && link instanceof DemoLink) button(body, "Choose demo track", this::demoTracks);
    AlertDialog list =
        show(
            builder()
                .setTitle("Track rules")
                .setView(scroll(body))
                .setPositiveButton("Add rule", (d, w) -> editor(-1))
                .setNegativeButton("Done", null));
    list.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(!profileNames().isEmpty());
  }

  private void previewTrack() {
    final AlertDialog owner = dialog;
    readFor(
        owner,
        track -> {
          LinearLayout body = panel();
          boolean any = false;
          for (int i = 0; i < SmartRules.FIELDS.length; i++) {
            String value = SmartRules.clean(track.get(SmartRules.FIELDS[i]));
            if (!value.isEmpty()) {
              note(body, SmartRules.LABELS[i] + " · " + value);
              any = true;
            }
          }
          if (!any) note(body, "The headset supplied no track details.");
          SmartRules.Rule rule = SmartRules.match(rules, track, profiles.getAll().keySet());
          note(body, rule == null ? "No matching rule." : "Matching profile · " + rule.profile);
          show(
              builder()
                  .setTitle("Current track")
                  .setView(scroll(body))
                  .setPositiveButton("Back", (d, w) -> open()));
        });
  }

  private void readFor(AlertDialog owner, Consumer<Map<String, String>> success) {
    final int token = generation;
    io.execute(
        () -> {
          if (token != generation) return;
          try {
            Map<String, String> result = link.get(TRACK, "metadata");
            main.post(
                () -> {
                  if (token == generation && !closed && dialog == owner && owner.isShowing())
                    success.accept(result);
                });
          } catch (IOException failure) {
            main.post(
                () -> {
                  if (token == generation && !closed && dialog == owner && owner.isShowing())
                    Toast.makeText(activity, "Track metadata unavailable", Toast.LENGTH_SHORT)
                        .show();
                });
          }
        });
  }

  private void editor(int index) {
    if (closed) return;
    List<String> names = profileNames();
    if (names.isEmpty()) {
      if (index >= 0)
        show(
            builder()
                .setTitle(rules.get(index).profile)
                .setMessage("The associated sound profile has been removed.")
                .setPositiveButton("Back", (d, w) -> open())
                .setNegativeButton("Delete rule", (d, w) -> delete(index)));
      else open();
      return;
    }
    SmartRules.Rule old = index < 0 ? null : rules.get(index);
    LinearLayout body = panel();
    note(body, "Sound profile");
    Spinner profile = new Spinner(activity);
    ArrayAdapter<String> adapter =
        new ArrayAdapter<>(activity, android.R.layout.simple_spinner_item, names);
    adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
    profile.setAdapter(adapter);
    profile.setContentDescription("Sound profile");
    profile.setMinimumHeight(dp(46));
    if (old != null && names.contains(old.profile))
      profile.setSelection(names.indexOf(old.profile));
    body.addView(profile);
    note(
        body, "Fill any fields. Every filled field must match. More specific rules take priority.");
    EditText[] fields = new EditText[SmartRules.FIELDS.length];
    for (int i = 0; i < fields.length; i++) {
      EditText field = new EditText(activity);
      field.setSingleLine(true);
      field.setHint(SmartRules.LABELS[i]);
      if (old != null) field.setText(old.conditions.get(i));
      body.addView(field);
      fields[i] = field;
    }
    button(
        body,
        "Use current track",
        () ->
            readFor(
                dialog,
                track -> {
                  boolean any = false;
                  for (String field : SmartRules.FIELDS)
                    if (!SmartRules.clean(track.get(field)).isEmpty()) any = true;
                  if (!any) {
                    Toast.makeText(activity, "No track details supplied", Toast.LENGTH_SHORT)
                        .show();
                    return;
                  }
                  for (int i = 0; i < fields.length; i++)
                    fields[i].setText(SmartRules.clean(track.get(SmartRules.FIELDS[i])));
                }));
    AlertDialog.Builder b =
        builder()
            .setTitle(old == null ? "Add track rule" : "Edit track rule")
            .setView(scroll(body))
            .setPositiveButton("Save", null)
            .setNegativeButton("Back", (d, w) -> open());
    if (old != null) b.setNeutralButton("Delete", (d, w) -> delete(index));
    AlertDialog edit = show(b);
    edit.getButton(AlertDialog.BUTTON_POSITIVE)
        .setOnClickListener(
            v -> {
              List<String> conditions = new ArrayList<>();
              for (EditText field : fields) conditions.add(field.getText().toString());
              try {
                String selected = (String) profile.getSelectedItem();
                if (!profiles.contains(selected))
                  throw new IllegalArgumentException("Choose an existing profile.");
                SmartRules.Rule rule = new SmartRules.Rule(selected, conditions);
                for (int i = 0; i < rules.size(); i++) {
                  if (i != index && rule.sameConditions(rules.get(i)))
                    throw new IllegalArgumentException(
                        "A rule with these same fields already exists.");
                }
                if (old == null) rules.add(rule);
                else rules.set(index, rule);
                persist();
                open();
              } catch (IllegalArgumentException ex) {
                fields[0].setError(ex.getMessage());
              }
            });
  }

  private void delete(int index) {
    show(
        builder()
            .setTitle("Delete track rule?")
            .setMessage(rules.get(index).description())
            .setPositiveButton(
                "Delete",
                (d, w) -> {
                  rules.remove(index);
                  persist();
                  open();
                })
            .setNegativeButton("Keep", (d, w) -> editor(index)));
  }

  private static final String[][] DEMO_TRACKS = {
    {"Studio demo", "Zik 2 Control", "Sound studio", "Instrumental"},
    {"Night drive", "Northline", "Night signals", "Electronic"},
    {"Last light", "Northline", "Night signals", "Electronic"},
    {"Open water", "Paper Atlas", "Coastlines", "Acoustic"}
  };

  private void demoTracks() {
    List<String> labels = new ArrayList<>();
    for (String[] track : DEMO_TRACKS) labels.add(track[0] + " · " + track[1]);
    labels.add("Pause playback");
    show(
        builder()
            .setTitle("Choose demo track")
            .setItems(
                labels.toArray(new String[0]),
                (d, w) -> {
                  final int token = generation;
                  io.execute(
                      () -> {
                        if (generation != token) return;
                        Map<String, String> track = new HashMap<>();
                        if (w < DEMO_TRACKS.length) {
                          String[] sample = DEMO_TRACKS[w];
                          track.put("title", sample[0]);
                          track.put("artist", sample[1]);
                          track.put("album", sample[2]);
                          track.put("genre", sample[3]);
                          track.put("playing", "true");
                        } else {
                          try {
                            track.putAll(link.get(TRACK, "metadata"));
                          } catch (IOException ignored) {
                          }
                          track.put("playing", "false");
                        }
                        ((DemoLink) link).setDemoTrack(track);
                        main.post(
                            () -> {
                              if (!closed && generation == token) open();
                            });
                      });
                })
            .setNegativeButton("Back", (d, w) -> open()));
  }
}
