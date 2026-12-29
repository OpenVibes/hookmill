<p align="center">
  <img src="site/assets/icon.svg" width="96" height="96" alt="Hookmill icon: a bold lemon hook on graphite">
</p>

<h1 align="center">Hookmill</h1>

<p align="center">
  <b>Your progress, milled into posts.</b><br>
  A self-hosted content factory for people who build in public: post ideas in your own voice from what you made today, drafts with a real character counter, and posters, banners and clips made by your own coding agents.<br>
  One Docker container on your own server. It never posts by itself. No cloud, no telemetry, no open ports.
</p>

<p align="center">
  <a href="https://hookmill.servewell.site/"><b>Website</b></a> ·
  <a href="https://github.com/OpenVibes/hookmill/releases/latest">Download</a> ·
  <a href="https://github.com/OpenVibes/hookmill/releases/latest/download/Hookmill_demo.mp4">Watch the film</a> ·
  <a href="#run-it">Run it</a> ·
  <a href="#add-a-runner">Add a runner</a> ·
  <a href="#give-it-to-your-agents">MCP</a>
</p>

<p align="center">
  <a href="https://hookmill.servewell.site/"><img src="site/assets/og.jpg" width="900" alt="A lemon yellow hand mill with two eyes and a hook for a nose. Three finished posts stand in front of it, each with its film, its app and its words."></a>
</p>

You shipped something today. Posting about it means finding the build number, picking a screenshot, making a banner that doesn't look like a template, and writing three lines that don't sound like a press release. By then it's tomorrow.

Hookmill collects what you made, suggests what to say in your own voice, and keeps your drafts honest with a counter that counts the way the post box does. When a post needs media, you place an order: a runner on your machine hands a written brief to Codex or Claude Code, and the poster, banner or clip comes back attached to a draft. You read it, change what you like, and post it yourself.

<p align="center">
  <img src="site/images/screens/post.webp" width="900" alt="The posts page: a list where every post has a tick box, a still of its film, the icon and name of its app and its words. Next to it the open post with its counter and its film.">
</p>

## What it does

**A list you can work through**
- **See what each post is about.** Every post shows the icon and name of its app, a still of its film or picture, and its words. The still is picked from the whole film, never its black first frame; point at it and a few seconds play.
- **Tick it when it's out.** One click moves a post to Completed, with an undo. Delete what you don't need: it waits in the trash and can come back.
- **Let it tidy itself.** In Settings, move completed posts to the trash after 7, 30 or 90 days (off unless you turn it on). The trash empties itself after 30 days, or never.

