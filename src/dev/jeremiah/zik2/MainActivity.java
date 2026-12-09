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
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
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
  private static final int PAPER = 0xff0d1117,
      INK = 0xffedf2f6,
      MUTED = 0xffa3b1be,
      ACCENT = 0xff65e0c2,
      CARD = 0xff161d25,
      LINE = 0xff2c3842;
  private Typeface headingFont;
  private String releaseName;
  private HeadsetInspector inspector;
  private HeadsetEqPresets headsetEqPresets;
  private static final DemoLink.PresetBank DEMO_PRESETS = new DemoLink.PresetBank();
  private SmartRulesController rules;
  private String lastProfileAction = "";
  private int stagedRadius = -1, stagedAngle;
  private int previewRadius, previewAngle;
  private ConsoleArt.Dial batteryDial;
  private boolean showStage, offlineProfiles, focusNoise;
  private String launchTarget = "";
  private View noisePanel;
  private android.window.OnBackInvokedCallback libraryBack;
  private final Map<String, String> stageDraft = new HashMap<>();
  private final ExecutorService io = Executors.newSingleThreadExecutor();
  private final Map<String, String> values = new HashMap<>(), errors = new HashMap<>();
  private LinearLayout root, body;
  private ScrollView scroller;
  private String deviceName = "", battery = "", firmware = "", status = "", tab = "Sound";
  private String deviceKey = "", lastTrace = "";
  private boolean demo, busy, readsChecked, recoveryAttempted;
  private String firstReadFailure = "";
  private boolean reconnectAfterPermission;
  private String lastAnc = "anc,1", lastStreet = "aoc,1";
  private static final long BATTERY_INTERVAL_MS = 60_000L;
  private final Handler main = new Handler(Looper.getMainLooper());
  private final Runnable batteryTick = this::pollBattery;
  private long lastBatteryRead;
  private boolean foreground, batteryPollInFlight;
  private TextView batteryLabel;
  private int generation;
  private BluetoothLink transport;
  private Headset headset;

  @Override
  public void onCreate(Bundle saved) {
    super.onCreate(saved);
    try {
      releaseName = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
    } catch (PackageManager.NameNotFoundException ex) {
      releaseName = "";
    }
    root = column();
    root.setBackgroundColor(PAPER);
    setContentView(root);
    if (getWindow().getInsetsController() != null)
      getWindow()
          .getInsetsController()
          .setSystemBarsAppearance(
              0,
              android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                  | android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS);
    root.setOnApplyWindowInsetsListener(
        (view, insets) -> {
          android.graphics.Insets bars =
              insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
          view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
          return insets;
        });
    root.requestApplyInsets();
    StudioShortcuts.install(this);
    if (saved != null) {
      offlineProfiles = saved.getBoolean("offline_library");
      launchTarget = saved.getString("launch_target", "");
    } else receiveShortcut(getIntent());
    render(false);
  }

  @Override
  protected void onSaveInstanceState(Bundle out) {
    super.onSaveInstanceState(out);
    out.putBoolean("offline_library", offlineProfiles);
    out.putString("launch_target", launchTarget);
  }

  @Override
  protected void onNewIntent(Intent intent) {
    super.onNewIntent(intent);
    setIntent(intent);
    receiveShortcut(intent);
    render(false);
  }

  private void receiveShortcut(Intent intent) {
    String action = intent == null ? "" : intent.getAction();
    if (StudioShortcuts.PROFILES.equals(action)) {
      launchTarget = "";
      focusNoise = false;
      if (headset == null) offlineProfiles = true;
      else {
        offlineProfiles = false;
        tab = "Profiles";
      }
    } else if (StudioShortcuts.NOISE.equals(action) || StudioShortcuts.STAGE.equals(action)) {
      offlineProfiles = false;
      launchTarget = action;
      if (headset != null) routeToSound();
    }
  }

  private void routeToSound() {
    if (launchTarget.isEmpty()) return;
    tab = "Sound";
    showStage = StudioShortcuts.STAGE.equals(launchTarget);
    focusNoise = StudioShortcuts.NOISE.equals(launchTarget);
    if (!busy) launchTarget = "";
  }

  private void closeLibrary() {
    offlineProfiles = false;
    render(false);
  }

  @Override
  public void onBackPressed() {
    if (offlineProfiles && headset == null) closeLibrary();
    else super.onBackPressed();
  }

  private void syncLibraryBack(boolean visible) {
    if (android.os.Build.VERSION.SDK_INT < 33) return;
    if (visible && libraryBack == null) {
      libraryBack = this::closeLibrary;
      getOnBackInvokedDispatcher()
          .registerOnBackInvokedCallback(
              android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, libraryBack);
    } else if (!visible && libraryBack != null) {
      getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(libraryBack);
      libraryBack = null;
    }
  }

  @Override
  protected void onResume() {
    super.onResume();
    foreground = true;
    if (rules != null) rules.resume();
    scheduleBatteryPoll();
  }

  @Override
  protected void onPause() {
    foreground = false;
    if (rules != null) rules.pause();
    main.removeCallbacks(batteryTick);
    super.onPause();
  }

  @Override
  protected void onDestroy() {
    syncLibraryBack(false);
    endSession();
    io.shutdownNow();
    super.onDestroy();
  }

  private void endSession() {
    generation++;
    lastProfileAction = "";
    stageDraft.clear();
    showStage = false;
    if (rules != null) {
      rules.close();
      rules = null;
    }
    main.removeCallbacks(batteryTick);
    batteryPollInFlight = false;
    lastBatteryRead = 0L;
    lastAnc = "anc,1";
    lastStreet = "aoc,1";
    if (transport != null) {
      lastTrace = sessionDiagnostics();
      transport.close();
    }
    transport = null;
    headset = null;
    readsChecked = false;
    recoveryAttempted = false;
    firstReadFailure = "";
    inspector = null;
    headsetEqPresets = null;
    stagedRadius = -1;
    stagedAngle = 0;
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
    DemoLink link = new DemoLink(DEMO_PRESETS);
    headset = new Headset(link);
    createSessionTools(link);
    if (previewRadius > 0) {
      stagedRadius = previewRadius;
      stagedAngle = previewAngle;
    }
    refresh();
  }

  private void createSessionTools(Headset.Link link) {
    inspector = new HeadsetInspector(link);
    headsetEqPresets = new HeadsetEqPresets(this, link, demo, deviceKey);
    rules =
        new SmartRulesController(
            this,
            demo,
            demo ? "demo" : deviceKey,
            link,
            io,
            profiles(),
            () ->
                !busy
                    && readsChecked
                    && !values.isEmpty()
                    && !batteryPollInFlight
                    && stagedRadius < 0
                    && stageDraft.isEmpty()
                    && hasWindowFocus(),
            name -> applyNamedProfile(name, true),
            () -> {
              if ("Profiles".equals(tab)) render(true);
            });
    if (foreground) rules.resume();
  }

  private void manualChange() {
    if (rules != null) rules.manualChange();
  }

  private SharedPreferences connectionPrefs() {
    return getSharedPreferences("connection", MODE_PRIVATE);
  }

  private void picker(boolean reconnect) {
    if (checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)
        != PackageManager.PERMISSION_GRANTED) {
      reconnectAfterPermission = reconnect;
      requestPermissions(new String[] {Manifest.permission.BLUETOOTH_CONNECT}, 4);
      return;
    }
    listPaired(reconnect);
  }

  @Override
  public void onRequestPermissionsResult(int code, String[] permissions, int[] grants) {
    super.onRequestPermissionsResult(code, permissions, grants);
    if (code != 4) return;
    boolean reconnect = reconnectAfterPermission;
    reconnectAfterPermission = false;
    if (grants.length > 0 && grants[0] == PackageManager.PERMISSION_GRANTED) listPaired(reconnect);
    else {
      status = "Allow Nearby devices to choose your paired headphones.";
      render(true);
      if (!shouldShowRequestPermissionRationale(Manifest.permission.BLUETOOTH_CONNECT)) {
        dialog()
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
  private void listPaired(boolean reconnect) {
    BluetoothManager mgr = getSystemService(BluetoothManager.class);
    BluetoothAdapter adapter = mgr == null ? null : mgr.getAdapter();
    if (adapter == null || !adapter.isEnabled()) {
      showPairHelp();
      return;
    }
    List<BluetoothDevice> devices = new ArrayList<>(adapter.getBondedDevices());
    if (reconnect) {
      String address = connectionPrefs().getString("address", "");
      for (BluetoothDevice device : devices) {
        if (device.getAddress().equalsIgnoreCase(address)) {
          connect(device);
          return;
        }
      }
      connectionPrefs().edit().remove("address").remove("name").apply();
      status = "Your last headset is no longer paired. Choose a paired headset to connect.";
      render(true);
    }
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
    dialog()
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
    dialog()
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
                  busy = false;
                  createSessionTools(link);
                  connectionPrefs()
                      .edit()
                      .putString("address", deviceKey)
                      .putString("name", deviceName)
                      .apply();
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

  private void scheduleBatteryPoll() {
    main.removeCallbacks(batteryTick);
    if (!foreground || headset == null || batteryPollInFlight) return;
    long elapsed = SystemClock.elapsedRealtime() - lastBatteryRead;
    main.postDelayed(batteryTick, Math.max(0L, BATTERY_INTERVAL_MS - elapsed));
  }

  private void pollBattery() {
    if (!foreground || headset == null || batteryPollInFlight) return;
    if (busy) {
      main.postDelayed(batteryTick, BATTERY_INTERVAL_MS);
      return;
    }
    final Headset model = headset;
    final int gen = generation;
    batteryPollInFlight = true;
    io.execute(
        () -> {
          String reading;
          try {
            reading = model.battery();
          } catch (Exception e) {
            reading = "Unavailable";
          }
          final String result = reading;
          post(
              gen,
              () -> {
                batteryPollInFlight = false;
                if (linkLost()) {
                  lost("The headphones stopped responding.");
                  return;
                }
                lastBatteryRead = SystemClock.elapsedRealtime();
                boolean hadBattery = hasBatteryReply();
                battery = result;
                if (readsChecked && hadBattery != hasBatteryReply()) render(true);
                else if (batteryLabel != null) bindBattery(batteryLabel);
                scheduleBatteryPoll();
              });
        });
  }

  private void bindBattery(TextView label) {
    batteryLabel = label;
    if (batteryDial != null) batteryDial.setBattery(battery);
    label.setText(battery.isEmpty() ? "Reading battery…" : "Battery  " + battery);
  }

  private void refresh() {
    final Headset model = headset;
    if (model == null || busy) return;
    final int gen = generation;
    final BluetoothLink session = transport;
    final boolean allowRecovery = session != null && !recoveryAttempted;
    busy = true;
    status = "Reading headset settings…";
    render(true);
    io.execute(
        () -> {
          HeadsetReadout readout =
              HeadsetReadout.read(
                  model, allowRecovery, () -> session == null || !session.isClosed());
          post(
              gen,
              () -> {
                recoveryAttempted |= readout.recoveryAttempted;
                if (firstReadFailure.isEmpty()) firstReadFailure = readout.firstFailure;
                if (linkLost()) {
                  lost("The headset control connection closed while reading settings.");
                  return;
                }
                values.clear();
                values.putAll(readout.values);
                errors.clear();
                errors.putAll(readout.errors);
                battery = readout.battery;
                firmware = readout.firmware;
                readsChecked = true;
                lastBatteryRead = SystemClock.elapsedRealtime();
                rememberStrength(values.get(NoiseShortcuts.MODE.id));
                busy = false;
                status = "";
                render(true);
                scheduleBatteryPoll();
              });
        });
  }

  private boolean hasBatteryReply() {
    return !battery.isEmpty() && !"Unavailable".equals(battery);
  }

  private int readableCount() {
    return values.size() + (hasBatteryReply() ? 1 : 0) + (firmware.isEmpty() ? 0 : 1);
  }

  private int expectedReads() {
    return Headset.features().size() + 2;
  }

  private void drawReadStatus() {
    if (demo || !readsChecked || readableCount() == expectedReads() || busy) return;
    int count = readableCount();
    String summary =
        count == 0
            ? "The Bluetooth control connection opened, but the headset returned no readable"
                + " settings."
            : count + " of " + expectedReads() + " headset readings available.";
    space(body, 8);
    text(body, summary, 14, INK, false)
        .setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
    if (count == 0 && errors.containsKey("battery"))
      text(body, "Battery — " + errors.get("battery"), 13, MUTED, false);
    LinearLayout actions = row(body);
    actions.addView(
        makeButton("Retry reads", false, this::refresh), new LinearLayout.LayoutParams(0, -2, 1));
    gap(actions, 6);
    actions.addView(
        makeButton("Connection details", false, this::details),
        new LinearLayout.LayoutParams(0, -2, 1));
  }

  private void rememberStrength(String mode) {
    if ("anc,1".equals(mode) || "anc,2".equals(mode)) lastAnc = mode;
    if ("aoc,1".equals(mode) || "aoc,2".equals(mode)) lastStreet = mode;
  }

  private void applyQuickNoise(String requested) {
    manualChange();
    final Headset model = headset;
    if (busy || model == null) return;
    final int gen = generation;
    busy = true;
    status = "Changing noise control…";
    render(true);
    io.execute(
        () -> {
          try {
            NoiseShortcuts.State reading = NoiseShortcuts.apply(model, requested);
            post(
                gen,
                () -> {
                  values.put(NoiseShortcuts.MODE.id, reading.mode);
                  values.put(NoiseShortcuts.ENABLED.id, reading.enabled);
                  errors.remove(NoiseShortcuts.MODE.id);
                  errors.remove(NoiseShortcuts.ENABLED.id);
                  rememberStrength(reading.mode);
                  busy = false;
                  status = "";
                  render(true);
                });
          } catch (Exception e) {
            post(
                gen,
                () -> {
                  if (linkLost()) {
                    lost(message(e));
                    return;
                  }
                  values.remove(NoiseShortcuts.MODE.id);
                  values.remove(NoiseShortcuts.ENABLED.id);
                  busy = false;
                  status = "Couldn’t confirm noise control. " + message(e);
                  render(true);
                });
          }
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
    AlertDialog.Builder dialog = dialog().setTitle(f.label);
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
    manualChange();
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
                  if ("thumb".equals(f.id)) stagedRadius = -1;
                  if (f.id.startsWith("concert_")) stageDraft.clear();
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
    return ProducerProfiles.isSound(f);
  }

  private String valueLabel(Headset.Feature f) {
    String v = values.get(f.id);
    if (v == null) return busy ? "Reading…" : "Unavailable";
    for (Headset.Choice c : f.choices) if (c.id.equals(v)) return c.label;
    return v;
  }

  private void drawConnectActions(LinearLayout parent) {
    if (busy) {
      button(parent, "Cancel connection", false, this::disconnect);
      return;
    }
    boolean remembered = !connectionPrefs().getString("address", "").isEmpty();
    if (remembered) {
      String lastName = connectionPrefs().getString("name", "Parrot Zik 2.0");
      button(parent, "Reconnect to " + lastName, true, () -> picker(true));
    }
    button(parent, "Choose paired headphones", !remembered, () -> picker(false));
    LinearLayout links = row(parent);
    links.setPadding(0, dp(6), 0, 0);
    if ((getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0) {
      links.addView(
          makeButton("Try demo", false, this::startDemo), new LinearLayout.LayoutParams(0, -2, 1));
      gap(links, 6);
    }
    links.addView(
        makeButton(
            "Saved profiles",
            false,
            () -> {
              offlineProfiles = true;
              launchTarget = "";
              render(false);
            }),
        new LinearLayout.LayoutParams(0, -2, 1));
  }

  private void drawQuickControls(LinearLayout parent) {
    String mode = values.get(NoiseShortcuts.MODE.id);
    String enabled = values.get(NoiseShortcuts.ENABLED.id);
    boolean active = "true".equals(enabled);
    boolean off = "false".equals(enabled) || active && "off,0".equals(mode);
    String summary =
        enabled == null
            ? (busy ? "Reading…" : "Unavailable")
            : off ? "Off" : valueLabel(NoiseShortcuts.MODE);
    LinearLayout panel = surface(parent, CARD, 14);
    noisePanel = panel;
    LinearLayout heading = row(panel);
    sectionGlyph(heading, "meter");
    TextView headingText = text(heading, "Noise control", 18, INK, true);
    headingText.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
    TextView state = text(heading, summary, 12, MUTED, false);
    state.setGravity(Gravity.END);
    space(panel, 12);
    LinearLayout controls = row(panel);
    controls.setPadding(dp(4), dp(4), dp(4), dp(4));
    controls.setBackground(outline(PAPER, 8, LINE));
    addQuickButton(controls, "ANC", lastAnc, active && mode != null && mode.startsWith("anc,"));
    addQuickButton(controls, "Off", "off,0", off);
    addQuickButton(
        controls, "Street", lastStreet, active && mode != null && mode.startsWith("aoc,"));
  }

  private void addQuickButton(LinearLayout group, String label, String mode, boolean selected) {
    Button b = makeButton(label, selected, () -> applyQuickNoise(mode));
    if (!selected) b.setBackground(ripple(bg(PAPER, 6)));
    b.setMinHeight(dp(48));
    b.setMinimumHeight(dp(48));
    b.setSelected(selected);
    b.setEnabled(!busy);
    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
    lp.setMargins(dp(1), 0, dp(1), 0);
    group.addView(b, lp);
  }

  private void render(boolean keepScroll) {
    int old = keepScroll && scroller != null ? scroller.getScrollY() : 0;
    root.removeAllViews();
    batteryLabel = null;
    batteryDial = null;
    boolean linked = headset != null;
    if (linked && !launchTarget.isEmpty()) routeToSound();
    syncLibraryBack(!linked && offlineProfiles);
    noisePanel = null;
    drawTopBar(linked);
    scroller = new ScrollView(this);
    scroller.setFillViewport(true);
    scroller.setVerticalScrollBarEnabled(false);
    root.addView(scroller, new LinearLayout.LayoutParams(-1, 0, 1));
    body = column();
    body.setPadding(dp(18), dp(14), dp(18), dp(22));
    scroller.addView(body);
    if (!linked) {
      if (offlineProfiles) drawOfflineLibrary();
      else drawWelcome();
    } else {
      if (tab.equals("Sound")) drawStudioHeader(true);
      else drawDevice();
      if (!status.isEmpty()) {
        space(body, 8);
        TextView line = text(body, status, 13, MUTED, false);
        line.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
      }
      drawReadStatus();
      if (!demo && !tab.equals("Profiles"))
        button(body, "Check media output", false, () -> MediaOutputUi.show(this));
      space(body, 14);
      if (tab.equals("Sound")) drawSound();
      else if (tab.equals("Headset")) drawHeadset();
      else drawProfiles();
      drawNavigation();
    }
    ScrollView current = scroller;
    if (linked && focusNoise && noisePanel != null) {
      View target = noisePanel;
      if (!busy) focusNoise = false;
      current.post(
          () -> {
            if (scroller == current) current.scrollTo(0, target.getTop());
          });
    } else current.post(() -> current.scrollTo(0, old));
  }

  private void drawTopBar(boolean linked) {
    LinearLayout bar = row(root);
    bar.setMinimumHeight(dp(58));
    bar.setPadding(dp(19), dp(4), dp(19), dp(4));
    View mark = ConsoleArt.icon(this, "meter", ACCENT);
    mark.setPadding(dp(5), dp(5), dp(5), dp(5));
    mark.setBackground(outline(0xff142c2b, 8, 0xff29534d));
    bar.addView(mark, dp(30), dp(30));
    gap(bar, 9);
    LinearLayout identity = column();
    bar.addView(identity, new LinearLayout.LayoutParams(0, -2, 1));
    TextView title = text(identity, "Zik 2 Control", 19, INK, true);
    title.setTypeface(displayFont());
    TextView version = text(identity, releaseName, 12, MUTED, false);
    version.setTypeface(Typeface.MONOSPACE);
    String label;
    if (demo) label = "Demo";
    else if (!linked) label = busy ? "Connecting" : "Disconnected";
    else if (!readsChecked) label = "Checking";
    else if (readableCount() == 0) label = "No data";
    else if (readableCount() < expectedReads()) label = "Partial";
    else label = "Connected";
    boolean verified = linked && readsChecked && readableCount() == expectedReads();
    boolean warning = linked && readsChecked && !verified;
    LinearLayout indicator = row(bar);
    indicator.setPadding(dp(8), dp(5), dp(9), dp(5));
    int light = demo ? 0xffb7b8f2 : warning ? 0xfff2c779 : verified ? ACCENT : MUTED;
    indicator.setBackground(
        outline(
            demo ? 0xff252536 : warning ? 0xff322a20 : verified ? 0xff142c29 : 0xff191f26,
            16,
            demo ? 0xff403e56 : warning ? 0xff5c4930 : verified ? 0xff2a4d46 : LINE));
    View dot = new View(this);
    dot.setBackground(bg(light, 8));
    indicator.addView(dot, dp(6), dp(6));
    gap(indicator, 6);
    text(indicator, label, 12, light, true);
    rule(root);
  }

  private void drawStudioHeader(boolean linked) {
    if (!linked) {
      LinearLayout bar = row(body);
      View marker = new View(this);
      marker.setBackground(bg(ACCENT, 2));
      bar.addView(marker, dp(18), dp(3));
      gap(bar, 8);
      text(bar, "Parrot Zik 2.0", 15, MUTED, true);
    }
    TextView heading = text(body, "Sound studio", linked ? 38 : 48, INK, true);
    heading.setTypeface(displayFont());
    if (linked) {
      LinearLayout info = row(body);
      info.setGravity(Gravity.CENTER_VERTICAL);
      TextView charge = text(info, "", 14, ACCENT, true);
      bindBattery(charge);
      if (!firmware.isEmpty()) {
        gap(info, 12);
        TextView fw = text(info, "Firmware  " + firmware, 13, MUTED, false);
        fw.setTypeface(Typeface.MONOSPACE);
      }
    }
  }

  private void drawWelcome() {
    drawStudioHeader(false);
    space(body, 8);
    text(
        body,
        busy
            ? status
            : !launchTarget.isEmpty()
                ? "Connect your headphones to open "
                    + (StudioShortcuts.NOISE.equals(launchTarget)
                        ? "noise control."
                        : "the soundstage.")
                : "Connect your headphones or explore the sound wheel below.",
        15,
        MUTED,
        false);
    drawConnectActions(body);
    if (!busy) button(body, "Check media output", false, () -> MediaOutputUi.show(this));
    if (!status.isEmpty() && !busy) {
      space(body, 8);
      text(body, status, 14, INK, false);
      if (!lastTrace.isEmpty()) button(body, "Connection details", false, this::details);
    }
    space(body, 16);
    body.addView(
        new SoundWheelView(
            this,
            previewRadius,
            previewAngle,
            true,
            ThumbWheel::gains,
            (r, a) -> {
              previewRadius = r;
              previewAngle = a;
            },
            null));
  }

  private LinearLayout heroCard() {
    LinearLayout hero = column();
    GradientDrawable fill =
        new GradientDrawable(
            GradientDrawable.Orientation.TL_BR, new int[] {0xff1b2b33, 0xff18212b, 0xff131a22});
    fill.setCornerRadius(dp(16));
    fill.setStroke(dp(1), 0xff33454e);
    hero.setBackground(fill);
    body.addView(hero);
    return hero;
  }

  private void drawDevice() {
    LinearLayout hero = heroCard();
    hero.setPadding(dp(17), dp(14), dp(12), dp(14));
    LinearLayout content = row(hero);
    LinearLayout info = column();
    content.addView(info, new LinearLayout.LayoutParams(0, -2, 1));
    TextView heading =
        text(info, deviceName.isEmpty() ? "Parrot Zik 2.0" : deviceName, 30, INK, true);
    heading.setTypeface(displayFont());
    space(info, 5);
    bindBattery(text(info, "", 16, INK, true));
    if (!firmware.isEmpty()) {
      space(info, 3);
      TextView fw = text(info, "Firmware  " + firmware, 12, MUTED, false);
      fw.setTypeface(Typeface.MONOSPACE);
    }
    if (demo) {
      space(info, 5);
      text(info, "Simulated headset", 12, 0xffb7b8f2, false);
    }
    int dialSize = getResources().getConfiguration().screenWidthDp < 355 ? 74 : 96;
    batteryDial = ConsoleArt.dial(this);
    batteryDial.setBattery(battery);
    content.addView(batteryDial, dp(dialSize), dp(dialSize));
  }

  private void drawSound() {
    LinearLayout pages = row(body);
    for (String label : new String[] {"Wheel", "Soundstage"}) {
      boolean stage = label.equals("Soundstage");
      Button b =
          makeButton(
              label,
              stage == showStage,
              () -> {
                showStage = stage;
                render(false);
              });
      b.setSelected(stage == showStage);
      if (stage) gap(pages, 6);
      pages.addView(b, new LinearLayout.LayoutParams(0, -2, 1));
    }
    space(body, 9);
    if (showStage) {
      Map<String, String> display = new HashMap<>(values);
      display.putAll(stageDraft);
      body.addView(
          new SoundstagePanel(
              this,
              display,
              !busy,
              (room, angle, enabled) -> {
                stageDraft.put(Soundstage.ROOM.id, room);
                stageDraft.put(Soundstage.ANGLE.id, angle);
                stageDraft.put(Soundstage.ENABLED.id, Boolean.toString(enabled));
              },
              this::applyStage));
    } else {
      int[] initial = wheelPosition();
      body.addView(
          new SoundWheelView(
              this,
              initial[0],
              initial[1],
              !busy,
              ThumbWheel::gains,
              (r, a) -> {
                stagedRadius = r;
                stagedAngle = a;
              },
              this::applyWheel));
    }
    space(body, 12);
    drawQuickControls(body);
    sectionTitle(body, "Equalizer", "eq");
    LinearLayout eq = surface(body, CARD, 0);
    featureRow(eq, "eq_enabled");
    featureRow(eq, "thumb");
    View editor =
        setting(
            eq,
            "Five-band parametric EQ",
            "Edit bands",
            () ->
                ParametricEditor.show(
                    this, demo, demo ? "demo" : deviceKey, this::applyParametric));
    editor.setEnabled(!busy);
    featureRow(eq, "eq_smart_tune");
    setting(eq, "Compare headset preset", "A/B", () -> comparePreset(null)).setEnabled(!busy);
    sectionTitle(body, "Concert Hall", "space");
    LinearLayout spatial = surface(body, CARD, 0);
    featureRow(spatial, "concert_enabled");
    featureRow(spatial, "concert_room");
    featureRow(spatial, "concert_angle");
    sectionTitle(body, "Noise settings", "meter");
    LinearLayout noise = surface(body, CARD, 0);
    featureRow(noise, "noise_mode");
    featureRow(noise, "noise_phone_mode");
    featureRow(noise, "noise_enabled");
  }

  private void applyStage(String room, String angle, boolean enabled) {
    final Headset model = headset;
    if (busy || model == null) return;
    manualChange();
    int gen = generation;
    busy = true;
    status = "Applying soundstage…";
    render(true);
    io.execute(
        () -> {
          try {
            Map<String, String> actual = Soundstage.apply(model, room, angle, enabled);
            post(
                gen,
                () -> {
                  values.putAll(actual);
                  for (String id : actual.keySet()) errors.remove(id);
                  stageDraft.clear();
                  busy = false;
                  status = demo ? "Demo soundstage applied." : "Headset confirmed the soundstage.";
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
                  for (Headset.Feature f :
                      new Headset.Feature[] {Soundstage.ROOM, Soundstage.ANGLE, Soundstage.ENABLED})
                    values.remove(f.id);
                  status = "Soundstage change was not fully confirmed. " + message(ex);
                  render(true);
                });
          }
        });
  }

  private int[] wheelPosition() {
    if (stagedRadius >= 0) return new int[] {stagedRadius, stagedAngle};
    int[] current = ThumbWheel.parse(values.get("thumb"));
    return current == null ? new int[] {0, 0} : current;
  }

  private void applyWheel(int radius, int angle) {
    manualChange();
    final Headset model = headset;
    if (busy || model == null) return;
    final int gen = generation;
    stagedRadius = radius;
    stagedAngle = angle;
    busy = true;
    status = "Applying wheel position…";
    render(true);
    io.execute(
        () -> {
          try {
            String actual = model.setThumb(radius, angle);
            post(
                gen,
                () -> {
                  values.put("thumb", actual);
                  errors.remove("thumb");
                  stagedRadius = -1;
                  busy = false;
                  status =
                      demo
                          ? "Demo wheel position applied."
                          : "Headset confirmed the wheel position.";
                  if ("false".equals(values.get("eq_enabled")))
                    status += " Turn on Equalizer to hear it.";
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
                  values.remove("thumb");
                  status = "Wheel position unconfirmed. " + message(ex);
                  render(true);
                });
          }
        });
  }

  private void comparePreset(Boolean requested) {
    if (requested != null) manualChange();
    final HeadsetInspector reader = inspector;
    if (reader == null || busy) return;
    final int gen = generation;
    busy = true;
    status = requested == null ? "Reading preset bypass…" : "Switching preset comparison…";
    render(true);
    io.execute(
        () -> {
          try {
            boolean bypass =
                requested == null ? reader.readPresetBypass() : reader.setPresetBypass(requested);
            post(
                gen,
                () -> {
                  busy = false;
                  status =
                      requested == null
                          ? ""
                          : bypass ? "Headset preset bypassed." : "Headset preset enabled.";
                  render(true);
                  if (requested == null)
                    dialog()
                        .setTitle("Compare headset preset")
                        .setSingleChoiceItems(
                            new String[] {"Hear preset", "Bypass preset"},
                            bypass ? 1 : 0,
                            (d, which) -> {
                              d.dismiss();
                              if ((which == 1) != bypass) comparePreset(which == 1);
                            })
                        .setNegativeButton("Close", null)
                        .show();
                });
          } catch (IOException ex) {
            post(
                gen,
                () -> {
                  if (linkLost()) {
                    lost(message(ex));
                    return;
                  }
                  busy = false;
                  status = "Preset bypass unconfirmed. " + message(ex);
                  render(true);
                });
          }
        });
  }

  private void readHeadsetData(boolean firmwareDetails) {
    final HeadsetInspector reader = inspector;
    if (reader == null || busy) return;
    final int gen = generation;
    final boolean simulated = demo;
    final String controls = firmwareDetails ? reportedControls() : "";
    final String title =
        firmwareDetails
            ? (simulated ? "Demo firmware details" : "Firmware details")
            : (simulated ? "Demo headset data" : "Headset data");
    busy = true;
    status = firmwareDetails ? "Reading firmware details…" : "Reading playback and preset data…";
    render(true);
    io.execute(
        () -> {
          String report =
              firmwareDetails ? reader.firmwareReport() + "\n\n" + controls : reader.snapshot();
          post(
              gen,
              () -> {
                if (linkLost()) {
                  lost("The headset control connection closed during the read.");
                  if (!firmwareDetails) return;
                } else {
                  busy = false;
                  status = "";
                  render(true);
                }
                if (firmwareDetails)
                  showCopyableReport(title, simulated ? "Demo headset\n" + report : report);
                else
                  dialog()
                      .setTitle(title)
                      .setMessage(report)
                      .setPositiveButton("Close", null)
                      .show();
              });
        });
  }

  private String reportedControls() {
    if (!readsChecked) return "Headset controls\nWaiting for the first settings refresh.";
    List<String> present = new ArrayList<>(), missing = new ArrayList<>();
    for (Headset.Feature feature : Headset.features()) {
      if (values.containsKey(feature.id)) present.add(feature.label);
      else missing.add(feature.label);
    }
    String report =
        "Controls with a current reading ("
            + present.size()
            + "/"
            + Headset.features().size()
            + ")";
    if (!present.isEmpty()) report += "\n" + String.join(", ", present);
    if (!missing.isEmpty()) report += "\n\nNo current reading\n" + String.join(", ", missing);
    return report;
  }

  private SharedPreferences presetShortcuts() {
    return getSharedPreferences("headset-preset-shortcuts", MODE_PRIVATE);
  }

  private String presetKey() {
    return demo ? "demo" : deviceKey;
  }

  private void chooseHeadsetEqPreset() {
    final HeadsetEqPresets presets = headsetEqPresets;
    if (busy || presets == null || presetKey().isEmpty()) return;
    String[] options = new String[HeadsetEqPresets.NAMES.length];
    for (int i = 0; i < options.length; i++) {
      int id = presets.savedId(i);
      String name = HeadsetEqPresets.NAMES[i];
      options[i] = id > 0 ? name + " · #" + id : "Save " + name + "…";
    }
    dialog()
        .setTitle("Headset EQ presets")
        .setItems(
            options,
            (d, curve) -> {
              if (busy || presets != headsetEqPresets) return;
              int id = presets.savedId(curve);
              if (id > 0) {
                usePresetShortcut(id, false);
                return;
              }
              String name = HeadsetEqPresets.NAMES[curve];
              String pending = presets.pending(curve);
              String message = "Enable EQ and save " + name + " on these headphones?";
              if (!pending.isEmpty())
                message +=
                    "\n\nThe earlier save was unconfirmed. Saving again may create another preset.";
              dialog()
                  .setTitle("Save " + name + "?")
                  .setMessage(message)
                  .setNegativeButton("Cancel", null)
                  .setPositiveButton(
                      "Save", (confirm, which) -> saveHeadsetEqPreset(presets, curve, pending))
                  .show();
            })
        .setNegativeButton("Close", null)
        .show();
  }

  private void saveHeadsetEqPreset(HeadsetEqPresets presets, int curve, String pending) {
    if (busy || presets != headsetEqPresets) return;
    manualChange();
    final int gen = generation;
    busy = true;
    status = "Saving " + HeadsetEqPresets.NAMES[curve] + "…";
    render(true);
    io.execute(
        () -> {
          try {
            String result = presets.save(curve, pending);
            post(
                gen,
                () -> {
                  busy = false;
                  if (linkLost()) {
                    lost(result);
                    return;
                  }
                  Toast.makeText(this, result, Toast.LENGTH_LONG).show();
                  refresh();
                });
          } catch (IOException e) {
            post(
                gen,
                () -> {
                  String reason = message(e);
                  if (linkLost()) {
                    lost(reason);
                    return;
                  }
                  busy = false;
                  status = reason;
                  render(true);
                });
          }
        });
  }

  private void presetShortcut() {
    if (busy || inspector == null || presetKey().isEmpty()) return;
    int remembered = presetShortcuts().getInt(presetKey(), 0);
    final int gen = generation;
    AlertDialog.Builder menu =
        dialog()
            .setTitle("On-headset preset")
            .setItems(
                new String[] {"Enter preset ID"},
                (d, w) -> {
                  if (gen == generation && !busy) enterPresetId();
                });
    menu.setNeutralButton(
        remembered > 0 ? "Remember current" : "Remember preset",
        (d, w) -> {
          if (gen == generation) usePresetShortcut(0, true);
        });
    if (remembered > 0)
      menu.setPositiveButton(
          "Recall #" + remembered,
          (d, w) -> {
            if (gen == generation) usePresetShortcut(remembered, false);
          });
    menu.setNegativeButton("Close", null).show();
  }

  private void enterPresetId() {
    final int gen = generation;
    EditText input = new EditText(this);
    input.setSingleLine(true);
    input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
    input.setHint("Preset ID");
    LinearLayout body = column();
    body.setPadding(dp(20), dp(4), dp(20), 0);
    body.addView(input);
    AlertDialog entry =
        dialog()
            .setTitle("Enter preset ID")
            .setMessage(
                "Select an existing preset on these headphones and remember it on this phone.")
            .setView(body)
            .setPositiveButton("Recall & remember", null)
            .setNegativeButton("Cancel", null)
            .show();
    entry
        .getButton(AlertDialog.BUTTON_POSITIVE)
        .setOnClickListener(
            v -> {
              int id;
              try {
                id = Integer.parseInt(input.getText().toString().trim());
                if (id <= 0) throw new NumberFormatException();
              } catch (NumberFormatException invalid) {
                input.setError("Enter a positive preset ID.");
                return;
              }
              entry.dismiss();
              if (gen == generation) usePresetShortcut(id, true);
            });
  }

  private void usePresetShortcut(int remembered, boolean remember) {
    if (busy || inspector == null || presetKey().isEmpty()) return;
    final int gen = generation;
    final String key = presetKey();
    final PresetRecall presets = inspector.presets();
    boolean recall = remembered > 0;
    if (recall) manualChange();
    busy = true;
    status =
        recall
            ? "Recalling headset preset #" + remembered + "…"
            : "Reading the active headset preset…";
    render(true);
    io.execute(
        () -> {
          try {
            final int id;
            if (recall) {
              presets.activate(remembered);
              id = remembered;
            } else {
              id = presets.current();
            }
            post(
                gen,
                () -> {
                  busy = false;
                  if (remember) presetShortcuts().edit().putInt(key, id).apply();
                  if (recall) {
                    Toast.makeText(this, "Headset confirmed preset #" + id + ".", Toast.LENGTH_LONG)
                        .show();
                    refresh();
                  } else {
                    status = "Remembered preset #" + id + " for this headset.";
                    render(true);
                  }
                });
          } catch (Exception ex) {
            post(
                gen,
                () -> {
                  String reason =
                      (recall
                              ? "Preset recall unconfirmed. "
                              : "Couldn’t remember the active preset. ")
                          + message(ex);
                  if (linkLost()) lost(reason);
                  else {
                    busy = false;
                    status = reason;
                    render(true);
                  }
                });
          }
        });
  }

  private void drawHeadset() {
    sectionTitle(body, "Headset settings", "headset");
    LinearLayout settings = surface(body, CARD, 0);
    for (Headset.Feature f : Headset.features()) if (!sound(f)) featureRow(settings, f);
    setting(settings, "Headset tools", "Name, voice & travel", this::deviceTools)
        .setEnabled(!busy && inspector != null);
    setting(settings, "Firmware details", "Versions & capabilities", () -> readHeadsetData(true))
        .setEnabled(!busy && inspector != null);
    sectionTitle(body, "Playback & presets", "eq");
    LinearLayout media = surface(body, CARD, 0);
    setting(media, "Read headset data", "Track, input & preset", () -> readHeadsetData(false))
        .setEnabled(!busy);
    setting(media, "Headset EQ presets", "Reference & Gentle bass", this::chooseHeadsetEqPreset)
        .setEnabled(!busy && headsetEqPresets != null && !presetKey().isEmpty());
    int remembered = presetShortcuts().getInt(presetKey(), 0);
    setting(
            media,
            "On-headset preset",
            remembered > 0 ? "Shortcut #" + remembered : "Remember & recall",
            this::presetShortcut)
        .setEnabled(!busy && inspector != null && !presetKey().isEmpty());
    sectionTitle(body, "Connection", "bluetooth");
    LinearLayout options = surface(body, CARD, 0);
    View refresh = setting(options, "Refresh", "Read settings", this::refresh);
    refresh.setEnabled(!busy);
    if (!demo && (!readsChecked || readableCount() == expectedReads() || busy))
      setting(options, "Connection details", "View log", this::details);
    setting(options, demo ? "Exit demo" : "Disconnect", "", this::disconnect);
  }

  private void deviceTools() {
    if (inspector == null || busy) return;
    final int menuGeneration = generation;
    DeviceToolsUi.show(
        this,
        inspector,
        new DeviceToolsUi.Host() {
          @Override
          public void run(
              String label, DeviceToolsUi.Job job, DeviceToolsUi.Done done, boolean travel) {
            if (generation != menuGeneration || busy || headset == null) return;
            busy = true;
            status = label;
            render(true);
            io.execute(
                () -> {
                  try {
                    String result = job.run();
                    post(
                        menuGeneration,
                        () -> {
                          if (travel) {
                            boolean simulated = demo;
                            endSession();
                            status =
                                simulated
                                    ? "Demo travel mode ended the simulated connection."
                                    : "Travel mode acknowledged. Use the audio cable. Reconnect in"
                                        + " Bluetooth settings to return.";
                            render(false);
                          } else {
                            busy = false;
                            status = "";
                            render(true);
                            if (done != null) done.accept(result);
                          }
                        });
                  } catch (Exception ex) {
                    post(
                        menuGeneration,
                        () -> {
                          if (linkLost()) {
                            lost(
                                travel
                                    ? "Travel mode could not be confirmed. Reconnect in Bluetooth"
                                        + " settings."
                                    : message(ex));
                            return;
                          }
                          busy = false;
                          status = label + " could not be confirmed. " + message(ex);
                          render(true);
                        });
                  }
                });
          }

          @Override
          public void renamed(String name) {
            if (generation != menuGeneration) return;
            deviceName = name;
            if (!demo) connectionPrefs().edit().putString("name", name).apply();
            render(true);
          }
        });
  }

  private void featureRow(LinearLayout group, String id) {
    for (Headset.Feature f : Headset.features())
      if (f.id.equals(id)) {
        featureRow(group, f);
        return;
      }
  }

  private void featureRow(LinearLayout group, Headset.Feature f) {
    View cell =
        setting(
            group,
            f.label,
            valueLabel(f),
            () -> {
              if (errors.containsKey(f.id))
                dialog()
                    .setTitle(f.label)
                    .setMessage(errors.get(f.id))
                    .setPositiveButton("Refresh", (d, w) -> refresh())
                    .setNegativeButton("Close", null)
                    .show();
              else choose(f);
            });
    cell.setEnabled(!busy);
  }

  private void drawNavigation() {
    rule(root);
    LinearLayout nav = row(root);
    nav.setGravity(Gravity.CENTER);
    nav.setBackgroundColor(0xff10161c);
    for (String target : new String[] {"Sound", "Headset", "Profiles"}) {
      boolean selected = target.equals(tab);
      int color = selected ? ACCENT : MUTED;
      LinearLayout item = column();
      item.setGravity(Gravity.CENTER);
      item.setMinimumHeight(dp(60));
      item.setPadding(0, dp(6), 0, dp(6));
      item.setFocusable(true);
      item.setSelected(selected);
      item.setContentDescription(target);
      item.setBackground(ripple(bg(0xff10161c, 8)));
      item.setOnClickListener(
          v -> {
            if (!target.equals(tab)) {
              tab = target;
              render(false);
            }
          });
      LinearLayout indicator = row(item);
      indicator.setGravity(Gravity.CENTER);
      indicator.setMinimumWidth(dp(54));
      if (selected) indicator.setBackground(bg(0xff19342f, 12));
      indicator.addView(
          ConsoleArt.icon(this, target.toLowerCase(Locale.ROOT), color), dp(22), dp(22));
      TextView label = text(item, target, 12, color, selected);
      label.setGravity(Gravity.CENTER);
      label.setOnClickListener(v -> item.performClick());
      nav.addView(item, new LinearLayout.LayoutParams(0, -2, 1));
    }
  }

  private AlertDialog.Builder dialog() {
    int id = getResources().getIdentifier("ZikDialog", "style", getPackageName());
    return new AlertDialog.Builder(
        this, id != 0 ? id : android.R.style.Theme_Material_Dialog_Alert);
  }

  private void applyParametric(String argument) {
    manualChange();
    if (busy || headset == null) return;
    final int gen = generation;
    final Headset model = headset;
    busy = true;
    status = "Sending the five-band curve…";
    render(true);
    io.execute(
        () -> {
          try {
            model.setParametricCurve(argument);
            post(
                gen,
                () -> {
                  busy = false;
                  status =
                      demo
                          ? "Demo curve applied locally."
                          : "The headset accepted the curve. Zik 2 firmware does not report"
                              + " individual band values.";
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

  private String sessionDiagnostics() {
    StringBuilder result = new StringBuilder();
    if (readsChecked)
      result
          .append("Headset readings: ")
          .append(readableCount())
          .append('/')
          .append(expectedReads())
          .append('\n');
    if (!firstReadFailure.isEmpty())
      result.append("First failed reading: ").append(firstReadFailure).append('\n');
    if (recoveryAttempted) result.append("Tried original client protocol version 1.71.\n");
    return result.append(transport.diagnostics()).toString();
  }

  private void details() {
    String lines = transport == null ? lastTrace : sessionDiagnostics();
    String report =
        "Zik 2 Control "
            + releaseName
            + " · Android "
            + android.os.Build.VERSION.RELEASE
            + " · "
            + android.os.Build.MODEL
            + "\n"
            + lines;
    showCopyableReport("Connection details", report);
  }

  private void showCopyableReport(String title, String report) {
    dialog()
        .setTitle(title)
        .setMessage(report)
        .setPositiveButton("Close", null)
        .setNeutralButton(
            "Copy",
            (d, w) -> {
              android.content.ClipboardManager cb =
                  getSystemService(android.content.ClipboardManager.class);
              cb.setPrimaryClip(android.content.ClipData.newPlainText(title, report));
            })
        .show();
  }

  private SharedPreferences profiles() {
    return ProducerProfiles.store(this, demo);
  }

  private void drawProfiles() {
    LinearLayout options = surface(body, CARD, 16);
    LinearLayout header = row(options);
    sectionGlyph(header, "profiles");
    text(header, "Local sound profiles", 19, INK, true);
    space(options, 8);
    text(
        options,
        "Save a combination of noise, EQ and Concert Hall settings on this phone.",
        14,
        MUTED,
        false);
    space(options, 5);
    if (!lastProfileAction.isEmpty()) text(options, lastProfileAction, 14, ACCENT, false);
    Button save = button(options, "Save current settings", true, this::saveProfile);
    save.setEnabled(!busy && !values.isEmpty());
    if (rules != null) {
      sectionTitle(body, "Automatic tuning", "eq");
      setting(surface(body, CARD, 0), "Track rules", rules.summary(), rules::open)
          .setEnabled(!busy);
    }
    drawBackupActions();
    List<String> names = new ArrayList<>(profiles().getAll().keySet());
    Collections.sort(names, String.CASE_INSENSITIVE_ORDER);
    if (!names.isEmpty()) {
      sectionTitle(body, "Saved profiles", "profiles");
      LinearLayout saved = surface(body, CARD, 0);
      for (String n : names) {
        View v = setting(saved, n, "Open", () -> profileActions(n));
        v.setEnabled(!busy);
      }
    }
  }

  private void drawBackupActions() {
    sectionTitle(body, "Profile backups", "profiles");
    LinearLayout backups = surface(body, CARD, 0);
    setting(backups, "Import profiles", "Open file", () -> ProfileBackup.startImport(this, demo));
    setting(backups, "Export profiles", "Save file", () -> ProfileBackup.startExport(this, demo))
        .setEnabled(!profiles().getAll().isEmpty());
  }

  @Override
  protected void onActivityResult(int requestCode, int resultCode, Intent data) {
    super.onActivityResult(requestCode, resultCode, data);
    ProfileBackup.handle(this, requestCode, resultCode, data, () -> render(true));
  }

  private JSONObject snapshot() throws JSONException {
    JSONObject out = new JSONObject();
    for (Headset.Feature f : Headset.features())
      if (sound(f)) {
        String id = values.get(f.id);
        Headset.Choice choice = Headset.choiceFor(f, id);
        if (choice != null) out.put(f.id, choice.id);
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
    ProducerProfiles.save(
        this, profiles(), params, demo, demo ? "demo" : deviceKey, () -> render(true));
  }

  private void drawOfflineLibrary() {
    TextView heading = text(body, "Saved profiles", 37, INK, true);
    heading.setTypeface(displayFont());
    text(body, "Profiles stored on this phone for your headphones.", 15, MUTED, false);
    List<String> names = new ArrayList<>(profiles().getAll().keySet());
    Collections.sort(names, String.CASE_INSENSITIVE_ORDER);
    space(body, 12);
    if (names.isEmpty()) text(body, "Your saved profiles will appear here.", 15, MUTED, false);
    else {
      LinearLayout group = surface(body, CARD, 0);
      for (String name : names) setting(group, name, "View", () -> profileActions(name));
    }
    drawBackupActions();
    space(body, 10);
    button(body, "Back to studio", false, this::closeLibrary);
  }

  private void profileActions(String name) {
    JSONObject saved;
    try {
      saved = new JSONObject(profiles().getString(name, "{}"));
    } catch (JSONException ex) {
      saved = new JSONObject();
    }
    List<String> summary = new ArrayList<>();
    for (Headset.Feature f : Headset.features()) {
      Headset.Choice choice = Headset.choiceFor(f, saved.optString(f.id, null));
      if (choice != null) summary.add(f.label + "   " + choice.label);
    }
    if (ProducerProfiles.hasCurve(saved)) summary.add("Five-band EQ   Included");
    AlertDialog.Builder sheet =
        dialog()
            .setTitle(name)
            .setMessage(summary.isEmpty() ? "No recognized settings." : String.join("\n", summary));
    if (headset != null)
      sheet.setPositiveButton(
          "Apply",
          (d, w) -> {
            manualChange();
            applyProfile(name);
          });
    sheet
        .setNegativeButton("Cancel", null)
        .setNeutralButton(
            "Delete",
            (d, w) ->
                dialog()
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
    applyNamedProfile(n, false);
  }

  private void applyNamedProfile(String n, boolean automatic) {
    if (busy || headset == null || !profiles().contains(n)) return;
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
          String success = (automatic ? "Track rule applied “" : "Applied “") + n + "”.";
          String result = success;
          try {
            ProducerProfiles.apply(cfg, model, model::setParametricCurve);
          } catch (Exception ex) {
            result = message(ex);
          }
          final String feedback = result;
          post(
              gen,
              () -> {
                if (success.equals(feedback)) lastProfileAction = feedback;
                Toast.makeText(this, feedback, Toast.LENGTH_LONG).show();
                busy = false;
                if (linkLost()) lost(feedback);
                else {
                  stagedRadius = -1;
                  stageDraft.clear();
                  refresh();
                }
              });
        });
  }

  private Typeface displayFont() {
    if (headingFont == null) {
      int id =
          getResources().getIdentifier("barlow_semicondensed_semibold", "font", getPackageName());
      headingFont =
          id != 0
              ? getResources().getFont(id)
              : Typeface.create("sans-serif-condensed-medium", Typeface.NORMAL);
    }
    return headingFont;
  }

  private int dp(float value) {
    return Math.round(value * getResources().getDisplayMetrics().density);
  }

  private GradientDrawable bg(int color, int radius) {
    GradientDrawable shape = new GradientDrawable();
    shape.setColor(color);
    shape.setCornerRadius(dp(radius));
    return shape;
  }

  private GradientDrawable outline(int color, int radius, int border) {
    GradientDrawable shape = bg(color, radius);
    shape.setStroke(dp(1), border);
    return shape;
  }

  private android.graphics.drawable.RippleDrawable ripple(android.graphics.drawable.Drawable fill) {
    return new android.graphics.drawable.RippleDrawable(
        android.content.res.ColorStateList.valueOf(0x3065e0c2), fill, null);
  }

  private LinearLayout column() {
    LinearLayout group = new LinearLayout(this);
    group.setOrientation(LinearLayout.VERTICAL);
    return group;
  }

  private LinearLayout row(LinearLayout parent) {
    LinearLayout group = new LinearLayout(this);
    group.setGravity(Gravity.CENTER_VERTICAL);
    parent.addView(group);
    return group;
  }

  private void space(LinearLayout parent, int height) {
    parent.addView(new View(this), 1, dp(height));
  }

  private void gap(LinearLayout parent, int width) {
    parent.addView(new View(this), dp(width), 1);
  }

  private void rule(LinearLayout parent) {
    View line = new View(this);
    line.setBackgroundColor(LINE);
    parent.addView(line, -1, dp(1));
  }

  private LinearLayout surface(LinearLayout parent, int color, int padding) {
    LinearLayout panel = column();
    panel.setBackground(outline(color, 14, LINE));
    panel.setClipToOutline(true);
    panel.setPadding(dp(padding), dp(padding), dp(padding), dp(padding));
    parent.addView(panel);
    return panel;
  }

  private TextView text(LinearLayout p, String s, int size, int color, boolean strong) {
    TextView t = new TextView(this);
    t.setText(s);
    t.setTextSize(size);
    t.setTextColor(color);
    t.setIncludeFontPadding(false);
    if (strong) t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
    p.addView(t);
    return t;
  }

  private void sectionGlyph(LinearLayout p, String name) {
    p.addView(ConsoleArt.icon(this, name, ACCENT), dp(19), dp(19));
    gap(p, 8);
  }

  private void sectionTitle(LinearLayout p, String title, String icon) {
    space(p, 20);
    LinearLayout h = row(p);
    sectionGlyph(h, icon);
    text(h, title, 19, INK, true);
    space(p, 8);
  }

  private Button makeButton(String label, boolean primary, Runnable run) {
    Button b = new Button(this);
    b.setText(label);
    b.setAllCaps(false);
    b.setTextSize(15);
    b.setLetterSpacing(0.005f);
    b.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
    b.setMinWidth(0);
    b.setMinimumWidth(0);
    b.setMinHeight(dp(49));
    b.setMinimumHeight(dp(49));
    b.setPadding(dp(12), dp(8), dp(12), dp(8));
    b.setStateListAnimator(null);
    b.setBackgroundTintList(null);
    b.setBackground(ripple(primary ? bg(ACCENT, 9) : outline(0xff202a34, 9, 0xff35424d)));
    b.setTextColor(
        new android.content.res.ColorStateList(
            new int[][] {{-android.R.attr.state_enabled}, {}},
            new int[] {primary ? 0xff37574e : 0xff86929c, primary ? 0xff09251e : INK}));
    b.setOnClickListener(v -> run.run());
    return b;
  }

  private Button button(LinearLayout p, String label, boolean primary, Runnable run) {
    Button b = makeButton(label, primary, run);
    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
    lp.topMargin = dp(7);
    p.addView(b, lp);
    return b;
  }

  private View setting(LinearLayout group, String name, String value, Runnable action) {
    if (group.getChildCount() > 0) rule(group);
    LinearLayout cell = new LinearLayout(this);
    cell.setGravity(Gravity.CENTER_VERTICAL);
    cell.setMinimumHeight(dp(53));
    cell.setPadding(dp(14), dp(10), dp(12), dp(10));
    cell.setFocusable(true);
    cell.setBackground(ripple(bg(CARD, 0)));
    TextView label = text(cell, name, 15, INK, true);
    label.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1.30f));
    if (!value.isEmpty()) {
      gap(cell, 7);
      TextView v = text(cell, value, 13, "On".equals(value) ? ACCENT : MUTED, false);
      v.setGravity(Gravity.END);
      v.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));
    }
    gap(cell, 5);
    cell.addView(ConsoleArt.icon(this, "chevron", 0xff81919e), dp(14), dp(16));
    cell.setOnClickListener(v -> action.run());
    group.addView(cell);
    return cell;
  }
}
