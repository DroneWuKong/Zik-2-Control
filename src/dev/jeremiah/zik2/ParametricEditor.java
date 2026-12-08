package dev.jeremiah.zik2;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

/** Editing is local. Only the explicit apply action delegates a write to the current session. */
final class ParametricEditor {
  private static final int BACKGROUND = 0xff0d1117;
  private static final int SURFACE = 0xff161d25;
  private static final int RAISED = 0xff202a34;
  private static final int BRIGHT = 0xffedf2f6;
  private static final int MUTED = 0xffa3b1be;
  private static final int ACCENT = 0xff65e0c2;
  private static final int BORDER = 0xff37444f;
  private static final String[] NAMES = {"frequency in Hz", "quality factor", "gain in dB"};
  private static final String[] FIELD_HEADINGS = {"Hz", "Q", "dB"};

  interface Apply {
    void curve(String argument);
  }

  static void show(Activity context, boolean demo, String deviceKey, Apply apply) {
    SharedPreferences prefs =
        context.getSharedPreferences(
            demo ? "parametric-demo" : "parametric-drafts", Context.MODE_PRIVATE);
    boolean saved = prefs.contains(deviceKey);
    String[][] template;
    try {
      String draft = prefs.getString(deviceKey, Parametric.FLAT);
      template = Parametric.rows(Parametric.encode(Parametric.rows(draft)));
    } catch (IllegalArgumentException ex) {
      saved = false;
      template = Parametric.rows(Parametric.FLAT);
    }

    int windowWidth =
        Math.min(
            dp(context, 540),
            context.getWindowManager().getCurrentWindowMetrics().getBounds().width()
                - dp(context, 20));
    int inset = dp(context, 16);
    float contentWidthDp =
        (windowWidth - inset * 2) / context.getResources().getDisplayMetrics().density;
    boolean compact = contentWidthDp / context.getResources().getConfiguration().fontScale < 244f;

    LinearLayout content = new LinearLayout(context);
    content.setOrientation(LinearLayout.VERTICAL);
    content.setPadding(inset, dp(context, 6), inset, dp(context, 12));
    content.setFocusableInTouchMode(true);
    ScrollView scroll = new ScrollView(context);
    scroll.setFillViewport(false);
    scroll.addView(content);

    TextView note =
        label(context, saved ? "Showing your saved draft." : "Start with a flat curve.", 14, MUTED);
    note.append(
        demo
            ? " Changes stay in the demo."
            : " The headphones accept the full curve. Individual bands cannot be read back.");
    content.addView(note);

    LinearLayout plotSurface = new LinearLayout(context);
    plotSurface.setOrientation(LinearLayout.VERTICAL);
    plotSurface.setPadding(dp(context, 8), dp(context, 10), dp(context, 8), dp(context, 8));
    plotSurface.setBackground(shape(context, BACKGROUND, BORDER, 1, 12));
    content.addView(plotSurface, underneath(context, 12));
    TextView heading = label(context, "Band positions", 14, BRIGHT);
    heading.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
    heading.setPadding(dp(context, 6), 0, 0, 0);
    plotSurface.addView(heading);
    BandPlot plot = new BandPlot(context);
    plotSurface.addView(plot, new LinearLayout.LayoutParams(-1, dp(context, compact ? 130 : 120)));

    if (!compact) {
      LinearLayout headings = row(context, content);
      headings.setPadding(0, dp(context, 8), 0, 0);
      TextView bandLabel = label(context, "Band", 12, MUTED);
      headings.addView(bandLabel, new LinearLayout.LayoutParams(dp(context, 40), -2));
      for (String field : FIELD_HEADINGS) {
        TextView column = label(context, field, 13, MUTED);
        column.setGravity(Gravity.CENTER);
        headings.addView(column, cell(context));
      }
    }

    EditText[][] fields = new EditText[Parametric.BANDS][3];
    for (int band = 0; band < fields.length; band++) {
      LinearLayout line = new LinearLayout(context);
      line.setGravity(Gravity.CENTER_VERTICAL);
      line.setOrientation(compact ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
      content.addView(line, underneath(context, compact ? 12 : 4));
      TextView index =
          label(context, compact ? "Band " + (band + 1) : Integer.toString(band + 1), 15, ACCENT);
      index.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
      index.setGravity(compact ? Gravity.START : Gravity.CENTER);
      if (compact) line.addView(index);
      else line.addView(index, new LinearLayout.LayoutParams(dp(context, 40), -2));
      for (int field = 0; field < 3; field++) {
        LinearLayout fieldRow = compact ? row(context, line) : line;
        if (compact) {
          String[] labels = {"Frequency (Hz)", "Quality factor (Q)", "Gain (dB)"};
          fieldRow.addView(label(context, labels[field], 14, MUTED), cell(context));
        }
        EditText input = makeField(context, band, field, template[band][field]);
        fieldRow.addView(input, cell(context));
        fields[band][field] = input;
      }
      final int n = band;
      TextWatcher update =
          new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

            public void onTextChanged(CharSequence s, int start, int before, int count) {
              plot.setBand(n, fields[n][0].getText().toString(), fields[n][2].getText().toString());
            }

            public void afterTextChanged(Editable s) {}
          };
      fields[band][0].addTextChangedListener(update);
      fields[band][2].addTextChangedListener(update);
      for (EditText input : fields[band])
        input.setOnFocusChangeListener((v, hasFocus) -> plot.focusBand(hasFocus ? n : -1));
      plot.setBand(band, template[band][0], template[band][2]);
    }
    content.addView(
        label(context, "20–20,000 Hz   ·   Q 0.3–4   ·   −12 to +12 dB", 13, MUTED),
        underneath(context, 10));

    AlertDialog dialog =
        new AlertDialog.Builder(context, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle("Five-band parametric EQ")
            .setView(scroll)
            .setNeutralButton("Save draft", null)
            .setNegativeButton("Cancel", null)
            .setPositiveButton(demo ? "Apply in demo" : "Apply", null)
            .create();
    dialog.setOnShowListener(
        ignored -> {
          Button applyButton = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
          Button cancelButton = dialog.getButton(AlertDialog.BUTTON_NEGATIVE);
          Button saveButton = dialog.getButton(AlertDialog.BUTTON_NEUTRAL);
          for (Button b : new Button[] {applyButton, cancelButton, saveButton}) {
            b.setAllCaps(false);
            b.setTextColor(b == cancelButton ? MUTED : ACCENT);
            b.setMinWidth(0);
          }
          saveButton.setOnClickListener(
              v -> submit(context, fields, prefs, deviceKey, dialog, null));
          applyButton.setOnClickListener(
              v -> submit(context, fields, prefs, deviceKey, dialog, apply));
        });
    dialog.show();
    Window window = dialog.getWindow();
    if (window != null) {
      window.setBackgroundDrawable(shape(context, SURFACE, BORDER, 1, 18));
      window.setLayout(windowWidth, WindowManager.LayoutParams.WRAP_CONTENT);
      window.setSoftInputMode(
          WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN
              | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
    }
    content.requestFocus();
  }

  private static EditText makeField(Context context, int band, int field, String initial) {
    EditText input = new EditText(context);
    input.setContentDescription("Band " + (band + 1) + " " + NAMES[field]);
    int type = InputType.TYPE_CLASS_NUMBER;
    if (field > 0) type |= InputType.TYPE_NUMBER_FLAG_DECIMAL;
    if (field == 2) type |= InputType.TYPE_NUMBER_FLAG_SIGNED;
    input.setInputType(type);
    input.setSingleLine(true);
    input.setImeOptions(
        band == Parametric.BANDS - 1 && field == 2
            ? EditorInfo.IME_ACTION_DONE
            : EditorInfo.IME_ACTION_NEXT);
    input.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
    input.setTextSize(16);
    input.setTextColor(BRIGHT);
    input.setGravity(Gravity.CENTER);
    input.setHighlightColor(0x6665e0c2);
    input.setSelectAllOnFocus(true);
    input.setMinHeight(dp(context, 48));
    input.setMinimumWidth(0);
    input.setMinWidth(0);
    input.setPadding(dp(context, 4), dp(context, 6), dp(context, 4), dp(context, 6));
    StateListDrawable background = new StateListDrawable();
    background.addState(
        new int[] {android.R.attr.state_focused}, shape(context, RAISED, ACCENT, 2, 8));
    background.addState(new int[0], shape(context, RAISED, BORDER, 1, 8));
    // A framework EditText's tint otherwise applies to the custom surface on some themes.
    input.setBackgroundTintList(null);
    input.setBackground(background);
    input.setText(initial);
    return input;
  }

  private static TextView label(Context context, String value, int size, int color) {
    TextView label = new TextView(context);
    label.setText(value);
    label.setTextColor(color);
    label.setTextSize(size);
    return label;
  }

  private static GradientDrawable shape(
      Context context, int fill, int border, int stroke, int radius) {
    GradientDrawable shape = new GradientDrawable();
    shape.setColor(fill);
    shape.setCornerRadius(dp(context, radius));
    shape.setStroke(dp(context, stroke), border);
    return shape;
  }

  private static int dp(Context c, int size) {
    return Math.round(size * c.getResources().getDisplayMetrics().density);
  }

  private static LinearLayout row(Context context, LinearLayout parent) {
    LinearLayout row = new LinearLayout(context);
    row.setGravity(Gravity.CENTER_VERTICAL);
    parent.addView(row);
    return row;
  }

  private static LinearLayout.LayoutParams underneath(Context context, int gap) {
    LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
    p.topMargin = dp(context, gap);
    return p;
  }

  private static LinearLayout.LayoutParams cell(Context context) {
    LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -2, 1);
    int g = dp(context, 2);
    p.setMargins(g, 0, g, 0);
    return p;
  }

  private static void submit(
      Activity context,
      EditText[][] fields,
      SharedPreferences prefs,
      String key,
      AlertDialog dialog,
      Apply apply) {
    String[][] rows = new String[Parametric.BANDS][3];
    for (int band = 0; band < rows.length; band++) {
      for (int field = 0; field < rows[band].length; field++) {
        rows[band][field] = fields[band][field].getText().toString();
      }
    }
    try {
      String argument = Parametric.encode(rows);
      prefs.edit().putString(key, argument).apply();
      dialog.dismiss();
      if (apply == null)
        Toast.makeText(context, "Draft saved on this phone", Toast.LENGTH_SHORT).show();
      else apply.curve(argument);
    } catch (Parametric.InvalidField invalid) {
      EditText input = fields[invalid.band][invalid.field];
      input.requestFocus();
      input.setError(invalid.getMessage());
    }
  }

  private ParametricEditor() {}
}
