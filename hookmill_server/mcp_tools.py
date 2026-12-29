"""Authenticated streamable HTTP tools sharing the editor and runner transactions."""

import asyncio
import contextvars
import secrets
import shlex
import time
from dataclasses import dataclass

from mcp import types
from mcp.server.fastmcp import FastMCP
from mcp.server.transport_security import TransportSecuritySettings
from pydantic import Field
from starlette.requests import Request
from starlette.responses import JSONResponse

from .assets import filename
from .db import Actor, Conflict, Forbidden, Invalid
from .mcp_from import RANGE_SENTENCE, By, From, To
from .models import DraftInput, Generate, Input, MaterialInput


class Range(Input):
    from_: From = Field("", alias="from")
    to: To = ""
    by: By = ""


class ChangesFilter(Input):
    from_: From = Field("", alias="from")
    to: To = ""
    kinds: list[str] = Field(default_factory=list, description='For example ["draft"], ["order.failed"].')
    actor: str = Field("", description="me, agent, app, or a name.")
    limit: int = Field(50, description="How many, at most 200.")
    cursor: str = Field("", description="next_cursor of the last answer, for the next page.")


class MaterialFilter(Input):
    day: str | None = None
    from_: str | None = Field(None, alias="from")
    to: str | None = None
    kind: str | None = None
    q: str | None = None
    by: str | None = Field(
        None, description="from and to go by the material's day; created or updated makes them its own times."
    )


class Status(Range):
    status: str | None = None


class Suggestions(Status):
    day: str | None = None


class Drafts(Status):
    trash: bool = Field(False, description="The posts in the trash instead.")


class Which(Input):
    id: int


class SaveApp(Input):
    name: str = Field(description="An app that has this name already is changed, not made twice.")
    icon_asset_id: int | None = Field(None, description="A square picture you uploaded with start_upload.")


class DraftIds(Input):
    ids: list[int]


class AssetFilter(Range):
    kind: str | None = None
    order_id: int | None = None


class CreateDraft(Input):
    text: str
    parts: list[str] = Field(default_factory=list)
    material_ids: list[int] = Field(default_factory=list)
    asset_ids: list[int] = Field(default_factory=list)
    app: str | None = Field(None, description="The app it is about, by name; a new name makes a new app.")
    notes: str = ""
    planned_for: str | None = None


class EditDraft(DraftInput):
    id: int


class Queue(Input):
    kind: str
    title: str
    brief: str
    material_ids: list[int] = Field(default_factory=list)
    size: str | None = None
    seconds: float | None = None
    agent: str = "any"


class Next(Input):
    agents: list[str] = Field(default_factory=lambda: ["codex", "claude"])


class Note(Input):
    id: int
    text: str


class Finish(Input):
    id: int
    summary: str
    draft_text: str = ""


class Upload(Input):
    name: str
    order_id: int | None = None


class Token(Input):
    token: str


READ = {
    "overview": Input,
    "get_voice": Input,
    "get_material": MaterialFilter,
    "list_suggestions": Suggestions,
    "list_drafts": Drafts,
    "list_apps": Input,
    "list_assets": AssetFilter,
    "list_orders": Status,
    "get_order": Which,
    "changes": ChangesFilter,
}
ABOUT = {
    "changes": "What happened in a time range, newest first: material, ideas, drafts, media, orders and sources that "
    "were made, changed or finished, and who did it.",
    "list_apps": "The apps posts can be about, with how many posts each has.",
    "save_app": "Make an app, or give one its icon. Its icon and name stand beside every post about it.",
    "create_draft": "Write a post for review. Say which app it is about, and attach its film or pictures.",
    "trash_drafts": "Move posts to the trash. The owner can take them out again.",
    "restore_drafts": "Take posts back out of the trash.",
}


def split(kw):
    """A tool's time range, and its other arguments."""
    return {k: kw.pop(k) for k in ("from", "to", "by") if k in kw}, kw
WRITE = {
    "add_material": MaterialInput,
    "suggest_posts": Generate,
    "create_draft": CreateDraft,
    "update_draft": EditDraft,
    "trash_drafts": DraftIds,
    "restore_drafts": DraftIds,
    "save_app": SaveApp,
    "queue_order": Queue,
    "next_order": Next,
    "order_note": Note,
    "finish_order": Finish,
    "start_upload": Upload,
    "finish_upload": Token,
}


@dataclass
class Caller:
    token: dict
    base: str

    @property
    def actor(self):
        return Actor(self.token["name"], "mcp")


caller = contextvars.ContextVar("hookmill_caller")


