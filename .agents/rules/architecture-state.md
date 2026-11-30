---
trigger: glob
globs:
  - "app/src/main/java/com/music/bitchord/playback/**/*.kt"
  - "app/src/main/java/com/music/bitchord/wear/**/*.kt"
  - "shared/**/*.kt"
---
# Architecture, State & Playback Rules

- **State & Concurrency:** Expose immutable `StateFlow`s from singleton holders/repositories; keep `MutableStateFlow` private. Bound fan-out, cancel obsolete jobs, use appropriate dispatchers (`Dispatchers.IO` for I/O/USB, `Dispatchers.Default` for DSP/bitmap work), and guard late async results by active account, route, or playback identity.
- **Playback & Audio Paths:** Keep Direct Source Stream and Seamless Quality Upgrade distinct. Preserve user queue, Play/Shuffle intent, manual order, and paused state. Retire old players before loading replacements.
- **Bit-Perfect & Volume Safety:** Report verified audio paths separately (Built-in DAP Hi-Res, Android 14+ USB, Direct USB). Preserve hardware DAC volume on connect; default unseen non-volume Direct USB DACs to software volume at a 50% safe cap. Never surface internal error codes in user-facing DAC copy.
- **Settings & Add-ons:** Seed new-install-only defaults via `prefs.all.isEmpty()` at the start of `AppSettings.init()` before migrations. Keep YouTube watch-history intact for streaming upgrades while isolating Local Library playback on-device, and preserve `q`-only add-on compatibility.
