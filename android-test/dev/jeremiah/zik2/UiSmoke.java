package dev.jeremiah.zik2;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.pm.PackageManager;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.*;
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
public class UiSmoke extends DebugUiFixture {
  static View search(View v, String label) {
    if (v instanceof TextView && label.contentEquals(((TextView) v).getText())) return v;
    if (v instanceof ViewGroup) {
      ViewGroup g = (ViewGroup) v;
      for (int i = 0; i < g.getChildCount(); i++) {
        View q = search(g.getChildAt(i), label);
        if (q != null) return q;
      }
    }
    return null;
  }

  static View await(MainActivity a, String label) throws Exception {
    View q = null;
    for (int i = 0; i < 80; i++) {
      shadowOf(Looper.getMainLooper()).idle();
      q = search(a.getWindow().getDecorView(), label);
      if (q != null) return q;
      Thread.sleep(25);
    }
    throw new AssertionError("Missing: " + label);
  }

  static EditText edit(View v, String description) {
    if (v instanceof EditText
        && (description == null || description.contentEquals(v.getContentDescription())))
      return (EditText) v;
    if (v instanceof ViewGroup) {
      ViewGroup g = (ViewGroup) v;
      for (int i = 0; i < g.getChildCount(); i++) {
        EditText out = edit(g.getChildAt(i), description);
        if (out != null) return out;
      }
    }
    return null;
  }

  @Test
  public void demoEditsAndSavesProfilesAndEqDraft() throws Exception {
    ActivityController<MainActivity> activity = Robolectric.buildActivity(MainActivity.class);
    MainActivity a = activity.get();
    a.setTheme(a.getResources().getIdentifier("AppTheme", "style", "dev.jeremiah.zik2"));
    activity.setup();
    try {
      await(a, "Try demo").performClick();
      await(a, "Battery  72%");
      ((View) await(a, "Five-band parametric EQ").getParent()).performClick();
      shadowOf(Looper.getMainLooper()).idle();
      AlertDialog eq = ShadowAlertDialog.getLatestAlertDialog();
      EditText value = edit(eq.getWindow().getDecorView(), "Band 1 gain in dB");
      assertNotNull(value);
      value.setText("13");
      eq.getButton(DialogInterface.BUTTON_POSITIVE).performClick();
      assertNotNull(value.getError());
      value.setText("3");
      eq.getButton(DialogInterface.BUTTON_NEUTRAL).performClick();
      assertFalse(eq.isShowing());
      ((View) await(a, "Five-band parametric EQ").getParent()).performClick();
      shadowOf(Looper.getMainLooper()).idle();
      eq = ShadowAlertDialog.getLatestAlertDialog();
      assertEquals(
          3.0,
          Double.parseDouble(
              edit(eq.getWindow().getDecorView(), "Band 1 gain in dB").getText().toString()),
          0.0);
      eq.getButton(DialogInterface.BUTTON_POSITIVE).performClick();
      await(a, "Profiles").performClick();
      await(a, "Save current settings").performClick();
      shadowOf(Looper.getMainLooper()).idle();
      AlertDialog save = ShadowAlertDialog.getLatestAlertDialog();
      EditText name = edit(save.getWindow().getDecorView(), null);
      assertNotNull(name);
      name.setText("Robolectric test profile");
      save.getButton(DialogInterface.BUTTON_POSITIVE).performClick();
      View prof = await(a, "Robolectric test profile");
      ((View) prof.getParent()).performClick();
      shadowOf(Looper.getMainLooper()).idle();
      ShadowAlertDialog.getLatestAlertDialog()
          .getButton(DialogInterface.BUTTON_POSITIVE)
          .performClick();
      await(a, "Robolectric test profile");
      assertTrue(
          a.getSharedPreferences("demo-sound-profiles", 0).contains("Robolectric test profile"));
      assertFalse(a.getSharedPreferences("sound-profiles", 0).contains("Robolectric test profile"));
    } finally {
      activity.pause().stop().destroy();
    }
  }

  @Test
  public void entryPermissionDemoChangeAndExit() throws Exception {
    ActivityController<MainActivity> activity = Robolectric.buildActivity(MainActivity.class);
    MainActivity a = activity.get();
    a.setTheme(a.getResources().getIdentifier("AppTheme", "style", "dev.jeremiah.zik2"));
    activity.setup();
    try {
      await(a, "Choose paired headphones").performClick();
      assertArrayEquals(
          new String[] {android.Manifest.permission.BLUETOOTH_CONNECT},
          shadowOf(a).getLastRequestedPermission().requestedPermissions);
      a.onRequestPermissionsResult(
          4,
          new String[] {android.Manifest.permission.BLUETOOTH_CONNECT},
          new int[] {PackageManager.PERMISSION_DENIED});
      assertNotNull(await(a, "Try demo"));
      AlertDialog denied = ShadowAlertDialog.getLatestAlertDialog();
      if (denied != null) denied.dismiss();
      await(a, "Try demo").performClick();
      assertNotNull(await(a, "Battery  72%"));
      assertNotNull(await(a, "Firmware  2.05"));
      View clean = await(a, "Noise control mode");
      ((View) clean.getParent()).performClick();
      AlertDialog choose = ShadowAlertDialog.getLatestAlertDialog();
      ListView choices = choose.getListView();
      assertNotNull(choices);
      assertEquals(5, choices.getAdapter().getCount());
      choices.performItemClick(
          choices.getAdapter().getView(4, null, choices), 4, choices.getAdapter().getItemId(4));
      assertNotNull(await(a, "Maximum street mode"));
      await(a, "Headset").performClick();
      assertNotNull(await(a, "Bluetooth auto-connect"));
      await(a, "Profiles").performClick();
      assertNotNull(await(a, "Save current settings"));
      await(a, "Headset").performClick();
      ((View) await(a, "Exit demo").getParent()).performClick();
      assertNotNull(await(a, "Try demo"));
    } finally {
      activity.pause().stop().destroy();
    }
  }
}
