// Posts: a list to work through, with the chosen post beside it.
import { get, patch, post } from "../api.js";
import { button, date, empty, fmt, go, h, input, select, toast } from "../ui.js";
import { ICONS, appMark, calm, glide, icon, mediaThumb, tick } from "../look.js";
import { editor } from "./editor.js";

const TABS = { todo: "To post", completed: "Completed", trash: "Trash" };
export const DAYS = [
  [0, "Never"],
  [7, "After 7 days"],
  [30, "After 30 days"],
  [90, "After 90 days"],
];
const s = { drafts: [], trash: [], apps: [], prefs: {}, tab: "todo", app: null, q: "", id: null };
let page = null, // the pieces of the page while it is on screen
  open = null; // the editor beside the list

export const isOpen = () => Boolean(page?.root.isConnected);
const wide = matchMedia("(min-width: 1000px)");

async function load() {
  const [a, b, c, d] = await Promise.all([get("/drafts"), get("/drafts?trash=true"), get("/apps"), get("/settings")]);
  Object.assign(s, { drafts: a.drafts, trash: b.drafts, apps: c.apps, prefs: d });
}

const newest = (key) => (a, b) => (b[key] || "").localeCompare(a[key] || "") || b.id - a.id;
function rows(tab) {
  if (tab === "trash") return [...s.trash].sort(newest("deleted_at"));
  if (tab === "completed") return s.drafts.filter((d) => d.status === "posted").sort(newest("posted_at"));
  const rank = (d) => (d.status === "skipped" ? 2 : d.planned_for ? 0 : 1);
  return s.drafts
    .filter((d) => d.status !== "posted")
    .sort(
      (a, b) =>
        rank(a) - rank(b) ||
        (a.planned_for && b.planned_for ? a.planned_for.localeCompare(b.planned_for) : 0) ||
        b.id - a.id,
    );
}
function shown() {
  const q = s.q.trim().toLowerCase();
  return rows(s.tab).filter(
    (d) =>
      (s.app === null || (d.app_id || 0) === s.app) &&
      (!q || [d.app?.name, d.text, ...d.parts, d.notes, ...d.media.map((m) => m.name)].join(" ").toLowerCase().includes(q)),
  );
}

const short = (at) => new Date(at).toLocaleDateString(undefined, { day: "numeric", month: "short" });
export function planned(day) {
  if (!day) return null;
  const n = Math.round((new Date(day) - new Date(date())) / 864e5);
  const words = { 0: "Today", 1: "Tomorrow", "-1": "Yesterday" }[n];
  return h("span.when", { class: n < 0 ? "late" : n === 0 ? "now" : "" }, words || fmt(day, { weekday: "short", day: "numeric", month: "short" }));
}

export async function complete(d, on) {
  await patch("/drafts/" + d.id, { status: on ? "posted" : d.was || "draft" });
  toast(on ? "Completed" : "Back in To post", "Undo", async () => {
    await patch("/drafts/" + d.id, { status: d.status });
    await reload();
  });
}

function row(d) {
  const small = (path, label, fn, cls = "") =>
    button(
      icon(path, 17),
      async (e) => {
        e.preventDefault();
        e.stopPropagation();
        await fn();
      },
      "round " + cls,
      { title: label, "aria-label": label },
    );
  const side =
    s.tab === "trash"
      ? [
          small(ICONS.back, "Restore", () => bring([d.id])),
          small(ICONS.trash, "Delete for good", () => sure([d.id]), "danger"),
        ]
      : [small(ICONS.trash, "Move to trash", () => bin([d.id]))];
  const el = h(
    "a.post-row",
    {
      href: "#/posts/" + d.id,
      "data-key": d.id,
      class: (d.id === s.id ? "current " : "") + (d.status === "posted" ? "done " : "") + (s.tab === "trash" ? "gone" : ""),
      onclick: (e) => {
        if (s.tab === "trash") e.preventDefault();
      },
    },
    s.tab === "trash"
      ? h("span.no-tick")
      : tick(d.status === "posted", async (on) => {
          try {
            if (on && open?.id === d.id) {
              await open.finish(); // with what was just written in it
              return true;
            }
            await complete(d, on);
          } catch (err) {
            toast(err.message);
            return false;
          }
          setTimeout(() => leave(el, reload), calm() ? 0 : 360);
          return true;
        }),
    h(
      "span.words",
      {},
      h(
        "span.who",
        {},
        appMark(d.app),
        h("b", { class: d.app ? "" : "dim" }, d.app?.name || "No app"),
        d.status === "ready" ? h("span.state", {}, "Ready") : null,
        d.status === "skipped" ? h("span.state.dim", {}, "Skipped") : null,
        s.tab === "trash"
          ? h("span.when", {}, "Deleted " + short(d.deleted_at))
          : d.status === "posted" && d.posted_at
            ? h("span.when", {}, short(d.posted_at))
            : planned(d.planned_for),
      ),
      h("span.text", {}, d.text.replace(/\s+/g, " ") || "Nothing written yet."),
    ),
    h("span.side", {}, side),
  );
  el.children[0].after(mediaThumb(d.media, el));
  return el;
}

