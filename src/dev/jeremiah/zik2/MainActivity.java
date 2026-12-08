package dev.jeremiah.zik2;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.widget.*;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONException;
import org.json.JSONObject;

public final class MainActivity extends Activity {
  private static final int PAPER = 0xfff7f4ee,
      INK = 0xff202a25,
      MUTED = 0xff526259,
      ACCENT = 0xff8c4628,
      CARD = 0xff293933,
      LIGHT = 0xfff8eee1,
      LINE = 0xffdddcd3;
  private final ExecutorService io = Executors.newSingleThreadExecutor();
  private final Map<String, String> values = new HashMap<>(), errors = new HashMap<>();
  private LinearLayout root, body;
  private ScrollView scroller;
  private String deviceName = "", battery = "", firmware = "", status = "", tab = "Sound";
  private String deviceKey = "", lastTrace = "";
  private boolean demo, busy;
  private int generation;
  private BluetoothLink transport;
  private Headset headset;

  @Override
  public void onCreate(Bundle saved) {
    super.onCreate(saved);
    root = column();
    root.setBackgroundColor(PAPER);
    setContentView(root);
    root.setOnApplyWindowInsetsListener(
        (view, insets) -> {
          android.graphics.Insets bars =
              insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
          view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
          return insets;
        });
    root.requestApplyInsets();
    render(false);
  }

  @Override
  protected void onDestroy() {
    endSession();
    io.shutdownNow();
    super.onDestroy();
  }

  private void endSession() {
    generation++;
    if (transport != null) {
      lastTrace = transport.diagnostics();
      transport.close();
    }
    transport = null;
    headset = null;
    demo = false;
    busy = false;
    status = "";
    tab = "Sound";
    battery = "";
    firmware = "";
    deviceName = "";
    values.clear();
    errors.clear();
  }

  private void disconnect() {
    endSession();
    render(false);
  }

  private void startDemo() {
    endSession();
    demo = true;
    deviceName = "Parrot Zik 2.0";
    headset = new Headset(new DemoLink());
    refresh();
  }

