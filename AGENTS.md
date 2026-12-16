# ReChord Agent Instructions

Standards: [RECHORD-STANDARDS.md](docs/RECHORD-STANDARDS.md) · Upstream syncs: [UPSTREAM-SYNC-POLICY.md](docs/UPSTREAM-SYNC-POLICY.md).

## Architecture Map
- **Modules:** `:shared` (KMP domain/Ktor), `:sharedUi` (CMP UI), `:app` (Phone/Tablet/DAP/Car, `dev`/`prod`), `:tv`, `:wearos`, `:desktopUi` + `:desktopApp` (desktop CMP app, Java 21 — see `DESKTOP.md`), `native/` + `app/src/main/cpp/` (C++17 USB/FFmpeg/DSP/Oboe), `backend/` (Go), `web/` (TS/React), `rechord-api/` (Node 20).
- **App (`app/src/main/java/com/music/bitchord/`):** `auth`, `data`, `download`, `playback`, `ui`, `wear`, `widget`.
- **Pattern:** Immutable `StateFlow` holders/repos + Jetpack Compose (M3) + Media3 `PlaybackService` (no Hilt/Koin, Room, or XML screens).

## Token-Safe Build & Verification Commands
Delegate Gradle/CI to `flash_lite` (`gradle-ci-scout`) with `--console=plain --quiet` (`--offline` when cached; combine tasks; Windows PowerShell: `--build-cache --max-workers=2 "-Dorg.gradle.jvmargs=-Xmx4096m" "-Dkotlin.daemon.jvm.options=-Xmx4096m"`, quote dotted `-P` flags like `"-Pbitchord.bundleWear=false"`):
- Shared JVM: `./gradlew :shared:jvmTest :sharedUi:jvmTest --console=plain --quiet`
- Unit test: `./gradlew :app:testDevDebugUnitTest --tests "com.music.bitchord.<ClassOrTest>" --console=plain --quiet`
- Locales (all 20 catalogs): `./gradlew :app:testDevDebugUnitTest --tests "com.music.bitchord.LocaleStringsTest" --console=plain --quiet`
- Compile: `./gradlew :app:compileDevDebugKotlin --console=plain --quiet` (+ `:tv:compileDevDebugKotlin` when shared/`BuildConfig` affects TV)

## Working Rules
- **Ask vs. Act:** Questions are not approval. Stay read-only until the user explicitly approves `/plan` or says to proceed.
- **Evidence First:** Verify logs, code, or device output before naming a cause; compare regressions against the last working version.
- **Visible Emulator Rule (Hard):** Test full user-facing features live on `rechord_api36` (online + offline) in a **visible window** (never `-no-window` unless explicitly asked); state what was not tested on physical hardware.
- **Safety & Plain Chat:** Fail closed or recover safely; never lose user data or quality. Add no unrequested popups/copy. Keep chat in plain, non-technical English. Follow the Release Notes Standard in [RECHORD-STANDARDS.md](docs/RECHORD-STANDARDS.md).
- **Gap Audit:** Before every `/plan`, run the 5-check Gap Audit in [tiered-subagent-workflow](.agents/skills/tiered-subagent-workflow/SKILL.md) and include `Gap Audit: passed (5/5 checks)`.
- **Graphify Index:** Keep `graphify-out/` synced to `HEAD` (check `graph_stats`; run `graphify update .` when behind `HEAD`, after pulls/merges, or after commits) and query `graphify-local` (`affected`, `query_graph`, `import_cycles`) before every `/plan` and Gap Audit so no cross-module callers are missed. Never stage/commit `graphify-out/`.
- **No Attribution & Clean Naming:** Never add AI author/co-author trailers to commits or PRs. Never mention `BitChord`/`bitchord` (any case) in Git branches, commits, or PR titles—credits stay in `README.md`, `NOTICE`, and `docs/UPSTREAM-SYNC-POLICY.md`.
- **Context Hygiene:** Recommend `/compact` after verified milestones, 2+ UI screenshots, or ~15 turns / ~150k tokens.

