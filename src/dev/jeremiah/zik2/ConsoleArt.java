package dev.jeremiah.zik2;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.SweepGradient;
import android.view.View;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Small vector controls and the measured charge dial used by the headphone dashboard. */
final class ConsoleArt {
  private static final int DEEP = 0xff0d1117;
  private static final int INNER = 0xff161d25;
  private static final int TRACK = 0xff202a34;
  private static final int INK = 0xffedf2f6;
  private static final int SLATE = 0xffa3b1be;
  private static final int MINT = 0xff65e0c2;

  static View icon(Context context, String name, int color) {
    return new Glyph(context, name, color);
  }

  static Dial dial(Context context) {
    return new Dial(context);
  }

  private ConsoleArt() {}

  private abstract static class ScaledView extends View {
    private final int preferredDp;
    final Paint brush = new Paint(Paint.ANTI_ALIAS_FLAG);
    final Path path = new Path();

    ScaledView(Context context, int preferredDp) {
      super(context);
      this.preferredDp = preferredDp;
      setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
      brush.setStrokeCap(Paint.Cap.ROUND);
      brush.setStrokeJoin(Paint.Join.ROUND);
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
      int size = Math.round(preferredDp * getResources().getDisplayMetrics().density);
      setMeasuredDimension(
          resolveSize(size + getPaddingLeft() + getPaddingRight(), widthSpec),
          resolveSize(size + getPaddingTop() + getPaddingBottom(), heightSpec));
    }

    void fit(Canvas canvas, float units) {
      float w = getWidth() - getPaddingLeft() - getPaddingRight();
      float h = getHeight() - getPaddingTop() - getPaddingBottom();
      float side = Math.max(0, Math.min(w, h));
      canvas.translate(getPaddingLeft() + (w - side) / 2, getPaddingTop() + (h - side) / 2);
      canvas.scale(side / units, side / units);
    }

    void stroke(int color, float width) {
      brush.setShader(null);
      brush.setStyle(Paint.Style.STROKE);
      brush.setColor(color);
      brush.setStrokeWidth(width);
    }

    void fill(int color) {
      brush.setShader(null);
      brush.setStyle(Paint.Style.FILL);
      brush.setColor(color);
    }

    void headphones(Canvas canvas) {
      path.rewind();
      path.moveTo(3, 15.5f);
      path.lineTo(3, 11.6f);
      path.cubicTo(3, 6.6f, 6.7f, 3, 12, 3);
      path.cubicTo(17.3f, 3, 21, 6.6f, 21, 11.6f);
      path.lineTo(21, 15.5f);
      canvas.drawPath(path, brush);
      canvas.drawRoundRect(3, 12.6f, 7.4f, 20.4f, 1.8f, 1.8f, brush);
      canvas.drawRoundRect(16.6f, 12.6f, 21, 20.4f, 1.8f, 1.8f, brush);
    }
  }

  private static final class Glyph extends ScaledView {
    private final String name;
    private final int color;

    Glyph(Context context, String name, int color) {
      super(context, 24);
      this.name = name;
      this.color = color;
    }

    @Override
    protected void onDraw(Canvas canvas) {
      super.onDraw(canvas);
      canvas.save();
      fit(canvas, 24);
      stroke(color, 1.7f);
      path.rewind();
      switch (name) {
        case "sound":
          fader(canvas, 5, 8);
          fader(canvas, 12, 15);
          fader(canvas, 19, 10);
          break;
        case "headset":
          headphones(canvas);
          break;
        case "profiles":
          path.moveTo(3, 8);
          path.lineTo(12, 3.7f);
          path.lineTo(21, 8);
          path.lineTo(12, 12.3f);
          path.close();
          path.moveTo(3, 12);
          path.lineTo(12, 16.3f);
          path.lineTo(21, 12);
          path.moveTo(3, 16);
          path.lineTo(12, 20.3f);
          path.lineTo(21, 16);
          canvas.drawPath(path, brush);
          break;
        case "meter":
          canvas.drawLine(3, 10.6f, 3, 13.4f, brush);
          canvas.drawLine(7.5f, 7, 7.5f, 17, brush);
          canvas.drawLine(12, 3.5f, 12, 20.5f, brush);
          canvas.drawLine(16.5f, 7, 16.5f, 17, brush);
          canvas.drawLine(21, 10.6f, 21, 13.4f, brush);
          break;
        case "chevron":
          path.moveTo(9, 6.5f);
          path.lineTo(14.5f, 12);
          path.lineTo(9, 17.5f);
          canvas.drawPath(path, brush);
          break;
        case "battery":
          canvas.drawRoundRect(2.7f, 6.8f, 19.4f, 17.2f, 2.1f, 2.1f, brush);
          canvas.drawLine(21.4f, 10, 21.4f, 14, brush);
          break;
        case "bluetooth":
          path.moveTo(6.5f, 7);
          path.lineTo(17.6f, 16.9f);
          path.lineTo(11.5f, 21);
          path.lineTo(11.5f, 3);
          path.lineTo(17.6f, 7.1f);
          path.lineTo(6.5f, 17);
          canvas.drawPath(path, brush);
          break;
        case "refresh":
          canvas.drawArc(4.2f, 4.2f, 19.8f, 19.8f, 15, 307, false, brush);
          path.moveTo(19.1f, 3.8f);
          path.lineTo(19.1f, 8.4f);
          path.lineTo(14.6f, 8.4f);
          canvas.drawPath(path, brush);
          break;
        case "eq":
          path.moveTo(2.8f, 15.5f);
          path.cubicTo(5.7f, 15.5f, 5.8f, 7.3f, 9, 7.3f);
          path.cubicTo(12.2f, 7.3f, 12.5f, 16, 15.5f, 16);
          path.cubicTo(18.2f, 16, 18.3f, 10.6f, 21.2f, 10.6f);
          canvas.drawPath(path, brush);
          break;
        case "space":
          canvas.drawArc(3.1f, 3.1f, 20.9f, 20.9f, 205, 130, false, brush);
          canvas.drawArc(6.3f, 6.3f, 17.7f, 17.7f, 205, 130, false, brush);
          canvas.drawArc(3.1f, 3.1f, 20.9f, 20.9f, 25, 130, false, brush);
          canvas.drawArc(6.3f, 6.3f, 17.7f, 17.7f, 25, 130, false, brush);
          fill(color);
          canvas.drawCircle(12, 12, 1.45f, brush);
          break;
        case "plus":
          canvas.drawLine(5, 12, 19, 12, brush);
          canvas.drawLine(12, 5, 12, 19, brush);
          break;
        default:
          break;
      }
      canvas.restore();
    }

