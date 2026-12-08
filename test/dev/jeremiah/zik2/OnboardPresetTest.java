package dev.jeremiah.zik2;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Save acknowledgements and independent readback are separate pieces of evidence. */
public final class OnboardPresetTest {
  private static final String BASS = "80,180,900,2500,8000,0.8,1,1,1,0.8,3,0,0,0,0";
  private static final class Peer implements Headset.Link {
    final DemoLink demo = new DemoLink();
    final List<String> writes = new ArrayList<>();
    String firmware = "2.05", previous = "0", assigned = "21", after = "21", counter = "8";
    boolean readAfterFails, curveFails, declined, lost;
    int saves;

    public Map<String, String> get(String path, String tag) throws IOException {
      if (path.equals("/api/software/version/get")) return Collections.singletonMap("sip6", firmware);
      if (path.equals("/api/audio/preset/current/get")) {
        if (saves > 0 && readAfterFails) throw new IOException("read failed");
        return Collections.singletonMap("id", saves == 0 ? previous : after);
      }
      return demo.get(path, tag);
    }

    public void set(String path, String arg) throws IOException {
      writes.add(path);
      if (curveFails) throw new IOException();
      demo.set(path, arg);
    }

    public Map<String, String> saveNewPreset(String name) throws IOException {
      saves++;
      if (declined) throw new ZikProtocol.Rejected("rejected");
      if (lost) throw new IOException("ack lost");
      Map<String, String> response = new HashMap<>();
      response.put("id", assigned);
      response.put("counter", counter);
      return response;
    }
  }

  private static void check(boolean condition, String message) {
    if (!condition) throw new AssertionError(message);
  }

  private static void expectFailure(Peer peer, String name, String curve, boolean uncertain)
      throws IOException {
    try {
      OnboardPreset.create(peer, name, curve);
      throw new AssertionError("Expected creation to fail");
    } catch (IOException expected) {
      check((expected instanceof OnboardPreset.Unconfirmed) == uncertain, expected.getMessage());
    }
  }

  public static void main(String[] args) throws Exception {
    for (String version : new String[] {"2.01", "V2.05"}) {
      Peer p = new Peer();
      p.firmware = version;
      OnboardPreset.Receipt r = OnboardPreset.create(p, "Bass 205", BASS);
      check(r.id == 21 && r.active && r.counter == 8 && r.previous == 0 && p.saves == 1,
          "two independent observations");
      check(p.writes.size() == 2 && Parametric.ENDPOINT.equals(p.writes.get(0))
          && "/api/audio/equalizer/enabled/set".equals(p.writes.get(1)), "only curve and EQ staged");
    }
    Peer p = new Peer();
    p.firmware = "3.07";
    expectFailure(p, "ref", BASS, false);
    p.firmware = "2.05";
    expectFailure(p, "ref&id=2", BASS, false);
    expectFailure(p, "ref", "bad", false);
    p.previous = "???";
    expectFailure(p, "ref", BASS, false);
    check(p.writes.isEmpty() && p.saves == 0, "preflight failures performed writes");
    p.previous = "-1";
    p.curveFails = true;
    expectFailure(p, "ref", BASS, false);
    check(p.saves == 0, "could not stage EQ but saved");
    p = new Peer();
    p.lost = true;
    expectFailure(p, "ref", BASS, true);
    check(p.saves == 1, "retried ambiguous save");
    p = new Peer();
    p.declined = true;
    expectFailure(p, "ref", BASS, false);
    check(p.saves == 1, "retried rejection");
    for (String id : new String[] {null, "", "0", "-1", "8", "9999999999", "1B"}) {
      p = new Peer();
      p.previous = "8";
      p.assigned = id;
      expectFailure(p, "ref", BASS, true);
      check(p.saves == 1, "retried after unusable ID");
    }
    for (boolean missing : new boolean[] {true, false}) {
      p = new Peer();
      p.previous = "-1";
      p.after = "7";
      p.counter = null;
      p.readAfterFails = missing;
      OnboardPreset.Receipt r = OnboardPreset.create(p, "ref", BASS);
      check(r.id == 21 && !r.active && r.counter == -1 && r.previous == -1 && p.saves == 1,
          "save receipt should survive an independent read failure or mismatch");
    }
    DemoLink.PresetBank bank = new DemoLink.PresetBank();
    DemoLink first = new DemoLink(bank);
    int bassId = OnboardPreset.create(first, "Bass 205", BASS).id;
    int flatId = OnboardPreset.create(first, "Ref 205", Parametric.FLAT).id;
    check(bassId != flatId, "simulation did not allocate distinct IDs");
    DemoLink reconnected = new DemoLink(bank);
    PresetRecall recall = new PresetRecall(reconnected);
    check(recall.current() == flatId, "simulation lost active ID on reconnect");
    recall.activate(bassId);
    check(recall.current() == bassId && BASS.equals(bank.presets.get(bassId).get("parametric.draft")),
        "simulated recall lost stored curve");
    check(new PresetRecall(new DemoLink()).current() == 7, "isolated demo leaked test presets");
    System.out.println("Onboard preset creation, receipt verification and simulated reconnect passed");
  }
}
