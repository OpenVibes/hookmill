(() => {
  const reduce = matchMedia("(prefers-reduced-motion: reduce)").matches;
  const $ = (s, r = document) => r.querySelector(s);
  const $$ = (s, r = document) => [...r.querySelectorAll(s)];

  const nav = $("#nav");
  addEventListener("scroll", () => nav.classList.toggle("scrolled", scrollY > 8), { passive: true });

  /* hero: a conveyor of material cards drifting right; near the pointer they press into lemon post cards */
  const cv = $("#field"), cx = cv.getContext("2d");
  let W, H, dpr, cards = [], running = true, mx = -999, my = -999, last = performance.now();
  const KINDS = ["commit", "apk", "film", "note", "shot"];
  function size() {
    dpr = Math.min(devicePixelRatio || 1, 2);
    W = cv.clientWidth; H = cv.clientHeight;
    cv.width = W * dpr; cv.height = H * dpr; cx.setTransform(dpr, 0, 0, dpr, 0, 0);
    cards = [];
    const lanes = Math.max(5, Math.floor(H / 64));
    for (let l = 0; l < lanes; l++) {
      const speed = 10 + Math.random() * 18, y = 24 + l * (H - 48) / lanes;
      for (let x = -Math.random() * 200; x < W + 200; x += 150 + Math.random() * 140)
        cards.push({ x, y: y + (Math.random() * 10 - 5), speed, kind: KINDS[(Math.random() * KINDS.length) | 0], press: 0, w: 74 + Math.random() * 30 });
    }
  }
  function rr(x, y, w, h, r) { cx.beginPath(); cx.roundRect ? cx.roundRect(x, y, w, h, r) : cx.rect(x, y, w, h); }
  function drawCard(c) {
    const p = c.press, w = c.w, h = 40;
    cx.save(); cx.translate(c.x, c.y);
    // material face
    cx.globalAlpha = 0.5 * (1 - p) + 0.05;
    cx.fillStyle = "#1D1D1F"; cx.strokeStyle = "#2C2C2F"; rr(0, 0, w, h, 6); cx.fill(); cx.stroke();
    cx.fillStyle = "#97979A";
    if (c.kind === "commit") { cx.beginPath(); cx.arc(12, 20, 4, 0, 7); cx.fill(); cx.fillRect(20, 18, w - 30, 3); }
    else if (c.kind === "apk") { rr(8, 8, 14, 24, 3); cx.stroke(); cx.fillRect(28, 14, w - 38, 3); cx.fillRect(28, 22, w - 50, 3); }
    else if (c.kind === "film") { cx.beginPath(); cx.moveTo(10, 12); cx.lineTo(22, 20); cx.lineTo(10, 28); cx.fill(); cx.fillRect(28, 18, w - 38, 3); }
    else if (c.kind === "note") { for (let i = 0; i < 3; i++) cx.fillRect(10, 11 + i * 8, w - 20 - i * 12, 3); }
    else { rr(8, 8, w - 16, h - 16, 3); cx.stroke(); }
    // post face
    if (p > 0.01) {
      cx.globalAlpha = p * 0.9;
      cx.fillStyle = "#EDE35B"; rr(0, 0, w, h, 6); cx.fill();
      cx.fillStyle = "#0E0E0F";
      cx.beginPath(); cx.arc(11, 12, 4, 0, 7); cx.fill();
      cx.fillRect(19, 10, w - 30, 3); cx.fillRect(9, 21, w - 18, 3); cx.fillRect(9, 28, w - 34, 3);
    }
    cx.restore();
  }
  function draw(now) {
    if (!running) return;
    const dt = Math.min(0.05, (now - last) / 1000); last = now;
    cx.clearRect(0, 0, W, H);
    for (const c of cards) {
      if (!reduce) c.x += c.speed * dt;
      if (c.x > W + 40) c.x = -c.w - Math.random() * 60;
      const d = Math.hypot(c.x + c.w / 2 - mx, c.y + 20 - my);
      const target = d < 150 ? 1 - d / 150 : 0;
      c.press += (Math.min(1, target * 1.6) - c.press) * 0.12;
      drawCard(c);
    }
    const g = cx.createLinearGradient(0, 0, W, 0);
    g.addColorStop(0, "rgba(14,14,15,.94)"); g.addColorStop(0.55, "rgba(14,14,15,.6)"); g.addColorStop(1, "rgba(14,14,15,.38)");
    cx.globalAlpha = 1; cx.fillStyle = g; cx.fillRect(0, 0, W, H);
    requestAnimationFrame(draw);
  }
  size(); addEventListener("resize", size);
  addEventListener("pointermove", e => { const b = cv.getBoundingClientRect(); mx = e.clientX - b.left; my = e.clientY - b.top; }, { passive: true });
  if (reduce) { draw(performance.now()); running = false; }
  else {
    new IntersectionObserver(([e]) => { const was = running; running = e.isIntersecting && !document.hidden; if (running && !was) { last = performance.now(); requestAnimationFrame(draw); } }).observe(cv);
    document.addEventListener("visibilitychange", () => { const was = running; running = !document.hidden; if (running && !was) { last = performance.now(); requestAnimationFrame(draw); } });
    requestAnimationFrame(draw);
  }

  /* headline word */
  const words = ["build", "film", "fix", "app", "update"];
  const sw = $("#swap"); let wi = 0;
  if (!reduce) setInterval(() => {
    sw.classList.add("out");
    setTimeout(() => { wi = (wi + 1) % words.length; sw.textContent = words[wi]; sw.classList.remove("out"); }, 260);
  }, 2400);

  /* live mock */
  const mock = $("#mock"), mat = $("#mat"), gen = $("#gen"), ideas = $("#ideas"), order = $("#order"), ost = $("#ost"), notes = $("#notes"), poster = $("#poster");
  const MATERIAL = ["Lanternly 0.4.0 apk", "launch-cut-v6.mp4 · 0:12", "14 commits", "Codex: offline sync"];
  const IDEAS = [
    { angle: "launch", text: "Lanternly 0.4.0 is out. It syncs offline now, and the whole thing is a 4.8 MB APK." },
    { angle: "one-liner", text: "Fourteen commits today. Thirteen were the same bug wearing different hats." },
  ];
  const NOTES = ["Brief received.", "Reading 4 pieces of material…", "Drawing the poster at 1080×1350.", "Wrote out/poster.png and out/post.txt."];
  let busy = false;
  const xcount = t => [...t].reduce((n, ch) => n + (ch.codePointAt(0) > 0x2000 ? 2 : 1), 0);
  function ring(n) {
    const r = 5, c = 2 * Math.PI * r, f = Math.min(1, n / 280);
    return `<svg viewBox="0 0 14 14"><circle cx="7" cy="7" r="${r}" stroke="#29292C"/><circle cx="7" cy="7" r="${r}" stroke="#EDE35B" stroke-dasharray="${c}" stroke-dashoffset="${c * (1 - f)}"/></svg>${n}/280`;
  }
  function typeInto(el, text, ringEl, done) {
    if (reduce) { el.textContent = text; ringEl.innerHTML = ring(xcount(text)); return done && done(); }
    let i = 0;
    const t = setInterval(() => { i += 2; const s = text.slice(0, i); el.textContent = s; ringEl.innerHTML = ring(xcount(s)); if (i >= text.length) { clearInterval(t); done && done(); } }, 22);
  }
  function run() {
    if (busy) return; busy = true;
    mat.innerHTML = ""; ideas.innerHTML = ""; notes.innerHTML = ""; order.classList.remove("on"); poster.classList.remove("done");
    ost.className = "st"; ost.textContent = "queued";
    MATERIAL.forEach((m, k) => setTimeout(() => { const c = document.createElement("span"); c.className = "chip"; c.innerHTML = `<i></i>${m}`; mat.appendChild(c); }, 200 + k * 220));
    setTimeout(() => { gen.classList.add("busy"); gen.textContent = "Thinking…"; }, 1300);
    setTimeout(() => {
      gen.classList.remove("busy"); gen.textContent = "Generate ideas";
      IDEAS.forEach((it, k) => setTimeout(() => {
        const d = document.createElement("div"); d.className = "idea";
        d.innerHTML = `<div class="idea-top"><span class="angle">${it.angle}</span><span class="ring"></span></div><p></p><div class="acts"><b>Keep</b>${k === 0 ? '<b class="go">Order it ↗</b>' : ""}</div>`;
        ideas.appendChild(d); typeInto($("p", d), it.text, $(".ring", d));
      }, k * 900));
    }, 2200);
    setTimeout(() => {
      order.classList.add("on");
      setTimeout(() => { ost.className = "st working"; ost.textContent = "working"; }, 500);
      NOTES.forEach((n, k) => setTimeout(() => {
        const d = document.createElement("div"); d.textContent = "› " + n; notes.appendChild(d);
        while (notes.children.length > 3) notes.firstChild.remove();
      }, 700 + k * 650));
      setTimeout(() => { ost.className = "st done"; ost.textContent = "done"; poster.classList.add("done"); busy = false; }, 700 + NOTES.length * 650 + 200);
    }, 4600);
  }
  gen.addEventListener("click", run);
  let auto;
  new IntersectionObserver(([e]) => {
    if (e.isIntersecting) { if (!auto) { setTimeout(run, 600); auto = setInterval(() => !document.hidden && run(), 11000); } }
    else { clearInterval(auto); auto = null; }
  }).observe(mock);
  if (!reduce && matchMedia("(hover:hover)").matches) {
    mock.addEventListener("pointermove", e => { const b = mock.getBoundingClientRect(); mock.style.setProperty("--ry", ((e.clientX - b.left) / b.width - 0.5) * 6 + "deg"); mock.style.setProperty("--rx", -((e.clientY - b.top) / b.height - 0.5) * 5 + "deg"); });
    mock.addEventListener("pointerleave", () => { mock.style.setProperty("--ry", "0deg"); mock.style.setProperty("--rx", "0deg"); });
  }

  /* stats count up */
  const sio = new IntersectionObserver(es => es.forEach(e => {
    if (!e.isIntersecting) return; sio.unobserve(e.target);
    const b = e.target, to = +b.dataset.to, t0 = performance.now();
    const tick = now => { const p = reduce ? 1 : Math.min(1, (now - t0) / 1100); b.textContent = Math.round(to * (1 - Math.pow(1 - p, 3))); if (p < 1) requestAnimationFrame(tick); };
    requestAnimationFrame(tick);
  }), { threshold: 0.6 });
  $$(".stats b").forEach(b => sio.observe(b));

  /* feature cards: tilt + spotlight */
  if (!reduce && matchMedia("(hover:hover)").matches) $$(".card").forEach(c => {
    c.addEventListener("pointermove", e => {
      const b = c.getBoundingClientRect(), x = (e.clientX - b.left) / b.width, y = (e.clientY - b.top) / b.height;
      c.style.setProperty("--mx", x * 100 + "%"); c.style.setProperty("--my", y * 100 + "%");
      c.style.setProperty("--ry", (x - 0.5) * 6 + "deg"); c.style.setProperty("--rx", -(y - 0.5) * 6 + "deg");
    });
    c.addEventListener("pointerleave", () => { c.style.setProperty("--rx", "0deg"); c.style.setProperty("--ry", "0deg"); });
  });

  /* screenshot tabs */
  const ALT = {
    today: "The Today page: the day's material with its story and a picture, and suggested posts with their angle, a media hint and Order it, Keep as draft and Dismiss.",
    draft: "The draft editor: post text with a live 280-character ring, an attached image, a plain post preview and Copy text, Share and Post on X.",
    order: "A finished order: the brief, the runner's notes, and the poster the agent made.",
    assets: "The Assets page: a grid of posters and a clip made by agents or uploaded, with kind and order filters.",
    voice: "The Voice page: the writing rules and example posts every suggestion follows.",
    drafts: "The drafts board: columns for Draft, Ready and Posted with each post's character count.",
  };
  const shot = $("#shot");
  $$(".tabs button").forEach(b => b.addEventListener("click", () => {
    $$(".tabs button").forEach(x => x.setAttribute("aria-selected", x === b));
    shot.classList.add("fade");
    setTimeout(() => { shot.src = `assets/shots/${b.dataset.shot}.webp`; shot.alt = ALT[b.dataset.shot]; }, 180);
    shot.onload = () => shot.classList.remove("fade");
  }));

  /* copy buttons */
  $$(".copy").forEach(btn => btn.addEventListener("click", async () => {
    const text = btn.parentElement.querySelector("code").textContent;
    try { await navigator.clipboard.writeText(text); }
    catch { const t = document.createElement("textarea"); t.value = text; document.body.appendChild(t); t.select(); document.execCommand("copy"); t.remove(); }
    btn.textContent = "Copied"; btn.classList.add("ok");
    setTimeout(() => { btn.textContent = "Copy"; btn.classList.remove("ok"); }, 1400);
  }));

  /* reveal on scroll */
  const rv = $$(".features .card, .stats > div, .facts > div, .steps li, .node, h2, .kicker, .frame");
  rv.forEach(el => el.classList.add("reveal"));
  const io = new IntersectionObserver(es => es.forEach(e => { if (e.isIntersecting) { e.target.classList.add("in"); io.unobserve(e.target); } }), { threshold: 0.15 });
  rv.forEach((el, i) => { el.style.transitionDelay = (i % 3) * 70 + "ms"; io.observe(el); });
})();
