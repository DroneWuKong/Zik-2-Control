package dev.jeremiah.zik2;

import android.app.AlertDialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Stages a two-dimensional EQ position and delegates only an explicit Apply to the session. */
final class SoundWheelView extends LinearLayout {
  interface Gains {
    float[] at(int radius, int angle);
  }

  interface Change {
    void at(int radius, int angle);
  }

  private static final int MINT = 0xff65e0c2;
  private static final int INK = 0xffedf2f6;
  private static final int MUTED = 0xffa3b1be;
  private static final int LINE = 0xff31404c;
  private static final int SURFACE = 0xff161d25;
  private static final int DARK = 0xff10171e;
  private static final String[] DIRECTIONS = {
    "Treble", "Upper mids", "Mids", "Bass", "Bass + treble", "Scoop"
  };
  private static final String[] FREQUENCIES = {"70 Hz", "381 Hz", "960 Hz", "2.42 kHz", "11 kHz"};
  private static final int[] COLORS = {
    0xff73bacd, 0xff8eabc8, 0xffaaa6c7, 0xffc3a394, 0xffadad8c, 0xff86b7a7
  };
  private static final Typeface MEDIUM = Typeface.create("sans-serif-medium", Typeface.NORMAL);

  private final Gains gains;
  private final Change changed;
  private final Wheel wheel;
  private final Button position;
  private final TextView[] levels = new TextView[5];
  private final Button reset;
  private int radius;
  private int angle;
  private final boolean editable;

  SoundWheelView(
      Context context,
      int radius,
      int angle,
      boolean enabled,
      Gains gains,
      Change changed,
      Change apply) {
    super(context);
    this.gains = gains;
    this.changed = changed;
    this.editable = enabled;
    setOrientation(VERTICAL);
    setPadding(dp(14), dp(8), dp(14), dp(14));
    setBackground(shape(SURFACE, LINE, 14));
    LinearLayout heading = row(this);
    TextView title = label("Sound wheel", 20, INK);
    int font =
        getResources()
            .getIdentifier("barlow_semicondensed_semibold", "font", context.getPackageName());
    title.setTypeface(font == 0 ? MEDIUM : getResources().getFont(font));
    heading.addView(title, new LayoutParams(0, -2, 1));
    position = button("", false, this::editPosition);
    position.setTextSize(12);
    position.setTypeface(Typeface.MONOSPACE);
    position.setTextColor(0xffb7cec9);
    position.setBackground(
        new InsetDrawable(ripple(shape(0xff1c292e, 0xff34444a, 8)), 0, dp(8), 0, dp(8)));
    position.setPadding(dp(9), 0, dp(9), 0);
    int numericWidth = (int) Math.ceil(position.getPaint().measureText("100%  ·  359°")) + dp(22);
    position.setMinWidth(numericWidth);
    position.setMinimumWidth(numericWidth);
    heading.addView(position);
    wheel = new Wheel(context);
    addView(wheel, new LayoutParams(-1, -2));
    GainStrip strip = new GainStrip(context);
    addView(strip, new LayoutParams(-1, -2));
    strip.setPadding(dp(2), dp(7), dp(2), dp(8));
    strip.setBackground(shape(DARK, 0, 8));
    for (int i = 0; i < levels.length; i++) {
      LinearLayout cell = new LinearLayout(context);
      cell.setOrientation(VERTICAL);
      cell.setGravity(Gravity.CENTER);
      strip.first.addView(cell, new LayoutParams(0, -2, 1));
      TextView frequency = label(FREQUENCIES[i], 11, MUTED);
      frequency.setGravity(Gravity.CENTER);
      cell.addView(frequency, new LayoutParams(-1, -2));
      levels[i] = label("", 13, INK);
      levels[i].setGravity(Gravity.CENTER);
      levels[i].setTypeface(MEDIUM);
      cell.addView(levels[i], new LayoutParams(-1, -2));
    }
    LinearLayout actions = new LinearLayout(context);
    actions.setGravity(Gravity.CENTER_VERTICAL);
    LayoutParams actionsLayout = new LayoutParams(-1, -2);
    actionsLayout.topMargin = dp(12);
    addView(actions, actionsLayout);
    reset = button("Flat", false, () -> select(0, 0, true));
    actions.addView(reset, new LayoutParams(0, -2, 1));
    if (apply == null) {
      actions.setVisibility(GONE);
    } else {
      Button send = button("Apply tuning", true, () -> apply.at(this.radius, this.angle));
      LayoutParams sendLayout = new LayoutParams(0, -2, 1.7f);
      sendLayout.leftMargin = dp(8);
      actions.addView(send, sendLayout);
      send.setEnabled(enabled);
    }
    position.setEnabled(enabled);
    wheel.setEnabled(enabled);
    setEnabled(enabled);
    select(radius, angle, false);
  }

