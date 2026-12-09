import hashlib
import os
from pathlib import Path
import sys
import tempfile
import tkinter as tk
from tkinter import ttk
import unittest
from unittest.mock import patch

import sound_controls as sound
from sound_panel import SoundPanel
from zik_protocol import ReadUnavailable, Rejected, ZikHeadset


class WheelCalibration(unittest.TestCase):
    def test_original_android_full_grid(self):
        digest = hashlib.sha256()
        for radius in range(101):
            for angle in range(360):
                digest.update(bytes(int(level * 2) % 256 for level in sound.wheel_gains(radius, angle)))
        self.assertEqual(digest.hexdigest(), "e98df0710ee7b4c374f0747ea66459466b57b52bffdf0c6aa3dcae34718f2a11")
        self.assertEqual(sound.wheel_argument("83,227"), "5.0,1.5,0.5,0.5,3.0,83,227")

    def test_curve_matches_android_values_preserving_each_band(self):
        rows = list(reversed(sound.curve_rows(sound.GENTLE_BASS)))
        self.assertEqual(sound.encode_curve(rows), sound.GENTLE_BASS)
        rows[0] = ("8000.00", "0,80", "-0.00")
        self.assertEqual(sound.encode_curve(rows), sound.GENTLE_BASS)
        for entry in (("8000.1", "1", "0"), ("700", "0.29", "0"), ("20001", "1", "0"),
                      ("100", "4", "12.01"), ("nan", "1", "0"), ("100", "1", "1e1")):
            with self.subTest(entry=entry), self.assertRaises(ValueError):
                sound.encode_curve([entry, *rows[1:]])

    def test_rejects_bad_inputs_before_writing(self):
        with self.assertRaises(ValueError):
            sound.canonical("thumb", "51,360")
        with self.assertRaises(ValueError):
            sound.canonical("eq_enabled", "true&value=9")
        self.assertEqual(sound.canonical("thumb", "0,359"), "0,0")
        self.assertEqual(sound._decode("thumb", {"r": "50", "theta": "360"}), "50,0")


class SoundWire(unittest.TestCase):
    def setUp(self):
        self.state = {}
        self.peer = ZikHeadset.simulated(self.state)
        self.addCleanup(self.peer.close)

    def test_reads_all_features_and_verifies_command_paths(self):
        defaults = sound.perform(self.peer, "sound.read")
        self.assertEqual(set(defaults), set(sound.FEATURES))
        changes = {"eq_enabled": "false", "eq_smart_tune": "true", "noise_phone_mode": "aoc,2",
                   "thumb": "83,227", "noise_mode": "off,0", "noise_enabled": "false"}
        for key, value in changes.items():
            self.assertEqual(sound.perform(self.peer, "sound.set", (key, value)), {key: value})
        stage = {"concert_room": "jazz", "concert_angle": "60", "concert_enabled": "true"}
        self.assertEqual(sound.perform(self.peer, "sound.stage", stage), stage)
        self.assertEqual(sound.snapshot(self.peer), {**defaults, **changes, **stage})

    def test_acknowledged_curve_has_no_band_readback(self):
        with patch.object(self.peer, "_request", wraps=self.peer._request) as send:
            self.assertEqual(sound.perform(self.peer, "sound.curve", sound.GENTLE_BASS), {sound.CURVE: sound.GENTLE_BASS})
            self.assertEqual(send.call_args_list[0].args, (sound.CURVE_PATH, "set", "?arg=" + sound.GENTLE_BASS))
            self.assertEqual(send.call_count, 1)
        self.assertNotIn(sound.CURVE, sound.snapshot(self.peer))
        with self.assertRaises(Rejected):
            self.peer._request(sound.FEATURES["thumb"].writer, "set", "?arg=0,0,0,0,0,83,227")

    def test_declined_optional_read_and_mismatched_confirmation(self):
        original = self.peer._get
        def omit_calls(base, tag):
            if base == sound.FEATURES["noise_phone_mode"].reader:
                raise Rejected("Unavailable during call")
            return original(base, tag)
        with patch.object(self.peer, "_get", side_effect=omit_calls):
            self.assertEqual(set(sound.snapshot(self.peer)), set(sound.FEATURES) - {"noise_phone_mode"})
        with patch.object(self.peer, "_get", return_value={"enabled": "true"}):
            with self.assertRaisesRegex(OSError, "read back as true"):
                sound.write(self.peer, "eq_enabled", "false")

    def test_full_stage_validates_before_write_and_refreshes(self):
        with patch.object(self.peer, "_request", wraps=self.peer._request) as send:
            with self.assertRaises(ValueError):
                sound.perform(self.peer, "sound.stage",
                              {"concert_room": "concert", "concert_angle": "15", "concert_enabled": "true"})
            send.assert_not_called()
        self.peer._late_reads.add(sound.FEATURES["concert_angle"].reader)
        with patch.object(self.peer, "_request", wraps=self.peer._request) as send:
            with self.assertRaises(ReadUnavailable):
                sound.write(self.peer, "concert_angle", "180")
            send.assert_not_called()


@unittest.skipIf(sys.platform.startswith("linux") and not os.getenv("DISPLAY"), "Tk needs a display")
class SoundWidgets(unittest.TestCase):
    def test_staged_changes_drafts_and_simulated_readback(self):
        root = tk.Tk()
        self.addCleanup(root.destroy)
        root.withdraw()
        nb = ttk.Notebook(root)
        with tempfile.TemporaryDirectory() as directory:
            nb.profile_dir = Path(directory)
            queue = []
            panel = SoundPanel(nb, lambda action, arg: queue.append((action, arg)))
            nb.add(panel, text="Sound")
            peer = ZikHeadset.simulated()
            self.addCleanup(peer.close)
            panel.set_device_key("Zik A")
            panel.connection_changed(True)
            panel.on_show()
            self.assertEqual(queue, [("sound.read", None)])
            action, argument = queue.pop()
            panel.render(action, sound.perform(peer, action, argument))
            panel.on_show()
            self.assertFalse(queue)
            panel._set_position("83,227")
            self.assertFalse(queue)
            panel._apply_wheel()
            action, argument = queue.pop()
            panel.render(action, sound.perform(peer, action, argument))
            self.assertEqual(panel.values["thumb"], "83,227")
            panel._set_curve(sound.GENTLE_BASS)
            panel._save_draft()
            panel.connection_changed(False)
            panel.set_device_key("Zik B")
            self.assertEqual(panel.get_curve_draft(), sound.FLAT)
            panel.set_device_key("Zik A")
            self.assertEqual(panel.get_curve_draft(), sound.GENTLE_BASS)
            self.assertEqual(str(panel.read_button["state"]), "disabled")
            self.assertFalse(queue)
