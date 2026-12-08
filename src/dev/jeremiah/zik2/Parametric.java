package dev.jeremiah.zik2;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.Comparator;

/** Wire representation of a full Zik 2 parametric-EQ write. */
final class Parametric {
  static final int BANDS = 5;
  static final String ENDPOINT = "/api/audio/param_equalizer/value/set";
  // Flat editing template from the original Zik 2 app's PresetConfig.
  static final String FLAT = "70,381,960,2419,11000,0.3,0.8,1,0.8,0.3,0,0,0,0,0";

  private Parametric() {}

  static String[][] rows(String wire) {
    String[] numbers = wire.split(",", -1);
    if (numbers.length != BANDS * 3) throw new IllegalArgumentException("Invalid five-band draft");
    String[][] rows = new String[BANDS][3];
    for (int band = 0; band < BANDS; band++) {
      for (int field = 0; field < 3; field++) rows[band][field] = numbers[field * BANDS + band];
    }
    return rows;
  }

  /** Each input row contains frequency in Hz, Q, and gain in dB. */
  static String encode(String[][] rows) {
    if (rows == null || rows.length != BANDS)
      throw new IllegalArgumentException("Enter all five bands");
    BigDecimal[][] values = new BigDecimal[BANDS][3];
    for (int band = 0; band < BANDS; band++) {
      if (rows[band] == null || rows[band].length != 3)
        throw new IllegalArgumentException("Incomplete band");
      values[band][0] = number(rows[band][0], band, 0, "Frequency", "20", "20000");
      if (values[band][0].scale() > 0)
        throw new InvalidField(band, 0, "Enter a whole number of Hz");
      values[band][1] = number(rows[band][1], band, 1, "Q", "0.3", "4");
      values[band][2] = number(rows[band][2], band, 2, "Gain", "-12", "12");
    }
    // The original app sends bands in ascending frequency; move each band's Q and gain with it.
    Arrays.sort(values, Comparator.comparing(row -> row[0]));
    StringBuilder wire = new StringBuilder();
    for (int field = 0; field < 3; field++) {
      for (BigDecimal[] band : values) {
        if (wire.length() != 0) wire.append(',');
        wire.append(band[field].toPlainString());
      }
    }
    return wire.toString();
  }

  private static BigDecimal number(
      String text, int band, int field, String name, String min, String max) {
    String input = text == null ? "" : text.trim().replace(',', '.');
    if (!input.matches("[+-]?(?:[0-9]{1,5}(?:\\.[0-9]{0,2})?|\\.[0-9]{1,2})")) {
      throw new InvalidField(band, field, "Enter " + name + " from " + min + " to " + max);
    }
    BigDecimal value = new BigDecimal(input).stripTrailingZeros();
    if (value.compareTo(new BigDecimal(min)) < 0 || value.compareTo(new BigDecimal(max)) > 0) {
      throw new InvalidField(band, field, name + " must be from " + min + " to " + max);
    }
    return value;
  }

  static final class InvalidField extends IllegalArgumentException {
    final int band;
    final int field;

    InvalidField(int band, int field, String message) {
      super(message);
      this.band = band;
      this.field = field;
    }
  }
}
