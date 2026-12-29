"""`changes`: what happened in the workspace, in the words of docs/CHANGES.md.

Every line of the activity log keeps the records it touched, before and after. `describe` turns that into a kind, an
object, a title and a short sentence. The line keeps them from 0.1.1 on; `fill` gives them to the older lines at start.
"""

import time
from datetime import datetime

from . import timewords
from .db import Invalid, jload

APP = "hookmill"
KEPT_DAYS = 30  # how long something that was deleted stays known
CHUNK = 300
# The column names in the database, and what one record of them is called here.
OBJECTS = dict(
    sources="source",
    material="material",
    voice="voice",
    suggestions="suggestion",
    drafts="draft",
    orders="order",
    assets="asset",
    settings="settings",
    apps="app",
)
PLURAL = dict(suggestion="ideas", order="orders", material="items", asset="files", draft="drafts")
FIELDS = dict(
    text="the text",
    parts="the text",
    asset_ids="the media",
    notes="the notes",
    material_ids="the material",
    app_id="the app",
)


def seconds(stamp):
    try:
        return datetime.fromisoformat(stamp.replace("Z", "+00:00")).timestamp()
    except (AttributeError, ValueError):
        return None


def name(table, row):
    """What a record is called: drafts and ideas have no title, so theirs is the start of the text."""
    if table in ("voice", "settings"):
        return table.capitalize()
    text = " ".join(str(row.get("title") or row.get("name") or row.get("text") or "").split())
    return (text if len(text) <= 80 else text[:79].rstrip() + "…") or "An empty draft"


def _edited(old, new):
    changed = [k for k in new if old.get(k) != new[k]]
    if "status" in changed:
        return "Back to a draft" if new["status"] == "draft" else f"Marked as {new['status']}"
    if "planned_for" in changed:
        return f"Planned for {new['planned_for']}" if new["planned_for"] else "No longer planned"
    said = list(dict.fromkeys(FIELDS[k] for k in FIELDS if k in changed))
    return "Changed " + " and ".join(said) if said else "Edited"


def describe(action, changes):
    """Kind, object, title and summary of a change, or None for what isn't one (progress, a sync that brought nothing)."""
    rows = {}
    for table, id, old, new in changes:
        rows.setdefault(table, []).append((id, old or {}, new or {}))

    def said(table, event, summary, title=None):
        many = rows[table]
        id, _, new = many[0]
        word = OBJECTS[table]
        if len(many) > 1:
            return f"{word}.{event}", "", title or f"{len(many)} {PLURAL.get(word, word)}", summary
        return f"{word}.{event}", f"{word}:{id}", name(table, new), summary

    if action in ("material.add", "material.upload") and "material" in rows:
        return said("material", "created", "Uploaded" if action.endswith("upload") else "New material")
    if action in ("draft.create", "suggestion.keep") and "drafts" in rows:
        return said("drafts", "created", "New draft" if action == "draft.create" else "New draft from an idea")
    if action in ("draft.edit", "draft.restore") and "drafts" in rows:
        _, old, new = rows["drafts"][0]
        return said("drafts", "updated", "Back to an earlier version" if action.endswith("restore") else _edited(old, new))
    if action in ("draft.trash", "draft.clean") and "drafts" in rows:
        return said("drafts", "deleted", "Moved to the trash" if action == "draft.trash" else "Tidied away to the trash")
    if action == "draft.untrash" and "drafts" in rows:
        return said("drafts", "restored", "Back from the trash")
    if action.startswith("app.") and "apps" in rows:
        rows["apps"][0] = (rows["apps"][0][0], rows["apps"][0][1], rows["apps"][0][2] or rows["apps"][0][1])
        event = {"create": "created", "delete": "deleted"}.get(action.split(".")[1], "updated")
        return said("apps", event, {"created": "New app", "deleted": "Deleted"}.get(event, "Edited"))
    if action == "suggestion.dismiss" and "suggestions" in rows:
        return said("suggestions", "dismissed", "Dismissed")
    if action == "suggestions.generate" and "suggestions" in rows:
        return said("suggestions", "created", f"New for {rows['suggestions'][0][2].get('day')}")
    if action == "asset.upload" and "assets" in rows:
        order = rows["assets"][0][2].get("order_id")
        return said("assets", "created", f"Made for order #{order}" if order else "Uploaded")
    if action == "source.sync" and "material" in rows:
        fresh = sum(1 for _, old, _ in rows["material"] if not old)
        brought = [f"{n} {word}" for n, word in ((fresh, "new"), (len(rows["material"]) - fresh, "changed")) if n]
        if "sources" not in rows:  # synced twice within a second, so the source itself is as it was
            return "source.synced", f"source:{rows['material'][0][2].get('source_id')}", "A source", ", ".join(brought)
        return said("sources", "synced", ", ".join(brought))
    if action == "source.error" and "sources" in rows:
        return said("sources", "failed", rows["sources"][0][2].get("last_error", ""))
    if action in ("source.add", "source.edit") and "sources" in rows:
        return said("sources", *(("created", "New source") if action.endswith("add") else ("updated", "Edited")))
    if action == "voice.edit" and "voice" in rows:
        return said("voice", "updated", "Edited")
    if action == "settings.edit" and "settings" in rows:
        return said("settings", "updated", "Edited")
    if action.startswith("order.") and action != "order.note" and "orders" in rows:
        return _order(action, said, rows["orders"])
    return None


