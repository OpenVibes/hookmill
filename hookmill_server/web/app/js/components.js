import { api, get, post } from "./api.js";
import {
  h,
  button,
  field,
  form,
  dialog,
  toast,
  go,
  refresh,
  select,
  input,
  area,
  link,
  chip,
  empty,
  date,
  fmt,
} from "./ui.js";
import { appMark, clock, mediaThumb } from "./look.js";
export const kinds = [
  "post",
  "thread",
  "poster",
  "banner",
  "card",
  "video",
  "clip",
  "carousel",
  "any",
];
export const orderLink = (o) =>
  link(
    h(
      "div.listrow",
      {},
      h("div", {}, h("small", {}, o.kind), h("strong", {}, o.title)),
      chip(o.status),
    ),
    "orders/" + o.id,
  );
export const draftLink = (d) =>
  link(
    h(
      "div.draft-tile",
      {},
      mediaThumb(d.media),
      h(
        "div.words",
        {},
        h("span.who", {}, appMark(d.app, 20), h("b", {}, d.app?.name || "No app"), chip(d.status === "posted" ? "completed" : d.status)),
        h("p", {}, d.text || "Nothing written yet."),
      ),
    ),
    "posts/" + d.id,
  );
export function thumb(src, alt = "", cls = "") {
  return h("img", { src, alt, loading: "lazy", class: cls });
}
export async function uploader(path, files, extra = {}) {
  for (const file of files) {
    const data = new FormData();
    data.append("file", file);
    for (const [k, v] of Object.entries(extra)) data.append(k, v);
    await api(path, { method: "POST", form: data });
  }
  toast("Upload complete");
  refresh();
}
export function uploadBox(path, label = "Upload files", extra = {}) {
  const f = input("", { type: "file", multiple: true, "aria-label": label });
  const send = async (files) => {
    try {
      await uploader(path, files, extra);
    } catch (e) {
      toast(e.message);
    }
  };
  f.addEventListener("change", () => send(f.files));
  const box = h(
    "label.drop",
    {
      ondragover: (e) => {
        e.preventDefault();
        box.classList.add("hover");
      },
      ondragleave: () => box.classList.remove("hover"),
      ondrop: (e) => {
        e.preventDefault();
        box.classList.remove("hover");
        send(e.dataTransfer.files);
      },
    },
    h("b", {}, "↑"),
    h("span", {}, label + " or drop here"),
    f,
  );
  return box;
}
export async function orderForm(seed = {}) {
  const materials = (await get("/material")).material;
  const kind = select(kinds, seed.kind || "poster"),
    name = input(seed.title || "", { required: true }),
    brief = area(seed.brief || "", { required: true, rows: 4 });
  const size = select(
    ["x-post", "x-header", "square", "vertical", "custom"].map((x, i) => [
      x,
      [
        "X post · 1600 × 900",
        "X header · 1500 × 500",
        "Square · 1080 × 1080",
        "Vertical · 1080 × 1920",
        "Custom",
      ][i],
    ]),
    seed.size || "x-post",
  );
  const w = input("1600", { type: "number", min: 1 }),
    height = input("900", { type: "number", min: 1 }),
    seconds = input("", {
      type: "number",
      min: 0.1,
      step: "any",
      placeholder: "15",
    });
  const style = input("", { placeholder: "Optional" }),
    agent = select(["any", "codex", "claude"]);
  const checks = materials.map((m) =>
    h(
      "label.check",
      {},
      input("", {
        type: "checkbox",
        value: m.id,
        checked: (seed.material_ids || []).includes(m.id),
      }),
      h("span", {}, m.title, h("small", {}, m.day + " · " + m.kind)),
    ),
  );
  const dims = h("div.two", {}, field("Width", w), field("Height", height)),
    sec = field("Seconds", seconds);
  const toggle = () => {
    dims.hidden = size.value !== "custom";
    sec.hidden = !["clip", "video"].includes(kind.value);
  };
  toggle();
  size.onchange = kind.onchange = toggle;
  const picker = h(
    "details",
    {},
    h("summary", {}, "Source material"),
    h("div.checks", {}, checks),
  );
  const d = dialog(
    "New order",
    form(
      [
        h("div.two", {}, field("Kind", kind), field("Agent", agent)),
        field("Title", name),
        field("Brief", brief),
        field("Size", size),
        dims,
        sec,
        field("Style notes", style),
        picker,
      ],
      async () => {
        const spec = { size: size.value, style: style.value };
        if (!dims.hidden)
          Object.assign(spec, { width: +w.value, height: +height.value });
        if (!sec.hidden && seconds.value) spec.seconds = +seconds.value;
        const order = await post("/orders", {
          kind: kind.value,
          title: name.value,
          brief: brief.value,
          spec,
          agent: agent.value,
          material_ids: checks
            .filter((c) => c.firstChild.checked)
            .map((c) => +c.firstChild.value),
          draft_id: seed.draft_id || null,
        });
        d.close();
        go("orders/" + order.id);
      },
      "Queue order",
    ),
  );
}
export async function addNote(day = date()) {
  const name = input("", { required: true }),
    text = area("", { rows: 5 }),
    project = input(),
    when = input(day, { type: "date", required: true });
  const d = dialog(
    "Add a note",
    form(
      [
        field("Title", name),
        field("Material", text),
        h("div.two", {}, field("Day", when), field("Project", project)),
      ],
      async () => {
        await post("/material", {
          title: name.value,
          text: text.value,
          day: when.value,
          project: project.value,
        });
        d.close();
        refresh();
      },
      "Save note",
    ),
  );
}
export async function generate(day = date(), extra = {}) {
  const job = await post("/suggestions/generate", { day, ...extra });
  toast("Generating ideas…");
  let j = job;
  while (["queued", "working"].includes(j.status)) {
    await new Promise((r) => setTimeout(r, 500));
    j = await get("/suggestions/jobs/" + j.id);
  }
  if (j.status === "failed") throw Error(j.error);
  toast(
    j.suggestion_ids.length
      ? j.suggestion_ids.length + " ideas ready"
      : "Add material for this day first.",
  );
  refresh();
  return j;
}
export function assetMedia(a) {
  if (a.kind === "image") return thumb(a.url, a.name, "asset-view");
  if (a.kind === "video")
    return h("video", {
      src: a.url,
      controls: true,
      poster: a.thumb,
      preload: "metadata",
      class: "asset-view",
    });
  if (a.kind === "audio") return h("audio", { src: a.url, controls: true });
  return h("p", {}, a.name);
}
export function assetPreview(a) {
  dialog(
    a.name,
    assetMedia(a),
    h(
      "p.meta",
      {},
      [
        a.kind,
        a.width ? a.width + " × " + a.height : null,
        Math.ceil(a.size / 1024) + " KB",
      ]
        .filter(Boolean)
        .join(" · "),
    ),
    h(
      "div.actions",
      {},
      h("a.btn", { href: a.url, download: a.name }, "Download"),
      button(
        "Attach to draft",
        async () => {
          const { drafts } = await get("/drafts");
          const editable = drafts.filter(
            (d) => d.status === "draft" || d.status === "ready",
          );
          const target = select([
            ["", "New draft"],
            ...editable.map((d) => [d.id, (d.app ? d.app.name + ": " : "") + (d.text || "Untitled").slice(0, 55)]),
          ]);
          const picker = dialog(
            "Attach to draft",
            form(
              [field("Draft", target)],
              async () => {
                const d = editable.find((x) => x.id === +target.value);
                const out = d
                  ? await api("/drafts/" + d.id, {
                      method: "PATCH",
                      body: { asset_ids: [...new Set([...d.asset_ids, a.id])] },
                    })
                  : await post("/drafts", { asset_ids: [a.id] });
                document
                  .querySelectorAll("dialog[open]")
                  .forEach((el) => el.close());
                go("posts/" + out.id);
              },
              "Attach",
            ),
          );
        },
        "primary",
      ),
    ),
  );
}
export const assetTile = (a) =>
  button(
    [
      a.thumb
        ? mediaThumb([a])
        : h("div.file-icon", {}, a.name.split(".").pop().toUpperCase()),
      h(
        "div.asset-label",
        {},
        h("strong", {}, a.name),
        h("small", {}, a.kind === "video" && a.duration ? "Film, " + clock(a.duration) : a.kind === "image" ? "Picture" : a.kind),
      ),
    ],
    () => assetPreview(a),
    "asset-tile",
  );
