package dev.jeremiah.zik2;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

import android.app.AlertDialog;
import android.os.Looper;
import android.view.*;
import android.widget.*;
import java.io.IOException;
import java.util.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;
import org.robolectric.shadows.ShadowAlertDialog;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, qualifiers = "w360dp-h780dp-port-xxhdpi")
@LooperMode(LooperMode.Mode.PAUSED)
public class StudioSmoke extends DebugUiFixture {
  static <T extends View> T find(View v, Class<T> cls, List<T> result) {
    if (cls.isInstance(v)) result.add(cls.cast(v));
    if (v instanceof ViewGroup) {
      ViewGroup group = (ViewGroup) v;
      for (int i = 0; i < group.getChildCount(); i++) find(group.getChildAt(i), cls, result);
    }
    return result.isEmpty() ? null : result.get(0);
  }

  static SoundWheelView wheel(MainActivity a) {
    SoundWheelView b =
        find(a.findViewById(android.R.id.content), SoundWheelView.class, new ArrayList<>());
    assertNotNull(b);
    return b;
  }

  static void touch(MainActivity a, int r, int angle) {
    SoundWheelView card = wheel(a);
    View slider = null;
    for (int i = 0; i < card.getChildCount(); i++) {
      View v = card.getChildAt(i);
      if (v.getClass().getSimpleName().equals("Wheel")) slider = v;
    }
    assertNotNull(slider);
    int size = 720;
    slider.measure(
        View.MeasureSpec.makeMeasureSpec(size, View.MeasureSpec.EXACTLY),
        View.MeasureSpec.makeMeasureSpec(size, View.MeasureSpec.AT_MOST));
    slider.layout(0, 0, slider.getMeasuredWidth(), slider.getMeasuredHeight());
    float cx = slider.getWidth() / 2f, cy = slider.getHeight() / 2f;
    float span =
        Math.min(cx, cy) - Math.round(slider.getResources().getDisplayMetrics().density * 12);
    float x = cx + (float) Math.cos(Math.toRadians(angle)) * span * r / 100f;
    float y = cy - (float) Math.sin(Math.toRadians(angle)) * span * r / 100f;
    int[] actions = {MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP};
    for (int action : actions) {
      long now = android.os.SystemClock.uptimeMillis();
      MotionEvent e =
          MotionEvent.obtain(now, now, action, action == 0 ? cx : x, action == 0 ? cy : y, 0);
      assertTrue(slider.onTouchEvent(e));
      e.recycle();
    }
    assertEquals(r, card.getRadiusValue());
    assertEquals(angle, card.getAngleValue());
  }

  static void save(MainActivity a, String name) throws Exception {
    UiSmoke.await(a, "Profiles").performClick();
    UiSmoke.await(a, "Save current settings").performClick();
    shadowOf(Looper.getMainLooper()).idle();
    AlertDialog d = ShadowAlertDialog.getLatestAlertDialog();
    UiSmoke.edit(d.getWindow().getDecorView(), null).setText(name);
    d.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
    UiSmoke.await(a, name);
  }

  static String profile(MainActivity a, String name, String key) throws Exception {
    return new org.json.JSONObject(
            a.getSharedPreferences("sound-profiles", 0).getString(name, "{}"))
        .optString(key);
  }

  @Test
  public void offlineHomeHandsDraftToDemoWithoutApplyingIt() throws Exception {
    ActivityController<MainActivity> c = LifecycleSmoke.start();
    MainActivity a = c.get();
    try {
      UiSmoke.await(a, "Sound studio");
      assertNull(UiSmoke.search(a.getWindow().getDecorView(), "Apply tuning"));
      touch(a, 77, 213);
      assertNull(shadowOf(a).getLastRequestedPermission());
      UiSmoke.await(a, "Try demo").performClick();
      UiSmoke.await(a, "Battery  72%");
      assertEquals(77, wheel(a).getRadiusValue());
      assertEquals(213, wheel(a).getAngleValue());
      assertEquals("0,0", ((Map<?, ?>) LifecycleSmoke.field(a, "values").get(a)).get("thumb"));
      touch(a, 63, 37);
      assertEquals("0,0", ((Map<?, ?>) LifecycleSmoke.field(a, "values").get(a)).get("thumb"));
      UiSmoke.await(a, "Apply tuning").performClick();
      LifecycleSmoke.drain(a);
      UiSmoke.await(a, "Demo wheel position applied.");
      assertEquals("63,37", ((Map<?, ?>) LifecycleSmoke.field(a, "values").get(a)).get("thumb"));
    } finally {
      c.pause().stop().destroy();
    }
  }

