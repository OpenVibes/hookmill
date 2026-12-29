"""Icons, pictures and short films of made-up apps, for the demo."""

import math
import subprocess
from pathlib import Path

from PIL import Image, ImageDraw, ImageFont

W, H, S = 960, 540, 3  # drawn three times as large, for clean edges

# name: ground, ink, accent, and the words of its film
APPS = {
    "Fold Atlas": ("#0F5C5A", "#F3EDDC", "#F2B441", ["A walk that fits|in your pocket.", "Draw the route.", "Print. Fold. Go."]),
    "Paper Signal": ("#E4573D", "#FFF3E4", "#2B1A1F", ["Ninety pings.|One page.", "Read it at five.", "Then close it."]),
    "Windowbox": ("#C9DDB4", "#1F3B2C", "#E77C5B", ["Your sill|has a memory.", "Basil: water today.", "It grew 4 cm."]),
    "Tidebook": ("#17407A", "#EAF3FF", "#FF8A6B", ["When is|low tide?", "Today, 14:10.", "Pack the bucket."]),
    "Kettle": ("#F4C6CF", "#5A1230", "#D63A5E", ["Tea has|a clock.", "Three minutes.", "Not four."]),
    "Nightjar": ("#241C3B", "#F2E9FF", "#F6D25E", ["Who sang|at 3 a.m.?", "Listen again.", "A nightjar."]),
}


def font(size):
    return ImageFont.load_default(size=size)


def mark(name, size):
    """The app's icon as a square picture without a frame."""
    ground, ink, accent, _ = APPS[name]
    n = size * 2
    im = Image.new("RGB", (n, n), ground)
    d = ImageDraw.Draw(im)
    p = lambda *xy: [(x * n / 100, y * n / 100) for x, y in zip(xy[::2], xy[1::2])]
    box = lambda x0, y0, x1, y1: [c * n / 100 for c in (x0, y0, x1, y1)]
    line = lambda pts, w, fill: d.line(pts, fill=fill, width=int(w * n / 100), joint="curve")
    if name == "Fold Atlas":
        d.polygon(p(18, 30, 39, 22, 39, 72, 18, 80), fill=ink)
        d.polygon(p(39, 22, 61, 30, 61, 80, 39, 72), fill="#D8CFB6")
        d.polygon(p(61, 30, 82, 22, 82, 72, 61, 80), fill=ink)
        line(p(25, 66, 39, 52, 52, 58, 61, 44, 74, 36), 5, accent)
        d.ellipse(box(69, 30, 80, 41), fill=ground)
    elif name == "Paper Signal":
        d.rounded_rectangle(box(20, 44, 66, 82), n * 0.04, fill=ink)
        for y, x in ((55, 58), (63, 58), (71, 46)):
            line(p(28, y, x, y), 3.4, ground)
        for r in (14, 27, 40):
            d.arc(box(62 - r, 40 - r, 62 + r, 40 + r), 270, 360, fill=accent, width=int(n * 0.07))
    elif name == "Windowbox":
        d.rounded_rectangle(box(20, 16, 80, 70), n * 0.05, fill=ink)
        for x in (25, 52):
            d.rectangle(box(x, 21, x + 23, 65), fill="#EAF6DF")
        d.rounded_rectangle(box(14, 68, 86, 86), n * 0.04, fill=accent)
        for x, top in ((34, 44), (50, 32), (66, 47)):
            line(p(x, 70, x, top), 4, "#3F8A55")
            d.ellipse(box(x - 12, top - 2, x, top + 9), fill="#3F8A55")
            d.ellipse(box(x, top - 9, x + 13, top + 3), fill="#57A86C")
    elif name == "Tidebook":
        d.ellipse(box(56, 17, 80, 41), fill=accent)
        for j, (y, c) in enumerate(((50, ink), (64, "#8FB9EC"), (78, "#4C82C8"))):
            wave = [(x, y + 5 * math.sin((x + 17 * j) / 100 * 4 * math.pi)) for x in range(0, 101, 2)]
            d.polygon([(x * n / 100, yy * n / 100) for x, yy in [*wave, (100, 100), (0, 100)]], fill=c)
    elif name == "Kettle":
        d.arc(box(30, 14, 70, 56), 180, 360, fill=ink, width=int(n * 0.06))
        d.polygon(p(64, 54, 86, 38, 89, 45, 72, 70), fill=accent)
        d.pieslice(box(22, 34, 78, 112), 180, 360, fill=accent)
        d.rounded_rectangle(box(22, 70, 78, 82), n * 0.03, fill=accent)
        d.ellipse(box(45, 28, 55, 38), fill=ink)
        d.ellipse(box(38, 50, 62, 74), fill="#FFF1F3")
        line(p(50, 54, 50, 62, 56, 65), 3, ink)
    else:
        d.ellipse(box(24, 18, 78, 72), fill=accent)
        d.ellipse(box(38, 12, 86, 60), fill=ground)
        d.polygon(p(16, 62, 58, 58, 84, 74, 60, 74, 46, 84, 38, 74), fill=ink)
        d.ellipse(box(56, 54, 72, 70), fill=ink)
        d.ellipse(box(63, 59, 67, 63), fill=ground)
    return im.resize((size, size), Image.LANCZOS)


