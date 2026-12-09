package dev.jeremiah.zik2;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

import android.app.AlertDialog;
import android.os.Looper;
import android.view.*;
import android.widget.*;
import java.lang.reflect.Field;
import java.util.Map;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowAlertDialog;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class ProducerStageFlow extends DebugUiFixture {
  private static CheckBox check(View v) {
    if (v instanceof CheckBox) return (CheckBox) v;
    if (v instanceof ViewGroup)
      for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) {
        CheckBox c = check(((ViewGroup) v).getChildAt(i));
        if (c != null) return c;
      }
    return null;
  }

  private static Object field(Object o, String name) throws Exception {
    Field f = o.getClass().getDeclaredField(name);
    f.setAccessible(true);
    return f.get(o);
  }

  @Test
  public void saveAndRestoreFiveBandProfileInDemo() throws Exception {
    ActivityController<MainActivity> c = Robolectric.buildActivity(MainActivity.class).setup();
    MainActivity a = c.get();
    try {
      assertEquals(
          "0.9.4", a.getPackageManager().getPackageInfo(a.getPackageName(), 0).versionName);
      UiSmoke.await(a, "Try demo").performClick();
      UiSmoke.await(a, "Battery  72%");
      String draft = "70,381,960,2419,11000,0.3,0.8,1,0.8,0.3,3,0,-2,0,0";
      a.getSharedPreferences("parametric-demo", 0).edit().putString("demo", draft).commit();
      UiSmoke.await(a, "Profiles").performClick();
      UiSmoke.await(a, "Save current settings").performClick();
      shadowOf(Looper.getMainLooper()).idle();
      AlertDialog d = ShadowAlertDialog.getLatestAlertDialog();
      View panel = d.getWindow().getDecorView();
      CheckBox box = check(panel);
      assertNotNull(box);
      assertFalse(box.isChecked());
      box.setChecked(true);
      UiSmoke.edit(panel, null).setText("Studio");
      d.getButton(-1).performClick();
      View saved = UiSmoke.await(a, "Studio");
      JSONObject cfg =
          new JSONObject(a.getSharedPreferences("demo-sound-profiles", 0).getString("Studio", ""));
      assertEquals(draft, cfg.getString("parametric_curve"));
      assertFalse(cfg.has("thumb"));
      ((View) saved.getParent()).performClick();
      shadowOf(Looper.getMainLooper()).idle();
      ShadowAlertDialog.getLatestAlertDialog().getButton(-1).performClick();
      long until = System.currentTimeMillis() + 4000;
      do {
        shadowOf(Looper.getMainLooper()).idle();
        Thread.sleep(10);
      } while ((boolean) field(a, "busy") && System.currentTimeMillis() < until);
      assertFalse((boolean) field(a, "busy"));
      Object model = field(a, "headset");
      Map<?, ?> values = (Map<?, ?>) field(field(model, "link"), "values");
      assertEquals(draft, values.get("parametric.draft"));
    } finally {
      c.pause().stop().destroy();
    }
  }
}
