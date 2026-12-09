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
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

/** Read-only inventory of the phone's media volume and available outputs. */
final class MediaOutputUi {
  static void show(Activity owner) {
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
