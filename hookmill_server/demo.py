"""A disposable studio with an in-process Daytrail HTTP source and a working media order."""

import asyncio
import io
import math
import os
import shutil
import subprocess
import tempfile
import time
from concurrent.futures import ThreadPoolExecutor
from datetime import date, timedelta
from pathlib import Path

import httpx
from fastapi import FastAPI, Request, Response
from fastapi.testclient import TestClient
from PIL import Image, ImageDraw, ImageFont

from .ai import templates
from .assets import refresh, upload
from .db import SYSTEM, iso
from .demo_art import APPS, film, slide, tile
from .store import now, today

PROJECTS = ("Fold Atlas", "Paper Signal", "Windowbox")
KEY = "dtk_fictional_demo_read"
EMAIL = "demo@example.com"
PASSWORD = "demo-password-1"


def poster(index=0):
    """A topographic field print for the demo's imaginary walking atlas."""
    palettes = [
        ("#24272a", "#b4b9bb", "#EDE35B"),
        ("#343833", "#afb7a8", "#e8e3d4"),
        ("#464340", "#d0c8b9", "#c3c4a6"),
    ]
    bg, ink, accent = palettes[index % 3]
    im = Image.new("RGB", (960, 540), bg)
    d = ImageDraw.Draw(im)
    for x in range(0, 960, 40):
        d.line((x, 0, x, 540), fill="#414443")
    for y in range(0, 540, 40):
        d.line((0, y, 960, y), fill="#414443")
    for j in range(46):
        radius = 10 + j * 9
        points = []
        for i in range(241):
            a = 2 * math.pi * i / 240
            r = radius * (1 + 0.15 * math.sin(3 * a + index) + 0.075 * math.cos(5 * a - radius / 150))
            points.append((530 + 1.45 * r * math.cos(a), 240 + r * math.sin(a)))
        d.line(points, fill=ink, width=1 if j % 4 else 2)
    d.line(
        [(90, 380), (204, 350), (290, 370), (420, 298), (532, 296), (625, 189), (740, 166), (796, 104)],
        fill=accent,
        width=7,
    )
    for x, y in ((90, 380), (796, 104)):
        d.ellipse((x - 9, y - 9, x + 9, y + 9), fill=accent, outline=bg, width=3)
    d.rectangle((0, 432, 960, 540), fill=bg)
    d.text((32, 452), PROJECTS[index % 3].upper(), font=ImageFont.load_default(size=43), fill="#efeee7")
    d.text(
        (720, 468),
        "FIELD STUDY  /  0" + str(index % 3 + 1),
        font=ImageFont.load_default(size=18),
        fill=accent,
    )
    buf = io.BytesIO()
    im.save(buf, "PNG")
    return buf.getvalue()


def stub():
    app = FastAPI()
    pics = [poster(i) for i in range(3)]

    @app.get("/api/v1/digest")
    def digest(r: Request):
        if r.headers.get("authorization") != "Bearer " + KEY:
            return Response(status_code=401)
        start = date.fromisoformat(r.query_params["from"])
        end = date.fromisoformat(r.query_params["to"])
        days = []
        while start <= end:
            day = start.isoformat()
            i = (date.fromisoformat(today()) - start).days % 3
            project = PROJECTS[i]
            headline = (
                "A map that fits in a pocket",
                "A quieter notification tray",
                "A window onto the build",
            )[i]
            story = (
                "Fold Atlas now exports a walking route as a folded field print. I tested three contour weights and kept the thinnest.",
                "Paper Signal groups the daily notices into one digest. The preview now uses the same layout as the export.",
                "I added a side-by-side preview to Windowbox and recorded a short walkthrough.",
            )[i]
            days.append(
                dict(
                    day=day,
                    headline=headline,
                    story=story,
                    stats={"exports": 3},
                    projects=[dict(name=project, summary=story)],
                    artefacts=[
                        dict(
                            id="print-" + day,
                            name=project + " field print",
                            project=project,
                            kind="image",
                            subkind="poster",
                            made_by="builder",
                            meta=dict(width=960, height=540),
                            thumb_url=f"/thumb/{i}",
                        )
                    ],
                    commits=[
                        dict(
                            project=project,
                            subject="Match preview spacing to the export",
                            at=day + "T14:00:00Z",
                        )
                    ],
                    sessions=[dict(agent="editor", project=project, title="Review the final print")],
                    entries=[
                        dict(title="Print test", details="The fine contour lines held up at pocket size.")
                    ],
                )
            )
            start += timedelta(days=1)
        return {"from": r.query_params["from"], "to": r.query_params["to"], "days": days}

    @app.get("/thumb/{index}")
    def thumb(index: int, r: Request):
        return (
            Response(pics[index % 3], media_type="image/png")
            if r.headers.get("authorization") == "Bearer " + KEY
            else Response(status_code=401)
        )

    return app


