"""Paired-device lookup and the Parrot Zik 2 Classic Bluetooth control socket."""
import ctypes
from dataclasses import dataclass
import errno
import math
import os
import queue
import re
import select
import socket
import struct
import subprocess
import sys
import threading
import time
from uuid import UUID
import xml.etree.ElementTree as ET


CONTROL_UUID = UUID("8b6814d3-6ce7-4498-9700-9312c1711f63")
_RFCOMM_UUIDS = {"0x0003", "0x00000003", "00000003-0000-1000-8000-00805f9b34fb"}
_MAC = r"[0-9a-fA-F]{2}(?::[0-9a-fA-F]{2}){5}"
_LINUX_AF_BLUETOOTH = 31
_AF_BTH = 32
_BTHPROTO_RFCOMM = 3


@dataclass(frozen=True)
class Device:
    address: str
    name: str


def _address(address):
    address = address.strip().upper().replace("-", ":")
    if re.fullmatch(r"[0-9A-F]{12}", address):
        address = ":".join(address[i:i + 2] for i in range(0, 12, 2))
    if not re.fullmatch(_MAC, address):
        raise ValueError("Enter a Bluetooth address such as 00:12:34:56:78:9A.")
    return address


def _deadline(timeout):
    if not math.isfinite(timeout) or timeout <= 0:
        raise ValueError("Bluetooth timeout must be finite and positive.")
    return time.monotonic() + timeout


def _remaining(deadline):
    remaining = deadline - time.monotonic()
    if remaining <= 0:
        raise TimeoutError("The Bluetooth request timed out.")
    return remaining


def _bluez_command(args, deadline):
    env = os.environ.copy()
    env["LC_ALL"] = "C"
    if getattr(sys, "frozen", False):
        # BlueZ is an external system binary. Keep the bundled libs for our process.
        if "LD_LIBRARY_PATH_ORIG" in env:
            env["LD_LIBRARY_PATH"] = env["LD_LIBRARY_PATH_ORIG"]
        else:
            env.pop("LD_LIBRARY_PATH", None)
    try:
        result = subprocess.run(args, stdin=subprocess.DEVNULL, stdout=subprocess.PIPE,
                                stderr=subprocess.STDOUT, encoding="utf-8", errors="replace",
                                timeout=_remaining(deadline), env=env, check=False)
    except FileNotFoundError as exc:
        raise OSError(f"Install the BlueZ package providing {args[0]} and try again.") from exc
    except subprocess.TimeoutExpired as exc:
        raise TimeoutError(f"{args[0]} timed out. Check the adapter and headset.") from exc
    output = re.sub(r"\x1b\[[0-?]*[ -/]*[@-~]", "", result.stdout)
    return result.returncode, output.strip()


def _linux_devices(deadline):
    # Older bluetoothctl versions ignore the Paired argument to 'devices'.
    code, output = _bluez_command(["bluetoothctl", "paired-devices"], deadline)
    if "invalid command" in output.lower() or "unknown command" in output.lower():
        code, output = _bluez_command(["bluetoothctl", "devices", "Paired"], deadline)
    if code or output.lower().startswith(("no default controller", "failed", "waiting to connect to bluetoothd")):
        raise OSError(output or "BlueZ could not list paired devices. Check the adapter.")
    devices = {}
    for line in output.splitlines():
        match = re.fullmatch(rf"Device ({_MAC})(?:\s+(.+))?", line.strip())
        if match:
            address = match[1].upper()
            devices[address] = Device(address, match[2] or address)
    return list(devices.values())


def _sdp_channel(output):
    channels = set()
    # sdptool writes an XML declaration per record and plain-text progress lines.
    for record_xml in re.findall(r"<record>.*?</record>", output, re.DOTALL):
        try:
            record = ET.fromstring(record_xml)
        except ET.ParseError as exc:
            raise OSError("BlueZ returned an unreadable service record.") from exc
        attributes = {item.get("id", "").lower(): item for item in record.findall("attribute")}
        service_ids = (node.get("value", "").lower()
                       for key in ("0x0001", "0x0003") if key in attributes
                       for node in attributes[key].iter("uuid"))
        if str(CONTROL_UUID) not in service_ids or "0x0004" not in attributes:
            continue
        for descriptor in attributes["0x0004"].findall("./sequence/sequence"):
            if len(descriptor) < 2:
                continue
            protocol, parameter = descriptor[:2]
            if (protocol.tag == "uuid" and protocol.get("value", "").lower() in _RFCOMM_UUIDS
                    and parameter.tag == "uint8"):
                try:
                    channel = int(parameter.get("value", ""), 0)
                except ValueError:
                    continue
                if 1 <= channel <= 30:
                    channels.add(channel)
    if len(channels) > 1:
        raise OSError("BlueZ reported conflicting channels for the Zik 2 control service.")
    if not channels:
        raise OSError("The Zik 2 control service was unavailable. Wake the headset and retry.")
    return channels.pop()