**Material**
- **From Daytrail.** Add a [Daytrail](https://github.com/OpenVibes/daytrail) server and a read-only key under Sources. Hookmill pulls each day's story, projects, builds, films, screenshots and commits every 30 minutes, with thumbnails stored locally.
- **From you and your agents.** Notes, uploads, and anything an agent adds over MCP. Hookmill works fine without Daytrail.

**Ideas and drafts**
- **Ideas in your voice.** A local model through Ollama (`qwen2.5:7b` by default) writes launch posts, progress notes, stats, one-liners and threads from your voice profile and the facts in your material. Each idea comes from one item, and one with a number, a name or a launch that isn't in it is thrown away. No model? Template ideas from the same material.
- **A counter you can trust.** Per-part counts from the official `twitter-text` rules: links count 23, most emoji 2, 280 per part. Threads you can add to and reorder; up to 4 images or 1 video per draft.
- **Revisions and undo.** The last 20 versions of each draft, and an activity log where every change by you or an agent can be undone.

**Orders**
- **Ask for media in words.** Poster, banner, card, clip, video, carousel or post text, with size presets (`1600×900`, `1500×500`, `1080×1080`, `1080×1920` or custom) and a length for video.
- **Made by agents on your machine.** The runner takes the order, makes a folder with `BRIEF.md`, your voice and the material, starts Codex or Claude Code, streams its progress into the order, and uploads everything it leaves in `out/`. `out/post.txt` becomes the draft's text.
- **Leases.** A run renews every 30 seconds; a crashed one is put back in the queue (twice at most). Cancel stops the agent on its next check-in. Each run has a 45-minute limit.

**Posting**
- **On the web**, Post on X opens the post box with your text, then asks for the post's link to mark it posted.
- **On Android**, the same list with the same tick and trash. Share sends the text and the media straight into the X app (or any app), one part at a time for a thread.

<table>
  <tr>
    <td><img src="site/images/screens/ideas.webp" alt="The Today page: suggested posts, each with its angle, the reason for it and a media hint."></td>
    <td><img src="site/images/screens/order.webp" alt="A finished order: the brief, the runner's notes and the film the agent made."></td>
  </tr>
  <tr>
    <td align="center"><sub>Ideas</sub></td>
    <td align="center"><sub>Order</sub></td>
  </tr>
  <tr>
    <td><img src="site/images/screens/calendar.webp" alt="The calendar: a month of planned and posted days with the picture of each post."></td>
    <td><img src="site/images/screens/voice.webp" alt="The Voice page: the writing rules and example posts every idea follows."></td>
  </tr>
  <tr>
    <td align="center"><sub>Calendar</sub></td>
    <td align="center"><sub>Voice</sub></td>
  </tr>
</table>

<sub>Screenshots show Hookmill's built-in demo: made-up projects, material and posts.</sub>

## Run it

You need Docker with Compose v2 on the machine that will be the server.

```sh
git clone https://github.com/OpenVibes/hookmill
```

```sh
cd hookmill/server && docker compose up -d --build
```

Open `http://<server>:8930/app/` and create the first account. It becomes the owner, and registration closes after it. Back up the `data` volume, which also holds the key that encrypts your source keys.

Just looking? `pip install . && hookmill demo --port 8931`, then sign in as `demo@example.com` / `demo-password-1`.

## Add a runner

On a machine where Codex or Claude Code is installed and signed in, with a full key from **Settings → AI access**:

```sh
mkdir -p ~/.local/bin && curl -fsS http://<server>:8930/runner.py -o ~/.local/bin/hookmill-runner && chmod +x ~/.local/bin/hookmill-runner
```

```sh
~/.local/bin/hookmill-runner login http://<server>:8930 --key hmk_...
```

```sh
~/.local/bin/hookmill-runner install-service
```

It's one Python 3.9+ file. `install-service` writes a systemd user unit on Linux or a launchd agent on macOS. Its settings are in `~/.config/hookmill/runner.json`: `agents` (default `codex,claude`), `workdir` (default `~/Desktop/hookmill-orders`), `max_minutes` (45), and `agent_settings` to give an agent your own command line, for example `{"codex": {"cmd": ["codex", "exec", "--skip-git-repo-check", "-"]}}`.

Agents only see the material you attached to the order. Read what they make before you post it.

## Settings

Set in `server/.env` (see `server/.env.example`):

| Variable | Default | What it does |
|---|---|---|
| `HOOKMILL_DATA` | `/data` | Database, media and the encryption key |
| `HOOKMILL_PORT` / `HOOKMILL_BIND` | `8930` / `0.0.0.0` | Where it listens |
| `HOOKMILL_REGISTRATION` | `closed` | `open` lets others register after the owner |
| `HOOKMILL_TZ` | `UTC` | The time zone your days follow, and what `today` means in a time range, e.g. `Europe/Berlin` |
| `NOTIFY_URL`, `NOTIFY_KEY` | *(empty)* | Where alerts about changes go, and the key for it; empty = off |
| `HOOKMILL_AI` | `on` | Ideas through Ollama; off gives template ideas |
| `HOOKMILL_OLLAMA` | `http://127.0.0.1:11434` | Ollama address |
| `HOOKMILL_MODEL` | `qwen2.5:7b` | Model for ideas (changeable in Settings) |
| `HOOKMILL_MAX_UPLOAD_MB` | `300` | Largest upload or agent output |
| `HOOKMILL_SESSION_DAYS` | `30` | How long a sign-in lasts |

On the server: `hookmill create-key --email you@example.com [--scope full|read]` prints an API key; `hookmill reset-password --email you@example.com` sets a new password.

## Give it to your agents

Hookmill speaks MCP (streamable HTTP) at `/mcp` with a `hmk_` key. **Settings → AI access** shows the lines to copy:

```sh
claude mcp add --transport http hookmill http://<server>:8930/mcp --header "Authorization: Bearer hmk_..."
```

Tools: `overview`, `get_voice`, `get_material`, `add_material`, `suggest_posts`, `list_suggestions`, `list_drafts`, `create_draft`, `update_draft`, `trash_drafts`, `restore_drafts`, `list_apps`, `save_app`, `queue_order`, `next_order`, `order_note`, `finish_order`, `list_assets`, `list_orders`, `get_order`, `changes`, `start_upload`, `finish_upload`. So an agent can draft a post about what it just finished, or work through orders itself without the runner. The full API and the runner protocol are in [CONTRACT.md](CONTRACT.md).

### What happened, and alerts

Drafts, ideas, orders, media and material take a time range, in the API and over MCP: `from`, `to` (a date, a time, or words such as `yesterday` and `last 7 days`) and `by=created|updated`. `changes` (`GET /api/v1/changes`) tells what you, your agents and Hookmill itself made, changed or finished in that range. A runner's progress notes and a sync that brought nothing are not changes. The rules are in [docs/CHANGES.md](docs/CHANGES.md).

With `NOTIFY_URL` and `NOTIFY_KEY` set, Hookmill posts an alert for each change to that address (`POST /api/v1/alerts`); without them it sends nothing. `hookmill.order.created` needs an agent when you queued the order yourself. An order an agent queued is for information, and so are all others: `order.done`, `.failed`, `.requeued`, `.cancelled`, `draft.created`, `.updated`, `.deleted`, `suggestion.created`, `.dismissed`, `material.created`, `asset.created`, `source.created`, `.updated`, `.synced`, `.failed`, `voice.updated` and `settings.updated`. A runner taking an order and uploading its files sends none: the order tells when it is done.

## How it works

```
 Daytrail ─┐                          ┌─ web app (/app/) ─ Post on X opens the post box
 notes    ─┼─▶  Hookmill server  ─────┼─ Android app ───── share sheet → X app
 agents   ─┘    FastAPI + SQLite      └─ MCP
                Ollama (ideas)
                      ▲  orders, notes, files
                      │
                 hookmill-runner ── Codex / Claude Code in ~/Desktop/hookmill-orders/<order>/
```

## Security and privacy

- **No posting access.** Hookmill has no X account, token or API. Only you post.
- **Plain HTTP.** Keep it on Tailscale or WireGuard and closed to the internet and the LAN.
- **Accounts.** Passwords hashed with scrypt; sessions and keys stored only as hashes; full or read-only keys; sign out everywhere voids them all. Source keys are encrypted at rest.
- **Uploads** are checked by type and size, and media is served only to signed-in clients.
- **No telemetry.** The server talks only to your Ollama and the Daytrail servers you add.

## Apps

| Platform | What it is |
|---|---|
| Web | The full app at `/app/`, served by the server |
| Android | Posts with their app and film, a tick, Completed and Trash; today and ideas, the counter, orders, assets, share to X, Hookmill in the share sheet, order notifications. `Hookmill-android.apk` on the [latest release](https://github.com/OpenVibes/hookmill/releases/latest) |
| Runner | `hookmill-runner`, one file, macOS and Linux |

## Development

```sh
python3 -m venv .venv && .venv/bin/pip install -e '.[test]' && .venv/bin/python -m pytest -q
```

The web app is plain ES modules with no build step; `twitter-text` is vendored.

```
hookmill_server/   FastAPI app, runner.py, idea writer, MCP tools, demo
hookmill_server/web/app/   web app      web/landing/   small landing page
android/           Kotlin + Jetpack Compose app
server/            Dockerfile, docker-compose.yml, deploy.sh
site/              the website: a 3D page without a build step (three.js is vendored)
tests/             pytest
```

## License

MIT, OpenVibes. X, Codex, Claude Code and the other tools named here belong to their owners; Hookmill isn't affiliated with them.
