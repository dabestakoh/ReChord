# ReChord Agent Instructions

Standards: [RECHORD-STANDARDS.md](docs/RECHORD-STANDARDS.md) · Syncs: [UPSTREAM-SYNC-POLICY.md](docs/UPSTREAM-SYNC-POLICY.md).

## Architecture Map
- **Modules:** `:shared` (KMP/Ktor), `:sharedUi` (CMP UI), `:rustCore`+`rust/` (`librechord_core.so`: store/FTS5, Replay, tags, scanner, DSP/DSD, downloads), `:app` (`dev`/`prod`), `:extensionHook` (`extension-hook/`, C++23), `:tv`, `:wearos`, `native/`+`app/src/main/cpp/` (C++17 Oboe/DST/LoopMix), `backend/` (Go), `web/` (TS/React), `rechord-api/` (Node 20).
- **App (`app/src/main/java/com/music/bitchord/`):** `auth`, `data` (`PlaylistSnapshotWorker` pinned here), `download`, `extension` (API: `com/rechord/extension`), `playback` (`PlaybackService` pinned here), `ui` (`app`, `viewmodel`, `player`, `screens/{settings,detail,local,integrations}`, `components/{chrome,dialogs,local,backdrop,floatingtabbar}`), `wear`, `widget`.
- **Shared:** `sharedUi/.../ui/player/` (`layouts/{common,standard,poster,speaker,tapedeck,vinyl}`, `lyrics`, `controls`, `automix`, `panels`); `shared/.../data/lyrics/` (`providers`, `format`).
- **Pattern:** Immutable `StateFlow` + Compose M3 + Media3 `PlaybackService` (no Hilt/Koin, Room, or XML screens).

## Build & Verification Commands
Delegate Gradle/CI to `flash_lite` (`gradle-ci-scout`); Windows RAM/daemon guards live in [gradle-ci-scout.md](.agents/agents/gradle-ci-scout.md).
- Rust: `cargo test --manifest-path rust/Cargo.toml` · `cargo clippy --manifest-path rust/Cargo.toml --all-targets -- -D warnings`
- Shared: `./gradlew :rustCore:testDebugUnitTest :shared:jvmTest :sharedUi:jvmTest --console=plain --quiet`
- Tests: `./gradlew :app:testDevDebugUnitTest --tests "com.music.bitchord.<Test>" --console=plain --quiet` (`LocaleStringsTest` = 20 locales)
- Compile: `./gradlew :app:compileDevDebugKotlin --console=plain --quiet` (+ `:tv:compileDevDebugKotlin` for shared/`BuildConfig`)
- Emulator APK: `./gradlew :app:assembleDevDebug -PrechordEmulatorX86_64Only=true "-Pbitchord.bundleWear=false" --console=plain --quiet`

## Working Rules
- **Ask vs. Act:** Stay read-only until explicit `/plan` approval. Questions are not approval.
- **Evidence & Planning:** Always follow [problem-solving.md](.agents/rules/problem-solving.md). Pick Spec Kit (`/speckit-*`) or `superpowers` per feature—never double-plan.
- **Emulator 3-Way QA:** Follow [testing.md](.agents/rules/testing.md) (visible AVD, `-gpu host`, `Vulkan = off`, never restart healthy emulator, `-s <emulator-serial>`, `install -r` only, never `adb uninstall`). Note what wasn't tested on hardware.
- **Safety & Chat:** Fail closed; preserve user data and audio quality; no unrequested popups/copy. Use plain, non-technical English. Honor global `caveman` terseness in chat when active; keep release notes, social posts, PRs, and docs in normal plain English.
- **Gap Audit:** Run the 5-check audit in [tiered-subagent-workflow](.agents/skills/tiered-subagent-workflow/SKILL.md) before `/plan` (`Gap Audit: passed (5/5 checks)`).
- **Graphify (Optional):** When `graphify-local` is installed, keep `graphify-out/` synced (`graph_stats`/`graphify update .`) and query `affected`/`query_graph`/`import_cycles` before `/plan`; never commit `graphify-out/`. **Blind spot:** also search directly for `BitPerfectOutput.kt`, `UsbdacSessionHost.kt`, `PlayerConnection.kt`, `DirectSourceGate.kt`, `DsdDecoders.kt`, `SourceResolver.kt`, `StreamResolver.kt`, `TrackMatcher.kt`, `Downloader.kt`, `WebDavUploads.kt`, `ListeningStats.kt`, `Presence.kt`, `HomeScreen.kt`, `ListenTogetherScreen.kt`.
- **Naming & Attribution:** No AI author/co-author trailers. Never mention `BitChord`/`bitchord` in Git branches, commits, or PR titles.
- **Context Hygiene:** Suggest `/compact` after verified milestones, 2+ screenshots, or ~15 turns / ~150k tokens.

