package dev.jeremiah.zik2;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.media.AudioAttributes;
import android.media.AudioDeviceInfo;
import android.media.AudioTrack;
import android.os.Looper;
import java.io.Closeable;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.ShortBuffer;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.annotation.RealObject;
import org.robolectric.shadows.AudioDeviceInfoBuilder;
import org.robolectric.shadows.ShadowAudioTrack;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, shadows = MediaRouteProbeTest.Track.class)
public class MediaRouteProbeTest {
  @Implements(AudioTrack.class)
  public static class Track extends ShadowAudioTrack {
    @RealObject AudioTrack audio;
    static CountDownLatch playing, released;
    static boolean failPlayback;
    static AudioDeviceInfo route;
    int position;

    @Implementation
    @Override
    protected int getPlaybackHeadPosition() {
      // The framework shadow normally reports all preloaded static bytes as already played.
      position += MediaRouteProbe.SAMPLE_RATE / 20;
      return position;
    }

    @Implementation
    @Override
    protected AudioDeviceInfo getRoutedDevice() {
      assertEquals(AudioTrack.PLAYSTATE_PLAYING, audio.getPlayState());
      assertEquals(AudioAttributes.USAGE_MEDIA, audio.getAudioAttributes().getUsage());
      playing.countDown();
      return route;
    }

    @Implementation
    @Override
    protected void play() {
      if (failPlayback) throw new UnsupportedOperationException();
      super.play();
    }

    @Implementation
    protected void release() {
      released.countDown();
    }
  }

  @Test
  public void toneHasBoundedDurationLevelAndSmoothEdges() {
    ShortBuffer data =
        ByteBuffer.wrap(MediaRouteProbe.tone()).order(ByteOrder.nativeOrder()).asShortBuffer();
    assertEquals(MediaRouteProbe.SAMPLE_RATE * 4 / 5, data.remaining());
    assertEquals(0, data.get(0));
    assertEquals(0, data.get(data.limit() - 1));
    int peak = 0;
    for (int i = 1; i < data.limit(); i++) {
      peak = Math.max(peak, Math.abs((int) data.get(i)));
      assertTrue("Discontinuous tone", Math.abs(data.get(i) - data.get(i - 1)) <= 54);
      if (i < 240 || data.limit() - i < 240) assertTrue(Math.abs(data.get(i)) <= 16);
    }
    assertEquals(900, peak);
  }

  @Test
  public void identifiesObservedRoutesAndUnreportedRoute() {
    assertTrue(
        MediaRouteProbe.resultFor(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER).contains("phone speaker"));
    assertTrue(MediaRouteProbe.resultFor(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP).contains("A2DP"));
    assertTrue(
        MediaRouteProbe.resultFor(AudioDeviceInfo.TYPE_BLUETOOTH_SCO).contains("call audio"));
    assertTrue(MediaRouteProbe.resultFor(AudioDeviceInfo.TYPE_BLE_HEADSET).contains("LE audio"));
    assertTrue(
        MediaRouteProbe.resultFor(AudioDeviceInfo.TYPE_WIRED_HEADPHONES)
            .contains("wired headphones"));
    assertTrue(MediaRouteProbe.resultFor(AudioDeviceInfo.TYPE_UNKNOWN).contains("didn’t identify"));
  }

  @Test
  public void samplesPlayingTrackAndReturnsItsRouteOnMainThread() throws Exception {
    runProbe(false, false);
  }

  @Test
  public void cancellationAfterPlaybackReleasesTrackAndSuppressesResult() throws Exception {
    runProbe(true, false);
  }

  @Test
  public void unavailablePlaybackApiReleasesTrackAndReportsFailure() throws Exception {
    runProbe(false, true);
  }

  private void runProbe(boolean cancel, boolean fail) throws Exception {
    ActivityController<Activity> life = Robolectric.buildActivity(Activity.class).setup();
    Track.playing = new CountDownLatch(1);
    Track.released = new CountDownLatch(1);
    Track.failPlayback = fail;
    Track.route =
        AudioDeviceInfoBuilder.newBuilder().setType(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP).build();
    AtomicReference<String> result = new AtomicReference<>();
    try (Closeable probe =
        MediaRouteProbe.start(
            life.get(),
            value -> {
              assertSame(Looper.getMainLooper(), Looper.myLooper());
              result.set(value);
            })) {
      if (cancel) {
        assertTrue(
            "Route was never queried during playback", Track.playing.await(4, TimeUnit.SECONDS));
        probe.close();
      }
      assertTrue("Track was not released", Track.released.await(4, TimeUnit.SECONDS));
      long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
      do {
        shadowOf(Looper.getMainLooper()).idle();
        if (result.get() != null || cancel) break;
        Thread.sleep(10);
      } while (System.nanoTime() < deadline);
      if (cancel) assertNull(result.get());
      else if (fail) assertEquals("This app couldn’t complete the sound test.", result.get());
      else
        assertEquals(MediaRouteProbe.resultFor(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP), result.get());
    } finally {
      life.pause().stop().destroy();
    }
  }
}
