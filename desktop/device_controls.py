"""Zik 2 device settings and read-only reports, using the Android client's paths."""
import re
import xml.etree.ElementTree as ET

from zik_protocol import Rejected, ReadUnavailable


NAME = "/api/bluetooth/friendlyname"
AUTO = "/api/system/auto_connection/enabled"
POWER = "/api/system/auto_power_off"
TTS = "/api/software/tts"
TRAVEL = "/api/flight_mode"
SOFTWARE = "/api/software/version"
META = "/api/audio/track/metadata"
SOURCE = "/api/audio/source"
VOLUME = "/api/audio/volume"
NOISE = "/api/audio/noise"
BYPASS = "/api/audio/preset/bypass"
COUNTER = "/api/audio/preset/counter"
POWER_MINUTES = (0, 5, 10, 15, 30, 60)
DISPLAY_MISSING = "Unavailable"


def checked_name(value):
    if not isinstance(value, str) or not value.strip():
        raise ValueError("Enter a headset name.")
    if any(ord(c) < 32 or 127 <= ord(c) <= 159 or 0xd800 <= ord(c) <= 0xdfff
           or c in "&?%#" for c in value):
        raise ValueError("Remove control characters or &, ?, % and # from the headset name.")
    if len(value.encode("utf-16-le")) > 70:
        raise ValueError("Headset names can contain up to 35 UTF-16 characters.")
    return value


def installed_voice(value):
    return isinstance(value, str) and value.strip().lower() not in ("", "none", "unknown")


def _required(fields, key):
    value = fields.get(key)
    if not isinstance(value, str) or not value.strip():
        raise ReadUnavailable(f"The headset omitted {key}.")
    return value


def _optional(read):
    try:
        return read()
    except (Rejected, ReadUnavailable):
        return None


def _power(headset):
    raw = _required(headset._get(POWER, "auto_power_off"), "value")
    if raw not in {str(minutes) for minutes in POWER_MINUTES}:
        raise ReadUnavailable("Unknown auto power-off interval.")
    return int(raw)


def _voice(headset):
    return headset._get(SOFTWARE, "software").get("tts", "").strip()


def _settings(headset):
    return {
        "name": _optional(lambda: _required(headset._get(NAME, "bluetooth"), "friendlyname")),
        "auto": _optional(lambda: headset._switch(AUTO, "auto_connection")),
        "power": _optional(lambda: _power(headset)),
        "caller": _optional(lambda: headset._switch(TTS, "tts")),
        "voice": _optional(lambda: _voice(headset)),
        "travel": _optional(lambda: headset._switch(TRAVEL, "flight_mode")),
    }


def _playback(headset):
    metadata = _optional(lambda: headset._get(META, "metadata")) or {}
    source = _optional(lambda: headset._get(SOURCE, "source")) or {}
    bypass = _optional(lambda: headset._get(BYPASS, "preset")) or {}
    counter = _optional(lambda: headset._get(COUNTER, "preset")) or {}
    playing = metadata.get("playing", "").lower()
    bypassed = bypass.get("bypass", "").lower()
    return {
        "Title": metadata.get("title"), "Artist": metadata.get("artist"),
        "Album": metadata.get("album"), "Genre": metadata.get("genre"),
        "Playback": {"true": "Playing", "1": "Playing", "false": "Paused", "0": "Paused"}.get(playing),
        "Audio input": source.get("type"), "Active preset ID": _optional(headset._current),
        "Bypass": {"true": "On", "1": "On", "false": "Off", "0": "Off"}.get(bypassed),
        "Sync counter": _unsigned(counter.get("counter")),
    }


def _unsigned(value):
    if isinstance(value, str) and re.fullmatch(r"[0-9]{1,10}", value) and int(value) <= 0xffffffff:
        return int(value)
    return None


def _version(value):
    if value and re.fullmatch(r"[vV]?[0-9]{1,4}(?:\.[0-9]{1,4}){0,3}", value):
        return value
    return None


def _firmware(headset):
    values = _optional(lambda: headset._get(SOFTWARE, "software")) or {}
    language = values.get("tts", "").strip()
    if language.lower() == "none":
        language = "None"
    elif not re.fullmatch(r"[a-z]{2,3}(?:[-_][A-Za-z]{2})?", language):
        language = None
    volume = _optional(lambda: headset._get(VOLUME, "volume")) or {}
    return {
        "Main firmware": _version(values.get("sip6") or values.get("version")),
        "PIC firmware": _version(values.get("pic")),
        "Voice pack": language,
        "Active preset ID": _optional(headset._current),
        "Headset volume (raw)": _unsigned(volume.get("value")),
    }


