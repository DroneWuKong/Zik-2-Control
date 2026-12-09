"""Zik 2 sound parameters, using the Android controller's firmware commands and calibration."""
from dataclasses import dataclass
from decimal import Decimal
import re
import xml.etree.ElementTree as ET

from zik_protocol import ReadUnavailable, Rejected


@dataclass(frozen=True)
class Feature:
    label: str
    reader: str
    writer: str
    tag: str
    attr: str
    choices: dict


def feature(label, path, tag, attr, choices, writer=None):
    return Feature(label, "/api/audio/" + path, "/api/audio/" + (writer or path), tag, attr, choices)


SWITCH = {"false": "Off", "true": "On"}
MODES = {"anc,2": "Maximum cancellation", "anc,1": "Cancellation", "off,0": "Off",
         "aoc,1": "Street mode", "aoc,2": "Maximum street mode"}
ROOMS = {"silent": "Silent room", "living": "Living room", "jazz": "Jazz club", "concert": "Concert hall"}
ANGLES = {str(a): f"{a}°" for a in range(30, 181, 30)}
WHEEL = {"0,0": "Flat", "50,0": "Treble lift", "50,60": "Upper-mid lift", "50,120": "Midrange lift",
         "50,180": "Bass lift", "50,240": "Bass and treble lift", "50,300": "Midrange scoop"}

FEATURES = {
    "noise_enabled": feature("Noise control", "noise_control/enabled", "noise_control", "enabled", SWITCH),
    "noise_mode": feature("Listening mode", "noise_control", "noise_control", "type", MODES),
    "noise_phone_mode": feature("Call noise mode", "noise_control/phone_mode", "noise_control", "phone_mode", MODES),
    "eq_enabled": feature("Equalizer", "equalizer/enabled", "equalizer", "enabled", SWITCH),
    "thumb": feature("Sound wheel", "thumb_equalizer/value", "thumb_equalizer", "r", WHEEL),
    "eq_smart_tune": feature("Smart Audio Tuning", "smart_audio_tune", "smart_audio_tune", "enabled", SWITCH),
    "concert_enabled": feature("Concert Hall", "sound_effect/enabled", "sound_effect", "enabled", SWITCH),
    "concert_room": feature("Room", "sound_effect", "sound_effect", "room_size", ROOMS, "sound_effect/room_size"),
    "concert_angle": feature("Speaker angle", "sound_effect", "sound_effect", "angle", ANGLES, "sound_effect/angle"),
}
CURVE = "parametric_curve"
CURVE_PATH = "/api/audio/param_equalizer/value"
FLAT = "70,381,960,2419,11000,0.3,0.8,1,0.8,0.3,0,0,0,0,0"
REFERENCE = "80,180,900,2500,8000,0.8,1,1,1,0.8,0,0,0,0,0"
GENTLE_BASS = "80,180,900,2500,8000,0.8,1,1,1,0.8,3,0,0,0,0"

# Signed half-decibel levels on the six sector boundaries, as calibrated in ThumbWheel.java.
_RIM = ((0, 0, 4, 7, 15), (-6, 6, 10, 8, 4), (0, 12, 9, 7, 2),
        (15, 6, 4, 0, 0), (12, 3, 0, 2, 9), (12, -8, 7, -2, 13))
# One correction per angle and band in 1/240 of a half-decibel. F represents zero.

