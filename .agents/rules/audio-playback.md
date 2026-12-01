---
trigger: glob
globs: "app/src/main/java/com/music/bitchord/playback/**/*.kt, app/src/main/cpp/bitperfect/**"
---
# Audio Playback, DSP & USB DAC Rules

- **Thread-Safety & Buffer Hygiene:** Protect shared transport/volume/sink state with explicit synchronization or single-threaded executors. Guard against ring-buffer priming deadlocks at EOS, stale async hardware read-backs overwriting optimistic volume steps, and crossfade spare players overwriting audible `AudioOutputStatus` telemetry.
- **USB & DAP Bit-Perfect Constraints:**
  - Keep **Android 14+ USB** (`USB_ANDROID`) as the default on API 34+ without silently hijacking into exclusive `USB_DIRECT`.
  - **Volume ownership:** ReChord's volume applies to Direct USB and the Android bit-perfect mixer (the listener's saved per-DAC level, else **40%**, `DacMemory`; only levels the listener sets are saved, one memory per volume control (`VolumeKind`); software volume where hardware volume cannot be set or confirmed, still **100 / 100 · Bit-Perfect**). Other Android outputs follow Android media volume; the app scales them only for the USB reduction below. Direct USB opens the DAC fully on close (60% if Android last refused that DAC's media volume), then a USB DAC's Android media volume is set to the listener's saved level, else 60% (saved, then 60%, at most), best effort: it never pauses, delays or fails playback. While Android shows more than 60% and refuses, `MediaVolumeGuard` plays quieter.
  - Distinguish physical USB unplugs from kernel driver handoffs (no 3-second stall on detach) and remember canceled USB permission prompts per attachment to avoid loops.
  - Keep `DirectAudioTrackTransport` pinned-device-free on DAP HALs that reject post-build `setPreferredDevice`, and preserve monotonic `playedFrames()` during EOS/rate-switch drains.
- **Output Changes:** Every output trigger goes through `OutputCoordinator` (one change at a time, never cancelled by a newer one, every wait bounded). Playback continues on the next output with the listener's play/pause choice; only Bluetooth loss pauses. Output errors never skip a track or spend its retry budget (`AudioErrorRecovery`). Readiness polls have no side effects.
- **Player Rebuild Ordering:** When switching away from `USB_DIRECT`, release old players and await `BitPerfectOutput.normalOutputPending()` *before* probing `shouldEnableFloatOutput()` and building the replacement player.
