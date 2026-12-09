package dev.jeremiah.zik2;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

import android.Manifest;
import android.app.AlertDialog;
import android.os.Looper;
import android.view.View;
import android.widget.ListView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;
import org.robolectric.shadows.ShadowAlertDialog;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, manifest = Config.NONE)
@LooperMode(LooperMode.Mode.PAUSED)
public final class UpgradeSmoke extends DebugUiFixture {
  private static ActivityController<MainActivity> build() {
    ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class);
    controller
        .get()
        .setTheme(
            controller
                .get()
                .getResources()
                .getIdentifier("AppTheme", "style", "dev.jeremiah.zik2"));
    return controller;
  }

  private static void quick(MainActivity a, String target, String expected) throws Exception {
    for (int i = 0; i < 120; i++) {
      shadowOf(Looper.getMainLooper()).idle();
      View control = shortcut(a.getWindow().getDecorView(), target);
      if (control != null && control.isEnabled()) {
        control.performClick();
        LifecycleSmoke.drain(a);
        assertTrue(
            "Missing selected noise shortcut: " + target,
            shortcut(a.getWindow().getDecorView(), target).isSelected());
        UiSmoke.await(a, expected);
        return;
      }
      Thread.sleep(20);
    }
    fail("Quick control never became available: " + target);
  }

  private static View shortcut(View v, String text) {
    if (v instanceof android.widget.Button
        && text.contentEquals(((android.widget.Button) v).getText())) return v;
    if (v instanceof android.view.ViewGroup) {
      android.view.ViewGroup group = (android.view.ViewGroup) v;
      for (int i = 0; i < group.getChildCount(); i++) {
        View b = shortcut(group.getChildAt(i), text);
        if (b != null) return b;
      }
    }
    return null;
  }

  @Test
  public void usesQuickControlsWithReadbackAndRetainsSelectedStrength() throws Exception {
    ActivityController<MainActivity> controller = build().setup();
    MainActivity a = controller.get();
    try {
      UiSmoke.await(a, "Try demo").performClick();
      UiSmoke.await(a, "Cancellation");
      quick(a, "Street", "Street mode");
      quick(a, "Off", "Off");
      quick(a, "ANC", "Cancellation");
      View row = UiSmoke.await(a, "Noise control mode");
      ((View) row.getParent()).performClick();
      shadowOf(Looper.getMainLooper()).idle();
      AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
      ListView list = dialog.getListView();
      list.performItemClick(
          list.getAdapter().getView(4, null, list), 4, list.getAdapter().getItemId(4));
      UiSmoke.await(a, "Maximum street mode");
      quick(a, "ANC", "Cancellation");
      quick(a, "Street", "Maximum street mode");
    } finally {
      controller.pause().stop().destroy();
    }
  }

  @Test
  public void removedBondClearsStaleShortcutAfterPermissionAndShowsPairingHelp() throws Exception {
    ActivityController<MainActivity> c = build();
    MainActivity a = c.get();
    a.getSharedPreferences("connection", 0)
        .edit()
        .putString("address", "00:26:7E:11:22:33")
        .putString("name", "Lost Zik")
        .commit();
    c.setup();
    try {
      android.bluetooth.BluetoothAdapter adapter =
          android.bluetooth.BluetoothAdapter.getDefaultAdapter();
      shadowOf(adapter).setState(android.bluetooth.BluetoothAdapter.STATE_ON);
      shadowOf(adapter).setBondedDevices(new java.util.HashSet<>());
      UiSmoke.await(a, "Reconnect to Lost Zik").performClick();
      shadowOf(org.robolectric.RuntimeEnvironment.getApplication())
          .grantPermissions(Manifest.permission.BLUETOOTH_CONNECT);
      a.onRequestPermissionsResult(
          4,
          new String[] {Manifest.permission.BLUETOOTH_CONNECT},
          new int[] {android.content.pm.PackageManager.PERMISSION_GRANTED});
      shadowOf(Looper.getMainLooper()).idle();
      assertFalse(a.getSharedPreferences("connection", 0).contains("address"));
      assertNull(UiSmoke.search(a.getWindow().getDecorView(), "Reconnect to Lost Zik"));
      UiSmoke.await(a, "Choose paired headphones");
      assertTrue(ShadowAlertDialog.getLatestAlertDialog().isShowing());
    } finally {
      c.pause().stop().destroy();
    }
  }

  @Test
  public void savedHeadsetOffersReconnectionAndDemoLeavesSavedSelectionAlone() throws Exception {
    ActivityController<MainActivity> controller = build();
    MainActivity a = controller.get();
    a.getSharedPreferences("connection", 0)
        .edit()
        .putString("address", "00:26:7E:11:22:33")
        .putString("name", "J's Zik")
        .commit();
    controller.setup();
    try {
      UiSmoke.await(a, "Reconnect to J's Zik").performClick();
      assertArrayEquals(
          new String[] {Manifest.permission.BLUETOOTH_CONNECT},
          shadowOf(a).getLastRequestedPermission().requestedPermissions);
      UiSmoke.await(a, "Try demo").performClick();
      UiSmoke.await(a, "Battery  72%");
      UiSmoke.await(a, "Headset").performClick();
      ((View) UiSmoke.await(a, "Exit demo").getParent()).performClick();
      UiSmoke.await(a, "Reconnect to J's Zik");
      UiSmoke.await(a, "Choose paired headphones");
      assertEquals(
          "00:26:7E:11:22:33", a.getSharedPreferences("connection", 0).getString("address", null));
    } finally {
      controller.pause().stop().destroy();
    }
  }
}
