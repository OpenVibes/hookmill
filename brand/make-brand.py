#!/usr/bin/env python3
"""Draw the Hookmill mark and platform icons from the same outline."""

from pathlib import Path

from PIL import Image, ImageDraw

ROOT = Path(__file__).resolve().parent
# Speech tail on the upper shank; a single uninterrupted bend leads to the barb.
segments = [
    ("M", 39, 17),
    ("L", 77, 17),
    ("Q", 81, 17, 81, 21),
    ("L", 81, 35),
    ("Q", 81, 39, 77, 39),
    ("L", 69, 39),
    ("L", 69, 63),
    ("C", 69, 91, 24, 94, 24, 65),
    ("L", 24, 47),
    ("L", 44, 61),
    ("L", 35, 62),
    ("L", 35, 65),
    ("C", 35, 79, 57, 79, 57, 63),
    ("L", 57, 36),
    ("L", 46, 45),
    ("L", 46, 36),
    ("L", 39, 36),
    ("Q", 35, 36, 35, 32),
    ("L", 35, 21),
    ("Q", 35, 17, 39, 17),
]
path = " ".join(s[0] + " " + " ".join(str(x) for x in s[1:]) for s in segments) + " Z"
svg = f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 100 100"><rect width="100" height="100" rx="22" fill="#161617"/><path d="{path}" fill="#EDE35B"/></svg>'
(ROOT / "icon.svg").write_text(svg)
(ROOT / "android").mkdir(exist_ok=True)
(ROOT / "android/ic_launcher_foreground.xml").write_text(
    f'<vector xmlns:android="http://schemas.android.com/apk/res/android" android:width="108dp" android:height="108dp" android:viewportWidth="108" android:viewportHeight="108"><group android:scaleX=".76" android:scaleY=".76" android:translateX="16" android:translateY="16"><path android:fillColor="#EDE35B" android:pathData="{path}"/></group></vector>'
)
points = []
for cmd, *coords in segments:
    pairs = list(zip(coords[::2], coords[1::2]))
    if cmd in ("M", "L"):
        points += pairs
        continue
    controls = [points[-1], *pairs]
    for i in range(1, 33):
        t = i / 32
        layer = controls
        while len(layer) > 1:
            layer = [tuple((1 - t) * a + t * b for a, b in zip(v, w)) for v, w in zip(layer, layer[1:])]
        points += layer
im = Image.new("RGBA", (2048, 2048))
draw = ImageDraw.Draw(im)
draw.rounded_rectangle((0, 0, 2047, 2047), 450, fill="#161617")
draw.polygon([(round(x * 20.48), round(y * 20.48)) for x, y in points], fill="#EDE35B")
for name, size in [
    ("icon-1024.png", 1024),
    ("icon-256.png", 256),
    ("apple-touch-icon.png", 180),
    ("favicon.png", 32),
    ("favicon-16.png", 16),
]:
    small = im.resize((size, size), Image.Resampling.LANCZOS)
    small.save(ROOT / name)
    if size < 1024:
        for site in ["app", "landing"]:
            dest = ROOT.parent / "hookmill_server/web" / site
            small.save(dest / name)
            (dest / "icon.svg").write_text(svg)
