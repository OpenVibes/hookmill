// DOM construction uses text nodes for all owner and agent supplied content.
export function h(tag, attrs = {}, ...children) {
  const [name, ...classes] = tag.split(".");
  const el = document.createElement(name || "div");
  if (classes.length) el.className = classes.join(" ");
  for (const [key, value] of Object.entries(attrs || {})) {
    if (value === undefined || value === null || value === false) continue;
    if (key.startsWith("on")) el.addEventListener(key.slice(2), value);
    else if (key === "class") el.className += " " + value;
    else if (key === "style") Object.assign(el.style, value);
    else if (key === "value") el.value = value;
    else el.setAttribute(key, value === true ? "" : value);
  }
  el.append(
    ...children
      .flat(Infinity)
      .filter((x) => x !== undefined && x !== false && x !== null),
  );
  return el;
}
export const main = document.querySelector("#main");
export const fmt = (value, options) =>
  new Date(
    value.length === 10 ? value + "T12:00:00Z" : value,
  ).toLocaleDateString(undefined, { ...options, timeZone: "UTC" });
export const date = () => new Date().toISOString().slice(0, 10);
export function shift(day, n) {
  const d = new Date(day + "T12:00:00Z");
  d.setUTCDate(d.getUTCDate() + n);
  return d.toISOString().slice(0, 10);
}
export const go = (path, quietly) => {
  if (!quietly) location.hash = "#/" + path;
  else {
    // Without a step in the history, for places nobody chose to go to.
    history.replaceState(null, "", "#/" + path);
    window.dispatchEvent(new Event("hashchange"));
  }
};
export const refresh = () => window.dispatchEvent(new Event("reloadpage"));
export const toast = (msg, action, fn) => {
  const t = document.querySelector("#toast");
  const hide = () => t.classList.remove("show");
  t.replaceChildren(
    msg,
    ...(action
      ? [
          button(
            action,
            async () => {
              hide();
              await fn();
            },
            "text-btn",
          ),
        ]
      : []),
  );
  t.classList.add("show");
  clearTimeout(t.timer);
  t.timer = setTimeout(hide, action ? 6500 : 3800);
};
export function button(label, fn, cls = "", attrs = {}) {
  return h(
    "button",
    {
      type: "button",
      class: cls,
      ...attrs,
      onclick: async (e) => {
        const b = e.currentTarget;
        b.disabled = true;
        try {
          await fn(e);
        } catch (err) {
          toast(err.message);
        } finally {
          b.disabled = false;
        }
      },
    },
    label,
  );
}
export const link = (label, path, cls = "") =>
  h("a", { href: "#/" + path, class: cls }, label);
export const title = (name, ...actions) =>
  h("div.page-head", {}, h("h1", {}, name), h("div.actions", {}, actions));
export const section = (name, ...actions) =>
  h("div.section-head", {}, h("h2", {}, name), h("div.actions", {}, actions));
export const empty = (msg) => h("p.empty", {}, msg);
export const chip = (label) =>
  h(
    "span.chip",
    {
      class: ["completed", "done", "ready"].includes(label)
        ? "good"
        : ["failed", "cancelled"].includes(label)
          ? "bad"
          : "",
    },
    label,
  );
export const input = (value = "", attrs = {}) =>
  h("input", { value, ...attrs });
export const area = (value = "", attrs = {}) => h("textarea", attrs, value);
export const field = (name, control) =>
  h("label.field", {}, h("span", {}, name), control);
export function select(values, current) {
  const el = h("select");
  for (const item of values) {
    const [v, label] = Array.isArray(item) ? item : [item, item];
    el.append(h("option", { value: v }, label));
  }
  if (current !== undefined) el.value = current;
  return el;
}
export function dialog(heading, ...body) {
  const d = h(
    "dialog",
    {},
    h(
      "div.dialog-head",
      {},
      h("h2", {}, heading),
      button("×", () => d.close(), "icon", { title: "Close dialog" }),
    ),
    ...body,
  );
  document.body.append(d);
  d.addEventListener("close", () => d.remove());
  d.showModal();
  return d;
}
export function form(fields, onSave, label = "Save") {
  const submit = h("button.primary", { type: "submit" }, label);
  const err = h("div.error", { role: "alert" });
  return h(
    "form.form",
    {
      onsubmit: async (e) => {
        e.preventDefault();
        submit.disabled = true;
        err.textContent = "";
        try {
          await onSave(e.currentTarget);
        } catch (ex) {
          err.textContent = ex.message;
        } finally {
          submit.disabled = false;
        }
      },
    },
    fields,
    err,
    submit,
  );
}
export function copyText(s) {
  if (navigator.clipboard && window.isSecureContext)
    return navigator.clipboard.writeText(s).then(() => toast("Copied"));
  const box = area(s);
  (document.querySelector("dialog[open]") || document.body).append(box);
  box.select();
  const ok = document.execCommand("copy");
  box.remove();
  toast(ok ? "Copied" : "Select the text to copy it.");
}
export function filterOptions(values, label) {
  return [["", label], ...values];
}
