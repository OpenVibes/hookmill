"""Times, `changes` and alerts (docs/CHANGES.md), and that nothing an older client reads has changed.

data/ holds a made-up workspace saved by 0.1.0, and what 0.1.0 answered for it.
"""

import json
import shutil
import sqlite3
import threading
import time
from http.server import BaseHTTPRequestHandler, HTTPServer
from pathlib import Path
from types import SimpleNamespace

import httpx
import pytest
from conftest import ACCOUNT, API
from fastapi.testclient import TestClient

from hookmill_server.app import create_app
from hookmill_server.config import Settings
from hookmill_server.db import SYSTEM, Unavailable

DATA = Path(__file__).parent / "data"
DAY = 86400
NEW = {"created_at", "updated_at"} | {"app", "app_id", "media", "deleted_at", "preview", "clean_days", "trash_days"}


@pytest.fixture(scope="module")
def was():
    return json.loads((DATA / "hookmill-0.1.0-answers.json").read_text())


class World:
    """A server with its owner signed in, an agent's key, a runner's key and a read-only key."""

    def __init__(self, folder, register=True, **settings):
        self.app = create_app(Settings(data=folder, ai=False, run_background=False, max_upload_mb=1, **settings))
        self.s, self.db, auth = self.app.state.mill, self.app.state.db, self.app.state.auth
        self.me = TestClient(self.app, headers={"X-Hookmill": "1"})
        if register:
            self.me.post(API + "/auth/register", json=ACCOUNT | {"name": "Sam"}).raise_for_status()
        else:
            self.me.headers["Authorization"] = "Bearer " + auth.issue(1, "session", "Web")[0]

        def key(name, scope="full"):
            raw = auth.issue(1, "key", name, scope)[0]
            return TestClient(self.app, headers={"Authorization": "Bearer " + raw})

        self.agent, self.runner, self.reader = key("claude-code"), key("Studio runner"), key("reader", "read")

    def do(self, method, path, body=None, who=None, status=200, **kw):
        r = (who or self.me).request(method, API + path, json=body, **kw)
        assert r.status_code == status, r.text
        return r.json()

    def get(self, path, who=None, status=200):
        return self.do("GET", path, who=who, status=status)

    def changes(self, query="limit=200"):
        return self.get("/changes?" + query, self.reader)["changes"]

    def said(self, query="limit=200"):
        rows = self.changes(query)
        return [(c["kind"].removeprefix("hookmill."), c["object"], c["title"], c["summary"], c["actor"]["type"]) for c in rows]

    def order(self, title="Moss poster", who=None):
        return self.do("POST", "/orders", {"kind": "poster", "title": title, "brief": "Keep it green."}, who)["id"]

    def take(self):
        got = self.do("POST", "/runner/next", {"name": "studio", "agents": ["codex"]}, self.runner)
        return f"/runner/orders/{got['order']['id']}", {"X-Hookmill-Lease": got["lease"]}

    def rpc(self, method, params, who=None):
        r = (who or self.reader).post(
            "/mcp",
            json={"jsonrpc": "2.0", "id": 1, "method": method, "params": params},
            headers={"Accept": "application/json, text/event-stream"},
        )
        return json.loads(r.text.split("data: ", 1)[1] if "data: " in r.text else r.text)["result"]

    def tool(self, tool, who=None, **args):
        r = self.rpc("tools/call", {"name": tool, "arguments": args}, who)
        return r["content"][0]["text"] if r.get("isError") else json.loads(r["content"][0]["text"])


@pytest.fixture
def w(tmp_path):
    return World(tmp_path / "data")


@pytest.fixture
def old(tmp_path, monkeypatch, was):
    """The workspace of 0.1.0, opened by this version, on the day it was made."""
    monkeypatch.setattr("hookmill_server.changes.time", SimpleNamespace(time=lambda: was["now"]))
    monkeypatch.setattr("hookmill_server.content.today", lambda: "2026-12-01")  # the streak counts from today
    (tmp_path / "data").mkdir()
    shutil.copy(DATA / "hookmill-0.1.0.db", tmp_path / "data" / "hookmill.sqlite")
    return World(tmp_path / "data", register=False)


