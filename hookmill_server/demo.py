"""A disposable studio with an in-process Daytrail HTTP source and a working media order."""

import asyncio
import io
import math
import os
import shutil
import subprocess
import tempfile
import time
from datetime import date, timedelta
from pathlib import Path

import httpx
from fastapi import FastAPI, Request, Response
from fastapi.testclient import TestClient
from PIL import Image, ImageDraw, ImageFont

from .ai import templates
from .assets import upload
from .db import SYSTEM, iso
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
