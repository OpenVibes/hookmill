"""Workspace documents and atomic, conflict-checked activity history."""

import os
import threading
import time
from contextlib import contextmanager
from datetime import date, datetime, timezone

from cryptography.fernet import Fernet

from .db import Conflict, Invalid, NotFound, iso, jdump, jload

TABLES = {"sources", "material", "voice", "suggestions", "drafts", "orders", "assets", "jobs", "settings"}
PROFILE = """Write in the first person. Use short, plain sentences. Show what changed and why it mattered.
Prefer a measured number to an adjective. Only use facts in the supplied material.
Use at most one emoji. Skip hashtags and launch clichés such as “excited to announce” and “game-changer”.

Example posts (style only):
I moved the export button next to the preview. One less trip through settings.
Today's fix fits in one line. Finding it took the afternoon.
"""


def now():
    return iso(time.time())


def _zone():
    # Days (Today, the calendar, streaks) follow HOOKMILL_TZ, e.g. "Asia/Kolkata"; timestamps stay UTC.
    from zoneinfo import ZoneInfo, ZoneInfoNotFoundError

    try:
        return ZoneInfo(os.getenv("HOOKMILL_TZ") or "UTC")
    except (ZoneInfoNotFoundError, ValueError):
        return timezone.utc


def today():
    return datetime.now(_zone()).date().isoformat()


def local_day(stamp):
    """The local YYYY-MM-DD of a UTC ISO timestamp ("" when there is none)."""
    if not stamp:
        return ""
    try:
        return datetime.fromisoformat(stamp.replace("Z", "+00:00")).astimezone(_zone()).date().isoformat()
    except ValueError:
        return stamp[:10]


def day_value(value):
    try:
        parsed = date.fromisoformat(value)
        if parsed.isoformat() == value:
            return value
    except (TypeError, ValueError):
        pass
    raise Invalid("Expected a date in YYYY-MM-DD format.")


def clean(obj):
    return {k: v for k, v in obj.items() if not k.startswith("_")}


def choice(value, options, field):
    if value not in options:
        raise Invalid(f"Invalid {field}.")
    return value


class Store:
    def __init__(self, db, settings, bus):
        self.db, self.config, self.bus = db, settings, bus
        self.local = threading.local()
        self.data = settings.data
        with db.tx():
            key = self.data / "volume.key"
            if not key.exists():
                with os.fdopen(os.open(key, os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o600), "wb") as f:
                    f.write(Fernet.generate_key())
            self.fernet = Fernet(key.read_bytes())
            if not self.rows("sources"):
                self.put(
                    "sources",
                    dict(
                        kind="manual",
                        name="Notebook",
                        url="",
                        key_last4="",
                        enabled=True,
                        last_sync=None,
                        last_error="",
                    ),
                )
                self.put("voice", dict(profile=PROFILE, language="English", max_emoji=1, hashtags=False))
                self.put("settings", dict(ai=settings.ai, model=settings.model))

    def _decode(self, row):
        if row:
            return dict(jload(row["data"]), id=row["id"])

    def rows(self, table):
        assert table in TABLES
        return [self._decode(r) for r in self.db.q(f"SELECT * FROM {table} ORDER BY id DESC")]

    def find(self, table, id):
        assert table in TABLES
        return self._decode(self.db.one(f"SELECT * FROM {table} WHERE id=?", (id,)))

    def get(self, table, id):
        row = self.find(table, id)
        if not row:
            raise NotFound(f"No such {table} record.")
        return row

    def put(self, table, values, id=None):
        assert table in TABLES
        old = self.get(table, id) if id is not None else None
        data = {**(old or {}), **values}
        data.pop("id", None)
        if old:
            self.db.x(f"UPDATE {table} SET data=? WHERE id=?", (jdump(data), id))
        else:
            id = self.db.x(f"INSERT INTO {table}(data) VALUES(?)", (jdump(data),)).lastrowid
        data["id"] = id
        if getattr(self.local, "changes", None) is not None:
            changes = self.local.changes
            before = changes.get((table, id), (old, None))[0]
            changes[table, id] = (before, data)
        return data

    @contextmanager
    def change(self, actor, action):
        if getattr(self.local, "changes", None) is not None:
            yield
            return
        events = []
        with self.db.tx():
            self.local.changes = {}
            self.local.events = events
            try:
                yield
                changes = [[t, i, a, b] for (t, i), (a, b) in self.local.changes.items() if a != b]
                if changes:
                    target = f"{changes[0][0]} #{changes[0][1]}"
                    self.db.x(
                        "INSERT INTO activity(at,who,via,action,target,changes) VALUES(?,?,?,?,?,?)",
                        (now(), actor.who, actor.via, action, target, jdump(changes)),
                    )
            finally:
                self.local.changes = None
                self.local.events = None
        for event in events:
            self.bus.publish(event)

    def event(self, t, id):
        e = dict(type=t, id=id)
        if getattr(self.local, "events", None) is None:
            self.bus.publish(e)
        else:
            self.local.events.append(e)

    def activity(self):
        rows = self.db.q("SELECT id,at,who,via,action,target,undone FROM activity ORDER BY id DESC LIMIT 300")
        for r in rows:
            r.update(undone=bool(r["undone"]), can_undo=not r["undone"])
        return rows

    def undo(self, id):
        with self.db.tx():
            r = self.db.one("SELECT * FROM activity WHERE id=?", (id,))
            if not r:
                raise NotFound("Unknown activity.")
            if r["undone"]:
                raise Conflict("Already undone.")
            changes = jload(r["changes"])
            touched = {(t, i) for t, i, *_ in changes}
            for table, rid, old, new in reversed(changes):
                if self.find(table, rid) != new:
                    raise Conflict("A later change must be undone first.")
                if old is None:
                    self.check_references(table, rid, touched)
                    self.db.x(f"DELETE FROM {table} WHERE id=?", (rid,))
                else:
                    self.db.x(
                        f"UPDATE {table} SET data=? WHERE id=?",
                        (jdump({k: v for k, v in old.items() if k != "id"}), rid),
                    )
            self.db.x("UPDATE activity SET undone=1 WHERE id=?", (id,))
        self.event("activity.undo", id)

    def check_references(self, table, id, touched):
        refs = {
            "material": [
                ("orders", "material_ids"),
                ("drafts", "material_ids"),
                ("suggestions", "material_ids"),
            ],
            "assets": [("drafts", "asset_ids"), ("orders", "outputs"), ("material", "asset_ids")],
            "sources": [("material", "source_id")],
            "orders": [("drafts", "order_id"), ("assets", "order_id")],
            "drafts": [("orders", "draft_id")],
            "suggestions": [("drafts", "suggestion_id")],
        }
        for parent, field in refs.get(table, []):
            for row in self.rows(parent):
                value = row.get(field)
                if (parent, row["id"]) not in touched and (
                    id in value if isinstance(value, list) else value == id
                ):
                    raise Conflict("Another record still uses this item.")

    def ids(self, table, values):
        if (
            not isinstance(values, list)
            or any(type(i) is not int for i in values)
            or len(values) != len(set(values))
        ):
            raise Invalid("Expected a list of distinct IDs.")
        for id in values:
            self.get(table, id)
        return values
