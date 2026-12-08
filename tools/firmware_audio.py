#!/usr/bin/env python3
"""Report the stock Zik 2.05 media routes, call chains and noise-control asset layout."""

import argparse
import hashlib
import json
import re
import struct
import xml.etree.ElementTree as ET
from pathlib import Path

from inspect_firmware import iter_package_files
from stock_205 import read_stock_image

TALA = "configs/tala_cuba.xml"
TANGO = "configs/tango_cuba.xml"
TAMTAM = "configs/tamtam.xml"
NOISE_ASSETS = (
    "data/noiseController", "data/noiseController_COMM", "data/noiseController_W2",
)
CALL = "TAMTAM_SS_COMMUNICATION"
MUSIC = "TAMTAM_SS_STREAMING_BLUE"


def route_map(payload):
    """Resolve each virtual route's provider and specific config ID."""
    root = ET.fromstring(payload)
    providers = {}
    for provider in root.findall("{*}OS_devices/{*}provider"):
        for config in provider.findall("{*}config"):
            key = provider.attrib["OSDev"], config.attrib["id"]
            if key in providers:
                raise ValueError(f"duplicate Tala provider/config: {key}")
            providers[key] = {
                "rate_hz": int(config.attrib["rate"]),
                "channels": int(config.attrib["nb_chan"]),
                "sample_bits": int(config.attrib["smp_fmt"]),
                "direction": provider.attrib["direction"],
            }
    devices = {}
    for device in root.findall("{*}VI_devices/{*}device"):
        name = device.attrib["name"]
        if name in devices:
            raise ValueError(f"duplicate Tala virtual device: {name}")
        routes = []
        for route in device.findall("{*}route"):
            key = route.attrib["OSDev"], route.attrib["config"]
            if key not in providers:
                raise ValueError(f"{name}: missing Tala provider/config {key}")
            routes.append({
                "provider": key[0], "config": key[1], **providers[key],
                "converter": route.get("srconv"), "route_type": route.get("type"),
            })
        devices[name] = routes
    return devices


def call_chains(payload):
    # The pinned Cuba file has one divider comment containing illegal repeated hyphens.
    # Remove only comments made entirely of spaces, tabs and repeated hyphens.
    root = ET.fromstring(re.sub(rb"<!--[ \t]*-{2,}[ \t]*-->", b"", payload))
    chains = {}
    for chain in root.findall("{*}voice/{*}chain"):
        name = chain.attrib["name"]
        if name not in ("NB_ComRX", "NB_ComTX", "WB_ComRX", "WB_ComTX"):
            continue
        blocks = chain.findall("{*}block")
        endpoints = {}
        for block in blocks:
            if block.get("type") in ("TalaInput", "TalaOutput"):
                rate = block.findtext("{*}param/{*}frequency")
                if rate is None:
                    raise ValueError(f"{name}: missing endpoint frequency")
                endpoints[block.attrib["name"]] = int(rate)
        chains[name] = {
            "blocks": len(blocks), "endpoint_rates_hz": endpoints,
            "block_types": sorted({b.attrib["type"] for b in blocks}),
        }
    return chains


def session_interactions(payload):
    """Read both ordered cases. Incoming and ongoing actions belong to different sessions."""
    root = ET.fromstring(payload)
    sessions = {}
    for session in root.findall("sessionlist/session"):
        name = session.attrib["ID"]
        if name in (CALL, MUSIC):
            sessions[name] = [v.text.strip() for v in session.findall("VDlist/VD")]
    rules = []
    for active in root.findall("ruleset/ONGsession"):
        for incoming in active.findall("INCsession"):
            pair = active.attrib["ID"], incoming.attrib["ID"]
            if pair in ((CALL, MUSIC), (MUSIC, CALL)):
                rules.append({
                    "ongoing": pair[0], "incoming": pair[1],
                    "ongoing_action": incoming.attrib["ONGaction"],
                    "incoming_action": incoming.attrib["INCaction"],
                })
    return {"devices": sessions, "rules": rules}


def noise_layout(name, payload):
    if len(payload) < 12:
        raise ValueError(f"{name}: incomplete noise resource header")
    first_word, data_size, index_size = struct.unpack_from("<III", payload)
    if first_word != 0 or 12 + data_size + index_size != len(payload) or index_size % 4:
        raise ValueError(f"{name}: inconsistent noise resource lengths")
    index = payload[12 + data_size:]
    offsets = [word for (word,) in struct.iter_unpack("<I", index)]
    if any(offset % 4 or offset + 4 > data_size for offset in offsets):
        raise ValueError(f"{name}: index word outside aligned data region")
    return {
        "bytes": len(payload), "sha256": hashlib.sha256(payload).hexdigest(),
        "data_bytes": data_size, "index_words": len(offsets),
        "index_sha256": hashlib.sha256(index).hexdigest(),
    }


def audio_report(data, origin):
    required = {TALA, TANGO, TAMTAM, *NOISE_ASSETS}
    files = {}
    for name, payload in iter_package_files(data, origin):
        if name in required:
            if name in files:
                raise ValueError(f"duplicate audio resource: {name}")
            files[name] = payload
    missing = required.difference(files)
    if missing:
        raise ValueError(f"missing audio resources: {', '.join(sorted(missing))}")
    layouts = {name: noise_layout(name, files[name]) for name in NOISE_ASSETS}
    default, comm = (files[name] for name in NOISE_ASSETS[:2])
    equal_size = len(default) == len(comm)
    return {
        "image_sha256": hashlib.sha256(data).hexdigest(),
        "virtual_devices": route_map(files[TALA]), "media_sessions": session_interactions(files[TAMTAM]),
        "call_chains": call_chains(files[TANGO]), "noise_resources": layouts,
        "default_vs_comm_differing_bytes_at_same_offset": (
            sum(a != b for a, b in zip(default, comm)) if equal_size else None
        ),
    }


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("image", type=Path, help="Parrot's stock Zik 2.05 PLF")
    args = parser.parse_args()
    try:
        info = audio_report(read_stock_image(args.image), args.image.name)
    except (OSError, ValueError, ET.ParseError, KeyError) as error:
        parser.exit(1, f"{parser.prog}: {error}\n")
    print(json.dumps(info, indent=2))


if __name__ == "__main__":
    main()
