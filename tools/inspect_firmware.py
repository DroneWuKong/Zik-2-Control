#!/usr/bin/env python3
"""Read the file and audio inventories of uncompressed Parrot PLF v12 packages."""

import argparse
import hashlib
import html
import json
import struct
from pathlib import Path

HEADER = struct.Struct("<4s13I")
SECTION = struct.Struct("<5I")


def read_wave(name, payload):
    if (len(payload) < 12 or payload[:4] != b"RIFF" or payload[8:12] != b"WAVE"
            or int.from_bytes(payload[4:8], "little") + 8 != len(payload)):
        raise ValueError(f"{name}: invalid RIFF/WAVE length or header")
    cursor = 12
    fmt = None
    pcm_length = None
    while cursor < len(payload):
        if cursor + 8 > len(payload):
            raise ValueError(f"{name}: truncated RIFF chunk header")
        chunk, length = struct.unpack_from("<4sI", payload, cursor)
        start = cursor + 8
        cursor = start + length + length % 2
        if cursor > len(payload):
            raise ValueError(f"{name}: truncated RIFF chunk")
        if chunk == b"fmt ":
            if fmt is not None or length < 16:
                raise ValueError(f"{name}: invalid PCM format chunk")
            fmt = struct.unpack_from("<HHIIHH", payload, start)
        elif chunk == b"data":
            if pcm_length is not None:
                raise ValueError(f"{name}: multiple PCM data chunks")
            pcm_length = length
    if fmt is None or pcm_length is None:
        raise ValueError(f"{name}: missing WAV format or data")
    encoding, channels, rate, byte_rate, alignment, bits = fmt
    if encoding != 1 or channels == 0 or rate == 0 or bits == 0 or bits % 8:
        raise ValueError(f"{name}: unsupported WAV format (expected byte-aligned PCM)")
    if alignment != channels * (bits // 8) or byte_rate != rate * alignment:
        raise ValueError(f"{name}: inconsistent PCM format")
    if pcm_length % alignment:
        raise ValueError(f"{name}: partial PCM frame")
    frames = pcm_length // alignment
    return {
        "name": name,
        "sha256": hashlib.sha256(payload).hexdigest(),
        "channels": channels,
        "sample_rate_hz": rate,
        "pcm_bits": bits,
        "frames": frames,
        "duration_seconds": round(frames / rate, 6),
    }


def iter_package_files(data, origin, packages=None, depth=0):
    """Yield named files recursively. Optionally collect package versions as they are read."""
    if depth > 8:
        raise ValueError(f"{origin}: packages nested too deeply")
    if len(data) < HEADER.size:
        raise ValueError(f"{origin}: truncated PLF header")
    fields = HEADER.unpack_from(data)
    if fields[:4] != (b"PLF!", 12, HEADER.size, SECTION.size):
        raise ValueError(f"{origin}: expected PLF v12 with standard section headers")
    if fields[-1] != len(data):
        raise ValueError(f"{origin}: declared package size differs from file length")
    if packages is not None:
        packages.append({"container": origin, "version": ".".join(map(str, fields[9:12]))})
    offset = HEADER.size
    while offset < len(data):
        if len(data) - offset < SECTION.size:
            raise ValueError(f"{origin}: truncated section header")
        kind, length, _, _, expanded_length = SECTION.unpack_from(data, offset)
        begin = offset + SECTION.size
        end = begin + length
        next_offset = end + (-length % 4)
        if next_offset > len(data):
            raise ValueError(f"{origin}: invalid section length or padding")
        if expanded_length:
            raise ValueError(f"{origin}: compressed sections are unsupported")
        payload = data[begin:end]
        if kind == 4:
            raw_name, separator, content = payload.partition(b"\0")
            name = raw_name.decode("utf-8")
            if not separator or not name or not name.isprintable():
                raise ValueError(f"{origin}: invalid named file entry")
            yield name, content
            if name.lower().endswith(".plf"):
                yield from iter_package_files(content, name, packages, depth + 1)
        elif kind == 0 and payload.startswith(b"PLF!"):
            yield from iter_package_files(payload, f"{origin}/nested@{offset}", packages, depth + 1)
        offset = next_offset


def inspect_package(data, origin, files, tracks, packages, depth=0):
    for name, content in iter_package_files(data, origin, packages, depth):
        files.append(name)
        if name.lower().endswith(".wav"):
            tracks.append(read_wave(name, content))


def wav_table(tracks):
    print("| Packaged WAV | Channels | Rate (Hz) | PCM bits | Frames | Duration (s) |")
    print("| --- | ---: | ---: | ---: | ---: | ---: |")
    for track in tracks:
        name = html.escape(track["name"]).replace("|", "&#124;")
        print(f"| <code>{name}</code> | {track['channels']} | {track['sample_rate_hz']} "
              f"| {track['pcm_bits']} | {track['frames']} | {track['duration_seconds']:.3f} |")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("image", type=Path, help="path to the downloaded firmware file")
    parser.add_argument("--expected-sha256", help="require the whole-file SHA-256 digest to match")
    parser.add_argument("--wav-table", action="store_true", help="print the WAV inventory as Markdown")
    args = parser.parse_args()
    try:
        data = args.image.read_bytes()
        digest = hashlib.sha256(data).hexdigest()
        if args.expected_sha256 is not None and digest != args.expected_sha256.lower():
            raise ValueError("whole-file SHA-256 differs from the expected digest")
        files, tracks, packages = [], [], []
        inspect_package(data, args.image.name, files, tracks, packages)
        tracks.sort(key=lambda track: track["name"])
    except (OSError, ValueError) as err:
        parser.exit(1, f"{parser.prog}: {err}\n")
    if args.wav_table:
        wav_table(tracks)
    else:
        print(json.dumps({
            "sha256": digest, "bytes": len(data), "packages": packages,
            "file_count": len(files), "files": sorted(files),
            "wav_count": len(tracks), "waves": tracks,
        }, indent=2, ensure_ascii=True))


if __name__ == "__main__":
    main()
