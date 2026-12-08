package dev.jeremiah.zik2;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

import android.app.AlertDialog;
import android.content.DialogInterface;
import java.io.IOException;
import java.lang.reflect.Method;
import java.util.Map;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;
import org.robolectric.shadows.ShadowAlertDialog;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, manifest = Config.NONE)
@LooperMode(LooperMode.Mode.PAUSED)
public class ReadStatusTest {
  private static final class Peer implements Headset.Link {
    final DemoLink fixture = new DemoLink();
    boolean answers, batteryOnly;
    int announcements;

    public Map<String, String> get(String path, String tag) throws IOException {
      if (answers || (batteryOnly && tag.equals("battery"))) return fixture.get(path, tag);
      throw new IOException("Missing Zik XML payload");
    }

    public void set(String path, String argument) {
      assertEquals("/api/appli_version/set", path);
      assertEquals("1.71", argument);
      announcements++;
    }
  }

  @Test
  public void completelyUnreadableSessionRecoversWithoutPairingAgain() throws Exception {
    ActivityController<MainActivity> controller = LifecycleSmoke.start();
    MainActivity a = controller.get();
    Peer peer = new Peer();
    try {
      LifecycleSmoke.set(a, "headset", new Headset(peer));
      LifecycleSmoke.set(a, "transport", new BluetoothLink());
      Method refresh = a.getClass().getDeclaredMethod("refresh");
      refresh.setAccessible(true);
      refresh.invoke(a);
      assertNotNull(UiSmoke.search(a.getWindow().getDecorView(), "Checking"));
      LifecycleSmoke.drain(a);
      UiSmoke.await(a, "No data");
      UiSmoke.await(a, "Battery — Missing Zik XML payload");
      assertEquals(1, peer.announcements);
      UiSmoke.await(a, "Connection details").performClick();
      AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
      assertTrue(shadowOf(dialog).getMessage().toString().contains("Headset readings: 0/14"));
      dialog.getButton(DialogInterface.BUTTON_POSITIVE).performClick();
      UiSmoke.await(a, "Retry reads").performClick();
      LifecycleSmoke.drain(a);
      assertEquals(1, peer.announcements);
      peer.batteryOnly = true;
      UiSmoke.await(a, "Retry reads").performClick();
      LifecycleSmoke.drain(a);
      UiSmoke.await(a, "Partial");
      UiSmoke.await(a, "Battery  72%");
      peer.answers = true;
      UiSmoke.await(a, "Retry reads").performClick();
      LifecycleSmoke.drain(a);
      UiSmoke.await(a, "Connected");
      assertNull(UiSmoke.search(a.getWindow().getDecorView(), "Retry reads"));
      UiSmoke.await(a, "Headset").performClick();
      ((android.view.View) UiSmoke.await(a, "Disconnect").getParent()).performClick();
      UiSmoke.await(a, "Disconnected");
      UiSmoke.await(a, "Check media output").performClick();
      assertEquals(
          "Phone media output", shadowOf(ShadowAlertDialog.getLatestAlertDialog()).getTitle());
    } finally {
      controller.pause().stop().destroy();
    }
  }
}
