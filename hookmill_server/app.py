"""The FastAPI app: REST under /api/v1, the web app at /app/, a landing page at /, MCP at /mcp."""

from __future__ import annotations

import asyncio
import time
from contextlib import AsyncExitStack, asynccontextmanager, suppress
from pathlib import Path
from typing import AsyncIterator

from fastapi import FastAPI, Request
from fastapi.exceptions import RequestValidationError
from fastapi.responses import (
    HTMLResponse,
    JSONResponse,
    PlainTextResponse,
    RedirectResponse,
)
from fastapi.staticfiles import StaticFiles
from starlette.exceptions import HTTPException as StarletteHTTPException
from starlette.routing import Mount, Route

from . import __version__
from .ai import AI
from .assets import refresh
from .auth import Auth
from .bus import Bus
from .config import Settings
from .db import DB, SYSTEM, MillError
from .guard import Guard
from .mcp_tools import create_mcp
from .orders import Mill
from .routes_auth import router as auth_router
from .routes_mill import router as mill_router
from .sources import Sources
from .timewords import BadTime

WEB = Path(__file__).parent / "web"
HTML_CSP = (
    "default-src 'self'; img-src 'self' data: blob:; media-src 'self' blob:; style-src 'self' 'unsafe-inline'; "
    "script-src 'self'; connect-src 'self'; frame-ancestors 'none'; base-uri 'none'; form-action 'self'"
)
PLACEHOLDER = """<!doctype html><meta charset="utf-8"><title>Hookmill</title>
<body style="font:16px system-ui;margin:12vh auto;max-width:34rem;padding:0 1rem">
<h1>Hookmill</h1><p>The web app isn't in this build. The API is at <a href="/api/docs">/api/docs</a>.</p>"""


class MCPMount:
    def __init__(self, app):
        self.app = app

    async def __call__(self, scope, receive, send):
        await self.app(scope, receive, send)


class Site(StaticFiles):
    def __init__(self, directory: Path, spa: bool = False) -> None:
        super().__init__(directory=directory, html=True, check_dir=False)
        self.root, self.spa = Path(directory), spa

    async def get_response(self, path: str, scope):  # type: ignore[no-untyped-def]
        if not (self.root / "index.html").is_file():
            return HTMLResponse(PLACEHOLDER)
        try:
            return await super().get_response(path, scope)
        except StarletteHTTPException as e:
            if e.status_code == 404 and self.spa and "." not in path.rsplit("/", 1)[-1]:
                return await super().get_response("index.html", scope)
            raise


