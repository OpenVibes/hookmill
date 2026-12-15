import json
import time
from datetime import date, timedelta

import httpx
import pytest
from conftest import ACCOUNT, API
from fastapi.testclient import TestClient

from hookmill_server.content import counts
from hookmill_server.store import today


def test_account_contract(app):
    with TestClient(app) as c:
        assert c.get(API + "/auth/state").json()["needs_owner"]
        r = c.post(API + "/auth/register", json=ACCOUNT)
        assert r.json()["user"]["role"] == "owner" and r.json()["token"].startswith("hms_")
        assert c.post(API + "/auth/register", json=ACCOUNT).status_code == 403
        assert c.patch(API + "/voice", json={"language": "French"}).status_code == 403
        c.headers["X-Hookmill"] = "1"
        assert c.get(API + "/auth/sessions").json()["sessions"][0]["current"]
        token = c.post(API + "/keys", json={"scope": "read"}).json()["token"]
        c.cookies.clear()
        c.headers["Authorization"] = "Bearer " + token
        assert token.startswith("hmk_") and c.get(API + "/drafts").is_success
        assert c.post(API + "/drafts", json={}).status_code == 403
        assert c.post("/mcp", headers={"Authorization": "Bearer " + r.json()["token"]}).status_code == 401
        del c.headers["Authorization"]
        assert c.get(API + "/drafts").status_code == 401
        for _ in range(5):
            assert c.post(API + "/auth/login", json={**ACCOUNT, "password": "bad"}).status_code == 401
        assert c.post(API + "/auth/login", json=ACCOUNT).status_code == 429


@pytest.mark.parametrize(
    "text,count",
    [
        ("hello", 5),
        ("https://example.com/long?q=yes", 23),
        ("文語", 4),
        ("🙋🏽", 2),
        ("🧑🏽‍💻", 2),
        ("🏳️‍⚧️", 2),
        ("👨‍👩‍👧‍👦", 2),
        ("cafe\u0301", 4),
        ("a example.com.", 26),
    ],
)
def test_x_count(text, count):
    assert counts([text]) == [count]


def test_revisions_and_undo(client):
    m = client.post(API + "/material", json={"title": "new print", "text": "fine lines"}).json()
    d = client.post(API + "/drafts", json={"text": "first", "material_ids": [m["id"]]}).json()
    path = API + f"/drafts/{d['id']}"
    changed = client.patch(path, json={"parts": ["hello", "界" * 141]}).json()
    assert changed["chars"] == [5, 282] and changed["over"] == [False, True] and changed["text"] == "hello"
    assert client.patch(path, json={"status": "ready"}).status_code == 400
    assert client.post(path + "/restore", json={"index": 0}).json()["text"] == "first"
    a = client.get(API + "/activity").json()["activity"][0]
    assert client.post(API + f"/activity/{a['id']}/undo").is_success
    assert client.get(path).json()["parts"] == changed["parts"]
    for i in range(22):
        client.patch(path, json={"text": str(i)})
    assert len(client.get(path).json()["revisions"]) == 20
    assert client.get(API + "/material").json()["material"][0]["used_count"] == 1


def test_source_digest(app, client, png):
    key = "dtk_fake_read_1234"
    calls = []

    def handler(r):
        assert r.headers["Authorization"] == "Bearer " + key
        assert r.url.host == "my-server"
        calls.append(r.url)
        if r.url.path == "/thumb":
            return httpx.Response(200, content=png)
        return httpx.Response(
            200,
            json={
                "days": [
                    {},
                    {
                        "day": today(),
                        "extra": "ignored",
                        "headline": "Print",
                        "projects": [{"name": "Pocket"}],
                        "artefacts": [
                            {"id": "a", "name": "Cover", "thumb_url": "/thumb", "meta": {"width": 40}},
                            {"id": "b", "thumb_url": "http://elsewhere.test/no"},
                        ],
                        "commits": [{"subject": "export"}],
                        "sessions": [{"agent": "editor"}],
                        "entries": [{"title": "Notes"}],
                    },
                ]
            },
        )

    app.state.sources.transport = httpx.MockTransport(handler)
    r = client.post(API + "/sources", json={"name": "Journal", "url": "http://my-server", "key": key})
    assert r.is_success and key not in r.text and r.json()["key_last4"] == "1234"
    id = r.json()["id"]
    base = API + f"/sources/{id}"
    assert client.post(base + "/test").json()["days"] == 2
    assert client.post(base + "/sync").json()["count"] == 7
    assert calls[1].params["from"] == (date.fromisoformat(today()) - timedelta(days=13)).isoformat()
    rows = client.get(API + "/material").json()["material"]
    a = next(m for m in rows if m["ref"] == "artifact:a")
    assert client.get(a["thumb"]).headers["content-type"] == "image/webp"
    assert a["meta"]["width"] == 40 and len(rows) == 7
    assert client.post(base + "/sync").is_success
    assert calls[-2].params["from"] == today()
    assert {m["id"] for m in client.get(API + "/material").json()["material"]} == {m["id"] for m in rows}
    assert key not in repr(app.state.db.q("SELECT data FROM sources")) + repr(
        app.state.db.q("SELECT changes FROM activity")
    )
    assert client.patch(base, json={"url": "http://elsewhere.test"}).status_code == 400


