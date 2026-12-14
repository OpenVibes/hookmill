"""Validate and content-address uploads before publishing their database records."""

import hashlib
import json
import os
import subprocess
import tempfile
import zipfile
from pathlib import Path

from PIL import Image, ImageOps

from .db import Invalid, TooLarge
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
            frame = poster.with_suffix(".frame.png")
            subprocess.run(
                [
                    "ffmpeg",
                    "-loglevel",
                    "error",
                    "-nostdin",
                    "-y",
                    "-protocol_whitelist",
                    "file",
                    "-i",
                    str(path),
                    "-frames:v",
                    "1",
                    "-vf",
                    "scale=480:480:force_original_aspect_ratio=decrease",
                    str(frame),
                ],
                check=True,
                timeout=30,
                stderr=subprocess.DEVNULL,
            )
            # ffmpeg writes a PNG frame and Pillow makes the WebP, so builds without libwebp work too.
            with Image.open(frame) as im:
                im.convert("RGB").save(poster, "WEBP")
            frame.unlink(missing_ok=True)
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
                row = store.put("assets", dict(thumb=f"/api/v1/assets/{row['id']}/thumb"), row["id"])
            if lease_check:
                store.put("orders", dict(outputs=order["outputs"] + [row["id"]]), order_id)
                store.event("order.output", order_id)
            store.event("asset.created", row["id"])
        return store.public("assets", row)
