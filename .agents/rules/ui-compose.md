---
trigger: glob
globs: "**/*Screen*.kt, **/*Component*.kt, app/src/main/java/com/music/bitchord/ui/**/*.kt, sharedUi/**/*.kt, tv/**/*.kt, wearos/**/*.kt"
---
# UI & Compose Performance Rules

- **Compose Performance & Profiling:** Follow `jetpack-compose-performance` (`android-profiler` for jank/startup traces). Keep params `@Immutable`/`@Stable`, defer reads in lambdas (`Modifier.offset { }`, `graphicsLayer { }`), use `drawWithCache`, and never sort/filter/do I/O in composables.
- **3-Point Blast-Radius Check (Outside the diff):**
  1. Shared UI default/theme token changed → check `Theme.kt` and unmodified callers across Dark/AMOLED/Light.
  2. Animation duration/layout constant changed → grep the file for the old literal to catch paired handoffs.
  3. Sort/filter/menu option added → grep sibling screens (`DetailScreen`, `MainActivity`, `LocalFolder`) for parity.
- **Visual Verification:** Render `@Preview` PNGs via `android preview render` (`compose-preview`) + `pro` UI Layout Reviewer. Cloud fallback: `:app:compileDevDebugKotlin --console=plain --quiet` via `flash_lite`.
- **Design Language & Palette:** Follow Apple Music layout grammar (title/credit/details headers, equal Play/Shuffle, floating frosted bars). Stick to ReChord's monochrome palette (`primary`/`onPrimary`/`onSurface`/`surface`/`outline`, `AccentRed` where appropriate)—never stock M3 purple (`FilledTonalButton`, `FilterChip`/`AssistChip`, unset containers).
- **Liquid Glass & Settings Parity:** Support Liquid Glass (`LocalLiquidGlassEnabled.current && isGlassSupported() && !reduceDynamicBlur`, `liquidGlassRim`, `glassIndicatorColor`, `GLASS_EDGE_WIDTH`, `GLASS_EDGE_COLOR`) + crisp solid fallback. Honor `reduceDynamicBlur`, `reduceAnimation`, Light/Dark/AMOLED (dark `InlineQueue`), Autoplay, and bar/section toggles. Prefix output-specific Settings rows ("USB only", "Direct USB only", "Headphone jack only") + "Saved for this DAC" when per-DAC.
- **Multi-Form-Factor & Safe Areas:** Verify Portrait, Landscape (90°/270°), DAPs (`320–360dp` / `560–720×360dp`), Car (`640×360dp`–`1280×720dp`), and Tablets.
  - Enforce `navigationBars ∪ displayCutout` horizontal insets at Activity root, `sideBySideChrome`, and every `ModalBottomSheet`/`Dialog`/`Popup` (`PopupPositionProvider`).
  - Never put 4-sided `.navigationBarsPadding()` inside centered `widthIn(max = ...)` drawers/sheets; put horizontal/top safe insets outside and bottom-only nav padding inside.
  - Landscape (`width >= 560dp && width > height`): keep `FloatingBottomBar` + `MiniPlayer` side by side (`<= 880dp`), cap `BottomFadeScrim`/`FloatingBarsTapGuard` to bar width (A–Z rail untinted), keep `isNavigationBarContrastEnforced = false`.
- **Responsive Chrome & Parity:** Use `BoxWithConstraints` for grids; make > 4-item dialogs/sheets vertically scrollable; single-line ellipsis (`maxLines = 1, softWrap = false`) on pill/tab/action labels; hide `FrostedTopBar` when a sub-mode draws its own header; use 2-column landscape layouts for `NowPlayingLayoutPicker`, `VinylAppearanceEditor`, and `LocalTagEditorDialog`; scale `AdaptivePlaybackPillRow`. Local detail screens reuse online headers/artwork; every `⋮` button attaches `Modifier.menuAnchor()`.
- **DEX Budget (`<= 240` regs) & Lists/Bitmaps:** Enforce `DexRegisterBudgetTest`—never add locals/lambdas/`collectAsStateWithLifecycle()` directly in giant composables (`BitChordApp`, `NowPlayingScreen`, `AlternateNowPlaying`, `SettingsScreen`); bundle into `Args`/`Prefs`/`Modals` + private helpers. Use stable `Lazy*` keys, synchronous `requestScrollToItem`, `rememberCompactArtworkRequest(url, px)` in lists (never raw URLs or `Size.ORIGINAL`), `maximumOutputDimension` on `DataSourceBitmapLoader`, off-thread vinyl pre-baking (lifted/swiping discs at `alpha = 1f`, `PlayerDock.artworkInFlight` synced to live sheet position), and foreground-gated clocks.

> Part of the ReChord docs: see the [Documentation Map](../../AGENTS.md#documentation-map).