def create_app(settings: Settings | None = None) -> FastAPI:
    settings = settings or Settings.from_env()
    settings.data.mkdir(parents=True, exist_ok=True)
    db = DB(settings.data / "hookmill.sqlite")
    bus = Bus()
    mill = Mill(db, settings, bus)
    sources = Sources(mill)
    ai = AI(mill)

    @asynccontextmanager
    async def lifespan(a: FastAPI) -> AsyncIterator[None]:
        bus.bind(asyncio.get_running_loop())
        tasks: list[asyncio.Task] = []
        if settings.run_background:

            async def housekeeping():
                while True:
                    await asyncio.to_thread(mill.reap)
                    await asyncio.sleep(15)

            async def tidying():
                while True:
                    with suppress(MillError):
                        await asyncio.to_thread(mill.tidy)
                    await asyncio.sleep(600)

            async def looking():
                # One at a time, so that a shelf of new films never takes the whole machine.
                while True:
                    done = await asyncio.to_thread(refresh, mill, 1)
                    await asyncio.sleep(0.2 if done else 4)

            async def sync_sources():
                while True:
                    for row in mill.rows("sources"):
                        if row["kind"] == "daytrail" and row["enabled"]:
                            with suppress(MillError):
                                await asyncio.to_thread(sources.sync, SYSTEM, row["id"])
                    await asyncio.sleep(1800)

            for job in (housekeeping, tidying, looking):
                tasks.append(asyncio.create_task(job()))
            tasks.append(asyncio.create_task(sync_sources()))
        if settings.demo:
            from .demo import tick  # noqa: PLC0415

            tasks.append(asyncio.create_task(tick(a)))
        mill.notifier.start()
        async with AsyncExitStack() as stack:
            for srv in a.state.mcp.values():
                await stack.enter_async_context(srv.session_manager.run())
            yield
        for t in tasks:
            t.cancel()
        for t in tasks:
            with suppress(asyncio.CancelledError):
                await t
        await asyncio.to_thread(ai.pool.shutdown, wait=True)
        await asyncio.to_thread(mill.notifier.stop)

    app = FastAPI(
        title="Hookmill",
        version=__version__,
        docs_url="/api/docs",
        redoc_url=None,
        swagger_ui_oauth2_redirect_url=None,
        openapi_url="/api/openapi.json",
        lifespan=lifespan,
    )
    app.state.settings, app.state.db, app.state.bus, app.state.mill, app.state.ai = (
        settings,
        db,
        bus,
        mill,
        ai,
    )
    app.state.sources = sources
    app.state.auth = Auth(db, settings.registration, settings.session_days)
    app.state.started = time.time()

    app.include_router(auth_router)
    app.include_router(mill_router)

    app.state.mcp, mcp_asgi = create_mcp(app)
    for path in ("/mcp", "/mcp/"):
        app.router.routes.append(
            Route(
                path, endpoint=MCPMount(mcp_asgi), methods=["GET", "POST", "DELETE"], include_in_schema=False
            )
        )

    @app.exception_handler(MillError)
    async def _err(_: Request, e: MillError) -> JSONResponse:
        return JSONResponse({"detail": e.detail}, status_code=e.status)

    @app.exception_handler(BadTime)
    async def _bad_time(_: Request, e: BadTime) -> JSONResponse:
        return JSONResponse({"detail": str(e)}, status_code=400)

    @app.exception_handler(RequestValidationError)
    async def _invalid(_: Request, e: RequestValidationError) -> JSONResponse:
        first = e.errors()[0] if e.errors() else {}
        where = ".".join(str(x) for x in first.get("loc", ())[1:])
        return JSONResponse(
            {"detail": f"{where + ': ' if where else ''}{first.get('msg', 'Invalid request.')}"},
            status_code=422,
        )

    @app.exception_handler(StarletteHTTPException)
    async def _http(_: Request, e: StarletteHTTPException) -> JSONResponse:
        return JSONResponse(
            {"detail": e.detail if isinstance(e.detail, str) else "Error."},
            status_code=e.status_code,
            headers=getattr(e, "headers", None),
        )

    app.add_middleware(Guard, fastapi_app=app)

    @app.middleware("http")
    async def _headers(request: Request, call_next):  # type: ignore[no-untyped-def]
        r = await call_next(request)
        r.headers.setdefault("X-Content-Type-Options", "nosniff")
        r.headers.setdefault("Referrer-Policy", "no-referrer")
        if not request.url.path.startswith("/api/"):
            r.headers.setdefault("Cache-Control", "no-cache")
        if (r.headers.get("content-type") or "").lower().startswith(
            "text/html"
        ) and not request.url.path.startswith("/api/docs"):
            r.headers.setdefault("Content-Security-Policy", HTML_CSP)
        return r

    @app.get("/api/v1/health")
    def health() -> dict[str, object]:
        return {"app": "hookmill", "version": __version__, "ok": True}

    @app.get("/runner.py", include_in_schema=False)
    def runner_source() -> PlainTextResponse:
        return PlainTextResponse(
            (Path(__file__).parent / "runner.py").read_text(), media_type="text/x-python"
        )

    @app.get("/app", include_in_schema=False)
    def app_redirect() -> RedirectResponse:
        return RedirectResponse("/app/")

    app.router.routes.append(Mount("/app", app=Site(WEB / "app", spa=True), name="web"))
    app.router.routes.append(Mount("/", app=Site(WEB / "landing"), name="landing"))
    return app
