// Joins the page and the mill: the scroll goes in, words come out, and the crank is in the visitor's hand.
import { END, REST, createScene } from "./scene/scene.js";
import { AXLE, HOPPER, MOUTH } from "./scene/mill.js";
const $ = (s, el = document) => el.querySelector(s), $$ = (s, el = document) => [...el.querySelectorAll(s)];
const ramp = (a, b, x) => { const t = Math.min(1, Math.max(0, (x - a) / (b - a))); return t * t * (3 - 2 * t); };
// when each text is there, in the story's own measure: it comes, stays, goes
const WHEN = { pour: [0.62, 0.86, 1.36, 1.54], voice: [1.66, 1.88, 2.34, 2.52], out: [2.7, 2.92, 3.46, 3.62], tick: [3.72, 3.92, 4.4, 4.58], clean: [4.74, 4.96, 5.6, 5.78], start: [6.0, 6.26, 99, 100] };
const LABELS = [["what you made", HOPPER, [0.2, -0.6, 0]], ["your voice", AXLE, [-2.2, 0.15, 1.2]], ["the post", MOUTH, [0.6, 0.25, -0.6]]];
const SCREENS = 7.4;                                    // the whole story, in screens of scrolling

export async function startStory() {
  const root = document.documentElement, story = $(".story"), stage = $(".stage"), hero = $(".hero"), steps = $$(".step"), labels = $("#labels"), counted = $("#counted");
  await Promise.all(['650 40px "Bricolage Grotesque"', '500 40px "Instrument Sans"'].map((f) => document.fonts.load(f))).catch(() => {});   // the cards are printed in the page's own type
  const scene = await createScene({ canvas: $("#scene") });
  const pins = LABELS.map(([t, p, o]) => { const e = document.createElement("span"); e.textContent = t; labels.append(e); return { e, at: p.map((v, i) => v + o[i]) }; });
  let top = 0, screen = 1;
  const at = (y) => ((y - top) / screen) * (END / SCREENS);
  function measure() {
    const w = stage.clientWidth, h = stage.clientHeight, layout = window.millLayout(w, h); screen = (story.offsetHeight - h) / SCREENS; top = story.offsetTop; root.dataset.layout = layout;
    const a = $(".actions", hero), was = a.style.transform; a.style.transform = "none"; const text = (a.getBoundingClientRect().bottom - stage.getBoundingClientRect().top) / h; a.style.transform = was;
    const hint = $(".hint", hero); scene.resize(w, h, layout, text, (hero.offsetHeight - hint.offsetHeight - 4) / h);   // a phone's browser bars make the hero shorter than the stage
  }
  const show = (el, k, y) => { el.style.opacity = k.toFixed(3); el.style.visibility = k < 0.004 ? "hidden" : "visible"; const [a, b] = (el.parts ||= [el.firstElementChild, [...el.children].slice(1)]); a.style.transform = `translateY(${y.toFixed(1)}px)`; for (const e of b) e.style.transform = `translateY(${(y * 1.7).toFixed(1)}px)`; };   // near things move faster
  scene.onFrame = (u, s) => {
    const go = ramp(0.12, 0.5, u); show(hero, 1 - go, -go * 130);
    for (const el of steps) { const [a, b, c, d] = WHEN[el.dataset.step], i = ramp(a, b, u), o = ramp(c, d, u); show(el, i * (1 - o), (1 - i) * 70 - o * 90); }
    const l = ramp(1.86, 2.0, u) * (1 - ramp(2.3, 2.42, u)); labels.style.opacity = l;
    if (l > 0) for (const { e, at } of pins) { const [x, y] = scene.point(at[1] > 8 ? [at[0], at[1] + 0.8, at[2]] : at); e.style.transform = `translate(${Math.round(x)}px, ${Math.round(y)}px) translate(-50%, -50%)`; }
    stage.classList.toggle("hand", s.hover === "crank" && u < 0.45);
  };
  scene.onMill = () => { const n = scene.made; counted.textContent = n === 1 ? "One post. Go on." : n < 6 ? `${n} posts. It’s that kind of day.` : "Six posts. Maybe save some for tomorrow."; };
  measure(); scene.setScroll(at(scrollY), true); root.dataset.shadows = scene.shadows;
  new ResizeObserver(() => { measure(); scene.setScroll(at(scrollY)); }).observe(stage);

  const tell = (e, inside) => { const r = stage.getBoundingClientRect(); scene.pointer(e.clientX - r.left, e.clientY - r.top, inside && e.clientY < r.bottom); };
  addEventListener("pointermove", (e) => { tell(e, e.pointerType !== "touch" || holding); }, { passive: true });
  root.addEventListener("pointerleave", (e) => tell(e, false));
  let holding = false, moved = 0;
  stage.addEventListener("pointerdown", (e) => {
    if (e.target.closest("a, button") || e.button) return; tell(e, true); moved = performance.now();
    if (scene.grab()) { holding = true; stage.setPointerCapture(e.pointerId); stage.classList.add("held"); e.preventDefault(); }
  });
  // a finger on the crank turns it; everywhere else it scrolls the page
  stage.addEventListener("touchstart", (e) => { if (holding) e.preventDefault(); }, { passive: false }); stage.addEventListener("touchmove", (e) => { if (holding) e.preventDefault(); }, { passive: false });
  const drop = (e) => { if (holding) { holding = false; stage.classList.remove("held"); scene.release(); if (performance.now() - moved < 220) scene.crank(); } if (e.pointerType === "touch") tell(e, false); };
  stage.addEventListener("pointerup", (e) => { const was = holding; drop(e); if (!was && scene.hover === "mill" && !e.target.closest("a, button") && performance.now() - moved < 350) scene.crank(); });
  stage.addEventListener("pointercancel", drop);
  $("#turn").addEventListener("click", () => scene.crank());

  let near = true;
  const run = () => (near && !document.hidden && !root.classList.contains("reading") ? scene.start() : scene.stop());
  new IntersectionObserver(([e]) => { near = e.isIntersecting; run(); }).observe(stage);
  document.addEventListener("visibilitychange", run); addEventListener("reading", run); run();
  requestAnimationFrame(() => root.classList.add("ready"));
  return { scene, scroll: (y) => scene.setScroll(at(y)), over: (y) => at(y) < END + 0.75, places: () => Object.fromEntries(Object.entries(REST).map(([k, v]) => [k, top + ((v * SCREENS) / END) * screen])) };
}
