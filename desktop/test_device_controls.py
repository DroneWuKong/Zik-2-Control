"""Device features verified through real framed requests to a simulated Zik."""
import os
from pathlib import Path
import sys
import unittest
from unittest.mock import patch
import xml.etree.ElementTree as ET

import device_controls as dc
import device_panel
from zik_protocol import _SimulatedStream, ZikHeadset


class DeviceStream(_SimulatedStream):
    def __init__(self):
        super().__init__()
        self.device_state = {}
        self.paths = []
        self.omit = set()
        self.ignore = set()

    def respond(self, answer, path, query):
        self.paths.append((path, query))
        if path in self.omit:
            answer.set("error", "true")
        elif path in self.ignore:
            return
        elif path == dc.BYPASS + "/get":
            ET.SubElement(answer, "preset", bypass="false")
        elif path == dc.COUNTER + "/get":
            ET.SubElement(answer, "preset", counter="0")
        elif not dc.simulate(answer, path, query, self.device_state):
            super().respond(answer, path, query)


class DeviceTests(unittest.TestCase):
    def setUp(self):
        self.stream = DeviceStream()
        self.h = ZikHeadset.open(self.stream)
        self.addCleanup(self.h.close)

    def call(self, key, value=None):
        return dc.perform(self.h, "device." + key, value)

    def test_initial_settings_are_all_reads(self):
        self.assertEqual(self.call("settings"), {
            "name": "Parrot Zik 2.0", "auto": True, "power": 30, "caller": False,
            "voice": "en-GB", "travel": False,
        })
        self.assertTrue(all(path.endswith("/get") for path, _ in self.stream.paths))
        self.stream.omit.add(dc.AUTO + "/get")
        state = self.call("settings")
        self.assertIsNone(state["auto"])
        self.assertEqual(state["power"], 30)

    def test_auto_and_power_read_back(self):
        self.assertFalse(self.call("auto", False))
        self.assertEqual(self.call("power", 0), 0)
        self.assertEqual(self.stream.paths, [
            (dc.AUTO + "/set", "arg=false"), (dc.AUTO + "/get", ""),
            (dc.POWER + "/set", "arg=0"), (dc.POWER + "/get", ""),
        ])
        self.stream.ignore.add(dc.POWER + "/set")
        with self.assertRaisesRegex(OSError, "different"):
            self.call("power", 5)
        for x in (True, 7, "30"):
            with self.assertRaises(ValueError):
                self.call("power", x)

    def test_friendly_name_uses_literal_query_and_compares_readback(self):
        self.assertEqual(self.call("name", "S25’s Zik <2>"), "S25’s Zik <2>")
        self.assertEqual(self.stream.paths, [
            (dc.NAME + "/set", "arg=S25’s Zik <2>"), (dc.NAME + "/get", ""),
        ])
        self.stream.ignore.add(dc.NAME + "/set")
        with self.assertRaisesRegex(OSError, "different Bluetooth name"):
            self.call("name", "Another")
        self.stream.paths.clear()
        for name in ("", "  ", "x" * 36, "🌕" * 18, "x&y", "x?y", "x%y", "x#y", "x\u007f", "\ud800", None):
            with self.assertRaises(ValueError):
                self.call("name", name)
        self.assertEqual(self.stream.paths, [])

    def test_caller_voice_readback_and_installed_pack(self):
        self.assertTrue(self.call("caller", True))
        self.assertEqual(self.stream.paths, [
            (dc.SOFTWARE + "/get", ""), (dc.TTS + "/enable", ""), (dc.TTS + "/get", ""),
        ])
        self.stream.device_state["device"]["voice"] = "none"
        self.assertFalse(self.call("caller", False))
        self.stream.paths.clear()
        with self.assertRaisesRegex(ValueError, "voice pack"):
            self.call("caller", True)
        self.assertEqual(self.stream.paths, [(dc.SOFTWARE + "/get", "")])

    def test_travel_enable_acknowledgement_is_required_and_no_read_after_enable(self):
        self.stream.omit.add(dc.TRAVEL + "/enable")
        with self.assertRaises(OSError):
            self.call("travel", True)
        self.stream.paths.clear()
        self.stream.omit.clear()
        self.assertTrue(self.call("travel", True))
        self.assertEqual(self.stream.paths, [(dc.TRAVEL + "/enable", "")])
        self.assertFalse(self.call("travel", False))
        self.assertEqual(self.stream.paths[-2:], [(dc.TRAVEL + "/disable", ""), (dc.TRAVEL + "/get", "")])

    def test_media_and_firmware_preserve_valid_zero_and_unreadable_fields(self):
        self.stream.device_state["metadata"] = {"title": "A & B", "playing": "false"}
        result = self.call("playback")
        self.assertEqual(result["Title"], "A & B")
        self.assertEqual(result["Active preset ID"], 0)
        self.assertEqual(result["Bypass"], "Off")
        self.assertEqual(result["Sync counter"], 0)
        self.assertEqual(result["Playback"], "Paused")
        self.assertIsNone(result["Artist"])
        self.stream.omit.add(dc.META + "/get")
        self.assertEqual(self.call("playback")["Audio input"], "a2dp")
        self.assertEqual(self.call("firmware"), {
            "Main firmware": "2.05", "PIC firmware": "3", "Voice pack": "en-GB",
            "Active preset ID": 0, "Headset volume (raw)": 365,
        })
        self.assertIsNone(dc._unsigned("-1"))
        self.assertIsNone(dc._unsigned("9999999999"))

    def test_noise_excludes_negative_sentinel_and_keeps_raw_numeric_fields(self):
        self.assertEqual(self.call("noise"), {})
        with patch.object(self.h, "_get", return_value={"value": "0", "outside": "301",
                                                        "inside": "-1", "enabled": "false"}):
            self.assertEqual(self.call("noise"), {"value": "0", "outside": "301"})

    def test_pending_read_guards_against_unconfirmable_writes(self):
        for key, base, val in (("travel", dc.TRAVEL, False), ("auto", dc.AUTO, True),
                               ("name", dc.NAME, "New"), ("power", dc.POWER, 15),
                               ("caller", dc.TTS, False)):
            self.h._late_reads.add(base)
            with self.assertRaises(OSError):
                self.call(key, val)
        self.assertEqual(self.stream.paths, [])


