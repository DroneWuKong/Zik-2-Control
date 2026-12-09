"""Use the project's stock firmware identifier from the source tree or desktop bundle."""
from pathlib import Path
import sys

if not getattr(sys, "frozen", False):
    sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "tools"))

from stock_205 import STOCK_205_SHA256, read_stock_image


def check_stock(path):
    read_stock_image(path)
    return f"Verified Parrot Zik 2.0 stock firmware 2.05.\nSHA-256  {STOCK_205_SHA256}"
