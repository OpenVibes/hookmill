import { get, post, patch } from "../api.js";
import { weightedLength } from "../counter.js";
import {
  h,
  button,
  link,
  title,
  section,
  chip,
  empty,
  go,
  refresh,
  field,
  form,
  area,
  input,
  dialog,
  select,
  copyText,
  toast,
} from "../ui.js";
import { orderForm, draftLink, thumb } from "../components.js";

export async function drafts(id) {
  if (id) return editor(id);
  const { drafts } = await get("/drafts");
  return [
    title("Drafts", link("+ New draft", "drafts/new", "btn primary")),
    h(
      "div.board",
      {},
      ["draft", "ready", "posted"].map((state) => {
        const list = drafts.filter((d) => d.status === state);
        return h(
          "section.column",
          {},
          section(state[0].toUpperCase() + state.slice(1), chip(list.length)),
          list.length ? list.map(draftLink) : empty("No " + state + " posts."),
        );
      }),
    ),
    drafts.some((d) => d.status === "skipped")
      ? h(
          "details",
          {},
          h("summary", {}, "Skipped drafts"),
          drafts.filter((d) => d.status === "skipped").map(draftLink),
        )
      : null,
  ];
}

async function editor(id) {
  let [d, { assets }] = await Promise.all([
    id === "new"
      ? Promise.resolve({
          text: "",
          parts: [],
          asset_ids: [],
          status: "draft",
          notes: "",
          revisions: [],
          material_ids: [],
        })
      : get("/drafts/" + id),
    get("/assets"),
  ]);
  let parts = d.parts.length ? [...d.parts] : [d.text],
    ids = [...d.asset_ids];
  const status = select(["draft", "ready", "posted", "skipped"], d.status),
    when = input(d.planned_for || "", { type: "date" }),
    notes = area(d.notes, { rows: 2 });
  const body = h("div.parts"),
    pre = h("div.preview"),
    attachments = h("div.attachments"),
    revisionBox = h("div");
  const count = weightedLength;
  function drawPreview() {
    pre.replaceChildren(
      ...parts.map((t, i) =>
        h(
          "article.preview-post",
          {},
          h(
            "div.preview-person",
            {},
            h("span.avatar", {}, "H"),
            h(
              "div",
              {},
              h("strong", {}, "Your post"),
              h(
                "small",
                {},
                parts.length > 1
                  ? "Part " + (i + 1) + " of " + parts.length
                  : "Preview",
              ),
            ),
          ),
          h("p", {}, t || "Your draft will appear here."),
          i === 0
            ? ids
                .map((id) => assets.find((a) => a.id === id))
                .filter((a) => a?.thumb)
                .map((a) => thumb(a.thumb, a.name))
            : null,
        ),
      ),
    );
  }
  function move(list, i, j) {
    if (j < 0 || j >= list.length) return;
    list.splice(j, 0, list.splice(i, 1)[0]);
  }
  function drawParts() {
    body.replaceChildren(
      ...parts.map((t, i) => {
        const value = area(t, {
          rows: 5,
          placeholder: "What did you make?",
          "aria-label": "Post text, part " + (i + 1),
        });
        const meter = h("span.counter"),
          number = h("span");
        const ns = "http://www.w3.org/2000/svg",
          ring = document.createElementNS(ns, "svg");
        ring.setAttribute("viewBox", "0 0 20 20");
        ring.setAttribute("aria-hidden", "true");
        const circle = document.createElementNS(ns, "circle");
        for (const [name, val] of Object.entries({
          cx: 10,
          cy: 10,
          r: 8,
          pathLength: 100,
          fill: "none",
          "stroke-width": 2,
        }))
          circle.setAttribute(name, val);
        const progress = circle.cloneNode();
        circle.setAttribute("stroke", "#373739");
        progress.setAttribute("stroke", "currentColor");
        ring.append(circle, progress);
        meter.append(ring, number);
        const update = () => {
          parts[i] = value.value;
          const n = count(value.value);
          meter.classList.toggle("over", n > 280);
          number.textContent = n + " / 280";
          progress.setAttribute(
            "stroke-dasharray",
            Math.min(100, n / 2.8) + " 100",
          );
          drawPreview();
        };
        update();
        value.oninput = update;
        return h(
          "div.part",
          {},
          h(
            "div.part-head",
            {},
            h("small", {}, parts.length > 1 ? "Part " + (i + 1) : "Post text"),
            meter,
          ),
          value,
          parts.length > 1
            ? h(
                "div.actions",
                {},
                button(
                  "↑",
                  () => {
                    move(parts, i, i - 1);
                    drawParts();
                  },
                  "icon",
                  { title: "Move part up" },
                ),
                button(
                  "↓",
                  () => {
                    move(parts, i, i + 1);
                    drawParts();
                  },
                  "icon",
                  { title: "Move part down" },
                ),
                button(
                  "Remove part",
                  () => {
                    parts.splice(i, 1);
                    drawParts();
                  },
                  "quiet",
                ),
              )
            : null,
        );
      }),
    );
    drawPreview();
  }
  function drawAssets() {
    attachments.replaceChildren(
      ...ids.map((id, i) => {
        const a = assets.find((x) => x.id === id);
        if (!a) return h("span");
        return h(
          "div.attachment",
          {
            draggable: true,
            ondragstart: (e) => e.dataTransfer.setData("text/plain", String(i)),
            ondragover: (e) => e.preventDefault(),
            ondrop: (e) => {
              e.preventDefault();
              const j = Number(e.dataTransfer.getData("text/plain"));
              if (Number.isInteger(j) && j >= 0 && j < ids.length) {
                move(ids, j, i);
                drawAssets();
              }
            },
          },
          thumb(a.thumb, a.name),
          h(
            "div.actions",
            {},
            button(
              "←",
              () => {
                move(ids, i, i - 1);
                drawAssets();
              },
              "icon",
              { title: "Move asset left" },
            ),
            button(
              "×",
              () => {
                ids.splice(i, 1);
                drawAssets();
              },
              "icon",
              { title: "Remove asset" },
            ),
          ),
        );
      }),
    );
    drawPreview();
  }
  function pick() {
    const gallery = h("div.picker");
    const picker = dialog("Attach media", gallery);
    for (const a of assets.filter(
      (a) => ["image", "video"].includes(a.kind) && !ids.includes(a.id),
    )) {
      gallery.append(
        button(
          [thumb(a.thumb, a.name), h("small", {}, a.name)],
          () => {
            const kinds = [
              ...ids.map((id) => assets.find((x) => x.id === id).kind),
              a.kind,
            ];
            if (!(
              kinds.length === 1 ||
              (kinds.length <= 4 && kinds.every((k) => k === "image"))
            ))
              throw Error("Attach up to four images or one video.");
            ids.push(a.id);
            drawAssets();
            picker.close();
          },
          "asset-tile",
        ),
      );
    }
    if (!gallery.children.length)
      gallery.append(empty("Upload media in Assets to attach it here."));
  }
  async function save() {
    const payload = {
      text: parts[0],
      parts: parts.length === 1 ? [] : parts,
      asset_ids: ids,
      status: status.value,
      planned_for: when.value || null,
      notes: notes.value,
    };
    const fresh = d.id
      ? await patch("/drafts/" + d.id, payload)
      : await post("/drafts", payload);
    d = fresh;
    drawRevisions();
    return d;
  }
  function drawRevisions() {
    revisionBox.replaceChildren(
      ...d.revisions
        .map((r, i) =>
          h(
            "div.listrow",
            {},
            h("span", {}, r.text.slice(0, 75) || "Empty draft"),
            button("Restore", async () => {
              await post("/drafts/" + d.id + "/restore", { index: i });
              refresh();
            }),
          ),
        )
        .reverse(),
    );
    if (!d.revisions.length)
      revisionBox.append(
        empty("Previous text is saved when you edit a draft."),
      );
  }
  function postOnX() {
    if (parts.some((p) => count(p) > 280 || !p.trim()))
      throw Error("Give each part 1–280 characters before posting.");
    const url = input("", {
      type: "url",
      placeholder: "https://x.com/…/status/…",
      required: true,
    });
    const modal = dialog(
      "Post on X",
      h(
        "p.meta",
        {},
        "Open each part in X. Add your media there, then paste the published post URL below.",
      ),
      h(
        "div.actions",
        {},
        parts.map((p, i) =>
          h(
            "a.btn",
            {
              href: "https://x.com/intent/post?text=" + encodeURIComponent(p),
              target: "_blank",
              rel: "noopener noreferrer",
            },
            parts.length > 1 ? "Open part " + (i + 1) : "Open X ↗",
          ),
        ),
      ),
      form(
        [field("Published post URL", url)],
        async () => {
          const saved = await save();
          await patch("/drafts/" + saved.id, {
            status: "posted",
            posted_url: url.value,
          });
          modal.close();
          go("drafts/" + saved.id);
          refresh();
        },
        "Mark posted",
      ),
    );
    if (parts.length === 1)
      window.open(
        "https://x.com/intent/post?text=" + encodeURIComponent(parts[0]),
        "_blank",
        "noopener,noreferrer",
      );
  }
  async function share() {
    const files = await Promise.all(
      ids.map(async (id) => {
        const a = assets.find((x) => x.id === id);
        const r = await fetch(a.url);
        if (!r.ok) throw Error("Download failed.");
        return new File([await r.blob()], a.name, { type: a.mime });
      }),
    );
    const data = {
      text: parts.join("\n\n"),
      ...(files.length ? { files } : {}),
    };
    if (navigator.canShare && !navigator.canShare(data))
      throw Error("This browser cannot share these files.");
    if (files.length && navigator.userActivation?.isActive === false) {
      const ready = dialog(
        "Share draft",
        h("p.meta", {}, files.map((f) => f.name).join(" · ")),
        button(
          "Open share sheet",
          async () => {
            await navigator.share(data);
            ready.close();
          },
          "primary",
        ),
      );
    } else {
      await navigator.share(data);
    }
  }
  drawParts();
  drawAssets();
  drawRevisions();
  return [
    link("← Drafts", "drafts", "back"),
    title(
      id === "new" ? "New draft" : "Edit draft",
      button(
        "Save draft",
        async () => {
          const route = location.hash;
          const saved = await save();
          if (id === "new" && location.hash === route) go("drafts/" + saved.id);
          toast("Draft saved");
        },
        "primary",
      ),
    ),
    h(
      "div.editor-layout",
      {},
      h(
        "div.stack",
        {},
        body,
        button("＋ Add thread part", () => {
          parts.push("");
          drawParts();
        }),
        section("Media", button("+ Attach", pick)),
        attachments,
        button("Order media for this", async () => {
          const saved = await save();
          await orderForm({
            title: "Media for " + (saved.text.slice(0, 45) || "draft"),
            brief: saved.text,
            material_ids: saved.material_ids,
            draft_id: saved.id,
          });
        }),
        h("div.two", {}, field("Status", status), field("Planned for", when)),
        field("Notes", notes),
        h("details", {}, h("summary", {}, "Revisions"), revisionBox),
      ),
      h(
        "aside.stack",
        {},
        section("Post preview"),
        pre,
        h(
          "div.actions",
          {},
          button("Copy text", () => copyText(parts.join("\n\n"))),
          navigator.share ? button("Share", share) : null,
          button("Post on X ↗", postOnX),
        ),
        d.posted_url
          ? h(
              "a",
              { href: d.posted_url, target: "_blank", rel: "noopener" },
              "View published post ↗",
            )
          : null,
      ),
    ),
  ];
}
