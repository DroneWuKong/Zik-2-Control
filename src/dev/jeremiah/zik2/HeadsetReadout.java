package dev.jeremiah.zik2;

import java.io.EOFException;
import java.io.IOException;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.BooleanSupplier;

/** One settings refresh on the serial connection worker. */
final class HeadsetReadout {
  final String battery, firmware, firstFailure;
  final Map<String, String> values, errors;
  final int successes;
  final boolean recoveryAttempted;

  private HeadsetReadout(Pass pass, String firstFailure, boolean recoveryAttempted) {
    battery = pass.battery == null ? "Unavailable" : pass.battery;
    firmware = pass.firmware == null ? "" : pass.firmware;
    values = Collections.unmodifiableMap(pass.values);
    errors = Collections.unmodifiableMap(pass.errors);
    successes = 2 + Headset.features().size() - errors.size();
    this.firstFailure = firstFailure;
    this.recoveryAttempted = recoveryAttempted;
  }

  /** The caller grants at most one recovery attempt for the lifetime of a live control session. */
  static HeadsetReadout read(Headset model, boolean allowRecovery, BooleanSupplier linkOpen) {
    Pass pass = new Pass(model, linkOpen);
    String firstFailure = pass.firstFailure;
    boolean recover = allowRecovery && pass.allFailed() && linkOpen.getAsBoolean();
    if (recover) {
      try {
        model.announceClientVersion();
      } catch (IOException | RuntimeException ignored) {
        // Some peers reject the announcement but can still answer ordinary reads.
      }
      if (linkOpen.getAsBoolean()) pass = new Pass(model, linkOpen);
    }
    return new HeadsetReadout(pass, firstFailure, recover);
  }

  private interface Read {
    String get() throws IOException;
  }

  private static final class Pass {
    final Map<String, String> values = new LinkedHashMap<>();
    final Map<String, String> errors = new LinkedHashMap<>();
    final String battery, firmware;
    final BooleanSupplier linkOpen;
    String firstFailure = "";

    Pass(Headset model, BooleanSupplier linkOpen) {
      this.linkOpen = linkOpen;
      battery = read("battery", "Battery", model::battery);
      firmware = read("firmware", "Firmware", model::firmware);
      for (Headset.Feature feature : Headset.features()) {
        String value = read(feature.id, feature.label, () -> model.read(feature));
        if (value != null) values.put(feature.id, value);
      }
    }

    boolean allFailed() {
      return battery == null && firmware == null && values.isEmpty();
    }

    String read(String key, String label, Read read) {
      String reason = "Connection closed";
      if (linkOpen.getAsBoolean()) {
        try {
          return read.get();
        } catch (IOException | RuntimeException ex) {
          reason = failureReason(ex);
        }
      }
      errors.put(key, reason);
      if (firstFailure.isEmpty()) firstFailure = label + " — " + reason;
      return null;
    }
  }

  // Errors may include peer-supplied strings or private track data. Only show known reasons.
  private static String failureReason(Exception ex) {
    if (ex instanceof ZikProtocol.Rejected) return "Headset rejected the request";
    if (ex instanceof EOFException) return "Headset closed the connection";
    String message = ex.getMessage();
    if (message == null) return "Could not read the headset reply";
    if (message.startsWith("Timed out after ")) return "Timed out waiting for the headset";
    if (message.startsWith("The headphones omitted ")
        || message.startsWith("Zik reply is missing ")
        || message.equals("Reply is missing the requested XML element"))
      return "The headset reply omitted the requested value";
    if (message.startsWith("Invalid Zik frame length")
        || message.startsWith("Unexpected Zik frame type")) return "Invalid headset reply frame";
    switch (message) {
      case "Ambiguous Zik answers":
      case "Zik XML nesting exceeds limit":
      case "Invalid Zik XML reply":
      case "Missing Zik XML payload":
      case "Unexpected Zik XML fragment sequence":
      case "Unexpected Zik XML document type":
      case "Zik XML message exceeds size limit":
      case "Invalid EQ wheel position from headphones":
      case "Headset closed the connection before a complete reply":
      case "Headset disconnected":
        return message;
      default:
        return "Could not read the headset reply";
    }
  }
}
