"""Inspect only the newly installed offline fixture on a disposable hosted AVD."""
import base64
import io
import os
import sys
from pathlib import Path
from PIL import Image

assert os.environ["GITHUB_ACTIONS"] == "true"
stage = sys.argv[1]
img = Image.open(Path("device-proof") / (stage + ".png")).convert("RGB")
w, h = img.size
median = sorted(img.resize((40,40)).convert("L").getdata())[800]
print("UI", stage, w, h, "median", median)
if stage in ("dark", "dark-return", "swipe", "repeat", "night-landscape", "restored", "font130"):
    assert (w > h) == (stage == "night-landscape"), "wrong orientation"
    assert (median < 110) == (stage in ("dark", "dark-return", "night-landscape")), "wrong theme"
    img.thumbnail((280, 340))
    out = io.BytesIO()
    img.save(out, "JPEG", quality=65)
    print("FIXTURE_UI", stage, base64.b64encode(out.getvalue()).decode())