def added(was, now, where=""):
    """Everything old must still be there and equal; gives the names of the fields that came along."""
    if isinstance(was, dict):
        assert isinstance(now, dict) and set(was) <= set(now), where
        return (set(now) - set(was)).union(*(added(was[k], now[k], f"{where}.{k}") for k in was))
    if isinstance(was, list):
        assert isinstance(now, list) and len(was) == len(now), where
        return set().union(*(added(a, b, f"{where}[{i}]") for i, (a, b) in enumerate(zip(was, now))))
    assert was == now, where
    return set()


# ---------------------------------------------------------------- older clients, older databases


def test_every_old_answer_is_still_there(old, was):
    for path, before in was["rest"].items():
        assert added(before, old.get(path, old.reader), path) <= NEW, path
    assert old.get("/activity") == was["rest"]["/activity"]
    with old.me:
        for name, args, before in was["mcp"]:
            assert added(before, old.tool(name, **args), name) <= NEW, name
        for scope, who in (("read", old.reader), ("full", old.agent)):
            now = {t["name"]: set(t["inputSchema"].get("properties", {})) for t in old.rpc("tools/list", {}, who)["tools"]}
            before = was["tools"][scope]
            fresh = {"changes", "list_orders", "get_order", "list_apps"}
            fresh |= {"save_app", "trash_drafts", "restore_drafts"} if scope == "full" else set()
            assert set(now) - set(before) == fresh
            more = {"from", "to", "by", "trash", "app", "app_id", "notes", "planned_for"}
            assert all(set(args) <= now[n] <= set(args) | more for n, args in before.items())


def test_the_database_only_gains(old):
    def shape(path):
        with sqlite3.connect(path) as c:
            tables = [r[0] for r in c.execute("SELECT name FROM sqlite_master WHERE type='table'")]
            return {t: {(r[1], r[2], r[3]) for r in c.execute(f"PRAGMA table_info({t})")} for t in tables}

    before, after = shape(DATA / "hookmill-0.1.0.db"), shape(old.db.path)
    assert set(after) - set(before) == {"notify_outbox", "apps"}
    assert all(cols <= after[t] and not any(c[2] for c in after[t] - cols) for t, cols in before.items())


def test_changes_reads_the_old_log(old):
    assert old.said()[::-1] == [
        ("material.created", "material:1", "Moss under lamps", "New material", "me"),
        ("material.created", "material:2", "Water diary", "New material", "agent"),
        ("suggestion.created", "", "3 ideas", "New for 2026-12-01", "me"),
        ("suggestion.dismissed", "suggestion:3", old.s.get("suggestions", 3)["text"], "Dismissed", "me"),
        ("draft.created", "draft:1", old.s.get("drafts", 1)["text"], "New draft from an idea", "me"),
        ("draft.created", "draft:2", "Moss likes a dim room.", "New draft", "agent"),
        ("draft.updated", "draft:2", "Moss likes a dim, damp room.", "Changed the text", "agent"),
        ("draft.updated", "draft:2", "Moss likes a dim, damp room.", "Marked as ready", "me"),
        ("draft.updated", "draft:2", "Moss likes a dim room.", "Back to an earlier version", "me"),
        ("asset.created", "asset:1", "moss.png", "Uploaded", "me"),
        ("draft.updated", "draft:2", "Moss likes a dim room.", "Changed the media", "me"),
        ("material.created", "material:3", "Lamp photo", "Uploaded", "me"),
        ("voice.updated", "voice:1", "Voice", "Edited", "me"),
        ("settings.updated", "settings:1", "Settings", "Edited", "me"),
        ("order.created", "order:1", "Moss poster", "Queued", "me"),
        ("order.taken", "order:1", "Moss poster", "Taken by studio", "agent"),
        ("asset.created", "asset:3", "poster.png", "Made for order #1", "agent"),
        ("order.done", "order:1", "Moss poster", "Poster delivered.", "agent"),
        ("order.created", "order:2", "Water clip", "Queued", "agent"),
        ("order.taken", "order:2", "Water clip", "Taken by studio", "agent"),
        ("order.failed", "order:2", "Water clip", "Render interrupted.", "agent"),
        ("order.created", "order:3", "Never mind", "Queued", "me"),
        ("order.cancelled", "order:3", "Never mind", "Cancelled", "me"),
        ("order.created", "order:4", "Slow banner", "Queued", "me"),
        ("order.taken", "order:4", "Slow banner", "Taken by studio", "agent"),
        ("order.requeued", "order:4", "Slow banner", "The runner went away, queued again", "app"),
        ("source.created", "source:2", "Diary", "New source", "me"),
        ("source.synced", "source:2", "Diary", "3 new", "me"),
        ("source.failed", "source:2", "Diary", "Daytrail returned HTTP 500.", "app"),
        ("draft.updated", "draft:1", old.s.get("drafts", 1)["text"], "Marked as posted", "me"),
        ("draft.created", "draft:4", "Written by mistake", "New draft", "me"),
    ]
    rows = old.changes()
    assert "my-server" not in json.dumps(rows) and "dtk_" not in json.dumps(rows)
    assert rows[-1]["at"] == "2026-12-01T04:40:00+00:00" and rows[-1]["actor"] == {"type": "me", "name": "Sam", "via": "web"}
    assert rows[2]["actor"] == {"type": "app", "name": "Hookmill", "via": "system"} and rows[0]["undone"]


