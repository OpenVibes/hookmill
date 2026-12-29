"""Validate and content-address uploads before publishing their database records."""

import hashlib
import io
import json
import os
import subprocess
import tempfile
import zipfile
from pathlib import Path

from PIL import Image, ImageOps

from . import looks
from .db import Conflict, Invalid, TooLarge
from .store import now

IMAGE = {
    ".jpg": ("JPEG", "image/jpeg"),
    ".jpeg": ("JPEG", "image/jpeg"),
    ".png": ("PNG", "image/png"),
    ".webp": ("WEBP", "image/webp"),
    ".gif": ("GIF", "image/gif"),
}
AV = {
    ".mp4": "video/mp4",
    ".mov": "video/quicktime",
    ".webm": "video/webm",
    ".mp3": "audio/mpeg",
    ".wav": "audio/wav",
    ".m4a": "audio/mp4",
    ".ogg": "audio/ogg",
}
TEXT = {
    ".txt": "text/plain",
    ".md": "text/markdown",
    ".json": "application/json",
    ".csv": "text/csv",
    ".srt": "text/plain",
}
FILES = {".pdf": "application/pdf", ".zip": "application/zip"}


def filename(name):
    if (
        not name
        or name in (".", "..")
        or len(name) > 240
        or any(c in name for c in "/\\:")
        or any(ord(c) < 32 for c in name)
    ):
        raise Invalid("Use a plain filename.")
    if Path(name).suffix.lower() not in IMAGE | AV | TEXT | FILES:
        raise Invalid("Unsupported file type.")
    return name


def inspect(path, ext, poster):
    w = h = duration = None
    if ext in IMAGE:
        fmt, mime = IMAGE[ext]
        with Image.open(path) as im:
            if im.format != fmt:
                raise Invalid("The image does not match its extension.")
            im.verify()
        with Image.open(path) as im:
            w, h = im.size
            im.thumbnail((640, 640))
            ImageOps.exif_transpose(im).convert("RGB").save(poster, "WEBP")
        return "image", mime, w, h, None
    if ext in AV:
        mime = AV[ext]
        info = json.loads(
            subprocess.check_output(
                [
                    "ffprobe",
                    "-v",
                    "error",
                    "-protocol_whitelist",
                    "file",
                    "-format_whitelist",
                    "mov,matroska,webm,mp3,wav,ogg",
                    "-of",
                    "json",
                    "-show_streams",
                    "-show_format",
                    str(path),
                ],
                stderr=subprocess.DEVNULL,
                timeout=20,
            )
        )
        kind = mime.split("/")[0]
        stream = next((s for s in info["streams"] if s["codec_type"] == kind), None)
        formats = set(info["format"]["format_name"].split(","))
        required = {".mp4": "mov", ".m4a": "mov", ".mov": "mov", ".webm": "webm"}.get(ext, ext[1:])
        if not stream or required not in formats:
            raise Invalid("The media type does not match its extension.")
        duration = float(info["format"].get("duration") or 0)
        if kind == "video":
            w, h = stream["width"], stream["height"]
            looks.still(path, duration, poster)
        return kind, mime, w, h, duration
    if ext in TEXT:
        with path.open(encoding="utf-8") as f:
            while chunk := f.read(65536):
                if "\x00" in chunk:
                    raise Invalid("Expected a UTF-8 text file.")
        return "text", TEXT[ext], None, None, None
    with path.open("rb") as f:
        valid = f.read(5) == b"%PDF-" if ext == ".pdf" else zipfile.is_zipfile(path)
    if not valid:
        raise Invalid("Invalid file contents.")
    return "file", FILES[ext], None, None, None


