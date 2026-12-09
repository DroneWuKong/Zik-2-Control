"""Desktop device settings, reported playback and stock firmware information."""
import os
import queue
import shutil
import subprocess
import sys
import threading
import tkinter as tk
from tkinter import filedialog, messagebox, ttk
import webbrowser

from device_controls import DISPLAY_MISSING, POWER_MINUTES, checked_name, installed_voice


STOCK_GUIDE = "https://github.com/DroneWuKong/Zik-2-Control/blob/main/docs/stock-205-update.md"
ON_OFF = {True: "On", False: "Off", None: DISPLAY_MISSING}
POWER_LABELS = {n: (f"{n} minutes" if n else "Never") for n in POWER_MINUTES}


def open_sound_settings():
    if sys.platform == "win32":
        os.startfile("ms-settings:sound")
        return
    desktop = os.environ.get("XDG_CURRENT_DESKTOP", "").lower()
    options = [
        ("gnome", ("gnome-control-center", "sound")),
        ("kde", ("kcmshell6", "kcm_pulseaudio")),
        ("kde", ("kcmshell5", "kcm_pulseaudio")),
        ("cinnamon", ("cinnamon-settings", "sound")),
        ("mate", ("mate-volume-control",)),
    ]
    commands = [command for key, command in options if key in desktop]
    commands += [("pavucontrol",)]
    env = os.environ.copy()
    if getattr(sys, "frozen", False):
        original = env.pop("LD_LIBRARY_PATH_ORIG", None)
        if original is None:
            env.pop("LD_LIBRARY_PATH", None)
        else:
            env["LD_LIBRARY_PATH"] = original
    for command in commands:
        program = shutil.which(command[0])
        if program:
            subprocess.Popen([program, *command[1:]], env=env, start_new_session=True)
            return
    raise OSError("Open your desktop’s sound settings and select the Zik under output devices.")


def copyable_report(key, report, simulated):
    # The stock image checker recognizes these original Android report headers.
    if key == "firmware":
        prefix = "Demo headset\n" if simulated else ""
        return f"{prefix}Installed software\n{report}\n\nZik 2 Control Desktop"
    origin = "Simulated headset" if simulated else "Physical headset"
    return f"Zik 2 Control Desktop · {key.title()}\n{origin}\n{report}"


