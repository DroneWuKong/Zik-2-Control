package dev.jeremiah.zik2;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class FirmwareInfoTest {
  private static final class Peer implements Headset.Link {
    final List<String> reads = new ArrayList<>();
    final Map<String, String> software = new HashMap<>(),
        preset = new HashMap<>(),
        volume = new HashMap<>();
    boolean declineVolume, failSoftware;

    public Map<String, String> get(String endpoint, String tag) throws IOException {
      reads.add(endpoint + " " + tag);
      switch (endpoint) {
        case "/api/software/version/get":
          if (failSoftware) throw new IOException("private details in transport message");
          return software;
        case "/api/audio/preset/current/get":
          return preset;
        case "/api/audio/volume/get":
          if (declineVolume) throw new ZikProtocol.Rejected("private details in rejection");
          return volume;
        default:
          throw new AssertionError(endpoint);
      }
    }

    public void set(String path, String arg) {
      throw new AssertionError("Unexpected firmware write");
    }

    public void action(String path) {
      throw new AssertionError("Unexpected firmware action");
    }
  }

  private static void shows(String report, String text) {
    if (!report.contains(text)) throw new AssertionError("Missing " + text + " in " + report);
  }

  private static void omits(String report, String text) {
    if (report.contains(text)) throw new AssertionError("Unexpected " + text + " in " + report);
  }

  public static void main(String[] args) {
    Peer peer = new Peer();
    peer.software.put("sip6", " 2.01 ");
    peer.software.put("pic", "3");
    peer.software.put("tts", "en-GB");
    peer.software.put("version", "2.05");
    peer.software.put("serial", "private serial");
    peer.preset.put("id", "7");
    peer.volume.put("value", "364");
    String report = FirmwareInfo.read(peer).report();
    if (!peer.reads.equals(
        Arrays.asList(
            "/api/software/version/get software",
            "/api/audio/preset/current/get preset",
            "/api/audio/volume/get volume"))) throw new AssertionError(peer.reads);
    shows(report, "Main firmware   2.01");
    shows(report, "PIC firmware   3");
    shows(report, "Voice pack   en-GB");
    shows(report, "newer Zik 2 release, 2.05");
    shows(report, "Active ID   7");
    shows(report, "Headset volume (raw)\n364");
    omits(report, "%");
    omits(report, "private");

    peer.software.remove("sip6");
    peer.software.remove("pic");
    peer.software.put("tts", "none");
    peer.preset.put("id", "-1");
    peer.declineVolume = true;
    report = FirmwareInfo.read(peer).report();
    shows(report, "Main firmware   2.05");
    shows(report, "Matches Parrot");
    shows(report, "PIC firmware   Not reported");
    shows(report, "Voice pack   None");
    shows(report, "returned −1");
    shows(report, "Headset declined this query");
    omits(report, "private");
    peer.failSoftware = true;
    peer.preset.put("id", "004");
    peer.declineVolume = false;
    peer.volume.clear();
    report = FirmwareInfo.read(peer).report();
    shows(report, "Installed software\nCould not read");
    shows(report, "Active ID   4");
    shows(report, "Headset volume (raw)\nNot reported");

    peer.failSoftware = false;
    peer.software.put("sip6", "private title");
    peer.software.put("pic", "AA:BB:CC");
    peer.software.put("tts", "track\nprivate");
    peer.preset.put("id", "2147483648");
    peer.volume.put("value", "4294967296");
    report = FirmwareInfo.read(peer).report();
    shows(report, "Active ID   Unrecognized format");
    shows(report, "Headset volume (raw)\nUnrecognized format");
    omits(report, "private");
    omits(report, "AA:BB");
    omits(report, "Parrot lists");
    peer.volume.put("value", "-1");
    shows(FirmwareInfo.read(peer).report(), "Headset volume (raw)\nUnavailable");
    peer.volume.put("value", "0");
    shows(FirmwareInfo.read(peer).report(), "Headset volume (raw)\n0");
    peer.volume.put("value", "4294967295");
    shows(FirmwareInfo.read(peer).report(), "Headset volume (raw)\n4294967295");
    System.out.println(
        "Firmware inspector passed read-only sequence, installed versions, raw volume, errors and"
            + " redaction");
  }
}