def _order(action, said, orders):
    new = orders[0][2]
    if action == "order.queue":
        return said("orders", "created", "Queued" if new["agent"] == "any" else f"Queued for {new['agent']}")
    if action == "order.take":
        return said("orders", "taken", f"Taken by {new['runner']}")
    if action == "order.cancel":
        return said("orders", "cancelled", "Cancelled")
    if action == "order.expiry":
        failed = any(row["status"] == "failed" for _, _, row in orders)
        return said("orders", "failed" if failed else "requeued", "The runner went away" + ("" if failed else ", queued again"))
    if new["status"] == "failed":
        return said("orders", "failed", new["error"] or "Failed")
    return said("orders", "done", new["summary"] or "Finished")


def undone(action, changes):
    """The same for taking a change back: what it had made is deleted, everything else is as it was before."""
    was = describe(action, changes)
    if not was:
        return None
    kind, obj, title, summary = was
    word, _, event = kind.partition(".")
    now = {"created": "deleted", "deleted": "restored", "restored": "deleted"}.get(event, "updated")
    return f"{word}.{now}", obj, title, f"Undid: {summary}"


def columns(said):
    """For the log's columns kind, object, title and summary; an empty kind is a line that `changes` leaves out."""
    kind, obj, title, summary = said or ("", "", "", "")
    return kind and f"{APP}.{kind}", obj, title, " ".join(summary.split())[:200]


def fill(db, tables):
    """Give lines of the log that an older version wrote their words, and its records their times."""
    for new in db.q("SELECT id FROM activity WHERE kind IS NULL ORDER BY id"):
        line = db.one("SELECT id, at, action, changes FROM activity WHERE id=?", (new["id"],))
        changes, at = jload(line["changes"], []), seconds(line["at"])
        said = columns(describe(line["action"], changes))
        db.x("UPDATE activity SET kind=?, object=?, title=?, summary=? WHERE id=?", (*said, line["id"]))
        for table, id, old, _ in changes:
            made = at if old is None else None
            db.x(
                f"UPDATE {table} SET made_at=COALESCE(made_at,?), changed_at=MAX(COALESCE(changed_at,0),?) WHERE id=?",
                (made, at, id),
            )
    for table in tables:
        for r in db.q(f"SELECT id, json_extract(data,'$.created_at') AS made FROM {table} WHERE made_at IS NULL"):
            at = seconds(r["made"])
            db.x(f"UPDATE {table} SET made_at=?, changed_at=COALESCE(changed_at,?) WHERE id=?", (at, at, r["id"]))


def actor(who, via):
    """Signed in is `me`, an API key an agent (a runner has one too), Hookmill itself the app."""
    kind = {"web": "me", "hookmill": "app"}.get(via, "agent")
    return {"type": kind, "name": who, "via": "system" if kind == "app" else via}


def fetch(kind, obj, at):
    """Hookmill's own MCP tool that shows more about an object; none for what is gone."""
    what, _, id = obj.partition(":")
    if kind.endswith((".deleted", ".purged")):
        return None
    if what == "order":
        return {"tool": "get_order", "arguments": {"id": int(id)}}
    since = {"from": at, "by": "updated"}
    return {
        "draft": {"tool": "list_drafts", "arguments": since},
        "asset": {"tool": "list_assets", "arguments": since},
        "material": {"tool": "get_material", "arguments": since},
        "suggestion": {"tool": "list_suggestions", "arguments": since},
        "voice": {"tool": "get_voice", "arguments": {}},
        "app": {"tool": "list_apps", "arguments": {}},
    }.get(what or kind.split(".")[1])


def wanted(kinds):
    names = kinds.split(",") if isinstance(kinds, str) else kinds or []
    clean = [k.strip().lower().removeprefix(APP + ".") for k in names if k and k.strip()]
    return [f"{APP}.{k}" for k in clean if k != APP]


def out(row, tz):
    return dict(
        id=row["id"],
        at=timewords.iso(seconds(row["at"]), tz),
        kind=row["kind"],
        object=row["object"],
        title=row["title"],
        actor=actor(row["who"], row["via"]),
        summary=row["summary"],
        can_undo=not row["undone"] and not row["quiet"],
        undone=bool(row["undone"]) and not row["quiet"],
    )


def listing(db, tz, start=None, end=None, kinds=None, who=None, limit=50, cursor=None):
    a, b = timewords.span(start, end, tz)
    if cursor and not str(cursor).isdigit():
        raise Invalid("That cursor isn't one of ours. Start from the first page.")
    old = timewords.iso(time.time() - KEPT_DAYS * 86400).replace("+00:00", "Z")
    where, args = ["kind != ''", "NOT ((kind LIKE '%.deleted' OR kind LIKE '%.purged') AND at < ?)"], [old]
    for sign, t in ((">=", a), ("<", b)):
        if t is not None:
            where.append(f"at {sign} ?")
            args.append(timewords.iso(t).replace("+00:00", "Z"))
    below = int(cursor) if cursor else 1 << 62
    limit, names, who = max(1, min(200, limit)), wanted(kinds), (who or "").strip().lower()
    found = []
    while len(found) <= limit:
        rows = db.q(
            "SELECT id,at,who,via,kind,object,title,summary,undone,quiet FROM activity "
            f"WHERE {' AND '.join(where)} AND id<? ORDER BY id DESC LIMIT ?",
            (*args, below, CHUNK),
        )
        for row in rows:
            c = out(row, tz)
            if names and not any(c["kind"] == k or c["kind"].startswith(k + ".") for k in names):
                continue
            if who and who not in (c["actor"]["type"], c["actor"]["name"].lower()):
                continue
            found.append(c)
        if len(rows) < CHUNK:
            break
        below = rows[-1]["id"]
    page = found[:limit]
    return dict(changes=page, next_cursor=str(page[-1]["id"]) if len(found) > limit else None)