  private void picker() {
    if (checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)
        != PackageManager.PERMISSION_GRANTED) {
      requestPermissions(new String[] {Manifest.permission.BLUETOOTH_CONNECT}, 4);
      return;
    }
    listPaired();
  }

  @Override
  public void onRequestPermissionsResult(int code, String[] permissions, int[] grants) {
    super.onRequestPermissionsResult(code, permissions, grants);
    if (code != 4) return;
    if (grants.length > 0 && grants[0] == PackageManager.PERMISSION_GRANTED) listPaired();
    else {
      status = "Allow Nearby devices to choose your paired headphones.";
      render(true);
      if (!shouldShowRequestPermissionRationale(Manifest.permission.BLUETOOTH_CONNECT)) {
        new AlertDialog.Builder(this)
            .setTitle("Nearby devices permission")
            .setMessage(
                "Open Permissions in the app settings and allow Nearby devices to connect to the"
                    + " Zik 2.")
            .setPositiveButton(
                "App settings",
                (dialog, which) ->
                    startActivity(
                        new Intent(
                            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            android.net.Uri.parse("package:" + getPackageName()))))
            .setNegativeButton("Close", null)
            .show();
      }
    }
  }

  @SuppressLint("MissingPermission")
  private void listPaired() {
    BluetoothManager mgr = getSystemService(BluetoothManager.class);
    BluetoothAdapter adapter = mgr == null ? null : mgr.getAdapter();
    if (adapter == null || !adapter.isEnabled()) {
      showPairHelp();
      return;
    }
    List<BluetoothDevice> devices = new ArrayList<>(adapter.getBondedDevices());
    if (devices.isEmpty()) {
      showPairHelp();
      return;
    }
    devices.sort(
        Comparator.comparing(
                (BluetoothDevice d) -> !name(d).toLowerCase(Locale.ROOT).contains("zik"))
            .thenComparing(MainActivity::name, String.CASE_INSENSITIVE_ORDER));
    String[] names = new String[devices.size()];
    for (int i = 0; i < names.length; i++)
      names[i] = name(devices.get(i)) + "\n" + devices.get(i).getAddress();
    new AlertDialog.Builder(this)
        .setTitle("Choose your paired Zik 2")
        .setItems(names, (dlg, i) -> connect(devices.get(i)))
        .setNeutralButton("Bluetooth settings", (d, w) -> bluetoothSettings())
        .setNegativeButton("Cancel", null)
        .show();
  }

  @SuppressLint("MissingPermission")
  private static String name(BluetoothDevice d) {
    String name = d.getName();
    return name == null ? "Paired device" : name;
  }

  private void bluetoothSettings() {
    startActivity(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS));
  }

  private void showPairHelp() {
    new AlertDialog.Builder(this)
        .setTitle("Pair your Zik 2")
        .setMessage(
            "In Bluetooth settings, turn on Bluetooth and pair Parrot Zik 2.0. Return here and"
                + " choose the paired headphones.")
        .setPositiveButton("Bluetooth settings", (d, w) -> bluetoothSettings())
        .setNegativeButton("Cancel", null)
        .show();
  }

  private void connect(BluetoothDevice device) {
    endSession();
    final int gen = generation;
    BluetoothLink link = new BluetoothLink();
    transport = link;
    deviceName = name(device);
    deviceKey = device.getAddress();
    lastTrace = "";
    busy = true;
    status = "Opening the headset control connection…";
    render(false);
    io.execute(
        () -> {
          try {
            link.connect(device);
            Headset model = new Headset(link);
            post(
                gen,
                () -> {
                  headset = model;
                  refresh();
                });
          } catch (Exception ex) {
            link.close();
            post(
                gen,
                () -> {
                  endSession();
                  status =
                      "Couldn’t connect. "
                          + message(ex)
                          + ". Check that the Zik 2 is paired and is free of another control"
                          + " connection.";
                  render(false);
                });
          }
        });
  }

  private static String message(Exception ex) {
    String msg = ex.getMessage();
    return msg == null || msg.trim().isEmpty() ? ex.getClass().getSimpleName() : msg;
  }

  private void post(int gen, Runnable update) {
    runOnUiThread(
        () -> {
          if (gen == generation && !isDestroyed()) update.run();
        });
  }

  private boolean linkLost() {
    return transport != null && transport.isClosed();
  }

  private void lost(String reason) {
    endSession();
    status = "Disconnected. " + reason;
    render(false);
  }

  private void refresh() {
    final Headset model = headset;
    if (model == null) return;
    final int gen = generation;
    busy = true;
    status = "Reading headset settings…";
    render(true);
    io.execute(
        () -> {
          Map<String, String> fresh = new HashMap<>(), failed = new HashMap<>();
          String level, version = "";
          try {
            level = model.battery();
          } catch (Exception ex) {
            level = "Unavailable";
            failed.put("battery", message(ex));
          }
          try {
            version = model.firmware();
          } catch (IOException ignored) {
          }
          for (Headset.Feature f : Headset.features()) {
            try {
              fresh.put(f.id, model.read(f));
            } catch (Exception ex) {
              failed.put(f.id, message(ex));
            }
          }
          final String fw = version, finalLevel = level;
          post(
              gen,
              () -> {
                if (linkLost()) {
                  lost("The headphones stopped responding.");
                  return;
                }
                values.clear();
                values.putAll(fresh);
                errors.clear();
                errors.putAll(failed);
                battery = finalLevel;
                firmware = fw;
                busy = false;
                status =
                    failed.isEmpty()
                        ? ""
                        : failed.size()
                            + " setting"
                            + (failed.size() == 1 ? "" : "s")
                            + " could not be read.";
                render(true);
              });
        });
  }

  private void choose(Headset.Feature f) {
    if (busy) return;
    String current = values.get(f.id);
    String[] labels = new String[f.choices.size()];
    int checked = -1;
    for (int i = 0; i < labels.length; i++) {
      Headset.Choice choice = f.choices.get(i);
      labels[i] = choice.label;
      if (choice.id.equals(current)) checked = i;
    }
    AlertDialog.Builder dialog = new AlertDialog.Builder(this).setTitle(f.label);
    dialog
        .setSingleChoiceItems(
            labels,
            checked,
            (d, i) -> {
              d.dismiss();
              apply(f, f.choices.get(i));
            })
        .setNegativeButton("Cancel", null)
        .show();
  }

  private void apply(Headset.Feature f, Headset.Choice choice) {
    final int gen = generation;
    final Headset model = headset;
    busy = true;
    status = "Applying " + f.label + "…";
    render(true);
    io.execute(
        () -> {
          try {
            String actual = model.apply(f, choice);
            post(
                gen,
                () -> {
                  values.put(f.id, actual);
                  errors.remove(f.id);
                  busy = false;
                  if (!choice.id.equals(actual))
                    Toast.makeText(
                            this, "The headset returned a different setting", Toast.LENGTH_LONG)
                        .show();
                  refresh();
                });
          } catch (Exception ex) {
            post(
                gen,
                () -> {
                  if (linkLost()) {
                    lost(message(ex));
                    return;
                  }
                  busy = false;
                  errors.put(f.id, message(ex));
                  values.remove(f.id);
                  status = f.label + " could not be confirmed. " + message(ex);
                  render(true);
                });
          }
        });
  }

  private static boolean sound(Headset.Feature f) {
    return f.id.startsWith("noise_")
        || f.id.startsWith("eq_")
        || f.id.equals("thumb")
        || f.id.startsWith("concert_");
  }

  private String valueLabel(Headset.Feature f) {
    String v = values.get(f.id);
    if (v == null) return busy ? "Reading…" : "Unavailable";
    for (Headset.Choice c : f.choices) if (c.id.equals(v)) return c.label;
    return v;
  }

  private void render(boolean keepScroll) {
    int old = keepScroll && scroller != null ? scroller.getScrollY() : 0;
    root.removeAllViews();
    scroller = new ScrollView(this);
    scroller.setFillViewport(true);
    root.addView(scroller);
    body = column();
    body.setPadding(dp(20), dp(18), dp(20), dp(28));
    scroller.addView(body);
    text(body, "Zik 2 Control", 30, INK, true);
    space(body, 14);
    LinearLayout hero = column();
    hero.setPadding(dp(20), dp(18), dp(20), dp(18));
    hero.setBackground(bg(CARD, 18));
    body.addView(hero);
    boolean linked = headset != null;
    if (!linked) {
      text(hero, busy ? "Connecting" : "Headphones", 15, 0xffd9c4ac, false);
      space(hero, 6);
      text(hero, busy ? deviceName : "Parrot Zik 2.0", 27, LIGHT, true);
      space(hero, 6);
      text(
          hero,
          busy
              ? status
              : "Pair the headphones in your phone’s Bluetooth settings, then select them here.",
          16,
          LIGHT,
          false);
      space(body, 18);
      if (busy) button(body, "Cancel connection", false, this::disconnect);
      else {
        button(body, "Choose paired headphones", true, this::picker);
        button(body, "Try demo", false, this::startDemo);
      }
      if (!status.isEmpty() && !busy) {
        space(body, 8);
        text(body, status, 15, ACCENT, false);
        if (!lastTrace.isEmpty()) button(body, "Connection details", false, this::details);
      }
      return;
    }
    text(
        hero,
        demo ? "Demo · simulated headset" : "Connected · " + deviceName,
        15,
        0xffead4b9,
        true);
    space(hero, 6);
    text(hero, battery.isEmpty() ? "Reading battery…" : "Battery  " + battery, 28, LIGHT, true);
    if (!firmware.isEmpty()) {
      space(hero, 3);
      text(hero, "Firmware  " + firmware, 14, 0xffdce5d9, false);
    }
    if (demo) {
      space(hero, 4);
      text(hero, "Changes apply to the demo only.", 14, LIGHT, false);
    }
    space(body, 10);
    LinearLayout tabs = row(body);
    for (String item : new String[] {"Sound", "Headset", "Profiles"}) {
      Button t =
          makeButton(
              item,
              item.equals(tab),
              () -> {
                tab = item;
                render(false);
              });
      LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -2, 1);
      p.setMargins(0, 0, dp(3), 0);
      tabs.addView(t, p);
    }
    space(body, 8);
    if (!status.isEmpty()) {
      TextView t = text(body, status, 14, MUTED, false);
      t.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
      space(body, 6);
    }
    if (tab.equals("Profiles")) drawProfiles();
    else {
      LinearLayout group = column();
      group.setBackground(bg(Color.WHITE, 14));
      body.addView(group);
      for (Headset.Feature f : Headset.features())
        if (sound(f) == tab.equals("Sound")) {
          View cell =
              setting(
                  group,
                  f.label,
                  valueLabel(f),
                  () -> {
                    if (errors.containsKey(f.id)) {
                      new AlertDialog.Builder(this)
                          .setTitle(f.label)
                          .setMessage(errors.get(f.id))
                          .setPositiveButton("Refresh", (d, w) -> refresh())
                          .setNegativeButton("Close", null)
                          .show();
                    } else choose(f);
                  });
          cell.setEnabled(!busy);
        }
    }
    if (tab.equals("Sound")) {
      View advanced =
          setting(
              body,
              "Five-band parametric EQ",
              "Edit frequency, Q and gain",
              () ->
                  ParametricEditor.show(
                      this, demo, demo ? "demo" : deviceKey, this::applyParametric));
      advanced.setEnabled(!busy);
    }
    if (tab.equals("Headset") && !demo) button(body, "Connection details", false, this::details);
    space(body, 12);
    LinearLayout actions = row(body);
    Button refresh = makeButton("Refresh", false, this::refresh);
    refresh.setEnabled(!busy);
    actions.addView(refresh);
    actions.addView(makeButton(demo ? "Exit demo" : "Disconnect", false, this::disconnect));
    ScrollView current = scroller;
    current.post(() -> current.scrollTo(0, old));
  }

  private void applyParametric(String argument) {
    if (busy || headset == null) return;
    if (demo) {
      status = "Demo curve applied locally.";
      render(true);
      return;
    }
    final int gen = generation;
    final BluetoothLink link = transport;
    busy = true;
    status = "Sending the five-band curve…";
    render(true);
    io.execute(
        () -> {
          try {
            link.set(Parametric.ENDPOINT, argument);
            post(
                gen,
                () -> {
                  busy = false;
                  status =
                      "The headset accepted the curve. Zik 2 firmware does not report individual"
                          + " band values.";
                  render(true);
                });
          } catch (Exception ex) {
            post(
                gen,
                () -> {
                  if (linkLost()) {
                    lost(message(ex));
                    return;
                  }
                  busy = false;
                  status = "Couldn’t confirm the five-band curve. " + message(ex);
                  render(true);
                });
          }
        });
  }

  private void details() {
    String lines = transport == null ? lastTrace : transport.diagnostics();
    String report =
        "Zik 2 Control 0.1.0 · Android "
            + android.os.Build.VERSION.RELEASE
            + " · "
            + android.os.Build.MODEL
            + "\n"
            + lines;
    new AlertDialog.Builder(this)
        .setTitle("Connection details")
        .setMessage(report)
        .setPositiveButton("Close", null)
        .setNeutralButton(
            "Copy",
            (d, w) -> {
              android.content.ClipboardManager cb =
                  getSystemService(android.content.ClipboardManager.class);
              cb.setPrimaryClip(android.content.ClipData.newPlainText("Zik connection", report));
            })
        .show();
  }

  private SharedPreferences profiles() {
    return getSharedPreferences(demo ? "demo-sound-profiles" : "sound-profiles", MODE_PRIVATE);
  }

  private void drawProfiles() {
    text(body, "Local sound profiles", 20, INK, true);
    space(body, 4);
    text(
        body,
        "Save the sound settings the headset can report. The five-band EQ draft is stored in its"
            + " editor.",
        15,
        MUTED,
        false);
    Button save = button(body, "Save current settings", true, this::saveProfile);
    save.setEnabled(!busy && !values.isEmpty());
    List<String> names = new ArrayList<>(profiles().getAll().keySet());
    Collections.sort(names, String.CASE_INSENSITIVE_ORDER);
    for (String n : names) {
      View v = setting(body, n, "Open", () -> profileActions(n));
      v.setEnabled(!busy);
    }
  }

  private JSONObject snapshot() throws JSONException {
    JSONObject out = new JSONObject();
    for (Headset.Feature f : Headset.features())
      if (sound(f)) {
        String id = values.get(f.id);
        for (Headset.Choice c : f.choices)
          if (c.id.equals(id)) {
            out.put(f.id, c.id);
            break;
          }
      }
    return out;
  }

  private void saveProfile() {
    final JSONObject params;
    try {
      params = snapshot();
    } catch (JSONException ex) {
      return;
    }
    if (params.length() == 0) {
      Toast.makeText(this, "Read the sound settings first", Toast.LENGTH_SHORT).show();
      return;
    }
    EditText input = new EditText(this);
    input.setSingleLine(true);
    input.setHint("Profile name");
    input.setMaxLines(1);
    new AlertDialog.Builder(this)
        .setTitle("Save sound profile")
        .setMessage(params.length() + " recognized sound settings will be saved.")
        .setView(input)
        .setPositiveButton(
            "Save",
            (d, w) -> {
              String n = input.getText().toString().trim();
              if (n.isEmpty()) return;
              Runnable commit =
                  () -> {
                    profiles().edit().putString(n, params.toString()).apply();
                    render(true);
                  };
              if (profiles().contains(n))
                new AlertDialog.Builder(this)
                    .setTitle("Replace “" + n + "”?")
                    .setPositiveButton("Replace", (dd, ww) -> commit.run())
                    .setNegativeButton("Cancel", null)
                    .show();
              else commit.run();
            })
        .setNegativeButton("Cancel", null)
        .show();
  }

  private void profileActions(String name) {
    new AlertDialog.Builder(this)
        .setTitle(name)
        .setMessage(
            demo
                ? "Apply the saved settings to the demo headset?"
                : "Apply these saved settings to the connected headphones?")
        .setPositiveButton("Apply", (d, w) -> applyProfile(name))
        .setNegativeButton("Cancel", null)
        .setNeutralButton(
            "Delete",
            (d, w) ->
                new AlertDialog.Builder(this)
                    .setTitle("Delete “" + name + "”?")
                    .setPositiveButton(
                        "Delete",
                        (dd, ww) -> {
                          profiles().edit().remove(name).apply();
                          render(true);
                        })
                    .setNegativeButton("Cancel", null)
                    .show())
        .show();
  }

  private void applyProfile(String n) {
    final JSONObject cfg;
    try {
      cfg = new JSONObject(profiles().getString(n, "{}"));
    } catch (JSONException ex) {
      return;
    }
    final int gen = generation;
    final Headset model = headset;
    busy = true;
    status = "Applying “" + n + "”…";
    render(true);
    io.execute(
        () -> {
          String result = "Profile applied";
          int changed = 0;
          try {
            // Apply parameters before their final enable flags, since firmware may enable an effect
            // on edit.
            List<Headset.Feature> ordered = new ArrayList<>(Headset.features());
            ordered.sort(Comparator.comparing(f -> f.id.endsWith("_enabled")));
            for (Headset.Feature f : ordered)
              if (sound(f) && cfg.has(f.id))
                for (Headset.Choice c : f.choices)
                  if (c.id.equals(cfg.optString(f.id))) {
                    if (!c.id.equals(model.apply(f, c)))
                      throw new IOException(f.label + " readback differs");
                    changed++;
                    break;
                  }
          } catch (Exception ex) {
            result = changed + " settings confirmed before the profile stopped. " + message(ex);
          }
          final String feedback = result;
          post(
              gen,
              () -> {
                Toast.makeText(this, feedback, Toast.LENGTH_LONG).show();
                if (linkLost()) lost(feedback);
                else refresh();
              });
        });
  }

  private int dp(float n) {
    return Math.round(n * getResources().getDisplayMetrics().density);
  }

  private GradientDrawable bg(int c, int r) {
    GradientDrawable g = new GradientDrawable();
    g.setColor(c);
    g.setCornerRadius(dp(r));
    return g;
  }

  private LinearLayout column() {
    LinearLayout l = new LinearLayout(this);
    l.setOrientation(LinearLayout.VERTICAL);
    return l;
  }

  private LinearLayout row(LinearLayout p) {
    LinearLayout l = new LinearLayout(this);
    l.setGravity(Gravity.CENTER_VERTICAL);
    p.addView(l);
    return l;
  }

  private void space(LinearLayout p, int h) {
    p.addView(new View(this), 1, dp(h));
  }

  private TextView text(LinearLayout p, String label, int size, int color, boolean bold) {
    TextView t = new TextView(this);
    t.setText(label);
    t.setTextSize(size);
    t.setTextColor(color);
    if (bold) t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
    p.addView(t);
    return t;
  }

  private Button makeButton(String label, boolean primary, Runnable run) {
    Button b = new Button(this);
    b.setText(label);
    b.setAllCaps(false);
    b.setTextColor(primary ? Color.WHITE : INK);
    b.setMinWidth(0);
    b.setMinimumWidth(0);
    b.setPadding(dp(10), dp(4), dp(10), dp(4));
    b.setMinHeight(dp(48));
    b.setTextSize(15);
    b.setBackgroundTintList(
        android.content.res.ColorStateList.valueOf(primary ? 0xff90502f : 0xffe6e6dc));
    b.setOnClickListener(v -> run.run());
    return b;
  }

  private Button button(LinearLayout p, String label, boolean primary, Runnable run) {
    Button b = makeButton(label, primary, run);
    p.addView(b, new LinearLayout.LayoutParams(-1, -2));
    return b;
  }

  private View setting(LinearLayout group, String name, String value, Runnable action) {
    LinearLayout l = column();
    l.setPadding(dp(15), dp(10), dp(15), dp(10));
    l.setMinimumHeight(dp(60));
    l.setGravity(Gravity.CENTER_VERTICAL);
    android.util.TypedValue tv = new android.util.TypedValue();
    getTheme().resolveAttribute(android.R.attr.selectableItemBackground, tv, true);
    l.setBackgroundResource(tv.resourceId);
    text(l, name, 16, INK, true);
    text(l, value, 14, MUTED, false);
    l.setFocusable(true);
    l.setOnClickListener(v -> action.run());
    group.addView(l);
    View divider = new View(this);
    divider.setBackgroundColor(LINE);
    group.addView(divider, -1, 1);
    return l;
  }
}
