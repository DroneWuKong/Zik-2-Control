package dev.jeremiah.zik2;

import android.app.Activity;
import android.media.AudioAttributes;
import android.media.AudioDeviceInfo;
import android.media.AudioFormat;
import android.media.AudioTrack;
import java.io.Closeable;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.function.Consumer;

/** Plays one quiet sound on the existing media route when the user requests a route test. */
final class MediaRouteProbe implements Closeable {
  static final int SAMPLE_RATE = 48000;
  private static final int FRAMES = SAMPLE_RATE * 4 / 5;
  private final Thread worker;
  private volatile boolean cancelled;

  private MediaRouteProbe(Activity activity, Consumer<String> onResult) {
    worker = new Thread(() -> run(activity, onResult), "Zik media route test");
  }

  static Closeable start(Activity activity, Consumer<String> onResult) {
    MediaRouteProbe probe = new MediaRouteProbe(activity, onResult);
    probe.worker.start();
    return probe;
  }

  @Override
  public void close() {
    cancelled = true;
    worker.interrupt();
  }

  static byte[] tone() {
    ByteBuffer data = ByteBuffer.allocate(FRAMES * 2).order(ByteOrder.nativeOrder());
    int fade = SAMPLE_RATE * 60 / 1000;
    for (int i = 0; i < FRAMES; i++) {
      int edge = Math.min(i, FRAMES - 1 - i);
      double envelope = edge >= fade ? 1.0 : (1.0 - Math.cos(Math.PI * edge / fade)) / 2;
      double wave = Math.sin(2 * Math.PI * 440 * i / SAMPLE_RATE);
      data.putShort((short) Math.round(900 * envelope * wave));
    }
    return data.array();
  }

  private void run(Activity activity, Consumer<String> onResult) {
    AudioTrack track = null;
    String result;
    try {
      if (cancelled) return;
      byte[] data = tone();
      AudioFormat format =
          new AudioFormat.Builder()
              .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
              .setSampleRate(SAMPLE_RATE)
              .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
              .build();
      track =
          new AudioTrack.Builder()
              .setAudioAttributes(
                  new AudioAttributes.Builder()
                      .setUsage(AudioAttributes.USAGE_MEDIA)
                      .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                      .build())
              .setAudioFormat(format)
              .setTransferMode(AudioTrack.MODE_STATIC)
              .setBufferSizeInBytes(data.length)
              .build();
      if (track.write(data, 0, data.length) != data.length) {
        throw new IllegalStateException("Incomplete test sound");
      }
      if (cancelled) return;
      track.play();
      int route = AudioDeviceInfo.TYPE_UNKNOWN;
      // Sample while playback is active. Bound the wait even when an audio driver stalls.
      for (int sample = 0; sample < 24 && !cancelled; sample++) {
        if (track.getPlayState() != AudioTrack.PLAYSTATE_PLAYING
            || track.getPlaybackHeadPosition() >= FRAMES) break;
        AudioDeviceInfo device = track.getRoutedDevice();
        if (device != null) route = device.getType();
        Thread.sleep(50);
      }
      result = resultFor(route);
    } catch (InterruptedException interrupted) {
      Thread.currentThread().interrupt();
      return;
    } catch (RuntimeException | LinkageError unavailable) {
      result = "This app couldn’t complete the sound test.";
    } finally {
      if (track != null) {
        try {
          track.release();
        } catch (RuntimeException | LinkageError ignored) {
          // A media service restart can also interrupt release.
        }
      }
    }
    final String message = result;
    if (!cancelled)
      activity.runOnUiThread(
          () -> {
            if (!cancelled && !activity.isFinishing() && !activity.isDestroyed())
              onResult.accept(message);
          });
  }

  static String resultFor(int type) {
    String output;
    switch (type) {
      case AudioDeviceInfo.TYPE_BUILTIN_SPEAKER:
      case AudioDeviceInfo.TYPE_BUILTIN_SPEAKER_SAFE:
        output = "the phone speaker";
        break;
      case AudioDeviceInfo.TYPE_BUILTIN_EARPIECE:
        output = "the phone earpiece";
        break;
      case AudioDeviceInfo.TYPE_BLUETOOTH_A2DP:
        output = "Bluetooth stereo audio (A2DP)";
        break;
      case AudioDeviceInfo.TYPE_BLUETOOTH_SCO:
        output = "Bluetooth call audio";
        break;
      case AudioDeviceInfo.TYPE_BLE_HEADSET:
      case AudioDeviceInfo.TYPE_BLE_SPEAKER:
      case AudioDeviceInfo.TYPE_BLE_BROADCAST:
        output = "Bluetooth LE audio";
        break;
      case AudioDeviceInfo.TYPE_HEARING_AID:
        output = "a hearing aid";
        break;
      case AudioDeviceInfo.TYPE_WIRED_HEADSET:
      case AudioDeviceInfo.TYPE_WIRED_HEADPHONES:
        output = "wired headphones";
        break;
      case AudioDeviceInfo.TYPE_USB_HEADSET:
      case AudioDeviceInfo.TYPE_USB_DEVICE:
      case AudioDeviceInfo.TYPE_USB_ACCESSORY:
        output = "USB audio";
        break;
      case AudioDeviceInfo.TYPE_HDMI:
      case AudioDeviceInfo.TYPE_HDMI_ARC:
      case AudioDeviceInfo.TYPE_HDMI_EARC:
        output = "HDMI audio";
        break;
      case AudioDeviceInfo.TYPE_UNKNOWN:
        return "Android didn’t identify an output for this app’s test tone.";
      default:
        output = "another audio output";
    }
    return "Android routed this app’s test tone to " + output + ".";
  }
}
