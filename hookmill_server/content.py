"""Editorial operations shared by REST, MCP and the runner."""

import re
import secrets
from datetime import date, timedelta
from urllib.parse import urlsplit

from . import timewords
from .counter import counts
from .db import Invalid, iso
from .store import Store, _zone, choice, clean, day_value, local_day, now, today

ANGLES = ("launch", "progress", "stat", "build-in-public", "one-liner", "thread", "behind-the-scenes")
DRAFT_STATES = ("draft", "ready", "posted", "skipped")
TIMED = ("material", "suggestions", "drafts", "orders", "assets")  # what answers with its times

# Agent tools wrap what they add to a prompt in tags like <ide_opened_file>…</ide_opened_file>. HTML
# tag names have no underscore or hyphen. A title cut short has no closing tag, so stop at the end too.
WRAPPER = re.compile(r"<([a-z]+(?:[_-][a-z]+)+)\b[^>]*>.*?(?:</\1>|\Z)", re.S)


def unwrap(text):
    return WRAPPER.sub(" ", text).strip()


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
        if table == "material":
            data["used_count"] = self.db.val(
                "SELECT COUNT(*) FROM drafts WHERE EXISTS (SELECT 1 FROM json_each(drafts.data,'$.material_ids') WHERE value=?)",
                (data["id"],),
            )
        if table == "assets":
            data["url"] = f"/api/v1/assets/{data['id']}/download"
        return data

    def listing(self, table, when=None, **filters):
        """`when` is a time range (from, to, by) on when records were made or changed. The material's own `from` and
        `to` have always been about its day; `by` turns them into such a range too."""
        rows, times = self.rows(table), self.times(table)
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
        with self.change(actor, "draft.edit" if id else "draft.create"):
            old = self.get("drafts", id) if id else {}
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
                created_at=now(),
            )
            row.update(old)
            row.update(values)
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
            if row["status"] in ("posted", "ready") and any(
                n > 280 for n in counts(row["parts"] or [row["text"]])
            ):
                raise Invalid("Each part must fit within 280 characters.")
            row["posted_at"] = (row["posted_at"] or now()) if row["status"] == "posted" else None
            result = self.put("drafts", row, id)
            self.event("draft.changed", result["id"])
            return self.public("drafts", result)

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
                if d["suggestion_id"] == id:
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
        posted = set()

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