def transport(app):
    client = TestClient(app)

    def handle(req):
        r = client.request(req.method, req.url.raw_path.decode(), headers=dict(req.headers))
        return httpx.Response(r.status_code, headers=r.headers, content=r.content)

    return httpx.MockTransport(handle)


# app, days until it is planned (None: not planned), status, media, text
POSTS = [
    ("Tidebook", None, "draft", "film", "My daughter asks one question all summer: when does the sand come back?\n\nSo I built Tidebook. One beach, one page, the next low tide in big numbers.\n\nhttps://example.com/tidebook"),
    ("Kettle", 1, "ready", "film", "Four minutes ruins green tea. I know because I did it for ten years.\n\nKettle knows 40 teas and rings once. That's the whole app."),
    ("Nightjar", None, "draft", "film", "Something sang outside my window at 3 a.m. and I wanted a name for it.\n\nNightjar listens all night and shows me who came by. It runs on a phone I'd retired."),
    ("Windowbox", 2, "ready", "film", "I've killed eleven basil plants. The twelfth has a page with its own photos, and it's 4 cm taller than on Monday."),
    ("Paper Signal", None, "draft", "film", "Ninety notifications a day, and three of them mattered.\n\nPaper Signal prints them on one page at five. I read it with a coffee and then it's over."),
    ("Fold Atlas", 4, "draft", "pictures", "Three contour weights on a pocket map. The thinnest one made the cut."),
    ("Kettle", None, "draft", "picture", "A timer that rings once. If you missed it, the tea is already your problem."),
    ("Fold Atlas", -1, "posted", "film", "I drew a walk on a screen, printed it on one sheet and folded it eight times. It fits behind my phone."),
    ("Windowbox", -2, "posted", "picture", "Day 12. Two new leaves, one photo each."),
    ("Paper Signal", -3, "posted", "picture", "Yesterday's page had four lines on it. Best day this month."),
]


def simulated_claim():
    interval = float(os.getenv("HOOKMILL_DEMO_TICK", "20"))
    expiry = time.time() + (max(120, interval * 2) if interval > 0 else 365 * 86400)
    return dict(
        _owner=-1,
        _lease="demo",
        _expiry=expiry,
        lease_until=iso(expiry),
        attempts=1,
        runner="Studio runner",
        _agents=["codex"],
    )


