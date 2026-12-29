// Hookmill's page. This file starts everything: the mill is in story.js, the tiles that open are in tiles.js.
import { startTiles } from "./tiles.js";
const $ = (s, el = document) => el.querySelector(s), $$ = (s, el = document) => [...el.querySelectorAll(s)], root = document.documentElement;
const calm = matchMedia("(prefers-reduced-motion: reduce)").matches;

{ // Copy buttons. Plain http has no clipboard API, so there is a second way.
  const copy = async (text) => {
    try { await navigator.clipboard.writeText(text); return true; } catch {}
    const t = Object.assign(document.createElement("textarea"), { value: text }); t.style.cssText = "position:fixed;opacity:0"; document.body.append(t); t.select(); const ok = document.execCommand("copy"); t.remove(); return ok;
  };
  for (const box of $$(".cmd")) {
    const b = document.createElement("button"), pre = $("pre", box); b.type = "button"; b.textContent = "Copy";
    b.addEventListener("click", async () => { const ok = await copy(pre.textContent); b.textContent = ok ? "Copied" : "Select it"; if (!ok) getSelection().selectAllChildren(pre); clearTimeout(b.timer); b.timer = setTimeout(() => { b.textContent = "Copy"; }, 1800); });
    box.append(b);
  }
}

{ // The list: a small Hookmill with six made-up apps
  const POSTS = [
    ["Tidebook", "tidebook", 3, "My daughter asks one question all summer: when does the sand come back? So I built Tidebook.", "todo"],
    ["Kettle", "kettle", 4, "Four minutes ruins green tea. I know because I did it for ten years.", "todo"],
    ["Nightjar", "nightjar", 5, "Something sang outside my window at 3 a.m. and I wanted a name for it.", "todo"],
    ["Windowbox", "windowbox", 2, "I’ve killed eleven basil plants. The twelfth has a page with its own photos.", "todo"],
    ["Paper Signal", "paper-signal", 1, "Ninety notifications a day, and three of them mattered.", "todo"],
    ["Fold Atlas", "fold-atlas", 0, "I drew a walk on a screen, printed it on one sheet and folded it eight times.", "done"],
  ].map(([app, film, icon, text, at], i) => ({ app, film, icon, text, at, i, when: i }));
  const NONE = { todo: "All posted. Go build something.", done: "Tick a post and it lands here.", trash: "Nothing in the trash." }, SAID = { todo: "Back in To post", done: "Completed", trash: "In the trash" };
  const rows = $("#rows"), toast = $("#toast"), say = $("#later-say"), svg = (d) => `<svg viewBox="0 0 24 24" width="20" height="20" aria-hidden="true"><path fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round" d="${d}"/></svg>`;
  const BIN = "M5 7h14M10 7V4.8h4V7M7 7l.8 12.2h8.4L17 7", BACK = "M8.5 6 4.5 10l4 4M5 10h9a5 5 0 0 1 0 10h-3";
  let tab = "todo", days = 30, undo = null, timer, clock = 10;
  const button = (label, path, run) => { const b = document.createElement("button"); b.type = "button"; b.setAttribute("aria-label", label); b.title = label; b.innerHTML = svg(path); b.addEventListener("click", run); return b; };
  function row(p) {
    const li = document.createElement("li"); li.dataset.i = p.i;
    const tick = document.createElement("button"); tick.type = "button"; tick.className = "tick"; tick.setAttribute("role", "checkbox"); tick.setAttribute("aria-checked", p.at === "done"); tick.setAttribute("aria-label", `${p.app}: completed`);
    tick.innerHTML = '<i><svg viewBox="0 0 24 24" aria-hidden="true"><path fill="none" stroke="currentColor" stroke-width="3.4" stroke-linecap="round" stroke-linejoin="round" d="m5.5 12.5 4.2 4.2 8.8-9.4"/></svg></i>';
    tick.addEventListener("click", () => { const on = tick.getAttribute("aria-checked") !== "true"; tick.setAttribute("aria-checked", on); setTimeout(() => move([p], on ? "done" : "todo"), calm ? 0 : 340); });
    const reel = document.createElement("div"); reel.className = "reel"; reel.style.backgroundImage = `url(scene/img/${p.film}.webp)`;
    const say = document.createElement("div"); say.innerHTML = '<p class="about"><i></i><span></span></p><p class="words"></p>'; $("i", say).style.backgroundPosition = `${p.icon * 20}% 0`; $("span", say).textContent = p.app; $(".words", say).textContent = p.text;
    const act = document.createElement("div"); act.className = "act"; if (p.at === "trash") act.append(button(`Restore ${p.app}`, BACK, () => move([p], "todo"))); else act.append(button(`Move ${p.app} to the trash`, BIN, () => move([p], "trash")));
    li.append(tick, reel, say, act); return li;
  }
  function draw() {
    const was = new Map($$("li", rows).map((li) => [li.dataset.i, li.getBoundingClientRect().top])), list = POSTS.filter((p) => p.at === tab).sort((a, b) => (tab === "todo" ? a.when - b.when : b.when - a.when));
    rows.className = tab; rows.replaceChildren(...list.map(row)); $("#none").hidden = list.length > 0; $("#none").textContent = NONE[tab];
    for (const b of $$(".tabs button")) { b.setAttribute("aria-selected", b.dataset.tab === tab); $("b", b).textContent = POSTS.filter((p) => p.at === b.dataset.tab).length; }
    if (calm) return;
    for (const li of $$("li", rows)) { const y = was.get(li.dataset.i); if (y === undefined) continue; const by = y - li.getBoundingClientRect().top; if (by) li.animate([{ transform: `translateY(${by}px)` }, { transform: "none" }], { duration: 420, easing: "cubic-bezier(.2,.8,.2,1)" }); }
  }
  function move(list, at, words) {
    if (!list.length) return; const before = list.map((p) => [p, p.at, p.when]);
    for (const p of list) { p.when = at === "todo" ? p.i : ++clock; p.at = at; } draw();
    undo = () => { for (const [p, a, w] of before) { p.at = a; p.when = w; } draw(); }; toast.firstElementChild.textContent = words || SAID[at]; toast.classList.add("on"); clearTimeout(timer); timer = setTimeout(() => toast.classList.remove("on"), 5000);
  }
  $("button", toast).addEventListener("click", () => { undo?.(); toast.classList.remove("on"); });
  for (const b of $$(".tabs button")) b.addEventListener("click", () => { tab = b.dataset.tab; draw(); });
  const choices = $$(".days button");
  for (const b of choices) {
    b.addEventListener("click", () => { days = +b.dataset.days; choices.forEach((o) => { o.setAttribute("aria-checked", o === b); o.tabIndex = o === b ? 0 : -1; }); });
    b.addEventListener("keydown", (e) => { const d = { ArrowRight: 1, ArrowDown: 1, ArrowLeft: -1, ArrowUp: -1 }[e.key]; if (!d) return; e.preventDefault(); const n = choices[(choices.indexOf(b) + d + choices.length) % choices.length]; n.click(); n.focus(); });
    b.tabIndex = b.getAttribute("aria-checked") === "true" ? 0 : -1;
  }
  $("#later").addEventListener("click", () => {
    const list = POSTS.filter((p) => p.at === "done"), n = list.length; if (days && n) move(list, "trash", n === 1 ? "One post went to the trash" : `${n} posts went to the trash`);
    say.textContent = !days ? "Thirty days later, everything is still in Completed. You said never." : !n ? "Nothing in Completed, so nothing happened. Tick something first." : `A month later: ${n === 1 ? "one completed post" : n + " completed posts"} moved to the trash. You can still get ${n === 1 ? "it" : "them"} back.`;
  });
  draw();
}

