"""Exercises the standalone inspector using only original synthetic fixtures."""

import hashlib
import io
import json
import struct
import subprocess
import sys
import tempfile
import unittest
import wave
from pathlib import Path

SCRIPT = Path(__file__).with_name("inspect_firmware.py")


def package(section_type, payload):
    section = struct.pack("<5I", section_type, len(payload), 0, 0, 0) + payload
    section += bytes(-len(payload) % 4)
    header = struct.pack("<4s13I", b"PLF!", 12, 56, 20, 1, 0, 4, 51, 0, 2, 5, 0, 0,
                         56 + len(section))
    return header + section


def wave_sample():
    stream = io.BytesIO()
    with wave.open(stream, "wb") as audio:
        audio.setparams((1, 2, 16000, 0, "NONE", "PCM"))
        audio.writeframes(bytes(32))
    return stream.getvalue()


class FirmwareInventoryTest(unittest.TestCase):
    def run_cli(self, image, *options):
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory, "fixture.plf")
            path.write_bytes(image)
            return subprocess.run([sys.executable, str(SCRIPT), str(path), *options],
                                  capture_output=True, text=True, check=False)

    def test_nested_audio(self):
        audio = wave_sample()
        nested = package(4, b"tones/example.wav\0" + audio)
        image = package(0, nested)
        result = self.run_cli(image, "--expected-sha256", hashlib.sha256(image).hexdigest())
        self.assertEqual(result.returncode, 0, result.stderr)
        report = json.loads(result.stdout)
        self.assertEqual(len(report["packages"]), 2)
        self.assertEqual(report["files"], ["tones/example.wav"])
        self.assertEqual(report["wav_count"], 1)
        self.assertEqual(report["waves"][0], {
            "name": "tones/example.wav", "sha256": hashlib.sha256(audio).hexdigest(),
            "channels": 1, "sample_rate_hz": 16000, "pcm_bits": 16, "frames": 16,
            "duration_seconds": 0.001,
        })

    def test_invalid_sizes_and_incomplete_pcm(self):
        image = package(4, b"tones/example.wav\0" + wave_sample())
        bad_section = bytearray(image)
        struct.pack_into("<I", bad_section, 60, len(image))
        bad_audio = bytearray(wave_sample())
        struct.pack_into("<I", bad_audio, bad_audio.index(b"data") + 4, 31)
        malformed = [
            (image[:12], "truncated PLF header"),
            (image[:-4], "declared package size"),
            (bad_section, "invalid section length"),
            (package(4, b"clip.wav\0" + bad_audio), "partial PCM frame"),
        ]
        for altered, expected in malformed:
            with self.subTest(expected=expected):
                result = self.run_cli(altered)
                self.assertNotEqual(result.returncode, 0)
                self.assertIn(expected, result.stderr)
                self.assertEqual(result.stdout, "")

    def test_incorrect_digest(self):
        image = package(4, b"clip.wav\0" + wave_sample())
        result = self.run_cli(image, "--expected-sha256", "0" * 64)
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("SHA-256 differs", result.stderr)
        self.assertEqual(result.stdout, "")


if __name__ == "__main__":
    unittest.main()
