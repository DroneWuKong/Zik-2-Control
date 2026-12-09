"""Render the original Zik 2 listening loop as a mono PCM WAV (Python 3)."""

import argparse
import math
import struct
import wave
from pathlib import Path


RATE = 16000
BEAT = 0.5
BAR = 4 * BEAT
SCALE = 32767
DEFAULT_WAV = Path(__file__).resolve().parents[1] / "docs" / "audio" / "bass-check.wav"


def add_note(samples, start, duration, frequency, level, harmonics, decay):
    """Mix a plucked note with a raised-cosine attack and release."""
    offset = round(start * RATE)
    length = round(duration * RATE)
    for index in range(length):
        t = index / RATE
        remaining = (length - 1 - index) / RATE
        fade = min(1.0, t / 0.012, remaining / 0.045)
        envelope = 0.5 * (1 - math.cos(math.pi * fade)) * math.exp(-decay * t)
        phase = math.tau * frequency * t
        tone = sum(gain * math.sin(h * phase) for h, gain in harmonics)
        samples[offset + index] += level * envelope * tone


def render(output):
    samples = [0.0] * round(4 * BAR * RATE)
    # E2, G2 and D2 straddle the preset's 80 Hz band. The 880 Hz tap
    # supplies the same midrange reference in every bar and on every playback.
    bass_pattern = ((0, 82.41, 0.40), (1.5, 98.00, 0.18),
                    (2, 73.42, 0.42), (3, 82.41, 0.36))
    for bar in range(4):
        start = bar * BAR
        for beat, pitch, duration in bass_pattern:
            add_note(samples, start + beat * BEAT, duration, pitch, 0.23,
                     ((1, 1.0), (2, 0.14), (3, 0.035)), 1.9)
        for beat in (0.5, 1, 2.5, 3):
            add_note(samples, start + beat * BEAT, 0.15, 880, 0.062,
                     ((1, 1.0), (2, 0.25)), 12.0)
    pcm = struct.pack(f"<{len(samples)}h", *(round(s * SCALE) for s in samples))
    with wave.open(str(output), "wb") as wav:
        wav.setparams((1, 2, RATE, 0, "NONE", "not compressed"))
        wav.writeframes(pcm)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("output", nargs="?", type=Path, default=DEFAULT_WAV)
    render(parser.parse_args().output)
