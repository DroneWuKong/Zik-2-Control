package dev.jeremiah.zik2;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

import android.app.AlertDialog;
import android.graphics.*;
import android.os.Looper;
import android.view.*;
import android.widget.EditText;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.annotation.LooperMode;
import org.robolectric.shadows.ShadowAlertDialog;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, qualifiers = "w360dp-h780dp-port-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
public final class VisualScreens extends DebugUiFixture {
  static final int W = 1080, H = 2220;
  static final java.nio.file.Path DIR = Paths.get(System.getProperty("zik.screens"));

  static Bitmap frame(View display, int w, int h, boolean fit) {
    int exact = View.MeasureSpec.EXACTLY, atMost = View.MeasureSpec.AT_MOST;
    display.measure(
        View.MeasureSpec.makeMeasureSpec(w, exact),
        View.MeasureSpec.makeMeasureSpec(h, fit ? atMost : exact));
    int height = display.getMeasuredHeight();
    display.layout(0, 0, w, height);
    Bitmap b = Bitmap.createBitmap(w, height, Bitmap.Config.ARGB_8888);
    b.setDensity(480);
    Canvas canvas = new Canvas(b);
    display.draw(canvas);
    checkLabels(display);
    return b;
  }

  static void checkLabels(View v) {
    if (v.getVisibility() != View.VISIBLE) return;
    if (v instanceof TextView) {
      TextView t = (TextView) v;
      android.text.Layout l = t.getLayout();
      if (l != null && t.getText().length() > 0 && !(t instanceof EditText)) {
        for (int i = 0; i < l.getLineCount(); i++) {
          assertEquals("Truncated label: " + t.getText(), 0, l.getEllipsisCount(i));
        }
      }
      if (v instanceof android.widget.Button && v.getMeasuredHeight() > 0) {
        float dp = v.getMeasuredHeight() / v.getResources().getDisplayMetrics().density;
        if (dp < 48f) System.out.println("Touch height " + dp + "dp: " + t.getText());
      }
    }
    if (v instanceof ViewGroup) {
      ViewGroup group = (ViewGroup) v;
      for (int i = 0; i < group.getChildCount(); i++) checkLabels(group.getChildAt(i));
    }
  }

  static void save(String name, Bitmap b) throws Exception {
    Files.createDirectories(DIR);
    try (OutputStream out = Files.newOutputStream(DIR.resolve(name + ".png"))) {
      assertTrue(b.compress(Bitmap.CompressFormat.PNG, 100, out));
    }
  }

  static View app(MainActivity a) {
    return a.findViewById(android.R.id.content);
  }

  static ScrollView firstScroll(View v) {
    if (v instanceof ScrollView) return (ScrollView) v;
    if (v instanceof ViewGroup) {
      ViewGroup g = (ViewGroup) v;
      for (int i = 0; i < g.getChildCount(); i++) {
        ScrollView s = firstScroll(g.getChildAt(i));
        if (s != null) return s;
      }
    }
    return null;
  }

  static BandPlot plot(View v) {
    if (v instanceof BandPlot) return (BandPlot) v;
    if (v instanceof ViewGroup) {
      ViewGroup g = (ViewGroup) v;
      for (int i = 0; i < g.getChildCount(); i++) {
        BandPlot x = plot(g.getChildAt(i));
        if (x != null) return x;
      }
    }
    return null;
  }

  @Test
  @Config(sdk = 35, qualifiers = "w320dp-h700dp-port-xxhdpi")
  public void editsPlotAccessiblyAtLargeFont() throws Exception {
    org.robolectric.RuntimeEnvironment.setFontScale(1.4f);
    ActivityController<MainActivity> c = Robolectric.buildActivity(MainActivity.class);
    MainActivity a = c.get();
    a.setTheme(a.getResources().getIdentifier("AppTheme", "style", "dev.jeremiah.zik2"));
    c.setup();
    try {
      ParametricEditor.show(a, true, "large-test", x -> {});
      shadowOf(Looper.getMainLooper()).idle();
      AlertDialog d = ShadowAlertDialog.getLatestAlertDialog();
      View p = d.getWindow().getDecorView();
      frame(p, 900, 1900, true);
      assertNotNull(UiSmoke.search(p, "Gain (dB)"));
      EditText band = UiSmoke.edit(p, "Band 1 gain in dB");
      assertNotNull(band);
      assertTrue(band.getMeasuredHeight() >= 142);
      assertTrue(band.getMeasuredWidth() > 200);
      BandPlot plot = plot(p);
      assertNotNull(plot);
      band.setText("3");
      assertTrue(plot.getContentDescription().toString().contains("70 hertz, 3.0 decibels"));
      band.setText("80");
      assertFalse(plot.getContentDescription().toString().contains("Band 1,"));
      assertTrue(plot.getContentDescription().toString().contains("Band 2,"));
    } finally {
      c.pause().stop().destroy();
    }
  }