def _linux_sockaddr(address, channel):
    # Linux sockaddr_rc: native sa_family_t, little-endian bdaddr_t, channel, tail padding.
    octets = bytes.fromhex(address.replace(":", ""))[::-1]
    return struct.pack("=H6sBx", _LINUX_AF_BLUETOOTH, octets, channel)


def _linux_connect_libc(stream, address, channel, deadline):
    # Builds without BlueZ headers can create the socket, but cannot encode its address.
    connect = ctypes.CDLL(None, use_errno=True).connect
    connect.argtypes = [ctypes.c_int, ctypes.c_void_p, ctypes.c_uint]
    connect.restype = ctypes.c_int
    sockaddr = _linux_sockaddr(address, channel)
    stream.setblocking(False)
    if connect(stream.fileno(), sockaddr, len(sockaddr)) == 0:
        return
    error = ctypes.get_errno()
    if error not in (errno.EINPROGRESS, errno.EALREADY, errno.EWOULDBLOCK, errno.EINTR):
        raise OSError(error, os.strerror(error))
    _, writable, failed = select.select([], [stream], [stream], _remaining(deadline))
    if not writable and not failed:
        raise TimeoutError("Linux timed out connecting to the headset.")
    error = stream.getsockopt(socket.SOL_SOCKET, socket.SO_ERROR)
    if error:
        raise OSError(error, os.strerror(error))


def _linux_socket(address, channel, deadline):
    if channel is None:
        code, output = _bluez_command(["sdptool", "search", "--bdaddr", address, "--xml", "0x0003"],
                                      deadline)
        if code:
            raise OSError(output or "BlueZ could not read the headset's services.")
        channel = _sdp_channel(output)
    family = getattr(socket, "AF_BLUETOOTH", _LINUX_AF_BLUETOOTH)
    protocol = getattr(socket, "BTPROTO_RFCOMM", _BTHPROTO_RFCOMM)
    stream = socket.socket(family, socket.SOCK_STREAM, protocol)
    try:
        stream.settimeout(_remaining(deadline))
        if hasattr(socket, "AF_BLUETOOTH") and hasattr(socket, "BTPROTO_RFCOMM"):
            stream.connect((address, channel))
        else:
            _linux_connect_libc(stream, address, channel, deadline)
        stream.settimeout(6.0)
        return stream
    except BaseException:
        stream.close()
        raise


class _DeviceSearch(ctypes.Structure):
    _fields_ = [
        ("size", ctypes.c_uint32), ("authenticated", ctypes.c_int32),
        ("remembered", ctypes.c_int32), ("unknown", ctypes.c_int32),
        ("connected", ctypes.c_int32), ("inquiry", ctypes.c_int32),
        ("timeout_multiplier", ctypes.c_ubyte), ("radio", ctypes.c_void_p),
    ]


class _DeviceInfo(ctypes.Structure):
    _fields_ = [
        ("size", ctypes.c_uint32), ("address", ctypes.c_uint64), ("device_class", ctypes.c_uint32),
        ("connected", ctypes.c_int32), ("remembered", ctypes.c_int32), ("authenticated", ctypes.c_int32),
        ("last_seen", ctypes.c_uint16 * 8), ("last_used", ctypes.c_uint16 * 8),
        ("name", ctypes.c_uint16 * 248),
    ]


def _windows_device_api():
    api = ctypes.WinDLL("bthprops.cpl", use_last_error=True)
    api.BluetoothFindFirstDevice.argtypes = [ctypes.POINTER(_DeviceSearch), ctypes.POINTER(_DeviceInfo)]
    api.BluetoothFindFirstDevice.restype = ctypes.c_void_p
    api.BluetoothFindNextDevice.argtypes = [ctypes.c_void_p, ctypes.POINTER(_DeviceInfo)]
    api.BluetoothFindNextDevice.restype = ctypes.c_int32
    api.BluetoothFindDeviceClose.argtypes = [ctypes.c_void_p]
    api.BluetoothFindDeviceClose.restype = ctypes.c_int32
    return api


