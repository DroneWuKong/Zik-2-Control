package dev.jeremiah.zik2;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

import android.app.AlertDialog;
import android.os.Looper;
import android.view.View;
import android.widget.EditText;
import android.widget.ListView;
import java.util.Arrays;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;
import org.robolectric.shadows.ShadowAlertDialog;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, qualifiers = "w360dp-h740dp-port-xxhdpi")
@LooperMode(LooperMode.Mode.PAUSED)
public final class DeviceDialogSmoke extends DebugUiFixture {
  private ActivityController<MainActivity> controller;
  private MainActivity a;

  @Before
  public void start() {
    controller = LifecycleSmoke.start();
    a = controller.get();
  }

  @After
  public void end() {
    controller.pause().stop().destroy();
  }

  private static AlertDialog last() {
    return ShadowAlertDialog.getLatestAlertDialog();
  }

  private void startDemo() throws Exception {
    UiSmoke.await(a, "Try demo").performClick();
    UiSmoke.await(a, "Battery  72%");
    LifecycleSmoke.drain(a);
    UiSmoke.await(a, "Headset").performClick();
    UiSmoke.await(a, "Headset tools");
  }

  private void clickRow(String label) throws Exception {
    ((View) UiSmoke.await(a, label).getParent()).performClick();
    shadowOf(Looper.getMainLooper()).idle();
  }

  private void deviceAction(int index, String item) throws Exception {
    clickRow("Headset tools");
    ListView menu = last().getListView();
    assertNotNull(menu);
    assertEquals(item, menu.getAdapter().getItem(index));
    menu.performItemClick(
        menu.getAdapter().getView(index, null, menu), index, menu.getAdapter().getItemId(index));
    LifecycleSmoke.drain(a);
  }

  private void confirm(int button) throws Exception {
    last().getButton(button).performClick();
    LifecycleSmoke.drain(a);
  }

  @Test
  public void demoVoiceChangesBothWaysAndReopensWithReadback() throws Exception {
    startDemo();
    deviceAction(1, "Spoken caller ID");
    assertEquals("Turn on", last().getButton(-1).getText().toString());
    confirm(-1);
    deviceAction(1, "Spoken caller ID");
    assertEquals("Turn off", last().getButton(-1).getText().toString());
    confirm(-1);
    deviceAction(1, "Spoken caller ID");
    assertEquals("Turn on", last().getButton(-1).getText().toString());
  }

  @Test
  public void demoTravelCancelRetainsSessionAndEnterDetaches() throws Exception {
    startDemo();
    deviceAction(2, "Wired travel mode");
    assertTrue(
        ((android.widget.TextView) last().findViewById(android.R.id.message))
            .getText()
            .toString()
            .contains("audio cable"));
    confirm(-2);
    assertNotNull(UiSmoke.await(a, "Exit demo"));
    deviceAction(2, "Wired travel mode");
    confirm(-1);
    assertNotNull(UiSmoke.await(a, "Try demo"));
    assertNotNull(UiSmoke.await(a, "Demo travel mode ended the simulated connection."));
    assertNull(LifecycleSmoke.field(a, "headset").get(a));
    startDemo();
    assertNotNull(UiSmoke.await(a, "Parrot Zik 2.0"));
  }

