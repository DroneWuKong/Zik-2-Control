package dev.jeremiah.zik2;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

public final class PresetRecallTest {
  private static final String CURRENT = "/api/audio/preset/current/get";

  private static class Peer implements Headset.Link {
    final List<String> requests = new ArrayList<>();
    String id = "71";
    boolean reject, readFails;

    public void activatePreset(int observed) throws IOException {
      requests.add("activate " + observed);
      if (reject) throw new IOException("Headset rejected the command");
    }

    public Map<String, String> get(String path, String tag) throws IOException {
      if (!CURRENT.equals(path) || !"preset".equals(tag)) throw new AssertionError(path);
      requests.add(CURRENT);
      if (readFails) throw new IOException("Read timed out");
      return id == null ? Collections.emptyMap() : Collections.singletonMap("id", id);
    }

    public void set(String path, String argument) {
      throw new AssertionError("Unexpected settings write: " + path);
    }

    void expect(String... wanted) {
      if (!requests.equals(Arrays.asList(wanted))) throw new AssertionError(requests);
      requests.clear();
    }
  }

  private interface Attempt {
    void run() throws IOException;
  }

  private static void fails(Attempt attempt) {
    try {
      attempt.run();
      throw new AssertionError("An unconfirmed recall was reported as successful");
    } catch (IOException expected) {
      // Explicit failure is part of the public model contract.
    }
  }

  public static void main(String[] args) throws Exception {
    Peer peer = new Peer();
    PresetRecall recall = new PresetRecall(peer);
    if (recall.current() != 71) throw new AssertionError();
    peer.expect(CURRENT);
    recall.activate(71);
    peer.expect("activate 71", CURRENT);
    fails(() -> recall.activate(0));
    fails(() -> recall.activate(-1));
    peer.expect();
    peer.reject = true;
    fails(() -> recall.activate(71));
    peer.expect("activate 71");
    peer.reject = false;
    for (String id : Arrays.asList(null, "", "-1", "0", "+71", "17x", "2147483648", "72")) {
      peer.id = id;
      fails(() -> recall.activate(71));
      peer.expect("activate 71", CURRENT);
    }
    peer.readFails = true;
    fails(() -> recall.activate(71));
    peer.expect("activate 71", CURRENT);
    PresetRecall demo = new PresetRecall(new DemoLink());
    demo.activate(demo.current());
    fails(() -> demo.activate(4));
    if (demo.current() != 7) throw new AssertionError("Wrong demo ID");
    System.out.println(
        "Headset preset recall passed typed activation, readback and missing-ID cases");
  }
}
