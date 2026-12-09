"""Controller regressions runnable without a display, radio or paired device."""

import queue
import threading
import unittest
from unittest.mock import Mock, patch

from zik_desktop import Connection, ControlPanel, address_from, number_from
from zik_protocol import HeadsetState


class DesktopInputTests(unittest.TestCase):
    def test_paired_device_entry_and_manual_address(self):
        self.assertEqual(address_from("My Zik · aa:bb:cc:dd:ee:ff"), "AA:BB:CC:DD:EE:FF")
        self.assertEqual(address_from(" AA-BB-CC-DD-EE-FF "), "AA:BB:CC:DD:EE:FF")
        with self.assertRaises(ValueError):
            address_from("Keyboard")

    def test_invalid_ids_and_channels_do_not_reach_the_headset(self):
        self.assertEqual(number_from(" 1 ", "preset ID", 2**31 - 1), 1)
        for invalid in ("", "-1", "0", "1.0", "2147483648", "1/get", "9" * 100):
            with self.subTest(invalid=invalid), self.assertRaises(ValueError):
                number_from(invalid, "preset ID", 2**31 - 1)
        with self.assertRaises(ValueError):
            number_from("31", "channel", 30)


class DesktopWorkerTests(unittest.TestCase):
    def setUp(self):
        self.events = queue.Queue()

    def event(self, worker, kind):
        origin, actual, value = self.events.get(timeout=3)
        self.assertIs(origin, worker)
        self.assertEqual(actual, kind, value)
        return value

    def test_simulated_read_and_recall_run_on_same_serial_connection(self):
        with patch("zik_desktop.open_socket", side_effect=AssertionError("Simulator used a physical socket")):
            worker = Connection(self.events, "", None, True)
            worker.start()
            try:
                self.event(worker, "linked")
                action, before = self.event(worker, "result")
                self.assertEqual(action, "refresh")
                self.assertEqual(before.active_preset, 0)
                self.assertFalse(before.head_detection)
                worker.commands.put(("preset", 1))
                self.assertEqual(self.event(worker, "result"), ("preset", 1))
                worker.commands.put(("refresh", None))
                self.assertEqual(self.event(worker, "result")[1].active_preset, 1)
            finally:
                worker.stop()
                worker.join(3)
        self.assertFalse(worker.is_alive())
        self.assertIsNone(self.event(worker, "stopped"))

    def test_cancel_while_opening_never_sends_a_handshake_or_update(self):
        entered, release = threading.Event(), threading.Event()
        stream = Mock()

        def opening(address, channel=None):
            entered.set()
            if not release.wait(3):
                raise AssertionError("Opening fixture timed out")
            return stream

        with patch("zik_desktop.open_socket", opening), patch("zik_desktop.ZikHeadset.open") as handshake:
            worker = Connection(self.events, "AA:BB:CC:DD:EE:FF", None, False)
            worker.start()
            try:
                self.assertTrue(entered.wait(3))
                worker.stop()
            finally:
                release.set()
                worker.join(3)
            handshake.assert_not_called()
        self.assertIsNone(self.event(worker, "stopped"))
        stream.close.assert_called_once()

    def test_wrong_preset_does_not_show_as_confirmed(self):
        worker = Connection(self.events, "", None, True)
        worker.start()
        try:
            self.event(worker, "linked")
            self.event(worker, "result")
            worker.commands.put(("preset", 482))
            action, why = self.event(worker, "command_error")
            self.assertEqual(action, "preset")
            self.assertTrue(why)
            panel = ControlPanel.__new__(ControlPanel)
            panel.state = HeadsetState("2.05", "80%", False, 1, "off,0")
            panel._update_controls = Mock()
            panel._paint_state = Mock()
            panel._message = Mock()
            panel._event("command_error", (action, why))
            self.assertIsNone(panel.state.active_preset)
            self.assertEqual(panel.state.firmware, "2.05")
            panel._message.assert_called_once_with(why, issue=True)
        finally:
            worker.stop()
            worker.join(3)


if __name__ == "__main__":
    unittest.main()
