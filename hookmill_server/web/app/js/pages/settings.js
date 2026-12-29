import { get, post, patch, del } from "../api.js";
import {
  h,
  button,
  link,
  title,
  section,
  field,
  form,
  area,
  input,
  select,
  chip,
  dialog,
  copyText,
  toast,
  empty,
  go,
  refresh,
  date,
} from "../ui.js";
import { generate } from "../components.js";
import { daysPicker } from "./posts.js";
const snippet = (text) =>
  h(
    "div.snippet",
    {},
    h("pre", {}, text),
    button("Copy", () => copyText(text), "quiet"),
  );
export async function voice() {
  const v = await get("/voice");
  const profile = area(v.profile, { rows: 13, required: true }),
    language = input(v.language, { required: true }),
    emoji = input(v.max_emoji, { type: "number", min: 0, max: 100 }),
    tags = input("", { type: "checkbox", checked: v.hashtags });
  const values = () => ({
    profile: profile.value,
    language: language.value,
    max_emoji: +emoji.value,
    hashtags: tags.checked,
  });
  return [
    title("Voice"),
    h(
      "div.settings-panel",
      {},
      form(
        [
          field("Rules and example posts", profile),
          h(
            "div.two",
            {},
            field("Default language", language),
            field("Maximum emoji", emoji),
          ),
          h("label.check", {}, tags, "Allow hashtags"),
        ],
        async () => {
          await patch("/voice", values());
          toast("Voice saved");
        },
        "Save voice",
      ),
    ),
    section("Test the voice"),
    button("Generate 3 one-liners", async () => {
      await patch("/voice", values());
      const j = await generate(date(), { count: 3, angle: "one-liner" });
      const { suggestions } = await get("/suggestions?day=" + date());
      dialog(
        "Voice test",
        ...suggestions
          .filter((s) => j.suggestion_ids.includes(s.id))
          .map((s) => h("p.post-text", {}, s.text)),
        !j.suggestion_ids.length
          ? empty("Add material for today to test this voice.")
          : null,
      );
    }),
  ];
}
export async function sources() {
  const { sources } = await get("/sources");
  function edit(s = {}) {
    const name = input(s.name || "", { required: true }),
      url = input(s.url || "", {
        type: "url",
        required: true,
        placeholder: "http://my-server",
      }),
      key = input("", {
        type: "password",
        required: !s.id,
        placeholder: s.id ? "Saved ····" + s.key_last4 : "dtk_…",
        autocomplete: "off",
      }),
      enable = input("", { type: "checkbox", checked: s.enabled ?? true });
    const d = dialog(
      s.id ? "Edit source" : "Connect Daytrail",
      form(
        [
          field("Name", name),
          field("Daytrail URL", url),
          field("Read-only key", key),
          h("label.check", {}, enable, "Enable scheduled sync"),
        ],
        async () => {
          const v = {
            name: name.value,
            url: url.value,
            enabled: enable.checked,
          };
          if (key.value) v.key = key.value;
          if (s.id) await patch("/sources/" + s.id, v);
          else await post("/sources", v);
          d.close();
          refresh();
        },
        "Save source",
      ),
    );
  }
  return [
    title(
      "Sources",
      button("+ Connect Daytrail", () => edit(), "primary"),
    ),
    ...sources.map((s) =>
      h(
        "article.settings-panel",
        {},
        h("div.section-head", {}, h("h2", {}, s.name), chip(s.kind)),
        s.kind === "manual"
          ? h("p.meta", {}, "Notes, file uploads and agent contributions.")
          : h(
              "div.stack",
              {},
              h("p.meta", {}, s.url + " · ····" + s.key_last4),
              h(
                "p",
                {},
                (s.enabled
                  ? "Automatic sync enabled"
                  : "Automatic sync paused") +
                  " · " +
                  (s.last_sync
                    ? "Last synced " + new Date(s.last_sync).toLocaleString()
                    : "Awaiting first sync"),
              ),
              s.last_error ? h("p.error", {}, s.last_error) : null,
              h(
                "div.actions",
                {},
                button("Sync now", async () => {
                  const x = await post("/sources/" + s.id + "/sync");
                  toast(x.count + " material items processed");
                  refresh();
                }),
                button("Test", async () => {
                  const x = await post("/sources/" + s.id + "/test");
                  toast("Connected · " + x.days + " digest days");
                }),
                button("Edit", () => edit(s)),
              ),
            ),
      ),
    ),
  ];
}
export async function access() {
  const { keys } = await get("/keys");
  function newKey() {
    const name = input("", { required: true, placeholder: "Studio runner" }),
      scope = select(["full", "read"]);
    const d = dialog(
      "Create API key",
      form(
        [field("Key name", name), field("Scope", scope)],
        async () => {
          const k = await post("/keys", {
            name: name.value,
            scope: scope.value,
          });
          d.close();
          dialog(
            "Copy your key",
            h("p.meta", {}, "This token is shown once."),
            snippet(k.token),
          );
          refresh();
        },
        "Create key",
      ),
    );
  }
  return [
    title("AI access", button("+ Create key", newKey, "primary")),
    section("API keys"),
    keys.length
      ? keys.map((k) =>
          h(
            "div.listrow",
            {},
            h(
              "div",
              {},
              h("strong", {}, k.name),
              h("small", {}, k.prefix + "… · " + k.scope),
            ),
            button(
              "Revoke",
              async () => {
                const d = dialog(
                  "Revoke " + k.name + "?",
                  button(
                    "Revoke key",
                    async () => {
                      await del("/keys/" + k.id);
                      d.close();
                      refresh();
                    },
                    "danger",
                  ),
                );
              },
              "quiet",
            ),
          ),
        )
      : empty("Create a key to connect an agent or runner."),
    section("Connect Claude Code"),
    snippet(
      `claude mcp add --transport http hookmill ${location.origin}/mcp --header "Authorization: Bearer YOUR_HMK_KEY"`,
    ),
    section("Connect Codex"),
    snippet(
      `export HOOKMILL_KEY='YOUR_HMK_KEY'\ncodex mcp add hookmill --url ${location.origin}/mcp --bearer-token-env-var HOOKMILL_KEY`,
    ),
  ];
}
export async function activity() {
  const { activity } = await get("/activity");
  return [
    title("Activity"),
    activity.length
      ? activity.map((a) =>
          h(
            "div.listrow",
            {},
            h(
              "div",
              {},
              h("strong", {}, a.action.replaceAll(".", " · ")),
              h(
                "small",
                {},
                a.target +
                  " · " +
                  a.who +
                  " via " +
                  a.via +
                  " · " +
                  new Date(a.at).toLocaleString(),
              ),
            ),
            a.undone
              ? chip("undone")
              : button("Undo", async () => {
                  await post("/activity/" + a.id + "/undo");
                  refresh();
                }),
          ),
        )
      : empty("Your workspace changes will appear here."),
  ];
}
export async function settings() {
  const [{ user }, ai, { runners }, { sessions }] = await Promise.all([
    get("/auth/me"),
    get("/settings"),
    get("/runners"),
    get("/auth/sessions"),
  ]);
  const name = input(user.name),
    model = input(ai.model, { required: true }),
    on = input("", { type: "checkbox", checked: ai.ai });
  const current = input("", {
      type: "password",
      required: true,
      autocomplete: "current-password",
    }),
    pw = input("", {
      type: "password",
      required: true,
      minlength: 10,
      autocomplete: "new-password",
    });
  return [
    title("Settings"),
    h(
      "div.settings-grid",
      {},
      h(
        "article.settings-panel",
        {},
        section("Account", chip(user.role)),
        h("p.meta", {}, user.email),
        form(
          [field("Display name", name)],
          async () => {
            await patch("/auth/me", { name: name.value });
            toast("Name saved");
          },
          "Save account",
        ),
        section("Password"),
        form(
          [field("Current password", current), field("New password", pw)],
          async (f) => {
            await post("/auth/password", {
              current: current.value,
              new: pw.value,
            });
            f.reset();
            toast("Password changed");
          },
          "Change password",
        ),
      ),
      h(
        "article.settings-panel",
        {},
        section("Local AI"),
        form(
          [
            h("label.check", {}, on, "Use Ollama for suggestions"),
            field("Model", model),
          ],
          async () => {
            await patch("/settings", { ai: on.checked, model: model.value });
            toast("AI settings saved");
          },
        ),
        section("Clean up"),
        h(
          "div.form",
          {},
          field("Move completed posts to the trash", daysPicker("clean_days", ai.clean_days)),
          field("Empty the trash", daysPicker("trash_days", ai.trash_days)),
          h("p.meta", {}, "Films and pictures stay in Assets."),
        ),
        section("Workspace"),
        ["Apps", "Voice", "Sources", "AI access", "Activity"].map((v, i) =>
          link(
            v + " ↗",
            ["apps", "voice", "sources", "access", "activity"][i],
            "menu-link",
          ),
        ),
      ),
    ),
    section("Runners"),
    runners.length
      ? runners.map((r) =>
          h(
            "div.listrow",
            {},
            h("strong", {}, r.name),
            h(
              "small",
              {},
              r.agents.join(" · ") +
                " · " +
                new Date(r.last_seen).toLocaleTimeString(),
            ),
          ),
        )
      : empty("No runner has checked in during the last ten minutes."),
    section("Install a runner"),
    snippet(
      `mkdir -p ~/.local/bin && curl -fsS ${location.origin}/runner.py -o ~/.local/bin/hookmill-runner && chmod +x ~/.local/bin/hookmill-runner && ~/.local/bin/hookmill-runner login ${location.origin} --key YOUR_HMK_KEY && ~/.local/bin/hookmill-runner install-service`,
    ),
    section(
      "Sessions",
      button(
        "Sign out everywhere",
        () => {
          const d = dialog(
            "Sign out everywhere?",
            h("p", {}, "All sessions and API keys will be revoked."),
            button(
              "Sign out everywhere",
              async () => {
                await post("/auth/logout-all");
                location.reload();
              },
              "danger",
            ),
          );
        },
        "quiet",
      ),
    ),
    sessions.map((s) =>
      h("div.listrow", {}, s.name, s.current ? chip("current") : null),
    ),
  ];
}