## Hard Guardrails
- **Giant Files:** Never read `NowPlayingScreen.kt`, `MainActivity.kt`, `SettingsSheet.kt`, `MainViewModel.kt`, `PlaybackService.kt`, or `DetailScreen.kt` in full.
- **Budgets (extract first):** `r8:8.13.23` · `BitChordApp` < 64 KB · `PlaybackService <= 1,950` · `SettingsSheet <= 830` · `MainActivity <= 680` · `DetailScreen <= 1,700` · `DEX <= 240` regs · `README <= 125` · 16 KB ELF alignment.
- **Code Safety:** No hardcoded URLs/secrets/infra hints. Read top imports (`L1–L50`) before adding symbols. Preserve user data, package IDs, signing keys, audio behavior, and `q`-only add-ons.
- **Merge Gate:** Stay on current branch; ask before switching/merging. Before every `main` release, run the Pre-Release Audit Gate and post the Release Social Media Post per [RECHORD-STANDARDS.md](docs/RECHORD-STANDARDS.md#5-delivery-verification--release-notes-standard). Never merge without `check.yml` `success` + local unit tests. Use `[skip ci]` for docs-only commits.

## Subagent & Review Policy
Follow [tiered-subagent-workflow](.agents/skills/tiered-subagent-workflow/SKILL.md). Emit a 1-line coding effort recommendation (`Low`/`Medium`/`High`) at every `/plan` gate; flag upfront if planning needs `High`.
- **Effort Cap:** Medium max for scouts/reviewers — never `Carbon`, bare `flash`/`pro`, `(High)`, or `(XHigh)`. Pins: `gradle-ci-scout` → `flash_lite`/`Gemini Hydrogen (Low)`; `search-scout` → `Gemini Helium (Low)`/`(Medium)`; `UI Layout Reviewer` → `Gemini Helium (Medium)`/`Gemini Neon (Medium)`.
- **Post-Coding Order:** (1) 1st-pass review loop until clean via [neon-review.md](.agents/workflows/neon-review.md) (other model `--effort medium`; DeepSeek: self-audit in [DEEPSEEK.md](DEEPSEEK.md)), (2) approval-gated 2nd-pass Neon (Gemini leads only), (3) single compile + tests via `gradle-ci-scout`, (4) emulator QA ([testing.md](.agents/rules/testing.md)).

## Documentation Map
Read the matching scoped rule before editing files in its glob.
- **Standards:** [README](README.md) · [NOTICE](NOTICE) · [RECHORD-STANDARDS](docs/RECHORD-STANDARDS.md) · [UPSTREAM-SYNC-POLICY](docs/UPSTREAM-SYNC-POLICY.md) · [CONTRIBUTING](CONTRIBUTING.md) · [MAINTAINERS](MAINTAINERS.md)
- **Design:** [PLAYBACK-ARCHITECTURE](docs/PLAYBACK-ARCHITECTURE.md) · [BITPERFECT-ROUTING](docs/BITPERFECT-ROUTING.md) · [EXTENSIONS](docs/EXTENSIONS.md) · [LYRICS_TRANSLATION](docs/LYRICS_TRANSLATION.md) · [audio-fidelity-ui-optimization](docs/features/audio-fidelity-ui-optimization.md)
- **Rules (`.agents/rules/`):** [architecture-state](.agents/rules/architecture-state.md) · [audio-playback](.agents/rules/audio-playback.md) · [data-network](.agents/rules/data-network.md) · [go-backend](.agents/rules/go-backend.md) · [native-jni](.agents/rules/native-jni.md) · [problem-solving](.agents/rules/problem-solving.md) · [testing](.agents/rules/testing.md) · [ui-compose](.agents/rules/ui-compose.md) · [web-ts](.agents/rules/web-ts.md)
- **Workflows & Agents:** [tiered-subagent-workflow](.agents/skills/tiered-subagent-workflow/SKILL.md) · [neon-review](.agents/workflows/neon-review.md) · [repo-health-check](.agents/workflows/repo-health-check.md) · [gradle-ci-scout](.agents/agents/gradle-ci-scout.md) · [search-scout](.agents/agents/search-scout.md)
- **Modules & Adapters:** [backend](backend/README.md) · [tv](tv/README.md) · [wearos](wearos/README.md) · [web](web/README.md) · [native third-party](native/third_party/README.md) · [GEMINI](GEMINI.md) · [CLAUDE](CLAUDE.md) · [DEEPSEEK](DEEPSEEK.md)