def await_job(client, body):
    r = client.post(API + "/suggestions/generate", json=body)
    assert r.status_code == 202
    for _ in range(300):
        j = client.get(API + f"/suggestions/jobs/{r.json()['id']}").json()
        if j["status"] in ("done", "failed"):
            assert j["status"] == "done"
            return j
        time.sleep(0.01)
    pytest.fail("Generation did not finish")


def test_ai_model_fallback_and_keep(app, client):
    assert not await_job(client, {})["suggestion_ids"]
    m = client.post(API + "/material", json={"title": "Pocket map", "text": "I printed 3 maps."}).json()
    client.patch(API + "/settings", json={"ai": True})

    said = ["I printed 99 maps.", "I printed 3 maps with Cartomax.", "My launch: 3 maps.", "I printed 3 maps."]
    seen = []

    def generate(r):
        body = json.loads(r.content)
        assert body["keep_alive"] == "1m" and "first person" in body["prompt"]
        assert "I printed 3 maps." in body["prompt"] and "Never use hashtags" in body["prompt"]
        assert body["options"]["num_ctx"] >= 4096 and body["format"]["required"][0] == "post"
        idea = dict(post=said[min(len(seen), 3)] + " #maps", reason="A number", media_hint="card")
        seen.append(1)
        return httpx.Response(200, json={"response": json.dumps(idea)})

    app.state.ai.transport = httpx.MockTransport(generate)
    j = await_job(client, {"count": 2, "angle": "stat"})
    rows = client.get(API + "/suggestions").json()["suggestions"]
    # An invented number, name or launch is refused; the true one stays, without its hashtag.
    assert [(r["model"], r["text"], r["material_ids"]) for r in rows] == [
        ("qwen2.5:7b", "I printed 3 maps.", [m["id"]])
    ]
    assert len(seen) == 6
    s = j["suggestion_ids"][0]
    keep = API + f"/suggestions/{s}/keep"
    d = client.post(keep).json()
    assert d["suggestion_id"] == s and client.post(keep).json()["id"] == d["id"]
    activity = client.get(API + "/activity").json()["activity"][0]
    client.post(API + f"/activity/{activity['id']}/undo").raise_for_status()
    assert not client.get(API + "/drafts").json()["drafts"]
    app.state.ai.transport = httpx.MockTransport(lambda r: httpx.Response(503))
    assert len(await_job(client, {})["suggestion_ids"]) == 6


def test_long_notes_get_a_bigger_window_and_threads_keep_their_parts(app, client):
    client.post(API + "/material", json={"title": "Atlas", "text": "Atlas folds a map. " * 1500})
    client.patch(API + "/settings", json={"ai": True})
    posts = ["Atlas folds a map.", "Folds a map, Atlas does."]

    def generate(r):
        body = json.loads(r.content)
        assert len(body["prompt"]) // 3 < body["options"]["num_ctx"] <= 16384
        return httpx.Response(200, json={"response": json.dumps(dict(posts=posts, reason="", media_hint="clip"))})

    app.state.ai.transport = httpx.MockTransport(generate)
    await_job(client, {"count": 1, "angle": "thread"})
    s = client.get(API + "/suggestions").json()["suggestions"][0]
    assert s["parts"] == posts and s["text"] == posts[0] and s["why"]


def test_hollow_endings_are_cut():
    from hookmill_server.ai import trim

    kept = "Every store page is read again every 12 hours."
    assert trim(kept + " This ensures you always see the latest price. Saves time!") == kept
    assert trim("Saves a copy of every build you make.") == "Saves a copy of every build you make."


def test_tool_text_is_not_material():
    from hookmill_server.ai import worth_telling
    from hookmill_server.content import unwrap

    cut = "<ide_opened_file>The user opened the file /x/y.mp4 in the"
    assert unwrap(cut) == "" and unwrap(cut + " IDE.</ide_opened_file> Fix the cover") == "Fix the cover"
    assert unwrap("a <b>bold</b> x < y") == "a <b>bold</b> x < y"
    row = lambda kind, title: dict(kind=kind, title=title, text=title)
    note, day, prompt = row("note", "Maps"), row("day", "Monday"), row("session", "Say ready")
    assert worth_telling([prompt, day, row("session", cut), note]) == [note, day]
    assert worth_telling([row("session", cut), prompt]) == [prompt]


