"""Parrot Zik 2.0 control service on an already-connected RFCOMM byte stream."""

from __future__ import annotations

import re
import socket
import struct
import threading
import time
from dataclasses import dataclass
from xml.etree import ElementTree as ET


OPEN, ACK, DATA = 0x00, 0x02, 0x80
HEADER = struct.Struct(">HB")
MAX_XML = 1024 * 1024
FIRMWARE = "/api/software/version"
BATTERY = "/api/system/battery"
WEAR = "/api/system/head_detection/enabled"
PRESET = "/api/audio/preset/current"
ACTIVATE = "/api/audio/preset/activate"
NOISE = "/api/audio/noise_control"
NOISE_ENABLED = NOISE + "/enabled"
NOISE_MODES = ("off,0", "anc,1", "anc,2", "aoc,1", "aoc,2")


class ReadUnavailable(OSError):
    """A setting could not be read; the stream is still usable for other settings."""


class Rejected(OSError):
    """The headset explicitly rejected a complete, matching request."""


@dataclass(frozen=True)
class HeadsetState:
    firmware: str | None
    battery: str | None
    head_detection: bool | None
    active_preset: int | None
    noise_mode: str | None


def _frame(kind, body=b""):
    return HEADER.pack(HEADER.size + len(body), kind) + body


class _Fragments:
    def __init__(self):
        self.next_part = 0
        self.count = 0
        self.body = bytearray()

    def add(self, payload):
        # A direct XML notification may arrive between prefixed fragments.
        continuation = self.next_part and payload[:2] == bytes((self.next_part, self.count))
        if not continuation and re.match(rb"(?:\xef\xbb\xbf)?[ \t\r\n]*<(?:[a-zA-Z_:][\w:.\-]*[\s/>]|\?xml|!--|!DOCTYPE)", payload):
            return payload
        if len(payload) <= 4:
            raise OSError("Missing Zik XML payload")
        part, total = payload[:2]
        if total <= 1:
            return payload[4:]
        if part == 1:
            self.body.clear()
            self.next_part, self.count = 1, total
        if part != self.next_part or total != self.count or not 1 <= part <= total:
            raise OSError("Unexpected Zik XML fragment sequence")
        if len(self.body) + len(payload) - 4 > MAX_XML:
            raise OSError("Zik XML exceeds the size limit")
        self.body.extend(payload[4:])
        if part < total:
            self.next_part += 1
            return None
        result = bytes(self.body)
        self.next_part = self.count = 0
        self.body.clear()
        return result


def _document(data):
    try:
        text = data.rstrip(b"\0").decode("utf-8-sig")
        if "<!DOCTYPE" in text:
            raise OSError("Unexpected Zik XML document type")
        root = ET.fromstring(text)
    except (UnicodeError, ET.ParseError) as exc:
        raise OSError("Invalid Zik XML reply") from exc
    return root


def _elements(node, tag, depth=0):
    """A notification and an unrelated answer own their children."""
    if depth > 32:
        raise OSError("Zik XML nesting exceeds the size limit")
    if node.tag == "notify" or (tag != "answer" and node.tag == "push"):
        return
    if node.tag == tag:
        yield node
        return
    if node.tag == "answer":
        return
    for child in node:
        yield from _elements(child, tag, depth + 1)


def _required(fields, key):
    value = fields.get(key)
    if not value:
        raise ReadUnavailable(f"The headset omitted {key}")
    return value


def _enabled(fields):
    value = _required(fields, "enabled").lower()
    if value in ("true", "1"):
        return True
    if value in ("false", "0"):
        return False
    raise ReadUnavailable("Unknown headset switch value")


