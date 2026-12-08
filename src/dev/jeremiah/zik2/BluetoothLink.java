package dev.jeremiah.zik2;

import android.annotation.SuppressLint;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothSocket;
import java.io.Closeable;
import java.io.EOFException;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayDeque;
import java.util.Locale;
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
  private String firstFailure = "";
  private volatile boolean closed;
  private BluetoothSocket socket;
  private ZikProtocol protocol;
  private ObservedInput received;

  synchronized String diagnostics() {
    String history = String.join("\n", trace);
    if (firstFailure.isEmpty()) return history;
    return "First failed exchange\n" + firstFailure + "\n\nRecent exchanges\n" + history;
  }

  synchronized String firstFailure() {
    return firstFailure;
  }

  private synchronized void record(String event) {
    if (trace.size() >= 40) trace.removeFirst();
    trace.addLast(event);
  }

  private synchronized void failed(String operation, String reason) {
    String evidence = received == null ? "" : " [" + received.summary() + "]";
    String line = operation + " — " + reason + evidence;
    if (firstFailure.isEmpty()) firstFailure = line;
    record(line);
  }

  @SuppressLint("MissingPermission")
  void connect(BluetoothDevice device) throws IOException {
    // The original client opens the bonded device's insecure RFCOMM service UUID.
    timed(
        "Open control session",
        () -> {
          BluetoothSocket candidate = device.createInsecureRfcommSocketToServiceRecord(CONTROL);
          synchronized (this) {
            if (closed) {
              candidate.close();
              throw new IOException("Connection cancelled");
            }
            socket = candidate;
          }
          record("Opening Zik 2 control socket");
          candidate.connect();
          record("RFCOMM connected");
          openSession(candidate.getInputStream(), candidate.getOutputStream());
          return null;
        },
        15);
  }

  void openSession(InputStream input, OutputStream output) throws IOException {
    received = new ObservedInput(input);
    protocol = new ZikProtocol(received, output);
    protocol.open();
    record("Zik session acknowledged");
  }

  boolean isClosed() {
    return closed;
  }

  public Map<String, String> get(String endpoint, String tag) throws IOException {
    String operation = "Read " + safePath(endpoint);
    Map<String, String> result = timed(operation, () -> protocol.get(endpoint, tag), 6);
    record(operation + " — " + result.size() + " reply attributes");
    return result;
  }

  public void set(String endpoint, String argument) throws IOException {
    String operation = "Write " + safePath(endpoint);
    timed(
        operation,
        () -> {
          protocol.set(endpoint, argument);
          return null;
        },
        6);
    record(operation + " — acknowledged");
  }

  @Override
  public void activatePreset(int id) throws IOException {
    String operation = "Request /api/audio/preset/activate";
    timed(
        operation,
        () -> {
          protocol.activatePreset(id);
          return null;
        },
        6);
    record(operation + " — acknowledged");
  }

  @Override
  public Map<String, String> saveNewPreset(String name) throws IOException {
    String operation = "Request " + OnboardPreset.SAVE;
    try {
      Map<String, String> result = timed(operation, () -> protocol.saveNewPreset(name), 6);
      record(operation + " — acknowledged");
      return result;
    } catch (IOException failure) {
      // A malformed or interrupted reply can leave a late path-only save ACK
      // in the stream. A fresh socket is required before another create.
      if (!(failure instanceof ZikProtocol.Rejected)) close();
      throw failure;
    }
  }

  @Override
  public void action(String endpoint) throws IOException {
    String operation = "Request " + safePath(endpoint);
    try {
      timed(
          operation,
          () -> {
            protocol.action(endpoint);
            return null;
          },
          6);
    } catch (IOException ex) {
      // Android can report a remote RFCOMM shutdown as IOException rather than EOF.
      if ("/api/flight_mode/enable".equals(endpoint) && !(ex instanceof ZikProtocol.Rejected))
        close();
      throw ex;
    }
    record(operation + " — acknowledged");
  }

  private static String safePath(String endpoint) {
    if (endpoint == null) return "(invalid endpoint)";
    int index = endpoint.indexOf('?');
    String path = index < 0 ? endpoint : endpoint.substring(0, index);
    return path.length() <= 96 && path.matches("/api/[a-z0-9_/]+") ? path : "(invalid endpoint)";
  }

  /** Retains known protocol reasons, without copying peer-provided text or socket addresses. */
  private static String safeReason(IOException ex) {
    if (ex instanceof ZikProtocol.Rejected) {
      String msg = ex.getMessage();
      int start = msg == null ? -1 : msg.lastIndexOf(" (");
      if (start >= 0 && msg.endsWith(")")) {
        String code = msg.substring(start + 2, msg.length() - 1);
        if (code.matches("-?[0-9]{1,6}")) return "Headset rejected the command (code " + code + ")";
      }
      return "Headset rejected the command";
    }
    if (ex instanceof EOFException) return "Headset closed the connection before a complete reply";
    String msg = ex.getMessage();
    if (msg != null) {
      if (msg.startsWith("Zik reply is missing "))
        return "Reply is missing the requested XML element";
      if (msg.matches("(?:Invalid Zik frame length|Unexpected Zik frame type) [0-9]{1,5}"))
        return msg;
      switch (msg) {
        case "Unexpected Zik session reply":
        case "Missing Zik XML payload":
        case "Unexpected Zik XML fragment sequence":
        case "Zik XML message exceeds size limit":
        case "Unexpected Zik XML document type":
        case "Ambiguous Zik answers":
        case "Zik XML nesting exceeds limit":
        case "Invalid Zik XML reply":
        case "Zik session is not open":
        case "Connection cancelled":
          return msg;
      }
    }
    return "Bluetooth I/O failed (" + ex.getClass().getSimpleName() + ")";
  }

  private interface Exchange<T> {
    T run() throws IOException;
  }

  /**
   * Completion and the alarm arbitrate under one lock, so a stale alarm cannot close a new
   * exchange.
   */
  private final class Deadline implements Runnable {
    private boolean active = true;
    private boolean expired;

    @Override
    public void run() {
      synchronized (BluetoothLink.this) {
        if (active) {
          expired = true;
          close();
        }
      }
    }

    boolean finish() {
      synchronized (BluetoothLink.this) {
        active = false;
        return expired;
      }
    }
  }

  private <T> T timed(String operation, Exchange<T> exchange, int seconds) throws IOException {
    Deadline deadline = new Deadline();
    ScheduledFuture<?> alarm;
    synchronized (this) {
      if (closed) throw new IOException("Headset disconnected");
      if (received != null) received.resetObservation();
      alarm = timer.schedule(deadline, seconds, TimeUnit.SECONDS);
    }
    try {
      T result = exchange.run();
      if (deadline.finish()) throw new IOException("Deadline elapsed");
      return result;
    } catch (IOException ex) {
      boolean expired = deadline.finish();
      String reason =
          expired ? "Timed out after " + seconds + " s waiting for the headset" : safeReason(ex);
      if (!expired
          && closed
          && !(ex instanceof EOFException)
          && !(ex instanceof ZikProtocol.Rejected))
        reason = "Control connection closed during the exchange";
      failed(operation, reason);
      if (ex instanceof EOFException) close();
      if (ex instanceof ZikProtocol.Rejected) {
        ZikProtocol.Rejected rejected = new ZikProtocol.Rejected(reason);
        rejected.initCause(ex);
        throw rejected;
      }
      throw new IOException(reason, ex);
    } catch (RuntimeException ex) {
      failed(operation, "Android " + ex.getClass().getSimpleName());
      throw ex;
    } finally {
      deadline.finish();
      alarm.cancel(false);
    }
  }

  /** Counts the input delivered to the existing parser. Only frame structure is reported. */
  private static final class ObservedInput extends FilterInputStream {
    private final byte[] prefix = new byte[20];
    private int used;
    private long bytes;

    ObservedInput(InputStream input) {
      super(input);
    }

    void resetObservation() {
      used = 0;
      bytes = 0;
    }

    @Override
    public int read() throws IOException {
      int value = in.read();
      if (value >= 0) {
        bytes++;
        if (used < prefix.length) prefix[used++] = (byte) value;
      }
      return value;
    }

    @Override
    public int read(byte[] data, int offset, int length) throws IOException {
      int n = in.read(data, offset, length);
      if (n > 0) {
        bytes += n;
        int copy = Math.min(n, prefix.length - used);
        System.arraycopy(data, offset, prefix, used, copy);
        used += copy;
      }
      return n;
    }

    String summary() {
      String base = bytes + " bytes received";
      if (used < 3) return base;
      int off = 0;
      // Some firmwares send an empty ACK ahead of the first data frame.
      while (off + 6 <= used && prefix[off] == 0 && prefix[off + 1] == 3 && prefix[off + 2] == 2)
        off += 3;
      int length = (prefix[off] & 255) * 256 + (prefix[off + 1] & 255),
          type = prefix[off + 2] & 255;
      String frame = base + String.format(Locale.ROOT, ", frame 0x%02X length %d", type, length);
      if (type != 0x80 || length < 4) return frame;
      int end = Math.min(used, off + length);
      if (xmlAt(off + 3, end)) return frame + ", direct XML";
      if (xmlAt(off + 7, end)) return frame + ", XML after four-byte prefix";
      return frame;
    }

    private boolean xmlAt(int pos, int end) {
      if (pos + 2 < end
          && (prefix[pos] & 255) == 0xef
          && (prefix[pos + 1] & 255) == 0xbb
          && (prefix[pos + 2] & 255) == 0xbf) pos += 3;
      while (pos < end
          && (prefix[pos] == 32 || prefix[pos] == 9 || prefix[pos] == 10 || prefix[pos] == 13))
        pos++;
      return pos < end && prefix[pos] == '<';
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
