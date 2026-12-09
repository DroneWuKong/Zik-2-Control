import ctypes
import errno
import os
import struct
import sys
import time
import unittest
from subprocess import CompletedProcess, TimeoutExpired
from types import SimpleNamespace
from unittest.mock import Mock, patch

import zik_bluetooth as bt


ADDRESS = "00:11:22:AA:BB:CC"


def record(service, channel, attribute="0x0001", protocol="0x0003"):
    return f"""<?xml version="1.0" encoding="UTF-8" ?>
<record>
  <attribute id="{attribute}">
    <sequence><uuid value="{service}" /></sequence>
  </attribute>
  <attribute id="0x0004">
    <sequence>
      <sequence><uuid value="0x0100" /><uint16 value="0x0003" /></sequence>
      <sequence><uuid value="{protocol}" /><uint8 value="{channel}" /></sequence>
    </sequence>
  </attribute>
</record>"""


class ServiceResolution(unittest.TestCase):
    def test_distinguish_service_and_protocol_uuid(self):
        output = "\n".join([
            "Class 0x3",
            f"Searching for 0x0003 on {ADDRESS} ...",
            record("0x1101", "0x01"),
            record(bt.CONTROL_UUID, "0x06", protocol="0x0008"),
            record(str(bt.CONTROL_UUID).upper(), "0x09"),
        ])
        self.assertEqual(bt._sdp_channel(output), 9)

    def test_only_unambiguous_in_range_control_channels(self):
        for output in ("", record("0x1101", "0x01"), record(bt.CONTROL_UUID, "0x00"),
                       record(bt.CONTROL_UUID, "0x1f"), record(bt.CONTROL_UUID, "bad"),
                       record(bt.CONTROL_UUID, "0x04") + record(bt.CONTROL_UUID, "0x05")):
            with self.subTest(output=output), self.assertRaises(OSError):
                bt._sdp_channel(output)
        self.assertEqual(bt._sdp_channel(record(bt.CONTROL_UUID, "0x1e", "0x0003")), 30)

    def test_address_and_channel_validation(self):
        self.assertEqual(bt._address("001122aabbcc"), ADDRESS)
        self.assertEqual(bt._address(ADDRESS.lower().replace(":", "-")), ADDRESS)
        for value in ("", "aa:bb:cc", ADDRESS + "&& run"):
            with self.assertRaises(ValueError):
                bt.open_socket(value)
        for value in (-1, 0, 31, True, "4", 4.0):
            with self.assertRaises(ValueError):
                bt.open_socket(ADDRESS, value)
        for invalid in (0, -1, float("inf"), float("nan")):
            with self.assertRaises(ValueError):
                bt.open_socket(ADDRESS, timeout=invalid)

    def test_windows_packed_guid_and_port(self):
        buf = bt._windows_sockaddr(ADDRESS, None)
        self.assertEqual(len(buf), 30)
        family, address, guid, channel = struct.unpack("<HQ16sI", buf)
        self.assertEqual(family, 32)
        self.assertEqual(address, 0x001122AABBCC)
        self.assertEqual(guid.hex(), "d314688be76c984497009312c1711f63")
        self.assertEqual(channel, 0)
        self.assertEqual(bt._windows_sockaddr(ADDRESS, 11)[10:], bytes(16) + bytes([11, 0, 0, 0]))