class DesktopAudioSettings(unittest.TestCase):
    def test_copied_firmware_report_works_with_project_stock_checker(self):
        with patch.object(sys, "path", [str(Path(__file__).resolve().parents[1] / "tools"), *sys.path]):
            from stock_205 import report_version
        for demo in (True, False):
            report = device_panel.copyable_report("firmware", "Main firmware    2.05", demo)
            if demo:
                with self.assertRaisesRegex(ValueError, "simulated"):
                    report_version(report)
            else:
                self.assertEqual(report_version(report), "2.05")

    @patch.object(device_panel.subprocess, "Popen")
    @patch.object(device_panel.shutil, "which", side_effect=lambda name: "/usr/bin/" + name)
    def test_frozen_linux_uses_system_libraries_for_audio_settings(self, which, popen):
        with patch.object(device_panel.sys, "platform", "linux"), patch.object(device_panel.sys, "frozen", True, create=True):
            with patch.dict(os.environ, {"XDG_CURRENT_DESKTOP": "KDE",
                                         "LD_LIBRARY_PATH": "/tmp/_MEI", "LD_LIBRARY_PATH_ORIG": "/usr/lib"}):
                device_panel.open_sound_settings()
        self.assertEqual(popen.call_args.args[0], ["/usr/bin/kcmshell6", "kcm_pulseaudio"])
        self.assertEqual(popen.call_args.kwargs["env"]["LD_LIBRARY_PATH"], "/usr/lib")

    def test_windows_opens_output_selector(self):
        with patch.object(device_panel.sys, "platform", "win32"), patch.object(os, "startfile", create=True) as launch:
            device_panel.open_sound_settings()
        launch.assert_called_once_with("ms-settings:sound")


class DeviceWidgets(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        try:
            cls.root = device_panel.tk.Tk()
        except device_panel.tk.TclError as exc:
            raise unittest.SkipTest(f"Tk display unavailable: {exc}")
        cls.root.withdraw()

    @classmethod
    def tearDownClass(cls):
        cls.root.destroy()

    def setUp(self):
        self.calls = []
        self.panel = device_panel.DevicePanel(self.root, lambda a, v=None: self.calls.append((a, v)))
        self.addCleanup(self.panel.destroy)
        self.headset = ZikHeadset.open(DeviceStream())
        self.addCleanup(self.headset.close)

    def test_travel_confirmation_cancels_without_submitting(self):
        self.panel.connection_changed(True)
        self.panel.on_show()
        self.assertEqual(self.calls, [("device.settings", None)])
        self.panel.render("device.settings", dc.perform(self.headset, "device.settings"))
        travel = self.panel.fields["travel"]
        with patch.object(device_panel.messagebox, "askyesno", return_value=False) as confirm:
            travel.set("On")
            self.panel._choice("travel")
        confirm.assert_called_once()
        self.assertEqual(travel.get(), "Off")
        self.assertEqual(self.calls, [("device.settings", None)])

    def test_disconnect_clears_readings_and_leaves_local_firmware_tool_available(self):
        self.panel.connection_changed(True)
        self.panel.render("device.playback", dc.perform(self.headset, "device.playback"))
        self.assertIn("a2dp", self.panel.reports["playback"])
        self.panel.connection_changed(False)
        self.assertFalse(self.panel.reports)
        self.assertFalse(self.panel.report_text["playback"].get())
        self.assertTrue(self.panel.read_playback.instate(["disabled"]))
        self.assertFalse(self.panel.check_btn.instate(["disabled"]))


if __name__ == "__main__":
    unittest.main()
