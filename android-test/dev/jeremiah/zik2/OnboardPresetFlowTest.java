package dev.jeremiah.zik2;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.view.View;
import android.widget.ListView;
import java.io.IOException;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.Map;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;
import org.robolectric.shadows.ShadowAlertDialog;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, manifest = Config.NONE)
@LooperMode(LooperMode.Mode.PAUSED)
public final class OnboardPresetFlowTest {
  private MainActivity a;
  private ActivityController<MainActivity> controller;
  private SharedPreferences saved;
  private final Peer peer = new Peer();

  @Before
  public void start() {
    RuntimeEnvironment.getApplication().getApplicationInfo().flags &=
        ~ApplicationInfo.FLAG_DEBUGGABLE;
    controller = LifecycleSmoke.start();
    a = controller.get();
    saved = a.getSharedPreferences("onboard-preset-test", 0);
  }

  @After
  public void finish() {
    controller.pause().stop().destroy();
  }

  private static final class Peer implements Headset.Link {
    final DemoLink remote = new DemoLink();
    int saves, recalls, current;
    boolean uncertain;

    public Map<String, String> get(String path, String tag) throws IOException {
      if ("/api/audio/preset/current/get".equals(path))
        return Collections.singletonMap("id", Integer.toString(current));
      return remote.get(path, tag);
    }

    public void set(String path, String arg) throws IOException {
      remote.set(path, arg);
    }

    public Map<String, String> saveNewPreset(String name) throws IOException {
      saves++;
      Map<String, String> result = remote.saveNewPreset(name);
      if (uncertain) throw new IOException("No reply");
      current = Integer.parseInt(result.get("id"));
      return result;
    }

    public void activatePreset(int id) {
      recalls++;
      current = id;
    }
  }

  private void connect(String key) throws Exception {
    LifecycleSmoke.set(a, "deviceKey", key);
    LifecycleSmoke.set(a, "deviceName", "Paired Zik");
    LifecycleSmoke.set(a, "headset", new Headset(peer));
    Method start = MainActivity.class.getDeclaredMethod("createSessionTools", Headset.Link.class);
    start.setAccessible(true);
    start.invoke(a, peer);
    Method refresh = MainActivity.class.getDeclaredMethod("refresh");
    refresh.setAccessible(true);
    refresh.invoke(a);
    LifecycleSmoke.drain(a);
    UiSmoke.await(a, "Headset").performClick();
  }

  private AlertDialog sheet() {
    return ShadowAlertDialog.getLatestAlertDialog();
  }

  private void row(String label) throws Exception {
    ((View) UiSmoke.await(a, label).getParent()).performClick();
    LifecycleSmoke.drain(a);
  }

  private String option(int index) {
    return sheet().getListView().getAdapter().getItem(index).toString();
  }

  private void select(int index) throws Exception {
    ListView options = sheet().getListView();
    options.performItemClick(
        options.getAdapter().getView(index, null, options),
        index,
        options.getAdapter().getItemId(index));
    LifecycleSmoke.drain(a);
  }

  private void action(int which) throws Exception {
    sheet().getButton(which).performClick();
    LifecycleSmoke.drain(a);
  }

  @Test
  public void releaseHomeAndHeadsetOmitTestSurfaces() throws Exception {
    View root = a.getWindow().getDecorView();
    assertNotNull(UiSmoke.search(root, "Saved profiles"));
    assertNull(UiSmoke.search(root, "Try demo"));
    assertNull(UiSmoke.search(root, "Cue & gesture preview"));
    connect("pair-a");
    assertNotNull(UiSmoke.search(root, "Headset EQ presets"));
    assertNull(UiSmoke.search(root, "Firmware testing"));
    assertNull(UiSmoke.search(root, "2.05 headset test"));
    assertNull(UiSmoke.search(root, "Cue & gesture preview"));
  }

  @Test
  public void existing093ReceiptRecallsWithoutCreatingAnotherPresetAndStaysDeviceScoped()
      throws Exception {
    saved
        .edit()
        .putInt("device/pair-a/1/id", 1)
        .putString("device/pair-a/1/name", "Zik-Gentle-bass-old")
        .commit();
    connect("pair-a");
    row("Headset EQ presets");
    assertEquals("Gentle bass · #1", option(1));
    assertEquals(0, peer.recalls);
    select(1);
    assertEquals(1, peer.recalls);
    assertEquals(1, peer.current);
    assertEquals(0, peer.saves);
    row("Disconnect");
    connect("pair-b");
    row("Headset EQ presets");
    assertEquals("Save Gentle bass…", option(1));
  }

  @Test
  public void newPresetRequiresConfirmationAndTheNextSelectionRecallsIt() throws Exception {
    connect("pair-a");
    row("Headset EQ presets");
    select(0);
    action(AlertDialog.BUTTON_NEGATIVE);
    assertEquals(0, peer.saves);
    row("Headset EQ presets");
    select(0);
    action(AlertDialog.BUTTON_POSITIVE);
    int id = saved.getInt("device/pair-a/0/id", 0);
    assertTrue(id > 0);
    row("Headset EQ presets");
    assertEquals("Reference · #" + id, option(0));
    select(0);
    assertEquals(1, peer.saves);
    assertEquals(1, peer.recalls);
  }

  @Test
  public void ambiguousSaveWarnsBeforeRetryAndReconnectNeverReplaysIt() throws Exception {
    peer.uncertain = true;
    connect("pair-a");
    row("Headset EQ presets");
    select(1);
    action(AlertDialog.BUTTON_POSITIVE);
    assertTrue(saved.contains("device/pair-a/1/pending"));
    row("Disconnect");
    connect("pair-a");
    row("Headset EQ presets");
    select(1);
    assertTrue(shadowOf(sheet()).getMessage().toString().contains("may create another preset"));
    action(AlertDialog.BUTTON_NEGATIVE);
    assertEquals(1, peer.saves);
    assertEquals(0, peer.recalls);
  }
}
