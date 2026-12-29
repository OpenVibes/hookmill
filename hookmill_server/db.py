"""SQLite storage, transactions and workspace errors."""

from __future__ import annotations

import json
import sqlite3
import threading
from contextlib import contextmanager
from dataclasses import dataclass
from datetime import datetime, timezone
from pathlib import Path
from typing import Any, Iterator

from .notify import init_outbox

SCHEMA_VERSION = 1

SCHEMA = """
CREATE TABLE IF NOT EXISTS schema_version(version INTEGER NOT NULL);
CREATE TABLE IF NOT EXISTS meta(key TEXT PRIMARY KEY, value TEXT);

CREATE TABLE IF NOT EXISTS users(
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  email TEXT UNIQUE NOT NULL,
  name TEXT NOT NULL DEFAULT '',
  password TEXT,
  role TEXT NOT NULL DEFAULT 'member',            -- owner | member
  created_at REAL NOT NULL
);

CREATE TABLE IF NOT EXISTS tokens(
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  user_id INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  kind TEXT NOT NULL,                             -- session | key
  name TEXT NOT NULL DEFAULT '',
  prefix TEXT NOT NULL,
  hash TEXT UNIQUE NOT NULL,
  scope TEXT NOT NULL DEFAULT 'full',             -- full | read
  created_at REAL NOT NULL, last_used_at REAL, expires_at REAL
);

CREATE TABLE IF NOT EXISTS activity(
 id INTEGER PRIMARY KEY AUTOINCREMENT, at TEXT NOT NULL, who TEXT NOT NULL, via TEXT NOT NULL,
 action TEXT NOT NULL, target TEXT NOT NULL, changes TEXT NOT NULL, undone INTEGER NOT NULL DEFAULT 0
);
CREATE TABLE IF NOT EXISTS runners(name TEXT PRIMARY KEY,agents TEXT,last_seen REAL);
CREATE TABLE IF NOT EXISTS uploads(token TEXT PRIMARY KEY,owner INTEGER,name TEXT,order_id INTEGER,
 lease TEXT,expires REAL,asset_id INTEGER);
"""
# Keep nested JSON values intact on round trips. Expression indexes also cover sync and claim.
TABLES = ("sources", "material", "voice", "suggestions", "drafts", "orders", "assets", "jobs", "settings", "apps")
for table in TABLES:
    SCHEMA += f"CREATE TABLE IF NOT EXISTS {table}(id INTEGER PRIMARY KEY AUTOINCREMENT, data TEXT NOT NULL CHECK(json_valid(data)));"
SCHEMA += """
CREATE UNIQUE INDEX IF NOT EXISTS source_ref ON material(json_extract(data,'$.source_id'),json_extract(data,'$.ref'));
CREATE INDEX IF NOT EXISTS material_day ON material(json_extract(data,'$.day'));
CREATE INDEX IF NOT EXISTS order_status ON orders(json_extract(data,'$.status'));
"""
# Columns that came after 0.1.0. All of them may be empty, so an older version can still open the database.
ADDED = {table: ("made_at REAL", "changed_at REAL") for table in TABLES} | {
    "activity": ("kind TEXT", "object TEXT", "title TEXT", "summary TEXT", "quiet INTEGER")
}


class MillError(Exception):
    status = 400

    def __init__(self, detail: str):
        super().__init__(detail)
        self.detail = detail


class Invalid(MillError):
    status = 400


class Unauthorized(MillError):
    status = 401


class Forbidden(MillError):
    status = 403


class NotFound(MillError):
    status = 404


class Conflict(MillError):
    status = 409


class TooLarge(MillError):
    status = 413


class TooMany(MillError):
    status = 429


class Unavailable(MillError):
    status = 503


@dataclass(frozen=True)
class Actor:
    """Who made a change: a person's name or an API key's name, and how (web, api, mcp, hookmill)."""

    who: str
    via: str


SYSTEM = Actor("Hookmill", "hookmill")


def iso(ts: float | None) -> str | None:
    if ts is None:
        return None
    return datetime.fromtimestamp(ts, timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")


def jload(v: Any, default: Any = None) -> Any:
    if v is None or v == "":
        return default
    try:
        return json.loads(v)
    except (TypeError, ValueError):
        return default


def jdump(v: Any) -> str:
    return json.dumps(v, ensure_ascii=False, separators=(",", ":"))


class DB:
    def __init__(self, path: Path | str):
        self.path = str(path)
        self._local = threading.local()
        c = sqlite3.connect(self.path, timeout=30)
        c.execute("PRAGMA journal_mode=WAL")
        c.executescript(SCHEMA)
        for table, columns in ADDED.items():
            have = {r[1] for r in c.execute(f"PRAGMA table_info({table})")}
            for column in columns:
                if column.split()[0] not in have:
                    c.execute(f"ALTER TABLE {table} ADD COLUMN {column}")
        init_outbox(c)
        if c.execute("SELECT version FROM schema_version").fetchone() is None:
            c.execute("INSERT INTO schema_version(version) VALUES(?)", (SCHEMA_VERSION,))
        c.commit()
        c.close()

    def conn(self) -> sqlite3.Connection:
        c = getattr(self._local, "c", None)
        if c is None:
            c = sqlite3.connect(self.path, timeout=30, isolation_level=None, check_same_thread=False)
            c.row_factory = sqlite3.Row
            c.execute("PRAGMA foreign_keys=ON")
            c.execute("PRAGMA synchronous=NORMAL")
            c.execute("PRAGMA busy_timeout=30000")
            self._local.c = c
        return c

    def q(self, sql: str, args: tuple | list | dict = ()) -> list[dict[str, Any]]:
        return [dict(r) for r in self.conn().execute(sql, args).fetchall()]

    def one(self, sql: str, args: tuple | list | dict = ()) -> dict[str, Any] | None:
        r = self.conn().execute(sql, args).fetchone()
        return dict(r) if r else None

    def val(self, sql: str, args: tuple | list | dict = (), default: Any = None) -> Any:
        r = self.conn().execute(sql, args).fetchone()
        return r[0] if r and r[0] is not None else default

    def x(self, sql: str, args: tuple | list | dict = ()) -> sqlite3.Cursor:
        return self.conn().execute(sql, args)

    @contextmanager
    def tx(self) -> Iterator[sqlite3.Connection]:
        c = self.conn()
        if c.in_transaction:
            yield c
            return
        c.execute("BEGIN IMMEDIATE")
        try:
            yield c
            c.execute("COMMIT")
        except BaseException:
            c.execute("ROLLBACK")
            raise

    def meta(self, key: str, default: Any = None) -> Any:
        return jload(self.val("SELECT value FROM meta WHERE key=?", (key,)), default)

    def set_meta(self, key: str, value: Any) -> None:
        self.x(
            "INSERT INTO meta(key,value) VALUES(?,?) ON CONFLICT(key) DO UPDATE SET value=excluded.value",
            (key, jdump(value)),
        )
