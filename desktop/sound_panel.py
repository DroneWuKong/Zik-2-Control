"""Desktop sound wheel, parametric EQ, noise controls and Concert Hall editor."""
from hashlib import sha256
import math
from pathlib import Path
import tempfile
import tkinter as tk
from tkinter import ttk

from sound_controls import (ANGLES, CURVE, FEATURES, FLAT, GENTLE_BASS, REFERENCE, ROOMS,
                            WHEEL, canonical, curve_rows, encode_curve, wheel_gains, wheel_position)


DARK, LINE, MUTED, INK, MINT = "#101A21", "#34454E", "#AABBC3", "#EDF3F5", "#72E3CD"
DIRECTIONS = ("Treble", "Upper mids", "Mids", "Bass", "Bass + treble", "Scoop")
BAND_LABELS = ("70 Hz", "381 Hz", "960 Hz", "2.42 kHz", "11 kHz")


class SoundPanel(ttk.Frame):
    def __init__(self, parent, submit):
        super().__init__(parent, padding=10)
        self.submit = submit
        self.profile_dir = getattr(parent, "profile_dir", None)
        self.device_key = ""
        self.connected = False
        self.loaded = False
        self.controls = []
        self.choices = {}
        self.values = {}
        self.status = tk.StringVar(value="Connect to read headset settings.")
        self.columnconfigure(0, weight=1)
        self.rowconfigure(1, weight=1)
        header = ttk.Frame(self)
        header.grid(row=0, column=0, sticky="ew", pady=(0, 6))
        ttk.Label(header, textvariable=self.status, wraplength=410).pack(side="left", fill="x", expand=True)
        self.read_button = self.button(header, "Read sound settings", lambda: self._send("sound.read"))
        self.read_button.pack(side="right")
        tabs = ttk.Notebook(self)
        tabs.grid(row=1, column=0, sticky="nsew")
        wheel, bands, noise, stage = (ttk.Frame(tabs, padding=8) for _ in range(4))
        for title, page in (("Sound wheel", wheel), ("Five-band EQ", bands), ("Noise control", noise),
                            ("Concert Hall", stage)):
            tabs.add(page, text=title)
        self._build_wheel(wheel)
        self._build_bands(bands)
        for i, key in enumerate(("noise_enabled", "noise_mode", "noise_phone_mode")):
            self.choice(noise, key, i)
        noise.columnconfigure(1, weight=1)
        self._build_stage(stage)
        self.connection_changed(False)

    def button(self, parent, text, command, *, local=False):
        btn = ttk.Button(parent, text=text, command=command)
        if not local:
            self.controls.append((btn, "normal"))
        return btn

    def choice(self, parent, key, row, *, staged=False):
        spec = FEATURES[key]
        ttk.Label(parent, text=spec.label).grid(row=row, column=0, sticky="w", padx=(0, 12), pady=3)
        combo = ttk.Combobox(parent, state="readonly", values=tuple(spec.choices.values()), width=18)
        combo.grid(row=row, column=1, sticky="ew", pady=3)
        self.choices[key] = combo
        self.controls.append((combo, "readonly"))

        def choose(_event):
            if staged:
                self._draw_stage()
            else:
                requested = self.choice_value(key)
                # Retain the last read value until this particular write is confirmed.
                combo.set(spec.choices.get(self.values.get(key), "Unavailable"))
                self._send("sound.set", (key, requested))
        combo.bind("<<ComboboxSelected>>", choose)
        return combo

    def choice_value(self, key):
        label = self.choices[key].get()
        return next((k for k, v in FEATURES[key].choices.items() if v == label), "")

    def _build_wheel(self, page):
        page.columnconfigure(0, weight=1)
        left = tk.Canvas(page, width=218, height=218, bg=DARK, highlightthickness=0)
        left.grid(row=0, column=0, sticky="nsew", padx=(0, 8))
        self.wheel_canvas = left
        self.radius, self.angle = tk.StringVar(value="0"), tk.StringVar(value="0")
        left.bind("<Configure>", lambda _e: self._draw_wheel())
        left.bind("<Button-1>", self._point)
        left.bind("<B1-Motion>", self._point)
        settings = ttk.Frame(page)
        settings.grid(row=0, column=1, sticky="new")
        settings.columnconfigure(1, weight=1)
        self.choice(settings, "eq_enabled", 0)
        self.choice(settings, "eq_smart_tune", 1)
        ttk.Label(settings, text="Starting tone").grid(row=2, column=0, sticky="w", pady=3)
        tones = ttk.Combobox(settings, state="readonly", values=tuple(WHEEL.values()), width=18)
        tones.grid(row=2, column=1, sticky="ew", pady=3)
        self.tone_choice = tones
        tones.bind("<<ComboboxSelected>>",
                   lambda _e: self._set_position(next(k for k, v in WHEEL.items() if v == tones.get())))
        for i, (label, var) in enumerate((("Radius (%)", self.radius), ("Angle (°)", self.angle)), 3):
            ttk.Label(settings, text=label).grid(row=i, column=0, sticky="w", pady=3)
            ttk.Entry(settings, textvariable=var, width=6).grid(row=i, column=1, sticky="ew", pady=3)
            var.trace_add("write", lambda *_: self._draw_wheel())
        self.button(settings, "Apply wheel", self._apply_wheel).grid(row=5, column=0, columnspan=2, sticky="ew", pady=5)
        self.gain_labels = []
        strip = ttk.Frame(page)
        strip.grid(row=1, column=0, columnspan=2, sticky="ew", pady=(6, 0))
        for i, hz in enumerate(BAND_LABELS):
            strip.columnconfigure(i, weight=1, uniform="band")
            ttk.Label(strip, text=hz, anchor="center").grid(row=0, column=i, sticky="ew")
            value = ttk.Label(strip, text="0 dB", foreground=MINT, anchor="center")
            value.grid(row=1, column=i, sticky="ew")
            self.gain_labels.append(value)

    def _wheel_geometry(self):
        canvas = self.wheel_canvas
        x, y = canvas.winfo_width() / 2, canvas.winfo_height() / 2
        return x, y, max(4, min(x, y) - 10)

    def _point(self, event):
        x, y, scale = self._wheel_geometry()
        dx, dy = event.x - x, y - event.y
        r = min(100, round(math.hypot(dx, dy) * 100 / scale))
        angle = round(math.degrees(math.atan2(dy, dx))) % 360
        self._set_position(f"{r},{angle if r else 0}")

    def _set_position(self, value):
        r, a = wheel_position(value)
        self.radius.set(str(r))
        self.angle.set(str(a))
        self._draw_wheel()

    def _draw_wheel(self):
        canvas = self.wheel_canvas
        canvas.delete("all")
        x, y, scale = self._wheel_geometry()
        for factor in (1, 0.66, 0.33):
            d = scale * factor
            canvas.create_oval(x - d, y - d, x + d, y + d, outline=LINE)
        for i, label in enumerate(DIRECTIONS):
            angle = math.pi * i / 3
            dx, dy = math.cos(angle) * scale, -math.sin(angle) * scale
            canvas.create_line(x, y, x + dx, y + dy, fill=LINE)
            canvas.create_text(x + dx * .65, y + dy * .65, text=label, fill=INK)
        try:
            radius, angle = wheel_position(f"{self.radius.get()},{self.angle.get()}")
        except ValueError:
            self.tone_choice.set("")
            for label in self.gain_labels:
                label.configure(text="—")
            return
        dx = math.cos(math.radians(angle)) * scale * radius / 100
        dy = -math.sin(math.radians(angle)) * scale * radius / 100
        canvas.create_line(x, y, x + dx, y + dy, fill=MINT, width=2)
        canvas.create_oval(x+dx-5, y+dy-5, x+dx+5, y+dy+5, fill=MINT, outline=INK)
        self.tone_choice.set(WHEEL.get(f"{radius},{angle}", "Custom"))
        for label, gain in zip(self.gain_labels, wheel_gains(radius, angle)):
            label.configure(text=(f"{gain:+g}" if gain else "0") + " dB")

    def _apply_wheel(self):
        try:
            value = canonical("thumb", f"{self.radius.get()},{self.angle.get()}")
        except ValueError as exc:
            self.status.set(str(exc))
            return
        self._send("sound.set", ("thumb", value))

    def _build_bands(self, page):
        self.band_plot = tk.Canvas(page, height=88, width=270, bg=DARK, highlightthickness=0)
        self.band_plot.grid(row=0, column=0, columnspan=4, sticky="ew", pady=(0, 6))
        self.band_plot.bind("<Configure>", lambda _e: self._draw_bands())
        for i, heading in enumerate(("Band", "Frequency (Hz)", "Q", "Gain (dB)")):
            ttk.Label(page, text=heading).grid(row=1, column=i, sticky="w", padx=(0, 8))
            page.columnconfigure(i, weight=int(i > 0))
        self.fields = []
        for i, row in enumerate(curve_rows(FLAT), 1):
            ttk.Label(page, text=str(i)).grid(row=i + 1, column=0, padx=(0, 8))
            fields = []
            for j, value in enumerate(row, 1):
                var = tk.StringVar(value=value)
                ttk.Entry(page, width=8, textvariable=var).grid(row=i + 1, column=j, sticky="ew", padx=(0, 8), pady=2)
                if j != 2:
                    var.trace_add("write", lambda *_: self._draw_bands())
                fields.append(var)
            self.fields.append(fields)
        footer = ttk.Frame(page)
        footer.grid(row=7, column=0, columnspan=4, sticky="ew", pady=(6, 0))
        templates = {"Flat draft": FLAT, "Reference": REFERENCE, "Gentle bass": GENTLE_BASS}
        choices = ttk.Combobox(footer, values=tuple(templates), state="readonly", width=12)
        choices.set("Templates")
        choices.bind("<<ComboboxSelected>>", lambda _e: self._set_curve(templates[choices.get()]))
        choices.pack(side="left")
        self.draft_button = self.button(footer, "Save draft", self._save_draft, local=True)
        self.draft_button.pack(side="left", padx=6)
        self.button(footer, "Apply curve", self._apply_curve).pack(side="right")
        ttk.Label(page, text="20–20,000 Hz   ·   Q 0.3–4   ·   −12 to +12 dB").grid(
            row=8, column=0, columnspan=4, sticky="w", pady=(5, 0))
        ttk.Label(page, text="The headset acknowledges a curve write. Individual band readback is unavailable.",
                  wraplength=430).grid(row=9, column=0, columnspan=4, sticky="w", pady=(2, 0))

    def _draw_bands(self):
        # Show entered band positions. The headset cannot report a measured response.
        canvas = self.band_plot
        canvas.delete("all")
        left, right = 48, canvas.winfo_width() - 19
        top, bottom = 12, canvas.winfo_height() - 20
        if right <= left or bottom <= top:
            return

        def coords(hz, gain):
            return (left + math.log10(hz / 20) * (right - left) / 3,
                    top + (12 - gain) * (bottom - top) / 24)

        for gain in (-12, 0, 12):
            _, y = coords(20, gain)
            canvas.create_line(left, y, right, y, fill=LINE)
            canvas.create_text(left - 5, y, text=f"{gain:+d} dB" if gain else "0", anchor="e", fill=MUTED)
        for hz, label in ((20, "20 Hz"), (100, "100"), (1000, "1k"), (20000, "20k")):
            x, _ = coords(hz, 0)
            canvas.create_line(x, top, x, bottom, fill=LINE)
            canvas.create_text(x, bottom + 9, text=label, fill=MUTED)
        for i, (freq, _q, level) in enumerate(self.fields, 1):
            try:
                hz = float(freq.get().replace(",", "."))
                gain = float(level.get().replace(",", "."))
            except ValueError:
                continue
            if not (20 <= hz <= 20000 and hz.is_integer() and -12 <= gain <= 12):
                continue
            x, y = coords(hz, gain)
            canvas.create_oval(x-8, y-8, x+8, y+8, fill=MINT, outline="")
            canvas.create_text(x, y, text=str(i), fill=DARK)

    def get_curve_draft(self):
        return encode_curve([[field.get() for field in row] for row in self.fields])

    def _set_curve(self, wire):
        for fields, values in zip(self.fields, curve_rows(wire)):
            for field, value in zip(fields, values):
                field.set(value)

    def _draft_path(self):
        if not self.profile_dir or not self.device_key:
            return None
        name = sha256(self.device_key.encode()).hexdigest() + ".txt"
        return Path(self.profile_dir) / "eq-drafts" / name

    def set_device_key(self, key):
        if self.device_key == key:
            return
        self.device_key = key or ""
        self._set_curve(FLAT)
        path = self._draft_path()
        if path is not None and path.is_file():
            try:
                if path.stat().st_size > 256:
                    raise ValueError("Invalid curve")
                self._set_curve(canonical(CURVE, path.read_text(encoding="utf-8")))
            except (OSError, ValueError):
                self.status.set("Could not read this headset’s EQ draft.")
        self.draft_button.configure(state="normal" if path else "disabled")

    def _save_draft(self):
        path = self._draft_path()
        if path is None:
            self.status.set("Select a headset to save its draft.")
            return
        temp = None
        try:
            wire = self.get_curve_draft()
            path.parent.mkdir(parents=True, exist_ok=True)
            with tempfile.NamedTemporaryFile("w", dir=path.parent, delete=False, encoding="utf-8") as file:
                temp = Path(file.name)
                file.write(wire)
            temp.replace(path)
            self.status.set("Saved the five-band draft for this headset.")
        except (OSError, ValueError) as exc:
            self.status.set(str(exc))
        finally:
            if temp is not None:
                temp.unlink(missing_ok=True)

    def _apply_curve(self):
        try:
            curve = self.get_curve_draft()
        except ValueError as exc:
            self.status.set(str(exc))
            return
        self._send("sound.curve", curve)

    def _build_stage(self, page):
        page.columnconfigure(0, weight=1)
        self.stage_canvas = tk.Canvas(page, width=180, height=170, bg=DARK, highlightthickness=0)
        self.stage_canvas.grid(row=0, column=0, sticky="nsew", padx=(0, 12))
        self.stage_canvas.bind("<Configure>", lambda _e: self._draw_stage())
        settings = ttk.Frame(page)
        settings.grid(row=0, column=1, sticky="new")
        settings.columnconfigure(1, weight=1)
        for i, key in enumerate(("concert_enabled", "concert_room", "concert_angle")):
            self.choice(settings, key, i, staged=True)
        self.button(settings, "Apply soundstage", self._apply_stage).grid(row=3, column=0, columnspan=2,
                                                                         sticky="ew", pady=5)

    def _draw_stage(self):
        canvas = self.stage_canvas
        canvas.delete("all")
        angle = self.choice_value("concert_angle")
        room = self.choice_value("concert_room")
        if angle not in ANGLES or room not in ROOMS:
            return
        x, y = canvas.winfo_width() / 2, canvas.winfo_height() * .70
        extent = min(x*.88, y*.85)
        radius = extent * {"silent":.55, "living":.68, "jazz":.84, "concert":1}[room]
        dx = math.sin(math.radians(int(angle)/2)) * radius
        dy = math.cos(math.radians(int(angle)/2)) * radius
        for speaker_x in (x-dx, x+dx):
            canvas.create_line(x, y, speaker_x, y-dy, fill=MINT, width=2)
            canvas.create_rectangle(speaker_x-5, y-dy-8, speaker_x+5, y-dy+8, fill=MINT, outline="")
        canvas.create_oval(x-6, y-6, x+6, y+6, fill=INK, outline="")
        canvas.create_text(x, y+18, text=f"{ROOMS[room]}  ·  {angle}°", fill=MUTED)

    def _apply_stage(self):
        keys = ("concert_room", "concert_angle", "concert_enabled")
        values = {key: self.choice_value(key) for key in keys}
        if not all(values.values()):
            self.status.set("Choose the room, speaker angle and Concert Hall switch.")
            return
        self._send("sound.stage", values)

    def _send(self, action, argument=None):
        if self.connected and self.submit(action, argument) is not False:
            self.status.set("Reading sound settings…" if action == "sound.read" else "Waiting for the headset…")

    def on_show(self):
        if self.connected and not self.loaded:
            self._send("sound.read")

    def invalidate(self):
        self.loaded = False
        self.values.clear()
        for combo in self.choices.values():
            combo.set("")
        self._draw_stage()
        self.status.set("Read the headset’s updated sound settings.")

    def connection_changed(self, connected):
        self.connected = connected
        for widget, state in self.controls:
            widget.configure(state=state if connected else "disabled")
        if connected:
            if getattr(self.master, "device_key", None):
                self.set_device_key(self.master.device_key)
            self.status.set("Read the headset’s sound settings.")
        else:
            self.loaded = False
            self.values.clear()
            for combo in self.choices.values():
                combo.set("")
            self._set_position("0,0")
            self.set_device_key("")
            self.draft_button.configure(state="disabled")
            self._draw_stage()
            self.status.set("Connect to read headset settings.")

    def command_failed(self, action, message):
        if action != "sound.read":
            self.invalidate()
        self.status.set(str(message))

    def render(self, action, result):
        if action == "sound.read":
            self.values = dict(result)
            self.loaded = True
            count = len(FEATURES) - len(result)
            self.status.set(f"{count} sound settings unavailable." if count else "Read all sound settings.")
            for key, combo in self.choices.items():
                combo.set(FEATURES[key].choices.get(result.get(key), "Unavailable"))
        else:
            self.values.update(result)
            self.status.set("Headset acknowledged the curve. Individual band readback is unavailable."
                            if CURVE in result else "Headset confirmed the sound settings.")
        for key, value in result.items():
            if key == "thumb":
                self._set_position(value)
            elif key == CURVE:
                self._set_curve(value)
            elif key in self.choices:
                self.choices[key].set(FEATURES[key].choices.get(value, "Unavailable"))
        self._draw_stage()