def test_old_records_get_their_times_from_the_log(old):
    d = old.get("/drafts/2")
    assert (d["created_at"], d["updated_at"]) == ("2026-12-01T05:30:00Z", "2026-12-01T06:20:00Z")
    assert old.get("/material")["material"][-1]["created_at"] == "2026-12-01T04:40:00Z"


def test_an_older_version_in_between(old):
    """0.1.0 writes lines without words and records without times; the next start fills them in."""
    c = old.db
    row = json.dumps(dict(title="From before", text="", kind="note", day="2026-12-02", source_id=1, ref="x", asset_ids=[]))
    c.x("INSERT INTO material(data) VALUES(?)", (row,))
    id = c.val("SELECT MAX(id) FROM material")
    change = [["material", id, None, json.loads(row) | {"id": id}]]
    c.x(
        "INSERT INTO activity(at,who,via,action,target,changes) VALUES('2026-12-02T08:00:00Z','Sam','web','material.add','x',?)",
        (json.dumps(change),),
    )
    assert len([x for x in old.changes() if x["title"] == "From before"]) == 0
    again = World(old.s.data, register=False)
    assert again.said("limit=1") == [("material.created", f"material:{id}", "From before", "New material", "me")]
    assert again.get("/material?by=created&from=2026-12-02")["material"][0]["title"] == "From before"


# ---------------------------------------------------------------- ranges


def test_ranges_on_every_list(old):
    def ids(path, key=None):
        return [x["id"] for x in old.get(path)[key or path[1:].split("?")[0]]]

    assert ids("/drafts?from=2026-12-01T05:30") == [3, 2] and ids("/drafts?to=2026-12-01T05:25") == [1]
    assert ids("/drafts?by=updated&from=2026-12-01T09:00") == [1] and ids("/drafts?from=2026-12-02") == []
    assert ids("/drafts?status=posted&from=2026-12-01") == [1]
    assert len(ids("/suggestions?from=2026-12-01T04:55&to=2026-12-01T05:05")) == 3
    assert ids("/suggestions?by=updated&from=2026-12-01T05:15") == [2]
    assert ids("/orders?from=2026-12-01T07:20") == [4, 3] and ids("/orders?by=updated&to=2026-12-01T07:03") == [1]
    assert ids("/assets?from=2026-12-01T06:25&to=2026-12-01T06:35") == [2] and ids("/assets?order_id=1&from=2026-12-01T08:00") == []
    assert [a["id"] for a in old.get("/activity?from=2026-12-01T09:20")["activity"]] == [33, 32]
    for path in ("/drafts", "/suggestions", "/orders", "/assets", "/material", "/changes", "/activity"):
        assert "last 7 days" in old.get(path + "?from=someday", status=400)["detail"], path
    old.get("/drafts?by=price", status=400)


