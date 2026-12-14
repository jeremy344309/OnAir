#!/usr/bin/env python3
"""Compose the official station logos (downloaded by fetch_official_logos.py into probe-out/)
into the app's bundled square tiles: app/src/main/res/drawable-nodpi/<logoRes>.png.
Uses the same rules as the app: logoMode fill / crop / fit (with logoPad) on logoBg."""
import json, os, sys
from PIL import Image, ImageColor
SIZE = 384
src_dir = sys.argv[1] if len(sys.argv) > 1 else "probe-out"
cat = json.load(open("app/src/main/assets/stations.json"))
for s in cat["stations"]:
    p = os.path.join(src_dir, s["id"] + ".png")
    if not os.path.exists(p):
        p = os.path.join(src_dir, s["id"] + ".src")
    if not os.path.exists(p) or not s.get("logoRes"):
        print("skip", s["id"]); continue
    im = Image.open(p).convert("RGBA")
    canvas = Image.new("RGBA", (SIZE, SIZE), ImageColor.getrgb(s.get("logoBg") or "#FFFFFF") + (255,))
    mode, pad = s.get("logoMode"), s.get("logoPad") or 0
    w, h = im.size
    if mode == "fill":
        canvas.alpha_composite(im.resize((SIZE, SIZE), Image.LANCZOS))
    elif mode == "crop":
        m = min(w, h); l = (w - m) // 2; t = (h - m) // 2
        canvas.alpha_composite(im.crop((l, t, l + m, t + m)).resize((SIZE, SIZE), Image.LANCZOS))
    else:
        inner = SIZE * (1 - 2 * min(max(pad, 0), 0.4)); sc = min(inner / w, inner / h)
        dw, dh = max(1, round(w * sc)), max(1, round(h * sc))
        canvas.alpha_composite(im.resize((dw, dh), Image.LANCZOS), ((SIZE - dw) // 2, (SIZE - dh) // 2))
    canvas.convert("RGB").save(os.path.join("app/src/main/res/drawable-nodpi", s["logoRes"] + ".png"))
    print("ok", s["id"])