  int getRadiusValue() {
    return radius;
  }

  int getAngleValue() {
    return angle;
  }

  private void select(int nextRadius, int nextAngle, boolean notify) {
    nextRadius = Math.max(0, Math.min(100, nextRadius));
    nextAngle = nextRadius == 0 ? 0 : Math.floorMod(nextAngle, 360);
    if (notify && (nextRadius == radius && nextAngle == angle || !editable)) return;
    radius = nextRadius;
    angle = nextAngle;
    String coordinates = radius + "%  ·  " + angle + "°";
    position.setText(coordinates);
    position.setContentDescription(
        "Edit wheel position, " + radius + " percent, " + angle + " degrees");
    wheel.setContentDescription(
        radius == 0
            ? "Sound wheel, flat"
            : "Sound wheel, " + DIRECTIONS[((angle + 30) / 60) % 6] + ", " + coordinates);
    float[] bands = gains.at(radius, angle);
    for (int i = 0; i < bands.length; i++) {
      float gain = bands[i];
      String number = gain == (int) gain ? Integer.toString((int) gain) : Float.toString(gain);
      if (gain > 0f) number = "+" + number;
      String value = number.replace('-', '−') + " dB";
      levels[i].setText(value);
      levels[i].setTextColor(gain == 0f ? INK : MINT);
    }
    reset.setEnabled(editable && radius != 0);
    reset.setAlpha(reset.isEnabled() ? 1f : .55f);
    wheel.invalidate();
    if (notify) changed.at(radius, angle);
  }

  private void editPosition() {
    int style = getResources().getIdentifier("ZikDialog", "style", getContext().getPackageName());
    AlertDialog.Builder builder =
        style == 0
            ? new AlertDialog.Builder(getContext())
            : new AlertDialog.Builder(getContext(), style);
    LinearLayout content = new LinearLayout(builder.getContext());
    content.setOrientation(VERTICAL);
    content.setPadding(dp(24), dp(8), dp(24), 0);
    EditText strength = numberField(content, "Strength (0–100%)", radius);
    EditText direction = numberField(content, "Angle (0–359°)", angle);
    AlertDialog dialog =
        builder
            .setTitle("Wheel position")
            .setView(content)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Use position", null)
            .create();
    dialog.setOnShowListener(
        d ->
            dialog
                .getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(
                    v -> {
                      int r = value(strength);
                      int a = value(direction);
                      if (r < 0 || r > 100) {
                        strength.setError("Enter 0 to 100");
                        strength.requestFocus();
                      } else if (a < 0 || a >= 360) {
                        direction.setError("Enter 0 to 359");
                        direction.requestFocus();
                      } else {
                        select(r, a, true);
                        dialog.dismiss();
                      }
                    }));
    dialog.show();
  }

  private EditText numberField(LinearLayout parent, String name, int n) {
    TextView caption = label(name, 14, MUTED);
    parent.addView(caption);
    EditText input = new EditText(parent.getContext());
    input.setId(View.generateViewId());
    caption.setLabelFor(input.getId());
    input.setSingleLine(true);
    input.setInputType(InputType.TYPE_CLASS_NUMBER);
    input.setText(String.valueOf(n));
    input.setSelectAllOnFocus(true);
    parent.addView(input);
    return input;
  }

  private static int value(EditText input) {
    try {
      return Integer.parseInt(input.getText().toString().trim());
    } catch (NumberFormatException e) {
      return -1;
    }
  }

  private int dp(float value) {
    return Math.round(value * getResources().getDisplayMetrics().density);
  }

  private TextView label(String text, int size, int color) {
    TextView label = new TextView(getContext());
    label.setText(text);
    label.setTextSize(size);
    label.setTextColor(color);
    label.setIncludeFontPadding(false);
    return label;
  }

  private Button button(String name, boolean primary, Runnable action) {
    Button b = new Button(getContext());
    b.setAllCaps(false);
    b.setText(name);
    b.setTextSize(15);
    b.setTypeface(MEDIUM);
    b.setTextColor(primary ? 0xff062a24 : INK);
    b.setBackground(ripple(shape(primary ? MINT : 0xff202a34, primary ? 0 : LINE, 8)));
    b.setStateListAnimator(null);
    b.setMinWidth(0);
    b.setMinimumWidth(0);
    b.setMinHeight(dp(48));
    b.setMinimumHeight(dp(48));
    b.setPadding(dp(9), dp(5), dp(9), dp(5));
    b.setOnClickListener(v -> action.run());
    return b;
  }

