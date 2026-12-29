// One mill, one light, one camera. Everything is worked out from a single number, the place in the story `u`,
// and from how far the visitor has turned the crank.
import { T, C, arc, clamp, damp, hump, image, in2, io3, lanes, mix, ramp, rnd, seg } from "./kit.js";
import { AXLE, HOPPER, makeMill } from "./mill.js";
import { inHopper, makeDays, makeThings } from "./things.js";
import { POSTS, SPREAD, emerge, makeCards } from "./cards.js";

export const END = 7;
export const REST = { top: 0, pour: 1.1, voice: 2.1, out: 3.4, tick: 4.28, clean: 5.35, start: 6.7 };
const U = { pour: [0.62, 1.5], open: [1.5, 1.86], shut: [2.36, 2.62], out: 2.62, line: 3.5, tick: 3.88, away: [4.36, 4.86], days: [4.92, 5.5], home: [5.72, 6.2] };
// on a phone the posts stand in two columns instead of three
const NARROW = { 3.1: [0, 4.9, 3.5, 4.2, 5.9], 3.5: [0, 4.9, 3.5, 4.2, 5.9], 3.9: [0.1, 4.9, 3.5, 4.3, 5.9], 4.34: [0.1, 4.9, 3.5, 4.3, 5.9] };
const FOV = 27, TAU = Math.PI * 2;

// ------------------------------------------------------------------ the camera: what has to be in the picture, and from where
// [when, box middle x y z, half width, half height, angle, height]
const STOPS = [
  [0, 0.35, 4.35, 0.6, 4.7, 5.1, 25, 13], [0.3, 0.35, 4.35, 0.6, 4.7, 5.1, 23, 13],
  [0.9, 0, 6.3, 0, 4.7, 5.8, 14, 20], [1.42, 0, 6.0, 0, 4.7, 5.8, 9, 19],
  [1.92, -1.1, 4.8, 0.4, 5.1, 5.3, 21, 9], [2.32, -1.1, 4.8, 0.4, 5.1, 5.3, 25, 9],
  [2.8, 0, 4.4, 1, 4.6, 5.0, 14, 10], [3.1, 0, 4.6, 3.5, 6.0, 5.6, 2, 7], [3.5, 0, 4.6, 3.5, 6.0, 5.6, -2, 7],
  [3.9, 0.2, 4.6, 3.8, 6.0, 5.4, -7, 8], [4.34, 0.2, 4.6, 3.8, 6.0, 5.4, -4, 8],
  [4.9, 0.9, 3.7, 1.6, 4.9, 4.7, 24, 21], [5.5, 0.9, 3.7, 1.6, 4.9, 4.7, 21, 20],
  [6.1, 0.45, 4.7, 0, 4.1, 5.1, 26, 10], [END, 0.45, 4.7, 0, 4.1, 5.1, 30, 10],
];
// which part of the window the box may fill: x0, y0, x1, y1
export const PLACES = { wide: [0.47, 0.1, 0.985, 0.95], tall: [0.05, 0.46, 0.95, 0.965], low: [0.5, 0.12, 0.99, 0.96], still: [0.05, 0.05, 0.95, 0.95], cards: [0.05, 0.04, 0.95, 0.86] };

