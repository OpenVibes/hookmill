"""What a video looks like in a list: a still worth looking at, and a short silent clip of its best moments.

The first frame of a film is usually black, so it makes a bad picture. A handful of frames from all over the film are
measured instead, and the one with the most in it wins.
"""

import subprocess
import tempfile
from pathlib import Path

from PIL import Image, ImageStat

LOOK = 2  # goes up when stills or clips are made another way; older ones are then made again
SAFE = ["-protocol_whitelist", "file"]


def ffmpeg(*args, timeout=60):
    subprocess.run(
        ["ffmpeg", "-loglevel", "error", "-nostdin", "-y", *map(str, args)],
        check=True,
        timeout=timeout,
        stderr=subprocess.DEVNULL,
    )


def frame(video, at, out, width=640):
    scale = f"scale={width}:{width}:force_original_aspect_ratio=decrease"
    ffmpeg(*SAFE, "-ss", f"{at:.2f}", "-i", video, "-frames:v", 1, "-vf", scale, out, timeout=30)
    return out.exists()


def interest(path):
    """How much there is to see in a picture. Black, white and other flat frames come out near zero."""
    with Image.open(path) as im:
        grey = im.convert("L").resize((96, 54))
        colour = ImageStat.Stat(im.convert("HSV").resize((48, 27))).mean[1]
    light, spread = ImageStat.Stat(grey).mean[0], ImageStat.Stat(grey).stddev[0]
    if light < 14 or light > 246 or spread < 7:
        return spread / 100
    return grey.entropy() * (1 + min(spread, 70) / 70) + colour / 90


def moments(duration, n):
    """`n` times spread over a film, away from its fade in and its fade out."""
    if not duration or duration < 1:
        return [0.0]
    return [duration * (0.07 + 0.86 * i / max(1, n - 1)) for i in range(n)]


def still(video, duration, out, at=None):
    """Save the best frame (or the one at `at` seconds) as WebP, and say when it is."""
    times = [at] if at is not None else moments(duration, 9)
    with tempfile.TemporaryDirectory(dir=out.parent) as tmp:
        best = None
        for i, t in enumerate(times):
            shot = Path(tmp) / f"{i}.png"
            try:
                if frame(video, t, shot):
                    best = max(best or (-1.0,), (interest(shot), t, shot))
            except subprocess.SubprocessError:
                continue
        if best is None:  # too short to look around in
            shot = Path(tmp) / "first.png"
            frame(video, 0, shot)
            best = (0.0, 0.0, shot)
        with Image.open(best[2]) as im:
            im.convert("RGB").save(out, "WEBP", quality=84)
    return round(best[1], 2)


def clip(video, duration, out):
    """A few seconds of the film without sound, small enough to play while somebody points at it."""
    duration = duration or 1
    cuts, length = (1, min(duration, 6.0)) if duration < 9 else (5, 1.2)
    starts = [0.0] if cuts == 1 else [min(t, duration - length) for t in moments(duration, cuts)]
    args = []
    for t in starts:
        args += [*SAFE, "-ss", f"{t:.2f}", "-t", f"{length:.2f}", "-i", video]
    size = "scale=480:480:force_original_aspect_ratio=decrease:force_divisible_by=2,setsar=1,fps=24,format=yuv420p"
    graph = ";".join(f"[{i}:v:0]{size},setpts=PTS-STARTPTS[v{i}]" for i in range(cuts))
    graph += ";" + "".join(f"[v{i}]" for i in range(cuts)) + f"concat=n={cuts}:v=1:a=0[v]"
    part = out.with_suffix(".part.mp4")
    try:
        ffmpeg(
            *args, "-filter_complex", graph, "-map", "[v]", "-an", "-c:v", "libx264", "-preset", "veryfast",
            "-crf", 29, "-movflags", "+faststart", part, timeout=120,
        )
        part.replace(out)
    finally:
        part.unlink(missing_ok=True)

