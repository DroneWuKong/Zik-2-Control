package dev.jeremiah.zik2;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Looper;
import android.util.Base64;
import android.webkit.WebView;
import android.widget.FrameLayout;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowActivity.IntentForResult;
import org.robolectric.shadows.ShadowWebView;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class FirmwareLabTest {
  @Test public void bundledBenchOpensAndUsesTheSystemDocumentPicker() throws Exception {
    ActivityController<FirmwareLabActivity> controller =
        Robolectric.buildActivity(FirmwareLabActivity.class).setup();
    FirmwareLabActivity a = controller.get();
    try {
      FrameLayout content = a.findViewById(android.R.id.content);
      WebView web = (WebView) ((FrameLayout) content.getChildAt(0)).getChildAt(0);
      ShadowWebView shadow = shadowOf(web);
      assertEquals("https://zikbench.invalid/bench", shadow.getLastLoadDataWithBaseURL().baseUrl);
      assertTrue(shadow.getLastLoadDataWithBaseURL().data.contains("crypto.subtle.digest"));
      assertTrue(web.getSettings().getBlockNetworkLoads());
      AtomicReference<Uri[]> chosen = new AtomicReference<>();
      shadow.getWebChromeClient().onShowFileChooser(web, chosen::set, null);
      IntentForResult picker = shadowOf(a).getNextStartedActivityForResult();
      assertEquals(Intent.ACTION_OPEN_DOCUMENT, picker.intent.getAction());
      Uri sample = Uri.parse("content://documents/sample.plf");
      a.onActivityResult(picker.requestCode, Activity.RESULT_OK, new Intent().setData(sample));
      assertArrayEquals(new Uri[] {sample}, chosen.get());

      FirmwareLabActivity.CueExport exporter =
          (FirmwareLabActivity.CueExport) shadow.getJavascriptInterface("ZikBench");
      byte[] wav = Files.readAllBytes(Paths.get("docs/audio/menu-ok-205.wav"));
      String encoded = Base64.encodeToString(wav, Base64.NO_WRAP);
      exporter.saveWav("another.wav", encoded);
      shadowOf(Looper.getMainLooper()).idle();
      assertNull(shadowOf(a).getNextStartedActivityForResult());
      exporter.saveWav("menu-ok-205.wav", encoded);
      shadowOf(Looper.getMainLooper()).idle();
      IntentForResult save = shadowOf(a).getNextStartedActivityForResult();
      assertEquals(Intent.ACTION_CREATE_DOCUMENT, save.intent.getAction());
      assertEquals("menu-ok-205.wav", save.intent.getStringExtra(Intent.EXTRA_TITLE));
      a.onActivityResult(save.requestCode, Activity.RESULT_CANCELED, null);
      exporter.saveWav("menu-ok-205.wav", encoded);
      shadowOf(Looper.getMainLooper()).idle();
      assertNotNull(shadowOf(a).getNextStartedActivityForResult());
    } finally {
      controller.pause().stop().destroy();
    }
  }
}
