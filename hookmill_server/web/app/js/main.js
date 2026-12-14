import { get, post, live } from "./api.js";
import {
  h,
  button,
  form,
  field,
  input,
  title,
  go,
  main,
  toast,
  link,
  dialog,
  date,
} from "./ui.js";
import { generate, orderForm } from "./components.js";
import { today } from "./pages/today.js";
import { drafts } from "./pages/drafts.js";
import { orders, assets, material, calendar } from "./pages/library.js";
import {
  settings,
  sources,
  voice,
  activity,
  access,
} from "./pages/settings.js";
const routes = {
  today,
  drafts,
  orders,
  assets,
  material,
  calendar,
  voice,
  sources,
  settings,
  access,
  activity,
};
const names = {
  today: "Today",
  drafts: "Drafts",
  orders: "Orders",
  assets: "Assets",
  material: "Material",
  calendar: "Calendar",
  voice: "Voice",
  sources: "Sources",
  settings: "Settings",
  access: "AI access",
  activity: "Activity",
};
const bar = document.querySelector("#bar");
let user = null,
  version = 0,
  timer,
  route = "";
function brand() {
  return h(
    "a.brand",
    { href: "#/today" },
    h("img", { src: "/app/icon.svg", alt: "" }),
    "Hookmill",
  );
}
function jump() {
  const q = input("", {
      placeholder: "Find a section or action…",
      autofocus: true,
    }),
    list = h("div.jump-list");
  const actions = [
    ...Object.entries(names).map(([key, label]) => [label, () => go(key)]),
    ["New draft", () => go("drafts/new")],
    ["New order", orderForm],
    ["Generate ideas", () => generate()],
  ];
  const d = dialog("Jump to", q, list);
  function draw() {
    list.replaceChildren(
      ...actions
        .filter(([name]) => name.toLowerCase().includes(q.value.toLowerCase()))
        .map(([name, fn]) =>
          button(
            name,
            () => {
              d.close();
              return fn();
            },
            "menu-link",
          ),
        ),
    );
  }
  draw();
  q.oninput = draw;
  q.onkeydown = (e) => {
    if (e.key === "Enter") list.querySelector("button")?.click();
  };
}
function header() {
  const menu = h("details.account");
  menu.append(
    h(
      "summary",
      { title: "Account menu", "aria-label": "Account menu" },
      (user.name || "H").slice(0, 1).toUpperCase(),
      " ⌄",
    ),
    h(
      "div.dropdown",
      {},
      h("small", {}, user.name),
      ...Object.keys(names)
        .slice(6)
        .map((k) => link(names[k], k, "menu-link")),
      button(
        "Sign out",
        async () => {
          await post("/auth/logout");
          location.reload();
        },
        "menu-link",
      ),
    ),
  );
  bar.replaceChildren(
    brand(),
    h(
      "nav",
      {},
      Object.keys(names)
        .slice(0, 6)
        .map((k) => link(names[k], k, route === k ? "active" : "")),
    ),
    h(
      "div.top-actions",
      {},
      button("⌘ K", jump, "shortcut", { title: "Jump to a section" }),
      menu,
    ),
  );
}
async function signin() {
  const state = await get("/auth/state");
  bar.replaceChildren(brand());
  function draw(register) {
    const email = input("", {
        required: true,
        type: "email",
        autocomplete: "email",
        placeholder: "you@example.com",
      }),
      password = input("", {
        required: true,
        type: "password",
        autocomplete: register ? "new-password" : "current-password",
        minlength: register ? 10 : 1,
      }),
      name = input("", { autocomplete: "name" });
    main.replaceChildren(
      h(
        "div.login",
        {},
        h("img.login-icon", { src: "/app/icon.svg", alt: "" }),
        h(
          "h1",
          {},
          register
            ? state.needs_owner
              ? "Create your workspace"
              : "Create an account"
            : "Welcome back",
        ),
        h("p.meta", {}, "Your progress, milled into posts."),
        form(
          [
            register ? field("Name", name) : null,
            field("Email", email),
            field("Password", password),
          ],
          async () => {
            const result = await post(
              "/auth/" + (register ? "register" : "login"),
              {
                email: email.value,
                password: password.value,
                ...(register ? { name: name.value } : {}),
              },
            );
            user = result.user;
            go("today");
            live.start();
            render();
          },
          register ? "Create account" : "Sign in",
        ),
        state.registration_open && !state.needs_owner
          ? button(
              register ? "Sign in" : "Create account",
              () => draw(!register),
              "quiet",
            )
          : null,
      ),
    );
  }
  draw(state.needs_owner);
}
async function render() {
  const token = ++version;
  const [page = "today", arg] = location.hash
    .replace(/^#\/?/, "")
    .split("/")
    .filter(Boolean);
  if (!user || page === "login") {
    user = null;
    live.stop();
    return signin();
  }
  route = routes[page] ? page : "today";
  header();
  document.title = names[route] + " · Hookmill";
  try {
    const contents = await routes[route](arg);
    if (token === version)
      main.replaceChildren(...contents.flat(Infinity).filter((x) => x != null));
  } catch (err) {
    if (token === version)
      main.replaceChildren(
        title(names[route]),
        h("p.error", {}, err.message),
        button("Try again", render),
      );
  }
}
window.addEventListener("hashchange", () => {
  document.querySelectorAll("dialog").forEach((d) => d.close());
  render();
  window.scrollTo(0, 0);
});
window.addEventListener("reloadpage", render);
document.addEventListener("click", (e) => {
  const m = document.querySelector(".account");
  if (m && !m.contains(e.target)) m.open = false;
});
document.addEventListener("keydown", (e) => {
  if (!user) return;
  if ((e.metaKey || e.ctrlKey) && e.key.toLowerCase() === "k") {
    e.preventDefault();
    jump();
    return;
  }
  if (
    e.altKey ||
    e.metaKey ||
    e.ctrlKey ||
    e.target.closest("input,textarea,select,dialog,[contenteditable]")
  )
    return;
  const action = {
    n: () => go("drafts/new"),
    o: orderForm,
    g: () =>
      generate(
        route === "today" ? location.hash.split("/")[2] || date() : date(),
      ),
  }[e.key.toLowerCase()];
  if (action) {
    e.preventDefault();
    Promise.resolve(action()).catch((e) => toast(e.message));
  }
});
live.on("*", (e) => {
  if (
    (route === "orders" &&
      (e.type.startsWith("order.") || e.type === "connected")) ||
    (route === "today" &&
      ["suggestions.generated", "material.changed"].includes(e.type))
  ) {
    clearTimeout(timer);
    timer = setTimeout(render, 120);
  }
});
try {
  user = (await get("/auth/me")).user;
  live.start();
} catch {}
await render();
