import { get, post } from "../api.js";
import {
  h,
  button,
  link,
  title,
  section,
  fmt,
  shift,
  date,
  chip,
  empty,
  go,
  refresh,
} from "../ui.js";
import {
  addNote,
  generate,
  orderForm,
  kinds,
  thumb,
  draftLink,
  orderLink,
} from "../components.js";

export async function today(day = date()) {
  const data = await get("/today?day=" + day),
    ms = data.material;
  const lead = ms.find((m) => m.kind === "day") || ms[0],
    art = ms.find((m) => m.thumb);
  const ideas = data.suggestions.filter((s) => s.status === "new");
  const arrows = h(
    "div.date-nav",
    {},
    button("‹", () => go("today/" + shift(day, -1)), "icon", {
      title: "Previous day",
    }),
    h("span", {}, fmt(day, { month: "short", day: "numeric" })),
    button("›", () => go("today/" + shift(day, 1)), "icon", {
      title: "Next day",
    }),
  );
  const head = title(
    day === date() ? "Today" : "Day journal",
    arrows,
    button(
      [h("b", {}, "✧"), " Generate ideas"],
      () => generate(day),
      "primary",
    ),
  );
  const hero = lead
    ? h(
        "article.lead",
        {},
        h(
          "div.lead-copy",
          {},
          h(
            "div.kicker",
            {},
            h("i.line"),
            lead.kind === "day" ? "Day digest" : "From your material",
          ),
          h("h2", {}, lead.title),
          h("p", {}, lead.text.split("\n")[0]),
          h(
            "div.hero-foot",
            {},
            art?.project ? chip(art.project) : null,
            link("View material ↗", "material/" + day),
          ),
        ),
        art
          ? h(
              "figure",
              {},
              thumb(art.thumb, art.title),
              h("figcaption", {}, art.title),
            )
          : null,
      )
    : empty("Your day starts with material. Add a note or connect a source.");
  const otherMedia = ms.filter((m) => m.thumb && m.id !== art?.id);
  const notes = ms.filter((m) => m.kind === "note" && m.id !== lead?.id);
  return [
    h(
      "div.dateline",
      {},
      fmt(day, {
        weekday: "long",
        month: "long",
        day: "numeric",
        year: "numeric",
      }),
    ),
    head,
    section(
      "Source material",
      button("+ Add note", () => addNote(day), "quiet"),
    ),
    hero,
    otherMedia.length
      ? h(
          "div.day-media",
          {},
          otherMedia.map((m) =>
            link(
              [thumb(m.thumb, m.title), h("small", {}, m.title)],
              "material/" + day,
            ),
          ),
        )
      : null,
    notes.length
      ? h(
          "details.notes-strip",
          {},
          h(
            "summary",
            {},
            notes.length + " journal note" + (notes.length > 1 ? "s" : ""),
          ),
          notes.map((m) => h("p", {}, h("strong", {}, m.title + "  "), m.text)),
        )
      : null,
    section("Suggested posts", h("span.meta", {}, ideas.length + " ideas")),
    ideas.length
      ? h(
          "div.ideas",
          {},
          ideas.map((s) =>
            h(
              "article.idea",
              {},
              h(
                "div.idea-head",
                {},
                chip(s.angle),
                h("small", {}, s.model === "template" ? "Template" : s.model),
              ),
              h("p.post-text", {}, s.text),
              h("p.rationale", {}, s.why),
              h(
                "div.hint",
                {},
                s.material_ids
                  .map((i) => ms.find((m) => m.id === i))
                  .filter((m) => m?.thumb)
                  .map((m) => thumb(m.thumb, m.title)),
                h("span", {}, s.media_hint),
                button(
                  "Order it ↗",
                  () =>
                    orderForm({
                      kind: kinds.includes(s.media_hint)
                        ? s.media_hint
                        : "poster",
                      title: s.media_hint + " for " + (lead?.title || day),
                      brief: s.text,
                      material_ids: s.material_ids,
                    }),
                  "text-btn",
                ),
              ),
              h(
                "div.idea-foot",
                {},
                button("＋ Keep as draft", async () => {
                  const d = await post("/suggestions/" + s.id + "/keep");
                  go("drafts/" + d.id);
                }),
                button(
                  "Dismiss",
                  async () => {
                    await post("/suggestions/" + s.id + "/dismiss");
                    refresh();
                  },
                  "quiet",
                ),
              ),
            ),
          ),
        )
      : empty("Generate ideas from this day’s material."),
    h(
      "div.two",
      {},
      h(
        "section",
        {},
        section("Day’s drafts", link("All drafts ↗", "drafts")),
        data.drafts.length
          ? data.drafts.map(draftLink)
          : empty("No drafts for this day."),
      ),
      h(
        "section",
        {},
        section("Day’s orders", link("All orders ↗", "orders")),
        data.orders.length
          ? data.orders.map(orderLink)
          : empty("No orders for this day."),
      ),
    ),
  ];
}
