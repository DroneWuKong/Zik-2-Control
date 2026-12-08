package dev.jeremiah.zik2;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.util.TypedValue;
import android.view.View;

/** Displays entered band centers on a logarithmic frequency axis and a linear gain axis. */
final class BandPlot extends View {
  private static final int[] GRID = {20, 50, 100, 200, 500, 1000, 2000, 5000, 10000, 20000};
  private static final int[] LINES = {-12, -6, 0, 6, 12};
  private static final int[] LABEL_FREQUENCIES = {20, 100, 1000, 20000};
  private static final String[] LABELS = {"20 Hz", "100", "1k", "20k Hz"};
  private static final Typeface DIGITS = Typeface.create("sans-serif-medium", Typeface.NORMAL);
  private final Paint pen = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final float[] hz = new float[Parametric.BANDS];
  private final float[] gain = new float[Parametric.BANDS];
  private int focused = -1;

  BandPlot(Context context) {
    super(context);
    java.util.Arrays.fill(hz, Float.NaN);
    setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
  }

  void setBand(int band, String frequency, String level) {
    hz[band] = read(frequency, 20f, 20000f);
    gain[band] = read(level, -12f, 12f);
    if (hz[band] != Math.rint(hz[band])) hz[band] = Float.NaN;
    StringBuilder desc = new StringBuilder("Band positions");
    for (int i = 0; i < hz.length; i++) {
      if (displayable(i))
        desc.append(". Band ")
            .append(i + 1)
            .append(", ")
            .append((int) hz[i])
            .append(" hertz, ")
            .append(gain[i])
            .append(" decibels");
    }
    setContentDescription(desc.toString());
    invalidate();
  }

  void focusBand(int band) {
    focused = band;
    invalidate();
  }

  private boolean displayable(int band) {
    return Float.isFinite(hz[band]) && Float.isFinite(gain[band]);
  }

  private static float read(String input, float min, float max) {
    try {
      float value = Float.parseFloat(input.trim().replace(',', '.'));
      return value >= min && value <= max ? value : Float.NaN;
    } catch (NumberFormatException err) {
      return Float.NaN;
    }
  }

  private float dp(float value) {
    return value * getResources().getDisplayMetrics().density;
  }

  private float sp(float value) {
    return TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_SP, value, getResources().getDisplayMetrics());
  }

  private float x(float frequency, float left, float right) {
    return left + (float) (Math.log10(frequency / 20.0) / 3.0) * (right - left);
  }

  private float y(float level, float top, float bottom) {
    return top + (12f - level) / 24f * (bottom - top);
  }

  @Override
  protected void onDraw(Canvas canvas) {
    super.onDraw(canvas);
    int w = getWidth(), h = getHeight();
    pen.setTypeface(DIGITS);
    pen.setTextSize(sp(10));
    float left = dp(6) + pen.measureText("−12 dB") + dp(10),
        right = w - dp(17),
        top = dp(14),
        bottom = h - dp(13) - pen.getTextSize();
    if (right <= left || bottom <= top) return;
    pen.setTextAlign(Paint.Align.RIGHT);
    for (int level : LINES) {
      float y = y(level, top, bottom);
      pen.setColor(level == 0 ? 0xff4b696d : 0xff26323d);
      pen.setStrokeWidth(dp(level == 0 ? 1.3f : 0.8f));
      canvas.drawLine(left, y, right, y, pen);
      if (level % 12 == 0) {
        pen.setColor(0xffa3b1be);
        String label = level == 12 ? "+12 dB" : level == -12 ? "−12 dB" : "0";
        canvas.drawText(label, left - dp(7), y - (pen.ascent() + pen.descent()) / 2, pen);
      }
    }
    pen.setColor(0xff26323d);
    pen.setStrokeWidth(dp(.7f));
    for (int f : GRID) {
      float x = x(f, left, right);
      canvas.drawLine(x, top, x, bottom, pen);
    }
    pen.setColor(0xffa3b1be);
    for (int i = 0; i < LABELS.length; i++) {
      pen.setTextAlign(
          i == 0
              ? Paint.Align.LEFT
              : i == LABELS.length - 1 ? Paint.Align.RIGHT : Paint.Align.CENTER);
      canvas.drawText(LABELS[i], x(LABEL_FREQUENCIES[i], left, right), h - dp(3), pen);
    }
    for (int i = 0; i < hz.length; i++)
      if (displayable(i) && i != focused) marker(canvas, i, left, right, top, bottom);
    if (focused >= 0 && displayable(focused)) marker(canvas, focused, left, right, top, bottom);
  }

  private void marker(Canvas canvas, int band, float left, float right, float top, float bottom) {
    float px = x(hz[band], left, right), py = y(gain[band], top, bottom);
    float radius = Math.max(dp(8f), sp(9) * .75f);
    if (band == focused) {
      pen.setColor(0xffd9fff2);
      canvas.drawCircle(px, py, radius + dp(3), pen);
    }
    pen.setColor(0xff65e0c2);
    canvas.drawCircle(px, py, radius, pen);
    pen.setColor(0xff082b25);
    pen.setTextSize(sp(10));
    pen.setTextAlign(Paint.Align.CENTER);
    canvas.drawText(Integer.toString(band + 1), px, py - (pen.ascent() + pen.descent()) / 2, pen);
  }
}
