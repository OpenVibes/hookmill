import asyncio
import shutil
from contextlib import suppress

from hookmill_server.demo import seed, tick


def test_demo_seed_and_ticker(app, monkeypatch):
    monkeypatch.setenv("HOOKMILL_DEMO_TICK", "0.02")
    seed(app)
    s = app.state.mill
    assert len(s.listing("material", kind="day")) == 21
    assert {d["status"] for d in s.rows("drafts")} == {"draft", "ready", "posted", "skipped"}
    assert {o["status"] for o in s.rows("orders")} == {
        "queued",
        "taken",
        "working",
        "done",
        "failed",
        "cancelled",
    }
    assert all(s.listing("assets", order_id=o["id"]) for o in s.listing("orders", status="done"))
    if shutil.which("ffmpeg") and shutil.which("ffprobe"):
        assert s.listing("assets", kind="video")[0]["duration"] > 0

    async def advance():
        task = asyncio.create_task(tick(app))
        try:
            for _ in range(200):
                await asyncio.sleep(0.02)
                if len(s.listing("orders", status="done")) > 1:
                    return
            raise AssertionError("Ticker did not deliver a new order")
        finally:
            task.cancel()
            with suppress(asyncio.CancelledError):
                await task

    asyncio.run(advance())
    latest = s.listing("orders", status="done")[0]
    assert latest["outputs"] and latest["draft_id"]