class ZikHeadset:
    """Serializes commands and independently verifies every setting change.

    open() takes ownership of the stream. close() can be called by a different
    thread to cancel a read. Media audio and the OS pairing are independent.
    """
    def __init__(self, stream):
        self._stream = stream
        self._lock = threading.RLock()
        self._closed = False
        self._buffer = bytearray()
        self._fragments = _Fragments()
        self._late_reads = set()
        self._announced_client = False
        self.trace = None

    @classmethod
    def open(cls, stream):
        session = cls(stream)
        try:
            deadline = time.monotonic() + 6
            session._send(OPEN, b"", deadline)
            while True:
                kind, body = session._read_frame(deadline)
                if kind == ACK and not body:
                    return session
                if kind != DATA:
                    raise OSError("Unexpected Zik session reply")
                session._fragments.add(body)
        except BaseException:
            session.close()
            raise

    @classmethod
    def simulated(cls, state=None):
        return cls.open(_SimulatedStream(state))

    @property
    def closed(self):
        return self._closed

    def close(self):
        if self._closed:
            return
        self._closed = True
        try:
            self._stream.shutdown(socket.SHUT_RDWR)
        except (OSError, AttributeError):
            pass
        self._stream.close()

    def _timeout(self, deadline):
        remaining = deadline - time.monotonic()
        if remaining <= 0:
            raise TimeoutError("Timed out waiting for the headset")
        self._stream.settimeout(remaining)

    def _send(self, kind, body, deadline):
        self._timeout(deadline)
        self._stream.sendall(_frame(kind, body))

    def _fill(self, length, deadline):
        while len(self._buffer) < length:
            self._timeout(deadline)
            data = self._stream.recv(min(8192, length - len(self._buffer)))
            if not data:
                raise OSError("The headset closed the control connection")
            self._buffer.extend(data)

    def _read_frame(self, deadline):
        # Keep incomplete packets until complete, also across an optional GET timeout.
        self._fill(HEADER.size, deadline)
        length, kind = HEADER.unpack_from(self._buffer)
        if length < HEADER.size:
            raise OSError("Invalid Zik frame length")
        self._fill(length, deadline)
        body = bytes(self._buffer[HEADER.size:length])
        del self._buffer[:length]
        return kind, body

    def _answer(self, path, base, deadline):
        while True:
            kind, body = self._read_frame(deadline)
            if kind == ACK:
                continue
            if kind != DATA:
                raise OSError("Unexpected Zik frame type")
            content = self._fragments.add(body)
            if content is None:
                continue
            matched = None
            for answer in _elements(_document(content), "answer"):
                reply = answer.get("path", "").split("?", 1)[0]
                self._late_reads.discard(reply.removesuffix("/get"))
                if reply not in (path, base):
                    continue
                nested = any(next(_elements(child, "answer"), None) is not None for child in answer)
                if matched is not None or nested:
                    raise OSError("Ambiguous Zik reply")
                matched = answer
            if matched is not None:
                if matched.get("error", "false").lower() not in ("false", "0"):
                    raise Rejected(f"Headset rejected {path}")
                return matched

    def _request(self, base, method, query=""):
        path = base + "/" + method if method else base
        started = time.monotonic()
        try:
            result = self._exchange(base, method, query, path)
        except OSError as exc:
            if self.trace:
                self.trace(path, str(exc), time.monotonic() - started)
            raise
        if self.trace:
            self.trace(path, "OK", time.monotonic() - started)
        return result

    def _exchange(self, base, method, query, path):
        if self.closed:
            raise OSError("Headset disconnected")
        if base in self._late_reads:
            raise ReadUnavailable("A previous read is still outstanding; reconnect to retry")
        deadline = time.monotonic() + 6
        try:
            self._send(DATA, ("GET " + path + query).encode(), deadline)
            try:
                return self._answer(path, base, deadline)
            except TimeoutError:
                if method == "get" and not self.closed:
                    # Later operations may receive this reply. Do not accept it as
                    # verification of a subsequent write to the same setting.
                    self._late_reads.add(base)
                    raise ReadUnavailable(f"Timed out reading {base}") from None
                raise
        except (Rejected, ReadUnavailable):
            raise
        except OSError:
            self.close()
            raise

    def _get(self, base, tag):
        answer = self._request(base, "get")
        for child in answer:
            value = next(_elements(child, tag), None)
            if value is not None:
                return value.attrib
        raise ReadUnavailable(f"The headset omitted {tag}")

    def _firmware(self):
        fields = self._get(FIRMWARE, "software")
        return fields.get("sip6") or _required(fields, "version")

    def _battery(self):
        fields = self._get(BATTERY, "battery")
        state = fields.get("state")
        status = {"charging": "Charging", "charged": "Charged"}.get(state, "")
        raw = fields.get("percent", "")
        if re.fullmatch(r"[0-9]{1,3}", raw) and int(raw) <= 100:
            return f"{int(raw)}%" + (f" · {status}" if status else "")
        if status:
            return status
        if state == "in_use":
            return "In use"
        raise ReadUnavailable("Battery level unavailable")

    def _current(self):
        raw = _required(self._get(PRESET, "preset"), "id")
        if raw == "-1":
            return -1
        if not re.fullmatch(r"[0-9]{1,10}", raw) or int(raw) > 2147483647:
            raise ReadUnavailable("Invalid preset ID from headset")
        return int(raw)

    def _switch(self, base, tag):
        return _enabled(self._get(base, tag))

    def _set_switch(self, base, tag, enabled):
        self._request(base, "set", "?arg=" + ("true" if enabled else "false"))
        actual = self._switch(base, tag)
        if actual != enabled:
            raise OSError("The headset reported a different switch state")
        return actual

    def _noise(self):
        if not self._switch(NOISE_ENABLED, "noise_control"):
            return "off,0"
        fields = self._get(NOISE, "noise_control")
        kind = _required(fields, "type")
        if kind == "off":
            return "off,0"
        mode = kind + "," + _required(fields, "value")
        if mode not in NOISE_MODES:
            raise ReadUnavailable("Unknown noise-control mode")
        return mode

    def snapshot(self):
        # Optional queries may be rejected or unreported on real firmware;
        # read the known basic controls before the sometimes unavailable battery.
        def optional(read):
            try:
                return read()
            except (Rejected, ReadUnavailable):
                return None
        def read_state():
            firmware = optional(self._firmware)
            wear = optional(lambda: self._switch(WEAR, "head_detection"))
            active = optional(self._current)
            noise = optional(self._noise)
            battery = optional(self._battery)
            return HeadsetState(firmware, battery, wear, active, noise)

        with self._lock:
            state = read_state()
            if state == HeadsetState(None, None, None, None, None) and not self._announced_client:
                # As in the Android client, some peers answer only after the
                # stock client-version announcement. Try once per connection.
                self._announced_client = True
                try:
                    self._request("/api/appli_version", "set", "?arg=1.71")
                except Rejected:
                    pass
                state = read_state()
            return state

    def set_head_detection(self, enabled):
        if not isinstance(enabled, bool):
            raise ValueError("Head detection requires On or Off")
        with self._lock:
            return self._set_switch(WEAR, "head_detection", enabled)

    def activate_preset(self, preset_id):
        if type(preset_id) is not int or not 1 <= preset_id <= 2147483647:
            raise ValueError("Enter a positive preset ID up to 2147483647")
        with self._lock:
            if PRESET in self._late_reads:
                raise ReadUnavailable("Reconnect before recalling a preset to verify the active ID")
            self._request(ACTIVATE, "", f"?id={preset_id}&enable=1")
            if self._current() != preset_id:
                raise OSError("The headset did not confirm the requested preset ID")
            return preset_id

    def set_noise_mode(self, mode):
        if mode not in NOISE_MODES:
            raise ValueError("Unknown noise-control mode")
        with self._lock:
            if mode == "off,0":
                self._set_switch(NOISE_ENABLED, "noise_control", False)
                return mode
            if NOISE in self._late_reads:
                raise ReadUnavailable("Reconnect before changing noise mode to verify the setting")
            previously_enabled = self._switch(NOISE_ENABLED, "noise_control")
            if not previously_enabled:
                self._set_switch(NOISE_ENABLED, "noise_control", True)
            try:
                kind, value = mode.split(",")
                self._request(NOISE, "set", f"?arg={kind}&value={value}")
                if self._noise() != mode:
                    raise OSError("The headset reported a different noise-control mode")
            except OSError:
                if not previously_enabled and not self.closed:
                    try:
                        self._set_switch(NOISE_ENABLED, "noise_control", False)
                    except OSError as restore_error:
                        raise OSError("Noise mode unconfirmed; refresh the headset state") from restore_error
                raise
            return mode


