// Preserve twitter-text URL handling and normalize modern composite emoji to one weighted symbol.
import { parseTweet } from "./twitter-text.js";
import emoji from "./emoji.json" with { type: "json" };
const sequences = new RegExp(
  emoji.sequences
    .map((s) => s.replace(/[.*+?^${}()|[\]\\]/g, "\\$&"))
    .join("|"),
  "gu",
);
export function weightedLength(text) {
  return parseTweet(text.replace(sequences, "🙋")).weightedLength;
}
