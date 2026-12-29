"""Which app a post is about, ticking it off, the trash, tidying up, and what its video looks like in a list."""

import io
import shutil
import subprocess
import time

import pytest
from conftest import API
from PIL import Image

from hookmill_server import assets, looks
from hookmill_server.db import iso

needs_ffmpeg = pytest.mark.skipif(not (shutil.which("ffmpeg") and shutil.which("ffprobe")), reason="needs FFmpeg")


@pytest.fixture
def do(client):
    def call(method, path, body=None, status=200):
        r = client.request(method, API + path, json=body)
        assert r.status_code == status, r.text
        return r.json()

    return call


def ago(days):
    return iso(time.time() - days * 86400)


def film(path, seconds=10):
    """Black for a second, like most films, then colour bars."""
    cmd = ["ffmpeg", "-loglevel", "error", "-y", "-f", "lavfi", "-i", "color=black:s=320x180:d=1:r=10"]
    cmd += ["-f", "lavfi", "-i", f"testsrc2=s=320x180:d={seconds - 1}:r=10"]
    subprocess.run([*cmd, "-filter_complex", "[0:v][1:v]concat=n=2:v=1[v]", "-map", "[v]", str(path)], check=True)
    return path.read_bytes()


def test_a_tick_completes_a_post_and_takes_it_back(do):
    d = do("POST", "/drafts", {"text": "x" * 300})
    assert d["over"] == [True]
    done = do("PATCH", f"/drafts/{d['id']}", {"status": "posted"})  # it was posted, however long it is
    assert done["posted_at"] and [x["id"] for x in do("GET", "/drafts?status=posted")["drafts"]] == [d["id"]]
    assert do("PATCH", f"/drafts/{d['id']}", {"status": "draft"})["posted_at"] is None
    do("PATCH", f"/drafts/{d['id']}", {"status": "ready"}, 400)


def test_trash_holds_a_post_until_it_is_deleted_for_good(do, app):
    a, b = (do("POST", "/drafts", {"text": t, "status": "posted"})["id"] for t in ("One", "Two"))
    order = do("POST", "/orders", {"kind": "poster", "title": "Art", "brief": "Draw it.", "draft_id": a})
    do("POST", "/drafts/purge", {"ids": [a]}, 409)
    assert do("POST", "/drafts/trash", {"ids": [a, b]})["drafts"][0]["deleted_at"]
    assert do("GET", "/drafts")["drafts"] == [] and len(do("GET", "/drafts?trash=1")["drafts"]) == 2
    assert do("GET", "/today")["drafts"] == []
    do("PATCH", f"/drafts/{a}", {"text": "No"}, 409)
    assert do("POST", "/drafts/untrash", {"ids": [b]})["drafts"][0]["deleted_at"] is None
    assert do("POST", "/drafts/purge", {"ids": [a]}) == {"count": 1}
    do("GET", f"/drafts/{a}", status=404)
    do("POST", f"/orders/{order['id']}/cancel")
    assert do("GET", f"/orders/{order['id']}")["draft_id"] is None
    assert do("POST", f"/orders/{order['id']}/rerun")["draft_id"] is None
    kinds = [c["kind"] for c in do("GET", "/changes?kinds=draft")["changes"]]
    assert kinds[:3] == ["hookmill.draft.purged", "hookmill.draft.restored", "hookmill.draft.deleted"]


def test_moving_to_the_trash_can_be_undone(do):
    d = do("POST", "/drafts", {"text": "One"})
    do("POST", "/drafts/trash", {"ids": [d["id"]]})
    do("POST", f"/activity/{do('GET', '/activity')['activity'][0]['id']}/undo")
    assert [x["id"] for x in do("GET", "/drafts")["drafts"]] == [d["id"]]


def test_completed_posts_are_tidied_away_only_when_asked(do, app):
    s = app.state.mill
    old, new, kept = (do("POST", "/drafts", {"text": t, "status": "posted"})["id"] for t in ("Old", "New", "Kept"))
    waiting = do("POST", "/drafts", {"text": "Waiting"})["id"]
    for i in (old, kept):
        s.put("drafts", dict(posted_at=ago(31)), i)
    s.tidy()
    assert len(do("GET", "/drafts")["drafts"]) == 4  # off unless somebody switches it on
    do("PATCH", "/settings", {"clean_days": -1}, 422)
    assert do("GET", "/settings")["clean_days"] == 0 and do("GET", "/settings")["trash_days"] == 30
    assert do("PATCH", "/settings", {"clean_days": 30})["clean_days"] == 30
    assert {d["id"] for d in do("GET", "/drafts?trash=1")["drafts"]} == {old, kept}
    do("POST", "/drafts/untrash", {"ids": [kept]})
    s.tidy()
    assert {d["id"] for d in do("GET", "/drafts")["drafts"]} == {new, kept, waiting}
    s.put("drafts", dict(deleted_at=ago(31)), old)
    s.tidy()
    assert do("GET", "/drafts?trash=1")["drafts"] == [] and s.find("drafts", old) is None


def test_a_streak_outlives_its_posts(do, app):
    s = app.state.mill
    ids = [do("POST", "/drafts", {"text": str(i), "status": "posted"})["id"] for i in range(3)]
    for i, id in enumerate(ids):
        s.put("drafts", dict(posted_at=ago(i)), id)
    assert do("GET", "/calendar")["streak"] == 3
    do("POST", "/drafts/trash", {"ids": ids[1:]})
    assert do("GET", "/calendar")["streak"] == 3
    do("POST", "/drafts/purge", {"ids": ids[1:]})
    assert do("GET", "/calendar")["streak"] == 3


