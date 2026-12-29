// What goes into the mill: the small things a day leaves behind.
import { T, C, enamel, group, matte, mesh, painted, plate, rnd, sheet, slab, turned } from "./kit.js";
import { HOPPER } from "./mill.js";

const picture = (w, h, draw) => new T.MeshPhysicalMaterial({ map: painted(w, h, draw), roughness: 0.8, specularIntensity: 0.3 });
const bar = (x, y, w, h, X, fill) => { X.fillStyle = fill; X.beginPath(); X.roundRect(x, y, w, h, h / 2); X.fill(); };

const KINDS = {
  /** A commit, as it looks in every history: a ring on a line. */
  commit(g) { const m = enamel("#ee6a3c"); mesh(g, new T.TorusGeometry(0.42, 0.15, 18, 40), m); for (const s of [-1, 1]) { const b = mesh(g, turned([[0, 0], [0.13, 0], [0.13, 0.52], [0, 0.52]], 20, 0.05), m, 0, s * 0.5, 0); if (s < 0) b.rotation.z = Math.PI; } },
  film(g) {
    mesh(g, slab(1.5, 1.12, 0.12, 0.2), enamel(C.ink));
    for (const x of [-0.6, -0.2, 0.2, 0.6]) for (const y of [-0.43, 0.43]) mesh(g, slab(0.2, 0.13, 0.04, 0.05, 0.01), enamel(C.ivory), x, y, 0.02, false);
    mesh(g, slab(1.36, 0.6, 0.04, 0.05, 0.01), enamel("#5fb7e8"), 0, 0, 0.02, false);
    const p = new T.Shape(); p.moveTo(-0.13, -0.18); p.lineTo(0.2, 0); p.lineTo(-0.13, 0.18); mesh(g, plate(p, 0.09, 0.03), enamel(C.ivory), 0, 0, 0.07, false);
  },
  note(g) {
    const s = new T.Shape(); s.moveTo(-0.5, -0.66); s.lineTo(0.5, -0.66); s.lineTo(0.5, 0.36); s.lineTo(0.2, 0.66); s.lineTo(-0.5, 0.66); mesh(g, plate(s, 0.1, 0.03), matte(C.paper));
    const f = new T.Shape(); f.moveTo(0.18, 0.66); f.lineTo(0.18, 0.34); f.lineTo(0.52, 0.34); mesh(g, plate(f, 0.06, 0.015), matte("#e2dcc4"), 0, 0, 0.04, false);
    [[0.36, 0.42], [0.1, 0.72], [-0.12, 0.72], [-0.34, 0.5]].forEach(([y, w], i) => mesh(g, slab(w, 0.08, 0.04, 0.03, 0.01), matte(i ? "#8d8a78" : C.ink), -0.36 + w / 2, y, 0.015, false));
  },
  /** A build: a parcel with tape. */
  build(g) { mesh(g, slab(1.05, 1.05, 0.12, 1.05, 0.07), matte("#c98f55"), 0, 0, 0.52); mesh(g, slab(0.28, 1.07, 0.03, 1.07, 0.02), matte("#f0d9a8"), 0, 0, 0.535, false); },
  shot(g) {
    mesh(g, slab(1.5, 1.06, 0.13, 0.13), enamel(C.ivory));
    const m = picture(420, 290, (x, w, h) => { x.fillStyle = "#efa7b8"; x.fillRect(0, 0, w, h); x.fillStyle = "#f8f4e4"; x.fillRect(0, 0, w, 48); ["#ee6a3c", "#e9c93a", "#4f9d69"].forEach((c, i) => { x.fillStyle = c; x.beginPath(); x.arc(28 + i * 30, 24, 9, 0, 7); x.fill(); }); bar(40, 90, 200, 24, x, "#6d1f38"); bar(40, 132, 150, 18, x, "#ffffffaa"); bar(40, 164, 170, 18, x, "#ffffffaa"); x.fillStyle = "#6d1f38"; x.beginPath(); x.roundRect(270, 88, 110, 160, 16); x.fill(); });
    mesh(g, sheet(1.4, 0.97, 0.09), m, 0, 0, 0.006, false);
  },
};
/** Where thing i lies in the hopper. */
export const inHopper = (i) => { const a = i * 2.4, r = 0.35 + 0.95 * rnd(i + 3); return [Math.cos(a) * r, HOPPER[1] - 0.95 + 0.42 * r + 0.3 * rnd(i * 3), Math.sin(a) * r]; };
export const ORDER = ["commit", "film", "note", "build", "shot", "commit", "note", "film", "build", "note", "shot", "commit", "film", "build"];
export function makeThings(parent) {
  const made = {};
  return ORDER.map((kind, i) => {
    if (!made[kind]) { made[kind] = new T.Group(); KINDS[kind](made[kind]); }
    const g = group(parent); g.add(made[kind].clone()); g.visible = false; return { g, kind, i };
  });
}

/** A block with the number of the day on it. */
export function makeDays(parent) {
  const g = group(parent), c = Object.assign(document.createElement("canvas"), { width: 320, height: 330 }), x = c.getContext("2d"), map = new T.CanvasTexture(c); map.colorSpace = T.SRGBColorSpace; map.anisotropy = 8;
  mesh(g, slab(2.5, 2.9, 0.2, 0.7, 0.06), enamel(C.ivory)); mesh(g, slab(2.5, 0.62, 0.2, 0.74, 0.06), enamel("#ee6a3c"), 0, 1.15, 0.03);
  for (const s of [-0.62, 0.62]) mesh(g, new T.TorusGeometry(0.17, 0.055, 12, 24), enamel(C.ink), s, 1.5, -0.2).rotation.y = Math.PI / 2;
  mesh(g, sheet(2.1, 2.16, 0.05), new T.MeshPhysicalMaterial({ map, roughness: 0.8, specularIntensity: 0.2 }), 0, -0.3, 0.005, false);
  let was = -1;
  return { g, day(n) {
    if (n === was) return; was = n; x.fillStyle = C.ivory; x.fillRect(0, 0, 320, 330); x.fillStyle = C.ink; x.textAlign = "center"; x.font = '650 200px "Bricolage Grotesque"'; x.fillText(n, 160, 208);
    x.font = '600 44px "Instrument Sans"'; x.fillStyle = "#7b7867"; x.fillText(n === 1 ? "day" : "days", 160, 284); map.needsUpdate = true;
  } };
}
