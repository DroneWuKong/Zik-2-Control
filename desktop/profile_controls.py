"""Local sound profiles, Android backup interchange and confirmed headset preset creation."""
from contextlib import closing, contextmanager
import json
import os
from pathlib import Path
import re
import sqlite3
import tempfile
import unicodedata
import uuid
import xml.etree.ElementTree as ET

import sound_controls as sound
from zik_protocol import ReadUnavailable, Rejected, _elements

FORMAT = "zik2-control.profiles"
MAX_BYTES = 1024 * 1024
MAX_PROFILES = 512
STARTERS = {
    "Reference": sound.REFERENCE,
    "Gentle bass": sound.GENTLE_BASS,
}
FIELD_ORDER = ("noise_enabled", "noise_mode", "noise_phone_mode", "eq_enabled", "thumb",
               "eq_smart_tune", "concert_enabled", "concert_room", "concert_angle")
CURVE = "parametric_curve"
FIELDS = ("title", "album", "artist", "genre")
PRESET = "/api/audio/preset"
TRACK = "/api/audio/track/metadata"
DEMO_TRACKS = {
    "Studio demo": ("Zik 2 Control", "Sound studio", "Instrumental"),
    "Night drive": ("Northline", "Night signals", "Electronic"),
    "Last light": ("Northline", "Night signals", "Electronic"),
    "Open water": ("Paper Atlas", "Coastlines", "Acoustic"),
}


def name_for(name):
    if not isinstance(name, str) or not name.strip() or any(unicodedata.category(c) == "Cc" for c in name):
        raise ValueError("Enter a single-line profile name.")
    return name


def checked(values):
    if not isinstance(values, dict) or not values or "thumb" in values and CURVE in values:
        raise ValueError("A profile needs sound settings and one EQ method at most.")
    result = {}
    for key, value in values.items():
        if key not in (*FIELD_ORDER, CURVE) or not isinstance(value, str):
            raise ValueError(f"Unknown sound setting or value for {key}.")
        result[key] = sound.canonical(key, value)
    return result


def _unique(pairs):
    result = {}
    for key, value in pairs:
        if key in result:
            raise ValueError(f"Duplicate JSON field: {key}")
        result[key] = value
    return result


def decode_backup(data):
    if len(data) > MAX_BYTES:
        raise ValueError("Profile backup exceeds 1 MiB.")
    try:
        doc = json.loads(data.decode("utf-8"), object_pairs_hook=_unique)
    except (UnicodeError, RecursionError) as exc:
        raise ValueError("Invalid UTF-8 profile backup.") from exc
    if (not isinstance(doc, dict) or set(doc) != {"format", "version", "scope", "profiles"}
            or doc["format"] != FORMAT or type(doc["version"]) is not int or doc["version"] != 1
            or doc["scope"] not in ("headset", "demo") or not isinstance(doc["profiles"], list)
            or len(doc["profiles"]) > MAX_PROFILES):
        raise ValueError("Choose a version 1 Zik 2 profile backup with up to 512 profiles.")
    profiles = {}
    for item in doc["profiles"]:
        if not isinstance(item, dict) or set(item) != {"name", "settings"}:
            raise ValueError("Invalid profile record.")
        name = name_for(item["name"])
        if name in profiles:
            raise ValueError(f"Duplicate profile name: {name}")
        profiles[name] = checked(item["settings"])
    return doc["scope"], profiles


def encode_backup(profiles, demo=False):
    if len(profiles) > MAX_PROFILES:
        raise ValueError("A backup supports up to 512 profiles.")
    items = [{"name": name_for(name), "settings": checked(profiles[name])} for name in sorted(profiles)]
    data = json.dumps({"format": FORMAT, "version": 1, "scope": "demo" if demo else "headset",
                       "profiles": items}, ensure_ascii=False, indent=2).encode("utf-8")
    if len(data) > MAX_BYTES:
        raise ValueError("Profile backup exceeds 1 MiB.")
    return data


