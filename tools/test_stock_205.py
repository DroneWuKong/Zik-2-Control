import hashlib
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

import stock_205


class StockImageTest(unittest.TestCase):
    def test_truncated_or_wrong_image_rejected_even_with_correct_name(self):
        with tempfile.TemporaryDirectory() as folder:
            path = Path(folder) / "zik_release_2.05.plf"
            expected = b"synthetic bytes"
            with patch.object(stock_205, "STOCK_205_BYTES", len(expected)), patch.object(
                stock_205, "STOCK_205_SHA256", hashlib.sha256(expected).hexdigest()
            ):
                for invalid in (expected[:-1], expected + b"x", expected.upper()):
                    path.write_bytes(invalid)
                    with self.assertRaises(ValueError):
                        stock_205.read_stock_image(path)
                path.write_bytes(expected)
                self.assertEqual(stock_205.read_stock_image(path), expected)

    def test_requires_reported_main_version(self):
        before = "Installed software\nMain firmware   2.01\nParrot lists a newer Zik 2 release, 2.05."
        after = "Installed software\nMain firmware   V2.05\nPIC firmware   1.0\n\nOnboard preset"
        self.assertFalse(stock_205.check_headset_report(before)[0])
        self.assertTrue(stock_205.check_headset_report(after)[0])
        self.assertFalse(stock_205.check_headset_report("Demo headset\n" + after)[0])
        for report in (
            "Installed software\nCould not read\n\nOnboard preset\nMain firmware   2.05",
            "Installed software\nMain firmware   Not reported",
            "Installed software\nMain firmware   2.01\nMain firmware   2.05",
            "Firmware 2.05",
        ):
            with self.subTest(report=report):
                self.assertFalse(stock_205.check_headset_report(report)[0])

    def test_pre_update_report_flags_other_generations_and_newer_versions(self):
        for version, expected in (("2.01", True), ("2.05", True), ("1.10", False),
                                  ("3.07", False), ("2.06", False), ("2.5.1", False)):
            with self.subTest(version=version):
                report = f"Installed software\nMain firmware   {version}"
                self.assertEqual(stock_205.check_headset_report(report, before=True)[0], expected)
        demo = "Demo headset\nInstalled software\nMain firmware   2.01"
        self.assertFalse(stock_205.check_headset_report(demo, before=True)[0])