def test_apps_find_their_posts(do, client, png):
    up = lambda name: client.post(API + "/assets", files={"file": (name, png)}).json()["id"]
    by_file = do("POST", "/drafts", {"text": "Nothing named here.", "asset_ids": [up("FoldAtlas_demo.png")]})
    by_word = do("POST", "/drafts", {"text": "Meet Fold Atlas, not Kettle."})
    other = do("POST", "/drafts", {"text": "A fold in an atlas."})
    assert by_file["app"] is None
    a = do("POST", "/apps", {"name": " Fold  Atlas "})
    assert a["name"] == "Fold Atlas" and a["icon"] is None
    named = {d["id"]: d["app"] and d["app"]["name"] for d in do("GET", "/drafts")["drafts"]}
    assert named == {by_file["id"]: "Fold Atlas", by_word["id"]: "Fold Atlas", other["id"]: None}
    assert by_file["media"][0]["thumb"] and by_file["media"][0]["kind"] == "image"
    do("POST", "/apps", {"name": "fold-atlas"}, 409)
    assert do("PATCH", f"/drafts/{other['id']}", {"app": "Kettle"})["app"]["name"] == "Kettle"
    assert do("PATCH", f"/drafts/{by_word['id']}", {"app_id": None})["app"] is None
    assert do("PATCH", f"/drafts/{by_word['id']}", {"text": "Fold Atlas again"})["app"] is None  # a choice is kept
    assert [(x["name"], x["drafts"]) for x in do("GET", "/apps")["apps"]] == [("Fold Atlas", 1), ("Kettle", 1)]
    do("DELETE", f"/apps/{a['id']}")
    assert do("GET", f"/drafts/{by_file['id']}")["app"] is None
    do("POST", f"/activity/{do('GET', '/activity')['activity'][0]['id']}/undo")
    assert do("GET", f"/drafts/{by_file['id']}")["app"]["name"] == "Fold Atlas"


def test_an_icon_is_square_and_stays_out_of_media(do, client):
    out = io.BytesIO()
    Image.new("RGBA", (300, 200), "#EDE35B").save(out, "PNG")
    a = do("POST", "/apps", {"name": "Kettle"})
    r = client.post(API + f"/apps/{a['id']}/icon", files={"file": ("k.png", out.getvalue())})
    assert r.status_code == 200, r.text
    got = client.get(r.json()["icon"])
    assert Image.open(io.BytesIO(got.content)).size == (256, 256)
    assert do("GET", "/assets")["assets"] == []
    assert client.post(API + f"/apps/{a['id']}/icon", files={"file": ("k.png", b"no")}).status_code == 400


@needs_ffmpeg
def test_a_video_shows_more_than_its_black_first_frame(do, client, app, tmp_path):
    a = client.post(API + "/assets", files={"file": ("walk.mp4", film(tmp_path / "walk.mp4"))}).json()
    light = lambda: sum(Image.open(io.BytesIO(client.get(a["thumb"]).content)).convert("L").resize((1, 1)).getdata())
    assert light() > 40 and a["preview"] is None
    assert client.get(API + f"/assets/{a['id']}/preview").status_code == 404
    assert assets.refresh(app.state.mill) == 1 and assets.refresh(app.state.mill) == 0
    a = do("GET", f"/assets/{a['id']}")
    clip = client.get(a["preview"])
    assert clip.headers["content-type"] == "video/mp4" and clip.content[4:8] == b"ftyp"
    d = do("POST", "/drafts", {"text": "A walk", "asset_ids": [a["id"]]})
    assert d["media"][0]["preview"] == a["preview"] and d["media"][0]["duration"] == pytest.approx(10, abs=0.2)
    do("POST", f"/assets/{a['id']}/still", {"at": 0.2})
    assert light() < 5
    do("POST", f"/assets/{a['id']}/still", {"at": 99}, 400)


@needs_ffmpeg
def test_a_still_from_an_older_version_is_made_again(client, app, tmp_path):
    a = client.post(API + "/assets", files={"file": ("walk.mp4", film(tmp_path / "walk.mp4", 4))}).json()
    s = app.state.mill
    row = s.get("assets", a["id"])
    Image.new("RGB", (64, 36)).save(s.data / "assets" / (row["_path"] + ".webp"))
    s.put("assets", dict(_look=0), a["id"])
    before = s.times("assets", a["id"])
    assert assets.refresh(s, 1) == 1 and s.get("assets", a["id"])["_look"] == looks.LOOK
    assert s.times("assets", a["id"]) == before  # nobody changed it
    assert looks.interest(s.data / "assets" / (row["_path"] + ".webp")) > 1


def test_agents_name_the_app(client, app):
    from hookmill_server.mcp_tools import Caller, Tools

    raw = client.post(API + "/keys", json={"name": "claude-code"}).json()["token"]
    caller = Caller(app.state.auth.check(raw)[1], "http://my-server")
    call = lambda name, **args: Tools(app).call(caller, name, args)
    d = call("create_draft", text="Tea in three minutes.", app="Kettle", notes="Why: short.")
    assert d["app"]["name"] == "Kettle" and d["notes"] == "Why: short."
    assert [a["name"] for a in call("list_apps")["apps"]] == ["Kettle"]
    assert call("trash_drafts", ids=[d["id"]])["drafts"] and call("list_drafts")["drafts"] == []
    assert len(call("list_drafts", trash=True)["drafts"]) == 1
    assert call("restore_drafts", ids=[d["id"]])["drafts"][0]["deleted_at"] is None