/** Draws a small plate under a lamp: is it lit, and is it dark where something is in the way? */
function shadowsWork(renderer) {
  const s = new T.Scene(), cam = new T.PerspectiveCamera(40, 1, 0.1, 20), sun = new T.DirectionalLight("#ffffff", 3), white = new T.MeshPhysicalMaterial({ color: "#ffffff", roughness: 1 }), r = 32;
  sun.position.set(0, 0, 5); sun.castShadow = true; sun.shadow.mapSize.setScalar(256); sun.shadow.bias = -0.002; Object.assign(sun.shadow.camera, { left: -3, right: 3, top: 3, bottom: -3, near: 0.5, far: 12 });
  const back = new T.Mesh(new T.PlaneGeometry(6, 6), white), lid = new T.Mesh(new T.BoxGeometry(1.4, 6, 0.1), white); back.receiveShadow = true; lid.castShadow = true; lid.position.set(-1.4, 0, 3); s.add(back, lid, sun, sun.target);
  const size = renderer.getSize(new T.Vector2()), ratio = renderer.getPixelRatio(), gl = renderer.getContext(), px = new Uint8Array(4); renderer.setPixelRatio(1); renderer.setSize(r, r, false);
  cam.position.set(4, 0, 5); cam.lookAt(-0.4, 0, 0); renderer.render(s, cam);
  const read = (x) => { const p = new T.Vector3(x, 0, 0).project(cam); gl.readPixels(Math.round((p.x * 0.5 + 0.5) * r), r / 2, 1, 1, gl.RGBA, gl.UNSIGNED_BYTE, px); return px[0]; };
  const lit = read(1), shade = read(-1.4); renderer.setPixelRatio(ratio); renderer.setSize(size.x, size.y, false); back.geometry.dispose(); lid.geometry.dispose(); white.dispose(); sun.shadow.map?.dispose();
  return lit > 120 && shade < lit * 0.6;
}

/** Floor and wall in one bent sheet, as in a photo studio. Its light is that of a sheet without a bend. */
export function makeRoom(scene, color) {
  const back = -16, R = 9, line = [[120, 0], [30, 0], [back + R, 0]], pos = [], idx = [], X = [-160, -40, 0, 40, 160], n = X.length;
  for (let i = 1; i <= 24; i++) { const a = ((i / 24) * Math.PI) / 2; line.push([back + R - Math.sin(a) * R, R - Math.cos(a) * R]); } line.push([back, 26], [back, 120]);
  for (const [z, y] of line) for (const x of X) pos.push(x, y, z);
  for (let j = 0; j < line.length - 1; j++) for (let i = 0; i < n - 1; i++) { const a = j * n + i; idx.push(a, a + 1, a + n, a + 1, a + n + 1, a + n); }
  const g = new T.BufferGeometry(), m = new T.MeshPhysicalMaterial({ color, roughness: 0.96, specularIntensity: 0.06 }); g.setAttribute("position", new T.Float32BufferAttribute(pos, 3)); g.setIndex(idx); g.setAttribute("normal", new T.Float32BufferAttribute(pos.map((_, i) => [0, 0.707, 0.707][i % 3]), 3));
  const o = new T.Mesh(g, m); o.receiveShadow = true; o.frustumCulled = false; scene.add(o); return o;
}
export function studio() {
  const s = new T.Scene(), lamp = (w, h, x, y, z, v) => { const o = new T.Mesh(new T.PlaneGeometry(w, h), new T.MeshBasicMaterial({ color: new T.Color(v, v * 0.96, v * 0.88), side: T.DoubleSide })); o.position.set(x, y, z); o.lookAt(0, 0, 0); s.add(o); };
  s.add(new T.Mesh(new T.SphereGeometry(30, 24, 12), new T.MeshBasicMaterial({ color: new T.Color(0.62, 0.68, 0.6), side: T.BackSide }))); lamp(15, 9, -8, 13, 5, 6); lamp(4, 16, 15, 7, 3, 3); lamp(18, 3, 2, 12, 16, 1.5); return s;
}

