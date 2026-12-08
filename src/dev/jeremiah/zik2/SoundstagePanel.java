package dev.jeremiah.zik2;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import java.util.Map;

/** Top-down diagram of the selected virtual speaker positions. */
final class SoundstagePanel extends LinearLayout {
  interface Pick {
    void select(String room, String angle, boolean enabled);
  }

  private String room, angle;
  private boolean active;
  private final Diagram diagram;
  private final TextView angleText;
  private final Pick change;

  SoundstagePanel(
      Context ctx, Map<String, String> state, boolean editable, Pick change, Pick apply) {
    super(ctx);
    this.change = change;
    room = state.get(Soundstage.ROOM.id);
    angle = state.get(Soundstage.ANGLE.id);
    active = "true".equals(state.get(Soundstage.ENABLED.id));
    setOrientation(VERTICAL);
    setPadding(dp(16), dp(14), dp(16), dp(14));
    setBackground(surface(0xff17212a, 14, 0xff314852));
    TextView title = text("Concert Hall soundstage", 21, 0xffedf2f6);
    title.setTypeface(Typeface.create("sans-serif-condensed-medium", 0));
    addView(title);
    if (!Soundstage.recognized(state)) {
      diagram = null;
      angleText = null;
      addView(text("Refresh the headset to read its room and speaker angle.", 14, 0xffb5c4cc));
      return;
    }
    diagram = new Diagram(ctx);
    addView(diagram, new LayoutParams(-1, dp(154)));
    Switch on = new Switch(ctx);
    on.setText("Concert Hall");
    on.setTextSize(15);
    on.setChecked(active);
    on.setTextColor(0xffedf2f6);
    on.setEnabled(editable);
    on.setMinHeight(dp(48));
    addView(on);
    on.setOnCheckedChangeListener(
        (b, checked) -> {
          active = checked;
          updated();
        });
    LinearLayout rooms = new LinearLayout(ctx);
    rooms.setGravity(Gravity.CENTER_VERTICAL);
    addView(rooms);
    rooms.addView(text("Room", 15, 0xffb5c4cc), new LayoutParams(0, -2, 1));
    Button roomButton = button(Headset.choiceFor(Soundstage.ROOM, room).label);
    roomButton.setEnabled(editable);
    rooms.addView(roomButton);
    roomButton.setOnClickListener(
        v -> {
          String[] labels = new String[Soundstage.ROOM.choices.size()];
          int chosen = -1;
          for (int i = 0; i < labels.length; i++) {
            Headset.Choice c = Soundstage.ROOM.choices.get(i);
            labels[i] = c.label;
            if (c.id.equals(room)) chosen = i;
          }
          new android.app.AlertDialog.Builder(ctx)
              .setTitle("Choose a room")
              .setSingleChoiceItems(
                  labels,
                  chosen,
                  (dialog, index) -> {
                    Headset.Choice selection = Soundstage.ROOM.choices.get(index);
                    room = selection.id;
                    roomButton.setText(selection.label);
                    updated();
                    dialog.dismiss();
                  })
              .setNegativeButton("Cancel", null)
              .show();
        });
    angleText = text("", 15, 0xffedf2f6);
    addView(angleText);
    SeekBar width = new SeekBar(ctx);
    width.setMin(0);
    width.setMax(Soundstage.ANGLE.choices.size() - 1);
    width.setProgress(Integer.parseInt(angle) / 30 - 1);
    width.setEnabled(editable);
    width.setMinimumHeight(dp(48));
    width.setContentDescription("Speaker angle");
    addView(width);
    width.setOnSeekBarChangeListener(
        new SeekBar.OnSeekBarChangeListener() {
          public void onProgressChanged(SeekBar b, int value, boolean fromUser) {
            if (fromUser) {
              angle = Soundstage.ANGLE.choices.get(value).id;
              updated();
            }
          }

          public void onStartTrackingTouch(SeekBar b) {}

          public void onStopTrackingTouch(SeekBar b) {}
        });
    Button send = button("Apply soundstage");
    send.setEnabled(editable);
    send.setBackground(surface(0xff65e0c2, 10, 0xff65e0c2));
    send.setTextColor(0xff09251e);
    send.setOnClickListener(v -> apply.select(room, angle, active));
    addView(send, new LayoutParams(-1, -2));
    bind();
  }

