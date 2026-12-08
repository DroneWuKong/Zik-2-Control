package dev.jeremiah.zik2;

import android.app.Activity;
import android.app.AlertDialog;
import android.text.InputType;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Toast;
import java.io.IOException;

final class DeviceToolsUi {
  interface Job {
    String run() throws IOException;
  }

  interface Done {
    void accept(String result);
  }

  interface Host {
    void run(String progress, Job job, Done done, boolean enteringTravel);

    void renamed(String name);
  }

  private final Activity owner;
  private final HeadsetInspector model;
  private final Host host;

  private DeviceToolsUi(Activity owner, HeadsetInspector model, Host host) {
    this.owner = owner;
    this.model = model;
    this.host = host;
  }

  static void show(Activity owner, HeadsetInspector model, Host host) {
    DeviceToolsUi ui = new DeviceToolsUi(owner, model, host);
    ui.dialog()
        .setTitle("Headset tools")
        .setItems(
            new String[] {"Rename headphones", "Spoken caller ID", "Wired travel mode"},
            (d, which) -> {
              switch (which) {
                case 0:
                  ui.rename();
                  break;
                case 1:
                  ui.callerId();
                  break;
                case 2:
                  ui.travel();
                  break;
              }
            })
        .setNegativeButton("Close", null)
        .show();
  }

  private AlertDialog.Builder dialog() {
    int style = owner.getResources().getIdentifier("ZikDialog", "style", owner.getPackageName());
    return new AlertDialog.Builder(
        owner, style == 0 ? android.R.style.Theme_Material_Dialog_Alert : style);
  }

  private void rename() {
    host.run(
        "Reading headset name…",
        model::friendlyName,
        name -> {
          LinearLayout group = new LinearLayout(owner);
          int pad = Math.round(22 * owner.getResources().getDisplayMetrics().density);
          group.setPadding(pad, pad / 2, pad, 0);
          EditText field = new EditText(owner);
          field.setHint("Bluetooth name");
          field.setContentDescription("Bluetooth name");
          field.setTextColor(0xffedf2f6);
          field.setHintTextColor(0xffa3b1be);
          field.setSingleLine(true);
          field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
          field.setText(name);
          field.setSelectAllOnFocus(true);
          group.addView(field, new LinearLayout.LayoutParams(-1, -2));
          AlertDialog edit =
              dialog()
                  .setTitle("Rename headphones")
                  .setView(group)
                  .setPositiveButton("Rename", null)
                  .setNegativeButton("Cancel", null)
                  .show();
          edit.getButton(AlertDialog.BUTTON_POSITIVE)
              .setOnClickListener(
                  v -> {
                    String requested = field.getText().toString();
                    try {
                      HeadsetInspector.checkedName(requested);
                    } catch (IllegalArgumentException invalid) {
                      field.setError(invalid.getMessage());
                      return;
                    }
                    edit.dismiss();
                    if (requested.equals(name)) return;
                    host.run(
                        "Updating headset name…",
                        () -> model.rename(requested),
                        actual -> {
                          host.renamed(actual);
                          toast("Headphones renamed to " + actual);
                        },
                        false);
                  });
        },
        false);
  }

  private void callerId() {
    host.run(
        "Reading caller announcements…",
        () -> {
          boolean active = model.callerAnnouncements();
          String language = model.voicePack();
          return (active ? "on" : "off") + "\n" + language;
        },
        reply -> {
          String[] info = reply.split("\n", 2);
          boolean active = "on".equals(info[0]);
          String pack = info[1];
          boolean installed = HeadsetInspector.installedVoice(pack);
          String message =
              installed
                  ? "Voice language: " + pack + "\nAnnouncements are " + (active ? "on." : "off.")
                  : "The headphones did not report an installed caller voice pack.";
          AlertDialog.Builder choose =
              dialog()
                  .setTitle("Spoken caller ID")
                  .setMessage(message)
                  .setNegativeButton("Close", null);
          if (active || installed)
            choose.setPositiveButton(
                active ? "Turn off" : "Turn on",
                (d, w) ->
                    host.run(
                        "Changing caller announcements…",
                        () -> model.setCallerAnnouncements(!active) ? "on" : "off",
                        state -> toast("Caller announcements " + state),
                        false));
          choose.show();
        },
        false);
  }

  private void travel() {
    host.run(
        "Reading travel mode…",
        () -> Boolean.toString(model.travelMode()),
        value -> {
          boolean active = Boolean.parseBoolean(value);
          AlertDialog.Builder prompt =
              dialog().setTitle("Wired travel mode").setNegativeButton("Cancel", null);
          if (active) {
            prompt
                .setMessage("The headphones report that wired travel mode is on.")
                .setPositiveButton(
                    "Turn off",
                    (d, w) ->
                        host.run(
                            "Leaving travel mode…",
                            () -> {
                              model.setTravelMode(false);
                              return "Travel mode off";
                            },
                            this::toast,
                            false));
          } else {
            prompt
                .setMessage(
                    "Turning this on disconnects Bluetooth and disables the headset touch panel."
                        + " Use the audio cable to listen. To leave travel mode, reconnect manually"
                        + " from your phone’s Bluetooth settings.")
                .setPositiveButton(
                    "Enter travel mode",
                    (d, w) ->
                        host.run(
                            "Entering travel mode…",
                            () -> {
                              model.setTravelMode(true);
                              return "Travel mode command acknowledged";
                            },
                            this::toast,
                            true));
          }
          prompt.show();
        },
        false);
  }

  private void toast(String message) {
    Toast.makeText(owner, message, Toast.LENGTH_SHORT).show();
  }
}
