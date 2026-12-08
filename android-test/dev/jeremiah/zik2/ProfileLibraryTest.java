package dev.jeremiah.zik2;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.json.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowAlertDialog;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class ProfileLibraryTest {
  private static JSONObject profile(String thumb) throws Exception {
    return new JSONObject().put("thumb", thumb).put("eq_enabled", "true");
  }

  private static SharedPreferences store(boolean demo) {
    return ProducerProfiles.store(RuntimeEnvironment.getApplication(), demo);
  }

  private static Map<String, JSONObject> decode(String text) throws IOException {
    return ProfileBackup.decode(new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8)));
  }

  private static void bad(String value) {
    try {
      decode(value);
      fail("Invalid backup accepted");
    } catch (IOException expected) {
    }
  }

  private static final String prefix =
      "{\"format\":\"zik2-control.profiles\",\"version\":1,\"scope\":\"headset\",\"profiles\":[";
  private static final String example = "{\"name\":\"A\",\"settings\":{\"thumb\":\"72,215\"}}";

  private static final class Spy implements Headset.Link {
    final DemoLink demo = new DemoLink();
    List<String> commands = new ArrayList<>();
    List<String> arguments = new ArrayList<>();

    public Map<String, String> get(String endpoint, String tag) throws IOException {
      commands.add(endpoint);
      return demo.get(endpoint, tag);
    }

    public void set(String endpoint, String argument) throws IOException {
      commands.add(endpoint);
      arguments.add(argument);
      demo.set(endpoint, argument);
    }
  }

  @Test
  public void starterPackImportsAppliesToDemoAndExportsBothCurves() throws Exception {
    Map<String, JSONObject> pack;
    try (InputStream file = new FileInputStream("presets/zik2-starter.json")) {
      pack = ProfileBackup.decode(file);
    }
    SharedPreferences profiles = store(true);
    profiles.edit().clear().commit();
    assertEquals(2, ProfileBackup.merge(profiles, pack).added);
    assertEquals(2, ProfileBackup.merge(profiles, pack).existing);
    Map<String, JSONObject> exported = ProfileBackup.decode(
        new ByteArrayInputStream(ProfileBackup.encode(profiles.getAll(), true)));
    assertEquals(new HashSet<>(Arrays.asList("Reference", "Gentle bass")), exported.keySet());
    for (String name : exported.keySet()) {
      String bass = name.equals("Gentle bass") ? "3" : "0";
      String expected = "80,180,900,2500,8000,0.8,1,1,1,0.8," + bass + ",0,0,0,0";
      Spy spy = new Spy();
      Headset headset = new Headset(spy);
      assertEquals(2, ProducerProfiles.apply(exported.get(name), headset, headset::setParametricCurve));
      assertEquals(Arrays.asList(Parametric.ENDPOINT, "/api/audio/equalizer/enabled/set",
          "/api/audio/equalizer/enabled/get"), spy.commands);
      assertEquals(Arrays.asList(expected, "true"), spy.arguments);
    }
  }

  @Test
  public void captureUsesTypedValidatedDraftOnlyWhenChosen() throws Exception {
    JSONObject base = profile("72,215");
    JSONObject wheel = ProducerProfiles.capture(base, null);
    assertFalse(wheel.has(ProducerProfiles.CURVE));
    assertEquals("72,215", wheel.getString("thumb"));
    assertEquals("72,215", base.getString("thumb"));
    JSONObject named = ProducerProfiles.capture(base, Parametric.FLAT);
    assertFalse(named.has("thumb"));
    assertEquals(Parametric.FLAT, named.getString(ProducerProfiles.CURVE));
    assertEquals("72,215", base.getString("thumb"));
    Spy spy = new Spy();
    assertEquals(
        2,
        ProducerProfiles.apply(
            named,
            new Headset(spy),
            curve -> {
              assertEquals(Parametric.FLAT, curve);
              spy.commands.add("CURVE");
            }));
    assertEquals(
        Arrays.asList(
            "CURVE", "/api/audio/equalizer/enabled/set", "/api/audio/equalizer/enabled/get"),
        spy.commands);
    spy.commands.clear();
    try {
      ProducerProfiles.apply(
          new JSONObject().put("eq_enabled", "true").put("head_detection", "false"),
          new Headset(spy),
          curve -> {
            fail();
          });
      fail();
    } catch (IOException expected) {
    }
    assertTrue(spy.commands.isEmpty());
    try {
      ProducerProfiles.apply(
          named,
          new Headset(spy),
          curve -> {
            throw new IOException("Test rejection");
          });
      fail();
    } catch (IOException expected) {
      assertTrue(expected.getMessage().contains("0 settings"));
    }
    assertTrue(spy.commands.isEmpty());
  }

  @Test
  public void backupsRoundTripLegacyAndCurveAndPreserveConflictsIdempotently() throws Exception {
    LinkedHashMap<String, String> input = new LinkedHashMap<>();
    input.put("Å / focus 🎵", profile("72,215").toString());
    input.put("Live", ProducerProfiles.capture(profile("50,180"), Parametric.FLAT).toString());
    input.put("Live (2)", profile("50,0").toString());
    Map<String, JSONObject> parsed =
        ProfileBackup.decode(new ByteArrayInputStream(ProfileBackup.encode(input, true)));
    SharedPreferences live = store(false), demo = store(true);
    live.edit().clear().commit();
    demo.edit().clear().commit();
    String existing = profile("50,180").toString();
    live.edit().putString("Live", existing).commit();
    ProfileBackup.Merge first = ProfileBackup.merge(live, parsed);
    assertEquals(3, first.added);
    assertEquals(existing, live.getString("Live", null));
    assertEquals(
        Parametric.FLAT,
        new JSONObject(live.getString("Live (3)", null)).getString(ProducerProfiles.CURVE));
    assertEquals("50,0", new JSONObject(live.getString("Live (2)", null)).getString("thumb"));
    assertTrue(live.contains("Å / focus 🎵"));
    assertTrue(demo.getAll().isEmpty());
    ProfileBackup.Merge retry = ProfileBackup.merge(live, parsed);
    assertEquals(0, retry.added);
    assertEquals(3, retry.existing);
  }

  @Test
  public void incompleteMalformedUnknownAndOversizedFilesFailCompletely() throws Exception {
    String valid = prefix + example + "]}";
    assertEquals(1, decode(valid).size());
    bad(valid + "{}");
    bad(valid.substring(0, valid.length() - 1));
    bad(valid.replace("\"version\":1", "\"version\":2"));
    bad(valid.replace("\"version\":1", "\"version\":\"1\""));
    bad(valid.replace("\"thumb\":", "\"thumb\":\"0,0\",\"thumb\":"));
    bad(prefix + example + "," + example + "]}");
    bad(valid.replace("72,215", "101,359"));
    bad(valid.replace("thumb", "secret"));
    bad(valid.replace("\"72,215\"", "null"));
    bad(valid.replace("\"thumb\":\"72,215\"", "\"parametric_curve\":\"1,2,3\""));
    bad(
        valid.replace(
            "\"thumb\":\"72,215\"",
            "\"thumb\":\"72,215\",\"parametric_curve\":\"" + Parametric.FLAT + "\""));
    char[] huge = new char[ProfileBackup.MAX_BYTES + 1];
    Arrays.fill(huge, ' ');
    bad(new String(huge));
    byte[] invalidUtf8 = valid.getBytes(StandardCharsets.UTF_8);
    invalidUtf8[invalidUtf8.length / 2] = (byte) 0x80;
    try {
      ProfileBackup.decode(new ByteArrayInputStream(invalidUtf8));
      fail();
    } catch (IOException expected) {
    }
  }

  @Test
  public void filePickersUseExplicitScopeAndNoFilesystemPermission() {
    Activity a = Robolectric.buildActivity(Activity.class).setup().get();
    ProfileBackup.startExport(a, true);
    org.robolectric.shadows.ShadowActivity.IntentForResult export =
        shadowOf(a).getNextStartedActivityForResult();
    assertEquals(Intent.ACTION_CREATE_DOCUMENT, export.intent.getAction());
    assertEquals("application/json", export.intent.getType());
    assertEquals("Zik-2-demo-profiles.json", export.intent.getStringExtra(Intent.EXTRA_TITLE));
    ProfileBackup.startImport(a, false);
    org.robolectric.shadows.ShadowActivity.IntentForResult imp =
        shadowOf(a).getNextStartedActivityForResult();
    assertEquals(Intent.ACTION_OPEN_DOCUMENT, imp.intent.getAction());
    assertNotEquals(export.requestCode, imp.requestCode);
    assertFalse(ProfileBackup.handle(a, 10, Activity.RESULT_CANCELED, null, () -> fail()));
    assertTrue(
        ProfileBackup.handle(a, imp.requestCode, Activity.RESULT_CANCELED, null, () -> fail()));
  }

  private static <T> T find(View x, Class<T> kind) {
    if (kind.isInstance(x)) return kind.cast(x);
    if (x instanceof ViewGroup)
      for (int i = 0; i < ((ViewGroup) x).getChildCount(); i++) {
        T child = find(((ViewGroup) x).getChildAt(i), kind);
        if (child != null) return child;
      }
    return null;
  }

  @Test
  public void saveOffersOnlyAStoredDraftAndHonorsExplicitCheckbox() throws Exception {
    Activity a = Robolectric.buildActivity(Activity.class).setup().get();
    SharedPreferences p = ProducerProfiles.store(a, true);
    p.edit().clear().commit();
    a.getSharedPreferences("parametric-demo", 0).edit().putString("demo", Parametric.FLAT).commit();
    ProducerProfiles.save(a, p, profile("75,30"), true, "demo", () -> {});
    shadowOf(android.os.Looper.getMainLooper()).idle();
    android.app.AlertDialog d = ShadowAlertDialog.getLatestAlertDialog();
    View panel = d.getWindow().getDecorView();
    CheckBox include = find(panel, CheckBox.class);
    assertNotNull(include);
    assertFalse(include.isChecked());
    include.setChecked(true);
    find(panel, EditText.class).setText("Studio");
    d.getButton(-1).performClick();
    assertEquals(
        Parametric.FLAT,
        new JSONObject(p.getString("Studio", "")).getString(ProducerProfiles.CURVE));
    ProducerProfiles.save(a, p, profile("75,30"), true, "demo", () -> {});
    shadowOf(android.os.Looper.getMainLooper()).idle();
    d = ShadowAlertDialog.getLatestAlertDialog();
    panel = d.getWindow().getDecorView();
    find(panel, EditText.class).setText("Studio");
    d.getButton(-1).performClick();
    d = ShadowAlertDialog.getLatestAlertDialog();
    assertEquals("Replace", d.getButton(-1).getText());
    d.getButton(-2).performClick();
    assertFalse(new JSONObject(p.getString("Studio", "")).has("thumb"));
  }

  private interface Condition {
    boolean done();
  }

  private static void await(Condition until) throws Exception {
    long stop = System.currentTimeMillis() + 4000L;
    while (!until.done() && System.currentTimeMillis() < stop) {
      shadowOf(android.os.Looper.getMainLooper()).idle();
      Thread.sleep(8);
    }
    assertTrue("Timed out waiting for document transfer", until.done());
  }

  @Test
  public void chosenProviderDocumentExportsThenRestoresOnlyAfterApproval() throws Exception {
    Activity a = Robolectric.buildActivity(Activity.class).setup().get();
    SharedPreferences demo = ProducerProfiles.store(a, true),
        live = ProducerProfiles.store(a, false);
    demo.edit().clear().putString("Sample", profile("72,215").toString()).commit();
    live.edit().clear().commit();
    android.net.Uri uri = android.net.Uri.parse("content://local.documents/backup");
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    java.util.concurrent.atomic.AtomicBoolean done =
        new java.util.concurrent.atomic.AtomicBoolean();
    shadowOf(a.getContentResolver())
        .registerOutputStream(
            uri,
            new FilterOutputStream(bytes) {
              @Override
              public void close() throws IOException {
                super.close();
                done.set(true);
              }
            });
    ProfileBackup.startExport(a, true);
    int export = shadowOf(a).getNextStartedActivityForResult().requestCode;
    assertTrue(
        ProfileBackup.handle(
            a, export, Activity.RESULT_OK, new Intent().setData(uri), () -> fail()));
    await(() -> done.get());
    assertEquals("demo", new JSONObject(bytes.toString("UTF-8")).getString("scope"));
    shadowOf(a.getContentResolver())
        .registerInputStreamSupplier(uri, () -> new ByteArrayInputStream(bytes.toByteArray()));
    ProfileBackup.startImport(a, false);
    int imp = shadowOf(a).getNextStartedActivityForResult().requestCode;
    java.util.concurrent.atomic.AtomicBoolean updated =
        new java.util.concurrent.atomic.AtomicBoolean();
    ProfileBackup.handle(
        a, imp, Activity.RESULT_OK, new Intent().setData(uri), () -> updated.set(true));
    await(
        () ->
            ShadowAlertDialog.getLatestAlertDialog() != null
                && ShadowAlertDialog.getLatestAlertDialog().isShowing());
    assertFalse(updated.get());
    assertTrue(live.getAll().isEmpty());
    assertTrue(demo.contains("Sample"));
    ShadowAlertDialog.getLatestAlertDialog().getButton(-1).performClick();
    await(() -> updated.get());
    assertEquals("72,215", new JSONObject(live.getString("Sample", "")).getString("thumb"));
  }
}
