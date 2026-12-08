package dev.jeremiah.zik2;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

public final class PeerReadoutTest {
  private static final int CHECKS = Headset.features().size() + 2;
  private static final String FIRMWARE = "/api/software/version/get";

  private static final class Peer implements Headset.Link {
    final DemoLink replies = new DemoLink();
    final List<String> queries = new ArrayList<>();
    int announcements;
    boolean open = true, ready, firmwareOnly, rejectVersion, recoverOnVersion;
    boolean closeOnRead, closeOnVersion;

    @Override
    public Map<String, String> get(String endpoint, String tag) throws IOException {
      require(open, "Read on a closed session");
      queries.add(endpoint);
      if (closeOnRead) open = false;
      if (ready || (firmwareOnly && FIRMWARE.equals(endpoint))) return replies.get(endpoint, tag);
      throw new IOException("private title\nAA:BB:CC:DD:EE:FF");
    }

    @Override
    public void set(String endpoint, String argument) throws IOException {
      require(open, "Write on a closed session");
      require(
          "/api/appli_version/set".equals(endpoint) && "1.71".equals(argument), "Unexpected SET");
      announcements++;
      ready = recoverOnVersion;
      if (closeOnVersion) open = false;
      if (rejectVersion) throw new ZikProtocol.Rejected("Private peer-supplied error");
    }

    HeadsetReadout read(boolean allowRecovery) {
      return HeadsetReadout.read(new Headset(this), allowRecovery, () -> open);
    }
  }

  private static void require(boolean condition, String message) {
    if (!condition) throw new AssertionError(message);
  }

  public static void main(String[] args) {
    Peer ready = new Peer();
    ready.ready = true;
    HeadsetReadout snapshot = ready.read(true);
    require(snapshot.successes == CHECKS && snapshot.errors.isEmpty(), "Missing demo fields");
    require("72%".equals(snapshot.battery) && "2.05".equals(snapshot.firmware), "Status values");
    require(ready.announcements == 0 && snapshot.firstFailure.isEmpty(), "Unnecessary recovery");

    Peer partial = new Peer();
    partial.firmwareOnly = true;
    snapshot = partial.read(true);
    require(snapshot.successes == 1 && snapshot.errors.size() == CHECKS - 1, "Partial results");
    require(
        !snapshot.recoveryAttempted && partial.announcements == 0, "Recovery after a valid reply");
    require(
        snapshot.firstFailure.equals("Battery — Could not read the headset reply"), "Unsafe error");
    require(
        new ArrayList<>(snapshot.errors.keySet())
            .subList(0, 3)
            .equals(Arrays.asList("battery", "noise_enabled", "noise_mode")),
        "Error order");

    for (boolean rejected : new boolean[] {false, true}) {
      Peer recoverable = new Peer();
      recoverable.recoverOnVersion = true;
      recoverable.rejectVersion = rejected;
      snapshot = recoverable.read(true);
      require(snapshot.recoveryAttempted && recoverable.announcements == 1, "Missing announcement");
      require(snapshot.successes == CHECKS && snapshot.errors.isEmpty(), "Recovery failed");
      require(snapshot.firstFailure.startsWith("Battery"), "Lost original failure");
      require(recoverable.queries.size() == 2 * CHECKS, "Read count after recovery");
      require(
          recoverable
              .queries
              .subList(0, CHECKS)
              .equals(recoverable.queries.subList(CHECKS, 2 * CHECKS)),
          "Retry order");
    }

    Peer failing = new Peer();
    snapshot = failing.read(true);
    require(snapshot.recoveryAttempted && snapshot.successes == 0, "Persistent failure");
    require(
        "Unavailable".equals(snapshot.battery) && snapshot.firmware.isEmpty(), "Invented status");
    require(
        snapshot.errors.size() == CHECKS && snapshot.values.isEmpty(), "Missing failure detail");
    require(!failing.read(false).recoveryAttempted && failing.announcements == 1, "Session guard");
    require(failing.queries.size() == 3 * CHECKS, "Extra retries");

    Peer disabled = new Peer();
    require(!disabled.read(false).recoveryAttempted && disabled.announcements == 0, "Demo gate");
    Peer lost = new Peer();
    lost.closeOnRead = true;
    require(!lost.read(true).recoveryAttempted && lost.queries.size() == 1, "Retried lost link");
    Peer interrupted = new Peer();
    interrupted.closeOnVersion = true;
    require(
        interrupted.read(true).recoveryAttempted && interrupted.queries.size() == CHECKS,
        "Retried after version exchange disconnected");
    System.out.println("PeerReadoutTest passed");
  }
}