  private GradientDrawable shape(int color, int stroke, int corner) {
    GradientDrawable result = new GradientDrawable();
    result.setColor(color);
    result.setCornerRadius(dp(corner));
    if (stroke != 0) result.setStroke(dp(1), stroke);
    return result;
  }

  private RippleDrawable ripple(GradientDrawable content) {
    return new RippleDrawable(ColorStateList.valueOf(0x33a5dfd3), content, null);
  }

  private LinearLayout row(LinearLayout parent) {
    LinearLayout line = new LinearLayout(getContext());
    line.setGravity(Gravity.CENTER_VERTICAL);
    parent.addView(line, new LayoutParams(-1, -2));
    return line;
  }

  /** Keep each frequency and its gain together as text and available width change. */
  private final class GainStrip extends LinearLayout {
    final LinearLayout first;
    private final LinearLayout second;

    GainStrip(Context context) {
      super(context);
      setOrientation(VERTICAL);
      first = row(this);
      second = row(this);
      second.setPadding(0, dp(9), 0, 0);
      second.setVisibility(GONE);
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
      int available = MeasureSpec.getSize(widthSpec) - getPaddingLeft() - getPaddingRight();
      TextView frequency = (TextView) ((LinearLayout) first.getChildAt(0)).getChildAt(0);
      // Use the widest possible value so changing gain cannot rearrange the strip mid-drag.
      float widest =
          Math.max(
              frequency.getPaint().measureText("2.42 kHz"),
              levels[0].getPaint().measureText("−12.5 dB"));
      boolean split =
          MeasureSpec.getMode(widthSpec) != MeasureSpec.UNSPECIFIED
              && available < (Math.ceil(widest) + dp(4)) * levels.length;
      if (split != (second.getChildCount() > 0)) {
        LinearLayout from = split ? first : second;
        LinearLayout to = split ? second : first;
        for (int i = 0; i < 2; i++) {
          View cell = from.getChildAt(split ? 3 : 0);
          from.removeView(cell);
          to.addView(cell);
        }
        second.setVisibility(split ? VISIBLE : GONE);
      }
      super.onMeasure(widthSpec, heightSpec);
    }
  }

  private final class Wheel extends View {
    private final Paint pen = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF bounds = new RectF();
    private float cx, cy, span;
    private Shader shading;
    private int pointer = -1;

    Wheel(Context context) {
      super(context);
      setFocusable(true);
      setClickable(true);
      setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
      int width = resolveSize(dp(300), widthSpec);
      int height = Math.min(dp(226), width);
      setMeasuredDimension(width, resolveSize(height, heightSpec));
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
      cx = w / 2f;
      cy = h / 2f;
      span = Math.max(1, Math.min(w, h) / 2f - dp(12));
      bounds.set(cx - span, cy - span, cx + span, cy + span);
      shading =
          new RadialGradient(
              cx,
              cy,
              span,
              new int[] {0xff1c2a32, 0xff1b2630, 0xff17212a},
              new float[] {0f, .65f, 1f},
              Shader.TileMode.CLAMP);
    }

    private void color(int shade) {
      pen.setStyle(Paint.Style.FILL);
      pen.setColor(shade);
      pen.setShader(null);
    }

    private void stroke(int shade, float width) {
      color(shade);
      pen.setStyle(Paint.Style.STROKE);
      pen.setStrokeWidth(width * getResources().getDisplayMetrics().density);
    }

