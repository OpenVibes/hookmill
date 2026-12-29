// The apps posts are about. Their icon and name stand beside every post.
import { api, del, get, patch, post } from "../api.js";
import { button, dialog, empty, field, form, h, input, refresh, title, toast } from "../ui.js";
import { appMark } from "../look.js";

export async function apps() {
  const { apps } = await get("/apps");
  async function send(app, file) {
    const body = new FormData();
    body.append("file", file);
    await api(`/apps/${app.id}/icon`, { method: "POST", form: body });
  }
  function edit(app) {
    const name = input(app?.name || "", { required: true, maxlength: 60, autofocus: true }),
      file = input("", { type: "file", accept: "image/png,image/jpeg,image/webp" });
    const box = dialog(
      app ? app.name : "New app",
      form(
        [field("Name", name), field(app?.icon ? "New icon" : "Icon", file)],
        async () => {
          const made = app ? await patch("/apps/" + app.id, { name: name.value }) : await post("/apps", { name: name.value });
          if (file.files[0]) await send(made, file.files[0]);
          box.close();
          refresh();
        },
        app ? "Save" : "Add app",
      ),
      app
        ? button(
            "Delete this app",
            async () => {
              await del("/apps/" + app.id);
              box.close();
              toast("Deleted. Its posts are still there.");
              refresh();
            },
            "quiet danger",
          )
        : null,
    );
  }
  return [
    title("Apps", button("Add an app", () => edit(), "primary")),
    h("p.meta.lede", {}, "Every post can say which app it is about. A new app finds its posts by itself: by the names of their files, and by their words."),
    apps.length
      ? h(
          "div.app-grid",
          {},
          apps.map((a) =>
            button(
              [appMark(a, 52), h("b", {}, a.name), h("small", {}, a.drafts === 1 ? "1 post" : a.drafts + " posts")],
              () => edit(a),
              "app-tile",
            ),
          ),
        )
      : empty("Add the first app, with its icon."),
  ];
}
