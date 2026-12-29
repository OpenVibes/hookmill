import { get, post } from "../api.js";
import {
  h,
  button,
  link,
  title,
  section,
  empty,
  chip,
  field,
  select,
  input,
  area,
  dialog,
  filterOptions,
  refresh,
  date,
  fmt,
  go,
} from "../ui.js";
import {
  orderLink,
  orderForm,
  assetTile,
  uploadBox,
  addNote,
  thumb,
} from "../components.js";
import { appMark } from "../look.js";
export async function orders(id) {
  if (!id) {
    const { orders } = await get("/orders");
    return [
      title(
        "Orders",
        button("+ New order", () => orderForm(), "primary"),
      ),
      h(
        "div.list",
        {},
        orders.length
          ? orders.map(orderLink)
          : empty("Queue a brief for your runner."),
      ),
    ];
  }
  let [o, { assets }] = await Promise.all([
    get("/orders/" + id),
    get("/assets?order_id=" + id),
  ]);
  const active = ["queued", "taken", "working"].includes(o.status);
  return [
    link("← Orders", "orders", "back"),
    title(
      o.title,
      active
        ? button(
            "Cancel order",
            async () => {
              await post("/orders/" + id + "/cancel");
              refresh();
            },
            "danger",
          )
        : button(
            "Re-run",
            async () =>
              go("orders/" + (await post("/orders/" + id + "/rerun")).id),
            "primary",
          ),
    ),
    h(
      "div.actions",
      {},
      chip(o.status),
      chip(o.kind),
      h("small", {}, o.runner || o.agent + " agent"),
    ),
    h(
      "div.editor-layout",
      {},
      h(
        "section.stack",
        {},
        section("Order brief"),
        h("p.bodytext", {}, o.brief),
        h(
          "div.meta",
          {},
          Object.entries(o.spec).map(([k, v]) => h("div", {}, k + " · " + v)),
        ),
        section("Outputs"),
        assets.length
          ? h(
              "div.gallery",
              {},
              assets.filter((a) => o.outputs.includes(a.id)).map(assetTile),
            )
          : empty("Deliverables will appear here."),
        o.draft_id
          ? link("Open its post ↗", "posts/" + o.draft_id, "btn")
          : null,
        o.summary ? h("p", {}, o.summary) : null,
        o.error ? h("pre.error", {}, o.error) : null,
      ),
      h(
        "section",
        {},
        section("Runner notes", h("small", {}, o.attempts + " attempts")),
        h(
          "div.log",
          {},
          o.notes.length
            ? o.notes.map((n) =>
                h("div", {}, h("time", {}, n.at.slice(11, 19)), n.text),
              )
            : empty("Waiting for the runner."),
        ),
      ),
    ),
  ];
}

