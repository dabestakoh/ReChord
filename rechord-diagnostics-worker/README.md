# ReChord Diagnostics Worker

Zero-dependency Cloudflare Worker that relays structured in-app diagnostic reports from ReChord to a private Discord Forum (or text) channel and returns a short Reference ID (`RC-XXXXXX`).

## Endpoints

- `GET /health` → `200 { "ok": true }`
- `POST /api/diagnostics/submit` → accepts `application/json` (`<= 320 KB`) or `multipart/form-data` (`<= 8.5 MB`, up to 3 screenshots or short MP4/WebM videos totaling `<= 7.5 MB` alongside the `<= 260 KB` `.txt` log), validates required `description` and `report`, applies best-effort per-isolate rate limiting (3 reports per 10 minutes per IP), neutralizes mentions, posts a Discord Forum thread with a structured embed + attachments, and returns `200 { "ok": true, "referenceId": "RC-XXXXXX" }`.

## Environment Variables & Secrets

- `DISCORD_DIAGNOSTICS_WEBHOOK_URL` **(Secret, required):** Discord webhook URL for your private diagnostics Forum channel.
- `DISCORD_CHANNEL_TYPE` *(optional, default `"forum"`)*: Set to `"text"` only if posting to a regular text channel instead of a Forum channel.
- `DISCORD_FORUM_TAG_MAP` *(optional)*: JSON map of category keys (`playback_audio`, `usb_dac`, `streaming_sources`, `downloads_local`, `crash_ui`, `other`, `crash`) to Discord Forum tag snowflake IDs.
- `DISCORD_DEFECTS_BOT_TOKEN` **(Secret, optional — enables cloud auto-triage):** Discord Bot token with **Message Content Intent** enabled in the Discord Developer Portal plus **View Channel**, **Read Message History**, **Send Messages in Threads**, and **Manage Threads** (for automatic forum tagging) on the diagnostics Forum channel. When set, the Worker posts at most one triage summary reply per thread (strictly skipping any thread where the same bot has already commented) and best-effort applies the matching Priority tag (`High`, `Medium`, `Low`, `Not in Priority`, plus `Needs Info` when details are missing without overwriting `Fixed`/`Duplicate`; already-replied threads are never retried) immediately after submission via `ctx.waitUntil`, plus a daily 9:00 AM `Asia/Manila` (`0 1 * * *` UTC) safety sweep.
- `DISCORD_DEFECTS_GUILD_ID` **(Secret, required for daily sweep):** Discord Server ID containing the diagnostics Forum channel.
- `DISCORD_DEFECTS_CHANNEL_ID` **(Secret, required for daily sweep):** Discord diagnostics Forum Channel ID.
- `GEMINI_API_KEY` **(Secret, optional):** Free Gemini API key for AI-written triage summaries. If unset, rate-limited, or unreachable, the Worker automatically falls back to its built-in deterministic rule-based log analyzer.
- `GEMINI_MODEL` *(optional, default `"gemini-3.5-flash-lite"`)*: Override the Gemini model name.

## Deploy & App Wiring

1. In Cloudflare (**Workers & Pages → Create → Workers → Continue with GitHub**), select this repository with **Path** = `/rechord-diagnostics-worker` and **Deploy command** = `npx wrangler deploy`.
2. Add Secret `DISCORD_DIAGNOSTICS_WEBHOOK_URL` in **Settings → Variables and Secrets** (or `npx wrangler secret put DISCORD_DIAGNOSTICS_WEBHOOK_URL`).
3. Verify `GET https://<worker-name>.<subdomain>.workers.dev/health` returns `{"ok":true}`.
4. Set GitHub Actions Repository Variable `DIAGNOSTICS_API_URL` (and optionally `local.properties`) to `https://<worker-name>.<subdomain>.workers.dev`.

## Local Test

```bash
node --test test/*.test.js
```
