"""Editorial operations shared by REST, MCP and the runner."""

import re
import secrets
import time
from datetime import date, timedelta
from urllib.parse import urlsplit

from . import changes as words
from . import timewords
from .assets import icon
from .counter import counts
from .db import SYSTEM, Conflict, Invalid, iso
from .store import Store, _zone, choice, clean, day_value, local_day, now, today

ANGLES = ("launch", "progress", "stat", "build-in-public", "one-liner", "thread", "behind-the-scenes")
DRAFT_STATES = ("draft", "ready", "posted", "skipped")
PREFS = dict(clean_days=0, trash_days=30)  # 0 leaves everything where it is
TIMED = ("material", "suggestions", "drafts", "orders", "assets")  # what answers with its times

# Agent tools wrap what they add to a prompt in tags like <ide_opened_file>…</ide_opened_file>. HTML
# tag names have no underscore or hyphen. A title cut short has no closing tag, so stop at the end too.
WRAPPER = re.compile(r"<([a-z]+(?:[_-][a-z]+)+)\b[^>]*>.*?(?:</\1>|\Z)", re.S)


def unwrap(text):
    return WRAPPER.sub(" ", text).strip()


def squash(text):
    """`Ping Mail`, `ping-mail` and `PingMail_demo.mp4` have to look alike."""
    return "".join(c for c in (text or "").casefold() if c.isalnum())


def day_span(first, last):
    """`from` and `to` of the material, which go by its day. Dates as ever, and the words of docs/CHANGES.md."""
    try:
        return first and day_value(first), last and day_value(last)
    except Invalid:
        start, end = timewords.span(first, last, _zone())
        return start and local_day(iso(start)), end and local_day(iso(end - 1))