class LinuxBluetooth(unittest.TestCase):
    def test_linux_sockaddr_abi(self):
        packed = bt._linux_sockaddr(ADDRESS, 30)
        self.assertEqual(packed[:2], (31).to_bytes(2, sys.byteorder))
        self.assertEqual(packed[2:], bytes.fromhex("cc bb aa 22 11 00 1e 00"))
        self.assertEqual(len(packed), 10)

    @patch.object(bt.select, "select")
    @patch.object(ctypes, "CDLL")
    def test_linux_without_bluez_headers(self, load_libc, select_socket):
        make_socket = Mock()
        bare_socket = SimpleNamespace(socket=make_socket, SOCK_STREAM=bt.socket.SOCK_STREAM,
                                      SOL_SOCKET=bt.socket.SOL_SOCKET, SO_ERROR=bt.socket.SO_ERROR)
        connect = load_libc.return_value.connect
        connect.return_value = -1
        stream = make_socket.return_value
        stream.getsockopt.return_value = 0
        select_socket.return_value = ([], [stream], [])
        with patch.object(bt, "socket", bare_socket), patch.object(ctypes, "get_errno", return_value=errno.EINPROGRESS):
            active = bt._linux_socket(ADDRESS, 12, time.monotonic() + 5)
            self.assertIs(active, stream)
            make_socket.assert_called_once_with(31, bare_socket.SOCK_STREAM, 3)
            connect.assert_called_once_with(stream.fileno(), bt._linux_sockaddr(ADDRESS, 12), 10)
            stream.connect.assert_not_called()
            stream.settimeout.assert_called_with(6.0)

            stream.getsockopt.return_value = errno.ECONNREFUSED
            with self.assertRaises(OSError) as refused:
                bt._linux_socket(ADDRESS, 12, time.monotonic() + 5)
            self.assertEqual(refused.exception.errno, errno.ECONNREFUSED)
            stream.close.assert_called_once_with()

            stream.close.reset_mock()
            select_socket.return_value = ([], [], [])
            with self.assertRaises(TimeoutError):
                bt._linux_socket(ADDRESS, 12, time.monotonic() + 5)
            stream.close.assert_called_once_with()

    @unittest.skipUnless(sys.platform.startswith("linux"), "Linux libc socket ABI")
    def test_linux_libc_native_call_on_local_stream(self):
        # Exercise the real libc call, nonblocking completion and stream over loopback.
        with bt.socket.socket(bt.socket.AF_INET) as listener:
            listener.bind(("127.0.0.1", 0))
            listener.listen(1)
            listener.settimeout(3)
            host, port = listener.getsockname()
            sockaddr = (struct.pack("=H", bt.socket.AF_INET) + struct.pack("!H", port)
                        + bt.socket.inet_aton(host) + bytes(8))
            with bt.socket.socket(bt.socket.AF_INET) as client, patch.object(bt, "_linux_sockaddr", return_value=sockaddr):
                bt._linux_connect_libc(client, ADDRESS, 12, time.monotonic() + 3)
                peer, _ = listener.accept()
                with peer:
                    client.sendall(b"zik")
                    self.assertEqual(peer.recv(3), b"zik")

    @patch.object(bt, "_bluez_command")
    def test_paired_only_on_bluezonew_and_old(self, run):
        output = f"Device {ADDRESS} Studio Zik\nDevice 00:00:00:00:00:01 Other"
        for is_new in (False, True):
            with self.subTest(is_new=is_new):
                run.reset_mock()
                run.side_effect = ([(1, "Invalid command in menu main: paired-devices")] if is_new else []) + [(0, output)]
                self.assertEqual(bt._linux_devices(500)[0], bt.Device(ADDRESS, "Studio Zik"))
                self.assertEqual(run.call_args_list[0].args[0], ["bluetoothctl", "paired-devices"])
                if is_new:
                    self.assertEqual(run.call_args.args[0], ["bluetoothctl", "devices", "Paired"])

    @patch.object(bt, "_bluez_command", return_value=(0, "No default controller available"))
    def test_reports_no_controller(self, run):
        with self.assertRaisesRegex(OSError, "No default controller"):
            bt._linux_devices(500)

    @patch.object(bt.subprocess, "run")
    def test_system_tools_recover_system_library_search_path(self, run):
        run.return_value = CompletedProcess([], 0, "\x1b[0;94mDevice\x1b[0m")
        with patch.object(sys, "frozen", True, create=True), patch.dict(os.environ, {
            "LD_LIBRARY_PATH": "/bundled/lib", "LD_LIBRARY_PATH_ORIG": "/system/lib"
        }, clear=True):
            self.assertEqual(bt._bluez_command(["bluetoothctl"], time.monotonic() + 10), (0, "Device"))
            self.assertEqual(run.call_args.kwargs["env"]["LD_LIBRARY_PATH"], "/system/lib")
            del os.environ["LD_LIBRARY_PATH_ORIG"]
            bt._bluez_command(["bluetoothctl"], time.monotonic() + 10)
            self.assertNotIn("LD_LIBRARY_PATH", run.call_args.kwargs["env"])

    @patch.object(bt.subprocess, "run", side_effect=TimeoutExpired(["sdptool"], 0.1))
    def test_sdp_timeout_is_actionable(self, run):
        with self.assertRaisesRegex(TimeoutError, "sdptool timed out"):
            bt._bluez_command(["sdptool"], time.monotonic() + 10)

    @patch.object(bt.socket, "BTPROTO_RFCOMM", 3, create=True)
    @patch.object(bt.socket, "AF_BLUETOOTH", 31, create=True)
    @patch.object(bt.socket, "socket")
    @patch.object(bt, "_bluez_command")
    def test_connects_exact_channel_and_releases_failed_socket(self, run, make_socket):
        stream = make_socket.return_value
        run.return_value = (0, record(bt.CONTROL_UUID, "0x07"))
        self.assertIs(bt._linux_socket(ADDRESS, None, time.monotonic() + 10), stream)
        self.assertEqual(run.call_args.args[0], ["sdptool", "search", "--bdaddr", ADDRESS, "--xml", "0x0003"])
        stream.connect.assert_called_once_with((ADDRESS, 7))
        run.reset_mock()
        stream.connect.side_effect = OSError("radio off")
        with self.assertRaisesRegex(OSError, "radio off"):
            bt._linux_socket(ADDRESS, 17, time.monotonic() + 10)
        run.assert_not_called()
        stream.connect.assert_called_with((ADDRESS, 17))
        stream.close.assert_called_once_with()


