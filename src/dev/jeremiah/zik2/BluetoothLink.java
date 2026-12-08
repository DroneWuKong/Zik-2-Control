package dev.jeremiah.zik2;

import android.annotation.SuppressLint;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothSocket;
import java.io.Closeable;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/** All commands run on a serial worker. Closing the socket interrupts a blocked Android read. */
final class BluetoothLink implements Headset.Link, Closeable {
  private static final UUID CONTROL = UUID.fromString("8b6814d3-6ce7-4498-9700-9312c1711f63");
  private final ScheduledExecutorService timer = Executors.newSingleThreadScheduledExecutor();
  private final ArrayDeque<String> trace = new ArrayDeque<>();
  private volatile boolean closed;

  synchronized String diagnostics() {
    return String.join("\n", trace);
  }

  private synchronized void record(String event) {
    if (trace.size() >= 40) trace.removeFirst();
    trace.addLast(event);
  }

  private BluetoothSocket socket;
  private ZikProtocol protocol;

  @SuppressLint("MissingPermission")
  void connect(BluetoothDevice device) throws IOException {
    // The original client uses the bonded device's insecure RFCOMM service UUID.
    BluetoothSocket candidate = device.createInsecureRfcommSocketToServiceRecord(CONTROL);
    synchronized (this) {
      if (closed) {
        candidate.close();
        throw new IOException("Connection cancelled");
      }
      socket = candidate;
    }
    timed(
        () -> {
          record("Opening paired device’s Zik 2 control socket");
          candidate.connect();
          record("RFCOMM connected");
          protocol = new ZikProtocol(candidate.getInputStream(), candidate.getOutputStream());
          protocol.open();
          record("Zik session acknowledged");
          return null;
        },
        15);
  }

  boolean isClosed() {
    return closed;
  }

  public Map<String, String> get(String endpoint, String tag) throws IOException {
    record("Reading " + endpoint);
    Map<String, String> result = timed(() -> protocol.get(endpoint, tag), 6);
    record(tag + " " + result);
    return result;
  }

  public void set(String endpoint, String argument) throws IOException {
    record("Writing " + endpoint);
    timed(
        () -> {
          protocol.set(endpoint, argument);
          return null;
        },
        6);
    record("Acknowledged " + endpoint);
  }

  @Override
  public void action(String endpoint) throws IOException {
    record("Requesting " + endpoint);
    try {
      timed(
          () -> {
            protocol.action(endpoint);
            return null;
          },
          6);
    } catch (IOException ex) {
      // Android can report a remote RFCOMM shutdown as IOException rather than EOF.
      // Switching to travel mode may cut the socket before its matching answer arrives.
      if ("/api/flight_mode/enable".equals(endpoint) && !(ex instanceof ZikProtocol.Rejected))
        close();
      throw ex;
    }
    record("Acknowledged " + endpoint);
  }

  private interface Exchange<T> {
    T run() throws IOException;
  }

  private <T> T timed(Exchange<T> exchange, int seconds) throws IOException {
    ScheduledFuture<?> alarm;
    synchronized (this) {
      if (closed) throw new IOException("Headset disconnected");
      alarm = timer.schedule(this::close, seconds, TimeUnit.SECONDS);
    }
    try {
      return exchange.run();
    } catch (IOException ex) {
      record("Connection or command error: " + ex.getClass().getSimpleName());
      if (ex instanceof java.io.EOFException) close();
      if (closed) throw new IOException("Bluetooth connection timed out or closed", ex);
      throw ex;
    } finally {
      alarm.cancel(false);
    }
  }

  @Override
  public synchronized void close() {
    if (closed) return;
    closed = true;
    timer.shutdownNow();
    if (socket != null)
      try {
        socket.close();
      } catch (IOException ignored) {
      }
  }
}
