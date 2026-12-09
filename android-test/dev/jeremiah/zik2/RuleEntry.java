package dev.jeremiah.zik2;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.Spinner;
import android.widget.Switch;
import java.io.IOException;
import java.lang.reflect.Field;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
@LooperMode(LooperMode.Mode.PAUSED)
public class RuleEntry extends DebugUiFixture {
  static Object field(Object owner, String name) throws Exception {
    Field f = owner.getClass().getDeclaredField(name);
    f.setAccessible(true);
    return f.get(owner);
  }

  static void set(Object owner, String name, Object value) throws Exception {
    Field f = owner.getClass().getDeclaredField(name);
    f.setAccessible(true);
    f.set(owner, value);
  }

  static void openRules(MainActivity a) throws Exception {
    View row = UiSmoke.await(a, "Track rules");
    ((View) row.getParent()).performClick();
    RuleFlows.idle();
  }

  static Spinner spinner(View v) {
    if (v instanceof Spinner) return (Spinner) v;
    if (v instanceof ViewGroup) {
      ViewGroup g = (ViewGroup) v;
      for (int i = 0; i < g.getChildCount(); i++) {
        Spinner s = spinner(g.getChildAt(i));
        if (s != null) return s;
      }
    }
    return null;
  }

  static void addRule(String artist, String profile) {
    RuleFlows.dlgButton(-1);
    Spinner s = spinner(RuleFlows.latest().getWindow().getDecorView());
    assertNotNull(s);
    int position = -1;
    for (int i = 0; i < s.getCount(); i++) if (profile.equals(s.getItemAtPosition(i))) position = i;
    assertTrue(position >= 0);
    s.setSelection(position);
    ((EditText) RuleFlows.find("Artist")).setText(artist);
    RuleFlows.dlgButton(-1);
  }

  static void waitTuning(MainActivity a, String expected) throws Exception {
    for (int i = 0; i < 200; i++) {
      shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(150));
      if (expected.equals(((Map<?, ?>) field(a, "values")).get("thumb"))
          && !(Boolean) field(a, "busy")) return;
      Thread.sleep(5);
    }
    assertEquals(expected, ((Map<?, ?>) field(a, "values")).get("thumb"));
    assertFalse((Boolean) field(a, "busy"));
  }

  static class CountWrites implements Headset.Link {
    final Headset.Link delegate;
    final AtomicInteger writes = new AtomicInteger();

    CountWrites(Headset.Link delegate) {
      this.delegate = delegate;
    }

    public Map<String, String> get(String endpoint, String tag) throws IOException {
      return delegate.get(endpoint, tag);
    }

    public void set(String endpoint, String arg) throws IOException {
      writes.incrementAndGet();
      delegate.set(endpoint, arg);
    }
  }

  @Test
  public void createsRulesAndSwitchesActualDemoProfileOnlyInForeground() throws Exception {
    ActivityController<MainActivity> life = Robolectric.buildActivity(MainActivity.class);
    MainActivity a = life.get();
    a.setTheme(a.getResources().getIdentifier("AppTheme", "style", "dev.jeremiah.zik2"));
    a.getSharedPreferences("demo-sound-profiles", 0)
        .edit()
        .putString("Bass desk", "{\"thumb\":\"72,215\"}")
        .putString("Night", "{\"thumb\":\"55,80\"}")
        .apply();
    life.setup().windowFocusChanged(true);
    try {
      UiSmoke.await(a, "Try demo").performClick();
      UiSmoke.await(a, "Battery  72%");
      waitTuning(a, "0,0");
      Headset original = (Headset) field(a, "headset");
      DemoLink demo = (DemoLink) field(original, "link");
      CountWrites recorder = new CountWrites(demo);
      set(a, "headset", new Headset(recorder));
      UiSmoke.await(a, "Profiles").performClick();
      openRules(a);
      addRule("Zik 2 Control", "Bass desk");
      addRule("Northline", "Night");
      ((Switch) RuleFlows.find("Automatic profile switching")).setChecked(true);
      RuleFlows.dlgButton(-2);
      waitTuning(a, "72,215");
      assertEquals("72,215", original.readThumb());
      assertEquals(1, recorder.writes.get());

      openRules(a);
      RuleFlows.click("Choose demo track");
      RuleFlows.latest().getListView().performItemClick(null, 1, 1);
      for (int i = 0; i < 80; i++) {
        RuleFlows.idle();
        if (RuleFlows.latest().isShowing()
            && RuleFlows.find(RuleFlows.latest().getWindow().getDecorView(), "Choose demo track")
                != null) break;
        Thread.sleep(5);
      }
      RuleFlows.dlgButton(-2);
      waitTuning(a, "55,80");
      assertEquals("55,80", original.readThumb());
      assertEquals(2, recorder.writes.get());
      RuleFlows.advance(15_000);
      RuleFlows.idle();
      assertEquals(2, recorder.writes.get());

      life.pause();
      Map<String, String> next = new HashMap<>();
      next.put("artist", "Zik 2 Control");
      next.put("title", "Returning track");
      next.put("playing", "true");
      demo.setDemoTrack(next);
      RuleFlows.advance(30_000);
      assertEquals(2, recorder.writes.get());
      assertEquals("55,80", original.readThumb());
      life.resume().windowFocusChanged(true);
      waitTuning(a, "72,215");
      assertEquals(3, recorder.writes.get());
    } finally {
      life.pause().stop().destroy();
    }
  }
}
