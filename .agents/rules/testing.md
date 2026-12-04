---
trigger: glob
globs: "**/*Test.kt, **/res/values*/strings.xml"
---
# Testing & Localization Rules

- **Test Stack:** Use JUnit 4 (`junit:junit:4.13.2`), `kotlin.test`, `kotlinx-coroutines-test`, and `okhttp3:mockwebserver` for HTTP/add-on protocol tests. Add focused unit tests for new logic.
- **Targeted Runs:** Run single-class or single-test Gradle filters via the `flash_lite` Build Scout instead of full-project test suites during iteration.
- **Locale String Sync:** Whenever adding or renaming user-facing keys in `app/src/main/res/values/strings.xml`, update all 20 Android `values*/strings.xml` catalogs and verify with `LocaleStringsTest`.

> Part of the ReChord docs: see the [Documentation Map](../../AGENTS.md#documentation-map).