export async function createScene({ canvas }) {
  const phone = matchMedia("(pointer: coarse)").matches;
  const [icons, ...films] = await Promise.all(["icons", ...POSTS.map((p) => p.film)].map((n) => image(n + ".webp")));
  const renderer = new T.WebGLRenderer({ canvas, antialias: true, powerPreference: "high-performance" });
  renderer.toneMapping = T.NoToneMapping; renderer.shadowMap.enabled = true; renderer.shadowMap.type = T.PCFShadowMap;
  let dpr = Math.min(devicePixelRatio || 1, phone ? 1.75 : 2); renderer.setPixelRatio(dpr);
  const scene = new T.Scene(), camera = new T.PerspectiveCamera(FOV, 1, 0.5, 260);

  const pm = new T.PMREMGenerator(renderer); scene.environment = pm.fromScene(studio(), 0.02).texture; scene.environmentIntensity = 0.42; pm.dispose();
  const key = new T.DirectionalLight("#fff5ea", 2.2); key.castShadow = true; key.shadow.mapSize.setScalar(phone ? 1024 : 2048); key.shadow.radius = 2.4; key.shadow.bias = -0.0004; key.shadow.normalBias = 0.03; Object.assign(key.shadow.camera, { left: -11, right: 11, top: 11, bottom: -9, near: 1, far: 130 });
  const sky = new T.HemisphereLight("#ffffff", "#3c7a5f", 1.1), lamp = new T.PointLight("#ffe9b0", 0, 9, 1.6); lamp.position.set(0.3, 5.9, 2.6); key.position.set(-25, 40, 36); key.target.position.set(0, 3, 1); scene.add(key, key.target, sky, lamp);
  if (!shadowsWork(renderer)) { renderer.shadowMap.type = T.VSMShadowMap; key.shadow.radius = 4; key.shadow.blurSamples = 10; if (!shadowsWork(renderer)) { renderer.shadowMap.enabled = false; key.castShadow = false; } }
  const room = makeRoom(scene, C.room), BRIGHT = new T.Color(C.room), DIM = new T.Color("#0f3328");

  const mill = makeMill(scene), things = makeThings(scene), cards = makeCards(scene, icons, films), days = makeDays(scene);
  scene.traverse((o) => { if (o.material?.map) renderer.initTexture(o.material.map); });

  // ---------------------------------------------------------------- the window
  const view = { w: 1, h: 1, layout: "wide" }; let path = null;
  function resize(w, h, layout, from = 0, to = 1) {
    Object.assign(view, { w, h, layout }); renderer.setSize(w, h, false); camera.aspect = w / h;
    path = lanes(STOPS.map(([t, ...r]) => {
      const [x, y, z, hw, hh] = (layout === "tall" && NARROW[t]) || r, [az, el] = r.slice(5);
      const [x0, top, x1, low] = PLACES[layout], first = layout === "tall" && t < 0.5, y0 = first ? Math.max(top, from + 0.02) : top, y1 = first ? Math.min(low, to) : low, unit = Math.min(((x1 - x0) * w) / (2 * hw), ((y1 - y0) * h) / (2 * hh));
      return [t, x, y, z, Math.log(h / unit), az, el, (x0 + x1) / 2 - 0.5, (y0 + y1) / 2 - 0.5];
    }));
  }

  // ---------------------------------------------------------------- the crank in the visitor's hand
  const hand = { turn: 0, want: 0, speed: 0, held: false, last: 0, made: 0 }, born = [];     // born: when each post was milled by hand
  function milled() { const n = hand.made++; born[n % 6] = { at: time, n }; onMill(n % 6); }

  const ptr = { x: 0, y: 0, sx: 0, sy: 0, inside: false }, eye = new T.Vector3(), aim = new T.Vector3(), ray = new T.Raycaster(), at2 = new T.Vector2(), v = new T.Vector3();
  let u = 0, uS = 0, time = 0, age = 0, hover = "", onFrame = () => {}, onMill = () => {};

  // where the six posts stand while the visitor looks at them, and where they line up to be ticked
  const PAIRS = [[-1.95, 8.35, 5.1], [1.95, 8.35, 5.3], [-1.95, 4.95, 5.2], [1.95, 4.95, 5.4], [-1.95, 1.65, 5.1], [1.95, 1.65, 5.3]], FLOOR = [[1.75, 1.32, 4.1, 0.0], [-2.75, 1.32, 3.1, 0.2], [4.2, 1.32, 0.3, -0.1], [-0.75, 1.32, 5.0, 0.08], [-4.1, 1.32, 0, 0.3], [4.7, 1.32, -3.2, -0.15]];

  function pose(dt) {
    // camera
    const [x, y, z, lh, az, el, sx, sy] = path(uS), high = Math.exp(lh), d = high / 2 / Math.tan((FOV * Math.PI) / 360), a = ((az + ptr.sx * 4) * Math.PI) / 180, e = ((el - ptr.sy * 2) * Math.PI) / 180;
    aim.set(x, y, z); eye.set(Math.sin(a) * Math.cos(e), Math.sin(e), Math.cos(a) * Math.cos(e)).multiplyScalar(d).add(aim); if (eye.y < 0.4) eye.y = 0.4;
    camera.position.copy(eye); camera.lookAt(aim); camera.near = Math.max(0.3, d * 0.2); camera.far = d + 190; camera.setViewOffset(view.w, view.h, -sx * view.w, -sy * view.h, view.w, view.h); camera.updateMatrixWorld();

    const inside = ramp(...U.open, uS) * (1 - ramp(...U.shut, uS)); key.intensity = mix(2.2, 1.0, inside); sky.intensity = mix(1.1, 0.75, inside); lamp.intensity = inside * 15; room.material.color.lerpColors(BRIGHT, DIM, inside);

    // the crank: by hand, and by the scroll while the mill works
    const before = Math.floor(hand.turn / TAU);
    if (hand.held) hand.turn = damp(hand.turn, hand.want, 22, dt); else { hand.turn = damp(hand.turn, hand.want, 5.5, dt); }
    if (uS < 0.5) for (let n = before; n < Math.floor(hand.turn / TAU + 0.02); n++) if (n >= hand.made) milled();
    const story = (seg(uS, 1.0, 3.3) * 5 + seg(uS, 5.9, 6.4)) * TAU, gulps = things.reduce((m, t) => Math.max(m, hump(uS, fall(t.i) + 0.02, 0.05)), 0);
    v.set(0, 5.3, 2.3).project(camera); const idle = [0.55 * Math.sin(time * 0.6), 0.2 * Math.sin(time * 0.83)], look = ptr.inside ? [clamp((ptr.x - v.x) * 1.7, -1, 1), clamp((-ptr.y - v.y) * 1.7, -1, 1)] : idle;
    const drawer = Math.max(ramp(U.away[0] - 0.12, U.away[0] + 0.06, uS) * (1 - ramp(U.days[1] - 0.16, U.days[1] - 0.04, uS)), ramp(U.days[1] + 0.02, U.days[1] + 0.12, uS) * (1 - ramp(...U.home, uS)));
    const up = seg(uS, 0.6, 1.5) > 0 && uS < 1.5 ? 1 : 0, eyes = [mix(look[0], 0, up * 0.5), mix(look[1], 0.9, up)];
    mill.pose({ turn: hand.turn + story + (hand.made || uS > 0.3 ? 0 : 0.5 * hump(age % 9, 2.2, 0.7)), open: io3(seg(uS, ...U.open)) * (1 - io3(seg(uS, ...U.shut))), up: inside * 0.55, out: drawer, look: eyes, lid: mill.blink(time), gulp: gulps + hop(), time, grind: inside * ramp(1.62, 1.86, uS), shake: Math.sin(time * 40) * clamp(hand.speed * 0.12) });
    mill.root.position.y = 0;

    // what goes in: a few things lie in the hopper from the start, the rest comes flying
    for (const t of things) {
      const i = t.i, land = fall(i), k = i < 3 ? 1 : seg(uS, land - 0.34, land), rest = inHopper(i), sink = ramp(1.45 + i * 0.012, 1.8 + i * 0.012, uS), g = t.g; g.visible = k > 0 && sink < 1 && uS < 2;
      if (!g.visible) continue;
      const from = [(-9 - 5 * rnd(i)) * (i % 3 === 1 ? -0.8 : 1), 7 + 5 * rnd(i * 7), 6 - 9 * rnd(i * 5)], p = arc(from, rest, in2(k) * 0.4 + k * 0.6, 3.2); g.position.set(p[0] * (1 - sink * 0.7), p[1] - sink * 2.2, p[2] * (1 - sink * 0.7));
      g.rotation.set((1 - k) * (4 + 3 * rnd(i)) + rnd(i * 11) * 1.2 - 0.9, (1 - k) * 5 + rnd(i * 13) * 6, rnd(i * 17) * 2 - 1); g.scale.setScalar(0.82 * (1 - sink * 0.6));
    }

    // the posts
    const byHand = 1 - ramp(0.12, 0.5, uS);
    cards.forEach((c, i) => {
      const g = c.g; c.play(time + i * 0.7);
      if (uS < 0.55) {                                             // turned out by the visitor
        const b = born[i]; if (!b) { g.visible = false; return; }
        const f = FLOOR[b.n % 6], k = clamp((time - b.at) / 1.5); emerge(g, k, f, [-0.16, f[3] + 0.35, 0], 0.86); c.mark(0, 0);
        if (byHand < 1) { const q = 1 - byHand; g.position.lerp(v.set(0, HOPPER[1], 0), q * q); g.position.y += Math.sin(q * Math.PI) * 2; g.scale.multiplyScalar(1 - q); g.visible = g.visible && q < 0.98; }
        return;
      }
      const start = U.out + i * 0.075, k = seg(uS, start, start + 0.32), s = (view.layout === "tall" ? PAIRS : SPREAD)[i]; if (k <= 0 || uS > U.away[1] + 0.9) { g.visible = false; return; }
      emerge(g, k, s, [0, 0, 0], 1.06);
      g.position.y += Math.sin(time * 0.9 + i) * 0.06 * k; g.rotation.z += Math.sin(time * 0.7 + i * 2) * 0.012 * k; g.rotation.y += ptr.sx * 0.1 * k;
      const ask = ramp(3.56 + i * 0.025, 3.74 + i * 0.025, uS), when = U.tick + i * 0.075; c.mark(ask * (1 - seg(uS, when, when + 0.02)), uS > when ? (uS - when) * 9 : 0);
      const go = seg(uS, U.away[0] + i * 0.045, U.away[0] + 0.24 + i * 0.045);     // ticked: one after another into the drawer
      if (go > 0) { const q = io3(go), pile = 0.78 + i * 0.1, dz = mill.drawer.position.z, p = arc([g.position.x, g.position.y, g.position.z], [0, pile, 0.25 + dz], q, 1.6); g.position.set(...p); g.rotation.set(-Math.PI / 2 * q, 0, Math.sin(q * Math.PI) * 0.5 + (rnd(i) - 0.5) * 0.12 * q); g.scale.setScalar(mix(1.06, 0.96, q)); if (go === 1) c.mark(0, 0); }
      if (uS > U.days[1] - 0.05) g.visible = false;                  // the drawer was shut for a moment, and now it is empty
    });

    // thirty days in a drawer
    const here = ramp(U.away[1] - 0.12, U.away[1] + 0.08, uS) * (1 - ramp(U.home[0], U.home[0] + 0.3, uS)); days.g.visible = here > 0.01;
    if (days.g.visible) { const n = Math.round(mix(1, 30, seg(uS, U.days[0], U.days[1] - 0.1))); days.day(n); days.g.position.set(4.5, 1.5 + (1 - here) * 9, 2.2); days.g.rotation.set(-0.08, 0.16, (1 - here) * 0.6 + 0.03 * Math.sin(uS * 190) * (n > 1 && n < 30 ? 1 : 0)); }
    return { inside, hover };
  }
  const fall = (i) => (i < 3 ? -1 : mix(...U.pour, (i - 3) / 10.5)), hop = () => born.reduce((m, b) => Math.max(m, b ? hump(time - b.at, 0.1, 0.16) : 0), 0) * 0.5;

  // ---------------------------------------------------------------- running
  let raf = 0, running = false, prev = 0, slow = 0, count = 0;
  function frame(now) {
    if (!running) return; raf = requestAnimationFrame(frame);
    const t = now / 1000, real = t - prev, dt = Math.min(0.05, real || 0.016), was = hand.turn; prev = t; time += dt; age += dt;
    uS = Math.abs(u - uS) < 0.0003 ? u : damp(uS, u, 9, dt); ptr.sx = damp(ptr.sx, ptr.inside ? ptr.x : 0, 5, dt); ptr.sy = damp(ptr.sy, ptr.inside ? ptr.y : 0, 5, dt);
    const state = pose(dt); hand.speed = damp(hand.speed, Math.abs(hand.turn - was) / dt, 8, dt); renderer.render(scene, camera); onFrame(uS, state);
    if (++count > 60 && real < 0.2) { slow = slow * 0.95 + (real > 0.026 ? 0.05 : 0); if (slow > 0.6 && dpr > 1) { dpr = Math.max(1, dpr * 0.75); slow = 0; count = 0; renderer.setPixelRatio(dpr); renderer.setSize(view.w, view.h, false); } }   // too slow here: draw fewer pixels
  }
  const usable = () => uS < 0.45, away = new T.Vector2();
  /** The angle of the pointer round the axle, as it looks on the screen. */
  const round = (x, y) => { v.set(...AXLE).applyMatrix4(mill.root.matrixWorld).project(camera); away.set((x - v.x) * view.w, (y + v.y) * view.h); return Math.atan2(away.y, away.x); };
  return {
    resize, renderer, get shadows() { return renderer.shadowMap.enabled ? renderer.shadowMap.type : "off"; }, get made() { return hand.made; },
    set onFrame(f) { onFrame = f; }, set onMill(f) { onMill = f; },
    setScroll(x, jump) { u = clamp(x, 0, END); if (jump) uS = u; },
    pointer(x, y, inside) {
      ptr.x = (x / view.w) * 2 - 1; ptr.y = (y / view.h) * 2 - 1; ptr.inside = inside;
      if (hand.held) { const a = round(ptr.x, ptr.y); let by = a - hand.last; by -= TAU * Math.round(by / TAU); hand.last = a; hand.want += by; if (hand.want < hand.floor) hand.want = hand.floor; return; }
      hover = ""; if (inside && usable()) { at2.set(ptr.x, -ptr.y); ray.setFromCamera(at2, camera); const hit = ray.intersectObject(mill.root, true)[0]; if (hit) hover = hit.object.parent === mill.crank || hit.object.parent?.parent === mill.crank ? "crank" : "mill"; }
    },
    /** Takes the crank, if the pointer is on it. */
    grab() { if (hover !== "crank") return false; hand.held = true; hand.want = hand.turn; hand.floor = hand.turn - 0.6; hand.last = round(ptr.x, ptr.y); return true; },
    release() { if (!hand.held) return; hand.held = false; hand.want += clamp(hand.speed * 0.25, 0, 3); },
    get hover() { return hover; },
    /** One whole turn: one post. */
    crank() { hand.want = (Math.floor(Math.max(hand.want, hand.turn) / TAU + 0.02) + 1) * TAU + 0.02; },
    /** A point of the mill on the screen, for a label. */
    point(p) { v.set(...p).project(camera); return [((v.x + 1) / 2) * view.w, ((1 - v.y) / 2) * view.h]; },
    /** One picture on its own, for the stills of the page without 3D. */
    still(x, posts = 0) { time = 20.6; u = uS = x; hand.made = 0; born.length = 0; for (let n = 0; n < posts; n++) born[n] = { at: 0, n }; for (let i = 0; i < 4; i++) pose(0.05); renderer.render(scene, camera); },
    start() { if (!running) { running = true; prev = performance.now() / 1000; raf = requestAnimationFrame(frame); } },
    stop() { running = false; cancelAnimationFrame(raf); },
  };
}
