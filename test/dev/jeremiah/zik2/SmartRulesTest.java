package dev.jeremiah.zik2;

import java.util.*;

public final class SmartRulesTest {
  private static SmartRules.Rule rule(
      String profile, String title, String album, String artist, String genre) {
    return new SmartRules.Rule(profile, Arrays.asList(title, album, artist, genre));
  }

  private static Map<String, String> track(
      String state, String title, String album, String artist, String genre) {
    Map<String, String> m = new HashMap<>();
    m.put("playing", state);
    String[] values = {title, album, artist, genre};
    for (int i = 0; i < values.length; i++) m.put(SmartRules.FIELDS[i], values[i]);
    return m;
  }

  private static void eq(Object result, Object expected) {
    if (!Objects.equals(result, expected))
      throw new AssertionError("Expected " + expected + ", got " + result);
  }

  public static void main(String[] unused) throws Exception {
    SmartRules.Rule artist = rule("artist", "", "", "Northline", "");
    SmartRules.Rule title = rule("title", "Night drive", "", "", "");
    SmartRules.Rule combo = rule("combo", "", "Night signals", "Northline", "");
    SmartRules.Rule genre = rule("genre", "", "", "", "Electronic");
    List<SmartRules.Rule> rules = Arrays.asList(genre, artist, title, combo);
    Set<String> profiles = new HashSet<>(Arrays.asList("genre", "artist", "title", "combo"));
    Map<String, String> song =
        track("true", " Night Drive ", "Night signals", "NORTHLINE", "Electronic");
    eq(SmartRules.match(rules, song, profiles), combo);
    eq(SmartRules.match(Arrays.asList(genre, artist, title), song, profiles), title);
    eq(SmartRules.match(Arrays.asList(genre, title, artist), song, profiles), title);
    eq(
        SmartRules.match(Arrays.asList(artist), track("true", "a", "", "North", ""), profiles),
        null);
    eq(
        rule("artist", "", "", "Björk", "").matches(track("true", "", "", "  BJO\u0308RK", "")),
        true);
    eq(SmartRules.match(rules, Collections.emptyMap(), profiles), null);
    eq(artist.sameConditions(rule("other", "", "", " northline ", "")), true);
    try {
      rule("p", " ", "", "", "");
      throw new AssertionError("Empty rule");
    } catch (IllegalArgumentException expected) {
    }
    Set<String> existing = new HashSet<>(Arrays.asList("artist", "genre"));
    eq(SmartRules.match(rules, song, existing), artist);

    SmartRules.Playback monitor = new SmartRules.Playback();
    eq(monitor.nextProfile(rules, song, profiles), "combo");
    eq(monitor.nextProfile(rules, song, profiles), null);
    eq(monitor.nextProfile(rules, track("false", "x", "", "Northline", ""), profiles), null);
    eq(monitor.nextProfile(rules, track(null, "x", "", "Northline", ""), profiles), null);
    eq(monitor.nextProfile(rules, track("true", "", "", "", ""), profiles), null);
    eq(monitor.nextProfile(rules, song, profiles), null);
    eq(monitor.nextProfile(rules, track("1", "Second", "", "Northline", ""), profiles), "artist");
    eq(
        monitor.nextProfile(rules, track("1", "Second", "New album", "Northline", ""), profiles),
        null);
    monitor.reset();
    eq(monitor.nextProfile(rules, track("1", "", "", "Northline", ""), profiles), "artist");
    eq(
        monitor.nextProfile(
            rules,
            track("true", "First title", "Night signals", "Northline", "Electronic"),
            profiles),
        null);
    monitor.manualChange();
    eq(
        monitor.nextProfile(rules, track("true", "First title", "", "Northline", ""), profiles),
        null);
    eq(
        monitor.nextProfile(rules, track("true", "Next title", "", "Northline", ""), profiles),
        "artist");
    monitor.reset();
    monitor.manualChange();
    eq(monitor.nextProfile(rules, song, profiles), null);
    eq(monitor.nextProfile(rules, song, profiles), null);
    eq(
        monitor.nextProfile(rules, track("true", "New song", "", "Northline", ""), profiles),
        "artist");

    DemoLink demo = new DemoLink();
    demo.setDemoTrack(song);
    eq(demo.get("/api/audio/track/metadata/get", "metadata").get("title"), " Night Drive ");
    System.out.println(
        "Smart rule matching, precedence, partial metadata, manual override and demo tracks"
            + " passed");
  }
}