export async function assets() {
  const [{ assets }, { orders }] = await Promise.all([
    get("/assets"),
    get("/orders"),
  ]);
  const k = select(
      filterOptions(["image", "video", "audio", "text", "file"], "All kinds"),
    ),
    o = select(
      filterOptions(
        orders.map((o) => [o.id, o.title]),
        "All orders",
      ),
    );
  const grid = h("div.gallery");
  function apply() {
    const items = assets.filter(
      (a) =>
        (!k.value || a.kind === k.value) &&
        (!o.value || a.order_id === +o.value),
    );
    grid.replaceChildren(
      ...(items.length
        ? items.map(assetTile)
        : [empty("No assets match these filters.")]),
    );
  }
  k.onchange = o.onchange = apply;
  apply();
  return [
    title("Assets"),
    uploadBox("/assets"),
    h("div.filters", {}, field("Kind", k), field("Order", o)),
    grid,
  ];
}
export async function material(day = "") {
  const [{ material: ms }, { sources }] = await Promise.all([
    get("/material"),
    get("/sources"),
  ]);
  const src = select(
      filterOptions(
        sources.map((s) => [s.id, s.name]),
        "All sources",
      ),
    ),
    kind = select(
      filterOptions(
        [
          "day",
          "project",
          "artifact",
          "commit",
          "session",
          "note",
          "upload",
          "agent",
        ],
        "All kinds",
      ),
    );
  const when = input(day, { type: "date" }),
    project = select(
      filterOptions(
        [...new Set(ms.map((m) => m.project).filter(Boolean))],
        "All projects",
      ),
    ),
    rows = h("div.material-list");
  function apply() {
    const items = ms.filter(
      (m) =>
        (!src.value || +src.value === m.source_id) &&
        (!kind.value || kind.value === m.kind) &&
        (!when.value || when.value === m.day) &&
        (!project.value || project.value === m.project),
    );
    rows.replaceChildren(
      ...(items.length
        ? items.map((m) =>
            h(
              "details.material-row",
              {},
              h(
                "summary",
                {},
                m.thumb
                  ? thumb(m.thumb, m.title)
                  : h(
                      "span.mono-icon",
                      {},
                      {
                        day: "▤",
                        project: "▦",
                        artifact: "▧",
                        commit: "⑂",
                        session: "›_",
                        note: "≡",
                        upload: "↑",
                        agent: "◇",
                      }[m.kind],
                    ),
                h(
                  "div",
                  {},
                  h("strong", {}, m.title),
                  h(
                    "small",
                    {},
                    [m.day, m.project, m.kind].filter(Boolean).join(" · "),
                  ),
                ),
                h(
                  "span.meta",
                  {},
                  m.used_count ? "In " + m.used_count + " posts" : "",
                ),
              ),
              h("p.bodytext", {}, m.text),
              m.thumb ? thumb(m.thumb, m.title, "detail-img") : null,
              m.asset_ids.map((i) =>
                h(
                  "a.btn",
                  { href: "/api/v1/assets/" + i + "/download", download: true },
                  "Download file",
                ),
              ),
            ),
          )
        : [empty("No material matches these filters.")]),
    );
  }
  src.onchange = kind.onchange = when.onchange = project.onchange = apply;
  apply();
  return [
    title(
      "Material",
      button("+ Add note", () => addNote(when.value || date()), "primary"),
    ),
    h(
      "div.filters",
      {},
      field("Source", src),
      field("Kind", kind),
      field("Day", when),
      field("Project", project),
    ),
    uploadBox("/material/upload", "Upload material", day ? { day } : {}),
    rows,
  ];
}

export async function calendar(month = date().slice(0, 7)) {
  const data = await get("/calendar?month=" + month);
  const first = new Date(month + "-01T12:00:00Z");
  const nav = (n) => {
    const d = new Date(first);
    d.setUTCMonth(d.getUTCMonth() + n);
    go("calendar/" + d.toISOString().slice(0, 7));
  };
  const last = new Date(first);
  last.setUTCMonth(last.getUTCMonth() + 1);
  last.setUTCDate(0);
  const cells = [];
  for (let i = 0; i < (first.getUTCDay() + 6) % 7; i++)
    cells.push(h("div.cal-cell.off"));
  for (let i = 1; i <= last.getUTCDate(); i++) {
    const day = month + "-" + String(i).padStart(2, "0"),
      info = data.days.find((d) => d.day === day);
    cells.push(
      h(
        "div.cal-cell",
        { class: day === date() ? "current" : "" },
        link(i, "today/" + day),
        info?.material_count
          ? h("span.dot", { title: info.material_count + " material items" })
          : null,
        (info?.drafts || []).map((d) =>
          link(
            [appMark(d.app, 18), d.media[0]?.thumb ? thumb(d.media[0].thumb) : null, h("span", {}, d.app?.name || d.text || "Untitled")],
            "posts/" + d.id,
            "cal-post " + d.status,
          ),
        ),
      ),
    );
  }
  return [
    title("Calendar", chip(data.streak + " day posting streak")),
    section(
      fmt(month + "-01", { month: "long", year: "numeric" }),
      button("‹", () => nav(-1), "icon", { title: "Previous month" }),
      button("›", () => nav(1), "icon", { title: "Next month" }),
    ),
    h(
      "div.calendar",
      {},
      ["Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"].map((d) =>
        h("small", {}, d),
      ),
      cells,
    ),
  ];
}