def test_material_goes_by_its_day_unless_asked_otherwise(old, monkeypatch):
    def titles(query):
        return [m["title"] for m in old.get("/material?" + query)["material"]]

    assert titles("from=2026-11-30&to=2026-11-30") == ["Moss under lamps"] == titles("to=2026-11-30")
    assert "Moss under lamps" in titles("by=created&from=2026-12-01") and titles("by=created&to=2026-11-30") == []
    assert titles("by=updated&from=2026-12-01T06:30&to=2026-12-01T06:30") == ["Lamp photo"]
    now = 1796099400 + DAY  # 2 December: `yesterday` is the 1st
    monkeypatch.setattr("hookmill_server.timewords.time", SimpleNamespace(time=lambda: now))
    assert titles("from=yesterday") == titles("day=2026-12-01") != []
    assert titles("from=today") == [] and "Moss under lamps" in titles("from=last 7 days")


def test_filters_and_pages(old):
    assert len(old.changes("kinds=order.created")) == 4 == len(old.changes("kinds=hookmill.order.created"))
    assert {c["kind"] for c in old.changes("kinds=asset,voice")} == {"hookmill.asset.created", "hookmill.voice.updated"}
    assert old.changes("kinds=ord") == [] and len(old.changes("actor=app")) == 2 == len(old.changes("actor=hookmill"))
    assert len(old.changes("from=2026-12-01T07:00&to=2026-12-01T07:03")) == 4
    seen, cursor = [], ""
    while cursor is not None:
        page = old.get(f"/changes?actor=me&limit=5&cursor={cursor}")
        seen += page["changes"]
        cursor = page["next_cursor"]
    assert seen == old.changes("actor=me&limit=200") and len(seen) == 19
    old.get("/changes?cursor=nope", status=400)


def test_today_follows_the_zone(old, monkeypatch):
    monkeypatch.setenv("HOOKMILL_TZ", "Pacific/Auckland")  # 11:00 UTC is midnight there
    assert old.changes("limit=1")[0]["at"] == "2026-12-01T22:30:00+13:00"
    assert old.changes("from=2026-12-01&to=2026-12-01") and not old.changes("to=2026-11-30")


# ---------------------------------------------------------------- new changes


def test_updated_moves_only_when_something_changed(w):
    d = w.do("POST", "/drafts", {"text": "Moss"})["id"]
    w.db.x("UPDATE drafts SET made_at=1000, changed_at=1000")
    w.do("PATCH", f"/drafts/{d}", {"text": "Moss"})
    assert w.get(f"/drafts/{d}")["updated_at"] == "1970-01-01T00:16:40Z" and len(w.changes()) == 1
    w.do("PATCH", f"/drafts/{d}", {"text": "More moss"})
    assert w.get(f"/drafts/{d}")["updated_at"] > "2026" and w.db.val("SELECT made_at FROM drafts") == 1000
    o = w.order()
    path, lease = w.take()
    w.do("POST", path + "/renew", {}, w.runner, headers=lease)
    w.db.x("UPDATE orders SET changed_at=1000")
    w.do("POST", path + "/renew", {}, w.runner, headers=lease)  # every 30 seconds of work
    assert w.get(f"/orders/{o}")["updated_at"] == "1970-01-01T00:16:40Z"


def test_taking_back_is_a_change_that_only_changes_shows(w):
    d = w.do("POST", "/drafts", {"text": "Moss"}, w.agent)["id"]
    w.do("PATCH", f"/drafts/{d}", {"text": "More moss"})
    before = w.get("/activity")["activity"]
    for a in before:
        w.do("POST", f"/activity/{a['id']}/undo", {})
    assert w.said("limit=2") == [
        ("draft.deleted", f"draft:{d}", "Moss", "Undid: New draft", "me"),
        ("draft.updated", f"draft:{d}", "More moss", "Undid: Changed the text", "me"),
    ]
    top = w.changes("limit=1")[0]
    assert top["can_undo"] is False and [a["id"] for a in w.get("/activity")["activity"]] == [a["id"] for a in before]
    w.do("POST", f"/activity/{top['id']}/undo", {}, status=404)
    w.db.x("UPDATE activity SET at='2020-01-01T00:00:00Z' WHERE quiet=1")
    assert w.changes("kinds=draft.deleted") == [] and len(w.changes("kinds=draft.updated&to=2021-01-01")) == 1


