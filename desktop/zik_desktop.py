"""Windows and Linux control panel for paired Parrot Zik 2.0 headphones."""

import argparse
from collections import deque
from dataclasses import replace
import os
from pathlib import Path
import queue
import re
import socket
import sqlite3
import sys
import tempfile
import threading
import time
import tkinter as tk
from tkinter import font as tkfont
from tkinter import ttk

import device_controls
import profile_controls
import sound_controls
from device_panel import DevicePanel
from profile_panel import ProfilePanel
from sound_panel import SoundPanel
from zik_bluetooth import open_socket, paired_devices
from zik_protocol import ZikHeadset


HERE = Path(__file__).resolve().parent
VERSION = (HERE / "VERSION").read_text(encoding="utf-8").strip()
MODES = {
    "Off": "off,0",
    "Noise cancelling · low": "anc,1",
    "Noise cancelling · high": "anc,2",
    "Street mode · low": "aoc,1",
    "Street mode · high": "aoc,2",
}
MODE_LABELS = {value: key for key, value in MODES.items()}
BG, CARD, FIELD = "#10161C", "#1A232C", "#101A21"
TEXT, MUTED, EDGE = "#ECF3F5", "#AABBC3", "#384951"
TEAL, TEAL_DARK, WARN = "#72E3CD", "#173C36", "#FFBAA8"
FEATURES = {"device": device_controls, "sound": sound_controls, "profile": profile_controls}
PROFILE_WRITES = {"profile.create", "profile.recall", "profile.apply", "profile.automatic"}
SOUND_WRITES = {"sound.set", "sound.curve", "sound.stage"}


def address_from(text):
    """Accept a paired-list entry or an explicitly typed Bluetooth address."""
    value = text.strip()
    if " · " in value:
        value = value.rsplit(" · ", 1)[1]
    if not re.fullmatch(r"(?i)(?:[0-9a-f]{2}[:-]){5}[0-9a-f]{2}", value):
        raise ValueError("Select paired headphones or enter a Bluetooth address (AA:BB:CC:DD:EE:FF).")
    return value.upper().replace("-", ":")


def number_from(text, label, maximum):
    value = text.strip()
    if not re.fullmatch(r"[0-9]{1,10}", value) or not 1 <= int(value) <= maximum:
        raise ValueError(f"Enter a {label} from 1 to {maximum:,}.")
    return int(value)


class Connection(threading.Thread):
    """One worker owns a headset connection and serializes every command."""

    def __init__(self, events, address, channel, simulate, trace=False, demo_state=None):
        super().__init__(daemon=True, name="Zik headset")
        self.events = events
        self.address = address
        self.channel = channel
        self.simulate = simulate
        self.trace = trace
        self.demo_state = demo_state
        self.commands = queue.Queue()
        self.cancelled = threading.Event()
        self.stream_lock = threading.Lock()
        self.stream = None

    def emit(self, kind, value=None):
        self.events.put((self, kind, value))

    def stop(self):
        self.cancelled.set()
        self.commands.put(("stop", None))
        # Wake a pending socket read without blocking Tk on a Bluetooth close.
        threading.Thread(target=self._interrupt, daemon=True).start()

    def _interrupt(self):
        with self.stream_lock:
            stream = self.stream
        if stream is not None:
            try:
                stream.shutdown(socket.SHUT_RDWR)
            except (OSError, AttributeError):
                pass

    def run(self):
        headset = None
        error = None
        try:
            if self.simulate:
                headset = ZikHeadset.simulated(self.demo_state)
            else:
                stream = open_socket(self.address, channel=self.channel)
                with self.stream_lock:
                    self.stream = stream
                if self.cancelled.is_set():
                    return
                headset = ZikHeadset.open(stream)

            if self.cancelled.is_set():
                return
            if self.trace:
                headset.trace = lambda path, status, elapsed: self.emit(
                    "trace", f"{path}   {status}   ({elapsed:.2f}s)")
            self.emit("linked")
            self.commands.put(("refresh", None))
            while not self.cancelled.is_set():
                action, value = self.commands.get()
                if self.cancelled.is_set() or action == "stop":
                    return
                try:
                    if action == "refresh":
                        result = headset.snapshot()
                    elif action == "battery":
                        result = headset._battery()
                    elif action == "wear":
                        result = headset.set_head_detection(value)
                    elif action == "noise":
                        result = headset.set_noise_mode(value)
                    elif action == "preset":
                        result = headset.activate_preset(value)
                    elif action.partition(".")[0] in FEATURES:
                        result = FEATURES[action.partition(".")[0]].perform(headset, action, value)
                    else:
                        raise ValueError("Unknown headset command")
                    self.emit("result", (action, result))
                except (OSError, ValueError, sqlite3.Error) as exc:
                    if headset.closed:
                        raise
                    self.emit("command_error", (action, str(exc)))
                if headset.closed:
                    raise OSError("The Bluetooth control connection closed during the read.")
        except Exception as exc:
            error = str(exc) or type(exc).__name__
        finally:
            try:
                if headset is not None:
                    headset.close()
                elif self.stream is not None:
                    self.stream.close()
            except OSError:
                pass
            with self.stream_lock:
                self.stream = None
            self.emit("stopped", None if self.cancelled.is_set() else error)


