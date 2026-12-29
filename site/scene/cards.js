// A post as it stands in Hookmill: the film on top, then the app it is about, then its words. The film plays.
import { T, C, arc, clamp, enamel, group, io3, matte, mesh, mix, painted, plate, seg, sheet, slab, spring, texture } from "./kit.js";
import { MOUTH } from "./mill.js";

export const W = 3.2, FILM = 1.72, H = 3.02;
export const POSTS = [
  { app: "Tidebook", film: "tidebook", icon: 3, text: ["One beach, one page, the", "next low tide in big numbers."] },
  { app: "Kettle", film: "kettle", icon: 4, text: ["Four minutes ruins green tea.", "I did it for ten years."] },
  { app: "Nightjar", film: "nightjar", icon: 5, text: ["Something sang at 3 a.m.", "I wanted a name for it."] },
  { app: "Windowbox", film: "windowbox", icon: 2, text: ["I've killed eleven basil", "plants. Meet the twelfth."] },
  { app: "Paper Signal", film: "paper-signal", icon: 1, text: ["Ninety pings a day.", "Three of them mattered."] },
  { app: "Fold Atlas", film: "fold-atlas", icon: 0, text: ["A walk, one sheet of", "paper, eight folds."] },
];

const words = (icons, p) => painted(960, 384, (x, w, h) => {
  x.fillStyle = C.paper; x.fillRect(0, 0, w, h); x.save(); x.beginPath(); x.roundRect(48, 40, 104, 104, 25); x.clip(); x.drawImage(icons, p.icon * 160, 0, 160, 160, 48, 40, 104, 104); x.restore();
  x.fillStyle = C.ink; x.textBaseline = "middle"; x.font = '650 74px "Bricolage Grotesque"'; x.fillText(p.app, 180, 97);
  x.textBaseline = "alphabetic"; x.fillStyle = "#57564a"; x.font = '500 58px "Instrument Sans"'; p.text.forEach((t, i) => x.fillText(t, 48, 234 + i * 76));
});
function checkShape() { const s = new T.Shape(); [[-0.24, 0.0], [-0.13, 0.11], [-0.05, 0.03], [0.2, 0.25], [0.3, 0.14], [-0.05, -0.19]].forEach(([x, y], i) => s[i ? "lineTo" : "moveTo"](x, y)); return s; }

export function makeCards(parent, icons, films) {
  const body = slab(W, H, 0.24, 0.09, 0.03), top = sheet(W - 0.16, FILM, 0.17, "top"), low = sheet(W - 0.16, H - FILM - 0.16, 0.1), paper = matte(C.paper), lemon = enamel(C.lemon), ink = enamel(C.ink), ivory = enamel(C.ivory);
  const disc = plate(new T.Shape().absarc(0, 0, 0.44, 0, Math.PI * 2), 0.14, 0.04, 40), check = plate(checkShape(), 0.09, 0.025), ring = new T.TorusGeometry(0.4, 0.05, 12, 40), empty = new T.CircleGeometry(0.4, 40);
  return POSTS.map((p, i) => {
    const g = group(parent), map = texture(films[i]); map.wrapS = 1000; map.repeat.set(0.25, 1);
    mesh(g, body, paper); mesh(g, top, new T.MeshPhysicalMaterial({ map, roughness: 0.5, specularIntensity: 0.25 }), 0, H / 2 - 0.08 - FILM / 2, 0.006, false);
    mesh(g, low, new T.MeshPhysicalMaterial({ map: words(icons, p), roughness: 0.85, specularIntensity: 0.2 }), 0, -H / 2 + 0.08 + (H - FILM - 0.16) / 2, 0.006, false);
    const box = group(g, W / 2 - 0.12, H / 2 - 0.1, 0.08); mesh(box, empty, ivory, 0, 0, 0, false); mesh(box, ring, ink);
    const tick = group(g, W / 2 - 0.12, H / 2 - 0.1, 0.1); mesh(tick, disc, lemon, 0, 0, 0.1); mesh(tick, check, ink, -0.02, -0.03, 0.17, false);
    g.visible = false;
    return {
      g, i, map, box, tick,
      /** The film slides from scene to scene, like the real one. `t` in seconds. */
      play(t) { const k = (t / 2.2) % 4, n = Math.floor(k); map.offset.x = ((n + io3(clamp((k - n - 0.78) / 0.22))) / 4) % 1; },
      /** shown: how much of the empty box is there; done: seconds since it was ticked. */
      mark(shown, done) { box.visible = shown > 0.01; box.scale.setScalar(Math.max(0.001, shown)); const s = done > 0 ? Math.max(0.001, spring(done, 3, 0.42)) : 0; tick.visible = s > 0; tick.scale.setScalar(s || 1); },
    };
  });
}

/** Where the six posts stand while somebody looks at them. */
export const SPREAD = [[-3.6, 6.7, 5.1], [0.05, 7.05, 5.4], [3.7, 6.7, 5.1], [-3.6, 3.1, 5.3], [0.05, 3.35, 5.7], [3.7, 3.1, 5.3]];
/** A card on its way out of the mouth: flat first, then it stands up and faces the visitor. k runs 0 to 1. */
export function emerge(g, k, to, turn, size) {
  const a = seg(k, 0, 0.42), b = io3(seg(k, 0.36, 1)), from = [0, MOUTH[1] - 0.12 * a, MOUTH[2] - H / 2 + a * (H + 0.35)], p = b > 0 ? arc(from, to, b, 1.3) : from;
  g.position.set(...p); g.rotation.set(mix(-Math.PI / 2 + 0.12 * a, turn[0], b), turn[1] * b, (turn[2] || 0) * b + 0.5 * Math.sin(b * Math.PI) * (to[0] > 0 ? -1 : 1)); g.scale.setScalar(mix(1, size, b)); g.visible = k > 0;
}