def seed(app):
    s = app.state.mill
    app.state.auth.register(EMAIL, PASSWORD, "Studio")
    app.state.sources.transport = transport(stub())
    source = app.state.sources.save(SYSTEM, dict(name="Field journal", url="http://my-server", key=KEY))
    app.state.sources.sync(
        SYSTEM, source["id"], start=(date.fromisoformat(today()) - timedelta(days=20)).isoformat()
    )
    images = [upload(s, SYSTEM, f"field-print-{i + 1}.png", io.BytesIO(poster(i)))["id"] for i in range(3)]
    video = None
    if shutil.which("ffmpeg") and shutil.which("ffprobe"):
        p = s.data / "contour-study.mp4"
        subprocess.run(
            [
                "ffmpeg",
                "-loglevel",
                "error",
                "-nostdin",
                "-y",
                "-loop",
                "1",
                "-i",
                str(s.data / "assets" / s.get("assets", images[0])["_path"]),
                "-t",
                "2",
                "-vf",
                "scale=480:270",
                "-r",
                "12",
                "-pix_fmt",
                "yuv420p",
                "-c:v",
                "libx264",
                str(p),
            ],
            check=True,
            timeout=30,
        )
        with p.open("rb") as f:
            video = upload(s, SYSTEM, p.name, f)["id"]
        p.unlink()
    material = s.listing("material", day=today())
    story = next(m for m in material if m["kind"] == "day")
    art = next(m for m in material if m["kind"] == "artifact")
    s.put("material", dict(asset_ids=[images[0]]), art["id"])
    for i, idea in enumerate(templates([story, art], 4, None)):
        idea.update(
            text=[
                "I tried three contour weights on a pocket map. The thinnest one made the cut.",
                "Today's build fits on a folded sheet of paper.",
                "Three line weights. One pocket map.",
                "The preview and the field print finally agree.",
            ][i],
            why=[
                "A small decision with a visible result.",
                "The print gives the launch a concrete hook.",
                "The test has a number worth sharing.",
                "A detail from the export work.",
            ][i],
            material_ids=[story["id"], art["id"]],
        )
        s.put("suggestions", dict(idea, day=today(), status="new", created_at=now(), model="template"))
    for i, status in enumerate(("draft", "ready", "posted", "skipped", "posted", "ready")):
        day = (date.fromisoformat(today()) + timedelta(days=i - 2)).isoformat()
        d = s.draft(
            SYSTEM,
            dict(
                text=[
                    "I printed the route and took it outside.",
                    "The pocket map is ready for a walk.",
                    "I kept the fine lines.",
                    "First take of the print test.",
                    "A new field study from Paper Signal.",
                    "One last look at the walking route.",
                ][i],
                planned_for=day,
                status=status,
                material_ids=[story["id"]],
                asset_ids=[video] if i == 1 and video else [images[i % 3]],
            ),
        )
        if i == 4:
            s.put(
                "drafts",
                dict(posted_at=(date.fromisoformat(today()) - timedelta(days=1)).isoformat() + "T12:00:00Z"),
                d["id"],
            )
    seed_posts(s)
    for i, status in enumerate(("done", "failed", "cancelled", "taken", "working", "queued")):
        o = s.queue(
            SYSTEM,
            ("poster", "clip", "card", "banner", "clip", "poster")[i],
            (
                "Pocket field print",
                "Contour motion test",
                "Pocket map card",
                "Field journal header",
                "A walk through Fold Atlas",
                "Today's progress poster",
            )[i],
            "Use the field print and the journal entry. Keep the contour lines legible.",
            [art["id"], story["id"]],
            dict(size="vertical" if i == 4 else "x-post"),
        )
        values = dict(
            status=status,
            notes=[
                dict(at=now(), text="Brief received."),
                dict(at=now(), text="Preparing the contour artwork."),
            ],
        )
        if status in ("taken", "working"):
            values.update(simulated_claim())
        elif status != "queued":
            values.update(
                finished_at=now(),
                summary="Field print delivered." if i == 0 else "",
                error="Render interrupted." if i == 1 else "",
            )
        if status == "done":
            values.update(outputs=[images[0]], draft_id=1)
            s.put("assets", dict(source="order", order_id=o["id"]), images[0])
            s.put("drafts", dict(order_id=o["id"]), 1)
        s.put("orders", values, o["id"])
    s.heartbeat("Studio runner", ["codex"])