{ // The film
  const stage = $("#film-stage"), video = $("#film-video"), fail = () => { stage.classList.remove("playing"); $("#film-err").hidden = false; };
  $("#film-play").addEventListener("click", () => { video.controls = true; video.play().catch(fail); });
  video.addEventListener("play", () => stage.classList.add("playing")); video.addEventListener("ended", () => { video.controls = false; stage.classList.remove("playing"); video.load(); });
  $("source", video).addEventListener("error", fail);
}

// ------------------------------------------------------------------ the bar, the links and the story
const tiles = startTiles({ calm }), nav = $(".nav"), theme = $("meta[name=theme-color]"); let story = null, last = scrollY;
function onScroll() {
  const y = scrollY; story?.scroll(y);
  if (Math.abs(y - last) > 6) { nav.classList.toggle("away", y > last && y > innerHeight * 0.4); last = y; }
  const at = (story ? story.over(y) : y < $(".story").offsetHeight - 80) ? "story" : "calm"; if (root.dataset.at !== at) { root.dataset.at = at; theme.content = at === "story" ? "#216048" : "#f8f4e4"; }
}
addEventListener("scroll", onScroll, { passive: true }); addEventListener("resize", onScroll);
const jump = (id, smooth = true) => {
  if (tiles.open(id)) return; const y = story?.places()[id], how = smooth && !calm ? "smooth" : "instant";
  if (y !== undefined) scrollTo({ top: y, behavior: how }); else (id === "top" ? document.body : document.getElementById(id))?.scrollIntoView({ behavior: how });
};
document.addEventListener("click", (e) => {
  const a = e.target.closest('a[href^="#"]'); if (!a) return;
  e.preventDefault(); const id = a.getAttribute("href").slice(1); history.replaceState(null, "", id === "top" ? location.pathname : "#" + id); jump(id);
  if (a.classList.contains("skip")) $(".tabs button").focus({ preventScroll: true });
});
addEventListener("hashchange", () => jump(decodeURIComponent(location.hash.slice(1)) || "top"));
if (root.classList.contains("live")) {
  try { const { startStory } = await import("./story.js"); story = await startStory(); }
  catch (e) { console.warn("3D is off:", e); root.classList.remove("live", "ready"); }
}
onScroll();
if (location.hash.length > 1) jump(decodeURIComponent(location.hash.slice(1)), false);
