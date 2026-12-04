---
trigger: glob
globs: "**/*Screen*.kt, **/*Component*.kt, app/src/main/java/com/music/bitchord/ui/**/*.kt, sharedUi/**/*.kt, tv/**/*.kt, wearos/**/*.kt"
---
# UI & Compose Performance Rules

- **Compose Performance (`jetpack-compose-performance`):** Keep composable parameters stable/immutable, defer state reads inside lambdas (`Modifier.offset { ... }`, `graphicsLayer { ... }`), avoid allocations or recomposition storms in lyrics/mesh backgrounds, and use `drawWithCache` for custom drawing/shadows.
- **Headless Visual Verification (with Cloud Fallback):** Whenever Compose UI files (`NowPlayingScreen.kt`, `sharedUi/`, etc.) are modified, automatically render and inspect `@Preview` PNGs with `android preview render` (per `compose-preview`) plus the `pro` UI Layout Reviewer instead of asking the user to launch an emulator. If `android` CLI is unavailable in an isolated cloud sandbox, skip preview rendering and verify via `flash_lite` running `./gradlew :app:compileDevDebugKotlin --console=plain --quiet`.
- **Output-Specific Settings:** A Settings row that applies only to some outputs begins its description with where it applies ("USB only", "Direct USB only", "Headphone jack only") and, when it is remembered per DAC, says "Saved for this DAC". Hide a row only when it has no meaning without an attached DAC; a global default stays visible with wording that says so.
- **Design Language:** ReChord and BitChord follow Apple Music's design language (the web app replicates it). Where Apple Music has a pattern for a screen, match it before inventing one: headers with a title, a credit line and a quieter details line; Play and Shuffle as an equal pair; scrolling segmented tabs; floating, frosted bars (mini player, bottom bar) that overlap the list on purpose. The same kind of page keeps the same control, size and wording. Don't change one page type's layout for a few pixels of space, and don't add padding to avoid the floating bars.
- **ReChord Visual Template:** Reuse existing Compose components, typography, glass surfaces (`Haze`), pills, spacing, and artwork-derived theme colors. Never drift into foreign UI templates.
- **Settings Parity:** Adapt cleanly to `reduceDynamicBlur` (solid high-contrast fallback), `reduceAnimation` (snap instead of spring), Light/Dark theme (including dark-styled surfaces like `InlineQueue`), Autoplay, and Lyrics/Stats/Volume/Home visibility toggles.
- **Multi-Form-Factor & Safe Areas:** Support Portrait, Landscape (both 90° and 270°), DAPs (`560–720×360dp`), Car Head-Units (`640×360dp`–`1280×720dp`), and Tablets. Enforce `navigationBars ∪ displayCutout` horizontal insets at the Activity root and inside every `ModalBottomSheet` / `Dialog` / `Popup` (`PopupPositionProvider` for `Popup`s).
- **Landscape & Scrims:** In landscape (`width >= 560dp && width > height`), keep `FloatingBottomBar` + `MiniPlayer` side by side (`<= 880dp`) and cap `BottomFadeScrim` / `FloatingBarsTapGuard` to that width so side rails (A–Z index) stay untinted and tappable.
- **`MainActivity.BitChordApp` Limit:** Never add inline lambdas or state to `BitChordApp`; extract top-level private helpers/composables.
- **Lists & Vinyl GPU:** Use stable unique `LazyColumn`/`LazyRow` keys, call `requestScrollToItem` synchronously on content switches, pre-bake vinyl textures off-thread (`Dispatchers.Default`), and gate spin/visualizer clocks on foreground visibility.

> Part of the ReChord docs: see the [Documentation Map](../../AGENTS.md#documentation-map).