## Hard Guardrails
- **Giant Files:** Never read `NowPlayingScreen.kt`, `MainActivity.kt`, or `SettingsSheet.kt` in full; use outlines or targeted ranges.
- **Budgets:** Keep `com.android.tools:r8:8.13.23`, `MainActivity.BitChordApp` < 64 KB JVM limit, `PlaybackService.kt <= 2,550` lines (`PlaybackArchitectureTest`), and `<= 240` DEX registers (`DexRegisterBudgetTest`—verify `MainActivity`/`NowPlayingScreen` with `:app:assembleDevDebug`, `DexRegisterBudgetTest`, and `:app:assembleDevRelease -PbitchordArm64Only=true -Pbitchord.bundleWear=false`).
- **Code Safety:** No hardcoded base URLs, secrets, or private hosting/infrastructure hints. Fix root causes structurally (Search-Before-Write, single source of truth, single write owner). Preserve user data, package IDs, signing keys, audio behavior, and `q`-only add-ons.
- **Branches & CI Merge Gate:** Work in `git branch --show-current`; ask before creating/switching branches; merge/release only when authorized. Never merge into `develop`/`main` without `gh run list --workflow=check.yml` `success` AND local `:app:testDevDebugUnitTest` for non-UI/shared/source changes. Commit & push verified work; Preview APKs upload unzipped (`archive: false`); use `[skip ci]` for docs-only commits.

## Subagent & Review Policy
Follow [tiered-subagent-workflow](.agents/skills/tiered-subagent-workflow/SKILL.md) (**Lead plans/codes/runs → other model reviews**):
- **Effort Guidance:** Flag upfront if planning needs `High`; emit a 1-line coding effort recommendation (`Low`/`Medium`/`High`) at every `/plan` gate.
- **Pre-Commit Review (`/neon-review`):** Before committing (by area before first push on large diffs), run [neon-review](.agents/workflows/neon-review.md) with the **other** model at `--effort medium` (`agy --model gemini-4-neon-medium --effort medium --mode plan` or local `claude --model claude-sonnet-5-5 --permission-mode plan --effort medium`, never `agy` Sonnet, never `--dangerously-skip-permissions`; self-audit if CLI fails), then emit the approval-gated 2nd-pass recommendation.
- **Builds & UI Audits:** Run Gradle/CI via `flash_lite`. For UI edits, run `android preview render` (fallback: `:app:compileDevDebugKotlin`) + `pro` UI Layout Reviewer.

## Documentation Map
Read the matching scoped rule before editing files in its glob.
- **Standards:** [README](README.md) · [NOTICE](NOTICE) · [RECHORD-STANDARDS](docs/RECHORD-STANDARDS.md) · [UPSTREAM-SYNC-POLICY](docs/UPSTREAM-SYNC-POLICY.md) · [CONTRIBUTING](CONTRIBUTING.md) · [MAINTAINERS](MAINTAINERS.md)
- **Design:** [PLAYBACK-ARCHITECTURE](docs/PLAYBACK-ARCHITECTURE.md) · [BITPERFECT-ROUTING](docs/BITPERFECT-ROUTING.md) · [LYRICS_TRANSLATION](docs/LYRICS_TRANSLATION.md) · [audio-fidelity-ui-optimization](docs/features/audio-fidelity-ui-optimization.md)
- **Rules (`.agents/rules/`):** [architecture-state](.agents/rules/architecture-state.md) · [audio-playback](.agents/rules/audio-playback.md) · [data-network](.agents/rules/data-network.md) · [go-backend](.agents/rules/go-backend.md) · [native-jni](.agents/rules/native-jni.md) · [testing](.agents/rules/testing.md) · [ui-compose](.agents/rules/ui-compose.md) · [web-ts](.agents/rules/web-ts.md)
- **Workflows & Agents:** [tiered-subagent-workflow](.agents/skills/tiered-subagent-workflow/SKILL.md) · [neon-review](.agents/workflows/neon-review.md) · [repo-health-check](.agents/workflows/repo-health-check.md) · [review-diff.sh](.agents/scripts/review-diff.sh) · [gradle-ci-scout](.agents/agents/gradle-ci-scout.md) · [search-scout](.agents/agents/search-scout.md)
- **Modules & Adapters:** [backend](backend/README.md) · [tv](tv/README.md) · [wearos](wearos/README.md) · [native third-party](native/third_party/README.md) · [GEMINI.md](GEMINI.md) · [CLAUDE.md](CLAUDE.md) (edit rules in `.agents/`, not `.claude/`).