def test_progress_and_empty_syncs_are_not_changes(w):
    w.order()
    path, lease = w.take()
    w.do("POST", path + "/notes", {"text": "Mixing greens"}, w.runner, headers=lease)
    src = w.do("POST", "/sources", {"name": "Diary", "url": "http://my-server", "key": "dtk_made_up"})["id"]
    digest = {"days": [{"day": "2026-12-01", "headline": "A green day", "projects": [{"id": 1, "name": "Moss"}]}]}
    sources = w.app.state.sources
    sources.transport = httpx.MockTransport(lambda r: httpx.Response(200, json=digest))
    for story in ("Moss grew", "Moss grew", "Moss grew more"):
        digest["days"][0]["story"] = story
        sources.sync(SYSTEM, src)
    sources.transport = httpx.MockTransport(lambda r: httpx.Response(500))
    for _ in range(3):
        with pytest.raises(Unavailable):
            sources.sync(SYSTEM, src)
    assert [(k, s) for k, _, _, s, _ in w.said()][:-1] == [
        ("source.failed", "Daytrail returned HTTP 500."),
        ("source.synced", "1 changed"),
        ("source.synced", "2 new"),
        ("source.created", "New source"),
        ("order.taken", "Taken by studio"),
    ]
    assert "order.note" in [a["action"] for a in w.get("/activity")["activity"]]


def test_over_mcp_the_argument_is_called_from(w):
    w.do("POST", "/drafts", {"text": "Moss"})
    o = w.order()
    with w.me:
        schema = {t["name"]: t["inputSchema"]["properties"] for t in w.rpc("tools/list", {})["tools"]}
        assert not any("from_" in p for p in schema.values())
        lists = ("get_material", "list_suggestions", "list_drafts", "list_assets", "list_orders")
        assert all({"from", "to", "by"} <= set(schema[n]) for n in lists)
        got = w.tool("changes", **{"from": "today", "kinds": ["draft"]})
        assert [c["title"] for c in got["changes"]] == ["Moss"] and got["next_cursor"] is None
        assert len(w.tool("list_drafts", **{"from": "today"})["drafts"]) == 1
        assert w.tool("list_drafts", **{"from": "yesterday"})["drafts"] == []
        assert w.tool("get_material", **{"from": "yesterday", "by": "created"})["material"] == []
        assert "last 7 days" in w.tool("changes", **{"from": "whenever"})
        assert w.tool("get_order", id=o)["title"] == "Moss poster" and "_lease" not in w.tool("get_order", id=o)
        w.tool("create_draft", w.agent, text="By an agent")
        assert w.tool("changes", limit=1)["changes"][0]["actor"] == {"type": "agent", "name": "claude-code", "via": "mcp"}
        hello = {"protocolVersion": "2025-03-26", "capabilities": {}, "clientInfo": {"name": "t", "version": "1"}}
        said = w.rpc("initialize", hello)["instructions"]
        assert "call `changes` with a time range such as `yesterday` or `last 7 days`." in said
    assert TestClient(w.app).get(API + "/changes").status_code == 401


# ---------------------------------------------------------------- alerts


class Pingdesk:
    def __init__(self):
        self.got = got = []

        class H(BaseHTTPRequestHandler):
            def log_message(self, *a):
                pass

            def do_POST(self):
                alerts = json.loads(self.rfile.read(int(self.headers["Content-Length"])))["alerts"]
                got.extend(alerts)
                done = [{"key": a["key"], "id": 1, "folded": False} for a in alerts]
                body = json.dumps({"accepted": done, "rejected": []}).encode()
                self.send_response(200)
                self.send_header("Content-Length", str(len(body)))
                self.end_headers()
                self.wfile.write(body)

        self.server = HTTPServer(("127.0.0.1", 0), H)
        self.url = f"http://127.0.0.1:{self.server.server_port}"
        threading.Thread(target=self.server.serve_forever, daemon=True).start()