// The row shrinks away before the list closes the gap.
function leave(el, then) {
  if (!el.isConnected || calm()) return then();
  const a = el.animate(
    [{ opacity: 1, transform: "none" }, { opacity: 0, transform: "translateX(28px) scale(.98)" }],
    { duration: 190, easing: "ease-in", fill: "forwards" },
  );
  a.onfinish = then;
}

async function reload() {
  await load();
  if (isOpen()) draw();
}
async function bin(ids) {
  if (open && ids.includes(open.id)) {
    if (!(await open.leave())) return;
    open = null;
  }
  await post("/drafts/trash", { ids });
  toast(ids.length > 1 ? ids.length + " posts in the trash" : "In the trash", "Undo", () => bring(ids));
  if (ids.includes(s.id)) go("posts");
  await reload();
}
async function bring(ids) {
  await post("/drafts/untrash", { ids });
  await reload();
}
function sure(ids) {
  const many = ids.length > 1;
  const d = h(
    "dialog.small",
    {},
    h("h2", {}, many ? `Delete ${ids.length} posts for good?` : "Delete this post for good?"),
    h("p", {}, "This can't be undone. Films and pictures stay in Assets."),
    h(
      "div.actions",
      {},
      button(
        many ? "Delete them" : "Delete it",
        async () => {
          await post("/drafts/purge", { ids });
          d.close();
          await reload();
        },
        "danger",
      ),
      button("Keep", () => d.close(), "quiet"),
    ),
  );
  document.body.append(d);
  d.addEventListener("close", () => d.remove());
  d.showModal();
}

export function daysPicker(key, value, saved = () => {}, label = "Never") {
  const options = DAYS.map(([n, t]) => [n, n ? t : label]);
  if (!options.some(([n]) => n === value)) options.push([value, `After ${value} days`]);
  const el = select(options, value);
  el.onchange = async () => {
    try {
      saved(await patch("/settings", { [key]: +el.value }));
      toast("Saved");
    } catch (e) {
      toast(e.message);
    }
  };
  return el;
}

function strip(list) {
  if (s.tab === "todo" || (!list.length && s.tab === "trash" && !s.trash.length)) return null;
  const again = async (prefs) => {
    s.prefs = prefs;
    await reload();
  };
  if (s.tab === "completed")
    return h(
      "div.strip",
      {},
      h("label", {}, h("span", {}, "Clear completed posts"), daysPicker("clean_days", s.prefs.clean_days, again)),
      list.length ? button("Move all to trash", () => bin(list.map((d) => d.id)), "quiet") : null,
    );
  return h(
    "div.strip",
    {},
    h("label", {}, h("span", {}, "Empty the trash"), daysPicker("trash_days", s.prefs.trash_days, again)),
    button("Empty now", () => sure(list.map((d) => d.id)), "quiet"),
  );
}

const NOTHING = {
  todo: ["Nothing waiting.", "Write a post, or keep one of today's ideas."],
  completed: ["Nothing completed yet.", "Tick a post once it's on X and it moves here."],
  trash: ["The trash is empty.", "What you throw away can be brought back from here."],
};

