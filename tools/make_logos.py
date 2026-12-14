#!/usr/bin/env python3
"""Generates the bundled station logo tiles (PNG) used in the app,
the home-screen widget and Android Auto.

Usage: python3 tools/make_logos.py <font-bold.ttf> <font-medium.ttf>
(Heebo, SIL Open Font License; any Hebrew-capable font works.)
Requires Pillow built with libraqm (for right-to-left text).
"""
import sys, os
from PIL import Image, ImageDraw, ImageFont, ImageFilter

BOLD, MED = sys.argv[1], sys.argv[2]
OUT = os.path.join(os.path.dirname(__file__), "..", "app", "src", "main", "res", "drawable-nodpi")
os.makedirs(OUT, exist_ok=True)
S = 384

# id, main text, sub text, color top, color bottom, text color
TILES = [
    ("galgalatz", "גלגלצ", "GALGALATZ", "#FFD54A", "#F2A900", "#1B1B1B"),
    ("galatz", "גלצ", "GALEI TZAHAL", "#3F5E8C", "#1F3557", "#FFFFFF"),
    ("kan_bet", "כאן ב", "RESHET BET", "#1E88C8", "#0B5E91", "#FFFFFF"),
    ("kan_gimel", "כאן גימל", "RESHET GIMEL", "#9C4DDB", "#6A1FB0", "#FFFFFF"),
    ("kan_88", "88", "KAN 88", "#3A3A3A", "#121212", "#FFFFFF"),
    ("kan_tarbut", "תרבות", "KAN TARBUT", "#38B2A3", "#1F7F73", "#FFFFFF"),
    ("kan_moreshet", "מורשת", "KAN MORESHET", "#A9846F", "#6F4E3D", "#FFFFFF"),
    ("kan_reka", "רקע", "KAN REKA", "#FF7A45", "#D9480F", "#FFFFFF"),
    ("fm103", "103", "103FM", "#E5484D", "#A8161B", "#FFFFFF"),
    ("fm102", "102", "TEL AVIV 102FM", "#FF9A2E", "#E06A00", "#FFFFFF"),
    ("eco99", "eco99", "ECO 99FM", "#43A047", "#1B6B1F", "#FFFFFF"),
    ("fm100", "100", "RADIUS 100FM", "#EC407A", "#AD1457", "#FFFFFF"),
]


def hex2rgb(h):
    h = h.lstrip("#")
    return tuple(int(h[i:i + 2], 16) for i in (0, 2, 4))


def gradient(top, bottom):
    img = Image.new("RGB", (S, S))
    t, b = hex2rgb(top), hex2rgb(bottom)
    d = ImageDraw.Draw(img)
    for y in range(S):
        k = y / (S - 1)
        d.line([(0, y), (S, y)], fill=tuple(int(t[i] + (b[i] - t[i]) * k) for i in range(3)))
    return img


def has_hebrew(s):
    return any("֐" <= c <= "׿" for c in s)


def fit_font(text, path, max_w, max_size):
    size = max_size
    while size > 20:
        f = ImageFont.truetype(path, size, layout_engine=ImageFont.Layout.RAQM)
        box = f.getbbox(text, direction="rtl" if has_hebrew(text) else "ltr")
        if box[2] - box[0] <= max_w:
            return f, box
        size -= 4
    return f, box


for sid, main, sub, top, bottom, fg in TILES:
    img = gradient(top, bottom).convert("RGBA")
    # decorative broadcast arcs in the top corner
    arcs = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    ad = ImageDraw.Draw(arcs)
    fgc = hex2rgb(fg)
    for i, r in enumerate((70, 120, 170)):
        ad.arc([S - 40 - r, 40 - r, S - 40 + r, 40 + r], 90, 180, fill=fgc + (46 - i * 10,), width=14)
    img = Image.alpha_composite(img, arcs)
    d = ImageDraw.Draw(img)
    f, box = fit_font(main, BOLD, S - 70, 170)
    direction = "rtl" if has_hebrew(main) else "ltr"
    w, h = box[2] - box[0], box[3] - box[1]
    x = (S - w) / 2 - box[0]
    y = (S - h) / 2 - box[1] - 26
    # soft shadow
    sh = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    ImageDraw.Draw(sh).text((x + 3, y + 5), main, font=f, fill=(0, 0, 0, 70), direction=direction)
    img = Image.alpha_composite(img, sh.filter(ImageFilter.GaussianBlur(4)))
    d = ImageDraw.Draw(img)
    d.text((x, y), main, font=f, fill=fgc, direction=direction)
    fs, sbox = fit_font(sub, MED, S - 80, 34)
    sw = sbox[2] - sbox[0]
    d.text(((S - sw) / 2 - sbox[0], S - 92), sub, font=fs, fill=fgc + (215,))
    img.convert("RGB").save(os.path.join(OUT, f"logo_{sid}.png"))
    print("wrote", sid)