def tile(name, size=256):
    im = mark(name, size).convert("RGBA")
    mask = Image.new("L", (size * 4, size * 4))
    ImageDraw.Draw(mask).rounded_rectangle((0, 0, size * 4 - 1, size * 4 - 1), size * 0.9, fill=255)
    im.putalpha(mask.resize((size, size), Image.LANCZOS))
    return im


def slide(name, i):
    """One scene: the first ones are words beside a phone that shows the app, the last one is its name."""
    ground, ink, accent, words = APPS[name]
    im = Image.new("RGB", (W * S // 2, H * S // 2), ground)
    k = S / 2
    d = ImageDraw.Draw(im)
    xy = lambda *v: [round(c * k) for c in v]
    if i == len(words):
        icon = tile(name, int(170 * k))
        im.paste(icon, xy(395, 110), icon)
        d.text(xy(480, 350), name, font=font(int(66 * k)), fill=ink, anchor="mm")
        d.text(xy(480, 415), "made-up app, real film", font=font(int(22 * k)), fill=ink, anchor="mm")
        return im
    for j, text in enumerate(words[i].split("|")):
        d.text(xy(64, 170 + 74 * j), text, font=font(int(62 * k)), fill=ink if j == 0 else accent if name != "Paper Signal" else ink)
    x, y = 648, 48 - 14 * i
    d.rounded_rectangle(xy(x, y, x + 236, y + 470), 34 * k, fill=accent)
    d.rounded_rectangle(xy(x + 9, y + 9, x + 227, y + 461), 27 * k, fill=ink)
    pic = mark(name, int(200 * k))
    im.paste(pic, xy(x + 18, y + 18))
    for r in range(4):
        top = y + 236 + 50 * r
        on = r == i
        d.rounded_rectangle(xy(x + 20, top, x + 216, top + 40), 9 * k, fill=accent if on else ground)
        d.rounded_rectangle(xy(x + 32, top + 15, x + 32 + (120, 86, 140, 64)[(r + i) % 4], top + 25), 5 * k, fill=ink)
    return im


def film(name, out):
    """Ten seconds that start black, as films do."""
    folder = Path(out).parent
    shots = [folder / f"{Path(out).stem}-{i}.png" for i in range(4)]
    for i, shot in enumerate(shots):
        slide(name, i).resize((W, H), Image.LANCZOS).save(shot, compress_level=1)
    args, graph = [], []
    for shot in shots:
        args += ["-i", str(shot)]
    for i in range(4):
        graph.append(f"[{i}:v]loop=loop=58:size=1,setpts=N/(20*TB),fps=20[s{i}]")
    last = "[s0]"
    for i in range(1, 4):
        graph.append(f"{last}[s{i}]xfade=transition=slideleft:duration=0.45:offset={2.5 * i:.2f}[x{i}]")
        last = f"[x{i}]"
    graph.append(f"{last}fade=in:0:12,format=yuv420p[v]")
    # Each picture is read once and then repeated, not read again for every frame.
    cmd = ["ffmpeg", "-loglevel", "error", "-nostdin", "-y", *args, "-filter_complex", ";".join(graph), "-map", "[v]"]
    try:
        subprocess.run([*cmd, "-c:v", "libx264", "-preset", "veryfast", "-crf", "22", str(out)], check=True, timeout=60)
    finally:
        for shot in shots:
            shot.unlink(missing_ok=True)