class WindowsBluetooth(unittest.TestCase):
    @unittest.skipUnless(sys.platform == "win32", "Windows system Bluetooth DLLs")
    def test_native_exports_and_struct_sizes(self):
        self.assertIsNotNone(bt._windows_device_api().BluetoothFindFirstDevice)
        self.assertIsNotNone(bt._windows_winsock().connect)
        self.assertEqual(ctypes.sizeof(bt._DeviceInfo), 560)
        self.assertEqual(ctypes.sizeof(bt._DeviceSearch), 40 if ctypes.sizeof(ctypes.c_void_p) == 8 else 32)

    @patch.object(bt, "_windows_winsock")
    @patch.object(bt.socket, "socket")
    @patch.object(bt.select, "select")
    def test_nonblocking_windows_connect(self, select_socket, make_socket, load_winsock):
        winsock = load_winsock.return_value
        winsock.connect.return_value = -1
        winsock.WSAGetLastError.return_value = 10035
        stream = make_socket.return_value
        stream.getsockopt.return_value = 0
        select_socket.return_value = ([], [stream], [])
        active = bt._windows_socket(ADDRESS, None, time.monotonic() + 10)
        self.assertIs(active, stream)
        winsock.connect.assert_called_once_with(stream.fileno(), bt._windows_sockaddr(ADDRESS, None), 30)
        select_socket.return_value = ([], [], [])
        with self.assertRaises(TimeoutError):
            bt._windows_socket(ADDRESS, None, time.monotonic() + 10)
        stream.close.assert_called_once_with()

    @patch.object(ctypes, "get_last_error", return_value=259, create=True)
    @patch.object(bt, "_windows_device_api")
    def test_cached_authenticated_list_releases_enumeration(self, load_api, last_error):
        api = load_api.return_value

        def find_first(search, info):
            self.assertTrue(search._obj.authenticated)
            self.assertFalse(search._obj.inquiry)
            self.assertFalse(search._obj.unknown)
            info._obj.address = 0x001122AABBCC
            info._obj.authenticated = 1
            name = "Studio Zik".encode("utf-16le")
            ctypes.memmove(info._obj.name, name, len(name))
            return 444

        api.BluetoothFindFirstDevice.side_effect = find_first
        api.BluetoothFindNextDevice.return_value = False
        self.assertEqual(bt._bounded_windows_devices(time.monotonic() + 5), [bt.Device(ADDRESS, "Studio Zik")])
        api.BluetoothFindDeviceClose.assert_called_once_with(444)


if __name__ == "__main__":
    unittest.main()