class Content(Store):
    def public(self, table, row, times=None):
        data = clean(row)
        if table in TIMED:
            made, changed = times or self.times(table, row["id"]).get(row["id"], (None, None))
            data.setdefault("created_at", iso(made))
            data["updated_at"] = iso(changed) or data["created_at"]
        if table == "drafts":
            data["chars"] = counts(data["parts"] or [data["text"]])
            data["over"] = [n > 280 for n in data["chars"]]
            data.setdefault("app_id", None)
            data.setdefault("deleted_at", None)
            app = data["app_id"] and self.find("apps", data["app_id"])
            data["app"] = self.public("apps", app) if app else None
            data["media"] = [self.glance(i) for i in data["asset_ids"]]
        if table == "apps":
            version = data.get("icon_asset_id")
            data["icon"] = f"/api/v1/apps/{data['id']}/icon?v={version}" if version else None
        if table == "material":
            data["used_count"] = self.db.val(
                "SELECT COUNT(*) FROM drafts WHERE EXISTS (SELECT 1 FROM json_each(drafts.data,'$.material_ids') WHERE value=?)",
                (data["id"],),
            )
        if table == "assets":
            data["url"] = f"/api/v1/assets/{data['id']}/download"
            data["preview"] = f"/api/v1/assets/{data['id']}/preview" if row.get("_clip") else None
        return data

    def glance(self, id):
        """As much of a file as a list needs to show it."""
        a = self.get("assets", id)
        clip = f"/api/v1/assets/{id}/preview" if a.get("_clip") else None
        return {k: a[k] for k in ("id", "kind", "name", "thumb", "duration", "width", "height")} | dict(preview=clip)

    def listing(self, table, when=None, **filters):
        """`when` is a time range (from, to, by) on when records were made or changed. The material's own `from` and
        `to` have always been about its day; `by` turns them into such a range too."""
        rows, times = self.rows(table), self.times(table)
        trash = filters.pop("trash", False)
        if table == "drafts":
            rows = [r for r in rows if bool(r.get("deleted_at")) == bool(trash)]
        if table == "assets":
            rows = [r for r in rows if r["source"] != "icon"]
        by = filters.pop("by", None)
        if by:
            when = {"by": by} | {k: filters.pop(k) for k in ("from", "to") if k in filters}
        elif filters.get("from") or filters.get("to"):
            filters["from"], filters["to"] = day_span(filters.get("from"), filters.get("to"))
        if when and any(when.values()):
            timewords.within(None, None, when.get("by"))  # says what `by` can be
            start, end = timewords.span(when.get("from"), when.get("to"), _zone())
            which = 1 if (when.get("by") or "").strip().lower() == "updated" else 0
            if start is not None or end is not None:
                at = {i: t[which] for i, t in times.items()}
                rows = [r for r in rows if at.get(r["id"]) is not None]
                rows = [r for r in rows if start is None or at[r["id"]] >= start]
                rows = [r for r in rows if end is None or at[r["id"]] < end]
        for k, v in filters.items():
            if v is None or v == "":
                continue
            if k == "from":
                rows = [r for r in rows if r["day"] >= day_value(v)]
            elif k == "to":
                rows = [r for r in rows if r["day"] <= day_value(v)]
            elif k == "q":
                rows = [r for r in rows if v.casefold() in (r["title"] + " " + r["text"]).casefold()]
            else:
                rows = [r for r in rows if str(r.get(k)) == str(v)]
        return [self.public(table, r, times.get(r["id"])) for r in rows]

    def material(self, actor, title, text, day=None, project="", kind="note", asset_ids=None):
        if not title.strip():
            raise Invalid("A title is required.")
        with self.change(actor, "material.add"):
            row = self.put(
                "material",
                dict(
                    source_id=1,
                    ref=secrets.token_hex(12),
                    day=day_value(day or today()),
                    kind=kind,
                    title=title,
                    text=text,
                    meta={},
                    project=project or "",
                    thumb=None,
                    asset_ids=asset_ids or [],
                    used_count=0,
                ),
            )
            if asset_ids:
                row = self.put("material", dict(thumb=self.get("assets", asset_ids[0])["thumb"]), row["id"])
            self.event("material.changed", row["id"])
        return self.public("material", row)

    def attachments(self, ids):
        kinds = [self.get("assets", i)["kind"] for i in self.ids("assets", ids)]
        if kinds and not (kinds == ["video"] or len(kinds) <= 4 and set(kinds) == {"image"}):
            raise Invalid("Attach up to four images or one video.")
        return ids

    def draft(self, actor, values, id=None):
        values = dict(values)
        named = values.pop("app", None)
        with self.change(actor, "draft.edit" if id else "draft.create"):
            old = self.get("drafts", id) if id else {}
            if old.get("deleted_at"):
                raise Conflict("This post is in the trash. Restore it first.")
            if named is not None:
                values["app_id"] = self.app_named(actor, named)["id"] if named.strip() else None
            row = dict(
                text="",
                parts=[],
                status="draft",
                asset_ids=[],
                material_ids=[],
                suggestion_id=None,
                order_id=None,
                planned_for=None,
                posted_at=None,
                posted_url="",
                notes="",
                revisions=[],
                app_id=None,
                deleted_at=None,
                created_at=now(),
            )
            row.update(old)
            row.update(values)
            if row["app_id"] is not None:
                self.get("apps", row["app_id"])
            self.attachments(row["asset_ids"])
            self.ids("material", row["material_ids"])
            choice(row["status"], DRAFT_STATES, "draft status")
            if row["planned_for"] is not None:
                day_value(row["planned_for"])
            if row["posted_url"] and urlsplit(row["posted_url"]).scheme not in ("http", "https"):
                raise Invalid("Enter an HTTP or HTTPS post URL.")
            if row["parts"]:
                if "text" in values and "parts" not in values:
                    row["parts"] = [row["text"], *row["parts"][1:]]
                row["text"] = row["parts"][0]
            if old and (old["text"], old["parts"]) != (row["text"], row["parts"]):
                row["revisions"] = (
                    old["revisions"] + [dict(text=old["text"], parts=old["parts"], at=now())]
                )[-20:]
            # What is posted is posted, whatever its length.
            if row["status"] == "ready" and any(n > 280 for n in counts(row["parts"] or [row["text"]])):
                raise Invalid("Each part must fit within 280 characters.")
            row["posted_at"] = (row["posted_at"] or now()) if row["status"] == "posted" else None
            if row["status"] != old.get("status"):
                row.pop("_kept", None)
            if row["app_id"] is None and "app_id" not in values and (not old or "asset_ids" in values):
                row["app_id"] = self.guess_app(row)
            result = self.put("drafts", row, id)
            self.event("draft.changed", result["id"])
            return self.public("drafts", result)

    # ---------------------------------------------------------- which app a post is about

    def app(self, actor, values, id=None):
        """Make or rename an app. A new one takes the posts that are clearly about it and have none yet."""
        with self.change(actor, "app.edit" if id else "app.create"):
            row = dict(name="", icon_asset_id=None) | (self.get("apps", id) if id else {}) | values
            row["name"] = " ".join(row["name"].split())
            if not row["name"] or len(row["name"]) > 60:
                raise Invalid("Give the app a name of up to 60 characters.")
            if any(squash(a["name"]) == squash(row["name"]) and a["id"] != id for a in self.rows("apps")):
                raise Conflict(f"There already is an app called {row['name']}.")
            made = self.put("apps", row, id)
            if not id:
                for d in self.rows("drafts"):
                    if not d.get("app_id") and self.guess_app(d) == made["id"]:
                        self.put("drafts", dict(app_id=made["id"]), d["id"], touch=False)
            self.event("app.changed", made["id"])
            return self.public("apps", made)

    def app_named(self, actor, name):
        for a in self.rows("apps"):
            if squash(a["name"]) == squash(name):
                return a
        return self.app(actor, dict(name=name))

    def app_icon(self, actor, id, file):
        with self.change(actor, "app.edit"):
            name = self.get("apps", id)["name"]
            return self.app(actor, dict(icon_asset_id=icon(self, actor, name, file)["id"]), id)

    def drop_app(self, actor, id):
        with self.change(actor, "app.delete"):
            self.get("apps", id)
            for d in self.rows("drafts"):
                if d.get("app_id") == id:
                    self.put("drafts", dict(app_id=None), d["id"])
            self.drop("apps", id)
            self.event("app.changed", id)

    def apps(self):
        used = {}
        for d in self.rows("drafts"):
            if not d.get("deleted_at"):
                used[d.get("app_id")] = used.get(d.get("app_id"), 0) + 1
        rows = sorted(self.rows("apps"), key=lambda a: a["name"].casefold())
        return [self.public("apps", a) | dict(drafts=used.get(a["id"], 0)) for a in rows]

    def guess_app(self, row):
        """The app a post is about: by the names of its files, then by its words, then by its material's project."""
        apps = [(squash(a["name"]), a) for a in self.rows("apps")]
        files = " ".join(squash(self.get("assets", i)["name"]) for i in row["asset_ids"])
        named = [(len(s), a["id"]) for s, a in apps if s and s in files]
        if named:
            return max(named)[1]
        text = "\n".join(row["parts"] or [row["text"]])
        said = []
        for _, a in apps:
            m = re.search(rf"(?<!\w){re.escape(a['name'])}(?!\w)", text)
            if m:
                said.append((m.start(), a["id"]))
        if said:
            return min(said)[1]
        projects = {squash(self.get("material", i)["project"]) for i in row["material_ids"]}
        return next((a["id"] for s, a in apps if s in projects), None)

    # ---------------------------------------------------------- trash and tidying up

    def trash(self, actor, ids, action="draft.trash"):
        with self.change(actor, action):
            rows = [self.get("drafts", i) for i in self.ids("drafts", ids)]
            at = now()
            out = [self.put("drafts", dict(deleted_at=at), r["id"]) for r in rows if not r.get("deleted_at")]
            for r in out:
                self.event("draft.changed", r["id"])
            return [self.public("drafts", r) for r in out]

    def untrash(self, actor, ids):
        with self.change(actor, "draft.untrash"):
            rows = [self.get("drafts", i) for i in self.ids("drafts", ids)]
            # What somebody took back out of the trash isn't tidied away again.
            out = [self.put("drafts", dict(deleted_at=None, _kept=True), r["id"]) for r in rows if r.get("deleted_at")]
            for r in out:
                self.event("draft.changed", r["id"])
            return [self.public("drafts", r) for r in out]

    def purge(self, actor, ids):
        """Delete posts for good. Only from the trash, and without an undo; their media stays."""
        with self.db.tx():
            rows = [self.get("drafts", i) for i in self.ids("drafts", ids)]
            if any(not r.get("deleted_at") for r in rows):
                raise Conflict("Only posts in the trash can be deleted for good.")
            gone = {r["id"] for r in rows}
            for o in self.rows("orders"):
                lost = {k: None for k in ("draft_id", "_target") if o.get(k) in gone}
                if lost:
                    self.put("orders", lost, o["id"], touch=False)
            days = {local_day(r["posted_at"]) for r in rows if r["posted_at"]}
            if days:  # a posting streak outlives its posts
                self.db.set_meta("posted_days", sorted(days | set(self.db.meta("posted_days", [])))[-400:])
            for r in rows:
                self.db.x("DELETE FROM drafts WHERE id=?", (r["id"],))
                said = ("draft.purged", f"draft:{r['id']}", words.name("drafts", r), "Deleted for good")
                self.log(actor, "draft.purge", f"drafts #{r['id']}", [], said, quiet=True)
        for id in gone:
            self.event("draft.changed", id)
        self.notifier.wake()
        return len(gone)

    def prefs(self):
        return PREFS | clean(self.get("settings", 1))

    def tidy(self):
        """Move posts that were completed long ago to the trash, and empty the trash of what has been there long."""
        prefs, drafts = self.prefs(), self.rows("drafts")

        def before(days):
            return iso(time.time() - days * 86400)

        if prefs["clean_days"]:
            limit = before(prefs["clean_days"])
            old = [
                d["id"]
                for d in drafts
                if d["status"] == "posted" and d["posted_at"] <= limit
                and not d.get("deleted_at") and not d.get("_kept")
            ]
            if old:
                self.trash(SYSTEM, old, "draft.clean")
        if prefs["trash_days"]:
            limit = before(prefs["trash_days"])
            old = [d["id"] for d in drafts if d.get("deleted_at") and d["deleted_at"] <= limit]
            if old:
                self.purge(SYSTEM, old)

    def restore(self, actor, id, index):
        with self.change(actor, "draft.restore"):
            revisions = self.get("drafts", id)["revisions"]
            if not 0 <= index < len(revisions):
                raise Invalid("Unknown revision.")
            r = revisions[index]
            return self.draft(actor, dict(text=r["text"], parts=r["parts"]), id)

    def keep(self, actor, id):
        with self.change(actor, "suggestion.keep"):
            s = self.get("suggestions", id)
            for d in self.rows("drafts"):
                if d["suggestion_id"] == id and not d.get("deleted_at"):
                    return self.public("drafts", d)
            self.put("suggestions", dict(status="kept"), id)
            return self.draft(
                actor, {k: s[k] for k in ("text", "parts", "material_ids")} | dict(suggestion_id=id)
            )

    def dayboard(self, day):
        day = day_value(day or today())
        drafts = [
            r
            for r in self.listing("drafts")
            if day in (r["planned_for"], local_day(r["posted_at"]), local_day(r["created_at"]))
        ]
        return dict(
            day=day,
            material=self.listing("material", day=day),
            suggestions=self.listing("suggestions", day=day),
            drafts=drafts,
            orders=[r for r in self.listing("orders") if local_day(r["created_at"]) == day],
        )

    def calendar(self, month):
        month = month or today()[:7]
        day_value(month + "-01")
        days = {}
        # Posts that were tidied away still count for the streak.
        posted = set(self.db.meta("posted_days", []))
        posted |= {local_day(d["posted_at"]) for d in self.rows("drafts") if d["posted_at"] and d.get("deleted_at")}

        def entry(d):
            return days.setdefault(d, dict(day=d, material_count=0, drafts=[]))

        for row in self.listing("material"):
            if row["day"].startswith(month):
                entry(row["day"])["material_count"] += 1
        for d in self.listing("drafts"):
            pd = local_day(d["posted_at"])
            if pd:
                posted.add(pd)
            for day in {d["planned_for"], pd}:
                if day and day.startswith(month):
                    entry(day)["drafts"].append(d)
        cursor = date.fromisoformat(today())
        if cursor.isoformat() not in posted:
            cursor -= timedelta(days=1)
        streak = 0
        while cursor.isoformat() in posted:
            streak += 1
            cursor -= timedelta(days=1)
        return dict(days=sorted(days.values(), key=lambda d: d["day"]), streak=streak)