@pytest.fixture
def desk():
    d = Pingdesk()
    yield d
    d.server.shutdown()


def test_an_order_you_queue_needs_an_agent_and_nothing_else_does(tmp_path, desk, png):
    w = World(tmp_path / "data", notify_url=desk.url, notify_key="k")

    def sent():
        w.s.notifier.flush_once()
        got, desk.got[:] = list(desk.got), []
        return [(a["kind"].removeprefix("hookmill."), a["object"], a["needs"], a["actor"]["type"], a["summary"]) for a in got]

    o = w.order()
    alert = json.loads(w.db.val("SELECT payload FROM notify_outbox"))
    assert alert["fetch"] == {"tool": "get_order", "arguments": {"id": o}} and alert["priority"] == "normal"
    assert sent() == [("order.created", f"order:{o}", "agent", "me", "Moss poster: Queued")]
    two = w.order("Water clip", w.agent)
    assert sent() == [("order.created", f"order:{two}", "info", "agent", "Water clip: Queued")]
    path, lease = w.take()
    w.do("POST", path + "/notes", {"text": "Mixing greens"}, w.runner, headers=lease)
    for i in range(3):
        files = {"file": (f"{i}.png", png + bytes([i]))}
        w.runner.post(API + path + "/assets", files=files, headers=lease).raise_for_status()
    w.do("POST", path + "/finish", {"ok": True, "summary": "Delivered."}, w.runner, headers=lease)
    assert sent() == [("order.done", f"order:{o}", "info", "agent", "Moss poster: Delivered.")]
    again = w.do("POST", f"/orders/{o}/rerun", {})["id"]
    assert sent() == [("order.created", f"order:{again}", "agent", "me", "Moss poster: Queued")]
    w.do("POST", "/suggestions/generate", {"count": 3, "day": "2026-12-01"}, status=202)
    w.do("POST", "/material", {"title": "Diary", "text": "Moss", "day": "2026-12-01"}, w.agent)
    w.app.state.ai.pool.submit(lambda: None).result()
    w.do("POST", "/suggestions/generate", {"count": 3, "day": "2026-12-01"}, status=202)
    w.app.state.ai.pool.submit(lambda: None).result()
    assert [(k, n, s) for k, _, n, _, s in sent()] == [
        ("material.created", "info", "Diary: New material"),
        ("suggestion.created", "info", "3 ideas: New for 2026-12-01"),
    ]


def test_every_fetch_is_a_call_that_works(tmp_path, desk):
    w = World(tmp_path / "data", notify_url=desk.url, notify_key="k")
    w.do("POST", "/material", {"title": "Diary", "text": "Moss"})
    w.do("POST", "/drafts", {"text": "Moss"})
    w.do("PATCH", "/voice", {"max_emoji": 0})
    w.order()
    w.s.notifier.flush_once()
    fetches = [a["fetch"] for a in desk.got]
    assert len(fetches) == 4 and all(f["tool"].startswith(("get_", "list_")) for f in fetches)
    with w.me:
        for f in fetches:
            got = w.tool(f["tool"], **f["arguments"])
            assert next(iter(got.values())) if len(got) == 1 else got["id"], f


def test_no_alert_without_settings_or_without_the_change(w, desk):
    w.do("POST", "/drafts", {"text": "Moss"})
    assert w.db.val("SELECT COUNT(*) FROM notify_outbox") == 0
    w.s.notifier.url, w.s.notifier.key = desk.url, "k"
    with pytest.raises(RuntimeError), w.s.change(SYSTEM, "draft.create"):
        w.s.put("drafts", dict(w.s.get("drafts", 1), text="Lost"))
        raise RuntimeError
    assert w.db.val("SELECT COUNT(*) FROM drafts") == 1 == len(w.changes())
    assert w.db.val("SELECT COUNT(*) FROM notify_outbox") == 0 and time.time() > w.db.val("SELECT made_at FROM drafts")
