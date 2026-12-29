import asyncio
import json
import tempfile
import time
from typing import Annotated

from cryptography.fernet import InvalidToken
from fastapi import APIRouter, File, Form, Query, Request, UploadFile
from fastapi.responses import FileResponse, StreamingResponse
from starlette.concurrency import run_in_threadpool

from . import assets
from .db import Actor, Conflict, Forbidden, NotFound, TooLarge, Unauthorized, iso
from .deps import current, need_full, need_owner
from .models import (
    AppInput,
    DraftInput,
    Finish,
    Generate,
    Ids,
    Index,
    MaterialInput,
    Moment,
    Note,
    OrderInput,
    SettingsPatch,
    SourceInput,
    SourcePatch,
    Take,
    VoicePatch,
)
from .store import clean

router = APIRouter(prefix="/api/v1")
# Pictures in lists are asked for again and again; a browser may keep them for a while.
SOON = {"Cache-Control": "private, max-age=600", "X-Content-Type-Options": "nosniff"}
# A time range, in the words of docs/CHANGES.md.
From = Annotated[str, Query(alias="from")]


def mill(r):
    return r.app.state.mill


def reader(r):
    current(r)
    return mill(r)


def worker(r):
    c = need_full(r)
    if c.token["kind"] != "key":
        raise Forbidden("Use a full runner API key.")
    return c


def claim_args(r):
    return worker(r).token["id"], r.headers.get("X-Hookmill-Lease", "")


@router.get("/today")
def today(r: Request, day: str | None = None):
    return reader(r).dayboard(day)


@router.get("/calendar")
def calendar(r: Request, month: str | None = None):
    return reader(r).calendar(month)


@router.get("/voice")
def voice(r: Request):
    return clean(reader(r).get("voice", 1))


@router.patch("/voice")
def edit_voice(body: VoicePatch, r: Request):
    s = mill(r)
    with s.change(need_full(r).actor, "voice.edit"):
        result = s.put("voice", body.model_dump(exclude_unset=True), 1)
        s.event("voice.changed", 1)
        return result


@router.get("/settings")
def settings(r: Request):
    return reader(r).prefs()


@router.patch("/settings")
def edit_settings(body: SettingsPatch, r: Request):
    s = mill(r)
    with s.change(need_full(r).actor, "settings.edit"):
        s.put("settings", body.model_dump(exclude_unset=True), 1)
    s.tidy()
    return s.prefs()


@router.get("/runners")
def runners(r: Request):
    return {"runners": reader(r).runners()}


@router.get("/activity")
def activity(r: Request, from_: From = "", to: str = ""):
    return {"activity": reader(r).activity(from_, to)}


@router.get("/changes")
def changes(
    r: Request, from_: From = "", to: str = "", kinds: str = "", actor: str = "", limit: int = 50, cursor: str = ""
):
    """What was made, changed or deleted, newest first: docs/CHANGES.md."""
    return reader(r).changes(from_, to, kinds, actor, limit, cursor)


@router.post("/activity/{id}/undo")
def undo(id: int, r: Request):
    actor = need_full(r).actor
    row = mill(r).db.one("SELECT action FROM activity WHERE id=?", (id,))
    if row and row["action"].startswith("source."):
        need_owner(r)
    mill(r).undo(id, actor)
    return {"ok": True}


@router.get("/sources")
def sources(r: Request):
    return {"sources": reader(r).listing("sources")}


@router.post("/sources")
def add_source(body: SourceInput, r: Request):
    return r.app.state.sources.save(need_owner(r).actor, body.model_dump())


@router.patch("/sources/{id}")
def edit_source(id: int, body: SourcePatch, r: Request):
    return r.app.state.sources.save(need_owner(r).actor, body.model_dump(exclude_unset=True), id)


@router.post("/sources/{id}/test")
def test_source(id: int, r: Request):
    return r.app.state.sources.sync(need_owner(r).actor, id, test=True)


@router.post("/sources/{id}/sync")
def sync(id: int, r: Request):
    return r.app.state.sources.sync(need_owner(r).actor, id)


@router.get("/material")
def material(r: Request):
    filters = {
        k: v
        for k, v in r.query_params.items()
        if k in ("kind", "source_id", "day", "from", "to", "by", "project", "q")
    }
    return {"material": reader(r).listing("material", **filters)}


@router.post("/material")
def add_material(body: MaterialInput, r: Request):
    return mill(r).material(need_full(r).actor, **body.model_dump())


@router.post("/material/upload")
def upload_material(
    r: Request,
    file: UploadFile = File(...),
    day: str = Form(""),
    title: str = Form(""),
    project: str = Form(""),
):
    s = mill(r)
    actor = need_full(r).actor
    with s.change(actor, "material.upload"):
        a = assets.upload(s, actor, file.filename, file.file, "material")
        return s.material(actor, title or a["name"], "", day, project, "upload", [a["id"]])


@router.get("/material/{id}/thumb")
def material_thumb(id: int, r: Request):
    row = reader(r).get("material", id)
    if not row.get("_thumb_file"):
        raise NotFound("No thumbnail.")
    return FileResponse(mill(r).data / "thumbs" / row["_thumb_file"], media_type="image/webp")


