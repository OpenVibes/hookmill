// How apps, media and ticks look wherever a post is listed.
import { h } from "./ui.js";

const hue = (name) => [...name].reduce((n, c) => (n * 31 + c.charCodeAt(0)) % 360, 7);

// The app's icon, or its first letter on a colour of its own.
export function appMark(app, size = 22) {
  const box = { width: size + "px", height: size + "px" };
  if (app?.icon)
    return h("img.app-mark", { src: app.icon, alt: "", style: box, loading: "lazy" });
  const name = app?.name || "";
  return h(
    "span.app-mark.letter",
    {
      "aria-hidden": "true",
      style: {
        ...box,
        fontSize: size * 0.52 + "px",
        ...(name ? { background: `hsl(${hue(name)} 42% 34%)`, color: "#fff" } : {}),
      },
    },
    name ? name[0].toUpperCase() : "·",
  );
}

export const clock = (s) =>
  Math.floor(s / 60) + ":" + String(Math.round(s % 60)).padStart(2, "0");

// Point at a video (or at its row, the `trigger`) and it plays a few silent seconds.
function playOnHover(box, src, trigger) {
  let video = null,
    wait;
  const stop = () => {
    clearTimeout(wait);
    if (!video) return;
    const old = video;
    video = null;
    old.classList.remove("on");
    setTimeout(() => old.remove(), 220);
  };
  trigger.addEventListener("pointerenter", (e) => {
    if (e.pointerType === "touch") return;
    wait = setTimeout(() => {
      video = h("video", { src, loop: true, playsinline: true, preload: "auto", "aria-hidden": "true" });
      video.muted = true;
      video.addEventListener("playing", (e) => e.target.classList.add("on"), { once: true });
      box.append(video);
      video.play().catch(() => {});
    }, 160);
  });
  trigger.addEventListener("pointerleave", stop);
}

// What is attached to a post, as one picture: a still with its length, or the pictures side by side.
export function mediaThumb(media, trigger) {
  const shown = media.filter((m) => m.thumb);
  if (!shown.length)
    return h("span.media.none", { title: "No media yet" }, h("span", {}, "Aa"));
  const video = shown.find((m) => m.kind === "video");
  const box = h(
    "span.media",
    { class: shown.length > 1 ? "many n" + Math.min(4, shown.length) : "" },
    shown.slice(0, 4).map((m) => h("img", { src: m.thumb, alt: m.name, loading: "lazy" })),
    video
      ? h("span.length", {}, h("i.play"), video.duration ? clock(video.duration) : "Video")
      : shown.length > 1
        ? h("span.length", {}, shown.length + " pictures")
        : null,
  );
  if (video?.preview) playOnHover(box, video.preview, trigger || box);
  return box;
}

const NS = "http://www.w3.org/2000/svg";
export function icon(path, size = 18) {
  const svg = document.createElementNS(NS, "svg");
  svg.setAttribute("viewBox", "0 0 24 24");
  svg.setAttribute("width", size);
  svg.setAttribute("height", size);
  svg.setAttribute("aria-hidden", "true");
  svg.classList.add("ico");
  for (const d of [].concat(path)) {
    const p = document.createElementNS(NS, "path");
    p.setAttribute("d", d);
    svg.append(p);
  }
  return svg;
}
export const ICONS = {
  trash: ["M4 7h16", "M9 7V4h6v3", "M6 7l1 13h10l1-13", "M10 11v5M14 11v5"],
  copy: ["M9 9h11v11H9z", "M5 15H4V4h11v1"],
  back: ["M4 9h10a6 6 0 0 1 0 12H9", "M8 5L4 9l4 4"],
  search: ["M10.5 4a6.5 6.5 0 1 0 0 13a6.5 6.5 0 0 0 0-13z", "M15.5 15.5L21 21"],
  down: ["M12 4v12", "M7 11l5 5 5-5", "M4 20h16"],
  plus: ["M12 5v14M5 12h14"],
  left: ["M15 5l-7 7 7 7"],
  frame: ["M4 6h16v12H4z", "M8 6v12M16 6v12"],
  day: ["M4 6h16v14H4z", "M4 10h16M8 3v4M16 3v4"],
};

// The round box that completes a post. `fn` says whether it worked.
export function tick(done, fn) {
  const label = () => (box.classList.contains("on") ? "Not completed after all" : "Mark as completed");
  const box = h(
    "button.tick",
    {
      type: "button",
      class: done ? "on" : "",
      role: "checkbox",
      "aria-checked": String(done),
      onclick: async (e) => {
        e.preventDefault();
        e.stopPropagation();
        const on = box.classList.toggle("on");
        say(on);
        if (!(await fn(on))) {
          box.classList.toggle("on", !on);
          say(!on);
        }
      },
    },
    icon("M6 12.5l4 4 8-9", 16),
  );
  const say = (on) => {
    box.setAttribute("aria-checked", String(on));
    box.title = label();
    box.setAttribute("aria-label", label());
  };
  say(done);
  return box;
}

export const calm = () => matchMedia("(prefers-reduced-motion: reduce)").matches;

// Everything in `list` that is still there after `change` glides to its new place.
export function glide(list, change) {
  const where = new Map([...list.children].map((el) => [el.dataset.key, el.getBoundingClientRect().top]));
  change();
  if (calm()) return;
  for (const el of list.children) {
    const was = where.get(el.dataset.key);
    if (was === undefined) continue;
    const by = was - el.getBoundingClientRect().top;
    if (by && Math.abs(by) < 1500)
      el.animate([{ transform: `translateY(${by}px)` }, { transform: "none" }], {
        duration: 380,
        easing: "cubic-bezier(.2,.8,.2,1)",
      });
  }
}
