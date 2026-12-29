// One post: written, dressed with media, sent to X by its owner, and ticked off.
import { get, patch, post } from "../api.js";
import { weightedLength } from "../counter.js";
import { area, button, copyText, dialog, empty, field, form, go, h, input, select, toast } from "../ui.js";
import { ICONS, appMark, icon } from "../look.js";
import { orderForm } from "../components.js";

const LIMIT = 280;
const tickMark = () => h("span.tick-mark", {}, icon("M6 12.5l4 4 8-9", 13));
const ring = () => {
  const ns = "http://www.w3.org/2000/svg",
    svg = document.createElementNS(ns, "svg");
  svg.setAttribute("viewBox", "0 0 20 20");
  svg.setAttribute("aria-hidden", "true");
  for (const cls of ["track", "fill"]) {
    const c = document.createElementNS(ns, "circle");
    for (const [k, v] of Object.entries({ cx: 10, cy: 10, r: 8, pathLength: 100 })) c.setAttribute(k, v);
    c.classList.add(cls);
    svg.append(c);
  }
  return svg;
};

export async function editor(draft, { reload, apps, complete, bin }) {
  let d = draft || { id: null, text: "", parts: [], asset_ids: [], media: [], status: "draft", notes: "", revisions: [], material_ids: [], app: null, app_id: null, planned_for: null, posted_url: "" };
  let parts = d.parts.length ? [...d.parts] : [d.text],
    media = [...d.media],
    app = d.app,
    dirty = false;
  const when = input(d.planned_for || "", { type: "date", "aria-label": "Planned for" }),
    status = select([["draft", "Draft"], ["ready", "Ready"], ["skipped", "Skipped"]], d.status === "posted" ? "draft" : d.status),
    notes = area(d.notes, { rows: Math.min(9, Math.max(3, d.notes.split("\n").length + 1)), placeholder: "Why this one, a runner-up, what to reply…", "aria-label": "Notes" });
  const written = h("div.parts"),
    shelf = h("div.attached"),
    saver = h("div.saver", { hidden: true }),
    who = h("span");
  const touch = () => {
    dirty = true;
    saver.hidden = false;
  };
  for (const el of [when, status, notes]) el.addEventListener("input", touch);

  async function save() {
    const body = {
      text: parts[0],
      parts: parts.length === 1 ? [] : parts,
      asset_ids: media.map((m) => m.id),
      planned_for: when.value || null,
      notes: notes.value,
      app_id: app?.id ?? null,
      ...(d.status === "posted" ? {} : { status: status.value }),
    };
    if (!d.id && body.app_id === null) delete body.app_id; // the server may know it from the media
    d = d.id ? await patch("/drafts/" + d.id, body) : await post("/drafts", body);
    dirty = false;
    saver.hidden = true;
    app = d.app;
    drawApp();
    return d;
  }
  async function keep() {
    const fresh = !d.id;
    await save();
    toast("Saved");
    await reload();
    if (fresh) go("posts/" + d.id, true);
  }

  // ---- the app
  function drawApp() {
    who.replaceChildren(
      button([appMark(app, 30), h("b", {}, app?.name || "Which app?"), h("i.caret")], pickApp, "app-pick", { title: "Change the app" }),
    );
  }
  function pickApp() {
    const q = input("", { placeholder: "Find or add an app", autofocus: true }),
      list = h("div.app-list");
    const box = dialog("Which app is this about?", q, list);
    const take = (a) => {
      app = a;
      touch();
      drawApp();
      box.close();
    };
    const drawList = () => {
      const word = q.value.trim().toLowerCase(),
        found = apps.filter((a) => a.name.toLowerCase().includes(word));
      list.replaceChildren(
        ...found.map((a) => button([appMark(a, 28), a.name], () => take(a), "app-item")),
        ...(word && !apps.some((a) => a.name.toLowerCase() === word)
          ? [button([icon(ICONS.plus), `Add “${q.value.trim()}”`], async () => {
              const a = await post("/apps", { name: q.value.trim() });
              apps.push(a);
              take(a);
            }, "app-item")]
          : []),
        ...(app && !word ? [button([appMark(null, 28), "No app"], () => take(null), "app-item quiet")] : []),
      );
    };
    q.oninput = drawList;
    q.onkeydown = (e) => {
      if (e.key === "Enter") list.querySelector("button")?.click();
    };
    drawList();
  }

  // ---- the words
  function drawParts() {
    written.replaceChildren(
      ...parts.map((text, i) => {
        const box = area(text, { rows: 1, placeholder: i ? "And then?" : "What did you make?", "aria-label": "Post text, part " + (i + 1) }),
          meter = h("span.counter"),
          number = h("span"),
          circle = ring();
        meter.append(circle, number);
        const fit = () => {
          box.style.height = "auto";
          box.style.height = box.scrollHeight + "px";
        };
        const count = () => {
          const n = weightedLength(box.value);
          meter.classList.toggle("over", n > LIMIT);
          number.textContent = LIMIT - n;
          meter.title = `${n} of ${LIMIT} characters`;
          circle.lastChild.setAttribute("stroke-dasharray", Math.min(100, (n / LIMIT) * 100) + " 100");
        };
        box.oninput = () => {
          parts[i] = box.value;
          count();
          fit();
          touch();
        };
        count();
        new ResizeObserver(fit).observe(written);
        requestAnimationFrame(fit);
        const move = (j) => {
          parts.splice(j, 0, parts.splice(i, 1)[0]);
          touch();
          drawParts();
        };
        return h(
          "div.part",
          {},
          box,
          h(
            "div.part-foot",
            {},
            parts.length > 1
              ? [
                  h("small", {}, `${i + 1} of ${parts.length}`),
                  i ? button("Move up", () => move(i - 1), "text-btn") : null,
                  button("Remove", () => { parts.splice(i, 1); touch(); drawParts(); }, "text-btn"),
                ]
              : null,
            i === parts.length - 1 && d.status !== "posted" ? button("Add to thread", () => { parts.push(""); touch(); drawParts(); }, "text-btn") : null,
            meter,
          ),
        );
      }),
    );
  }

  // ---- the media
  const allowed = (kind) => !media.length || (media.length < 4 && kind === "image" && media.every((m) => m.kind === "image"));
  function drawMedia() {
    const film = media.find((m) => m.kind === "video");
    shelf.className = "attached" + (film ? " film" : " n" + media.length);
    shelf.replaceChildren(
      ...media.map((m, i) => {
        const url = `/api/v1/assets/${m.id}/download`,
          view = m.kind === "video"
            ? h("video", { src: url, poster: m.thumb, controls: true, preload: "none", playsinline: true, style: { aspectRatio: m.width && m.height ? `${m.width}/${m.height}` : "16/9" } })
            : h("img", { src: url, alt: m.name });
        const tools = [
          i ? ["Move left", ICONS.left, () => { media.splice(i - 1, 0, media.splice(i, 1)[0]); touch(); drawMedia(); }] : null,
          m.kind === "video" ? ["Use this frame in lists", ICONS.frame, async () => {
            const a = await post(`/assets/${m.id}/still`, { at: view.currentTime });
            m.thumb = a.thumb + "?" + Date.now();
            view.poster = m.thumb;
            toast("That frame is its picture now");
            await reload();
          }] : null,
          ["Remove", "M6 6l12 12M18 6L6 18", () => { media.splice(i, 1); touch(); drawMedia(); }],
        ].filter(Boolean);
        return h("figure", {}, view, h("div.tools", {}, tools.map(([label, path, fn]) => button(icon(path, 16), fn, "round", { title: label, "aria-label": label }))));
      }),
      ...(allowed("image") ? [button([icon(ICONS.plus, 16), media.length ? "Add a picture" : "Add a film or pictures"], pickMedia, "add-media")] : []),
    );
  }
  async function pickMedia() {
    const { assets } = await get("/assets"),
      grid = h("div.picker");
    const box = dialog("Add media", grid);
    for (const a of assets.filter((a) => ["image", "video"].includes(a.kind) && allowed(a.kind) && !media.some((m) => m.id === a.id)))
      grid.append(button([h("img", { src: a.thumb, alt: "", loading: "lazy" }), h("small", {}, a.name)], () => { media.push(a); touch(); drawMedia(); box.close(); }, "asset-tile"));
    if (!grid.children.length) grid.append(empty("Upload films and pictures in Assets first."));
  }

  // ---- out into the world
  const words = () => parts.join("\n\n");
  const files = () => media.map((m) => h("a.btn", { href: `/api/v1/assets/${m.id}/download`, download: m.name }, icon(ICONS.down, 16), m.kind === "video" ? "Get the film" : "Get " + m.name));
  const intent = (p) => "https://x.com/intent/post?text=" + encodeURIComponent(p);
  async function finish(url = "") {
    if (dirty) await save();
    if (url) await patch("/drafts/" + d.id, { posted_url: url });
    await complete({ ...d, was: d.status }, true);
    await reload();
    go("posts", true);
  }
  function postOnX() {
    if (parts.some((p) => !p.trim())) throw Error("Write something first.");
    if (parts.length === 1) window.open(intent(parts[0]), "_blank", "noopener,noreferrer");
    const url = input("", { type: "url", placeholder: "https://x.com/…  (optional)" });
    const box = dialog(
      "Off to X",
      parts.length > 1
        ? h("div.steps", {}, h("p", {}, "Open the parts one after another, each as a reply to the last."), h("div.actions", {}, parts.map((p, i) => h("a.btn", { href: intent(p), target: "_blank", rel: "noopener noreferrer" }, "Part " + (i + 1) + " ↗"))))
        : h("p", {}, "Your words are in X's post box, in a new tab."),
      media.length ? h("div.steps", {}, h("p", {}, "X doesn't take files from a link, so add the media there yourself."), h("div.actions", {}, files())) : null,
      form([field("Link to the post", url)], async () => { await finish(url.value); box.close(); }, "It's posted"),
    );
  }
  async function share() {
    const got = await Promise.all(media.map(async (m) => {
      const r = await fetch(`/api/v1/assets/${m.id}/download`);
      if (!r.ok) throw Error("Download failed.");
      const b = await r.blob();
      return new File([b], m.name, { type: b.type });
    }));
    await navigator.share({ text: words(), ...(got.length ? { files: got } : {}) });
  }

  const history = h("div");
  function drawHistory() {
    history.replaceChildren(
      ...(d.revisions.length
        ? d.revisions.map((r, i) => h("div.listrow", {}, h("span", {}, r.text.slice(0, 90) || "Empty"), button("Bring back", async () => { await post(`/drafts/${d.id}/restore`, { index: i }); dirty = false; await reload(); go("posts/" + d.id, true); }, "quiet"))).reverse()
        : [empty("Earlier versions show up here once you change the text.")]),
    );
  }
  saver.append(h("span", {}, "Not saved yet"), button("Save", keep, "primary", { title: "⌘S" }));
  drawApp();
  drawParts();
  drawMedia();
  drawHistory();

  const done = d.status === "posted";
  const root = h(
    "article.open-post",
    { class: done ? "is-done" : "" },
    h("div.open-head", {}, h("a.back", { href: "#/posts" }, icon(ICONS.left, 18), "Posts"), who, h("div.open-when", {}, done ? h("span.state", {}, "Completed") : [status, when])),
    h("div.paper", {}, written, shelf),
    h(
      "div.out",
      {},
      done
        ? [
            d.posted_url ? h("a.btn", { href: d.posted_url, target: "_blank", rel: "noopener" }, "See it on X ↗") : null,
            button("Back to To post", async () => { await complete(d, false); await reload(); }, ""),
          ]
        : [button("Post on X ↗", postOnX, "primary"), button([tickMark(), "Mark completed"], () => finish(), "")],
      button([icon(ICONS.copy, 16), "Copy text"], () => copyText(words())),
      navigator.share ? button("Share", share) : null,
      h("span.spacer"),
      d.id ? button(icon(ICONS.trash, 17), () => bin([d.id]), "round", { title: "Move to trash", "aria-label": "Move to trash" }) : null,
    ),
    saver,
    h("label.notes", {}, h("span", {}, "Notes"), notes),
    done
      ? null
      : h("details.more", {}, h("summary", {}, "Get media made"), h("p.meta", {}, "Send this post as a brief to your runner. What it makes comes back attached."), button("Order media", async () => {
          const saved = await save();
          await orderForm({ title: "Media for " + (saved.app?.name || saved.text.slice(0, 45) || "a post"), brief: saved.text, material_ids: saved.material_ids, draft_id: saved.id });
        })),
    h("details.more", {}, h("summary", {}, `Earlier versions${d.revisions.length ? " (" + d.revisions.length + ")" : ""}`), history),
  );
  return {
    root,
    id: d.id ?? "new",
    dirty: () => dirty,
    stamp: () => d.updated_at,
    save: keep,
    finish,
    postOnX,
    // Going to another post keeps what was written.
    async leave() {
      if (!dirty || (!d.id && !words().trim() && !media.length)) return true;
      try {
        await save();
        await reload();
        return true;
      } catch (e) {
        toast(e.message);
        return false;
      }
    },
  };
}
