---
trigger: glob
globs: "**/*Test.kt, **/res/values*/strings.xml"
---
# Testing & Localization Rules

- **Test Stack & Strategy:** Use JUnit 4 (`junit:junit:4.13.2`), `kotlin.test`, `kotlinx-coroutines-test`, and `okhttp3:mockwebserver`. Consult `testing-setup` when adding new test harnesses and `android-profiler` for Perfetto/startup/memory traces. Back critical structural rules with fast JVM architecture tests (`PlaybackArchitectureTest`, `DexRegisterBudgetTest`, `LocaleStringsTest`).
- **Targeted Runs:** Run single-class or single-test Gradle filters via `flash_lite` (`gradle-ci-scout`) with `--console=plain --quiet` during iteration.
- **Locale String Sync (All 20 Catalogs):** Whenever adding or renaming user-facing keys in `app/src/main/res/values/strings.xml`, update all 20 `values*/strings.xml` catalogs (default + 19 locales) and verify with `LocaleStringsTest`.
- **Emulator & Full-APK ART Verification:** After whole user-facing features or edits to giant UI files (`MainActivity`, `NowPlayingScreen`, `AlternateNowPlaying`, `SettingsSheet`), install `devDebug` on `rechord_api36`, run `adb shell cmd package compile -m verify -f com.rechord.preview` (confirm zero `Verification error` lines in `dex2oat`), run `DexRegisterBudgetTest`, and test online/offline flows live. **Always launch the emulator in a visible window** (never `-no-window` unless explicitly asked) and leave it visible.

> Part of the ReChord docs: see the [Documentation Map](../../AGENTS.md#documentation-map).