function draw() {
  const list = shown();
  page.tabs.replaceChildren(
    ...Object.entries(TABS).map(([key, name]) =>
      h(
        "button.tab",
        {
          type: "button",
          role: "tab",
          "aria-selected": String(key === s.tab),
          onclick: () => {
            s.tab = key;
            s.app = null;
            draw();
            page.list.scrollTop = 0;
            const first = wide.matches && key !== "trash" && shown()[0];
            go(first ? "posts/" + first.id : "posts");
          },
        },
        name,
        h("span", {}, rows(key).length),
      ),
    ),
  );
  const used = new Set(rows(s.tab).map((d) => d.app_id || 0));
  const apps = [...s.apps.filter((a) => used.has(a.id)), ...(used.has(0) && used.size > 1 ? [{ id: 0, name: "No app" }] : [])];
  page.apps.hidden = apps.length < 2;
  page.apps.replaceChildren(
    ...apps.map((a) =>
      h(
        "button.app-chip",
        {
          type: "button",
          title: a.name,
          "aria-label": "Only " + a.name,
          "aria-pressed": String(s.app === a.id),
          onclick: () => {
            s.app = s.app === a.id ? null : a.id;
            draw();
            const list = shown();
            if (wide.matches && s.tab !== "trash" && list.length && !list.some((d) => d.id === s.id)) go("posts/" + list[0].id);
          },
        },
        appMark(a.id ? a : null, 26),
        s.app === a.id ? h("span", {}, a.name) : null,
      ),
    ),
  );
  page.apps.classList.toggle("picking", s.app !== null);
  page.strip.replaceChildren(...[strip(rows(s.tab))].filter(Boolean));
  glide(page.list, () => {
    const found = list.map(row);
    page.list.replaceChildren(
      ...(found.length
        ? found
        : [
            s.q || s.app !== null
              ? empty("No post matches.")
              : h("div.nothing", { "data-key": "nothing" }, h("b", {}, NOTHING[s.tab][0]), h("span", {}, NOTHING[s.tab][1])),
          ]),
    );
  });
  page.root.classList.toggle("with-post", s.id !== null);
}

async function show(id) {
  if (open && open.id !== id && !(await open.leave())) return;
  s.id = id;
  if (id === null && wide.matches && s.tab !== "trash") {
    const first = shown()[0];
    if (first) return go("posts/" + first.id, true);
  }
  const d = id === "new" ? null : [...s.drafts, ...s.trash].find((x) => x.id === id);
  if (d && !s.drafts.includes(d)) s.id = null; // it is in the trash
  else if (d && (d.status === "posted") !== (s.tab === "completed")) s.tab = d.status === "posted" ? "completed" : "todo";
  open = null;
  const fresh = { reload, apps: s.apps, complete, bin };
  if (id === "new") open = await editor(null, fresh);
  else if (d && s.id) open = await editor(d, fresh);
  page.beside.replaceChildren(open?.root || h("div.pick", {}, "Pick a post to see it here."));
  page.beside.scrollTop = 0;
  draw();
  page.list.querySelector(".current")?.scrollIntoView({ block: "nearest" });
}

export async function posts(arg) {
  const id = arg === "new" ? "new" : /^\d+$/.test(arg || "") ? +arg : null;
  if (TABS[arg]) s.tab = arg;
  if (isOpen()) {
    if (id === "new" || !s.drafts.some((d) => d.id === id)) await load();
    await show(id);
    return null; // the page is there already
  }
  await load();
  const find = input(s.q, { type: "search", placeholder: "Find a post", "aria-label": "Find a post" });
  find.oninput = () => {
    s.q = find.value;
    draw();
  };
  page = {
    tabs: h("div.tabs", { role: "tablist" }),
    apps: h("div.app-strip", { role: "group", "aria-label": "Only one app" }),
    strip: h("div"),
    list: h("div.post-list"),
    beside: h("section.beside", { "aria-label": "Post" }),
  };
  page.root = h(
    "div.posts",
    {},
    h(
      "section.shelf",
      { "aria-label": "Posts" },
      h("div.shelf-head", {}, page.tabs, h("label.find", {}, icon(ICONS.search, 16), find)),
      page.apps,
      page.strip,
      page.list,
    ),
    page.beside,
  );
  open = null;
  queueMicrotask(() => show(id).catch((e) => toast(e.message)));
  return [page.root];
}

// Something changed on the server: take it over, unless somebody is writing.
export async function changed() {
  if (!isOpen() || document.querySelector("dialog[open]")) return;
  await reload();
  const d = s.drafts.find((x) => x.id === s.id);
  if (d && open && !open.dirty() && d.updated_at !== open.stamp()) await show(s.id);
}

export async function step(by) {
  const list = shown(),
    i = list.findIndex((d) => d.id === s.id),
    next = list[Math.max(0, Math.min(list.length - 1, i + by))];
  if (next && s.tab !== "trash") go("posts/" + next.id);
}
export const current = () => open;
