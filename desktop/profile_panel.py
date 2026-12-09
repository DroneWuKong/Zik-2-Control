"""Local library, per-headset track rules and headset preset shortcuts for the desktop app."""
from pathlib import Path
import sqlite3
import tkinter as tk
from tkinter import filedialog, messagebox, simpledialog, ttk

import profile_controls as pc


class ProfilePanel(ttk.Frame):
    def __init__(self, parent, submit, simulate=False):
        super().__init__(parent, padding=12)
        self.submit, self.simulate = submit, simulate
        self.device, self.connected = "", False
        self.library = None
        self.data, self.rules, self.config = {}, [], None
        self.playback = pc.Playback()
        self.generation = 0
        self.rule_editor = None
        self.editor_serial = 0
        self.get_curve_draft = lambda: None
        self.timer = None
        self.buttons = []
        self.columnconfigure(0, weight=1)
        self.status = tk.StringVar(self)
        self.name, self.curve, self.rule_choice = (tk.StringVar(self) for _ in range(3))
        self.curve.set("Gentle bass")
        self.enabled = tk.BooleanVar(self)
        self.include_curve = tk.BooleanVar(self)
        self.saved_info = tk.StringVar(self)
        self.bypass_info = tk.StringVar(self)
        self.rule_info = tk.StringVar(self)
        local = self.section("Local sound profiles", 0)
        self.names = ttk.Combobox(local, textvariable=self.name, state="readonly")
        self.names.grid(row=0, column=0, columnspan=3, sticky="ew", pady=3)
        self.button(local, "Apply", lambda: self.apply(False), 1, 0, "selected_live")
        self.button(local, "View", self.view, 1, 1, "selected")
        self.button(local, "Delete", self.delete, 1, 2, "selected")
        self.button(local, "Save current sound…", self.capture, 2, 0, "live")
        ttk.Checkbutton(local, text="Include five-band editor draft", variable=self.include_curve).grid(
            row=2, column=1, columnspan=2, sticky="w")
        self.button(local, "Import JSON…", self.import_file, 3, 0, "local")
        self.button(local, "Export JSON…", self.export_file, 3, 1, "selected")
        self.button(local, "Add starter profiles", self.starters, 3, 2, "local")
        bank = self.section("On-headset presets", 1)
        ttk.Label(bank, text="EQ curve").grid(row=0, column=0, sticky="w")
        self.curves = ttk.Combobox(bank, textvariable=self.curve, state="readonly", values=tuple(pc.STARTERS))
        self.curves.grid(row=0, column=1, sticky="ew")
        self.curves.bind("<<ComboboxSelected>>", lambda event: self._local(self.refresh))
        self.create_btn = self.button(bank, "Save to headset…", self.onboard, 0, 2, "device")
        ttk.Label(bank, textvariable=self.saved_info).grid(row=1, column=0, columnspan=3, sticky="w", pady=3)
        self.button(bank, "Remember active ID", lambda: self.submit("profile.current"), 2, 0, "device")
        self.remember_btn = self.button(bank, "Recall remembered", self.remembered, 2, 1, "device")
        self.button(bank, "Recall ID…", self.enter_id, 2, 2, "device")
        self.button(bank, "Hear preset", lambda: self.write_bypass(False), 3, 0, "device")
        self.button(bank, "Bypass preset", lambda: self.write_bypass(True), 3, 1, "device")
        self.button(bank, "Read bypass", lambda: self.submit("profile.bypass"), 3, 2, "device")
        ttk.Label(bank, textvariable=self.bypass_info).grid(row=4, column=0, columnspan=3, sticky="w")
        rules = self.section("Track rules", 2)
        self.switch = ttk.Checkbutton(rules, text="Automatically apply matching profiles",
                                      variable=self.enabled, command=lambda: self._local(self.save_rules))
        self.switch.grid(row=0, column=0, columnspan=3, sticky="w")
        self.rule_list = ttk.Combobox(rules, state="readonly", textvariable=self.rule_choice)
        self.rule_list.grid(row=1, column=0, columnspan=3, sticky="ew", pady=3)
        self.button(rules, "Add rule…", lambda: self.edit_rule(False), 2, 0, "rules_add")
        self.button(rules, "Edit rule…", lambda: self.edit_rule(True), 2, 1, "rules_edit")
        self.button(rules, "Remove rule", self.remove_rule, 2, 2, "rules_edit")
        self.button(rules, "Check current track", lambda: self.submit("profile.track"), 3, 0, "device")
        ttk.Label(rules, textvariable=self.rule_info, wraplength=385).grid(row=3, column=1, columnspan=2, sticky="w")
        if self.simulate:
            self.demo_track = tk.StringVar(self, value="Studio demo")
            ttk.Label(rules, text="Simulation track").grid(row=4, column=0, sticky="w")
            chooser = ttk.Combobox(rules, textvariable=self.demo_track, state="readonly",
                                    values=(*pc.DEMO_TRACKS, "Pause playback"))
            chooser.grid(row=4, column=1, columnspan=2, sticky="ew")
            chooser.bind("<<ComboboxSelected>>", lambda event: self.submit("profile.demo_track", self.demo_track.get()))
        ttk.Label(self, textvariable=self.status, wraplength=550).grid(row=3, column=0, sticky="w")
        try:
            self.library = pc.Library(parent.profile_dir)
            self.refresh()
        except (OSError, sqlite3.Error, ValueError) as exc:
            self.status.set(f"Could not open profile library. {exc}")
            self.library = None
            self.gate()
        self.bind("<Destroy>", lambda event: self._cancel_timer() if event.widget is self else None)

    def section(self, title, index):
        frame = ttk.LabelFrame(self, text=title, padding=8)
        frame.grid(row=index, column=0, sticky="ew", pady=(0, 7))
        for column in range(3):
            frame.columnconfigure(column, weight=1)
        return frame

    def button(self, parent, label, command, row, col, gate):
        button = ttk.Button(parent, text=label, command=lambda: self._local(command))
        button.grid(row=row, column=col, padx=2, pady=2, sticky="ew")
        self.buttons.append((button, gate))
        return button

    def _local(self, command):
        try:
            return command()
        except (OSError, sqlite3.Error, ValueError) as exc:
            self.status.set(str(exc))
            return False

    def gate(self):
        local = self.library is not None
        dev = self.connected and bool(self.device) and local
        gates = {"local": local, "selected": bool(self.data), "live": self.connected and local,
                 "selected_live": self.connected and bool(self.data), "device": dev,
                 "rules_add": dev and bool(self.data), "rules_edit": dev and bool(self.rules)}
        for button, key in self.buttons:
            button.state(["!disabled" if gates[key] else "disabled"])
        self.switch.state(["!disabled" if dev else "disabled"])

    def refresh(self):
        if self.library is None:
            self.gate()
            return
        self.data = self.library.profiles()
        names = sorted(self.data, key=lambda n: (n.casefold(), n))
        self.names.configure(values=names)
        if self.name.get() not in self.data:
            self.name.set(names[0] if names else "")
        extra = [n for n in names if n not in pc.STARTERS and pc.CURVE in self.data[n]]
        curves = [*pc.STARTERS, *extra]
        self.curves.configure(values=curves)
        if self.curve.get() not in curves:
            self.curve.set(curves[0])
        kv = self.library.device_value
        card = kv(self.device, "onboard/" + self.curve.get()) or {}
        saved = card.get("id")
        self.create_btn.configure(text=f"Recall #{saved}" if saved else "Save to headset…")
        label = f"Last save unconfirmed · {card['pending']}" if card.get("pending") else ""
        self.saved_info.set(label or (f"{card['name']}  ·  #{saved}" if saved else ""))
        favorite = kv(self.device, "remembered")
        self.remember_btn.configure(text=f"Recall #{favorite}" if favorite else "Recall remembered")
        self.config = kv(self.device, "rules")
        cfg = self.config or {}
        self.rules = cfg.get("items", [])
        self.enabled.set(bool(cfg.get("enabled")))
        options = [f"{r['profile']} · " + ", ".join(f"{key} = {r[key]}" for key in pc.FIELDS if r.get(key))
                   for r in self.rules]
        self.rule_list.configure(values=options)
        if self.rule_choice.get() not in options:
            self.rule_choice.set(options[0] if options else "")
        self.gate()
        if not favorite:
            self.remember_btn.state(["disabled"])

    def on_show(self):
        self._local(self.refresh)

    def set_device(self, address):
        if self.device != address:
            self.device = address or ""
            self.playback = pc.Playback()
            self._local(self.refresh)

    def connection_changed(self, connected):
        if self.connected != bool(connected):
            self.playback = pc.Playback()
        self.connected = bool(connected)
        if not self.connected:
            if self.rule_editor is not None:
                _, editor, _, _ = self.rule_editor
                if editor.winfo_exists():
                    editor.destroy()
                self.rule_editor = None
            self.bypass_info.set("")
            self.rule_info.set("")
            self.status.set("")
        self._local(self.refresh)
        self._schedule(500)

    def manual_change(self):
        if self.enabled.get():
            self.playback.manual_change()

    def capture(self):
        name = simpledialog.askstring("Save current sound", "Local profile name", parent=self)
        if name is None:
            return
        name = pc.name_for(name.strip())
        previous = self.data.get(name)
        if previous and not messagebox.askyesno("Replace profile?", name, parent=self):
            return
        curve = self.get_curve_draft() if self.include_curve.get() else None
        if self.include_curve.get() and not curve:
            raise ValueError("Enter a five-band curve in the Sound editor first.")
        self.submit("profile.capture", {"name": name, "curve": curve, "previous": previous})

    def apply(self, automatic, name=None):
        name = name if name is not None else self.name.get()
        if name not in self.data:
            return False
        return self.submit("profile.automatic" if automatic else "profile.apply",
                           {"name": name, "settings": self.data[name]})

    def view(self):
        name = self.name.get()
        lines = []
        for key, value in self.data[name].items():
            if key == pc.CURVE:
                lines.append("Five-band EQ  ·  Hz / Q / dB")
                lines.extend("    " + " / ".join(row) for row in pc.sound.curve_rows(value))
            else:
                feature = pc.sound.FEATURES[key]
                lines.append(f"{feature.label}    {feature.choices.get(value, value)}")
        text = "\n".join(lines)
        messagebox.showinfo(name, text, parent=self)

    def delete(self):
        name = self.name.get()
        if name and messagebox.askyesno("Delete local profile?", name, parent=self):
            self.library.delete(name, self.data[name])
            self.refresh()

    def merge(self, values):
        added, existing = self.library.merge(values)
        self.refresh()
        self.status.set(f"Added {added} profiles. {existing} already in library.")

    def starters(self):
        self.merge({n: {pc.CURVE: wire, "eq_enabled": "true"} for n,wire in pc.STARTERS.items()})

    def import_file(self):
        path = filedialog.askopenfilename(parent=self, filetypes=[("Profile JSON", "*.json"), ("All files", "*")])
        if path:
            with open(path, "rb") as f:
                scope, values = pc.decode_backup(f.read(pc.MAX_BYTES + 1))
            target = "simulation" if self.simulate else "headset"
            if messagebox.askyesno("Import profiles?", f"Add {len(values)} profiles from this {scope} backup to your {target} library? Different profiles with the same name receive numbered copies.", parent=self):
                self.merge(values)

    def export_file(self):
        path = filedialog.asksaveasfilename(parent=self, defaultextension=".json",
                                            initialfile="Zik-2-demo-profiles.json" if self.simulate else "Zik-2-profiles.json",
                                            filetypes=[("Profile JSON", "*.json")])
        if path:
            pc.export_to(path, pc.encode_backup(self.library.profiles(), self.simulate))
            self.status.set(f"Exported {Path(path).name}.")

    def onboard(self):
        label = self.curve.get()
        wire = pc.STARTERS.get(label) or self.data[label][pc.CURVE]
        prior = self.library.device_value(self.device, "onboard/" + label)
        if prior and prior.get("id"):
            self.submit("profile.recall", prior["id"])
            return
        text = f"Enable EQ, send the {label} curve, and create a new preset in these headphones?"
        if prior and prior.get("pending"):
            text += f"\n\nThe previous save ({prior['pending']}) was unconfirmed. Another save could create a duplicate."
        if messagebox.askyesno("Create headset preset?", text, parent=self):
            self.submit("profile.create", {"library": self.library, "device": self.device, "label": label,
                                           "curve": wire, "prior": prior})

    def write_bypass(self, enabled):
        if self.submit("profile.bypass", enabled):
            self.manual_change()

    def remembered(self):
        value = self.library.device_value(self.device, "remembered")
        if value:
            self.submit("profile.recall", value)

    def enter_id(self):
        value = simpledialog.askinteger("Recall headset preset", "Existing preset ID", parent=self,
                                        minvalue=1, maxvalue=2147483647)
        if value:
            self.submit("profile.recall", value)

    def save_rules(self, rules=None):
        update = {"enabled": self.enabled.get(), "items": self.rules if rules is None else rules}
        try:
            self.library.set_value(self.device, "rules", update, expected=self.config)
        finally:
            self.refresh()
        self.playback = pc.Playback()
        self.generation += 1
        self._schedule(500)

    def edit_rule(self, editing):
        index = self.rule_list.current() if editing else -1
        old = self.rules[index] if index >= 0 else {}
        dialog = tk.Toplevel(self)
        dialog.title("Edit track rule" if editing else "Add track rule")
        dialog.transient(self.winfo_toplevel())
        body = ttk.Frame(dialog, padding=12)
        body.pack(fill="both", expand=True)
        profile = tk.StringVar(body, value=old.get("profile", self.name.get()))
        ttk.Label(body, text="Apply profile").grid(row=0, column=0, sticky="w")
        ttk.Combobox(body, values=sorted(self.data), textvariable=profile, state="readonly").grid(row=0, column=1)
        values = {}
        for row, key in enumerate(pc.FIELDS, 1):
            ttk.Label(body, text=key.title()).grid(row=row, column=0, sticky="w")
            values[key] = tk.StringVar(body, value=old.get(key, ""))
            ttk.Entry(body, textvariable=values[key]).grid(row=row, column=1, pady=2, sticky="ew")
        self.editor_serial += 1
        editor = self.editor_serial
        feedback = tk.StringVar(body)
        self.rule_editor = (editor, dialog, values, feedback)
        def use_track():
            if not self.submit("profile.rule_track", editor):
                feedback.set("The headset is busy. Try again after the current command.")
        ttk.Button(body, text="Use current track", command=use_track).grid(row=5, column=0, columnspan=2, sticky="ew")
        ttk.Label(body, textvariable=feedback, wraplength=260).grid(row=6, columnspan=2, sticky="w")
        device, original_config = self.device, self.config
        def save():
            rule = {key: v.get().strip() for key,v in values.items()}
            if not self.connected or self.device != device or self.config != original_config:
                feedback.set("Headset or rules changed. Reopen this editor.")
                return
            if profile.get() not in self.data or not any(rule.values()):
                feedback.set("Select a local profile and enter at least one matching field.")
                return
            if any(i != index and all(pc.norm(r.get(k)) == pc.norm(rule[k]) for k in pc.FIELDS)
                   for i,r in enumerate(self.rules)):
                feedback.set("A rule already uses these conditions.")
                return
            rule["profile"] = profile.get()
            rules = list(self.rules)
            if index >= 0:
                rules[index] = rule
            else:
                rules.append(rule)
            try:
                self.save_rules(rules)
            except (OSError, ValueError, sqlite3.Error) as exc:
                feedback.set(str(exc))
                return
            dialog.destroy()
        ttk.Button(body, text="Cancel", command=dialog.destroy).grid(row=7, column=0)
        ttk.Button(body, text="Save rule", command=save).grid(row=7, column=1)
        dialog.grab_set()

    def remove_rule(self):
        index = self.rule_list.current()
        if index >= 0 and messagebox.askyesno("Remove track rule?", self.rule_choice.get(), parent=self):
            self.save_rules([r for i,r in enumerate(self.rules) if i != index])

    def _cancel_timer(self):
        if self.timer is not None:
            self.after_cancel(self.timer)
            self.timer = None

    def _schedule(self, delay):
        self._cancel_timer()
        if self.connected and self.enabled.get() and self.rules:
            self.timer = self.after(delay, self._tick)

    def _tick(self):
        self.timer = None
        if self.connected and self.enabled.get() and self.rules:
            accepted = self.grab_current() is None and self.submit("profile.tick", self.generation)
            self._schedule(12000 if accepted else 2000)

    def render(self, action, result):
        self._local(lambda: self._render(action, result))

    def _render(self, action, result):
        if action == "profile.capture":
            name = result["name"]
            self.library.save(name, result["settings"], result["previous"])
            self.name.set(name)
            self.status.set(f"Saved {name} locally.")
        elif action in ("profile.apply", "profile.automatic"):
            if action == "profile.apply":
                self.manual_change()
            self.status.set(f"Applied {result['name']} · {result['count']} settings.")
        elif action in ("profile.track", "profile.demo_track"):
            match = pc.rule_match(self.rules, result, self.data)
            desc = " · ".join(result.get(key, "") for key in ("artist", "title") if result.get(key))
            self.rule_info.set(f"{desc or 'Track unavailable'} · {match or 'No matching rule'}")
            if action == "profile.demo_track":
                self._schedule(350)
        elif action == "profile.rule_track":
            if self.rule_editor:
                serial, editor, values, feedback = self.rule_editor
                if serial == result["editor"] and editor.winfo_exists():
                    track = result["track"]
                    if any(track.get(k, "").strip() for k in pc.FIELDS):
                        for key, value in values.items():
                            value.set(track.get(key, "").strip())
                        feedback.set("Clear any fields you don’t want the rule to match.")
                    else:
                        feedback.set("No track details supplied.")
            return
        elif action == "profile.tick":
            if (self.connected and self.enabled.get() and self.grab_current() is None
                    and self.generation == result["generation"]):
                name = self.playback.observe(self.rules, result["track"], self.data)
                if name and self.apply(True, name):
                    self.playback.applied()
            return
        elif action in ("profile.current", "profile.recall"):
            if action == "profile.recall":
                self.manual_change()
            self.library.set_value(self.device, "remembered", result)
            self.status.set(f"Remembered active preset #{result}." if action.endswith("current") else f"Headset confirmed preset #{result}.")
        elif action == "profile.bypass":
            self.bypass_info.set("Preset bypassed" if result else "Preset enabled · bypass off")
        elif action == "profile.create":
            self.manual_change()
            self.status.set(f"Saved {result['name']} as #{result['id']} · " +
                            ("active" if result["active"] else "active selection unconfirmed"))
        self.refresh()

    def command_failed(self, action, message):
        if action != "profile.tick":
            self.status.set(message)
        if action == "profile.rule_track" and self.rule_editor:
            _, editor, _, feedback = self.rule_editor
            if editor.winfo_exists():
                feedback.set(message)
        self._local(self.refresh)