def upload(store, actor, name, file, source="upload", order_id=None, lease_check=None):
    name = filename(name)
    limit = store.config.max_upload_mb * 1024 * 1024
    base = store.data / "assets"
    base.mkdir(exist_ok=True)
    with tempfile.TemporaryDirectory(dir=base) as tmp:
        path = Path(tmp) / "input"
        poster = Path(tmp) / "poster.webp"
        digest = hashlib.sha256()
        size = 0
        with path.open("wb") as out:
            while chunk := file.read(1024 * 1024):
                size += len(chunk)
                if size > limit:
                    raise TooLarge("File exceeds the upload limit.")
                digest.update(chunk)
                out.write(chunk)
        if not size:
            raise Invalid("Empty file.")
        try:
            kind, mime, w, h, duration = inspect(path, Path(name).suffix.lower(), poster)
        except (OSError, ValueError, KeyError, subprocess.SubprocessError, Image.DecompressionBombError) as e:
            raise Invalid("Could not read this file as the specified type.") from e
        sha = digest.hexdigest()
        with store.change(actor, "asset.upload"):
            if lease_check:
                order = lease_check()
                for id in order["outputs"]:
                    asset = store.get("assets", id)
                    if asset["sha256"] == sha and asset["name"] == name:
                        return store.public("assets", asset)
            os.replace(path, base / sha)
            if poster.exists():
                os.replace(poster, base / (sha + ".webp"))
            row = store.put(
                "assets",
                dict(
                    kind=kind,
                    name=name,
                    mime=mime,
                    size=size,
                    width=w,
                    height=h,
                    duration=duration,
                    sha256=sha,
                    _path=sha,
                    thumb=None,
                    source=source,
                    order_id=order_id,
                    created_at=now(),
                ),
            )
            if kind in ("image", "video"):
                seen = dict(thumb=f"/api/v1/assets/{row['id']}/thumb")
                if kind == "video":  # its clip is made in the background: see `refresh`
                    seen.update(_look=looks.LOOK, _clip=(base / clip_name(sha)).exists())
                row = store.put("assets", seen, row["id"])
            if lease_check:
                store.put("orders", dict(outputs=order["outputs"] + [row["id"]]), order_id)
                store.event("order.output", order_id)
            store.event("asset.created", row["id"])
        return store.public("assets", row)


def clip_name(sha):
    return sha + ".clip.mp4"


def refresh(store, limit=None):
    """Give videos what they lack: a good still if theirs is from an older version, and a clip. Returns how many."""
    done = 0
    base = store.data / "assets"
    for row in store.rows("assets"):
        old, bare = row.get("_look", 0) < looks.LOOK, not row.get("_clip")
        if row["kind"] != "video" or row.get("_blind") == looks.LOOK or not (old or bare):
            continue
        path, seen = base / row["_path"], dict(_look=looks.LOOK)
        try:
            if old:
                looks.still(path, row["duration"], base / (row["_path"] + ".webp"))
            if not (base / clip_name(row["_path"])).exists():
                looks.clip(path, row["duration"], base / clip_name(row["_path"]))
            seen["_clip"] = True
        except (OSError, ValueError, subprocess.SubprocessError):
            seen["_blind"] = looks.LOOK  # don't try the same file again and again
        store.put("assets", seen, row["id"], touch=False)
        store.event("asset.changed", row["id"])
        done += 1
        if limit and done >= limit:
            break
    return done


def set_still(store, actor, id, at):
    """Use the frame at `at` seconds as a video's picture."""
    row = store.get("assets", id)
    if row["kind"] != "video":
        raise Conflict("Only a video has frames to choose from.")
    if not 0 <= at <= (row["duration"] or 0):
        raise Invalid("Choose a moment inside the video.")
    base = store.data / "assets"
    try:
        looks.still(base / row["_path"], row["duration"], base / (row["_path"] + ".webp"), at)
    except (OSError, ValueError, subprocess.SubprocessError) as e:
        raise Invalid("Could not read that frame.") from e
    row = store.put("assets", dict(_look=looks.LOOK), id)
    store.event("asset.changed", id)
    return store.public("assets", row)


def icon(store, actor, name, file):
    """An app's icon, cut square and brought to one size, kept as an asset that Media leaves out."""
    try:
        with Image.open(file) as im:
            if im.format not in ("PNG", "JPEG", "WEBP"):
                raise Invalid("Use a PNG, JPEG or WebP picture.")
            if im.width * im.height > 40_000_000:
                raise TooLarge("That picture is too large for an icon.")
            square = ImageOps.fit(ImageOps.exif_transpose(im).convert("RGBA"), (256, 256))
    except (OSError, ValueError, Image.DecompressionBombError) as e:
        raise Invalid("Could not read this picture.") from e
    out = io.BytesIO()
    square.save(out, "PNG")
    out.seek(0)
    plain = "".join(c if c.isalnum() else "-" for c in name.lower()).strip("-")[:60] or "app"
    return upload(store, actor, plain + "-icon.png", out, "icon")