def test_asset_validation(client, png):
    def upload(name, b):
        return client.post(API + "/assets", files={"file": (name, b, "application/octet-stream")})

    for name, data, status in [
        ("../cover.png", png, 400),
        ("bad.png", b"wrong", 400),
        ("bad.exe", b"MZ", 400),
        ("big.txt", b"x" * (1 + (1 << 20)), 413),
    ]:
        assert upload(name, data).status_code == status
    a = upload("cover.png", png).json()
    assert a["width"] == 40 and a["height"] == 30 and a["thumb"]
    txt = upload("notes.md", b"hello").json()
    assert client.post(API + "/drafts", json={"asset_ids": [txt["id"]]}).status_code == 400
    signed = client.get(API + f"/assets/{a['id']}/signed").json()["url"]
    client.cookies.clear()
    assert client.get(a["url"]).status_code == 401 and client.get(signed).content == png
    assert client.get(signed.replace("/download?", "/download?sig=no&x=")).status_code == 401


def test_voice_and_source_undo(client):
    original = client.get(API + "/voice").json()
    assert client.patch(API + "/voice", json={"max_emoji": 0}).json()["max_emoji"] == 0
    act = client.get(API + "/activity").json()["activity"][0]
    client.post(API + f"/activity/{act['id']}/undo").raise_for_status()
    assert client.get(API + "/voice").json() == original
    s = client.post(
        API + "/sources", json={"name": "journal", "url": "http://my-server", "key": "dtk_fake_1234"}
    ).json()
    client.patch(API + f"/sources/{s['id']}", json={"enabled": False}).raise_for_status()
    act = client.get(API + "/activity").json()["activity"][0]
    client.post(API + f"/activity/{act['id']}/undo").raise_for_status()
    assert client.get(API + "/sources").json()["sources"][0] == s


def test_media_limits_and_material_upload(client, png):
    ids = [client.post(API + "/assets", files={"file": (f"{i}.png", png)}).json()["id"] for i in range(5)]
    assert client.post(API + "/drafts", json={"asset_ids": ids}).status_code == 400
    d = client.post(API + "/drafts", json={"asset_ids": ids[:4]}).json()
    assert client.patch(API + f"/drafts/{d['id']}", json={"asset_ids": list(reversed(ids[:4]))}).json()[
        "asset_ids"
    ] == list(reversed(ids[:4]))
    material = client.post(
        API + "/material/upload", files={"file": ("print.png", png)}, data={"title": "Reference"}
    ).json()
    assert material["kind"] == "upload" and client.get(material["thumb"]).is_success


def test_counter_parity_with_browser_bundle():
    import shutil
    import subprocess
    from pathlib import Path

    if not shutil.which("node"):
        pytest.skip("Node is optional on the server")
    samples = [
        "Hello",
        "https://example.com/path?q=one.",
        "👨‍👩‍👧‍👧 café 文",
        "🧑🏽‍🚀",
        "e\u0301",
        "See example.org/one(two).",
    ]
    url = (Path(__file__).resolve().parents[1] / "hookmill_server/web/app/js/counter.js").as_uri()
    cmd = (
        "import {weightedLength} from "
        + json.dumps(url)
        + ";console.log(JSON.stringify("
        + json.dumps(samples)
        + ".map(weightedLength)))"
    )
    assert json.loads(subprocess.check_output(["node", "--input-type=module", "-e", cmd])) == counts(samples)


def test_cli_and_account_revocation(app, client, monkeypatch, capsys):
    from hookmill_server.cli import main

    monkeypatch.setenv("HOOKMILL_DATA", str(app.state.settings.data))
    assert main(["create-key", "--email", ACCOUNT["email"], "--scope", "read"]) == 0
    token = capsys.readouterr().out.strip()
    assert app.state.auth.check(token)[1]["scope"] == "read"
    assert main(["reset-password", "--email", ACCOUNT["email"]]) == 0
    new_password = capsys.readouterr().out.splitlines()[0].split(": ")[1]
    assert client.get(API + "/auth/me").status_code == 401
    client.post(API + "/auth/login", json={**ACCOUNT, "password": new_password}).raise_for_status()
    assert client.post(API + "/auth/logout-all").is_success
    assert app.state.auth.check(token) is None
    assert client.get(API + "/auth/me").status_code == 401


def test_days_follow_hookmill_tz(monkeypatch):
    from hookmill_server.store import local_day

    monkeypatch.setenv("HOOKMILL_TZ", "Asia/Kolkata")
    assert local_day("2026-12-14T20:00:00Z") == "2026-12-15"
    monkeypatch.setenv("HOOKMILL_TZ", "UTC")
    assert local_day("2026-12-14T20:00:00Z") == "2026-12-14"
    assert local_day(None) == ""
