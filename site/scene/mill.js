// The mill. What you made goes in at the top, the rollers grind it, posts come out of the mouth, and the drawer keeps
// the completed ones. All of it is built here from rounded plates and turned parts; every part can move.
import { T, C, enamel, group, hump, matte, mesh, plate, rnd, rounded, slab, turned } from "./kit.js";

export const MOUTH = [0, 2.95, 2.3], HOPPER = [0, 8.7, 0], AXLE = [2.42, 5.05, 0], DRAWER = [0, 1.12, 2.3], WIDE = 3.5;

/** The hook of the logo, drawn from the icon's own path (100 x 100), `s` high and wide. */
export function hookShape(s) {
  const p = new T.Shape(), k = s / 100, X = (x) => (x - 52.5) * k, Y = (y) => (51 - y) * k;
  const M = (x, y) => p.moveTo(X(x), Y(y)), L = (x, y) => p.lineTo(X(x), Y(y)), Q = (a, b, x, y) => p.quadraticCurveTo(X(a), Y(b), X(x), Y(y)), B = (a, b, c, d, x, y) => p.bezierCurveTo(X(a), Y(b), X(c), Y(d), X(x), Y(y));
  M(39, 17); L(77, 17); Q(81, 17, 81, 21); L(81, 35); Q(81, 39, 77, 39); L(69, 39); L(69, 63); B(69, 91, 24, 94, 24, 65); L(24, 47); L(44, 61); L(35, 62); L(35, 65);
  B(35, 79, 57, 79, 57, 63); L(57, 36); L(46, 45); L(46, 36); L(39, 36); Q(35, 36, 35, 32); L(35, 21); Q(35, 17, 39, 17); return p;
}
/** A roller seen from its end: a ring of soft teeth. */
function teeth(r, n, deep) {
  const s = new T.Shape(), m = n * 12;
  for (let i = 0; i <= m; i++) { const a = (i / m) * Math.PI * 2, k = r - deep * (0.5 - 0.5 * Math.cos(a * n)) ** 0.7; s[i ? "lineTo" : "moveTo"](Math.cos(a) * k, Math.sin(a) * k); }
  return s;
}