  static Bitmap dialogScreen(MainActivity a, AlertDialog d, int width, int height) {
    Bitmap back = frame(app(a), width, height, false);
    Canvas overlay = new Canvas(back);
    overlay.drawColor(0x99000000);
    Bitmap front = frame(d.getWindow().getDecorView(), width - 48, height - 144, true);
    overlay.drawBitmap(
        front, (width - front.getWidth()) / 2f, (height - front.getHeight()) / 2f, null);
    return back;
  }

  @Test
  @Config(sdk = 35, qualifiers = "w320dp-h700dp-port-xxhdpi")
  public void studioAtLargeFont() throws Exception {
    org.robolectric.RuntimeEnvironment.setFontScale(1.4f);
    ActivityController<MainActivity> c = Robolectric.buildActivity(MainActivity.class);
    MainActivity a = c.get();
    a.setTheme(a.getResources().getIdentifier("AppTheme", "style", "dev.jeremiah.zik2"));
    c.setup();
    try {
      int w = 960, h = 1980;
      save("home-narrow-140", frame(app(a), w, h, false));
      assertTrue(UiSmoke.await(a, "Choose paired headphones").getMeasuredHeight() >= 143);
      UiSmoke.await(a, "Try demo").performClick();
      UiSmoke.await(a, "Battery  72%");
      StudioSmoke.touch(a, 72, 215);
      save("sound-narrow-140", frame(app(a), w, h, false));
      View send = UiSmoke.await(a, "Apply tuning");
      assertTrue(send.getMeasuredHeight() >= 143);
      UiSmoke.await(a, "Headset").performClick();
      save("headset-narrow-140", frame(app(a), w, h, false));
    } finally {
      c.pause().stop().destroy();
    }
  }

  @Test
  public void renderHomeSoundHeadsetProfilesAndParametricEditor() throws Exception {
    ActivityController<MainActivity> c = Robolectric.buildActivity(MainActivity.class);
    MainActivity a = c.get();
    int theme = a.getResources().getIdentifier("AppTheme", "style", "dev.jeremiah.zik2");
    assertTrue("Real compiled AppTheme absent", theme != 0);
    a.setTheme(theme);
    c.setup();
    try {
      int font =
          a.getResources()
              .getIdentifier("barlow_semicondensed_semibold", "font", a.getPackageName());
      assertTrue("Compiled Barlow font absent", font != 0);
      assertEquals(
          a.getResources().getFont(font),
          ((TextView) UiSmoke.await(a, "Zik 2 Control")).getTypeface());
      save("home", frame(app(a), W, H, false));
      UiSmoke.await(a, "Try demo").performClick();
      UiSmoke.await(a, "Battery  72%");
      shadowOf(Looper.getMainLooper()).idle();
      StudioSmoke.touch(a, 72, 215);
      save("sound", frame(app(a), W, H, false));
      StudioSmoke.compare(a);
      AlertDialog compare = ShadowAlertDialog.getLatestAlertDialog();
      save("compare-preset", dialogScreen(a, compare, W, H));
      compare.dismiss();
      UiSmoke.await(a, "Headset").performClick();
      save("headset", frame(app(a), W, H, false));
      ((View) UiSmoke.await(a, "Read headset data").getParent()).performClick();
      LifecycleSmoke.drain(a);
      AlertDialog inspect = ShadowAlertDialog.getLatestAlertDialog();
      assertNotNull(inspect);
      save("headset-data", dialogScreen(a, inspect, W, H));
      inspect.dismiss();
      UiSmoke.await(a, "Profiles").performClick();
      save("profiles", frame(app(a), W, H, false));
      UiSmoke.await(a, "Sound").performClick();
      View eq = UiSmoke.await(a, "Five-band parametric EQ");
      frame(app(a), W, H, false);
      ((View) eq.getParent()).performClick();
      shadowOf(Looper.getMainLooper()).idle();
      AlertDialog dlg = ShadowAlertDialog.getLatestAlertDialog();
      assertNotNull(dlg);
      View dlgRoot = dlg.getWindow().getDecorView();
      EditText gain = UiSmoke.edit(dlgRoot, "Band 1 gain in dB");
      gain.setText("3");
      EditText band3 = UiSmoke.edit(dlgRoot, "Band 3 gain in dB");
      band3.setText("-2");
      shadowOf(Looper.getMainLooper()).idle();
      Bitmap back = frame(app(a), W, H, false);
      Canvas overlay = new Canvas(back);
      overlay.drawColor(0x99000000);
      View panel = dlg.getWindow().getDecorView();
      Bitmap front = frame(panel, W - 72, H - 192, true);
      overlay.drawBitmap(front, (W - front.getWidth()) / 2f, (H - front.getHeight()) / 2f, null);
      save("parametric", back);
    } finally {
      c.pause().stop().destroy();
    }
  }
}