  @Test
  public void liveApplyReadsBackAndProfilesRecallCustomPositions() throws Exception {
    ActivityController<MainActivity> c = LifecycleSmoke.start();
    MainActivity a = c.get();
    LifecycleSmoke.RecordedLink spy = new LifecycleSmoke.RecordedLink();
    try {
      LifecycleSmoke.installFake(a, spy);
      touch(a, 72, 215);
      assertTrue(spy.log.toString(), spy.log.isEmpty());
      save(a, "Before apply");
      assertEquals("0,0", profile(a, "Before apply", "thumb"));
      UiSmoke.await(a, "Sound").performClick();
      assertEquals(72, wheel(a).getRadiusValue());
      UiSmoke.await(a, "Apply tuning").performClick();
      LifecycleSmoke.drain(a);
      UiSmoke.await(a, "Headset confirmed the wheel position.");
      assertEquals(
          Arrays.asList(
              "/api/audio/thumb_equalizer/value/set?arg=" + ThumbWheel.argument(72, 215),
              "/api/audio/thumb_equalizer/value/get"),
          spy.log);
      save(a, "Custom listening curve");
      assertEquals("72,215", profile(a, "Custom listening curve", "thumb"));
      UiSmoke.await(a, "Sound").performClick();
      UiSmoke.await(a, "Flat").performClick();
      UiSmoke.await(a, "Apply tuning").performClick();
      LifecycleSmoke.drain(a);
      UiSmoke.await(a, "Profiles").performClick();
      ((View) UiSmoke.await(a, "Custom listening curve").getParent()).performClick();
      shadowOf(Looper.getMainLooper()).idle();
      ShadowAlertDialog.getLatestAlertDialog()
          .getButton(AlertDialog.BUTTON_POSITIVE)
          .performClick();
      LifecycleSmoke.drain(a);
      assertEquals(
          "215",
          spy.fixture.get("/api/audio/thumb_equalizer/value/get", "thumb_equalizer").get("theta"));
      UiSmoke.await(a, "Sound").performClick();
      assertEquals(72, wheel(a).getRadiusValue());
    } finally {
      c.pause().stop().destroy();
    }
  }

  @Test
  public void wheelMismatchIsNeverSavedAsConfirmedAndCanRetry() throws Exception {
    ActivityController<MainActivity> c = LifecycleSmoke.start();
    MainActivity a = c.get();
    LifecycleSmoke.RecordedLink spy = new LifecycleSmoke.RecordedLink();
    try {
      LifecycleSmoke.installFake(a, spy);
      LifecycleSmoke.set(
          a,
          "headset",
          new Headset(
              new Headset.Link() {
                public Map<String, String> get(String p, String t) throws IOException {
                  return spy.get(p, t);
                }

                public void set(String p, String val) {
                  spy.log.add("dropped write " + p);
                }
              }));
      touch(a, 72, 215);
      UiSmoke.await(a, "Apply tuning").performClick();
      LifecycleSmoke.drain(a);
      assertTrue(
          ((String) LifecycleSmoke.field(a, "status").get(a))
              .startsWith("Wheel position unconfirmed."));
      assertEquals(72, wheel(a).getRadiusValue());
      assertFalse(((Map<?, ?>) LifecycleSmoke.field(a, "values").get(a)).containsKey("thumb"));
      save(a, "Unconfirmed");
      assertEquals("", profile(a, "Unconfirmed", "thumb"));
      UiSmoke.await(a, "Sound").performClick();
      LifecycleSmoke.set(a, "headset", new Headset(spy));
      UiSmoke.await(a, "Apply tuning").performClick();
      LifecycleSmoke.drain(a);
      UiSmoke.await(a, "Headset confirmed the wheel position.");
    } finally {
      c.pause().stop().destroy();
    }
  }