@router.get("/suggestions")
def suggestions(
    r: Request, day: str = "", status: str = "", from_: From = "", to: str = "", by: str = ""
):
    when = {"from": from_, "to": to, "by": by}
    return {"suggestions": reader(r).listing("suggestions", when, day=day, status=status)}


@router.post("/suggestions/generate", status_code=202)
def generate(body: Generate, r: Request):
    return r.app.state.ai.generate(need_full(r).actor, **body.model_dump(by_alias=True))


@router.get("/suggestions/jobs/{id}")
def job(id: int, r: Request):
    return reader(r).get("jobs", id)


@router.post("/suggestions/{id}/keep")
def keep(id: int, r: Request):
    return mill(r).keep(need_full(r).actor, id)


@router.post("/suggestions/{id}/dismiss")
def dismiss(id: int, r: Request):
    s = mill(r)
    with s.change(need_full(r).actor, "suggestion.dismiss"):
        return s.put("suggestions", dict(status="dismissed"), id)


@router.get("/drafts")
def drafts(
    r: Request, status: str = "", from_: From = "", to: str = "", by: str = "", trash: bool = False, app_id: int | None = None
):
    when = {"from": from_, "to": to, "by": by}
    return {"drafts": reader(r).listing("drafts", when, status=status, trash=trash, app_id=app_id)}


@router.post("/drafts/trash")
def trash(body: Ids, r: Request):
    return {"drafts": mill(r).trash(need_full(r).actor, body.ids)}


@router.post("/drafts/untrash")
def untrash(body: Ids, r: Request):
    return {"drafts": mill(r).untrash(need_full(r).actor, body.ids)}


@router.post("/drafts/purge")
def purge(body: Ids, r: Request):
    return {"count": mill(r).purge(need_full(r).actor, body.ids)}


@router.get("/apps")
def apps(r: Request):
    return {"apps": reader(r).apps()}


@router.post("/apps")
def add_app(body: AppInput, r: Request):
    return mill(r).app(need_full(r).actor, body.model_dump())


@router.patch("/apps/{id}")
def edit_app(id: int, body: AppInput, r: Request):
    return mill(r).app(need_full(r).actor, body.model_dump(), id)


@router.delete("/apps/{id}")
def drop_app(id: int, r: Request):
    mill(r).drop_app(need_full(r).actor, id)
    return {"ok": True}


@router.post("/apps/{id}/icon")
def set_icon(id: int, r: Request, file: UploadFile = File(...)):
    return mill(r).app_icon(need_full(r).actor, id, file.file)


@router.get("/apps/{id}/icon")
def app_icon(id: int, r: Request):
    s = reader(r)
    icon = s.get("apps", id)["icon_asset_id"]
    if not icon:
        raise NotFound("No icon.")
    return FileResponse(s.data / "assets" / s.get("assets", icon)["_path"], media_type="image/png", headers=SOON)


@router.get("/drafts/{id}")
def draft(id: int, r: Request):
    s = reader(r)
    return s.public("drafts", s.get("drafts", id))


@router.post("/drafts")
def add_draft(body: DraftInput, r: Request):
    return mill(r).draft(need_full(r).actor, body.model_dump(exclude_unset=True))


@router.patch("/drafts/{id}")
def edit_draft(id: int, body: DraftInput, r: Request):
    return mill(r).draft(need_full(r).actor, body.model_dump(exclude_unset=True), id)


@router.post("/drafts/{id}/restore")
def restore(id: int, body: Index, r: Request):
    return mill(r).restore(need_full(r).actor, id, body.index)


@router.get("/assets")
def list_assets(
    r: Request, kind: str = "", order_id: int | None = None, from_: From = "", to: str = "", by: str = ""
):
    when = {"from": from_, "to": to, "by": by}
    return {"assets": reader(r).listing("assets", when, kind=kind, order_id=order_id)}


@router.get("/assets/{id}")
def asset(id: int, r: Request):
    s = reader(r)
    return s.public("assets", s.get("assets", id))


@router.post("/assets")
def upload(r: Request, file: UploadFile = File(...)):
    return assets.upload(mill(r), need_full(r).actor, file.filename, file.file)


@router.get("/assets/{id}/signed")
def signed(id: int, r: Request):
    s = reader(r)
    s.get("assets", id)
    sig = s.fernet.encrypt(f"asset:{id}".encode()).decode()
    return dict(url=f"/api/v1/assets/{id}/download?sig={sig}", expires_at=iso(time.time() + 600))


def download_file(r, id, sig, thumb):
    s = mill(r)
    if sig:
        try:
            if s.fernet.decrypt(sig.encode(), ttl=600) != f"asset:{id}".encode():
                raise InvalidToken()
        except InvalidToken:
            raise Unauthorized("Invalid or expired link.")
    else:
        current(r)
    row = s.get("assets", id)
    if thumb and not row["thumb"]:
        raise NotFound("No thumbnail.")
    return FileResponse(
        s.data / "assets" / (row["_path"] + (".webp" if thumb else "")),
        media_type="image/webp" if thumb else row["mime"],
        filename=None if thumb else row["name"],
        content_disposition_type="inline" if row["kind"] in ("image", "audio", "video") else "attachment",
        headers=SOON if thumb else {"Cache-Control": "private, no-store", "X-Content-Type-Options": "nosniff"},
    )


