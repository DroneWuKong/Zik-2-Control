package dev.jeremiah.zik2;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.provider.Settings;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.io.Closeable;
import java.io.IOException;
import java.util.function.Consumer;

/** Phone audio inventory and a user-initiated observation of the test tone's route. */
final class MediaOutputUi {
  interface Probe {
    Closeable start(Activity owner, Consumer<String> result);
  }

  static void show(Activity owner) {
    show(owner, MediaRouteProbe::start);
  }

  static void show(Activity owner, Probe probe) {
    if (owner.isFinishing() || owner.isDestroyed()) return;
    int style = owner.getResources().getIdentifier("ZikDialog", "style", owner.getPackageName());
    AlertDialog.Builder builder =
        new AlertDialog.Builder(
            owner, style == 0 ? android.R.style.Theme_Material_Dialog_Alert : style);
    Context context = builder.getContext();
    int pad = Math.round(context.getResources().getDisplayMetrics().density * 20);
    ScrollView scroll = new ScrollView(context);
    LinearLayout body = new LinearLayout(context);
    body.setOrientation(LinearLayout.VERTICAL);
    body.setPadding(pad, pad / 2, pad, pad / 2);
    scroll.addView(body);
    TextView info = new TextView(context);
    info.setTextSize(16);
    info.setText(report(owner));
    info.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
    body.addView(info);

    Button play = new Button(context);
    play.setAllCaps(false);
    play.setText("Play quiet test tone");
    LinearLayout.LayoutParams buttonSize = new LinearLayout.LayoutParams(-1, -2);
    buttonSize.topMargin = pad / 2;
    body.addView(play, buttonSize);
    TextView result = new TextView(context);
    result.setText("The test shows which output Android uses for this app’s brief tone.");
    result.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
    body.addView(result);
    AlertDialog dialog =
        builder
            .setTitle("Phone media output")
            .setView(scroll)
            .setPositiveButton("Done", null)
            .setNeutralButton("Refresh", null)
            .setNegativeButton("Bluetooth settings", (d, w) -> openSettings(owner))
            .show();
    dialog
        .getButton(DialogInterface.BUTTON_NEUTRAL)
        .setOnClickListener(v -> info.setText(report(owner)));

    ToneControl tone = new ToneControl(owner, dialog, play, result, probe);
    View activityWindow = owner.getWindow().getDecorView();
    activityWindow.addOnAttachStateChangeListener(tone);
    scroll.addOnAttachStateChangeListener(tone);
    dialog.setOnDismissListener(
        d -> {
          tone.stop();
          activityWindow.removeOnAttachStateChangeListener(tone);
          scroll.removeOnAttachStateChangeListener(tone);
        });
    play.setOnClickListener(v -> tone.play());
  }

  private static class ToneControl implements View.OnAttachStateChangeListener {
    final Activity owner;
    final AlertDialog dialog;
    final Button button;
    final TextView result;
    final Probe probe;
    Closeable playback;
    boolean closed;

    ToneControl(Activity owner, AlertDialog dialog, Button button, TextView result, Probe probe) {
      this.owner = owner;
      this.dialog = dialog;
      this.button = button;
      this.result = result;
      this.probe = probe;
    }

    void play() {
      if (closed || owner.isFinishing() || owner.isDestroyed() || !button.isEnabled()) return;
      button.setEnabled(false);
      result.setText("Checking this tone’s output…");
      playback =
          probe.start(
              owner,
              message -> {
                if (closed || !dialog.isShowing() || owner.isFinishing() || owner.isDestroyed())
                  return;
                result.setText(message);
                button.setEnabled(true);
              });
    }

    void stop() {
      closed = true;
      if (playback == null) return;
      try {
        playback.close();
      } catch (IOException ignored) {
        // The dialog is already closing.
      }
      playback = null;
    }

    @Override
    public void onViewDetachedFromWindow(View view) {
      stop();
    }

    @Override
    public void onViewAttachedToWindow(View view) {}
  }

  private static String report(Activity owner) {
    AudioManager manager = owner.getSystemService(AudioManager.class);
    String volume = "Phone media volume unavailable";
    if (manager != null) {
      try {
        int max = manager.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
        int current = manager.getStreamVolume(AudioManager.STREAM_MUSIC);
        if (max > 0 && current >= 0 && current <= max) {
          volume = "Phone media volume   " + current + " / " + max;
          if (current == 0 || manager.isStreamMute(AudioManager.STREAM_MUSIC))
            volume += "   ·   Muted";
        }
      } catch (SecurityException | IllegalStateException unavailable) {
        // Keep the selection instructions available during an audio service transition.
      }
    }
    return volume
        + "\n"
        + outputs(manager)
        + "\n\n"
        + "Play a song on your S25. Open the Quick panel, tap Media output and select your Parrot"
        + " Zik. Use the phone’s volume buttons while the song plays.\n\n"
        + "If the Zik is missing, open Bluetooth settings, tap the gear beside your headphones and"
        + " turn on Audio.";
  }

  private static String outputs(AudioManager manager) {
    if (manager != null) {
      try {
        boolean stereo = false, call = false, le = false;
        for (AudioDeviceInfo output : manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
          switch (output.getType()) {
            case AudioDeviceInfo.TYPE_BLUETOOTH_A2DP:
              stereo = true;
              break;
            case AudioDeviceInfo.TYPE_BLUETOOTH_SCO:
              call = true;
              break;
            case AudioDeviceInfo.TYPE_BLE_HEADSET:
            case AudioDeviceInfo.TYPE_BLE_SPEAKER:
              le = true;
              break;
            default:
              break;
          }
        }
        String result =
            stereo ? "Bluetooth stereo (A2DP)   Available" : "Bluetooth stereo (A2DP)   Not listed";
        if (le) result += "\nBluetooth LE audio   Available";
        if (!stereo && call) result += "\nBluetooth call audio   Available";
        return result;
      } catch (SecurityException | IllegalStateException unavailable) {
        // Report an unreadable inventory separately from an empty inventory.
      }
    }
    return "Bluetooth audio output list unavailable";
  }

  private static void openSettings(Activity owner) {
    try {
      owner.startActivity(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS));
    } catch (ActivityNotFoundException | SecurityException unavailable) {
      Toast.makeText(owner, "Open Settings → Connections → Bluetooth.", Toast.LENGTH_LONG).show();
    }
  }

  private MediaOutputUi() {}
}
