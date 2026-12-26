"""Queue, renewable fenced claims and atomic delivery to a draft."""

import hashlib
import hmac
import re
import secrets
import time

from .content import Content
from .db import SYSTEM, Conflict, Invalid, iso, jdump, jload
from .store import choice, clean, now

KINDS = ("post", "thread", "poster", "banner", "card", "video", "clip", "carousel", "any")
AGENTS = ("codex", "claude")
SIZES = {"x-post": (1600, 900), "x-header": (1500, 500), "square": (1080, 1080), "vertical": (1080, 1920)}


class Mill(Content):
    def queue(self, actor, kind, title, brief, material_ids=None, spec=None, agent="any", draft_id=None):
        choice(kind, KINDS, "order kind")
        choice(agent, (*AGENTS, "any"), "agent")
        if not title.strip() or not brief.strip():
            raise Invalid("Give the order a title and a brief.")
        spec = dict(spec or {})
        if spec.get("size"):
            choice(spec["size"], (*SIZES, "custom"), "size preset")
            if spec["size"] in SIZES:
                spec["width"], spec["height"] = SIZES[spec["size"]]
            elif not all(type(spec.get(k)) is int and spec[k] > 0 for k in ("width", "height")):
                raise Invalid("Custom size requires positive width and height.")
        if "seconds" in spec and (
            type(spec["seconds"]) not in (int, float) or not 0 < spec["seconds"] <= 86400
        ):
            raise Invalid("Enter a positive duration up to one day.")
        with self.change(actor, "order.queue"):
            self.ids("material", material_ids or [])
            if draft_id is not None:
                self.get("drafts", draft_id)
            row = self.put(
                "orders",
                dict(
                    kind=kind,
                    title=title,
                    brief=brief,
                    material_ids=material_ids or [],
                    spec=spec,
                    agent=agent,
                    status="queued",
                    runner="",
                    lease_until=None,
                    attempts=0,
                    notes=[],
                    outputs=[],
                    draft_id=draft_id,
                    created_at=now(),
                    finished_at=None,
                    summary="",
                    error="",
                    _lease="",
                    _owner=0,
                    _expiry=0,
                    _target=draft_id,
                ),
            )
            self.event("order.queued", row["id"])
            return clean(row)

    def rerun(self, actor, id):
        row = self.get("orders", id)
        return self.queue(
            actor,
            **{k: row[k] for k in ("kind", "title", "brief", "material_ids", "spec", "agent")},
            draft_id=row.get("_target"),
        )

    def cancel(self, actor, id):
        with self.change(actor, "order.cancel"):
            row = self.get("orders", id)
            if row["status"] not in ("taken", "working", "queued", "cancelled"):
                raise Conflict("Order already finished.")
            row = self.put("orders", dict(status="cancelled", lease_until=None, finished_at=now()), id)
            self.event("order.cancelled", id)
            return clean(row)

    def reap(self):
        with self.change(SYSTEM, "order.expiry"):
            for row in self.rows("orders"):
                if row["status"] not in ("taken", "working") or row["_expiry"] > time.time():
                    continue
                failed = row["attempts"] >= 2
                status = "failed" if failed else "queued"
                values = dict(
                    status=status,
                    lease_until=None,
                    _lease="",
                    _owner=0,
                    _expiry=0,
                    runner="",
                    finished_at=now() if failed else None,
                    error="Runner lease expired." if failed else "",
                )
                if not failed:
                    values["outputs"] = []
                self.put("orders", values, row["id"])
                self.event("order." + status, row["id"])

    def heartbeat(self, name, agents):
        self.db.x(
            "INSERT INTO runners VALUES(?,?,?) ON CONFLICT(name) DO UPDATE SET agents=excluded.agents,last_seen=excluded.last_seen",
            (name, jdump(agents), time.time()),
        )

    def runners(self):
        return [
            dict(name=r["name"], agents=jload(r["agents"]), last_seen=iso(r["last_seen"]))
            for r in self.db.q("SELECT * FROM runners WHERE last_seen>? ORDER BY name", (time.time() - 600,))
        ]

    def take(self, actor, owner, agents, name):
        self.reap()
        for agent in agents:
            choice(agent, AGENTS, "runner agent")
        with self.change(actor, "order.take"):
            self.heartbeat(name, agents)
            for r in reversed(self.rows("orders")):
                if r["status"] != "queued" or not agents or r["agent"] not in ["any", *agents]:
                    continue
                agent = agents[0] if r["agent"] == "any" else r["agent"]
                expires = time.time() + 120
                lease = secrets.token_urlsafe(32)
                row = self.put(
                    "orders",
                    dict(
                        status="taken",
                        runner=name,
                        lease_until=iso(expires),
                        _expiry=expires,
                        _lease=lease,
                        _owner=owner,
                        _agents=agents,
                        _target=r["draft_id"],
                        attempts=r["attempts"] + 1,
                    ),
                    r["id"],
                )
                self.event("order.taken", r["id"])
                return dict(
                    order=clean(row),
                    agent=agent,
                    lease=lease,
                    voice=clean(self.get("voice", 1)),
                    material=[self.public("material", self.get("material", i)) for i in r["material_ids"]],
                )
        return dict(order=None, agent=None, lease=None, voice=None, material=[])

    def claim(self, id, owner, lease, renew=False):
        row = self.get("orders", id)
        if row["_owner"] != owner or not lease or not hmac.compare_digest(row["_lease"], lease):
            raise Conflict("This runner no longer holds the lease.")
        if renew and row["status"] == "cancelled":
            return row
        if row["status"] not in ("taken", "working") or row["_expiry"] <= time.time():
            raise Conflict("This lease is no longer active.")
        return row

    def renew(self, id, owner, lease):
        with self.db.tx():
            r = self.claim(id, owner, lease, True)
            if r["status"] == "cancelled":
                return dict(cancel=True, lease_until=None)
            expires = time.time() + 120
            row = dict(status="working", _expiry=expires, lease_until=iso(expires))
            self.put("orders", row, id, touch=r["status"] == "taken")  # holding on to it changes nothing
            self.heartbeat(r["runner"], r["_agents"])
        if r["status"] == "taken":
            self.event("order.working", id)
        return dict(cancel=False, lease_until=iso(expires))

    def note(self, actor, id, owner, lease, text):
        with self.change(actor, "order.note"):
            row = self.claim(id, owner, lease)
            self.renew(id, owner, lease)
            notes = [dict(at=now(), text=line[:2000]) for line in text.strip().splitlines() if line.strip()]
            out = self.put("orders", dict(notes=(row["notes"] + notes)[-300:]), id)
            self.event("order.note", id)
            return clean(out)

    def finish(self, actor, id, owner, lease, ok, summary, draft_text="", error=""):
        fingerprint = hashlib.sha256(jdump([ok, summary, draft_text, error]).encode()).hexdigest()
        with self.change(actor, "order.finish"):
            previous = self.get("orders", id)
            if (
                previous["status"] in ("done", "failed")
                and previous["_owner"] == owner
                and lease
                and hmac.compare_digest(previous["_lease"], lease)
                and previous.get("_receipt") == fingerprint
            ):
                return clean(previous)
            row = self.claim(id, owner, lease)
            did = row["draft_id"]
            if ok:
                base = self.get("drafts", did) if did else {}
                attachments = list(base.get("asset_ids", []))
                for aid in row["outputs"]:
                    if aid not in attachments:
                        try:
                            self.attachments(attachments + [aid])
                            attachments.append(aid)
                        except Invalid:
                            continue
                if draft_text or attachments:
                    patch = dict(
                        asset_ids=attachments,
                        order_id=id,
                        material_ids=list(dict.fromkeys(base.get("material_ids", []) + row["material_ids"])),
                    )
                    if draft_text.strip():
                        parts = [p.strip() for p in re.split(r"(?m)^---[ \t]*\r?$", draft_text) if p.strip()]
                        if parts:
                            patch.update(text=parts[0], parts=parts if len(parts) > 1 else [], status="draft")
                    did = self.draft(actor, patch, did)["id"]
            status = "done" if ok else "failed"
            out = self.put(
                "orders",
                dict(
                    status=status,
                    summary=summary,
                    _receipt=fingerprint,
                    error="" if ok else (error or summary),
                    draft_id=did,
                    finished_at=now(),
                    lease_until=None,
                ),
                id,
            )
            self.event("order." + status, id)
            return clean(out)