def _windows_devices():
    api = _windows_device_api()
    search = _DeviceSearch(size=ctypes.sizeof(_DeviceSearch), authenticated=1)
    info = _DeviceInfo(size=ctypes.sizeof(_DeviceInfo))
    handle = api.BluetoothFindFirstDevice(ctypes.byref(search), ctypes.byref(info))
    if not handle:
        error = ctypes.get_last_error()
        if error == 259:  # ERROR_NO_MORE_ITEMS
            return []
        raise ctypes.WinError(error)
    devices = {}
    try:
        while True:
            if info.authenticated:
                address = _address(f"{info.address:012X}")
                name = bytes(info.name).decode("utf-16-le", errors="replace").split("\0", 1)[0]
                devices[address] = Device(address, name or address)
            if not api.BluetoothFindNextDevice(handle, ctypes.byref(info)):
                error = ctypes.get_last_error()
                if error != 259:
                    raise ctypes.WinError(error)
                break
    finally:
        api.BluetoothFindDeviceClose(handle)
    return list(devices.values())


def _bounded_windows_devices(deadline):
    # The cached lookup never requests a radio inquiry. Bound a stuck OS call too.
    result = queue.Queue(maxsize=1)

    def list_devices():
        try:
            result.put(_windows_devices())
        except Exception as exc:
            result.put(exc)

    threading.Thread(target=list_devices, daemon=True).start()
    try:
        devices = result.get(timeout=_remaining(deadline))
    except queue.Empty as exc:
        raise TimeoutError("Windows timed out listing paired Bluetooth devices.") from exc
    if isinstance(devices, Exception):
        raise devices
    return devices


def paired_devices(timeout=8.0):
    """List the user's existing pairings without starting discovery or pairing."""
    deadline = _deadline(timeout)
    if sys.platform == "win32":
        devices = _bounded_windows_devices(deadline)
    elif sys.platform.startswith("linux"):
        devices = _linux_devices(deadline)
    else:
        raise OSError("Bluetooth control requires Windows or Linux.")
    return sorted(devices, key=lambda item: (item.name.casefold(), item.address))


def _windows_sockaddr(address, channel):
    # ws2bth.h declares SOCKADDR_BTH under pshpack1. A zero port requests SDP.
    return struct.pack("<HQ16sI", _AF_BTH, int(address.replace(":", ""), 16),
                       CONTROL_UUID.bytes_le if channel is None else bytes(16), channel or 0)


def _windows_winsock():
    winsock = ctypes.WinDLL("ws2_32.dll")
    winsock.connect.argtypes = [ctypes.c_size_t, ctypes.c_void_p, ctypes.c_int]
    winsock.connect.restype = ctypes.c_int
    winsock.WSAGetLastError.argtypes = []
    winsock.WSAGetLastError.restype = ctypes.c_int
    return winsock


def _windows_socket(address, channel, deadline):
    # CPython's tuple form cannot pass both BTH_ADDR and a serviceClassId GUID.
    winsock = _windows_winsock()
    address_buffer = _windows_sockaddr(address, channel)
    stream = socket.socket(_AF_BTH, socket.SOCK_STREAM, _BTHPROTO_RFCOMM)
    try:
        stream.setblocking(False)
        if winsock.connect(stream.fileno(), address_buffer, len(address_buffer)):
            error = winsock.WSAGetLastError()
            if error not in (10035, 10036, 10037):  # would block, in progress, already in progress
                raise ctypes.WinError(error)
            _, writable, failed = select.select([], [stream], [stream], _remaining(deadline))
            if not writable and not failed:
                raise TimeoutError("Windows timed out connecting to the headset.")
            error = stream.getsockopt(socket.SOL_SOCKET, socket.SO_ERROR)
            if error:
                raise ctypes.WinError(error)
        stream.settimeout(6.0)
        return stream
    except BaseException:
        stream.close()
        raise


def open_socket(address, channel=None, timeout=15.0):
    """Open the advertised Zik service (or an explicitly supplied RFCOMM channel)."""
    address = _address(address)
    if channel is not None and (type(channel) is not int or not 1 <= channel <= 30):
        raise ValueError("RFCOMM channel must be between 1 and 30.")
    deadline = _deadline(timeout)
    if sys.platform == "win32":
        return _windows_socket(address, channel, deadline)
    if sys.platform.startswith("linux"):
        return _linux_socket(address, channel, deadline)
    raise OSError("Bluetooth control requires Windows or Linux.")