def export_to(path, data):
    path = Path(path)
    with tempfile.NamedTemporaryFile(dir=path.parent, delete=False) as target:
        temporary = Path(target.name)
        try:
            target.write(data)
            target.flush()
            os.fsync(target.fileno())
        except BaseException:
            target.close()
            temporary.unlink(missing_ok=True)
            raise
    try:
        os.replace(temporary, path)
    finally:
        temporary.unlink(missing_ok=True)


class Library:
    """One atomic local transaction per edit. Pending writes survive an interrupted session."""
    def __init__(self, directory):
        Path(directory).mkdir(parents=True, exist_ok=True)
        self.path = Path(directory) / "profiles.sqlite3"
        with self.transaction() as conn:
            conn.execute("CREATE TABLE IF NOT EXISTS profiles(name TEXT PRIMARY KEY, settings TEXT NOT NULL)")
            conn.execute("CREATE TABLE IF NOT EXISTS devices(device TEXT NOT NULL, key TEXT NOT NULL, value TEXT NOT NULL, PRIMARY KEY(device,key))")

    @contextmanager
    def transaction(self):
        with closing(sqlite3.connect(self.path)) as conn:
            with conn:
                conn.execute("BEGIN IMMEDIATE")
                yield conn

    def profiles(self):
        with closing(sqlite3.connect(self.path)) as conn:
            return {name: checked(json.loads(data)) for name, data in conn.execute("SELECT name,settings FROM profiles")}

    def merge(self, profiles):
        incoming = {name_for(n): checked(v) for n, v in profiles.items()}
        with self.transaction() as conn:
            local = {n: json.loads(v) for n, v in conn.execute("SELECT name,settings FROM profiles")}
            added = 0
            for base, settings in incoming.items():
                name, suffix = base, 1
                while ((name in local and local[name] != settings) or
                       (name != base and name in incoming)):
                    suffix += 1
                    name = f"{base} ({suffix})"
                if name not in local:
                    if len(local) >= MAX_PROFILES:
                        raise ValueError("This library already contains 512 profiles.")
                    conn.execute("INSERT INTO profiles VALUES(?,?)", (name, json.dumps(settings)))
                    local[name] = settings
                    added += 1
        return added, len(incoming) - added

    def save(self, name, settings, previous=None):
        name, settings = name_for(name), checked(settings)
        with self.transaction() as conn:
            old = conn.execute("SELECT settings FROM profiles WHERE name=?", (name,)).fetchone()
            if (json.loads(old[0]) if old else None) != previous:
                raise ValueError("This profile changed. Open it again before replacing it.")
            if old is None and conn.execute("SELECT COUNT(*) FROM profiles").fetchone()[0] >= MAX_PROFILES:
                raise ValueError("This library already contains 512 profiles.")
            conn.execute("INSERT OR REPLACE INTO profiles VALUES(?,?)", (name, json.dumps(settings)))

    def delete(self, name, previous):
        with self.transaction() as conn:
            old = conn.execute("SELECT settings FROM profiles WHERE name=?", (name,)).fetchone()
            if not old or json.loads(old[0]) != previous:
                raise ValueError("This profile changed. Open it again before deleting it.")
            conn.execute("DELETE FROM profiles WHERE name=?", (name,))

    def device_value(self, device, key, default=None):
        with closing(sqlite3.connect(self.path)) as conn:
            row = conn.execute("SELECT value FROM devices WHERE device=? AND key=?", (device, key)).fetchone()
        return json.loads(row[0]) if row else default

    def set_value(self, device, key, value, *, expected=...):
        if not device:
            raise ValueError("Choose a headset first.")
        with self.transaction() as conn:
            if expected is not ...:
                row = conn.execute("SELECT value FROM devices WHERE device=? AND key=?", (device, key)).fetchone()
                if (json.loads(row[0]) if row else None) != expected:
                    raise ValueError("This headset record changed. Open it again.")
            conn.execute("INSERT OR REPLACE INTO devices VALUES(?,?,?)", (device, key, json.dumps(value)))


