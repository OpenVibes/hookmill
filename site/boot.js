// Decides before the first paint: with JavaScript the tiles open, with WebGL and motion the mill turns.
(function (d) {
  d.classList.add("js"); d.dataset.at = "story";
  window.millLayout = function (w, h) { return h < 520 && w > h ? "low" : w / h < 0.95 || w < 760 ? "tall" : "wide"; };
  d.dataset.layout = window.millLayout(innerWidth, innerHeight);
  try { if (!matchMedia("(prefers-reduced-motion: reduce)").matches && document.createElement("canvas").getContext("webgl2")) d.classList.add("live"); } catch (e) {}
})(document.documentElement);
