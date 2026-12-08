package dev.jeremiah.zik2;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.util.Base64;
import android.view.WindowInsets;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.Toast;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

/** Offline tester for the bundled sounds and proposed touch controls. */
public final class FirmwareLabActivity extends Activity {
  private static final int OPEN_IMAGE = 31, SAVE_CUE = 32;
  private static final String ORIGIN = "https://zikbench.invalid/bench";
  private WebView page;
  private ValueCallback<Uri[]> fileChoice;
  private byte[] pendingCue;

  @Override
  @SuppressLint("SetJavaScriptEnabled")
  public void onCreate(Bundle state) {
    super.onCreate(state);
    if (state != null) pendingCue = state.getByteArray("pendingCue");
    FrameLayout frame = new FrameLayout(this);
    frame.setBackgroundColor(0xff0d1117);
    frame.setOnApplyWindowInsetsListener((view, insets) -> {
      android.graphics.Insets bars = insets.getInsets(
          WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
      view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
      return insets;
    });
    page = new WebView(this);
    page.setBackgroundColor(0xff0d1117);
    frame.addView(page);
    setContentView(frame);
    page.getSettings().setJavaScriptEnabled(true);
    page.getSettings().setAllowFileAccess(false);
    // Android's document picker hands the chosen PLF to the HTML file input as a content URI.
    page.getSettings().setAllowContentAccess(true);
    page.getSettings().setBlockNetworkLoads(true);
    page.setWebViewClient(new WebViewClient() {
      @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
        return true;
      }
    });
    page.setWebChromeClient(new WebChromeClient() {
      @Override public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback,
          FileChooserParams params) {
        finishChoice(null);
        fileChoice = callback;
        Intent open = new Intent(Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
        try {
          startActivityForResult(open, OPEN_IMAGE);
        } catch (ActivityNotFoundException e) {
          finishChoice(null);
          notice("No file picker is available.");
        }
        return true;
      }
    });
    page.addJavascriptInterface(new CueExport(), "ZikBench");
    try (BufferedReader html = new BufferedReader(new InputStreamReader(
        getAssets().open("205-test-bench.html"), StandardCharsets.UTF_8))) {
      StringBuilder content = new StringBuilder();
      char[] buffer = new char[4096];
      int count;
      while ((count = html.read(buffer)) != -1) content.append(buffer, 0, count);
      page.loadDataWithBaseURL(ORIGIN, content.toString(), "text/html", "UTF-8", null);
    } catch (IOException e) {
      notice("Could not open the bundled preview.");
      finish();
    }
  }

  public final class CueExport {
    @JavascriptInterface public void saveWav(String name, String encoded) {
      if (name == null || encoded == null) return;
      int size;
      switch (name) {
        case "menu-ok-205.wav": size = 4042; break;
        case "volume-205.wav": size = 19724; break;
        case "shutdown-205.wav": size = 25054; break;
        default: return;
      }
      if (encoded.length() != 4 * ((size + 2) / 3)) return;
      byte[] audio;
      try {
        audio = Base64.decode(encoded, Base64.DEFAULT);
      } catch (IllegalArgumentException e) {
        return;
      }
      if (audio.length != size || !"RIFF".equals(new String(audio, 0, 4, StandardCharsets.US_ASCII))
          || !"WAVE".equals(new String(audio, 8, 4, StandardCharsets.US_ASCII))) return;
      runOnUiThread(() -> {
        if (isFinishing() || isDestroyed() || pendingCue != null) return;
        pendingCue = audio;
        Intent save = new Intent(Intent.ACTION_CREATE_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE).setType("audio/wav")
            .putExtra(Intent.EXTRA_TITLE, name);
        try {
          startActivityForResult(save, SAVE_CUE);
        } catch (ActivityNotFoundException e) {
          pendingCue = null;
          notice("No document provider is available.");
        }
      });
    }
  }

  private void finishChoice(Uri uri) {
    ValueCallback<Uri[]> callback = fileChoice;
    fileChoice = null;
    if (callback != null) callback.onReceiveValue(uri == null ? null : new Uri[] { uri });
  }

  @Override protected void onActivityResult(int request, int result, Intent data) {
    super.onActivityResult(request, result, data);
    Uri uri = result == RESULT_OK && data != null ? data.getData() : null;
    if (request == OPEN_IMAGE) {
      finishChoice(uri);
    } else if (request == SAVE_CUE) {
      byte[] audio = pendingCue;
      pendingCue = null;
      if (uri == null || audio == null) return;
      new Thread(() -> {
        try (OutputStream out = getContentResolver().openOutputStream(uri, "wt")) {
          if (out == null) throw new IOException("No output stream");
          out.write(audio);
        } catch (IOException | RuntimeException error) {
          runOnUiThread(() -> notice("Could not save the WAV."));
          return;
        }
        runOnUiThread(() -> notice("WAV saved."));
      }, "zik-cue-export").start();
    }
  }

  private void notice(String text) { Toast.makeText(this, text, Toast.LENGTH_SHORT).show(); }

  @Override protected void onSaveInstanceState(Bundle state) {
    super.onSaveInstanceState(state);
    if (pendingCue != null) state.putByteArray("pendingCue", pendingCue);
  }

  @Override protected void onPause() { if (page != null) page.onPause(); super.onPause(); }
  @Override protected void onResume() { super.onResume(); if (page != null) page.onResume(); }
  @Override protected void onDestroy() {
    finishChoice(null);
    if (page != null) {
      page.removeJavascriptInterface("ZikBench");
      ((FrameLayout) page.getParent()).removeView(page);
      page.destroy();
    }
    super.onDestroy();
  }
}