def norm(value):
    return unicodedata.normalize("NFC", value.strip()).lower() if isinstance(value, str) else ""


def rule_match(rules, track, names):
    best, best_rank = None, 0
    for rule in rules:
        if rule["profile"] not in names:
            continue
        mask = 0
        for index, key in enumerate(FIELDS):
            expected = norm(rule.get(key, ""))
            if expected and expected != norm(track.get(key)):
                break
            if expected:
                mask |= 1 << (3 - index)
        else:
            rank = mask.bit_count() * 16 + mask
            if rank > best_rank:
                best, best_rank = rule["profile"], rank
    return best


class Playback:
    def __init__(self):
        self.previous = None
        self.handled = False
        self.suppress_next = False

    def manual_change(self):
        self.handled = True
        if self.previous is None:
            self.suppress_next = True

    def observe(self, rules, track, names):
        if norm(track.get("playing")) not in ("1", "true"):
            return None
        current = [norm(track.get(key)) for key in FIELDS]
        if not any(current):
            return None
        pairs = [] if self.previous is None else [(a, b) for a, b in zip(self.previous[:3], current[:3]) if a and b]
        changed = self.previous is None or any(a != b for a,b in pairs) or (
            not pairs and self.previous[-1] and current[-1] and self.previous[-1] != current[-1])
        if changed:
            self.previous = current
            self.handled = self.suppress_next
            self.suppress_next = False
        else:
            self.previous = [b or a for a,b in zip(self.previous, current)]
        if self.handled:
            return None
        return rule_match(rules, track, names)

    def applied(self):
        self.handled = True


def apply_profile(headset, settings):
    values = checked(settings)
    params = [k for k in FIELD_ORDER if not k.endswith("_enabled")]
    flags = [k for k in FIELD_ORDER if k.endswith("_enabled")]
    count = 0
    try:
        for key in (*params, CURVE, *flags):
            if key in values:
                sound.write(headset, key, values[key])
                count += 1
    except (ValueError, OSError) as exc:
        raise OSError(f"{count} sound settings applied before the profile stopped. {exc}") from exc
    return count


def _bypass(headset):
    raw = headset._get(PRESET + "/bypass", "preset").get("bypass", "").strip().lower()
    if raw not in ("true", "false"):
        raise ReadUnavailable("Headset omitted the preset bypass state.")
    return raw == "true"


def _create(headset, arg):
    store, device, label = arg["library"], arg["device"], name_for(arg["label"])
    curve, slot = sound.canonical(CURVE, arg["curve"]), "onboard/" + label
    if not re.fullmatch(r"[vV]?2\.0[15]", headset._firmware().strip()):
        raise ValueError("On-headset preset creation requires firmware 2.01 or 2.05.")
    previous = headset._current()
    prior = arg.get("prior")
    if prior and prior.get("id"):
        raise ValueError("This preset already has a saved headset ID.")
    safe = re.sub(r"[^A-Za-z0-9_-]+", "-", label).strip("-")[:21] or "EQ"
    name = f"Zik-{safe}-{uuid.uuid4().hex[:6]}"
    pending = {"pending": name}
    store.set_value(device, slot, pending, expected=prior)
    try:
        sound.write(headset, CURVE, curve)
        sound.write(headset, "eq_enabled", "true")
    except (ValueError, OSError):
        store.set_value(device, slot, prior, expected=pending)
        raise
    suffix = f"?name={name}&album=&link_album=0&artist=&link_artist=0&genre=&link_genre=0&song=&link_song=0"
    try:
        answer = headset._request(PRESET + "/save", "", suffix)
    except Rejected:
        store.set_value(device, slot, prior, expected=pending)
        raise
    except OSError as exc:
        raise OSError(f"Save unconfirmed for {name}. Reconnect and inspect the headset before another save.") from exc
    items = [item for child in answer for item in _elements(child, "preset")]
    if len(items) != 1 or sum(1 for _ in answer.iter("preset")) != 1:
        raise OSError(f"Save unconfirmed for {name}. Headset did not return one assigned preset.")
    fields = items[0].attrib
    raw = fields.get("id", "")
    if not re.fullmatch(r"[0-9]{1,10}", raw) or not 0 < int(raw) <= 2147483647 or int(raw) == previous:
        raise OSError(f"Save unconfirmed for {name}. Headset did not identify a new preset.")
    record = {"id": int(raw), "name": name}
    counter = fields.get("counter", "")
    if re.fullmatch(r"[0-9]{1,10}", counter) and int(counter) <= 2147483647:
        record["counter"] = int(counter)
    try:
        store.set_value(device, slot, record, expected=pending)
    except (sqlite3.Error, ValueError, OSError) as exc:
        raise OSError(f"Headset saved {name} as #{raw}. Could not store its local shortcut.") from exc
    try:
        active = headset._current() == int(raw)
    except OSError:
        active = False
    return {**record, "active": active}