class ControlPanel:
    def __init__(self, root, simulate=False):
        self.root = root
        self.simulate = simulate
        self.events = queue.Queue()
        self.session = None
        self.state = None
        self.phase = "idle"
        self.devices = []
        self.scanning = False
        self.has_connected = False
        self.selected_name = ""
        self._timer = None
        self.battery_due = time.monotonic() + 60
        self.deferred_tab = False
        self.panels = {}
        self.tabs = {}
        self.feature_connected = False
        self.demo_state = {} if simulate else None
        self.history = deque(maxlen=350)
        self.log_view = None
        self.pending_action = None
        self.stale_views = set()
        self.demo_dir = tempfile.TemporaryDirectory(prefix="zik-sim-") if simulate else None
        if self.demo_dir:
            self.profile_dir = Path(self.demo_dir.name)
        elif sys.platform == "win32":
            self.profile_dir = Path(os.environ.get("APPDATA") or Path.home() / "AppData/Roaming") / "Zik 2 Control"
        else:
            self.profile_dir = Path(os.environ.get("XDG_CONFIG_HOME") or Path.home() / ".config") / "zik2-control"
        self.root.title("Zik 2 Control")
        self.root.configure(bg=BG)
        self.root.protocol("WM_DELETE_WINDOW", self.close)
        self._styles()
        self._build()
        self.root.update_idletasks()
        self.root.minsize(610, 445)
        self.root.geometry(f"{min(940, int(root.winfo_screenwidth() * .95))}x{min(760, int(root.winfo_screenheight() * .87))}")
        self.root.bind("<F5>", lambda _e: self.refresh())
        self._update_controls()
        self._timer = root.after(45, self._poll)
        self.scan()

    def _styles(self):
        style = ttk.Style(self.root)
        style.theme_use("clam")
        families = set(tkfont.families(self.root))
        default = tkfont.nametofont("TkDefaultFont").actual("family")
        family = next((f for f in ("Inter", "Segoe UI", "Noto Sans", "DejaVu Sans") if f in families), default)
        title_family = next((f for f in ("Barlow Semi Condensed", "Inter") if f in families), family)
        self.title_font = (title_family, 21, "bold")
        self.section_font = (family, 13, "bold")
        self.value_font = (family, 17, "bold")
        self.body_font = (family, 10)
        self.small_font = (family, 9)
        style.configure(".", font=self.body_font, background=CARD, foreground=TEXT)
        style.configure("TNotebook", background=BG, borderwidth=0, tabmargins=(0, 0, 0, 7))
        style.configure("TNotebook.Tab", background=CARD, foreground=MUTED, padding=(15, 7))
        style.map("TNotebook.Tab", background=[("selected", TEAL_DARK), ("active", FIELD)],
                  foreground=[("selected", TEAL), ("active", TEXT)])
        style.configure("TLabelframe", bordercolor=EDGE)
        style.configure("TLabelframe.Label", foreground=TEAL)
        style.map("TCheckbutton", background=[("active", CARD)], indicatorcolor=[("selected", TEAL)])
        style.configure("TButton", background=FIELD, foreground=TEXT, padding=(10, 7),
                        bordercolor=EDGE, lightcolor=EDGE, darkcolor=EDGE, focuscolor=TEAL)
        style.map("TButton", foreground=[("disabled", MUTED)],
                  background=[("disabled", CARD), ("pressed", "#253A41"), ("active", "#26343E")],
                  bordercolor=[("focus", TEAL)])
        style.configure("Accent.TButton", background=TEAL, foreground=BG, bordercolor=TEAL,
                        darkcolor=TEAL, lightcolor=TEAL, focuscolor=BG)
        style.map("Accent.TButton", foreground=[("disabled", MUTED), ("!disabled", BG)],
                  background=[("disabled", CARD), ("pressed", "#58BCA9"), ("active", "#93F1DE")])
        for cls in ("TEntry", "TCombobox"):
            style.configure(cls, fieldbackground=FIELD, foreground=TEXT, background=FIELD,
                            insertcolor=TEXT, bordercolor=EDGE, lightcolor=EDGE, darkcolor=EDGE,
                            arrowcolor=TEXT, padding=6)
            style.map(cls, fieldbackground=[("disabled", CARD), ("readonly", FIELD)],
                      foreground=[("disabled", MUTED), ("readonly", TEXT)],
                      bordercolor=[("focus", TEAL)],
                      selectbackground=[("readonly", FIELD)], selectforeground=[("readonly", TEXT)])
        self.root.option_add("*TCombobox*Listbox.background", FIELD)
        self.root.option_add("*TCombobox*Listbox.foreground", TEXT)
        self.root.option_add("*TCombobox*Listbox.selectBackground", TEAL_DARK)
        self.root.option_add("*TCombobox*Listbox.selectForeground", TEXT)
        try:
            self._icon = tk.PhotoImage(file=str(HERE / "zik-icon.png"))
            self.root.iconphoto(True, self._icon)
        except tk.TclError:
            self._icon = None

    def label(self, parent, text, font=None, color=TEXT, **kwargs):
        return tk.Label(parent, text=text, bg=parent.cget("bg"), fg=color,
                        font=font or self.body_font, anchor="w", **kwargs)

    def _card(self, outer, row):
        card = tk.Frame(outer, bg=CARD, padx=16, pady=12)
        card.grid(row=row, column=0, sticky="ew", pady=(0, 9))
        return card

    def _build(self):
        outer = tk.Frame(self.root, bg=BG, padx=18, pady=14)
        outer.pack(fill="both", expand=True)
        outer.columnconfigure(0, weight=1)
        header = tk.Frame(outer, bg=BG)
        header.grid(row=0, column=0, sticky="ew", pady=(0, 12))
        header.columnconfigure(1, weight=1)
        if self._icon is not None:
            factor = max(1, round(self._icon.width() / 42))
            self._mark = self._icon.subsample(factor)
            tk.Label(header, image=self._mark, bg=BG).grid(row=0, column=0, rowspan=2, padx=(0, 9))
        self.label(header, "Zik 2 Control", self.title_font).grid(row=0, column=1, sticky="w")
        self.label(header, f"Desktop {VERSION}", self.small_font, MUTED).grid(row=1, column=1, sticky="w")
        self.badge = self.label(header, "Disconnected", self.small_font, MUTED, padx=10, pady=5)
        self.badge.grid(row=0, column=2, rowspan=2, sticky="e", padx=(6, 0))

        select = self._card(outer, 1)
        select.columnconfigure(0, weight=1)
        self.label(select, "Paired headset or Bluetooth address", self.small_font, MUTED).grid(
            row=0, column=0, sticky="w", pady=(0, 5))
        self.label(select, "Channel", self.small_font, MUTED).grid(row=0, column=1, sticky="w", padx=6, pady=(0, 5))
        self.device = ttk.Combobox(select, width=38)
        self.device.grid(row=1, column=0, sticky="ew")
        self.device.bind("<Return>", lambda _e: self.connect())
        self.channel = ttk.Combobox(select, values=("Auto", *range(1, 31)), width=4, state="readonly")
        self.channel.set("Auto")
        self.channel.grid(row=1, column=1, padx=6, sticky="ew")
        self.channel.bind("<Return>", lambda _e: self.connect())
        self.scan_btn = ttk.Button(select, text="Find paired", command=self.scan)
        self.scan_btn.grid(row=1, column=2, padx=(0, 6))
        self.connect_btn = ttk.Button(select, text="Connect", style="Accent.TButton", command=self._connection_click)
        self.connect_btn.grid(row=1, column=3)

        self.notebook = ttk.Notebook(outer)
        self.notebook.grid(row=2, column=0, sticky="nsew")
        outer.rowconfigure(2, weight=1)
        home = self._tab("overview", "Overview")
        overview = self._card(home, 0)
        for i in range(3):
            overview.columnconfigure(i, weight=1, uniform="metrics")
        self.headset_title = self.label(overview, "Headset", self.section_font)
        self.headset_title.grid(row=0, column=0, columnspan=2, sticky="w")
        self.refresh_btn = ttk.Button(overview, text="Refresh", command=self.refresh)
        self.refresh_btn.grid(row=0, column=2, sticky="e")
        self.values = {}
        for i, (key, title) in enumerate([("firmware", "Firmware"), ("battery", "Battery"), ("preset", "Active preset")]):
            self.label(overview, title, self.small_font, MUTED).grid(row=1, column=i, sticky="w", pady=(8, 0), padx=(0, 8))
            self.values[key] = self.label(overview, "—", self.value_font)
            self.values[key].grid(row=2, column=i, sticky="w", padx=(0, 8))

        controls = self._card(home, 1)
        controls.columnconfigure(1, weight=1)
        self.label(controls, "Headset controls", self.section_font).grid(row=0, column=0, columnspan=3, sticky="w", pady=(0, 9))
        self.label(controls, "Head detection").grid(row=1, column=0, sticky="w", padx=(0, 16))
        self.wear = ttk.Combobox(controls, values=("Off", "On"), state="readonly", width=24)
        self.wear.grid(row=1, column=1, columnspan=2, sticky="ew", pady=(0, 6))
        self.wear.bind("<<ComboboxSelected>>", lambda _e: self._control("wear", self.wear.get() == "On"))
        self.label(controls, "Noise control").grid(row=2, column=0, sticky="w", padx=(0, 16))
        self.noise = ttk.Combobox(controls, values=tuple(MODES), state="readonly", width=24)
        self.noise.grid(row=2, column=1, columnspan=2, sticky="ew", pady=(0, 6))
        self.noise.bind("<<ComboboxSelected>>", lambda _e: self._control("noise", MODES[self.noise.get()]))
        self.label(controls, "Recall preset ID").grid(row=3, column=0, sticky="w", padx=(0, 16))
        self.preset = ttk.Entry(controls, width=8)
        self.preset.grid(row=3, column=1, sticky="ew", padx=(0, 6))
        self.preset.bind("<Return>", lambda _e: self.recall())
        self.recall_btn = ttk.Button(controls, text="Recall", command=self.recall)
        self.recall_btn.grid(row=3, column=2, sticky="ew")

        ttk.Button(home, text="Connection log", command=self.show_log).grid(row=2, column=0, sticky="w")
        for key, title, panel_type in (("sound", "Sound", SoundPanel), ("device", "Headset", DevicePanel),
                                       ("profile", "Profiles", ProfilePanel)):
            parent = self._tab(key, title)
            parent.profile_dir = self.profile_dir
            options = {"simulate": self.simulate} if key == "profile" else {}
            panel = panel_type(parent, self._control, **options)
            panel.grid(row=0, column=0, sticky="new")
            self.panels[key] = panel
        self.panels["profile"].get_curve_draft = self.panels["sound"].get_curve_draft
        self.panels["device"].simulated = self.simulate
        self.notebook.bind("<<NotebookTabChanged>>", self._tab_changed)
        for i in range(4):
            self.root.bind(f"<Control-Key-{i + 1}>", lambda _, n=i: self.notebook.select(n))
        for event in ("<MouseWheel>", "<Button-4>", "<Button-5>"):
            self.root.bind(event, self._scroll_tab, add=True)

        self.status = self.label(outer, "", self.small_font, MUTED, justify="left", wraplength=560)
        self.status.grid(row=4, column=0, sticky="ew", pady=(2, 0))
        outer.bind("<Configure>", lambda e: self.status.configure(wraplength=max(260, e.width - 40)))
        self._paint_state()

    def _tab(self, key, title):
        tab = ttk.Frame(self.notebook)
        self.notebook.add(tab, text=title)
        canvas = tk.Canvas(tab, bg=BG, borderwidth=0, highlightthickness=0, width=380, height=280)
        bar = ttk.Scrollbar(tab, orient="vertical", command=canvas.yview)
        canvas.configure(yscrollcommand=bar.set)
        bar.pack(side="right", fill="y")
        canvas.pack(fill="both", expand=True)
        body = tk.Frame(canvas, bg=BG)
        body.columnconfigure(0, weight=1)
        window = canvas.create_window((0, 0), window=body, anchor="nw")
        canvas.bind("<Configure>", lambda e: canvas.itemconfigure(window, width=e.width))
        body.bind("<Configure>", lambda _: canvas.configure(scrollregion=canvas.bbox("all")))
        self.tabs[str(tab)] = (key, canvas)
        return body

    def _scroll_tab(self, event):
        key, canvas = self.tabs[self.notebook.select()]
        if not str(event.widget).startswith(str(canvas)) or event.widget.winfo_class() in {
                "Listbox", "Text", "TCombobox", "Treeview", "TScale", "TSpinbox"}:
            return
        if canvas.yview() == (0., 1.):
            return
        direction = getattr(event, "delta", 0)
        if not direction:
            direction = 1 if event.num == 4 else -1
        canvas.yview_scroll(-3 if direction > 0 else 3, "units")

    def _tab_changed(self, _event=None):
        selection = self.tabs.get(self.notebook.select())
        if not selection or self.phase != "ready":
            self.deferred_tab = self.phase == "reading"
            return
        self.deferred_tab = False
        key = selection[0]
        if key == "overview" and key in self.stale_views:
            self.stale_views.discard(key)
            self.refresh()
        elif key in self.panels:
            callback = getattr(self.panels[key], "on_show", None)
            if callback:
                callback()

    def _record(self, line):
        entry = f"{time.strftime('%H:%M:%S')}   {line}"
        self.history.append(entry)
        if self.log_view is not None and self.log_view.winfo_exists():
            self.log_view.configure(state="normal")
            self.log_view.insert("end", entry + "\n")
            if int(self.log_view.index("end-1c").split(".")[0]) > self.history.maxlen + 1:
                self.log_view.delete("1.0", "2.0")
            self.log_view.see("end")
            self.log_view.configure(state="disabled")

    def show_log(self):
        if self.log_view is not None and self.log_view.winfo_exists():
            self.log_view.winfo_toplevel().lift()
            return
        dialog = tk.Toplevel(self.root)
        dialog.title("Connection log")
        self.log_view = tk.Text(dialog, bg=FIELD, fg=TEXT, font="TkFixedFont", width=82, height=22, wrap="word")
        self.log_view.pack(fill="both", expand=True)
        self.log_view.insert("end", "\n".join(self.history) + "\n" if self.history else "No commands yet.\n")
        self.log_view.configure(state="disabled")
        def copy():
            self.root.clipboard_clear()
            self.root.clipboard_append("\n".join(self.history))
        ttk.Button(dialog, text="Copy log", command=copy).pack(anchor="e", padx=8, pady=6)

    def _message(self, text, issue=False):
        self.status.configure(text=text, fg=WARN if issue else MUTED)

    def scan(self):
        if self.scanning or self.phase != "idle":
            return
        self.scanning = True
        self._message("Looking for paired headphones…")
        self._update_controls()

        def job():
            try:
                entries = (["Simulated Zik 2.0"] if self.simulate else
                           [f"{d.name} · {d.address}" for d in paired_devices()])
                self.events.put((None, "devices", (entries, "")))
            except Exception as exc:
                self.events.put((None, "devices", ([], str(exc) or type(exc).__name__)))
        threading.Thread(target=job, daemon=True, name="Zik discovery").start()

    def _devices(self, entries, error):
        self.scanning = False
        self.devices = sorted(entries, key=lambda s: ("zik" not in s.lower(), s.casefold()))
        self.device.configure(values=self.devices)
        if not self.device.get():
            remembered = ""
            if not self.simulate:
                try:
                    remembered = (self.profile_dir / "last-headset.txt").read_text(encoding="ascii").strip()
                except (OSError, ValueError):
                    pass
            matched = next((item for item in entries if remembered and item.endswith(" · " + remembered)), None)
            if matched:
                self.device.set(matched)
            elif self.devices and "zik" in self.devices[0].lower():
                self.device.set(self.devices[0])
        self._update_controls()
        if self.phase != "idle":
            return
        if error:
            self._message(error, issue=True)
        elif self.devices:
            self._message("Select your paired Zik and choose Connect.")
        else:
            self._message("Pair your Zik in the system Bluetooth settings, then choose Find paired.")

    def connect(self):
        if self.phase != "idle":
            return
        selected = self.device.get().strip()
        try:
            address = "" if self.simulate else address_from(selected)
            channel = None if self.channel.get() == "Auto" else number_from(self.channel.get(), "channel", 30)
        except ValueError as exc:
            self._message(str(exc), issue=True)
            return
        self.selected_name = selected.rsplit(" · ", 1)[0] if selected in self.devices else "Headset"
        if len(self.selected_name) > 44:
            self.selected_name = self.selected_name[:43] + "…"
        self.state = None
        self.phase = "connecting"
        self.session = Connection(self.events, address, channel, self.simulate, trace=True, demo_state=self.demo_state)
        self._record("Opening simulated connection" if self.simulate else "Opening Bluetooth connection")
        self._message("Opening headphone controls…")
        self._paint_state()
        self._update_controls()
        self.session.start()

    def _connection_click(self):
        if self.phase == "idle":
            self.connect()
        else:
            self.disconnect()

    def disconnect(self):
        if self.session is None or self.phase == "stopping":
            return
        self.phase = "stopping"
        self._message("Closing the control connection…")
        self._update_controls()
        self.session.stop()

    def _control(self, action, value=None):
        allowed = ("ready", "unread") if action == "refresh" else ("ready",)
        if self.phase not in allowed or self.session is None:
            if self.phase == "reading" and action not in ("profile.tick", "profile.track"):
                self._message("The headset is busy. Try again after the current command finishes.")
            return False
        self.pending_action = action
        manual_sound = action in SOUND_WRITES or action in ("noise", "preset", "profile.apply",
                                                            "profile.create", "profile.recall")
        if manual_sound or (action == "profile.bypass" and value is not None):
            self.panels["profile"].manual_change()
        self.phase = "reading"
        self._paint_state()
        self._message("Waiting for the headset…")
        self._update_controls()
        self.session.commands.put((action, value))
        return True

    def refresh(self):
        if self.phase in ("ready", "unread"):
            self._control("refresh", None)
            self._message("Reading headset settings…")

    def recall(self):
        try:
            preset = number_from(self.preset.get(), "preset ID", 2**31 - 1)
        except ValueError as exc:
            self._message(str(exc), issue=True)
            return
        self._control("preset", preset)

    def _poll(self):
        while True:
            try:
                origin, kind, value = self.events.get_nowait()
            except queue.Empty:
                break
            if kind == "devices":
                self._devices(*value)
            elif origin is self.session and (self.phase != "stopping" or kind == "stopped"):
                self._event(kind, value)
        if time.monotonic() >= self.battery_due and self.phase == "ready":
            self.battery_due = time.monotonic() + 60
            if self.state is not None and self.state.battery is not None and self.root.state() != "iconic":
                self._control("battery")
        self._timer = self.root.after(45, self._poll)

    def _invalidate_after(self, action):
        if action in PROFILE_WRITES or action in ("noise", "preset"):
            self.panels["sound"].invalidate()
            if self.tabs.get(self.notebook.select(), (None,))[0] == "sound":
                self.deferred_tab = True
        if action in SOUND_WRITES or action in PROFILE_WRITES:
            self.stale_views.add("overview")
            if self.tabs.get(self.notebook.select(), (None,))[0] == "overview":
                self.deferred_tab = True

    def _event(self, kind, value):
        if kind == "trace":
            self._record(value)
            return
        if kind == "linked":
            self.phase = "reading"
            self.has_connected = True
            self.battery_due = time.monotonic() + 60
            if not self.simulate:
                try:
                    self.profile_dir.mkdir(parents=True, exist_ok=True)
                    with tempfile.NamedTemporaryFile(mode="w", dir=self.profile_dir, delete=False) as f:
                        f.write(self.session.address)
                    os.replace(f.name, self.profile_dir / "last-headset.txt")
                except OSError:
                    pass
            self._message("Reading headset settings…")
        elif kind == "result":
            action, result = value
            self.pending_action = None
            self.phase = "ready"
            feature = action.partition(".")[0]
            if action == "refresh":
                self.state = result
                readings = vars(result).values()
                unread = sum(value is None for value in readings)
                if unread == len(readings):
                    self._message("No headset readings available. Reconnect to try again.", issue=True)
                elif unread:
                    noun = "reading" if unread == 1 else "readings"
                    self._message(f"Updated settings. {unread} {noun} unavailable.")
                else:
                    self._message("Headset readings updated.")
                if not self.feature_connected:
                    self.feature_connected = True
                    address = "simulation" if self.simulate else self.session.address
                    self.panels["profile"].set_device(address)
                    self.panels["sound"].set_device_key(address)
                    for panel in self.panels.values():
                        panel.connection_changed(True)
                    self._tab_changed()
            elif action == "wear":
                self.state = replace(self.state, head_detection=result)
                self._message(f"Head detection confirmed {'on' if result else 'off'}.")
            elif action == "battery":
                self.state = replace(self.state, battery=result)
                self._message("Updated battery reading.")
            elif action == "noise":
                self.state = replace(self.state, noise_mode=result)
                self._message(f"Headset confirmed noise control is set to {MODE_LABELS.get(result, result).lower()}.")
            elif action == "preset":
                self.state = replace(self.state, active_preset=result)
                self._message(f"Headset confirmed preset #{result}.")
            elif feature in self.panels:
                self._message("Headset command complete.")
                self.panels[feature].render(action, result)
                if action == "device.travel" and result:
                    self.disconnect()
            self._invalidate_after(action)
        elif kind == "command_error":
            action, error = value
            self.pending_action = None
            if action == "refresh":
                self.state = None
            elif self.state is not None and action in ("noise", "wear", "preset", "battery"):
                field = {"wear": "head_detection", "noise": "noise_mode", "preset": "active_preset", "battery": "battery"}[action]
                self.state = replace(self.state, **{field: None})
            self.phase = "ready" if self.state is not None else "unread"
            self._message(error, issue=True)
            panel = getattr(self, "panels", {}).get(action.partition(".")[0])
            if panel is not None and hasattr(panel, "command_failed"):
                panel.command_failed(action, error)
            if hasattr(self, "panels"):
                self._invalidate_after(action)
        elif kind == "stopped":
            if self.pending_action:
                panel = self.panels.get(self.pending_action.partition(".")[0])
                if panel is not None and hasattr(panel, "command_failed"):
                    panel.command_failed(self.pending_action, value or "Connection closed; result unconfirmed.")
            self.pending_action = None
            self.feature_connected = False
            self.phase = "idle"
            self.session = None
            self.state = None
            self.stale_views.clear()
            self.deferred_tab = False
            for panel in self.panels.values():
                panel.connection_changed(False)
            self.panels["profile"].set_device("")
            self.panels["sound"].set_device_key("")
            self._record(value or "Disconnected")
            self._message(value or "Disconnected.", issue=bool(value))
        self._paint_state()
        self._update_controls()
        if getattr(self, "deferred_tab", False) and self.phase == "ready":
            self._tab_changed()

    def _paint_state(self):
        state = self.state
        self.headset_title.configure(text=self.selected_name or "Headset")
        empty = "Unavailable" if state else "—"
        for key, attribute in (("firmware", "firmware"), ("battery", "battery"), ("preset", "active_preset")):
            value = getattr(state, attribute, None)
            self.values[key].configure(text=empty if value is None else str(value))
        if state is None:
            self.wear.set("")
            self.noise.set("")
        else:
            wear_label = {True: "On", False: "Off", None: "Unavailable"}
            self.wear.set(wear_label[state.head_detection])
            self.noise.set(MODE_LABELS.get(state.noise_mode, "Unavailable"))

    def _update_controls(self):
        idle = self.phase == "idle"
        connected = self.phase in ("ready", "unread", "reading")
        ready = self.phase == "ready"
        self.device.configure(state="normal" if idle and not self.simulate else "disabled")
        self.channel.configure(state="readonly" if idle and not self.simulate else "disabled")
        self.scan_btn.configure(state="normal" if idle and not self.scanning else "disabled")
        button_text = {"idle": "Reconnect" if self.has_connected else "Connect", "connecting": "Cancel",
                       "stopping": "Closing…"}.get(self.phase, "Disconnect")
        self.connect_btn.configure(text=button_text, state="disabled" if self.phase == "stopping" else "normal")
        self.refresh_btn.configure(state="normal" if self.phase in ("ready", "unread") else "disabled")
        for control in (self.wear, self.noise):
            control.configure(state="readonly" if ready else "disabled")
        for control in (self.preset, self.recall_btn):
            control.configure(state="normal" if ready else "disabled")
        badge = {"idle": "Disconnected", "connecting": "Connecting", "stopping": "Disconnecting"}.get(self.phase, "Connected")
        if self.simulate:
            badge = f"Simulation · {badge}"
        self.badge.configure(text=badge, bg=TEAL_DARK if connected else CARD,
                             fg=TEAL if connected else MUTED)

    def close(self):
        if self._timer is not None:
            self.root.after_cancel(self._timer)
            self._timer = None
        if self.session is not None:
            self.session.stop()
        self.root.destroy()