@router.get("/assets/{id}/download")
def download(id: int, r: Request, sig: str = ""):
    return download_file(r, id, sig, False)


@router.get("/assets/{id}/thumb")
def thumb(id: int, r: Request, sig: str = ""):
    return download_file(r, id, sig, True)


@router.get("/assets/{id}/preview")
def preview(id: int, r: Request):
    s = reader(r)
    row = s.get("assets", id)
    if not row.get("_clip"):
        raise NotFound("No preview yet.")
    return FileResponse(s.data / "assets" / assets.clip_name(row["_path"]), media_type="video/mp4", headers=SOON)


@router.post("/assets/{id}/still")
def still(id: int, body: Moment, r: Request):
    return assets.set_still(mill(r), need_full(r).actor, id, body.at)


@router.get("/orders")
def orders(r: Request, status: str = "", from_: From = "", to: str = "", by: str = ""):
    return {"orders": reader(r).listing("orders", {"from": from_, "to": to, "by": by}, status=status)}


@router.get("/orders/{id}")
def order(id: int, r: Request):
    s = reader(r)
    return s.public("orders", s.get("orders", id))


@router.post("/orders")
def queue(body: OrderInput, r: Request):
    return mill(r).queue(need_full(r).actor, **body.model_dump(exclude_none=True))


@router.post("/orders/{id}/cancel")
def cancel(id: int, r: Request):
    return mill(r).cancel(need_full(r).actor, id)


@router.post("/orders/{id}/rerun")
def rerun(id: int, r: Request):
    return mill(r).rerun(need_full(r).actor, id)


@router.post("/runner/next")
def take(body: Take, r: Request):
    c = worker(r)
    return mill(r).take(c.actor, c.token["id"], body.agents, body.name)


@router.post("/runner/orders/{id}/renew")
def renew(id: int, r: Request):
    return mill(r).renew(id, *claim_args(r))


@router.post("/runner/orders/{id}/notes")
def note(id: int, body: Note, r: Request):
    return mill(r).note(worker(r).actor, id, *claim_args(r), body.text)


@router.post("/runner/orders/{id}/assets")
def order_asset(id: int, r: Request, file: UploadFile = File(...)):
    s = mill(r)
    owner, lease = claim_args(r)
    s.claim(id, owner, lease)
    return assets.upload(
        s, worker(r).actor, file.filename, file.file, "order", id, lambda: s.claim(id, owner, lease)
    )


@router.post("/runner/orders/{id}/finish")
def finish(id: int, body: Finish, r: Request):
    return mill(r).finish(worker(r).actor, id, *claim_args(r), **body.model_dump())


@router.put("/uploads/{token}")
async def capability(token: str, r: Request):
    s = mill(r)

    def ticket():
        row = s.db.one(
            "SELECT u.*,t.name AS who FROM uploads u JOIN tokens t ON t.id=u.owner WHERE token=? AND expires>?",
            (token, time.time()),
        )
        if not row:
            raise Unauthorized("Expired or unknown upload.")
        if row["asset_id"]:
            raise Conflict("Upload already used.")
        return row

    ticket()
    if "content-length" not in r.headers:
        from fastapi import HTTPException

        raise HTTPException(411, "Send a Content-Length.")
    with tempfile.TemporaryFile(dir=s.data) as f:
        async for chunk in r.stream():
            if f.tell() + len(chunk) > s.config.max_upload_mb << 20:
                raise TooLarge("File exceeds the upload limit.")
            f.write(chunk)
        f.seek(0)

        def commit():
            with s.db.tx():
                u = ticket()
                oid = u["order_id"]
                check = lambda: s.claim(oid, u["owner"], u["lease"])
                asset = assets.upload(
                    s,
                    Actor(u["who"], "mcp"),
                    u["name"],
                    f,
                    "order" if oid else "upload",
                    oid,
                    check if oid else None,
                )
                s.db.x("UPDATE uploads SET asset_id=? WHERE token=?", (asset["id"], token))
                return asset

        return await run_in_threadpool(commit)


@router.get("/stream")
async def stream(r: Request):
    current(r)
    bus = r.app.state.bus

    async def events():
        q = bus.subscribe()
        try:
            yield ": connected\n\n"
            while True:
                try:
                    e = await asyncio.wait_for(q.get(), 15)
                    yield "data: " + json.dumps(e) + "\n\n"
                except asyncio.TimeoutError:
                    yield ": keep-alive\n\n"
        finally:
            bus.unsubscribe(q)

    return StreamingResponse(
        events(),
        media_type="text/event-stream",
        headers={"Cache-Control": "no-cache", "X-Accel-Buffering": "no"},
    )
