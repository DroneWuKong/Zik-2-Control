package dev.jeremiah.zik2;

import static org.junit.Assert.*;

import android.app.AlertDialog;
import android.content.ClipboardManager;
import android.view.View;
import java.io.IOException;
import java.lang.reflect.Method;
import java.util.Map;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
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

  @Before
  public void start() throws Exception {
    controller = LifecycleSmoke.start();
    a = controller.get();
  }

  @After
  public void finish() {
    controller.pause().stop().destroy();
  }

  private AlertDialog sheet() {
    return ShadowAlertDialog.getLatestAlertDialog();
  }

  private void sheetButton(String label) throws Exception {
    View v = UiSmoke.search(sheet().getWindow().getDecorView(), label);
    assertNotNull(label, v);
    assertTrue(v.isEnabled());
    v.performClick();
    LifecycleSmoke.drain(a);
  }

  private void action(int which) throws Exception {
    sheet().getButton(which).performClick();
    LifecycleSmoke.drain(a);
  }

  private void row(String label) throws Exception {
    ((View) UiSmoke.await(a, label).getParent()).performClick();
    LifecycleSmoke.drain(a);
  }

  private void openTest() throws Exception {
    UiSmoke.await(a, "Headset").performClick();
    row("2.05 headset test");
  }

  private String copy() throws Exception {
    action(AlertDialog.BUTTON_NEUTRAL);
    return a.getSystemService(ClipboardManager.class)
        .getPrimaryClip()
        .getItemAt(0)
        .getText()
        .toString();
  }

  @Test
  public void userCanSaveAndReadAfterReconnectWithoutPressingRecall() throws Exception {
    UiSmoke.await(a, "Try demo").performClick();
    LifecycleSmoke.drain(a);
    openTest();
    sheetButton("Reference");
    sheetButton("Save test preset");
    action(AlertDialog.BUTTON_NEGATIVE);
    assertFalse(UiSmoke.search(sheet().getWindow().getDecorView(), "Recall saved ID").isEnabled());
    sheetButton("Save test preset");
    action(AlertDialog.BUTTON_POSITIVE);
    String saved = copy();
    assertTrue(saved, saved.contains("Simulated headset"));
    assertTrue(saved, saved.contains("Saved name   Zik-Reference-"));
    assertTrue(saved, saved.contains("Active after save   Confirmed"));
    String id = saved.split("ID returned by save   ")[1].split("\n")[0];
    row("Exit demo");
    UiSmoke.await(a, "Try demo").performClick();
    LifecycleSmoke.drain(a);
    openTest();
    String reconnect = copy();
    assertTrue(reconnect, reconnect.contains("First active ID this connection   " + id));
    assertTrue(reconnect, reconnect.contains("Saved ID was already active on first read"));
    row("2.05 headset test");
    sheetButton("Recall saved ID");
    action(AlertDialog.BUTTON_POSITIVE);
    assertTrue(copy().contains("Recall confirmed by active ID #" + id));
    assertTrue(a.getSharedPreferences("onboard-preset-test", 0).getAll().isEmpty());
  }

  private static final class Peer implements Headset.Link {
    final DemoLink remote = new DemoLink();
    boolean uncertain;
    int saves, recalls;

    public Map<String, String> get(String path, String tag) throws IOException {
      return remote.get(path, tag);
    }

    public void set(String path, String argument) throws IOException {
      remote.set(path, argument);
    }

    public Map<String, String> saveNewPreset(String name) throws IOException {
      saves++;
      Map<String, String> result = remote.saveNewPreset(name);
      if (uncertain) throw new IOException("No reply");
      return result;
    }

    public void activatePreset(int id) throws IOException {
      recalls++;
      remote.activatePreset(id);
    }
  }

  private void connect(Peer peer, String key) throws Exception {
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
    openTest();
  }

  @Test
  public void bothReceiptsSurviveActivityRestartAndRetainTheFirstReadBeforeRecall()
      throws Exception {
    Peer remote = new Peer();
    connect(remote, "pair-a");
    sheetButton("Save test preset");
    action(AlertDialog.BUTTON_POSITIVE);
    String bass = copy().split("ID returned by save   ")[1].split("\n")[0];
    row("2.05 headset test");
    sheetButton("Reference");
    sheetButton("Save test preset");
    action(AlertDialog.BUTTON_POSITIVE);
    String reference = copy().split("ID returned by save   ")[1].split("\n")[0];
    assertNotEquals(reference, bass);

    controller.pause().stop().destroy();
    controller = LifecycleSmoke.start();
    a = controller.get();
    connect(remote, "pair-a");
    sheetButton("Gentle bass");
    String observed = copy();
    assertTrue(observed.contains("ID returned by save   " + bass));
    assertTrue(observed.contains("First active ID this connection   " + reference));
    assertTrue(observed.contains("First read returned a different ID"));
    assertEquals(0, remote.recalls);
    row("2.05 headset test");
    sheetButton("Recall saved ID");
    action(AlertDialog.BUTTON_POSITIVE);
    String recalled = copy();
    assertTrue(recalled.contains("First active ID this connection   " + reference));
    assertTrue(recalled.contains("Latest active ID   " + bass));
    assertTrue(recalled.contains("Recall confirmed by active ID #" + bass));
    assertEquals(1, remote.recalls);
    assertEquals(2, remote.saves);
  }

  @Test
  public void ambiguousSaveIsReportedAndNeverReplayedOnReconnect() throws Exception {
    Peer remote = new Peer();
    remote.uncertain = true;
    connect(remote, "pair-a");
    sheetButton("Save test preset");
    action(AlertDialog.BUTTON_POSITIVE);
    String report = copy();
    assertTrue(report, report.contains("Physical headset"));
    assertTrue(report, report.contains("Unconfirmed save"));
    assertFalse(report, report.contains("ID returned by save"));
    row("Disconnect");
    connect(remote, "pair-a");
    sheetButton("Read active ID again");
    assertTrue(copy().contains("Unconfirmed save"));
    assertEquals(1, remote.saves);
    assertEquals(0, remote.recalls);
    row("Disconnect");
    connect(new Peer(), "pair-b");
    assertFalse(copy().contains("Unconfirmed save"));
  }
}