_ADJUST = (
    # 0–59°
    "FFFFFEFFFFEFFFFEFFFFEFFFFEDFFFEFDFFEFFDDFFFFFEDFDEEECEFEFFFF",
    "FFFFFFFFFFFFFFFFFFFFFFFFFFGFFFFFHFFFFFHHFFFFFFHFHGFGHGFFFFFF",
    "FFFFFFFFFFFGFFFFFFFFFFFFFFGGFFFFFGFFFFFFFFFFFFFFFGFFFFFFFGFF",
    "FFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFGFFFFFFFFFFFFFFFFFFFFFFFFFFF",
    "FFFFFFFFFFFFFFFFFFFFEFFFFEDFFFDFFEEFFDCFBCCFCFEFFAEDFFFBBDFA",
    # 60–119°
    "FFFFFFFFFFFFFFFFFFFGFFFFFFFFFFFFFFFFFFFFFGFFHFFFIFFHHHHFFFFF",
    "FFFFFFFGFFFFFFFFFFFFFFFFFFFFFGFFFFFFFGFFFHFFFFHFFFFFHIGFHGHH",
    "FFFFFFFFFFFFFFFFFFFFFFFFFFFFFFEEFFFFFFFFFFFFFFFFFFEFFFFFFFFE",
    "FFFFFFFFFFFFFFFFFFFFFFFFFFFFFFEFFFEFFFFFEFFFFFFFFFFFFFFFEFFF",
    "FFFFFFFFFFFFFFFEFFFFEFFFFFFFFFEFFFFFFFFFFEFFFEFFFFFFFFFFFFFF",
    # 120–179°
    "FFFFFFFFFFFFFFFFFFFFFFFFFFFHFHFIFFFJJIFFFFFIKFFFFJFHKJFMLFJL",
    "FFFFFEFFFFEFFFFEFFFFEDFFEEFFFFEFFFDEFFFFFDFFFEFCFFEFCFFEDFFE",
    "FFFEEFEFEFFFFFEFFFEFEFFFEEFFFDEFFEEEEEEFFFEFFFFFEFFFEFEDFFEF",
    "FFFFFFFFFFEFFFFFFFFFEDEFFFFEEFEDDFFFFDFFFFFCFDEECEECDCDCFFFF",
    "FFFFFFFFFFEFFFFEFFFFFFFFFFFFFFEFFFFEFFFFEEFFEEFFFFFFFFFFFFFF",
    # 180–239°
    "FFFFFFFFFFEFFFFFFFFFEFFFFEFFFFEFFFEFFFFFEFFFFFFFFFEFFFDFFFEF",
    "FFFFFFFFFFEFFFFFFFFFEFFFFFFFFFEFFFFFFFEFFEFEFEFDFFEFFFFEFFFE",
    "FFFFFFFFFFEFFFFEFFFFFFFFFFFFFFEFFFFEDEFFFFFFEEFDDFEDEFFFFFFF",
    "FFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFF",
    "FFFFFFFFFGFFFFFFFGFFFFFFFFHGFFFFHFGFFHFGFFFFGHFGFGFGIHFFFGFG",
    # 240–299°
    "FFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFF",
    "FFFFFEEFEFFEFFFFFFFFEFFEFFFFCFEDDCFDDDCFFFFDDFECBABBBBBFFFAB",
    "FFFFFFFFFFFFFFFFFFFFFFFHFFFFFFFHFFGFFHFFFGGFFFFHFFIGFFFIFFGF",
    "FFFFFEFFFFFFFFFEFFFFEFEFFFFFFFFFFFFFFFDEEEFFFEFEFFFFEFFEFDFF",
    "FFFFFFFFFFFFFFFFFGFFFFFFFFFFGFFFFFFFGFFFFGHFFFGFFFHFFFFFFHFF",
    # 300–359°
    "FFFFFEFFFFEFEFFEFDFFFFFFFECFDFECFFFEBDBFFCFFCEFBAFEBDCCAAAFF",
    "FFFFFFFGFFFFFFFFFGFFFFFGHFFFFFFFGFFFIHFFHHFFFFFIHFFIGHHIIFFF",
    "FFFFFFFFFFEFFFFEFFFFEFFFFFFFFFEFFFFFFEFFEFFFFFFFFDEFFFFFFFEF",
    "FFFFFFFFFGFFFFFFFFHFFFFFFFFHHFFFIFFFIFFFFFIFHFGHHHFFJGIFIJJJ",
    "FFFFFFFFFFFFFFFFFFFFFFFGFFFFGFFFFFFFFFFFFGFFFFGFFFFFFFFGFFGF",
)


