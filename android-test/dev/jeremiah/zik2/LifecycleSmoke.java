package dev.jeremiah.zik2;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

import android.os.Looper;
import android.view.View;
import java.io.IOException;
import java.lang.reflect.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, manifest = Config.NONE)
@LooperMode(LooperMode.Mode.PAUSED)
public final class LifecycleSmoke {
  static final class RecordedLink implements Headset.Link {
    final DemoLink fixture = new DemoLink();
    final List<String> log = Collections.synchronizedList(new ArrayList<>());

    public Map<String, String> get(String path, String tag) throws IOException {
      log.add(path);
      return fixture.get(path, tag);
    }

    public void set(String path, String value) throws IOException {
      log.add(path + "?arg=" + value);
      fixture.set(path, value);
    }
  }

  static Field field(MainActivity a, String name) throws Exception {
    Field f = a.getClass().getDeclaredField(name);
    f.setAccessible(true);
    return f;
  }

  static void set(MainActivity a, String name, Object value) throws Exception {
    field(a, name).set(a, value);
  }

  static void drain(MainActivity a) throws Exception {
    ExecutorService worker = (ExecutorService) field(a, "io").get(a);
    for (int i = 0; i < 3; i++) {
      worker.submit(() -> {}).get(2, TimeUnit.SECONDS);
      shadowOf(Looper.getMainLooper()).idle();
    }
  }

  static ActivityController<MainActivity> start() {
    ActivityController<MainActivity> c = Robolectric.buildActivity(MainActivity.class);
    c.get()
        .setTheme(c.get().getResources().getIdentifier("AppTheme", "style", "dev.jeremiah.zik2"));
    return c.setup();
  }

  static void installFake(MainActivity a, RecordedLink spy) throws Exception {
    set(a, "headset", new Headset(spy));
    set(a, "demo", false);
    set(a, "deviceName", "Test Zik 2");
    set(a, "transport", new BluetoothLink());
    Method refresh = a.getClass().getDeclaredMethod("refresh");
    refresh.setAccessible(true);
    refresh.invoke(a);
    drain(a);
    assertTrue("initial read all features " + spy.log, spy.log.size() >= 12);
    spy.log.clear();
  }

  @Test
  public void readsBatteryOnlyWhileForegroundAndIdle() throws Exception {
    ActivityController<MainActivity> c = start();
    MainActivity a = c.get();
    RecordedLink spy = new RecordedLink();
    try {
      installFake(a, spy);
      shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(61));
      drain(a);
      assertEquals(Collections.singletonList("/api/system/battery/get"), spy.log);
      spy.log.clear();
      c.pause().stop();
      shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(125));
      drain(a);
      assertTrue("background polling: " + spy.log, spy.log.isEmpty());
      c.restart().start().resume();
      drain(a);
      spy.log.clear();
      set(a, "busy", true);
      shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(61));
      drain(a);
      assertTrue("concurrent command during busy state: " + spy.log, spy.log.isEmpty());
      set(a, "busy", false);
      shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(61));
      drain(a);
      assertEquals(Collections.singletonList("/api/system/battery/get"), spy.log);
    } finally {
      c.pause().stop().destroy();
    }
  }

  @Test
  public void recallsV010StoredProfileThroughRealActivityWithoutMigration() throws Exception {
    ActivityController<MainActivity> c = start();
    MainActivity a = c.get();
    RecordedLink spy = new RecordedLink();
    try {
      a.getSharedPreferences("sound-profiles", 0)
          .edit()
          .putString(
              "Old commute profile",
              "{\"noise_mode\":\"aoc,2\",\"eq_enabled\":\"true\",\"thumb\":\"50,180\"}")
          .commit();
      installFake(a, spy);
      UiSmoke.await(a, "Profiles").performClick();
      ((View) UiSmoke.await(a, "Old commute profile").getParent()).performClick();
      shadowOf(Looper.getMainLooper()).idle();
      org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog()
          .getButton(android.content.DialogInterface.BUTTON_POSITIVE)
          .performClick();
      drain(a);
      assertEquals(
          "aoc", spy.fixture.get("/api/audio/noise_control/get", "noise_control").get("type"));
      assertEquals(
          "2", spy.fixture.get("/api/audio/noise_control/get", "noise_control").get("value"));
      assertEquals(
          "180",
          spy.fixture.get("/api/audio/thumb_equalizer/value/get", "thumb_equalizer").get("theta"));
    } finally {
      c.pause().stop().destroy();
    }
  }

  @Test
  public void noiseQuickWritePerformsReadbackOnlyForNoiseEndpoints() throws Exception {
    ActivityController<MainActivity> c = start();
    MainActivity a = c.get();
    RecordedLink spy = new RecordedLink();
    try {
      installFake(a, spy);
      View street = UiSmoke.await(a, "Street");
      assertTrue(street.isEnabled());
      street.performClick();
      drain(a);
      UiSmoke.await(a, "Street mode");
      assertTrue(
          "missing noise write: " + spy.log,
          spy.log.stream().anyMatch(x -> x.contains("/noise_control/set?arg=aoc")));
      assertTrue(
          "missing noise check: " + spy.log, spy.log.contains("/api/audio/noise_control/get"));
      assertTrue(
          "unrelated setting reads: " + spy.log,
          spy.log.stream().allMatch(x -> x.startsWith("/api/audio/noise_control")));
      System.out.println("One-tap Street Mode wire commands: " + spy.log);
    } finally {
      c.pause().stop().destroy();
    }
  }
}
