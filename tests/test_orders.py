import base64
import json
import sys
import time

import pytest
from conftest import API

from hookmill_server import runner as worker
from hookmill_server.db import Forbidden
from hookmill_server.mcp_tools import Caller, Tools


def queue(c):
    r = c.post(
        API + "/orders",
        json=dict(
            kind="poster", title="Field print", brief="Keep the contour lines.", spec={"size": "x-header"}
        ),
    )
    assert r.is_success, r.text
    return r.json()


def take(c):
    result = c.post(API + "/runner/next", json={"name": "test", "agents": ["codex"]}).json()
    c.headers["X-Hookmill-Lease"] = result["lease"]
    return API + "/runner/orders/" + str(result["order"]["id"])


def test_order_lifecycle(app, runner, png):
    o = queue(runner)
    assert o["spec"]["width"] == 1500
    path = take(runner)
    assert runner.post(path + "/renew").json()["cancel"] is False
    assert runner.post(path + "/notes", json={"text": "Rendering"}).json()["notes"][-1]["text"] == "Rendering"
    ids = [runner.post(path + "/assets", files={"file": ("cover.png", png)}).json()["id"] for _ in range(2)]
    assert ids[0] == ids[1]
    finished = runner.post(
        path + "/finish", json={"ok": True, "summary": "Rendered", "draft_text": "a\n---\nb"}
    ).json()
    d = runner.get(API + f"/drafts/{finished['draft_id']}").json()
    assert finished["status"] == "done" and d["parts"] == ["a", "b"] and d["asset_ids"] == ids[:1]
    assert runner.post(path + "/notes", json={"text": "too late"}).status_code == 409
    assert runner.get(API + "/runners").json()["runners"][0]["agents"] == ["codex"]


def test_reap_cancel(app, runner):
    s = app.state.mill
    o = queue(runner)
    path = take(runner)
    lease = runner.headers["X-Hookmill-Lease"]
    s.put("orders", dict(_expiry=time.time() - 1), o["id"])
    assert runner.post(path + "/renew").status_code == 409
    s.reap()
    assert s.get("orders", o["id"])["status"] == "queued"
    take(runner)
    assert runner.headers["X-Hookmill-Lease"] != lease
    assert runner.post(path + "/renew", headers={"X-Hookmill-Lease": lease}).status_code == 409
    s.put("orders", dict(_expiry=0), o["id"])
    s.reap()
    assert s.get("orders", o["id"])["status"] == "failed"
    again = queue(runner)
    path = take(runner)
    assert runner.post(API + f"/orders/{again['id']}/cancel").is_success
    assert runner.post(path + "/renew").json()["cancel"]
    assert runner.post(path + "/assets", files={"file": ("post.txt", b"late")}).status_code == 409


def test_runner_once(app, runner, png, tmp_path):
    class LocalApi:
        lease = ""

        def call(self, method, path, body=None):
            r = runner.request(method, API + path, json=body, headers={"X-Hookmill-Lease": self.lease})
            r.raise_for_status()
            return r.json()

        def upload(self, path, file):
            with file.open("rb") as f:
                r = runner.post(
                    API + path, files={"file": (file.name, f)}, headers={"X-Hookmill-Lease": self.lease}
                )
            r.raise_for_status()
            return r.json()

        def download(self, path, dest):
            r = runner.get(path)
            r.raise_for_status()
            dest.write_bytes(r.content)

    m = runner.post(API + "/material/upload", files={"file": ("reference.png", png)}).json()
    o = runner.post(
        API + "/orders",
        json={"kind": "poster", "title": "Poster", "brief": "Use the reference", "material_ids": [m["id"]]},
    ).json()
    script = tmp_path / "fake.py"
    script.write_text(
        "import base64,sys\nfrom pathlib import Path\nassert 'reference' in sys.stdin.read()\nassert list(Path('material').glob('*.png'))\n"
        + "Path('out/poster.png').write_bytes(base64.b64decode("
        + repr(base64.b64encode(png))
        + "))\n"
        + "Path('out/post.txt').write_text('A pocket print.');print('Rendered the print.')"
    )
    cfg = {
        "name": "stub",
        "agents": ["codex"],
        "agent_settings": {"codex": {"cmd": [sys.executable, str(script)]}},
        "workdir": str(tmp_path / "work"),
    }
    assert worker.once(LocalApi(), cfg)
    result = runner.get(API + f"/orders/{o['id']}").json()
    assert result["status"] == "done" and len(result["outputs"]) == 2 and result["draft_id"]
    assert result["notes"][-1]["text"] == "Rendered the print."