class _SimulatedStream:
    """Hardware-free peer of the real framed request/parser, enabled only by simulated()."""
    def __init__(self, state=None):
        self.reply = bytearray()
        self.state = state if state is not None else {}
        for key, value in (("active_preset", 0), ("saved_ids", {1}), ("noise_mode", "anc,2"),
                           ("noise_enabled", True), ("head_detection", False)):
            self.state.setdefault(key, value)
        self.closed = False

    def settimeout(self, seconds):
        pass

    def close(self):
        self.closed = True

    def recv(self, size):
        if self.closed:
            return b""
        if not self.reply:
            raise TimeoutError
        # Deliberately return short reads, as RFCOMM may do.
        size = min(size, 23)
        result = bytes(self.reply[:size])
        del self.reply[:size]
        return result

    def sendall(self, frame):
        if self.closed:
            raise OSError("Simulated headset disconnected")
        length, kind = HEADER.unpack_from(frame)
        if len(frame) != length:
            raise ValueError("Invalid outbound frame")
        if kind == OPEN and length == HEADER.size:
            self.reply.extend(_frame(ACK))
            return
        if kind != DATA:
            raise ValueError("Unexpected outbound frame")
        command = frame[HEADER.size:].decode()
        if not command.startswith("GET "):
            raise ValueError("Expected GET command")
        path, _, query = command[4:].partition("?")
        answer = ET.Element("answer", path=path)
        self.respond(answer, path, query)
        payload = ET.tostring(answer, encoding="utf-8")
        self.reply.extend(_frame(DATA, b"\x01\x01" + len(payload).to_bytes(2, "big") + payload))

    def respond(self, answer, path, query):
        import device_controls
        import profile_controls
        import sound_controls

        for handler in (profile_controls, sound_controls, device_controls):
            if handler.simulate(answer, path, query, self.state):
                return
        if path.endswith("/get"):
            kind, value = self.state["noise_mode"].split(",")
            values = {
                FIRMWARE: ("software", {"sip6": "2.05"}),
                BATTERY: ("battery", {"percent": "72", "state": "in_use"}),
                WEAR: ("head_detection", {"enabled": str(self.state["head_detection"]).lower()}),
                PRESET: ("preset", {"id": str(self.state["active_preset"])}),
                NOISE_ENABLED: ("noise_control", {"enabled": str(self.state["noise_enabled"]).lower()}),
                NOISE: ("noise_control", {"type": kind, "value": value}),
            }
            key = path.removesuffix("/get")
            if key in values:
                tag, fields = values[key]
                ET.SubElement(answer, tag, fields)
                return
        if path in (WEAR + "/set", NOISE_ENABLED + "/set") and query in ("arg=true", "arg=false"):
            if path == WEAR + "/set":
                self.state["head_detection"] = query == "arg=true"
            else:
                self.state["noise_enabled"] = query == "arg=true"
            return
        if path == NOISE + "/set" and re.fullmatch(r"arg=((anc|aoc)&value=[12]|off&value=0)", query):
            self.state["noise_mode"] = query[4:].replace("&value=", ",")
            return
        if path == ACTIVATE:
            match = re.fullmatch(r"id=([0-9]{1,10})&enable=1", query)
            if match and int(match[1]) in self.state["saved_ids"]:
                self.state["active_preset"] = int(match[1])
                return
        answer.set("error", "true")