  @Test
  public void readHeadsetDataRunsOnlyOnDemandAndNeverWrites() throws Exception {
    ActivityController<MainActivity> c = LifecycleSmoke.start();
    MainActivity a = c.get();
    LifecycleSmoke.RecordedLink spy = new LifecycleSmoke.RecordedLink();
    try {
      LifecycleSmoke.installFake(a, spy);
      LifecycleSmoke.set(a, "inspector", new HeadsetInspector(spy));
      UiSmoke.await(a, "Headset").performClick();
      assertTrue(spy.log.isEmpty());
      ((View) UiSmoke.await(a, "Read headset data").getParent()).performClick();
      LifecycleSmoke.drain(a);
      assertEquals(
          Arrays.asList(
              "/api/audio/track/metadata/get",
              "/api/audio/source/get",
              "/api/audio/preset/current/get",
              "/api/audio/preset/bypass/get",
              "/api/audio/preset/counter/get"),
          spy.log);
      AlertDialog d = ShadowAlertDialog.getLatestAlertDialog();
      String message = ((TextView) d.findViewById(android.R.id.message)).getText().toString();
      assertTrue(message.contains("Studio demo"));
      assertTrue(message.contains("a2dp"));
      assertTrue(message.contains("Sync counter"));
    } finally {
      c.pause().stop().destroy();
    }
  }

  static android.widget.ListView compare(MainActivity a) throws Exception {
    ((View) UiSmoke.await(a, "Compare headset preset").getParent()).performClick();
    LifecycleSmoke.drain(a);
    AlertDialog d = ShadowAlertDialog.getLatestAlertDialog();
    assertTrue(d.isShowing());
    ListView choices = d.getListView();
    assertEquals("Hear preset", choices.getAdapter().getItem(0));
    assertEquals("Bypass preset", choices.getAdapter().getItem(1));
    return choices;
  }

  static void selectBranch(ListView choices, int which, MainActivity a) throws Exception {
    choices.performItemClick(
        choices.getAdapter().getView(which, null, choices),
        which,
        choices.getAdapter().getItemId(which));
    LifecycleSmoke.drain(a);
  }

  @Test
  public void abDemoReopensWithTheConfirmedBypassSetting() throws Exception {
    ActivityController<MainActivity> c = LifecycleSmoke.start();
    MainActivity a = c.get();
    try {
      UiSmoke.await(a, "Try demo").performClick();
      UiSmoke.await(a, "Battery  72%");
      ListView choices = compare(a);
      assertEquals(0, choices.getCheckedItemPosition());
      selectBranch(choices, 1, a);
      UiSmoke.await(a, "Headset preset bypassed.");
      choices = compare(a);
      assertEquals(1, choices.getCheckedItemPosition());
      selectBranch(choices, 0, a);
      UiSmoke.await(a, "Headset preset enabled.");
      assertEquals(0, compare(a).getCheckedItemPosition());
    } finally {
      c.pause().stop().destroy();
    }
  }

  @Test
  public void abLiveReadsOnlyBypassAndChecksAfterWrite() throws Exception {
    ActivityController<MainActivity> c = LifecycleSmoke.start();
    MainActivity a = c.get();
    LifecycleSmoke.RecordedLink spy = new LifecycleSmoke.RecordedLink();
    try {
      LifecycleSmoke.installFake(a, spy);
      LifecycleSmoke.set(a, "inspector", new HeadsetInspector(spy));
      ListView choices = compare(a);
      assertEquals(Arrays.asList("/api/audio/preset/bypass/get"), spy.log);
      selectBranch(choices, 0, a);
      assertEquals(1, spy.log.size());
      spy.log.clear();
      selectBranch(compare(a), 1, a);
      UiSmoke.await(a, "Headset preset bypassed.");
      assertEquals(
          Arrays.asList(
              "/api/audio/preset/bypass/get",
              "/api/audio/preset/bypass/set?arg=true",
              "/api/audio/preset/bypass/get"),
          spy.log);
      assertEquals("true", spy.fixture.get("/api/audio/preset/bypass/get", "preset").get("bypass"));
    } finally {
      c.pause().stop().destroy();
    }
  }
}
