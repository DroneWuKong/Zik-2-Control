package dev.jeremiah.zik2;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

import android.app.AlertDialog;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.DialogInterface;
import android.view.View;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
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
public final class FirmwareWorkflowTest {
  MainActivity activity;
  ActivityController<MainActivity> controller;
  Peer peer = new Peer();
  private static final String A = "01:23:45:67:89:AB", B = "01:23:45:67:89:CD";

  private static class Peer implements Headset.Link {
    final List<String> log = new ArrayList<>();
    final DemoLink fixture = new DemoLink();
    int active = 24;
    boolean rejectRecall;

    public Map<String, String> get(String path, String tag) throws IOException {
      log.add(path);
      if (path.equals("/api/software/version/get")) return Collections.singletonMap("sip6", "2.01");
      if (path.equals("/api/audio/preset/current/get"))
        return Collections.singletonMap("id", Integer.toString(active));
      return fixture.get(path, tag);
    }

    public void set(String path, String arg) {
      throw new AssertionError("Unexpected write " + path);
    }

    public void activatePreset(int id) throws IOException {
      log.add("activate:" + id);
      if (rejectRecall) throw new IOException("Headset declined this query");
      active = id;
    }
  }

  @Before
  public void init() throws Exception {
    controller = LifecycleSmoke.start();
    activity = controller.get();
    LifecycleSmoke.installFake(activity, new LifecycleSmoke.RecordedLink());
    LifecycleSmoke.set(activity, "inspector", new HeadsetInspector(peer));
    LifecycleSmoke.set(activity, "deviceKey", A);
    UiSmoke.await(activity, "Headset").performClick();
  }

  @After
  public void close() {
    controller.pause().stop().destroy();
  }

  private AlertDialog dialog() {
    return ShadowAlertDialog.getLatestAlertDialog();
  }

  private void row(String label) throws Exception {
    ((View) UiSmoke.await(activity, label).getParent()).performClick();
    LifecycleSmoke.drain(activity);
  }

  private void tap(int which) throws Exception {
    dialog().getButton(which).performClick();
    LifecycleSmoke.drain(activity);
  }

  @Test
  public void reportIsOnDemandReadOnlyAndCopyable() throws Exception {
    assertTrue(peer.log.isEmpty());
    row("Firmware details");
    String report = shadowOf(dialog()).getMessage().toString();
    assertTrue(report, report.contains("2.01"));
    assertTrue(report, report.contains("24"));
    assertTrue(report, report.contains("365"));
    assertTrue(report, report.contains("Controls with a current reading (12/12)"));
    assertEquals(
        Arrays.asList(
            "/api/software/version/get", "/api/audio/preset/current/get", "/api/audio/volume/get"),
        peer.log);
    tap(DialogInterface.BUTTON_NEUTRAL);
    ClipboardManager clipboard =
        (ClipboardManager) activity.getSystemService(Context.CLIPBOARD_SERVICE);
    assertEquals(report, clipboard.getPrimaryClip().getItemAt(0).getText().toString());
  }

  @Test
  public void shortcutIsIsolatedAndRecallChecksReadback() throws Exception {
    row("On-headset preset");
    assertFalse(dialog().getButton(DialogInterface.BUTTON_POSITIVE).isShown());
    tap(DialogInterface.BUTTON_NEUTRAL);
    UiSmoke.await(activity, "Shortcut #24");
    assertEquals(Collections.singletonList("/api/audio/preset/current/get"), peer.log);
    peer.active = 85;
    row("On-headset preset");
    tap(DialogInterface.BUTTON_POSITIVE);
    assertEquals(
        Arrays.asList(
            "/api/audio/preset/current/get", "activate:24", "/api/audio/preset/current/get"),
        peer.log);
    assertEquals(24, peer.active);
    LifecycleSmoke.set(activity, "deviceKey", B);
    row("On-headset preset");
    assertFalse(dialog().getButton(DialogInterface.BUTTON_POSITIVE).isShown());
  }

  @Test
  public void failedCaptureDoesNotReplaceAPreviousShortcut() throws Exception {
    row("On-headset preset");
    tap(DialogInterface.BUTTON_NEUTRAL);
    peer.active = -1;
    row("On-headset preset");
    tap(DialogInterface.BUTTON_NEUTRAL);
    UiSmoke.await(activity, "Shortcut #24");
    row("On-headset preset");
    peer.rejectRecall = true;
    tap(DialogInterface.BUTTON_POSITIVE);
    UiSmoke.await(activity, "Preset recall unconfirmed. Headset declined this query");
    assertEquals(-1, peer.active);
    assertEquals("activate:24", peer.log.get(peer.log.size() - 1));
  }
}