def test_mcp(app, runner, png):
    t = Tools(app)
    raw = runner.headers["Authorization"][7:]
    token = app.state.auth.check(raw)[1]
    c = Caller(token, "http://testserver")
    call = lambda tool, **kw: t.call(c, tool, kw)
    with pytest.raises(Forbidden):
        t.call(Caller(dict(token, scope="read"), c.base), "create_draft", {"text": "no"})
    m = call("add_material", title="Print", text="Done")
    assert m["kind"] == "agent" and call("get_material", kind="agent")["material"] == [m]
    assert call("get_voice")["profile"]
    d = call("create_draft", text="Draft", material_ids=[m["id"]])
    assert call("update_draft", id=d["id"], text="Ready", status="ready")["text"] == "Ready"
    assert call("overview")["drafts"]
    o = call("queue_order", kind="poster", title="Print", brief="Make a print")
    assert call("next_order")["order"]["id"] == o["id"]
    call("order_note", id=o["id"], text="Rendering")
    u = call("start_upload", name="poster.png", order_id=o["id"])
    assert u["url"] in u["curl"]
    r = runner.put(u["url"], content=png)
    assert r.is_success, r.text
    assert runner.put(u["url"], content=png).status_code == 409
    assert call("finish_upload", token=u["token"])["order_id"] == o["id"]
    assert call("finish_order", id=o["id"], summary="Ready", draft_text="Printed")["draft_id"]
    res = runner.post(
        "/mcp",
        headers={"Accept": "application/json, text/event-stream"},
        json={"jsonrpc": "2.0", "id": 1, "method": "tools/list", "params": {}},
    )
    assert res.is_success and '"start_upload"' in res.text


def test_cancel_stops_running_agent(app, runner, tmp_path, monkeypatch):
    """A live child waiting on work is killed when the owner cancels at renewal."""
    import os
    import threading

    cfg = {"agents": ["codex"], "name": "cancel test", "workdir": str(tmp_path / "runs")}
    marker = tmp_path / "started"
    script = tmp_path / "wait.py"
    script.write_text(
        "from pathlib import Path\nimport os,time,sys\nPath(sys.argv[1]).write_text(str(os.getpid()));time.sleep(30)\n"
    )
    cfg["agent_settings"] = {"codex": {"cmd": [sys.executable, str(script), str(marker)]}}
    order = queue(runner)
    prefix = API + f"/orders/{order['id']}"

    class LocalApi:
        lease = ""

        def call(self, method, path, body=None):
            res = runner.request(method, API + path, json=body, headers={"X-Hookmill-Lease": self.lease})
            res.raise_for_status()
            return res.json()

    monkeypatch.setattr(worker, "RENEW_SECONDS", 0.15)
    monkeypatch.setattr(worker, "available_tools", lambda: "Python")
    result = []
    thread = threading.Thread(target=lambda: result.append(worker.once(LocalApi(), cfg)))
    thread.start()
    try:
        for _ in range(300):
            if marker.is_file() and marker.read_text():
                break
            time.sleep(0.01)
        assert marker.exists()
        runner.post(prefix + "/cancel").raise_for_status()
        thread.join(5)
        assert result == [False]
        with pytest.raises(ProcessLookupError):
            os.kill(int(marker.read_text()), 0)
        assert runner.get(prefix).json()["status"] == "cancelled"
    finally:
        if thread.is_alive():
            runner.post(prefix + "/cancel")
            thread.join(5)


def test_mcp_transport_scopes(app, runner):
    def rpc(key, method, params):
        response = runner.post(
            "/mcp",
            headers={"Authorization": "Bearer " + key, "Accept": "application/json, text/event-stream"},
            json={"jsonrpc": "2.0", "id": 4, "method": method, "params": params},
        )
        response.raise_for_status()
        return json.loads(next(line[6:] for line in response.text.splitlines() if line.startswith("data: ")))[
            "result"
        ]

    key = runner.headers["Authorization"][7:]
    read = runner.post(API + "/keys", json={"scope": "read"}).json()["token"]
    assert len(rpc(read, "tools/list", {})["tools"]) == 10
    result = rpc(
        key, "tools/call", {"name": "add_material", "arguments": {"title": "Print", "text": "Ready"}}
    )
    assert result["structuredContent"]["kind"] == "agent"
    assert rpc(read, "tools/call", {"name": "create_draft", "arguments": {"text": "no"}})["isError"]
    assert rpc(
        read, "tools/call", {"name": "get_material", "arguments": {"from": "2000-01-01", "to": "2099-01-01"}}
    )["structuredContent"]["material"]


def test_finish_receipt_and_concurrent_claims(app, runner):
    from concurrent.futures import ThreadPoolExecutor

    s = app.state.mill
    token = app.state.auth.check(runner.headers["Authorization"][7:])[1]
    actor = Caller(token, "http://my-server").actor
    o = queue(runner)
    with ThreadPoolExecutor(2) as pool:
        results = list(
            pool.map(lambda name: s.take(actor, token["id"], ["codex"], name), ["runner-a", "runner-b"])
        )
    claims = [r for r in results if r["order"]]
    assert len(claims) == 1 and claims[0]["order"]["id"] == o["id"]
    args = (actor, o["id"], token["id"], claims[0]["lease"], True, "Delivered", "Field print.")
    first = s.finish(*args)
    assert s.finish(*args) == first and len(s.rows("drafts")) == 1