def wheel_position(value):
    if not isinstance(value, str) or not re.fullmatch(r"[0-9]{1,3},[0-9]{1,3}", value):
        raise ValueError("Enter a wheel radius and angle")
    radius, angle = map(int, value.split(","))
    if radius > 100 or angle > 359:
        raise ValueError("Radius must be 0–100 and angle must be 0–359°")
    return radius, angle if radius else 0


def wheel_gains(radius, angle):
    if type(radius) is not int or type(angle) is not int or not 0 <= radius <= 100 or not 0 <= angle < 360:
        raise ValueError("Wheel position is outside its range")
    sector, step = divmod(angle, 60)
    result = []
    for band, rim_gain in enumerate(_RIM[sector]):
        next_gain = _RIM[(sector + 1) % 6][band]
        slope = 4 * (rim_gain * (60 - step) + next_gain * step)
        slope += ord(_ADJUST[sector * 5 + band][step]) - ord("F")
        result.append(((slope * radius + 12000) // 24000) / 2)
    return result


def wheel_argument(value):
    radius, angle = wheel_position(value)
    return ",".join(map(str, (*wheel_gains(radius, angle), radius, angle)))


def curve_rows(wire):
    if not isinstance(wire, str) or len(wire) > 256:
        raise ValueError("Enter a five-band EQ curve")
    values = wire.split(",")
    if len(values) != 15:
        raise ValueError("Enter a frequency, Q and gain for all five bands")
    return list(zip(values[:5], values[5:10], values[10:]))


def encode_curve(rows):
    if len(rows) != 5 or any(len(row) != 3 for row in rows):
        raise ValueError("Enter five bands with frequency, Q and gain")
    clean = []
    limits = (("Frequency", 20, 20000), ("Q", Decimal("0.3"), 4), ("Gain", -12, 12))
    for i, row in enumerate(rows, 1):
        numbers = []
        for field, (label, low, high) in enumerate(limits):
            value = str(row[field]).strip().replace(",", ".")
            if not re.fullmatch(r"[+-]?(?:[0-9]{1,5}(?:\.[0-9]{0,2})?|\.[0-9]{1,2})", value):
                raise ValueError(f"Band {i}: enter a numeric {label.lower()} from {low} to {high}")
            n = Decimal(value)
            if not low <= n <= high or (field == 0 and n != n.to_integral_value()):
                raise ValueError(f"Band {i}: {label} must be from {low} to {high}" +
                                 (" in whole Hz" if field == 0 else ""))
            numbers.append(n.normalize() if n else Decimal(0))
        clean.append(numbers)
    clean.sort(key=lambda row: row[0])
    return ",".join(format(x, "f") for column in zip(*clean) for x in column)


def canonical(key, value):
    if key == CURVE:
        return encode_curve(curve_rows(value))
    if key == "thumb":
        return ",".join(map(str, wheel_position(value)))
    spec = FEATURES.get(key)
    if spec is None or not isinstance(value, str) or value not in spec.choices:
        raise ValueError(f"Unknown sound setting or value for {key}")
    return value


def _decode(key, fields):
    spec = FEATURES[key]
    value = fields.get(spec.attr, "")
    if key in ("noise_mode", "noise_phone_mode"):
        level = fields.get("value" if key == "noise_mode" else "phone_mode_value", "")
        value = value + "," + ("0" if value == "off" else level)
    elif key == "thumb":
        theta = fields.get("theta", "")
        value = value + "," + ("0" if value == "0" or theta == "360" else theta)
    elif spec.choices is SWITCH:
        value = {"1": "true", "0": "false"}.get(value.lower(), value.lower())
    try:
        return canonical(key, value)
    except ValueError as exc:
        raise ReadUnavailable(f"Unrecognized {spec.label.lower()} from the headset") from exc


def read(headset, key):
    spec = FEATURES[key]
    return _decode(key, headset._get(spec.reader, spec.tag))


def snapshot(headset):
    """Collect all readable sound settings in the Android profile vocabulary."""
    state, replies = {}, {}
    with headset._lock:
        for key, spec in FEATURES.items():
            if spec.reader not in replies:
                try:
                    replies[spec.reader] = headset._get(spec.reader, spec.tag)
                except (ReadUnavailable, Rejected):
                    replies[spec.reader] = {}
            try:
                state[key] = _decode(key, replies[spec.reader])
            except ReadUnavailable:
                continue
    return state


def write(headset, key, value):
    value = canonical(key, value)
    with headset._lock:
        if key == CURVE:
            headset._request(CURVE_PATH, "set", "?arg=" + value)
            return value
        spec = FEATURES[key]
        if spec.reader in headset._late_reads:
            raise ReadUnavailable(f"Reconnect before changing {spec.label} to verify its value")
        argument = value
        if key == "thumb":
            argument = wheel_argument(value)
        elif key in ("noise_phone_mode", "noise_mode"):
            argument = value.replace(",", "&value=")
        headset._request(spec.writer, "set", "?arg=" + argument)
        actual = read(headset, key)
        if actual != value:
            raise OSError(f"{spec.label} read back as {actual} after requesting {value}")
        return actual


def perform(headset, action, argument=None):
    if action == "sound.read":
        return snapshot(headset)
    if action == "sound.set":
        key, value = argument
        return {key: write(headset, key, value)}
    if action == "sound.curve":
        return {CURVE: write(headset, CURVE, argument)}
    if action == "sound.stage":
        keys = ("concert_room", "concert_angle", "concert_enabled")
        values = {key: canonical(key, argument[key]) for key in keys}
        actual = {}
        with headset._lock:
            try:
                for key, target in values.items():
                    before = read(headset, key)
                    actual[key] = before if before == target else write(headset, key, target)
            except OSError as exc:
                raise OSError(f"Concert Hall update stopped. Refresh the sound settings. {exc}") from exc
        return actual
    raise ValueError("Unknown sound command")


_SIM_DEFAULT = {"noise_phone_mode": "aoc,1", "eq_enabled": "true", "thumb": "0,0",
                "eq_smart_tune": "false", "concert_enabled": "false", "concert_room": "living",
                "concert_angle": "120"}
_SIM_GET = {FEATURES[key].reader for key in _SIM_DEFAULT}
_SIM_SET = {FEATURES[key].writer: key for key in _SIM_DEFAULT}


def simulate(answer, path, query, state):
    """Add a simulated firmware response, keeping simulation on the real wire path."""
    base, _, method = path.rpartition("/")
    if base == CURVE_PATH and method == "set":
        try:
            if not query.startswith("arg="):
                raise ValueError
            state[CURVE] = canonical(CURVE, query[4:])
        except ValueError:
            answer.set("error", "true")
        return True
    if method == "get" and base in _SIM_GET:
        attrs = {}
        for key, default in _SIM_DEFAULT.items():
            spec = FEATURES[key]
            if spec.reader != base:
                continue
            value = state.get(key, default)
            if key == "thumb":
                attrs["r"], attrs["theta"] = value.split(",")
            elif key == "noise_phone_mode":
                attrs["phone_mode"], attrs["phone_mode_value"] = value.split(",")
            else:
                attrs[spec.attr] = value
            tag = spec.tag
        ET.SubElement(answer, tag, attrs)
        return True
    if method == "set" and base in _SIM_SET:
        key = _SIM_SET[base]
        try:
            if not query.startswith("arg="):
                raise ValueError
            value = query[4:]
            if key == "thumb":
                position = ",".join(value.split(",")[-2:])
                if value != wheel_argument(position):
                    raise ValueError
                value = position
            elif key == "noise_phone_mode":
                if not re.fullmatch(r"(?:anc|aoc|off)&value=[012]", value):
                    raise ValueError
                value = value.replace("&value=", ",")
            state[key] = canonical(key, value)
        except ValueError:
            answer.set("error", "true")
        return True
    return False
