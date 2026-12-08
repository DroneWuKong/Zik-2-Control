#!/usr/bin/env python3
"""Synthesize a standalone WAV to match a named Zik 2.05 feedback resource."""

import argparse
import io
import math
import struct
import wave
from pathlib import Path

from inspect_firmware import inspect_package
from stock_205 import read_stock_image

# Times are fractions of the target clip. Each note has a start, end and pitch.
CUES = {
    "menu-ok": ("bruit_menu_ok.wav", [(0.02, 0.55, 660), (0.42, 1.0, 880)]),
    "volume": ("bruit_volume.wav", [(0.01, 0.22, 720)]),
    "shutdown": ("bruit_shutdown.wav",
                 [(0.02, 0.38, 660), (0.26, 0.66, 495), (0.53, 1.0, 330)]),
}


def cue_spec(image, origin, cue):
    name = "Soprano/Common/Sounds/Wav/" + CUES[cue][0]
    tracks = []
    inspect_package(image, origin, [], tracks, [])
    matches = [track for track in tracks if track["name"] == name]
    if len(matches) != 1:
        raise ValueError(f"Expected one firmware resource named {name}, found {len(matches)}")
    return matches[0]


def synthesize(cue, spec, peak_dbfs):
    if not math.isfinite(peak_dbfs) or not -60 <= peak_dbfs <= 0:
        raise ValueError("Peak must be between -60 and 0 dBFS")
    if (spec["channels"], spec["pcm_bits"], spec["sample_rate_hz"]) != (1, 16, 16000):
        raise ValueError("Expected the stock 16 kHz, mono, 16-bit PCM format")
    frames = spec["frames"]
    rate = spec["sample_rate_hz"]
    samples = [0.0] * frames
    for begin, end, pitch in CUES[cue][1]:
        start = round(begin * frames)
        stop = round(end * frames)
        for index in range(start, stop):
            t = (index - start) / rate
            progress = (index - start) / max(1, stop - start - 1)
            envelope = math.sin(math.pi * progress) ** 2 * math.exp(-3 * progress)
            samples[index] += envelope * math.sin(2 * math.pi * pitch * t)
    maximum = max((abs(sample) for sample in samples), default=0)
    if not maximum:
        raise ValueError("Resource is too short to synthesize the selected cue")
    # dBFS is referenced to the full signed 16-bit amplitude. The positive
    # limit is one count smaller than the magnitude of the negative limit.
    target = min(32767, 32768 * 10 ** (peak_dbfs / 20))
    pcm = b"".join(struct.pack("<h", round(s * target / maximum)) for s in samples)
    stream = io.BytesIO()
    with wave.open(stream, "wb") as audio:
        audio.setparams((1, 2, rate, frames, "NONE", "PCM"))
        audio.writeframes(pcm)
    return stream.getvalue()


def render_file(image, cue, output, peak_dbfs):
    if output.suffix.lower() != ".wav":
        raise ValueError("Choose a .wav output filename")
    spec = cue_spec(read_stock_image(image), image.name, cue)
    audio = synthesize(cue, spec, peak_dbfs)
    stream = output.open("xb")
    try:
        with stream:
            stream.write(audio)
    except OSError:
        output.unlink(missing_ok=True)
        raise
    return spec


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("image", type=Path, help="official Zik 2.05 PLF")
    parser.add_argument("cue", choices=CUES)
    parser.add_argument("output", type=Path, help="new standalone WAV filename")
    parser.add_argument("--peak-dbfs", type=float, default=-24,
                        help="digital peak from -60 to 0 dBFS (default -24)")
    args = parser.parse_args()
    try:
        spec = render_file(args.image, args.cue, args.output, args.peak_dbfs)
    except (OSError, ValueError) as error:
        parser.exit(1, f"{parser.prog}: {error}\n")
    print(f"Wrote {args.output} with {spec['frames']} frames at {spec['sample_rate_hz']} Hz "
          f"for {spec['name']}")


if __name__ == "__main__":
    main()