class DevicePanel(ttk.Frame):
    def __init__(self, parent, submit):
        super().__init__(parent, padding=8)
        self.submit = submit
        self.connected = False
        self.simulated = False
        self.pending = None
        self.settings = {}
        self.reports = {}
        self.columnconfigure(0, weight=1)
        self.pages = ttk.Notebook(self)
        self.pages.grid(row=0, column=0, sticky="nsew")
        self.settings_page = self.page("Settings")
        self.playback_page = self.page("Playback")
        self.firmware_page = self.page("Firmware")
        self.message = tk.StringVar()
        ttk.Label(self, textvariable=self.message, wraplength=480).grid(row=1, column=0, sticky="ew", pady=(7, 0))

        page = self.settings_page
        self.read_settings = ttk.Button(page, text="Read settings", command=self.refresh)
        self.read_settings.grid(row=0, column=0, columnspan=3, sticky="w", pady=(0, 8))
        ttk.Label(page, text="Bluetooth name").grid(row=1, column=0, sticky="w", padx=(0, 8))
        self.name = ttk.Entry(page, width=22)
        self.name.grid(row=1, column=1, sticky="ew")
        self.rename_btn = ttk.Button(page, text="Rename", command=self._rename)
        self.rename_btn.grid(row=1, column=2, padx=(6, 0))
        self.name.bind("<Return>", lambda _: self._rename())
        self.fields = {}
        for row, (key, label, choices) in enumerate((
            ("auto", "Bluetooth auto-connect", ("Off", "On")),
            ("power", "Auto power off", tuple(POWER_LABELS.values())),
            ("caller", "Spoken caller ID", ("Off", "On")),
            ("travel", "Wired travel mode", ("Off", "On")),
        ), 2):
            ttk.Label(page, text=label).grid(row=row, column=0, sticky="w", padx=(0, 8), pady=4)
            box = ttk.Combobox(page, values=choices, width=17, state="readonly")
            box.grid(row=row, column=1, columnspan=2, sticky="ew", pady=4)
            box.bind("<<ComboboxSelected>>", lambda _, k=key: self._choice(k))
            self.fields[key] = box
        self.voice = tk.StringVar()
        ttk.Label(page, text="Caller voice pack").grid(row=6, column=0, sticky="w")
        ttk.Label(page, textvariable=self.voice).grid(row=6, column=1, columnspan=2, sticky="w")

        self.report_text = {}
        self.copy_btn = {}
        self.read_playback = self.report_page(self.playback_page, "playback", "Read playback")
        self.audio_btn = ttk.Button(self.playback_page, text="System sound settings", command=self._audio_settings)
        self.audio_btn.grid(row=2, column=0, columnspan=3, sticky="w", pady=(10, 0))

        self.read_firmware = self.report_page(self.firmware_page, "firmware", "Read firmware")
        self.noise_btn = ttk.Button(self.firmware_page, text="Read headset noise", command=lambda: self._request("noise"))
        self.noise_btn.grid(row=2, column=0, sticky="w", pady=(8, 0))
        self.noise_value = tk.StringVar()
        ttk.Label(self.firmware_page, textvariable=self.noise_value, wraplength=340).grid(
            row=2, column=1, columnspan=2, sticky="w", padx=6, pady=(8, 0))
        stock = ttk.LabelFrame(self.firmware_page, text="Stock Zik 2.0 firmware", padding=8)
        stock.grid(row=3, column=0, columnspan=3, sticky="ew", pady=(10, 0))
        ttk.Button(stock, text="2.05 update guide", command=self._guide).grid(row=0, column=0, sticky="w")
        self.check_btn = ttk.Button(stock, text="Verify local .plf file", command=self._check_stock)
        self.check_btn.grid(row=0, column=1, sticky="w", padx=5)
        self.stock_status = tk.StringVar()
        ttk.Label(stock, textvariable=self.stock_status, wraplength=460, justify="left").grid(
            row=1, column=0, columnspan=2, sticky="w")
        self.connection_changed(False)

    def page(self, label):
        page = ttk.Frame(self.pages, padding=10)
        page.columnconfigure(1, weight=1)
        self.pages.add(page, text=label)
        return page

    def report_page(self, page, key, button_text):
        read = ttk.Button(page, text=button_text, command=lambda: self._request(key))
        read.grid(row=0, column=0, sticky="w")
        self.copy_btn[key] = ttk.Button(page, text="Copy report", command=lambda: self._copy(key))
        self.copy_btn[key].grid(row=0, column=2, sticky="e")
        var = tk.StringVar()
        self.report_text[key] = var
        ttk.Label(page, textvariable=var, wraplength=460, justify="left").grid(
            row=1, column=0, columnspan=3, sticky="w", pady=(9, 0))
        return read

    def _request(self, key, value=None):
        if self.connected and not self.pending:
            action = "device." + key
            if self.submit(action, value) is not False:
                self.pending = action
                self.message.set("Waiting for the headset…")
                self._buttons()

    def refresh(self):
        self._request("settings")

    def on_show(self):
        if self.connected and not self.settings:
            self.refresh()

    def _rename(self):
        try:
            name = checked_name(self.name.get())
        except ValueError as exc:
            self.message.set(str(exc))
            return
        if name != self.settings.get("name"):
            self._request("name", name)

    def _choice(self, key):
        label = self.fields[key].get()
        if key == "power":
            value = next((n for n, text in POWER_LABELS.items() if text == label), None)
        else:
            value = {"On": True, "Off": False}.get(label)
        self._paint_settings()
        if value is None or value == self.settings.get(key):
            return
        if key == "travel" and value and not messagebox.askyesno(
            "Enter wired travel mode?",
            "The headset will disconnect Bluetooth and disable the touch panel. "
            "Use the audio cable for playback. To leave travel mode, reconnect manually in your computer’s Bluetooth settings.",
            parent=self, default="no",
        ):
            return
        self._request(key, value)

    def connection_changed(self, connected):
        self.connected = connected
        self.pending = None
        self.settings.clear()
        self.reports.clear()
        self.noise_value.set("")
        self._paint_settings()
        for var in self.report_text.values():
            var.set("")
        self.message.set("" if connected else "Connect a headset to read its settings.")
        self._buttons()

    def _paint_settings(self):
        self.name.configure(state="normal")
        self.name.delete(0, "end")
        if self.settings.get("name") is not None:
            self.name.insert(0, self.settings["name"])
        self.voice.set(self.settings.get("voice") or (DISPLAY_MISSING if self.settings else "—"))
        for key, box in self.fields.items():
            value = self.settings.get(key)
            table = POWER_LABELS if key == "power" else ON_OFF
            box.set(table.get(value, DISPLAY_MISSING) if self.settings else "")
        self._buttons()

    def _buttons(self):
        ready = self.connected and not self.pending
        for widget in (self.read_settings, self.read_playback, self.read_firmware, self.noise_btn):
            widget.configure(state="normal" if ready else "disabled")
        can_rename = ready and self.settings.get("name") is not None
        for widget in (self.name, self.rename_btn):
            widget.configure(state="normal" if can_rename else "disabled")
        for key, box in self.fields.items():
            available = self.settings.get(key) is not None
            if key == "caller" and not self.settings.get(key):
                available = available and installed_voice(self.settings.get("voice"))
            box.configure(state="readonly" if ready and available else "disabled")
        for key, btn in self.copy_btn.items():
            btn.configure(state="normal" if key in self.reports else "disabled")

    def render(self, action, result):
        key = action.removeprefix("device.")
        self.pending = None
        if key == "settings":
            self.settings = dict(result)
            self._paint_settings()
            self.message.set("Headset settings updated." if any(v is not None for v in result.values())
                             else "The headset returned no readable device settings.")
        elif key in self.report_text:
            report = "\n".join(f"{label}    {val if val is not None and val != '' else DISPLAY_MISSING}"
                               for label, val in result.items())
            self.reports[key] = report
            self.report_text[key].set(report)
            self.message.set("Readings updated.")
        elif key == "noise":
            self.noise_value.set("  ·  ".join(f"{k}  {v} (raw)" for k, v in result.items())
                                 if result else "No noise reading reported.")
            self.message.set("")
        else:
            self.settings[key] = result
            self._paint_settings()
            self.message.set("Travel mode acknowledged. Reconnect in Bluetooth settings to return."
                             if key == "travel" and result else "The headset confirmed the change.")
        self._buttons()

    def command_failed(self, action, message):
        self.pending = None
        key = action.removeprefix("device.")
        if key in self.report_text:
            self.reports.pop(key, None)
            self.report_text[key].set("")
        elif key == "noise":
            self.noise_value.set(DISPLAY_MISSING)
        elif key == "settings":
            self.settings.clear()
        elif key in self.settings:
            self.settings[key] = None
        self._paint_settings()
        self.message.set(str(message))

    def _copy(self, key):
        report = self.reports.get(key)
        if report is not None:
            self.clipboard_clear()
            self.clipboard_append(copyable_report(key, report, self.simulated))
            self.message.set("Report copied.")

    def _audio_settings(self):
        try:
            open_sound_settings()
        except OSError as exc:
            self.message.set(str(exc))

    def _guide(self):
        if not webbrowser.open(STOCK_GUIDE):
            self.message.set("Update guide: " + STOCK_GUIDE)

    def _check_stock(self):
        path = filedialog.askopenfilename(parent=self, title="Verify stock Zik 2.05 firmware",
                                          filetypes=[("Headset firmware", "*.plf"), ("All files", "*")])
        if not path:
            return
        self.check_btn.configure(state="disabled")
        self.stock_status.set("Checking file…")
        result = queue.SimpleQueue()

        def verify():
            try:
                from desktop_stock import check_stock
                result.put(check_stock(path))
            except (ValueError, OSError) as exc:
                result.put(str(exc))

        def finish():
            try:
                status = result.get_nowait()
            except queue.Empty:
                self.after(100, finish)
                return
            self.stock_status.set(status)
            self.check_btn.configure(state="normal")

        threading.Thread(target=verify, daemon=True).start()
        self.after(100, finish)
