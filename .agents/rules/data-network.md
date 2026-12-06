---
trigger: glob
globs: "app/src/main/java/com/music/bitchord/data/**/*.kt, app/src/main/java/com/music/bitchord/auth/**/*.kt, app/src/main/java/com/music/bitchord/download/**/*.kt, shared/**/*.kt"
---
# Data, Storage & Networking Rules

- **Networking (Ktor 3 & Serialization):** Use the shared Ktor 3 + `kotlinx-serialization-json` stack. Never hardcode private tokens, signing keys, or override user-configured server URLs. Keep `InnerTubeX` and stripped `NewPipeExtractor` dependencies aligned.
- **Local Storage:** Use `EncryptedSharedPreferences` (`security-crypto`) for auth/session secrets and `SharedPreferences` for settings/capability caches (`rechord_dac_capabilities`). Preserve existing user data, indexes, playlists, and listening history across upgrades.
- **Resilience & Privacy:** Retain valid cached data across transient network failures and isolate optional enrichments from primary playback/library flows. Keep **Settings → Diagnostics** opt-in with bounded, redacted logs (no credentials, signed URLs, or local file paths).

> Part of the ReChord docs: see the [Documentation Map](../../AGENTS.md#documentation-map).