def seed_posts(s):
    """The made-up apps, with an icon, a film and posts each."""
    media, films = {}, bool(shutil.which("ffmpeg") and shutil.which("ffprobe"))
    with tempfile.TemporaryDirectory(dir=s.data) as tmp:
        if films:
            with ThreadPoolExecutor(3) as pool:
                list(pool.map(lambda n: film(n, Path(tmp) / (n.replace(" ", "") + "_demo.mp4")), APPS))
        for name in APPS:
            icon = io.BytesIO()
            tile(name).save(icon, "PNG")
            icon.seek(0)
            s.app_icon(SYSTEM, s.app(SYSTEM, dict(name=name))["id"], icon)
            plain = name.replace(" ", "")
            for i in range(3):
                shot = io.BytesIO()
                slide(name, i).save(shot, "PNG")
                shot.seek(0)
                media.setdefault((name, "pictures"), []).append(upload(s, SYSTEM, f"{plain}-{i + 1}.png", shot)["id"])
            media[name, "picture"] = media[name, "pictures"][1:2]
            if films:
                path = Path(tmp) / f"{plain}_demo.mp4"
                with path.open("rb") as f:
                    media[name, "film"] = [upload(s, SYSTEM, path.name, f)["id"]]
    if films:
        refresh(s)
    names = ("Fold Atlas", "Fold Atlas", "Windowbox", "Paper Signal", "Paper Signal", "Fold Atlas")
    for d, name in zip(reversed(s.rows("drafts")), names):
        s.draft(SYSTEM, dict(app=name), d["id"])
    start = date.fromisoformat(today())
    for name, days, status, kind, text in reversed(POSTS):
        when = None if days is None else (start + timedelta(days=days)).isoformat()
        d = s.draft(
            SYSTEM,
            dict(
                text=text,
                status=status,
                app=name,
                planned_for=when,
                asset_ids=media.get((name, kind)) or media[name, "picture"],
                notes="Why this one: it starts with the problem, not with the app." if status != "posted" else "",
            ),
        )
        if status == "posted":
            s.put("drafts", dict(posted_at=when + "T12:00:00Z"), d["id"])


async def tick(app):
    interval = float(os.getenv("HOOKMILL_DEMO_TICK", "20"))
    if interval <= 0:
        return
    s = app.state.mill
    n = 0
    while True:
        await asyncio.sleep(interval)
        active = [r for r in s.rows("orders") if r["_owner"] == -1 and r["status"] in ("taken", "working")]
        if not active:
            # Start a staged brief without consuming an order queued by a visitor.
            with s.change(SYSTEM, "order.take"):
                o = s.queue(
                    SYSTEM,
                    "poster",
                    "Field print study",
                    "Draw a pocket map from the latest field notes.",
                    material_ids=[m["id"] for m in s.listing("material", day=today(), kind="artifact")],
                    spec={"size": "square"},
                )
                active = [s.put("orders", dict(status="taken", **simulated_claim()), o["id"])]
                s.event("order.taken", o["id"])
        # Keep the second staged claim alive while the first render advances.
        for r in active:
            s.put(
                "orders",
                dict(
                    _expiry=time.time() + max(120, 2 * interval),
                    lease_until=iso(time.time() + max(120, 2 * interval)),
                ),
                r["id"],
            )
        r = active[0]
        s.note(
            SYSTEM,
            r["id"],
            -1,
            "demo",
            ["Checking the frame spacing.", "Rendering the field print.", "Reviewing the final frame."][
                n % 3
            ],
        )
        if n % 4 == 3:
            upload(
                s,
                SYSTEM,
                "field-study.png",
                io.BytesIO(poster(n)),
                "order",
                r["id"],
                lambda: s.claim(r["id"], -1, "demo"),
            )
            s.finish(SYSTEM, r["id"], -1, "demo", True, "Field study delivered.")
        n += 1


def run_demo(host, port):
    import uvicorn

    from .app import create_app
    from .config import Settings

    with tempfile.TemporaryDirectory(prefix="hookmill-demo-") as tmp:
        app = create_app(Settings(data=Path(tmp), port=port, ai=False, demo=True))
        seed(app)
        print("Hookmill demo: demo@example.com / demo-password-1", flush=True)
        uvicorn.run(app, host=host, port=port, access_log=False)
    return 0