def self_check(root, panel):
    """Drive the shipped widgets against a simulated wire peer and check their readback."""
    progress = 0
    deadline = time.monotonic() + 25
    outcome = [1]
    sound, device, profiles = (panel.panels[key] for key in ("sound", "device", "profile"))

    def advance():
        nonlocal progress
        try:
            if time.monotonic() > deadline:
                raise RuntimeError(f"Timed out in step {progress}: {panel.status.cget('text')}")
            if progress == 0 and not panel.scanning:
                panel.connect_btn.invoke()
                progress = 1
            elif progress == 1 and panel.phase == "ready":
                if panel.state.firmware is None or panel.state.head_detection is None:
                    raise RuntimeError("Missing simulated status readback")
                new_value = not panel.state.head_detection
                panel.wear.set("On" if new_value else "Off")
                panel.wear.event_generate("<<ComboboxSelected>>")
                advance.expected_wear = new_value
                progress = 2
            elif progress == 2 and panel.phase == "ready":
                if panel.state.head_detection != advance.expected_wear:
                    raise RuntimeError("Wear setting readback mismatch")
                panel.noise.set("Noise cancelling · high")
                panel.noise.event_generate("<<ComboboxSelected>>")
                progress = 3
            elif progress == 3 and panel.phase == "ready":
                if panel.state.noise_mode != "anc,2":
                    raise RuntimeError("Noise control readback mismatch")
                panel.preset.delete(0, "end")
                panel.preset.insert(0, "1")
                panel.recall_btn.invoke()
                progress = 4
            elif progress == 4 and panel.phase == "ready":
                if panel.state.active_preset != 1:
                    raise RuntimeError("Preset readback mismatch")
                panel.refresh_btn.invoke()
                progress = 5
            elif progress == 5 and panel.phase == "ready":
                if panel.state.active_preset != 1 or panel.state.head_detection != advance.expected_wear:
                    raise RuntimeError("Refresh lost headset state")
                panel.notebook.select(1)
                progress = 6
            elif progress == 6 and panel.phase == "ready" and sound.loaded:
                sound.choices["noise_phone_mode"].set("Maximum street mode")
                sound.choices["noise_phone_mode"].event_generate("<<ComboboxSelected>>")
                progress = 7
            elif progress == 7 and panel.phase == "ready":
                if sound.values.get("noise_phone_mode") != "aoc,2":
                    raise RuntimeError("Call noise control did not update")
                panel.notebook.select(2)
                progress = 8
            elif progress == 8 and panel.phase == "ready" and device.settings:
                device.pages.select(device.playback_page)
                device.read_playback.invoke()
                progress = 9
            elif progress == 9 and panel.phase == "ready":
                if "a2dp" not in device.reports.get("playback", ""):
                    raise RuntimeError("Playback input missing")
                device.pages.select(device.firmware_page)
                device.read_firmware.invoke()
                progress = 10
            elif progress == 10 and panel.phase == "ready":
                if "2.05" not in device.reports.get("firmware", ""):
                    raise RuntimeError("Firmware report missing")
                panel.notebook.select(3)
                profiles.starters()
                profiles.name.set("Gentle bass")
                if not profiles.apply(False):
                    raise RuntimeError("Failed to submit the local profile")
                progress = 11
            elif progress == 11 and panel.phase == "ready":
                if "Applied Gentle bass" not in profiles.status.get():
                    raise RuntimeError("The local profile did not finish applying")
                panel.connect_btn.invoke()
                progress = 12
            elif progress == 12 and panel.phase == "idle":
                if str(panel.recall_btn.cget("state")) != "disabled":
                    raise RuntimeError("Recall enabled while disconnected")
                if device.reports or sound.values or "Gentle bass" not in profiles.data:
                    raise RuntimeError("Disconnect did not clear readings or retain local profiles")
                outcome[0] = 0
                panel.close()
                return
        except Exception as exc:
            if sys.stderr:
                print(f"Desktop self-check failed: {exc}", file=sys.stderr, flush=True)
            panel.close()
            return
        root.after(30, advance)

    root.after(80, advance)
    return outcome


def main(argv=None):
    parser = argparse.ArgumentParser(description="Zik 2 Control for desktop")
    parser.add_argument("--simulate", action="store_true", help="Use the simulated headset")
    parser.add_argument("--self-check", action="store_true", help="Exercise the desktop UI with a simulated headset")
    args = parser.parse_args(argv)
    root = tk.Tk()
    panel = ControlPanel(root, simulate=args.simulate or args.self_check)
    outcome = self_check(root, panel) if args.self_check else [0]
    root.mainloop()
    return outcome[0]


if __name__ == "__main__":
    raise SystemExit(main())
