"""Check cue synthesis and output handling without vendor assets."""

import io
import math
import struct
import tempfile
import unittest
import wave
from pathlib import Path
from unittest.mock import patch

import design_cue
from test_inspect_firmware import package


def synthetic_image(cue):
    buffer = io.BytesIO()
    with wave.open(buffer, "wb") as audio:
        audio.setparams((1, 2, 16000, 0, "NONE", "PCM"))
        audio.writeframes(bytes(2000 * 2))
    name = "Soprano/Common/Sounds/Wav/" + design_cue.CUES[cue][0]
    return package(0, package(4, name.encode() + b"\0" + buffer.getvalue()))


class CueDesignTest(unittest.TestCase):
    def test_each_original_cue_preserves_format_and_reaches_requested_peak(self):
        outputs = set()
        for cue in design_cue.CUES:
            with self.subTest(cue=cue):
                spec = design_cue.cue_spec(synthetic_image(cue), "fixture", cue)
                rendered = design_cue.synthesize(cue, spec, -24)
                with wave.open(io.BytesIO(rendered)) as audio:
                    self.assertEqual(audio.getparams()[:4], (1, 2, 16000, 2000))
                    samples = struct.unpack("<2000h", audio.readframes(2000))
                self.assertEqual(samples[0], 0)
                self.assertEqual(samples[-1], 0)
                self.assertEqual(max(map(abs, samples)), round(32768 * 10 ** (-24 / 20)))
                self.assertNotIn(rendered, outputs)
                outputs.add(rendered)

    def test_bad_image_and_existing_output(self):
        with tempfile.TemporaryDirectory() as directory:
            image = Path(directory, "fixture.plf")
            source = synthetic_image("volume")
            image.write_bytes(source)
            output = Path(directory, "volume.wav")
            with self.assertRaises(ValueError):
                design_cue.render_file(image, "volume", output, -24)
            self.assertFalse(output.exists())
            with patch.object(design_cue, "read_stock_image", return_value=source):
                design_cue.render_file(image, "volume", output, -24)
                original = output.read_bytes()
                with self.assertRaises(FileExistsError):
                    design_cue.render_file(image, "volume", output, -30)
                self.assertEqual(output.read_bytes(), original)
            self.assertEqual(image.read_bytes(), source)

    def test_missing_event_or_invalid_level(self):
        source = synthetic_image("menu-ok")
        with self.assertRaisesRegex(ValueError, "found 0"):
            design_cue.cue_spec(source, "fixture", "shutdown")
        spec = design_cue.cue_spec(source, "fixture", "menu-ok")
        for peak in (-61, 1, math.nan):
            with self.subTest(peak=peak), self.assertRaises(ValueError):
                design_cue.synthesize("menu-ok", spec, peak)


if __name__ == "__main__":
    unittest.main()
