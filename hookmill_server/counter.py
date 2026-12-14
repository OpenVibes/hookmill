"""Use the same Unicode sequence table as the browser before the twitter-text v3 parser."""

import json
import re
from importlib.resources import files

from twitter_text import parse_tweet

data = files("hookmill_server").joinpath("web/app/js/emoji.json")
sequences = re.compile("|".join(map(re.escape, json.loads(data.read_text(encoding="utf-8"))["sequences"])))


def counts(parts):
    return [parse_tweet(sequences.sub("🙋", text)).weightedLength for text in parts]
