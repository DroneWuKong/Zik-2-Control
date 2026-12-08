package dev.jeremiah.zik2;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.SharedPreferences;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.IOException;
import java.util.UUID;

/**
 * One serial control session. Receipts survive a reconnect and belong to a single paired device.
 */
final class HeadsetTestUi {
  interface Host {
    void run(String progress, boolean write, Runnable work, Runnable done);
  }

  static final String[] NAMES = {"Reference", "Gentle bass"};
  static final String[] CURVES = {
    "80,180,900,2500,8000,0.8,1,1,1,0.8,0,0,0,0,0", "80,180,900,2500,8000,0.8,1,1,1,0.8,3,0,0,0,0"
  };
  private static final String DEMO_RUN = UUID.randomUUID().toString();
  private final Activity owner;
  private final Headset.Link link;
  private final Host host;
  private final Runnable refresh;
  private boolean changed;
  private final boolean demo;
  private final String session = UUID.randomUUID().toString();
  private final SharedPreferences prefs;
  private final String key;
  private int selected;
  private String firmware = "Unavailable", active = "Unavailable";
  private String firstActive;
  private AlertDialog sheet;

  HeadsetTestUi(
      Activity owner,
      Headset.Link link,
      Host host,
      Runnable refresh,
      boolean demo,
      String deviceKey) {
    this.owner = owner;
    this.link = link;
    this.host = host;
    this.refresh = refresh;
    this.demo = demo;
    prefs =
        owner.getSharedPreferences(
            demo ? "demo-onboard-preset-test" : "onboard-preset-test", Activity.MODE_PRIVATE);
    if (demo && !DEMO_RUN.equals(prefs.getString("run", "")))
      prefs.edit().clear().putString("run", DEMO_RUN).apply();
    key = (demo ? "demo" : "device/" + deviceKey) + "/";
    selected = prefs.getInt(key + "selected", 1) == 0 ? 0 : 1;
  }

  void open() {
    host.run("Reading firmware and active preset…", false, this::readState, this::show);
  }

  private String readId() {
    try {
      String id = link.get("/api/audio/preset/current/get", "preset").get("id");
      if ("-1".equals(id)) return "-1";
      if (id != null && id.matches("[0-9]{1,10}")) return String.valueOf(Integer.parseInt(id));
    } catch (IOException | NumberFormatException ignored) {
      // Show an actual unknown reading independently of the firmware reply.
    }
    return "Unavailable";
  }

  private void readState() {
    try {
      String raw = new Headset(link).firmware();
      firmware = raw.matches("[vV]?[0-9]{1,4}(?:\\.[0-9]{1,4}){0,3}") ? raw : "Unavailable";
    } catch (IOException e) {
      firmware = "Unavailable";
    }
    active = readId();
    if (firstActive == null) firstActive = active;
  }

  private String prefix() {
    return key + selected + "/";
  }

  private int savedId() {
    return prefs.getInt(prefix() + "id", 0);
  }

  private String report() {
    String p = prefix();
    int id = savedId();
    StringBuilder r = new StringBuilder(demo ? "Simulated headset" : "Physical headset");
    r.append("\nMain firmware   ")
        .append(firmware)
        .append("\nFirst active ID this connection   ")
        .append(firstActive)
        .append("\nLatest active ID   ")
        .append(active);
    if (!OnboardPreset.supported(firmware))
      r.append("\nSaving needs a main firmware reading of 2.01 or 2.05.");
    if (id > 0) {
      r.append("\n\nSaved name   ")
          .append(prefs.getString(p + "name", ""))
          .append("\nID returned by save   ")
          .append(id)
          .append("\nActive ID before save   ")
          .append(prefs.getString(p + "before", "Unavailable"))
          .append("\nActive after save   ")
          .append(prefs.getBoolean(p + "matched", false) ? "Confirmed" : "Unconfirmed");
      int counter = prefs.getInt(p + "counter", -1);
      if (counter >= 0) r.append("\nSave counter   ").append(counter);
      if (!session.equals(prefs.getString(p + "session", ""))) {
        r.append("\nOn reconnect   ");
        if ("Unavailable".equals(firstActive)) r.append("Could not read the active ID");
        else if (String.valueOf(id).equals(firstActive))
          r.append("Saved ID was already active on first read");
        else r.append("First read returned a different ID");
      } else {
        r.append(
            demo
                ? "\nExit demo and choose Try demo again to check the first active ID."
                : "\nPower-cycle and reconnect to check the first active ID.");
      }
    }
    if (prefs.contains(p + "pending"))
      r.append("\n\nUnconfirmed save   ")
          .append(prefs.getString(p + "pending", ""))
          .append("\nCheck the active ID before attempting another save.");
    String outcome = prefs.getString(p + "outcome", "");
    if (!outcome.isEmpty()) r.append("\n\nLast action   ").append(outcome);
    return r.toString();
  }

  String copyText() {
    return "Zik 2 headset test · " + NAMES[selected] + "\n" + report();
  }

  private void closeTest() {
    if (changed) {
      changed = false;
      refresh.run();
    }
  }

  private AlertDialog.Builder dialog() {
    int style = owner.getResources().getIdentifier("ZikDialog", "style", owner.getPackageName());
    return new AlertDialog.Builder(
        owner, style == 0 ? android.R.style.Theme_Material_Dialog_Alert : style);
  }