def perform(headset, action, arg=None):
    if action == "profile.capture":
        values = sound.snapshot(headset)
        if arg.get("curve"):
            values.pop("thumb", None)
            values[CURVE] = arg["curve"]
        return {**arg, "settings": checked(values)}
    if action in ("profile.apply", "profile.automatic"):
        return {"name": arg["name"], "count": apply_profile(headset, arg["settings"])}
    if action == "profile.demo_track":
        from zik_protocol import _SimulatedStream
        if not isinstance(headset._stream, _SimulatedStream):
            raise ValueError("Sample tracks require a simulated headset.")
        if arg == "Pause playback":
            meta = dict(headset._get(TRACK, "metadata"))
            meta["playing"] = "false"
        else:
            if arg not in DEMO_TRACKS:
                raise ValueError("Choose a sample track.")
            artist, album, genre = DEMO_TRACKS[arg]
            meta = dict(title=arg, artist=artist, album=album, genre=genre, playing="true")
        headset._stream.state["metadata"] = meta
        return dict(headset._get(TRACK, "metadata"))
    if action == "profile.rule_track":
        return {"editor": arg, "track": dict(headset._get(TRACK, "metadata"))}
    if action == "profile.tick":
        return {"generation": arg, "track": dict(headset._get(TRACK, "metadata"))}
    if action == "profile.track":
        return dict(headset._get(TRACK, "metadata"))
    if action == "profile.current":
        value = headset._current()
        if value <= 0:
            raise ValueError("Headset has no active positive preset ID to remember.")
        return value
    if action == "profile.recall":
        return headset.activate_preset(arg)
    if action == "profile.bypass":
        if arg is not None:
            if type(arg) is not bool:
                raise ValueError("Select Hear or Bypass.")
            headset._request(PRESET + "/bypass", "set", "?arg=" + str(arg).lower())
        actual = _bypass(headset)
        if arg is not None and actual != arg:
            raise OSError("Headset reported a different preset bypass state.")
        return actual
    if action == "profile.create":
        return _create(headset, arg)
    raise ValueError(f"Unknown profile action {action}")


def simulate(answer, path, query, state):
    if path == PRESET + "/bypass/set" and query in ("arg=true", "arg=false"):
        state["bypass"] = query == "arg=true"
    elif path == PRESET + "/bypass/get":
        ET.SubElement(answer, "preset", bypass=str(state.get("bypass", False)).lower())
    elif path == PRESET + "/counter/get":
        ET.SubElement(answer, "preset", counter=str(state.get("save_counter", 0)))
    elif path == PRESET + "/save":
        if not re.fullmatch(r"name=[A-Za-z0-9][ A-Za-z0-9_-]{0,31}&album=&link_album=0&artist=&link_artist=0&genre=&link_genre=0&song=&link_song=0", query):
            answer.set("error", "true")
            return True
        ids = state.setdefault("saved_ids", {1})
        new_id = max(ids, default=0) + 1
        ids.add(new_id)
        state["active_preset"] = new_id
        state["save_counter"] = state.get("save_counter", 0) + 1
        ET.SubElement(answer, "preset", id=str(new_id), counter=str(state["save_counter"]))
    else:
        return False
    return True