  @Test
  public void liveRenameReadsBackPersistsAndClearsSessionIdentity() throws Exception {
    LifecycleSmoke.RecordedLink spy = new LifecycleSmoke.RecordedLink();
    final String addr = "01:23:45:67:89:AB";
    a.getSharedPreferences("connection", 0)
        .edit()
        .putString("address", addr)
        .putString("name", "Test Zik 2")
        .commit();
    LifecycleSmoke.installFake(a, spy);
    LifecycleSmoke.set(a, "inspector", new HeadsetInspector(spy));
    UiSmoke.await(a, "Headset").performClick();
    deviceAction(0, "Rename headphones");
    AlertDialog edit = last();
    EditText field = UiSmoke.edit(edit.getWindow().getDecorView(), "Bluetooth name");
    assertNotNull(field);
    assertEquals("Parrot Zik 2.0", field.getText().toString());
    field.setText("A&B");
    confirm(-1);
    assertTrue(edit.isShowing());
    assertNotNull(field.getError());
    assertEquals(Arrays.asList("/api/bluetooth/friendlyname/get"), spy.log);
    field.setText("Jeremiah’s studio");
    confirm(-1);
    assertEquals(
        Arrays.asList(
            "/api/bluetooth/friendlyname/get",
            "/api/bluetooth/friendlyname/set?arg=Jeremiah’s studio",
            "/api/bluetooth/friendlyname/get"),
        spy.log);
    assertNotNull(UiSmoke.await(a, "Jeremiah’s studio"));
    assertEquals(
        "Jeremiah’s studio", a.getSharedPreferences("connection", 0).getString("name", ""));
    clickRow("Disconnect");
    LifecycleSmoke.drain(a);
    assertNotNull(UiSmoke.await(a, "Reconnect to Jeremiah’s studio"));
    assertEquals("", LifecycleSmoke.field(a, "deviceName").get(a));
    startDemo();
    assertNotNull(UiSmoke.await(a, "Parrot Zik 2.0"));
    assertNull(UiSmoke.search(a.getWindow().getDecorView(), "Jeremiah’s studio"));
    assertEquals(addr, a.getSharedPreferences("connection", 0).getString("address", ""));
  }

  @Test
  public void travelLossBeforeAckIsNeverPresentedAsConfirmed() throws Exception {
    LifecycleSmoke.RecordedLink spy = new LifecycleSmoke.RecordedLink();
    LifecycleSmoke.installFake(a, spy);
    BluetoothLink transport = (BluetoothLink) LifecycleSmoke.field(a, "transport").get(a);
    Headset.Link cutDuringTravel =
        new Headset.Link() {
          public java.util.Map<String, String> get(String path, String tag)
              throws java.io.IOException {
            return spy.get(path, tag);
          }

          public void set(String path, String arg) throws java.io.IOException {
            spy.set(path, arg);
          }

          public void action(String path) throws java.io.IOException {
            assertEquals("/api/flight_mode/enable", path);
            transport.close();
            throw new java.io.IOException("Peer disconnected before acknowledgement");
          }
        };
    LifecycleSmoke.set(a, "inspector", new HeadsetInspector(cutDuringTravel));
    UiSmoke.await(a, "Headset").performClick();
    deviceAction(2, "Wired travel mode");
    confirm(-1);
    assertNotNull(UiSmoke.await(a, "Try demo"));
    assertNotNull(
        UiSmoke.await(
            a,
            "Disconnected. Travel mode could not be confirmed. Reconnect in Bluetooth settings."));
    assertNull(LifecycleSmoke.field(a, "headset").get(a));
  }

  @Test
  public void pendingNameDialogDoesNotWriteToAnotherSession() throws Exception {
    startDemo();
    deviceAction(0, "Rename headphones");
    AlertDialog stale = last();
    HeadsetInspector original = (HeadsetInspector) LifecycleSmoke.field(a, "inspector").get(a);
    EditText name = UiSmoke.edit(stale.getWindow().getDecorView(), "Bluetooth name");
    name.setText("Old dialog name");
    // Model a disconnect while the native dialog is open and a subsequent session.
    java.lang.reflect.Method disconnect = a.getClass().getDeclaredMethod("disconnect");
    disconnect.setAccessible(true);
    disconnect.invoke(a);
    startDemo();
    stale.getButton(-1).performClick();
    LifecycleSmoke.drain(a);
    assertNotNull(UiSmoke.await(a, "Parrot Zik 2.0"));
    HeadsetInspector current = (HeadsetInspector) LifecycleSmoke.field(a, "inspector").get(a);
    assertEquals("Parrot Zik 2.0", current.friendlyName());
    assertEquals("Parrot Zik 2.0", original.friendlyName());
  }
}
