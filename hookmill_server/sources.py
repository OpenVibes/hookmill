"""Import optional Daytrail digests over HTTP, with same-origin authenticated thumbnails."""

import hashlib
import io
import json
import tempfile
import threading
from datetime import date, timedelta
from pathlib import Path
from urllib.parse import urljoin, urlsplit

import httpx
from PIL import Image, ImageOps

from .content import unwrap
from .db import Invalid, Unavailable
from .store import clean, day_value, now, today


def thumbnail(data):
    with Image.open(io.BytesIO(data)) as im:
        im.thumbnail((640, 640))
        out = io.BytesIO()
        ImageOps.exif_transpose(im).convert("RGB").save(out, "WEBP", quality=82)
        return out.getvalue()


class Sources:
    def __init__(self, store):
        self.s = store
        self.transport = None
        self.lock = threading.Lock()

    def save(self, actor, values, id=None):
        values = dict(values)
        with self.s.change(actor, "source.edit" if id else "source.add"):
            old = self.s.get("sources", id) if id else {}
            if old.get("kind") == "manual":
                raise Invalid("The notebook is built in.")
            url = values.get("url", old.get("url", "")).strip().rstrip("/")
            parsed = urlsplit(url)
            if (
                parsed.scheme not in ("http", "https")
                or not parsed.hostname
                or parsed.username
                or parsed.password
                or parsed.query
                or parsed.fragment
            ):
                raise Invalid("Enter a server URL.")
            key = values.pop("key", None)
            if key is None and (not old or url != old["url"]):
                raise Invalid("Supply the key for this server URL.")
            if key is not None:
                if not key.startswith("dtk_") or len(key) <= 8:
                    raise Invalid("Enter a read-only dtk_ key.")
                values.update(_key=self.s.fernet.encrypt(key.encode()).decode(), key_last4=key[-4:])
            base = dict(kind="daytrail", last_sync=None, last_error="", enabled=True) if not old else {}
            if old and url != old["url"]:
                values.update(last_sync=None, last_error="")
            row = self.s.put("sources", {**base, **values, "url": url}, id)
            self.s.event("source.changed", row["id"])
            return clean(row)

    def _thumb(self, client, base, url):
        target = urljoin(base + "/", url)
        if urlsplit(target)[:2] != urlsplit(base)[:2]:
            return None
        try:
            with client.stream("GET", target) as r:
                r.raise_for_status()
                data = bytearray()
                for b in r.iter_bytes(65536):
                    data.extend(b)
                    if len(data) > 8 << 20:
                        return None
            img = thumbnail(data)
            name = hashlib.sha256(img).hexdigest() + ".webp"
            path = self.s.data / "thumbs" / name
            path.parent.mkdir(exist_ok=True)
            if not path.exists():
                with tempfile.NamedTemporaryFile(dir=path.parent, delete=False) as tmp:
                    tmp.write(img)
                Path(tmp.name).replace(path)
            return name
        except (httpx.HTTPError, OSError, ValueError, Image.DecompressionBombError):
            return None

    def sync(self, actor, id, test=False, start=None):
        with self.lock:
            src = self.s.get("sources", id)
            if src["kind"] != "daytrail":
                raise Invalid("Select a Daytrail source.")
            end = today()
            first = (
                start
                or (src["last_sync"] or "")[:10]
                or (date.fromisoformat(end) - timedelta(days=13)).isoformat()
            )
            try:
                with httpx.Client(
                    transport=self.transport,
                    timeout=20,
                    headers={"Authorization": "Bearer " + self.s.fernet.decrypt(src["_key"]).decode()},
                ) as client:
                    r = client.get(
                        src["url"] + "/api/v1/digest", params={"from": end if test else first, "to": end}
                    )
                    r.raise_for_status()
                    digest = r.json()
                    days = digest.get("days", []) if isinstance(digest, dict) else None
                    if not isinstance(days, list):
                        raise ValueError()
                    if test:
                        return dict(ok=True, days=len(days))
                    incoming = []
                    for d in days:
                        if isinstance(d, dict) and d.get("day"):
                            for item in items(d):
                                url = item.pop("_thumb_url", None)
                                if url:
                                    item["_thumb_file"] = self._thumb(client, src["url"], url)
                                incoming.append(item)
            except (httpx.HTTPError, ValueError, Invalid) as e:
                msg = "Daytrail digest unavailable or invalid."
                if isinstance(e, httpx.HTTPStatusError):
                    msg = f"Daytrail returned HTTP {e.response.status_code}."
                with self.s.change(actor, "source.error"):
                    self.s.put("sources", dict(last_error=msg), id)
                    self.s.event("source.changed", id)
                raise Unavailable(msg) from e
            with self.s.change(actor, "source.sync"):
                if self.s.get("sources", id) != src:
                    raise Invalid("Source changed during sync. Try again.")
                for item in incoming:
                    old = self.s.db.val(
                        "SELECT id FROM material WHERE json_extract(data,'$.source_id')=? AND json_extract(data,'$.ref')=?",
                        (id, item["ref"]),
                    )
                    defaults = {} if old else dict(used_count=0, asset_ids=[], thumb=None)
                    if not item.get("_thumb_file"):
                        item.pop("_thumb_file", None)
                    row = self.s.put("material", dict(item, source_id=id, **defaults), old)
                    if row.get("_thumb_file"):
                        self.s.put("material", dict(thumb=f"/api/v1/material/{row['id']}/thumb"), row["id"])
                out = self.s.put("sources", dict(last_sync=now(), last_error=""), id)
                self.s.event("source.changed", id)
                if incoming:
                    self.s.event("material.changed", row["id"])
            return dict(source=clean(out), count=len(incoming))