export function makeMill(parent) {
  const root = group(parent), bit = slab(0.26, 0.17, 0.05, 0.09, 0.02), lemon = enamel(C.lemon), ink = enamel(C.ink, { roughness: 0.5, clearcoat: 0.3 }), ivory = enamel(C.ivory), inside = matte(C.deep), dark = matte("#0f120d"), rubber = matte(C.ink);
  for (const x of [-1.65, 1.65]) for (const z of [-1.35, 1.35]) mesh(root, turned([[0, 0], [0.36, 0], [0.42, 0.34], [0, 0.34]], 28, 0.05), rubber, x, 0, z);

  // the body: a frame that is open in front, a back, and a shelf between the rollers and the drawer
  const frame = rounded(4.74, 6.24, 0.86); frame.holes.push(rounded(4.02, 5.5, 0.4, T.Path));
  const Y0 = 0.32 + 3.16; mesh(root, plate(frame, 4.1, 0.08, 20), lemon, 0, Y0, 2.05);
  mesh(root, slab(4.3, 5.8, 0.5, 0.3), lemon, 0, Y0, -1.72); mesh(root, slab(4.1, 5.6, 0.4, 0.06, 0.02), inside, 0, Y0, -1.6, false);
  mesh(root, new T.BoxGeometry(4.0, 0.16, 3.6), inside, 0, 1.86, 0.1);

  // the hopper, white enamel with a dark rim, on a collar
  const hopper = group(root, 0, 6.62, 0);
  mesh(hopper, turned([[0, 0], [1.5, 0], [1.5, 0.3], [1.22, 0.42]], 56), ink);
  mesh(hopper, turned([[0.62, 0.2], [1.05, 0.28], [1.16, 0.62], [2.32, 2.02], [2.36, 2.2], [2.24, 2.2], [2.16, 2.06], [1.02, 0.7], [0.62, 0.62]], 72, 0.1), ivory);
  const rim = mesh(hopper, new T.TorusGeometry(2.3, 0.085, 14, 72), ink, 0, 2.2, 0); rim.rotation.x = Math.PI / 2;
  mesh(hopper, new T.CylinderGeometry(1.0, 1.0, 0.02, 40), dark, 0, 0.66, 0, false);

  // the rollers, and the slide that takes what they made to the mouth
  const rollers = [-1, 1].map((s) => {
    const g = group(root, 0, 5.05, s * 0.72 + 0.1), r = new T.Group(); g.add(r); r.rotation.y = Math.PI / 2;
    mesh(r, plate(teeth(0.76, 16, 0.12), 3.3, 0.04, 4), ivory, 0, 0, 1.65);
    for (const e of [-1, 1]) mesh(r, turned([[0, -0.1], [0.5, -0.1], [0.5, 0.1], [0, 0.1]], 32, 0.04), ink, 0, 0, e * 1.72).rotation.x = Math.PI / 2;
    return { r, s };
  });
  const slide = mesh(root, slab(3.5, 2.2, 0.2, 0.12), ivory, 0, 3.55, 0.9); slide.rotation.x = -0.95;

  const Y1 = 4.03;
  // between the rollers and the mouth: crumbs of everything that went in
  const bits = Array.from({ length: 26 }, (_, i) => { const o = mesh(root, bit, enamel(["#ee6a3c", "#5fb7e8", "#c98f55", "#efa7b8", C.ink, C.ivory][i % 6]), 0, 0, 0); o.visible = false; return o; });
  // the door is the face: eyes, the hook, and the mouth where the posts come out
  const door = group(root, -2.02, Y1, 2.0), D = [4.0, 4.42], shape = rounded(D[0] - 0.12, D[1] - 0.12, 0.42); shape.holes.push(rounded(WIDE + 0.1, 0.36, 0.17, T.Path, 0, MOUTH[1] - Y1));
  const face = group(door, 2.02, 0, 0); mesh(face, plate(shape, 0.36, 0.07, 18), lemon, 0, 0, 0.24);
  const lip = mesh(face, slab(WIDE + 0.36, 0.2, 0.1, 0.5, 0.05), ink, 0, MOUTH[1] - Y1 - 0.26, 0.56);
  const shut = mesh(face, new T.PlaneGeometry(WIDE + 0.1, 0.4), dark, 0, MOUTH[1] - Y1, -0.05, false);
  mesh(face, plate(hookShape(1.75), 0.24, 0.05, 20), ink, 0, 0.26, 0.44);
  const eyes = [-1, 1].map((s) => {
    const g = group(face, s * 1.2, 1.25, 0.25); mesh(g, new T.SphereGeometry(0.47, 36, 24).scale(1, 1, 0.42), ivory);
    const pupil = group(g); mesh(pupil, new T.SphereGeometry(0.25, 28, 18).scale(1, 1, 0.36), ink, 0, 0, 0.15, false); mesh(pupil, new T.SphereGeometry(0.07, 12, 8).scale(1, 1, 0.4), ivory, 0.08, 0.1, 0.235, false);
    return { g, pupil };
  });

  // the drawer
  const drawer = group(root, 0, 1.12, 0), wall = (w, h, d, x, y, z) => mesh(drawer, new T.BoxGeometry(w, h, d), ivory, x, y, z);
  mesh(drawer, slab(3.94, 1.2, 0.3, 0.34, 0.06), lemon, 0, 0, 2.26); wall(3.7, 0.08, 3.5, 0, -0.5, 0.2); for (const s of [-1, 1]) wall(0.09, 0.8, 3.5, s * 1.82, -0.12, 0.2); wall(3.7, 0.8, 0.09, 0, -0.12, -1.5);
  mesh(drawer, turned([[0, 0], [0.16, 0], [0.14, 0.16], [0.3, 0.3], [0.3, 0.42], [0, 0.46]], 32, 0.05), ink, 0, 0.02, 2.24).rotation.x = Math.PI / 2;

  // the crank
  const crank = group(root, ...AXLE), arm = group(crank, 0.42, 0, 0);
  mesh(crank, turned([[0, -0.3], [0.52, -0.3], [0.52, -0.06], [0.24, 0.02], [0.24, 0.5], [0, 0.5]], 36, 0.05), ink).rotation.z = -Math.PI / 2;
  const bar = mesh(arm, slab(0.5, 2.7, 0.25, 0.2, 0.06), ink, 0.1, 1.05, 0); bar.rotation.y = Math.PI / 2;
  mesh(arm, turned([[0, 0], [0.2, 0], [0.2, 0.08], [0.25, 0.14], [0.36, 0.7], [0.3, 1.12], [0, 1.2]], 36, 0.12), ivory, 0.12, 2.12, 0).rotation.z = -Math.PI / 2;

  const v = new T.Vector3();
  return {
    root, door, drawer, hopper, crank, eyes, parts: [bar, crank.children[0], arm.children[1]],
    /** turn: the crank in radians. open: door, out: drawer, up: hopper, all 0 to 1. look: [x, y]. lid: 1 = eyes open. gulp: a push from above. */
    pose({ turn = 0, open = 0, out = 0, up = 0, look = [0, 0], lid = 1, gulp = 0, shake = 0, grind = 0, time = 0 }) {
      crank.rotation.x = turn; for (const { r, s } of rollers) r.rotation.z = -s * turn;
      door.rotation.y = -open * 2.05; drawer.position.z = out * 2.7; hopper.position.y = 6.62 + up * 1.5; hopper.scale.set(1 + gulp * 0.05, 1 - gulp * 0.12, 1 + gulp * 0.05);
      for (const { g, pupil } of eyes) { g.scale.y = Math.max(0.06, lid); pupil.position.set(look[0] * 0.17, look[1] * 0.16, 0); }
      bits.forEach((o, i) => {
        o.visible = grind > 0.02; if (!o.visible) return;
        const k = (time * 0.42 + rnd(i * 3.7)) % 1, fall = Math.min(1, k / 0.35), run = Math.max(0, (k - 0.35) / 0.65), x = (rnd(i) - 0.5) * 2.9;
        o.position.set(x, 4.55 - fall * fall * 0.62 - run * 0.62, 0.12 + 0.12 * fall + run * 1.15); o.rotation.set(-0.95 * run - k * 9 * (1 - run), rnd(i * 5) * 6 + k * 3, k * 7 * (1 - run)); o.scale.setScalar(grind * Math.min(1, 6 * k) * Math.min(1, 9 * (1 - k)));
      });
      root.rotation.z = shake * 0.02; root.scale.set(1 + gulp * 0.012, 1 - gulp * 0.02, 1 + gulp * 0.012); lip.visible = shut.visible = true;
    },
    /** A blink: `t` runs in seconds, one blink every few of them. */
    blink: (t) => 1 - Math.max(hump(t % 4.3, 2.1, 0.09), hump(t % 7.1, 5.2, 0.09)),
    knob: () => v.set(0.7, 2.12, 0).applyMatrix4(arm.matrixWorld),
  };
}
