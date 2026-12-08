package dev.jeremiah.zik2;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

import android.app.*;
import android.content.SharedPreferences;
import android.os.Looper;
import android.view.*;
import android.widget.*;
import java.io.IOException;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.*;
import org.robolectric.shadows.ShadowAlertDialog;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, qualifiers = "w360dp-h740dp-port-xxhdpi")
@LooperMode(LooperMode.Mode.PAUSED)
public class RuleFlows {
  ActivityController<Activity> life;
  Activity a;
  final List<String> applied = new ArrayList<>();

  static AlertDialog latest() {
    return ShadowAlertDialog.getLatestAlertDialog();
  }

  static void idle() {
    shadowOf(Looper.getMainLooper()).idle();
  }

  static void advance(long n) {
    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(n));
  }

  @Before
  public void start() {
    life = Robolectric.buildActivity(Activity.class).setup();
    a = life.get();
  }

  @After
  public void end() {
    life.pause().stop().destroy();
  }

  static View find(View v, String name) {
    if (v instanceof TextView
        && (name.contentEquals(((TextView) v).getText())
            || (v instanceof EditText && name.contentEquals(((EditText) v).getHint())))) return v;
    if (v instanceof ViewGroup) {
      ViewGroup g = (ViewGroup) v;
      for (int i = 0; i < g.getChildCount(); i++) {
        View found = find(g.getChildAt(i), name);
        if (found != null) return found;
      }
    }
    return null;
  }

  static View find(String name) {
    View v = find(latest().getWindow().getDecorView(), name);
    assertNotNull(name, v);
    return v;
  }

  static void click(String text) {
    find(text).performClick();
    idle();
  }

  static void dlgButton(int which) {
    latest().getButton(which).performClick();
    idle();
  }

  SharedPreferences profiles() {
    return a.getSharedPreferences("demo-sound-profiles", 0);
  }

  SmartRulesController controller(
      boolean demo, String key, Headset.Link link, Executor exec, AtomicBoolean free) {
    return new SmartRulesController(
        a, demo, key, link, exec, profiles(), free::get, applied::add, () -> {});
  }

  @Test
  public void editAndPickDemoTrack() {
    DemoLink demo = new DemoLink();
    SmartRulesController c =
        controller(true, "physical", demo, Runnable::run, new AtomicBoolean(true));
    c.resume();
    c.open();
    idle();
    assertFalse(latest().getButton(-1).isEnabled());
    profiles().edit().putString("Mix", "{}").apply();
    c.open();
    dlgButton(-1);
    click("Use current track");
    assertEquals("Studio demo", ((EditText) find("Title")).getText().toString());
    ((EditText) find("Title")).setText("");
    ((EditText) find("Album")).setText("");
    ((EditText) find("Genre")).setText("");
    dlgButton(-1);
    assertEquals("Off · 1 rule", c.summary());
    ((Switch) find("Automatic profile switching")).setChecked(true);
    idle();
    assertEquals("On · 1 rule", c.summary());
    click("Check current track");
    find("Matching profile · Mix");
    dlgButton(-1);
    click("Choose demo track");
    latest().getListView().performItemClick(null, 1, 1);
    idle();
    try {
      assertEquals(
          "Night drive", demo.get("/api/audio/track/metadata/get", "metadata").get("title"));
    } catch (Exception ex) {
      throw new AssertionError(ex);
    }
    click("Check current track");
    find("No matching rule.");
    dlgButton(-1);
    View saved = find("Mix\nArtist · Zik 2 Control");
    saved.performClick();
    idle();
    ((EditText) find("Artist")).setText("Northline");
    dlgButton(-1);
    dlgButton(-2);
    advance(600);
    assertEquals(Arrays.asList("Mix"), applied);
    advance(26_000);
    assertEquals(1, applied.size());
    c.close();
    SmartRulesController restored =
        controller(true, "", demo, Runnable::run, new AtomicBoolean(true));
    assertEquals("On · 1 rule", restored.summary());
    restored.open();
    click("Mix\nArtist · Northline");
    dlgButton(-3);
    dlgButton(-1);
    assertEquals("On · 0 rules", restored.summary());
    restored.close();
    SmartRulesController live =
        controller(false, "11:22", demo, Runnable::run, new AtomicBoolean(true));
    assertEquals("Off · 0 rules", live.summary());
    live.close();
  }

  static final class LinkSpy implements Headset.Link {
    int gets;
    boolean fail;
    String title = "Clip";

    public Map<String, String> get(String path, String tag) throws IOException {
      gets++;
      assertEquals("/api/audio/track/metadata/get", path);
      assertEquals("metadata", tag);
      if (fail) throw new IOException("missing");
      Map<String, String> m = new HashMap<>();
      m.put("title", title);
      m.put("artist", "Northline");
      m.put("playing", "true");
      return m;
    }

    public void set(String p, String s) {
      fail("No rule read should perform a write");
    }
  }

  void seed() {
    profiles().edit().putString("Mix", "{}").apply();
    a.getSharedPreferences("track-rules-AA", 0)
        .edit()
        .putBoolean("enabled", true)
        .putString("rules", "[{\"profile\":\"Mix\",\"artist\":\"Northline\"}]")
        .apply();
  }

  @Test
  public void pollsOnlyWhileForegroundAndOptedIn() {
    seed();
    LinkSpy spy = new LinkSpy();
    AtomicBoolean free = new AtomicBoolean(false);
    SmartRulesController c = controller(false, "AA", spy, Runnable::run, free);
    advance(13_000);
    assertEquals(0, spy.gets);
    c.resume();
    advance(2_000);
    assertEquals(0, spy.gets);
    free.set(true);
    advance(2_100);
    assertEquals(1, spy.gets);
    assertEquals(Arrays.asList("Mix"), applied);
    c.pause();
    advance(50_000);
    assertEquals(1, spy.gets);
    c.resume();
    advance(800);
    assertEquals(2, spy.gets);
    assertEquals(1, applied.size());
    c.open();
    advance(20_000);
    assertEquals(2, spy.gets);
    dlgButton(-2);
    spy.title = "Next";
    spy.fail = true;
    advance(1_000);
    assertEquals(1, applied.size());
    spy.fail = false;
    advance(12_100);
    assertEquals(2, applied.size());
    c.close();
    int reads = spy.gets;
    advance(80_000);
    assertEquals(reads, spy.gets);
  }

  @Test
  public void staleWorkerOnPauseAndDisconnect() {
    seed();
    LinkSpy spy = new LinkSpy();
    List<Runnable> tasks = new ArrayList<>();
    SmartRulesController c = controller(false, "AA", spy, tasks::add, new AtomicBoolean(true));
    c.resume();
    advance(800);
    assertEquals(1, tasks.size());
    c.pause();
    tasks.remove(0).run();
    idle();
    assertEquals(0, spy.gets);
    c.resume();
    advance(800);
    tasks.remove(0).run();
    c.close();
    idle();
    assertTrue(applied.isEmpty());
  }
}
