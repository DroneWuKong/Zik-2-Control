package dev.jeremiah.zik2;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.text.InputType;
import android.view.Gravity;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

/** Editing is local. Only the explicit apply action delegates a write to the current session. */
final class ParametricEditor {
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

    int padding = Math.round(16 * context.getResources().getDisplayMetrics().density);
    LinearLayout content = new LinearLayout(context);
    content.setPadding(padding, padding / 2, padding, padding / 2);
    content.setOrientation(LinearLayout.VERTICAL);
    ScrollView scroll = new ScrollView(context);
    scroll.addView(content);
    TextView note = new TextView(context);
    String origin = saved ? "Showing your saved draft." : "Start with a flat curve.";
    note.setText(
        origin
            + (demo
                ? " Changes stay in the demo."
                : " The Zik 2 accepts a full curve. Its current band values are unavailable."));
    content.addView(note);

    LinearLayout headers = row(context, content);
    for (String label : new String[] {"Band", "Hz", "Q", "dB"}) {
      TextView text = new TextView(context);
      text.setText(label);
      text.setGravity(Gravity.CENTER);
      text.setTypeface(Typeface.DEFAULT_BOLD);
      headers.addView(text, cell(label.equals("Band") ? 0.65f : 1f));
    }

    EditText[][] fields = new EditText[Parametric.BANDS][3];
    for (int band = 0; band < fields.length; band++) {
      LinearLayout line = row(context, content);
      TextView index = new TextView(context);
      index.setText(Integer.toString(band + 1));
      index.setGravity(Gravity.CENTER);
      line.addView(index, cell(0.65f));
      for (int field = 0; field < 3; field++) {
        EditText input = new EditText(context);
        String[] names = {"frequency in Hz", "quality factor", "gain in dB"};
        input.setContentDescription("Band " + (band + 1) + " " + names[field]);
        int type = InputType.TYPE_CLASS_NUMBER;
        if (field > 0) type |= InputType.TYPE_NUMBER_FLAG_DECIMAL;
        if (field == 2) type |= InputType.TYPE_NUMBER_FLAG_SIGNED;
        input.setInputType(type);
        input.setSingleLine(true);
        input.setGravity(Gravity.CENTER);
        input.setTextSize(16);
        input.setSelectAllOnFocus(true);
        input.setText(template[band][field]);
        fields[band][field] = input;
        line.addView(input, cell(1f));
      }
    }
    TextView range = new TextView(context);
    range.setText("20–20,000 Hz   ·   Q 0.3–4   ·   −12 to +12 dB");
    content.addView(range);

    AlertDialog dialog =
        new AlertDialog.Builder(context)
            .setTitle("Five-band parametric EQ")
            .setView(scroll)
            .setNeutralButton("Save draft", null)
            .setNegativeButton("Cancel", null)
            .setPositiveButton(demo ? "Apply in demo" : "Apply", null)
            .create();
    dialog.setOnShowListener(
        ignored -> {
          dialog
              .getButton(AlertDialog.BUTTON_NEUTRAL)
              .setOnClickListener(v -> submit(context, fields, prefs, deviceKey, dialog, null));
          dialog
              .getButton(AlertDialog.BUTTON_POSITIVE)
              .setOnClickListener(v -> submit(context, fields, prefs, deviceKey, dialog, apply));
        });
    dialog.show();
    if (dialog.getWindow() != null) {
      dialog
          .getWindow()
          .setSoftInputMode(
              WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN
                  | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
    }
  }

  private static LinearLayout row(Context context, LinearLayout parent) {
    LinearLayout row = new LinearLayout(context);
    row.setGravity(Gravity.CENTER_VERTICAL);
    parent.addView(row);
    return row;
  }

  private static LinearLayout.LayoutParams cell(float weight) {
    return new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, weight);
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