    private void fader(Canvas canvas, int x, int y) {
      canvas.drawLine(x, 4, x, y - 2.2f, brush);
      canvas.drawLine(x, y + 2.2f, x, 20, brush);
      canvas.drawRoundRect(x - 2.1f, y - 1.7f, x + 2.1f, y + 1.7f, 0.9f, 0.9f, brush);
    }
  }

  static final class Dial extends ScaledView {
    private static final int CENTER = 54;
    private static final float TRACK_RADIUS = 40.5f;
    private static final Pattern PERCENT = Pattern.compile("^(?:Battery\\s+)?(\\d{1,3})%");
    private final SweepGradient arc =
        new SweepGradient(
            CENTER, CENTER, new int[] {0xff5ecfc6, 0xff5fbbc7, 0xff60ccd1, MINT, 0xff5ecfc6}, null);
    private int level = -1;

    Dial(Context context) {
      super(context, 108);
    }

    void setBattery(String reading) {
      int next = -1;
      if (reading != null) {
        Matcher match = PERCENT.matcher(reading.trim());
        if (match.find()) {
          int percent = Integer.parseInt(match.group(1));
          if (percent <= 100) next = percent;
        }
      }
      if (next != level) {
        level = next;
        invalidate();
      }
    }

    @Override
    protected void onDraw(Canvas canvas) {
      super.onDraw(canvas);
      canvas.save();
      fit(canvas, 108);
      fill(DEEP);
      canvas.drawCircle(CENTER, CENTER, 51, brush);
      stroke(TRACK, 0.8f);
      canvas.drawCircle(CENTER, CENTER, 50.5f, brush);
      drawTicks(canvas);
      stroke(TRACK, 3.2f);
      canvas.drawCircle(CENTER, CENTER, TRACK_RADIUS, brush);
      if (level > 0) {
        stroke(Color.WHITE, 3.2f);
        brush.setShader(arc);
        float sweep = level * 3.6f;
        canvas.drawArc(
            CENTER - TRACK_RADIUS,
            CENTER - TRACK_RADIUS,
            CENTER + TRACK_RADIUS,
            CENTER + TRACK_RADIUS,
            -90,
            sweep,
            false,
            brush);
      }
      fill(INNER);
      canvas.drawCircle(CENTER, CENTER, 34.8f, brush);
      stroke(0xff2b3a46, 0.8f);
      canvas.drawCircle(CENTER, CENTER, 34.8f, brush);
      canvas.save();
      canvas.translate(CENTER - 24, CENTER - 23.2f);
      canvas.scale(2, 2);
      stroke(INK, 1.42f);
      headphones(canvas);
      canvas.restore();
      canvas.restore();
    }

    private void drawTicks(Canvas canvas) {
      canvas.save();
      for (int i = 0; i < 50; i++) {
        boolean major = i % 5 == 0;
        boolean lit = level > i * 2;
        int color = lit ? (major ? MINT : 0xff4f928b) : (major ? SLATE : 0xff41505c);
        stroke(color, major ? 1.35f : 0.85f);
        canvas.drawLine(CENTER, 6.5f, CENTER, major ? 10.8f : 8.9f, brush);
        canvas.rotate(7.2f, CENTER, CENTER);
      }
      canvas.restore();
    }
  }
}