  private void updated() {
    bind();
    change.select(room, angle, active);
  }

  private void bind() {
    angleText.setText("Speaker angle   " + angle + "°");
    diagram.setContentDescription(
        Headset.choiceFor(Soundstage.ROOM, room).label + ", speaker angle " + angle + " degrees");
    diagram.invalidate();
  }

  private int dp(float v) {
    return Math.round(v * getResources().getDisplayMetrics().density);
  }

  private TextView text(String label, int size, int color) {
    TextView t = new TextView(getContext());
    t.setText(label);
    t.setTextSize(size);
    t.setTextColor(color);
    return t;
  }

  private Button button(String label) {
    Button b = new Button(getContext());
    b.setText(label);
    b.setAllCaps(false);
    b.setTextSize(15);
    b.setMinHeight(dp(48));
    b.setPadding(dp(13), dp(5), dp(13), dp(5));
    b.setBackgroundTintList(null);
    b.setBackground(surface(0xff243642, 9, 0xff405461));
    b.setTextColor(0xffedf2f6);
    return b;
  }

  private GradientDrawable surface(int color, int radius, int stroke) {
    GradientDrawable g = new GradientDrawable();
    g.setColor(color);
    g.setCornerRadius(dp(radius));
    g.setStroke(dp(1), stroke);
    return g;
  }

  private final class Diagram extends View {
    private final Paint brush = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path field = new Path();

    Diagram(Context c) {
      super(c);
    }

    private void pen(int color, float width) {
      brush.setColor(color);
      brush.setStrokeWidth(width);
      brush.setStyle(Paint.Style.STROKE);
      brush.setStrokeCap(Paint.Cap.ROUND);
    }

    private void ink(int color) {
      brush.setStyle(Paint.Style.FILL);
      brush.setColor(color);
    }

    @Override
    protected void onDraw(Canvas canvas) {
      super.onDraw(canvas);
      float scale = Math.min(getWidth() / 280f, getHeight() / 148f);
      if (scale <= 0) return;
      canvas.save();
      canvas.translate(getWidth() / 2f, (getHeight() - 148 * scale) / 2f + 119 * scale);
      canvas.scale(scale, scale);
      float radius =
          "silent".equals(room) ? 66 : "living".equals(room) ? 77 : "jazz".equals(room) ? 87 : 96;
      double half = Math.toRadians(Integer.parseInt(angle) / 2.0);
      float x = (float) Math.sin(half) * radius, y = -(float) Math.cos(half) * radius;
      pen(0xff354754, 0.8f);
      for (int r = 24; r <= 96; r += 24) canvas.drawArc(-r, -r, r, r, 180, 180, false, brush);
      canvas.drawLine(-107, 0, 107, 0, brush);
      canvas.drawLine(0, -104, 0, 0, brush);
      field.reset();
      field.moveTo(0, 0);
      field.lineTo(-x, y);
      field.arcTo(
          -radius,
          -radius,
          radius,
          radius,
          270 - Integer.parseInt(angle) / 2f,
          Integer.parseInt(angle),
          false);
      field.close();
      ink(active ? 0x3554d5be : 0x284b7486);
      canvas.drawPath(field, brush);
      int accent = active ? 0xff6ce1c4 : 0xffa7bcc7;
      pen(accent, 1.6f);
      canvas.drawLine(-x, y, 0, 0, brush);
      canvas.drawLine(x, y, 0, 0, brush);
      for (int direction : new int[] {-1, 1}) {
        float sx = direction * x;
        ink(0xff122029);
        canvas.drawRoundRect(sx - 8, y - 9, sx + 8, y + 9, 3, 3, brush);
        pen(accent, 1.4f);
        canvas.drawRoundRect(sx - 8, y - 9, sx + 8, y + 9, 3, 3, brush);
        ink(0xffeaf4f5);
        brush.setTypeface(Typeface.DEFAULT_BOLD);
        brush.setTextSize(10);
        brush.setTextAlign(Paint.Align.CENTER);
        canvas.drawText(direction < 0 ? "L" : "R", sx, y + 3.5f, brush);
      }
      ink(0xffd7eaf0);
      canvas.drawCircle(0, 0, 4.6f, brush);
      pen(0xff7b9ba7, 1);
      canvas.drawArc(-9, -9, 9, 9, 215, 110, false, brush);
      canvas.restore();
    }
  }
}
