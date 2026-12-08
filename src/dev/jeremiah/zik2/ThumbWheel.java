package dev.jeremiah.zik2;

/** Maps an integer point on the Zik 2 tone wheel to its five original half-dB gains. */
public final class ThumbWheel {
  public static final int MAX_RADIUS = 100;
  public static final int ANGLES = 360;
  private static final int SECTOR_SIZE = 60;
  private static final int BANDS = 5;

  // Boundary gains at full radius, expressed in half-dB units for lossless arithmetic.
  private static final int[][] RIM = {
    {0, 0, 4, 7, 15},
    {-6, 6, 10, 8, 4},
    {0, 12, 9, 7, 2},
    {15, 6, 4, 0, 0},
    {12, 3, 0, 2, 9},
    {12, -8, 7, -2, 13}
  };

  // Fitting the 1.91 calibration at every radius gives a small adjustment to each
  // interpolated rim slope. F means zero, E means -1, G means +1, etc., in
  // units of 1/240 of a half-dB. The full-grid digest is checked in ThumbWheelTest.
  private static final String[] RIM_ADJUSTMENT = {
      // 0 to 59 degrees, low to high band.
      "FFFFFEFFFFEFFFFEFFFFEFFFFEDFFFEFDFFEFFDDFFFFFEDFDEEECEFEFFFF",
      "FFFFFFFFFFFFFFFFFFFFFFFFFFGFFFFFHFFFFFHHFFFFFFHFHGFGHGFFFFFF",
      "FFFFFFFFFFFGFFFFFFFFFFFFFFGGFFFFFGFFFFFFFFFFFFFFFGFFFFFFFGFF",
      "FFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFGFFFFFFFFFFFFFFFFFFFFFFFFFFF",
      "FFFFFFFFFFFFFFFFFFFFEFFFFEDFFFDFFEEFFDCFBCCFCFEFFAEDFFFBBDFA",
      // 60 to 119 degrees, low to high band.
      "FFFFFFFFFFFFFFFFFFFGFFFFFFFFFFFFFFFFFFFFFGFFHFFFIFFHHHHFFFFF",
      "FFFFFFFGFFFFFFFFFFFFFFFFFFFFFGFFFFFFFGFFFHFFFFHFFFFFHIGFHGHH",
      "FFFFFFFFFFFFFFFFFFFFFFFFFFFFFFEEFFFFFFFFFFFFFFFFFFEFFFFFFFFE",
      "FFFFFFFFFFFFFFFFFFFFFFFFFFFFFFEFFFEFFFFFEFFFFFFFFFFFFFFFEFFF",
      "FFFFFFFFFFFFFFFEFFFFEFFFFFFFFFEFFFFFFFFFFEFFFEFFFFFFFFFFFFFF",
      // 120 to 179 degrees, low to high band.
      "FFFFFFFFFFFFFFFFFFFFFFFFFFFHFHFIFFFJJIFFFFFIKFFFFJFHKJFMLFJL",
      "FFFFFEFFFFEFFFFEFFFFEDFFEEFFFFEFFFDEFFFFFDFFFEFCFFEFCFFEDFFE",
      "FFFEEFEFEFFFFFEFFFEFEFFFEEFFFDEFFEEEEEEFFFEFFFFFEFFFEFEDFFEF",
      "FFFFFFFFFFEFFFFFFFFFEDEFFFFEEFEDDFFFFDFFFFFCFDEECEECDCDCFFFF",
      "FFFFFFFFFFEFFFFEFFFFFFFFFFFFFFEFFFFEFFFFEEFFEEFFFFFFFFFFFFFF",
      // 180 to 239 degrees, low to high band.
      "FFFFFFFFFFEFFFFFFFFFEFFFFEFFFFEFFFEFFFFFEFFFFFFFFFEFFFDFFFEF",
      "FFFFFFFFFFEFFFFFFFFFEFFFFFFFFFEFFFFFFFEFFEFEFEFDFFEFFFFEFFFE",
      "FFFFFFFFFFEFFFFEFFFFFFFFFFFFFFEFFFFEDEFFFFFFEEFDDFEDEFFFFFFF",
      "FFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFF",
      "FFFFFFFFFGFFFFFFFGFFFFFFFFHGFFFFHFGFFHFGFFFFGHFGFGFGIHFFFGFG",
      // 240 to 299 degrees, low to high band.
      "FFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFF",
      "FFFFFEEFEFFEFFFFFFFFEFFEFFFFCFEDDCFDDDCFFFFDDFECBABBBBBFFFAB",
      "FFFFFFFFFFFFFFFFFFFFFFFHFFFFFFFHFFGFFHFFFGGFFFFHFFIGFFFIFFGF",
      "FFFFFEFFFFFFFFFEFFFFEFEFFFFFFFFFFFFFFFDEEEFFFEFEFFFFEFFEFDFF",
      "FFFFFFFFFFFFFFFFFGFFFFFFFFFFGFFFFFFFGFFFFGHFFFGFFFHFFFFFFHFF",
      // 300 to 359 degrees, low to high band.
      "FFFFFEFFFFEFEFFEFDFFFFFFFECFDFECFFFEBDBFFCFFCEFBAFEBDCCAAAFF",
      "FFFFFFFGFFFFFFFFFGFFFFFGHFFFFFFFGFFFIHFFHHFFFFFIHFFIGHHIIFFF",
      "FFFFFFFFFFEFFFFEFFFFEFFFFFFFFFEFFFFFFEFFEFFFFFFFFDEFFFFFFFEF",
      "FFFFFFFFFGFFFFFFFFHFFFFFFFFHHFFFIFFFIFFFFFIFHFGHHHFFJGIFIJJJ",
      "FFFFFFFFFFFFFFFFFFFFFFFGFFFFGFFFFFFFFFFFFGFFFFGFFFFFFFFGFFGF"
  };

  private ThumbWheel() {}

  public static float[] gains(int radius, int angle) {
    check(radius, angle);
    int sector = angle / SECTOR_SIZE;
    int step = angle % SECTOR_SIZE;
    int next = (sector + 1) % RIM.length;
    float[] result = new float[BANDS];
    for (int band = 0; band < BANDS; band++) {
      int slope = 4 * (RIM[sector][band] * (SECTOR_SIZE - step) + RIM[next][band] * step);
      slope += RIM_ADJUSTMENT[sector * BANDS + band].charAt(step) - 'F';
      int halfDecibels = Math.floorDiv(slope * radius + 12000, 24000);
      result[band] = halfDecibels / 2.0f;
    }
    return result;
  }

  public static String id(int radius, int angle) {
    check(radius, angle);
    return radius + "," + (radius == 0 ? 0 : angle);
  }

  /** Returns null for an unrecognized stored value. */
  public static int[] parse(String value) {
    if (value == null) return null;
    String[] axes = value.split(",", -1);
    if (axes.length != 2) return null;
    try {
      int radius = Integer.parseInt(axes[0]);
      int angle = Integer.parseInt(axes[1]);
      check(radius, angle);
      return new int[] {radius, radius == 0 ? 0 : angle};
    } catch (IllegalArgumentException malformed) {
      return null;
    }
  }

  static String argument(int radius, int angle) {
    StringBuilder out = new StringBuilder();
    for (float gain : gains(radius, angle)) out.append(gain).append(',');
    return out.append(id(radius, angle)).toString();
  }

  private static void check(int radius, int angle) {
    if (radius < 0 || radius > MAX_RADIUS || angle < 0 || angle >= ANGLES) {
      throw new IllegalArgumentException("Wheel needs a radius of 0–100 and an angle of 0–359°");
    }
  }
}
