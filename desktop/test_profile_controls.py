"""Regression coverage for Android profile compatibility and durable headset preset receipts."""
from pathlib import Path
import json
import tempfile
import unittest
from unittest.mock import Mock, patch
import xml.etree.ElementTree as ET

import profile_controls as pc
from zik_protocol import Rejected, ZikHeadset


class BackupTests(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.directory = Path(temp.name)
        self.lib = pc.Library(self.directory)
        self.settings = {"eq_enabled": "true"}
        self.other = {"eq_enabled": "false"}

    def test_imports_original_android_pack_and_writes_android_format(self):
        source = Path(__file__).resolve().parents[1] / "presets" / "zik2-starter.json"
        scope, packs = pc.decode_backup(source.read_bytes())
        self.assertEqual(scope, "headset")
        self.assertEqual({n: values[pc.CURVE] for n,values in packs.items()}, pc.STARTERS)
        self.assertEqual(self.lib.merge(packs), (2, 0))
        dest = self.directory / "backup.json"
        pc.export_to(dest, pc.encode_backup(self.lib.profiles()))
        self.assertEqual(pc.decode_backup(dest.read_bytes()), (scope, packs))
        self.assertEqual(pc.decode_backup(pc.encode_backup(packs, True)), ("demo", packs))

    def test_conflicts_merge_atomically_and_reimport_is_idempotent(self):
        self.lib.save("mix", self.settings)
        incoming = {"mix": self.other, "mix (2)": self.settings}
        self.assertEqual(self.lib.merge(incoming), (2, 0))
        self.assertEqual(self.lib.profiles()["mix (3)"], self.other)
        self.assertEqual(self.lib.merge(incoming), (0, 2))
        with self.assertRaises(ValueError):
            self.lib.save("mix", self.other)
        with self.assertRaises(ValueError):
            self.lib.delete("mix", self.other)
        self.lib.save("mix", self.other, previous=self.settings)
        self.lib.delete("mix", self.other)
        self.assertNotIn("mix", self.lib.profiles())

    def test_invalid_backups_are_rejected_before_any_merge(self):
        for bad in (b'{"format":"x","format":"x"}', b"{}x", b"\xff", b" " * (pc.MAX_BYTES+1)):
            with self.assertRaises(ValueError):
                pc.decode_backup(bad)
        doc = json.loads(pc.encode_backup({"Named": self.settings}))
        for changes in ({"version": True}, {"version": 1.0}, {"extra": 0}, {"profiles": doc["profiles"]*2}):
            with self.assertRaises(ValueError):
                pc.decode_backup(json.dumps({**doc, **changes}).encode())
        for invalid in ({}, {"eq_enabled": True}, {"head_detection": "true"},
                        {"thumb": "0,0", pc.CURVE: pc.STARTERS["Reference"]}):
            with self.assertRaises(ValueError):
                self.lib.merge({"OK": self.other, "Invalid": invalid})
        self.assertEqual(self.lib.profiles(), {})

    def test_device_records_are_persistent_and_isolated(self):
        self.lib.set_value("A", "remembered", 1)
        self.assertEqual(pc.Library(self.directory).device_value("A","remembered"), 1)
        self.assertIsNone(self.lib.device_value("B","remembered"))
        with self.assertRaises(ValueError):
            self.lib.set_value("A", "remembered", 2, expected=None)
        self.assertEqual(self.lib.device_value("A","remembered"), 1)


class RuleTests(unittest.TestCase):
    def setUp(self):
        self.rules = [{"profile":"artist","artist":"Zik"}, {"profile":"both","artist":"Zik","album":"One"},
                      {"profile":"title","title":"Café"}, {"profile":"missing","title":"Café","artist":"Zik"}]
        self.names = {"artist","both","title"}

    def test_precedence_unicode_and_sparse_metadata(self):
        self.assertEqual(pc.rule_match(self.rules, {"artist":"zik","title":"Cafe\u0301"},self.names),"title")
        self.assertEqual(pc.rule_match(self.rules, {"artist":" Zik ","title":"Café","album":"One"}, self.names), "both")
        play = pc.Playback()
        self.assertIsNone(play.observe(self.rules, {"playing":"false","artist":"Zik"},self.names))
        self.assertIsNone(play.observe(self.rules, {"playing":"true","album":"One"}, self.names))
        track = {"playing":"true","artist":"Zik","album":"One","title":"song"}
        self.assertEqual(play.observe(self.rules, track, self.names),"both")
        play.applied()
        self.assertIsNone(play.observe(self.rules, track,self.names))
        self.assertEqual(play.observe(self.rules, {**track,"title":"next"},self.names),"both")

    def test_manual_change_suppresses_current_track_only(self):
        play = pc.Playback()
        play.manual_change()
        track = {"playing":"1","artist":"Zik","title":"one"}
        self.assertIsNone(play.observe(self.rules, track, self.names))
        self.assertIsNone(play.observe(self.rules, {**track, "playing":"false"}, self.names))
        self.assertEqual(play.observe(self.rules, {**track, "title":"two"}, self.names), "artist")


class PresetTests(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.lib = pc.Library(temp.name)
        self.h = ZikHeadset.simulated()
        self.addCleanup(self.h.close)
        self.arg = {"label": "Gentle bass", "curve": pc.STARTERS["Gentle bass"], "library": self.lib,
                    "device": "test-A", "prior": None}

    def test_create_and_recall_verified_id_bypass_and_save_counter(self):
        out = pc.perform(self.h, "profile.create", self.arg)
        self.assertTrue(out["active"])
        self.assertEqual(out["id"], 2)
        self.assertEqual(out["counter"], 1)
        stored = self.lib.device_value("test-A", "onboard/Gentle bass")
        self.assertEqual(stored["id"], 2)
        self.assertIsNone(self.lib.device_value("test-B", "onboard/Gentle bass"))
        self.assertTrue(pc.perform(self.h, "profile.bypass", True))
        self.assertFalse(pc.perform(self.h, "profile.bypass", False))
        self.assertEqual(pc.perform(self.h, "profile.recall", 1), 1)
        self.assertEqual(pc.perform(self.h, "profile.recall", 2), 2)
        with self.assertRaises(ValueError):
            pc.perform(self.h, "profile.create", {**self.arg, "prior": stored})
        with self.assertRaises(ValueError):
            pc.perform(self.h, "profile.create", self.arg)
        self.assertEqual(self.h._get(pc.PRESET+"/counter", "preset")["counter"], "1")

    def test_uncertain_save_requires_explicit_new_attempt(self):
        original = self.h._request
        def ambiguous(base, method, query=""):
            if base == pc.PRESET+"/save":
                reply = ET.Element("answer")
                ET.SubElement(reply, "preset", id="3")
                nested = ET.SubElement(reply, "notify")
                ET.SubElement(nested, "preset", id="2")
                return reply
            return original(base, method, query)
        with patch.object(self.h, "_request", ambiguous):
            with self.assertRaisesRegex(OSError, "Save unconfirmed"):
                pc.perform(self.h, "profile.create", self.arg)
        record = self.lib.device_value("test-A", "onboard/Gentle bass")
        self.assertIn("pending", record)
        with self.assertRaisesRegex(ValueError, "record changed"):
            pc.perform(self.h, "profile.create", self.arg)
        receipt = pc.perform(self.h, "profile.create", {**self.arg, "prior":record})
        self.assertTrue(receipt["active"])

    def test_firmware_gate_and_declined_save_allow_retry(self):
        with patch.object(self.h, "_firmware", return_value="2.99"), patch.object(pc.sound,"write") as write:
            with self.assertRaises(ValueError):
                pc.perform(self.h, "profile.create", self.arg)
            write.assert_not_called()
        original = self.h._request
        def reject(base, method, query=""):
            if base == pc.PRESET + "/save":
                raise Rejected("no room")
            return original(base, method, query)
        with patch.object(self.h, "_request", reject), self.assertRaises(Rejected):
            pc.perform(self.h, "profile.create", self.arg)
        self.assertIsNone(self.lib.device_value("test-A", "onboard/Gentle bass"))

    def test_local_capture_applies_flags_after_params_and_reports_partial_write(self):
        snap = pc.perform(self.h, "profile.capture", {"curve":pc.STARTERS["Reference"]})
        self.assertIn(pc.CURVE, snap["settings"])
        self.assertNotIn("thumb", snap["settings"])
        writes = []
        def fail_after_param(h, key, value):
            writes.append(key)
            if key == "eq_enabled":
                raise Rejected("no")
        with patch.object(pc.sound,"write",fail_after_param), self.assertRaisesRegex(OSError,"2 sound settings"):
            pc.apply_profile(self.h, {"eq_enabled":"true","concert_angle":"120", pc.CURVE:pc.STARTERS["Reference"]})
        self.assertEqual(writes, ["concert_angle", pc.CURVE, "eq_enabled"])

    def test_simulated_track_switch_and_physical_gate(self):
        track = pc.perform(self.h, "profile.demo_track", "Night drive")
        self.assertEqual(track["artist"], "Northline")
        self.assertEqual(pc.perform(self.h,"profile.tick", 3), {"generation":3, "track":track})
        self.assertEqual(pc.perform(self.h, "profile.demo_track", "Pause playback")["playing"], "false")
        physical = Mock()
        with self.assertRaises(ValueError):
            pc.perform(physical,"profile.demo_track","Night drive")
        physical._get.assert_not_called()


class PanelTests(unittest.TestCase):
    def test_offline_library_and_rule_dispatch_through_panel(self):
        import os
        import sys
        import tkinter as tk
        from tkinter import ttk
        from profile_panel import ProfilePanel

        if sys.platform.startswith("linux") and not os.environ.get("DISPLAY"):
            self.skipTest("native GUI test requires a Linux display")
        window = tk.Tk()
        self.addCleanup(window.destroy)
        window.withdraw()
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        host = ttk.Frame(window)
        host.profile_dir = Path(temp.name)
        commands = []

        def submit(action, value=None):
            commands.append((action, value))
            return True

        panel = ProfilePanel(host, submit, simulate=True)
        panel.starters()
        self.assertEqual(set(panel.data), set(pc.STARTERS))
        self.assertIn("disabled", panel.create_btn.state())
        panel.set_device("simulation")
        panel.connection_changed(True)
        self.assertNotIn("disabled", panel.create_btn.state())
        panel.enabled.set(True)
        panel.save_rules([{"profile":"Gentle bass", "title":"Night drive"}])
        playing = {"title":"Night drive", "playing":"true"}
        panel.render("profile.tick", {"generation":panel.generation, "track":playing})
        self.assertEqual(commands[-1][0], "profile.automatic")
        self.assertEqual(commands[-1][1]["name"], "Gentle bass")
        panel.render("profile.tick", {"generation":panel.generation, "track":playing})
        self.assertEqual(len(commands), 1)
        panel.connection_changed(False)
        self.assertIn("disabled", panel.create_btn.state())
        self.assertIsNone(panel.timer)