def items(d):
    day = day_value(d["day"])

    def strings(v):
        return [str(x) for x in v] if isinstance(v, list) else []

    stats = d.get("stats") or {}
    story = "\n".join(
        filter(
            None,
            [
                str(d.get("story") or ""),
                *strings(d.get("highlights")),
                json.dumps(stats, ensure_ascii=False) if stats else "",
            ],
        )
    )
    yield dict(
        day=day,
        kind="day",
        title=d.get("headline") or day,
        text=story,
        meta=dict(stats=stats),
        ref="day:" + day,
        project="",
    )
    groups = [
        ("projects", "project", "name", "summary"),
        ("artefacts", "artifact", "name", "description"),
        ("commits", "commit", "subject", "subject"),
        ("sessions", "session", "title", "title"),
        ("entries", "note", "title", "details"),
    ]
    for group, kind, title_key, text_key in groups:
        occurrences = {}
        for entry in d.get(group) or []:
            if not isinstance(entry, dict):
                continue
            # A session's title is its first prompt, which can be all text an editor or browser added.
            title = unwrap(str(entry.get(title_key) or "")) or kind.capitalize()
            project = str(entry.get("project") or (title if kind == "project" else ""))
            meta = dict(entry.get("meta") or {}) if isinstance(entry.get("meta"), dict) else {}
            for key in (
                "kind",
                "subkind",
                "project",
                "made_by",
                "version",
                "duration",
                "width",
                "height",
                "commits",
                "artefacts",
                "at",
                "agent",
                "author_kind",
                "by",
            ):
                if key in entry:
                    meta[key] = entry[key]
            identity = str(entry.get("id") or "")
            if not identity:
                base = json.dumps([day, project, title, entry.get("at")], ensure_ascii=False)
                occurrences[base] = occurrences.get(base, 0) + 1
                identity = hashlib.sha256(f"{base}/{occurrences[base]}".encode()).hexdigest()
            yield dict(
                day=day,
                kind=kind,
                title=title,
                text=unwrap(str(entry.get(text_key) or "")) or title,
                project=project,
                meta=meta,
                ref=kind + ":" + identity,
                _thumb_url=entry.get("thumb_url") if kind == "artifact" else None,
            )
