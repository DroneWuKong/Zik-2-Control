package dev.jeremiah.zik2;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.ShortcutManager;
import android.os.Looper;
import android.view.*;
import android.widget.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowAlertDialog;

@RunWith(RobolectricTestRunner.class)
@Config(manifest = Config.NONE, sdk = 35, qualifiers = "w360dp-h740dp-port-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class Studio09Flows extends DebugUiFixture {
  static View byDescription(View root, String value) {
    if (value.contentEquals(
        root.getContentDescription() == null ? "" : root.getContentDescription())) return root;
    if (root instanceof ViewGroup) {
      ViewGroup g = (ViewGroup) root;
      for (int i = 0; i < g.getChildCount(); i++) {
        View v = byDescription(g.getChildAt(i), value);
        if (v != null) return v;
      }
    }
    return null;
  }

  static void clickRow(MainActivity a, String name) throws Exception {
    ((View) UiSmoke.await(a, name).getParent()).performClick();
  }

  static void shot(MainActivity a, String name) throws Exception {
    shadowOf(Looper.getMainLooper()).idle();
    VisualScreens.save(name, VisualScreens.frame(VisualScreens.app(a), 1080, 2220, false));
  }

  @Test
  public void opensSecondStudioAndAppliesOnlyAfterConfirmation() throws Exception {
    ActivityController<MainActivity> c = LifecycleSmoke.start();
    MainActivity a = c.get();
    try {
      UiSmoke.await(a, "Try demo").performClick();
      UiSmoke.await(a, "Battery  72%");
      UiSmoke.await(a, "Soundstage").performClick();
      UiSmoke.await(a, "Living room").performClick();
      shadowOf(Looper.getMainLooper()).idle();
      AlertDialog rooms = ShadowAlertDialog.getLatestAlertDialog();
      int jazz = -1;
      for (int i = 0; i < rooms.getListView().getCount(); i++)
        if ("Jazz club".equals(rooms.getListView().getItemAtPosition(i))) jazz = i;
      assertTrue(jazz >= 0);
      rooms.getListView().performItemClick(null, jazz, jazz);
      Switch enable = (Switch) UiSmoke.await(a, "Concert Hall");
      enable.performClick();
      assertEquals(
          "living",
          ((java.util.Map<?, ?>) LifecycleSmoke.field(a, "values").get(a)).get("concert_room"));
      assertNotNull(byDescription(VisualScreens.app(a), "Jazz club, speaker angle 90 degrees"));
      UiSmoke.await(a, "Apply soundstage").performClick();
      LifecycleSmoke.drain(a);
      UiSmoke.await(a, "Demo soundstage applied.");
      assertEquals(
          "jazz",
          ((java.util.Map<?, ?>) LifecycleSmoke.field(a, "values").get(a)).get("concert_room"));
      assertEquals(
          "true",
          ((java.util.Map<?, ?>) LifecycleSmoke.field(a, "values").get(a)).get("concert_enabled"));
      shot(a, "studio09-soundstage");
    } finally {
      c.pause().stop().destroy();
    }
  }

  @Test
  public void opensOfflineProfileFromLauncherWithNoBluetoothPermission() throws Exception {
    Intent launch = new Intent(StudioShortcuts.PROFILES);
    ActivityController<MainActivity> c = Robolectric.buildActivity(MainActivity.class, launch);
    MainActivity a = c.get();
    a.setTheme(a.getResources().getIdentifier("AppTheme", "style", a.getPackageName()));
    a.getSharedPreferences("sound-profiles", 0)
        .edit()
        .putString("Evening listening", "{\"thumb\":\"72,215\",\"noise_mode\":\"anc,2\"}")
        .commit();
    c.setup();
    try {
      UiSmoke.await(a, "Back to studio");
      UiSmoke.await(a, "Import profiles");
      assertNull(shadowOf(a).getLastRequestedPermission());
      assertNull(LifecycleSmoke.field(a, "headset").get(a));
      clickRow(a, "Evening listening");
      shadowOf(Looper.getMainLooper()).idle();
      AlertDialog profile = ShadowAlertDialog.getLatestAlertDialog();
      assertTrue(profile.isShowing());
      assertEquals(View.GONE, profile.getButton(-1).getVisibility());
      profile.dismiss();
      shot(a, "studio09-library");
      UiSmoke.await(a, "Back to studio").performClick();
      UiSmoke.await(a, "Sound studio");
      assertTrue(a.getSystemService(ShortcutManager.class).getDynamicShortcuts().size() >= 3);
      a.onNewIntent(new Intent(StudioShortcuts.STAGE));
      UiSmoke.await(a, "Try demo").performClick();
      UiSmoke.await(a, "Apply soundstage");
      LifecycleSmoke.drain(a);
      assertNull(shadowOf(a).getLastRequestedPermission());
      a.onNewIntent(new Intent(StudioShortcuts.NOISE));
      UiSmoke.await(a, "Street");
      shot(a, "studio09-noise");
      a.onNewIntent(new Intent(StudioShortcuts.PROFILES));
      UiSmoke.await(a, "Track rules");
      shot(a, "studio09-profiles");
    } finally {
      c.pause().stop().destroy();
    }
  }

  @Test
  @Config(sdk = 35, qualifiers = "w320dp-h700dp-port-xxhdpi")
  public void narrowLargeTextStageCanScrollToApply() throws Exception {
    org.robolectric.RuntimeEnvironment.setFontScale(1.4f);
    ActivityController<MainActivity> c = LifecycleSmoke.start();
    MainActivity a = c.get();
    try {
      UiSmoke.await(a, "Try demo").performClick();
      UiSmoke.await(a, "Battery  72%");
      UiSmoke.await(a, "Soundstage").performClick();
      VisualScreens.save(
          "studio09-stage-large-text", VisualScreens.frame(VisualScreens.app(a), 960, 2100, false));
      assertTrue(UiSmoke.await(a, "Apply soundstage").isEnabled());
    } finally {
      c.pause().stop().destroy();
    }
  }
}