  private void show() {
    if (sheet != null && sheet.isShowing()) sheet.dismiss();
    LinearLayout body = new LinearLayout(owner);
    body.setOrientation(LinearLayout.VERTICAL);
    int pad = Math.round(20 * owner.getResources().getDisplayMetrics().density);
    body.setPadding(pad, pad / 2, pad, pad / 2);
    RadioGroup choices = new RadioGroup(owner);
    for (int i = 0; i < NAMES.length; i++) {
      RadioButton option = new RadioButton(owner);
      option.setText(NAMES[i]);
      option.setTextColor(0xffecf3f7);
      option.setId(android.view.View.generateViewId());
      choices.addView(option);
      if (selected == i) choices.check(option.getId());
    }
    body.addView(choices);
    TextView summary = new TextView(owner);
    summary.setTextColor(0xffe1e9ef);
    summary.setTextSize(15);
    summary.setPadding(0, pad / 2, 0, pad / 2);
    body.addView(summary);
    button(body, "Read active ID again", this::open);
    Button recall = button(body, "Recall saved ID", this::confirmRecall);
    Button save = button(body, "Save test preset", this::confirmSave);
    Runnable display =
        () -> {
          summary.setText(report());
          recall.setEnabled(savedId() > 0);
          save.setEnabled(OnboardPreset.supported(firmware));
          String pending = prefs.getString(prefix() + "pending", "");
          save.setText(
              !pending.isEmpty()
                  ? "Start another save"
                  : savedId() > 0 ? "Save another preset" : "Save test preset");
        };
    choices.setOnCheckedChangeListener(
        (group, checked) -> {
          selected = group.indexOfChild(group.findViewById(checked));
          prefs.edit().putInt(key + "selected", selected).apply();
          display.run();
        });
    display.run();
    ScrollView scroll = new ScrollView(owner);
    scroll.addView(body);
    sheet =
        dialog()
            .setTitle("2.05 headset test")
            .setView(scroll)
            .setOnCancelListener(d -> closeTest())
            .setNegativeButton("Close", (d, w) -> closeTest())
            .setNeutralButton(
                "Copy report",
                (d, w) -> {
                  ClipboardManager cb = owner.getSystemService(ClipboardManager.class);
                  if (cb != null)
                    cb.setPrimaryClip(ClipData.newPlainText("Zik 2 headset test", copyText()));
                  closeTest();
                })
            .show();
  }

  private Button button(LinearLayout body, String label, Runnable action) {
    Button button = new Button(owner);
    button.setText(label);
    button.setAllCaps(false);
    button.setOnClickListener(
        v -> {
          sheet.dismiss();
          action.run();
        });
    body.addView(
        button,
        new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    return button;
  }

  private void confirmSave() {
    String p = prefix();
    final String name =
        "Zik-"
            + NAMES[selected].replace(' ', '-')
            + "-"
            + UUID.randomUUID().toString().substring(0, 6);
    String message =
        "Apply "
            + NAMES[selected]
            + ", enable EQ and save a named preset on "
            + (demo ? "the simulated headset" : "these headphones")
            + "?\n\nPreset name   "
            + name;
    if (prefs.contains(p + "pending"))
      message +=
          "\n\nThe previous request may already have created a preset. This is a separate save.";
    if (savedId() > 0)
      message += "\nThe latest confirmed ID will become this curve’s test shortcut.";
    dialog()
        .setTitle("Save on headset?")
        .setMessage(message)
        .setOnCancelListener(d -> closeTest())
        .setNegativeButton("Cancel", (d, w) -> show())
        .setPositiveButton(
            "Save on headset",
            (d, w) -> host.run("Saving test preset…", true, () -> save(p, name), this::show))
        .show();
  }

  private void save(String p, String name) {
    changed = true;
    if (!prefs.edit().putString(p + "pending", name).commit()) {
      prefs.edit().putString(p + "outcome", "Could not record the test before sending.").apply();
      return;
    }
    try {
      OnboardPreset.Receipt receipt = OnboardPreset.create(link, name, CURVES[selected]);
      prefs
          .edit()
          .remove(p + "pending")
          .putString(p + "name", name)
          .putInt(p + "id", receipt.id)
          .putInt(p + "counter", receipt.counter)
          .putString(p + "session", session)
          .putString(p + "before", String.valueOf(receipt.previous))
          .putBoolean(p + "matched", receipt.active)
          .putString(p + "outcome", "Headset returned a new preset ID.")
          .commit();
    } catch (OnboardPreset.Unconfirmed e) {
      prefs.edit().putString(p + "outcome", e.getMessage()).commit();
    } catch (IOException e) {
      prefs.edit().remove(p + "pending").putString(p + "outcome", e.getMessage()).commit();
    }
    active = readId();
  }

  private void confirmRecall() {
    final String p = prefix();
    final int id = savedId();
    if (id <= 0) return;
    dialog()
        .setTitle("Recall preset #" + id + "?")
        .setMessage("Select the saved preset on the headset and check the active ID.")
        .setOnCancelListener(d -> closeTest())
        .setNegativeButton("Cancel", (d, w) -> show())
        .setPositiveButton(
            "Recall",
            (d, w) ->
                host.run(
                    "Recalling saved preset…",
                    true,
                    () -> {
                      changed = true;
                      String outcome;
                      try {
                        new PresetRecall(link).activate(id);
                        outcome = "Recall confirmed by active ID #" + id + ".";
                      } catch (IOException e) {
                        outcome = "Recall unconfirmed. " + e.getMessage();
                      }
                      prefs.edit().putString(p + "outcome", outcome).commit();
                      active = readId();
                    },
                    this::show))
        .show();
  }
}