class Tools:
    def __init__(self, app):
        self.app = app
        self.s = app.state.mill

    def call(self, c, name, arguments):
        if name in WRITE and c.token["scope"] != "full":
            raise Forbidden("Use a full API key.")
        model = (READ | WRITE).get(name)
        if not model:
            raise Invalid("Unknown tool.")
        data = model.model_validate(arguments).model_dump(by_alias=True, exclude_unset=True)
        return getattr(self, name)(c, **data)

    def overview(self, c):
        return dict(
            orders=[r for r in self.s.listing("orders") if r["status"] in ("queued", "taken", "working")],
            drafts=self.s.listing("drafts", status="ready"),
            suggestions=self.s.listing("suggestions", status="new"),
            sources=self.s.listing("sources"),
        )

    def get_voice(self, c):
        return self.s.get("voice", 1)

    def get_material(self, c, **kw):
        return dict(material=self.s.listing("material", **kw))

    def list_suggestions(self, c, **kw):
        when, kw = split(kw)
        return dict(suggestions=self.s.listing("suggestions", when, **kw))

    def list_drafts(self, c, **kw):
        when, kw = split(kw)
        return dict(drafts=self.s.listing("drafts", when, **kw))

    def list_assets(self, c, **kw):
        when, kw = split(kw)
        return dict(assets=self.s.listing("assets", when, **kw))

    def list_orders(self, c, **kw):
        when, kw = split(kw)
        return dict(orders=self.s.listing("orders", when, **kw))

    def get_order(self, c, id):
        return self.s.public("orders", self.s.get("orders", id))

    def changes(self, c, to=None, kinds=None, actor=None, limit=50, cursor=None, **kw):
        return self.s.changes(kw.get("from"), to, kinds, actor, limit, cursor)

    def add_material(self, c, **kw):
        return self.s.material(c.actor, kind="agent", **kw)

    def suggest_posts(self, c, **kw):
        return self.app.state.ai.generate(c.actor, **kw)

    def create_draft(self, c, **kw):
        return self.s.draft(c.actor, kw)

    def update_draft(self, c, id, **kw):
        return self.s.draft(c.actor, kw, id)

    def list_apps(self, c):
        return dict(apps=self.s.apps())

    def trash_drafts(self, c, ids):
        return dict(drafts=self.s.trash(c.actor, ids))

    def restore_drafts(self, c, ids):
        return dict(drafts=self.s.untrash(c.actor, ids))

    def save_app(self, c, name, icon_asset_id=None):
        with self.s.change(c.actor, "app.edit"):
            app = self.s.app_named(c.actor, name)
            if icon_asset_id is not None:
                with (self.s.data / "assets" / self.s.get("assets", icon_asset_id)["_path"]).open("rb") as f:
                    self.s.app_icon(c.actor, app["id"], f)
            return self.s.public("apps", self.s.get("apps", app["id"]))

    def queue_order(self, c, size=None, seconds=None, **kw):
        spec = {k: v for k, v in dict(size=size, seconds=seconds).items() if v is not None}
        return self.s.queue(c.actor, **kw, spec=spec)

    def next_order(self, c, agents=None):
        return self.s.take(
            c.actor, c.token["id"], agents if agents is not None else ["codex", "claude"], c.token["name"]
        )

    def lease(self, c, id):
        row = self.s.get("orders", id)
        self.s.claim(id, c.token["id"], row["_lease"])
        return row["_lease"]

    def order_note(self, c, id, text):
        return self.s.note(c.actor, id, c.token["id"], self.lease(c, id), text)

    def finish_order(self, c, id, summary, draft_text=""):
        return self.s.finish(c.actor, id, c.token["id"], self.lease(c, id), True, summary, draft_text)

    def start_upload(self, c, name, order_id=None):
        filename(name)
        lease = self.lease(c, order_id) if order_id else None
        token = secrets.token_urlsafe(32)
        self.s.db.x(
            "INSERT INTO uploads VALUES(?,?,?,?,?,?,NULL)",
            (token, c.token["id"], name, order_id, lease, time.time() + 600),
        )
        url = c.base + "/api/v1/uploads/" + token
        return dict(
            token=token,
            url=url,
            curl="curl --fail --upload-file " + shlex.quote("./" + name) + " " + shlex.quote(url),
        )

    def finish_upload(self, c, token):
        id = self.s.db.val(
            "SELECT asset_id FROM uploads WHERE token=? AND owner=? AND expires>?",
            (token, c.token["id"], time.time()),
        )
        if not id:
            raise Conflict("Upload the file first or start a new upload.")
        return self.s.public("assets", self.s.get("assets", id))


def server(tools, scope):
    m = FastMCP(
        "Hookmill",
        instructions="Read the voice and material first. Drafts and media are for owner review. Say which app a draft is about. " + RANGE_SENTENCE,
        stateless_http=True,
        streamable_http_path="/",
        transport_security=TransportSecuritySettings(enable_dns_rebinding_protection=False),
    )
    models = READ | WRITE if scope == "full" else READ

    @m._mcp_server.list_tools()
    async def list_tools():
        return [
            types.Tool(
                name=name,
                description=ABOUT.get(name) or name.replace("_", " ").capitalize() + " in the Hookmill workspace.",
                inputSchema=cls.model_json_schema(),
            )
            for name, cls in models.items()
        ]

    @m._mcp_server.call_tool()
    async def call(name, arguments):
        return await asyncio.to_thread(tools.call, caller.get(), name, arguments)

    return m


def create_mcp(app):
    t = Tools(app)
    servers = {s: server(t, s) for s in ("full", "read")}
    targets = {s: m.streamable_http_app() for s, m in servers.items()}

    async def asgi(scope, receive, send):
        r = Request(scope)
        auth = r.headers.get("authorization", "")
        got = app.state.auth.check(auth[7:].strip()) if auth.lower().startswith("bearer hmk_") else None
        if not got:
            await JSONResponse({"detail": "Send a Bearer hmk_ key."}, status_code=401)(scope, receive, send)
            return
        reset = caller.set(Caller(got[1], str(r.base_url).rstrip("/")))
        try:
            await targets[got[1]["scope"]](dict(scope, path="/", raw_path=b"/", root_path=""), receive, send)
        finally:
            caller.reset(reset)

    return servers, asgi