def _noise(headset):
    fields = headset._get(NOISE, "noise")
    # Different firmware can omit fields or return -1. Retain field names and raw
    # readings; the headset has no documented mapping from these values to SPL.
    result = {}
    for key, value in fields.items():
        if re.fullmatch(r"[A-Za-z][A-Za-z_0-9]{0,48}", key) and re.fullmatch(r"[+-]?\d{1,10}(?:\.\d{1,8})?", value):
            if float(value) >= 0:
                result[key] = value
    return result


def perform(headset, action, argument=None):
    with headset._lock:
        if action == "device.settings":
            return _settings(headset)
        if action == "device.playback":
            return _playback(headset)
        if action == "device.firmware":
            return _firmware(headset)
        if action == "device.noise":
            return _noise(headset)
        if action == "device.name":
            name = checked_name(argument)
            headset._request(NAME, "set", "?arg=" + name)
            actual = _required(headset._get(NAME, "bluetooth"), "friendlyname")
            if actual != name:
                raise OSError("The headset returned a different Bluetooth name.")
            return actual
        if action == "device.power":
            if type(argument) is not int or argument not in POWER_MINUTES:
                raise ValueError("Choose a supported auto power-off interval.")
            headset._request(POWER, "set", "?arg=" + str(argument))
            if _power(headset) != argument:
                raise OSError("The headset returned a different power-off interval.")
            return argument
        if action not in ("device.auto", "device.caller", "device.travel"):
            raise ValueError("Unknown device command.")
        if type(argument) is not bool:
            raise ValueError("Choose On or Off.")
        if action == "device.auto":
            return headset._set_switch(AUTO, "auto_connection", argument)
        if action == "device.caller":
            if argument and not installed_voice(_voice(headset)):
                raise ValueError("Install a caller voice pack on the headset before enabling announcements.")
            base, tag = TTS, "tts"
        else:
            base, tag = TRAVEL, "flight_mode"
        headset._request(base, "enable" if argument else "disable")
        if action == "device.travel" and argument:
            # Entering travel mode shuts down Bluetooth. The matching acknowledgement
            # establishes receipt; EOF alone does not establish it.
            return True
        if headset._switch(base, tag) != argument:
            raise OSError("The headset did not confirm the requested setting.")
        return argument


def simulate(answer, path, query, state):
    """Extend the actual framed Zik peer with state used by these services."""
    device = state.setdefault("device", {})
    store = {
        NAME: ("bluetooth", "friendlyname", "Parrot Zik 2.0"),
        AUTO: ("auto_connection", "enabled", "true"),
        POWER: ("auto_power_off", "value", "30"),
        TTS: ("tts", "enabled", "false"),
        TRAVEL: ("flight_mode", "enabled", "false"),
    }
    base, _, method = path.rpartition("/")
    if base in store:
        tag, attr, default = store[base]
        if method == "get":
            ET.SubElement(answer, tag, {attr: device.get(base, default)})
        elif base in (TTS, TRAVEL) and method in ("enable", "disable"):
            device[base] = str(method == "enable").lower()
        elif base in (NAME, AUTO, POWER) and method == "set" and query.startswith("arg="):
            device[base] = query[4:]
        else:
            answer.set("error", "true")
        return True
    if method != "get":
        return False
    if base == META:
        metadata = state.get("metadata", {"title": "Studio demo", "artist": "Zik 2 Control",
                                         "album": "Sound studio", "genre": "Instrumental", "playing": "true"})
        ET.SubElement(answer, "metadata", {k: str(v) for k, v in metadata.items() if v is not None})
        return True
    readings = {
        SOFTWARE: ("software", {"sip6": "2.05", "pic": "3", "tts": device.get("voice", "en-GB")}),
        SOURCE: ("source", {"type": "a2dp"}),
        VOLUME: ("volume", {"value": "365"}),
        NOISE: ("noise", {"value": "-1"}),
    }
    if base not in readings:
        return False
    tag, attrs = readings[base]
    ET.SubElement(answer, tag, attrs)
    return True
