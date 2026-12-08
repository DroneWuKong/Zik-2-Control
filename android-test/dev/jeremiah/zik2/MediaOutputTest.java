package dev.jeremiah.zik2;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.os.Looper;
import android.provider.Settings;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.TextView;
import java.io.Closeable;
import java.util.Collections;
import java.util.function.Consumer;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.AudioDeviceInfoBuilder;
import org.robolectric.shadows.ShadowAlertDialog;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class MediaOutputTest {
  private static TextView findText(View root, String prefix) {
    if (root instanceof TextView && ((TextView) root).getText().toString().startsWith(prefix)) {
      return (TextView) root;
    }
    if (root instanceof ViewGroup) {
      ViewGroup children = (ViewGroup) root;
      for (int i = 0; i < children.getChildCount(); i++) {
        TextView match = findText(children.getChildAt(i), prefix);
        if (match != null) return match;
      }
    }
    return null;
  }

  private static String message(AlertDialog dialog) {
    return findText(dialog.getWindow().getDecorView(), "Phone media volume").getText().toString();
  }

  private static AudioDeviceInfo output(int type) {
    return AudioDeviceInfoBuilder.newBuilder().setType(type).build();
  }

  @Test
  public void distinguishesClassicStereoFromCallAudioAndRereadsWithoutChangingVolume() {
    ActivityController<Activity> life = Robolectric.buildActivity(Activity.class).setup();
    Activity a = life.get();
    try {
      AudioManager manager = a.getSystemService(AudioManager.class);
      shadowOf(manager).setStreamMaxVolume(15);
      manager.setStreamVolume(AudioManager.STREAM_MUSIC, 7, 0);
      shadowOf(manager)
          .setOutputDevices(Collections.singletonList(output(AudioDeviceInfo.TYPE_BLUETOOTH_SCO)));
      MediaOutputUi.show(a);
      AlertDialog d = ShadowAlertDialog.getLatestAlertDialog();
      String call = message(d);
      assertTrue(call, call.contains("7 / 15"));
      assertTrue(call, call.contains("(A2DP)   Not listed"));
      assertTrue(call, call.contains("call audio   Available"));
      assertTrue(call, call.contains("tap Media output"));
      shadowOf(manager)
          .setOutputDevices(Collections.singletonList(output(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP)));
      d.getButton(DialogInterface.BUTTON_NEUTRAL).performClick();
      assertTrue(d.isShowing());
      assertTrue(message(d), message(d).contains("(A2DP)   Available"));
      assertFalse(message(d), message(d).contains("call audio"));
      assertEquals(7, manager.getStreamVolume(AudioManager.STREAM_MUSIC));
      d.getButton(DialogInterface.BUTTON_NEGATIVE).performClick();
      shadowOf(Looper.getMainLooper()).idle();
      assertEquals(
          Settings.ACTION_BLUETOOTH_SETTINGS, shadowOf(a).getNextStartedActivity().getAction());
    } finally {
      life.pause().stop().destroy();
    }
  }

  private static final class TestProbe implements MediaOutputUi.Probe {
    int starts, closes;
    Consumer<String> reply;

    public Closeable start(Activity activity, Consumer<String> update) {
      starts++;
      reply = update;
      return () -> closes++;
    }
  }

  @Test
  public void toneOnlyRunsOnTapReportsItsOwnRouteAndCancelsOnDismissal() {
    ActivityController<Activity> life = Robolectric.buildActivity(Activity.class).setup();
    try {
      Activity a = life.get();
      TestProbe probe = new TestProbe();
      MediaOutputUi.show(a, probe);
      AlertDialog d = ShadowAlertDialog.getLatestAlertDialog();
      View root = d.getWindow().getDecorView();
      Button play = (Button) findText(root, "Play quiet test tone");
      TextView status = findText(root, "The test shows");
      assertEquals(0, probe.starts);
      play.performClick();
      assertEquals(1, probe.starts);
      assertFalse(play.isEnabled());
      play.performClick();
      assertEquals(1, probe.starts);
      probe.reply.accept("This test tone used the phone speaker.");
      assertTrue(play.isEnabled());
      assertTrue(status.getText().toString().contains("phone speaker"));
      play.performClick();
      assertEquals(2, probe.starts);
      String pending = status.getText().toString();
      d.dismiss();
      shadowOf(Looper.getMainLooper()).idle();
      probe.reply.accept("This result arrived after dismissal.");
      assertEquals(pending, status.getText());
      assertEquals(1, probe.closes);
    } finally {
      life.pause().stop().destroy();
    }
  }

  @Test
  public void activityTeardownCancelsAPlayingTone() {
    ActivityController<Activity> life = Robolectric.buildActivity(Activity.class).setup();
    Activity a = life.get();
    TestProbe probe = new TestProbe();
    MediaOutputUi.show(a, probe);
    AlertDialog d = ShadowAlertDialog.getLatestAlertDialog();
    View root = d.getWindow().getDecorView();
    findText(root, "Play quiet test tone").performClick();
    TextView status = findText(root, "Checking this tone");
    a.finish();
    probe.reply.accept("Stale result");
    assertFalse(status.getText().toString().equals("Stale result"));
    life.pause().stop().destroy();
    shadowOf(Looper.getMainLooper()).idle();
    assertEquals(1, probe.closes);
  }

  @Test
  public void reportsZeroVolumeAndDoesNotAttributeAnotherOutputToTheZik() {
    ActivityController<Activity> life = Robolectric.buildActivity(Activity.class).setup();
    Activity a = life.get();
    try {
      AudioManager manager = a.getSystemService(AudioManager.class);
      shadowOf(manager).setStreamMaxVolume(15);
      manager.setStreamVolume(AudioManager.STREAM_MUSIC, 0, 0);
      shadowOf(manager)
          .setOutputDevices(Collections.singletonList(output(AudioDeviceInfo.TYPE_BLE_HEADSET)));
      MediaOutputUi.show(a);
      AlertDialog d = ShadowAlertDialog.getLatestAlertDialog();
      assertTrue(message(d), message(d).contains("0 / 15   ·   Muted"));
      assertTrue(message(d), message(d).contains("LE audio   Available"));
      assertTrue(message(d), message(d).contains("(A2DP)   Not listed"));
      assertEquals(0, manager.getStreamVolume(AudioManager.STREAM_MUSIC));
      assertNull(shadowOf(a).getLastRequestedPermission());
    } finally {
      life.pause().stop().destroy();
    }
  }
}
