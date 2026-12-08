package dev.jeremiah.zik2;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Exact metadata matching for locally stored profiles. Pure Java for hardware-free verification.
 */
final class SmartRules {
  // Descending precedence breaks ties between rules with the same number of conditions.
  static final String[] FIELDS = {"title", "album", "artist", "genre"};
  static final String[] LABELS = {"Title", "Album", "Artist", "Genre"};

  static String clean(String value) {
    return value == null ? "" : value.trim();
  }

  private static String normalized(String value) {
    return Normalizer.normalize(clean(value), Normalizer.Form.NFC).toLowerCase(Locale.ROOT);
  }

  static final class Rule {
    final String profile;
    final List<String> conditions;
    private final List<String> keys;
    private final int rank;

    Rule(String profile, List<String> values) {
      this.profile = clean(profile);
      if (this.profile.isEmpty() || values.size() != FIELDS.length)
        throw new IllegalArgumentException("Choose a sound profile and enter a matching field.");
      List<String> display = new ArrayList<>();
      List<String> normalized = new ArrayList<>();
      int mask = 0;
      for (String value : values) {
        display.add(clean(value));
        String key = normalized(value);
        normalized.add(key);
        mask = (mask << 1) | (key.isEmpty() ? 0 : 1);
      }
      if (mask == 0) throw new IllegalArgumentException("Enter at least one matching field.");
      conditions = Collections.unmodifiableList(display);
      keys = Collections.unmodifiableList(normalized);
      rank = Integer.bitCount(mask) * 16 + mask;
    }

    boolean sameConditions(Rule other) {
      return keys.equals(other.keys);
    }

    boolean matches(Map<String, String> track) {
      for (int i = 0; i < FIELDS.length; i++)
        if (!keys.get(i).isEmpty() && !keys.get(i).equals(normalized(track.get(FIELDS[i]))))
          return false;
      return true;
    }

    String description() {
      List<String> labels = new ArrayList<>();
      for (int i = 0; i < FIELDS.length; i++)
        if (!conditions.get(i).isEmpty()) labels.add(LABELS[i] + " · " + conditions.get(i));
      return String.join(" / ", labels);
    }
  }

  static Rule match(List<Rule> rules, Map<String, String> track, Set<String> profiles) {
    Rule best = null;
    for (Rule rule : rules)
      if (profiles.contains(rule.profile)
          && (best == null || rule.rank > best.rank)
          && rule.matches(track)) best = rule;
    return best;
  }

  /** Remembers which playing track was handled; poll failures and pauses leave it intact. */
  static final class Playback {
    private String[] lastTrack;
    private boolean handled;
    private boolean suppressNextObservation;

    void manualChange() {
      handled = true;
      if (lastTrack == null) suppressNextObservation = true;
    }

    void reset() {
      lastTrack = null;
      handled = false;
      suppressNextObservation = false;
    }

    String nextProfile(List<Rule> rules, Map<String, String> track, Set<String> profiles) {
      String playing = normalized(track.get("playing"));
      if (!playing.equals("true") && !playing.equals("1")) return null;
      String[] observation = new String[FIELDS.length];
      boolean hasMetadata = false;
      for (int i = 0; i < FIELDS.length; i++) {
        observation[i] = normalized(track.get(FIELDS[i]));
        if (!observation[i].isEmpty()) hasMetadata = true;
      }
      if (!hasMetadata) return null;
      if (lastTrack == null || differentTrack(lastTrack, observation)) {
        lastTrack = observation;
        handled = suppressNextObservation;
        suppressNextObservation = false;
      } else {
        // Some players send artist, album or title after their first report.
        for (int i = 0; i < observation.length; i++)
          if (!observation[i].isEmpty()) lastTrack[i] = observation[i];
      }
      if (handled) return null;
      Rule matched = match(rules, track, profiles);
      if (matched == null) return null;
      handled = true;
      return matched.profile;
    }

    private static boolean differentTrack(String[] previous, String[] current) {
      boolean comparable = false;
      // Title, album and artist identify a track. Genre is a fallback for a sparse player.
      for (int i = 0; i < FIELDS.length - 1; i++) {
        if (previous[i].isEmpty() || current[i].isEmpty()) continue;
        if (!previous[i].equals(current[i])) return true;
        comparable = true;
      }
      int genre = FIELDS.length - 1;
      return !comparable
          && !previous[genre].isEmpty()
          && !current[genre].isEmpty()
          && !previous[genre].equals(current[genre]);
    }
  }

  private SmartRules() {}
}