    @Override
    protected void onDraw(Canvas c) {
      super.onDraw(c);
      color(DARK);
      c.drawCircle(cx, cy, span + dp(4), pen);
      color(-1);
      pen.setShader(shading);
      c.drawCircle(cx, cy, span, pen);
      for (int i = 0; i < COLORS.length; i++) {
        int hue = COLORS[i];
        color(0x13000000 | (hue & 0x00ffffff));
        c.drawArc(bounds, -i * 60 - 30, 60, true, pen);
        stroke(0xb0000000 | hue & 0x00ffffff, 1.7f);
        c.drawArc(bounds, -i * 60 - 28.5f, 57f, false, pen);
      }
      stroke(0xff3a4a56, .65f);
      for (int ring = 1; ring <= 3; ring++) c.drawCircle(cx, cy, span * ring / 4f, pen);
      for (int i = 0; i < 60; i++) {
        double degrees = Math.PI * i / 30;
        float x = (float) Math.cos(degrees), y = (float) Math.sin(degrees);
        boolean major = i % 5 == 0;
        stroke(major ? 0xff799299 : 0xff4a5d68, major ? 1.1f : .7f);
        float rim = span - dp(3), end = rim - dp(major ? 5 : 2);
        c.drawLine(cx + x * rim, cy - y * rim, cx + x * end, cy - y * end, pen);
        if (i % 10 == 5) {
          stroke(0xff36444f, .75f);
          c.drawLine(cx + x * dp(7), cy - y * dp(7), cx + x * end, cy - y * end, pen);
        }
      }
      double a = Math.toRadians(angle);
      float x = cx + (float) Math.cos(a) * (radius * span / 100f);
      float y = cy - (float) Math.sin(a) * (radius * span / 100f);
      if (radius > 0) {
        stroke(0xff648e88, 1.1f);
        c.drawLine(cx, cy, x, y, pen);
      }
      color(0xff839c9e);
      c.drawCircle(cx, cy, dp(2), pen);
      drawLabels(c);
      color(0x4565e0c2);
      c.drawCircle(x, y, dp(12), pen);
      color(0xff0c2323);
      c.drawCircle(x, y, dp(8), pen);
      stroke(MINT, 2.2f);
      c.drawCircle(x, y, dp(7), pen);
      color(0xffe1fff6);
      c.drawCircle(x, y, dp(2), pen);
    }

    private void drawLabels(Canvas c) {
      pen.setTypeface(MEDIUM);
      pen.setTextAlign(Paint.Align.CENTER);
      float size =
          TypedValue.applyDimension(
              TypedValue.COMPLEX_UNIT_SP, 10.5f, getResources().getDisplayMetrics());
      pen.setTextSize(Math.min(size, span * .107f));
      for (int i = 0; i < DIRECTIONS.length; i++) {
        double a = Math.PI * i / 3;
        float x = cx + (float) Math.cos(a) * span * .68f;
        float y = cy - (float) Math.sin(a) * span * .69f;
        float baseline = y - (pen.ascent() + pen.descent()) / 2;
        String name = DIRECTIONS[i];
        stroke(0xff202c34, 2.6f);
        c.drawText(name, x, baseline, pen);
        color(0xffc5d1d7);
        c.drawText(name, x, baseline, pen);
      }
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
      if (!isEnabled()) return false;
      switch (e.getActionMasked()) {
        case MotionEvent.ACTION_DOWN:
          if (Math.hypot(e.getX() - cx, e.getY() - cy) > span + dp(10)) return false;
          pointer = e.getPointerId(0);
          getParent().requestDisallowInterceptTouchEvent(true);
          atPoint(e.getX(), e.getY());
          return true;
        case MotionEvent.ACTION_MOVE:
          int index = e.findPointerIndex(pointer);
          if (index >= 0) atPoint(e.getX(index), e.getY(index));
          return true;
        case MotionEvent.ACTION_POINTER_UP:
          if (e.getPointerId(e.getActionIndex()) == pointer) {
            int remaining = e.getActionIndex() == 0 ? 1 : 0;
            pointer = e.getPointerId(remaining);
          }
          return true;
        case MotionEvent.ACTION_UP:
          atPoint(e.getX(), e.getY());
          pointer = -1;
          getParent().requestDisallowInterceptTouchEvent(false);
          super.performClick();
          return true;
        case MotionEvent.ACTION_CANCEL:
          pointer = -1;
          getParent().requestDisallowInterceptTouchEvent(false);
          return true;
        default:
          return true;
      }
    }

    private void atPoint(float px, float py) {
      float dx = px - cx, dy = cy - py;
      double distance = Math.hypot(dx, dy);
      int r = distance <= dp(4) ? 0 : Math.min(100, (int) Math.round(distance * 100 / span));
      select(r, (int) Math.round(Math.toDegrees(Math.atan2(dy, dx))), true);
    }

    @Override
    public boolean performClick() {
      super.performClick();
      if (editable) editPosition();
      return true;
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent e) {
      if (isEnabled()) {
        switch (keyCode) {
          case KeyEvent.KEYCODE_DPAD_UP:
            select(radius + 1, angle, true);
            return true;
          case KeyEvent.KEYCODE_DPAD_DOWN:
            select(radius - 1, angle, true);
            return true;
          case KeyEvent.KEYCODE_DPAD_LEFT:
            select(Math.max(1, radius), angle + 1, true);
            return true;
          case KeyEvent.KEYCODE_DPAD_RIGHT:
            select(Math.max(1, radius), angle - 1, true);
            return true;
        }
      }
      return super.onKeyDown(keyCode, e);
    }
  }
}
