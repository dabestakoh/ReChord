---
name: tiered-subagent-workflow
description: MANDATORY for every /plan, feature, bug fix, codebase exploration, UI layout review, and build/CI verification across all projects. Automatically applies the user's pre-authorized tiered subagent routing (flash_lite/Hydrogen Low runner, Helium Low/Medium scout, Helium/Neon Medium UI layout reviewer, lead planner & coder) without manual prompting.
---
# Tiered Subagent Workflow (Auto-Applied)

Pre-authorized 3-tier routing—apply automatically without asking the user to confirm tiers.

## Core Gates (Mandatory)
1. **Evidence First & Graphify Sync:** Check `graphify-local` `graph_stats` (`Built at commit` vs `HEAD`); run `graphify update .` when stale (never stage `graphify-out/`). Query `affected`/`import_cycles`/`query_graph` plus exact `file:line` reads before planning. Follow [problem-solving](../../rules/problem-solving.md); include its filled-in bug-fix or feature block.
2. **No Code Before Approval:** Stay read-only (no edits, branch switches, or modifying commands) until explicit `/plan` approval.
3. **Plain-English Chat:** Keep `implementation_plan.md` technical; write chat summaries in plain English (no Kotlin/Compose jargon).
4. **Pre-Presentation Gap Audit (5/5):** Before every `/plan`, silently audit and close gaps across:
   - (1) **Full-Pipeline Callers & Sibling Parity:** Producer → Cache/Schema → Writer → Consumer + sibling providers, endpoints, sorting/tiebreakers, cards, dialogs, badges, search, CI, `:shared`/`:tv`/`web/`.
   - (2) **Track, Mode, Runtime-State & International Edges:** Online, Downloaded (`file://`), Local, SMB, WebDAV, split `.cue`, `LOCAL_ONLY` vs. `ONLINE_AND_LOCAL`, unset/late fields (`duration = 0`, loading states), legacy/user-edited data, cross-script inputs.
   - (3) **Offline & Cache Hygiene:** Never cache offline/timeout errors; wire `trimMemory()` into `trimUiCaches()`; verify reconnect.
   - (4) **Persistence & Locales:** `AppSettings.exportPrefs()`, all 20 `strings.xml` catalogs (`LocaleStringsTest`), schema versions.
   - (5) **Safety & Budgets:** Escaping, `PlaybackService <= 1,950` lines, `SettingsSheet <= 830`, `MainActivity <= 680`, `DetailScreen <= 1,700`, `<= 240` DEX registers.
   Include `Gap Audit: passed (5/5 checks)` in every `/plan`.
5. **Effort & Badge:** Flag upfront if planning needs `High`; add a 1-line coding effort recommendation (`Low`/`Medium`/`High`) at every `/plan` gate, plus `Workflow: tiered-subagent-workflow [...]`.

## Tier Roles

| Tier | Role | Responsibilities | Guardrails |
| :--- | :--- | :--- | :--- |
| **`flash_lite` / `Gemini Hydrogen (Low)`** | `gradle-ci-scout` | Runs `./gradlew`, CI (`gh run watch`), `git status`, clean merges (`< 200` tok). | Hard pin: never `Carbon`, bare `flash`/`pro`, `(High)`, or `(XHigh)`. Follow [gradle-ci-scout](../../agents/gradle-ci-scout.md) (single command, Windows RAM/daemon guard, no polling). |
| **`Gemini Helium (Low)` / `Gemini Helium (Medium)`** | `search-scout` | Traces callers/state owners; returns exact `file:line` evidence (`< 250` tok). | `Low` for simple lookups/logs; `Medium` for multi-file traces. Follow [search-scout](../../agents/search-scout.md); read-only. |
| **`Gemini Helium (Medium)` / `Gemini Neon (Medium)`** | `ui-layout-reviewer` | Whole-screen top-to-bottom visual review across Portrait, Landscape, DAP, Car, Tablet (`< 250` tok). | `Helium (Medium)` for 1–2 screen smoke; `Neon (Medium)` for complex/multi-form-factor audits. Follow [ui-compose](../../rules/ui-compose.md); read-only. |
| **`inherit`** | Lead Agent | Plans, codes surgical edits, runs `android preview render`, diagnoses failures. | Never read giant files in full; no code before approval. |
| **`neon-review`** | Pre-commit diff reviewer | 1st pass: other model (`--effort medium`); DeepSeek: self-audit per [DEEPSEEK.md](../../../DEEPSEEK.md); 2nd pass: Neon (approval-gated). | Medium effort max; follow [neon-review](../../workflows/neon-review.md) until 1st pass is satisfied. |

**DeepSeek:** Follow [DEEPSEEK.md](../../../DEEPSEEK.md) for harness tool mapping, Medium-capped native subagents, and mandatory structured self-audit.

## Execution Flow
1. **Investigate:** Sync `graphify-out/`, trace callers via `affected`/`import_cycles` + `Helium` scout + `agy-fast` (`rg` + ranged reads fallback).
2. **Plan:** Run 5/5 Gap Audit, write `implementation_plan.md`, run UI reviewer on UI tasks, present plain-English summary + effort recommendation.
3. **Implement (Contract-First):** Read top imports (`L1–L50`) of every target file first. Edit in order: **(1)** `:shared` models/settings + `:sharedUi` contracts (`PlayerHost`, `PlayerState`), **(2)** `:app`/`:tv` wiring + callers, **(3)** all 20 `strings.xml` catalogs + unit tests. Do NOT run full Gradle builds before reviews.
4. **Reviews First:** Follow [neon-review](../../workflows/neon-review.md) (1st pass loop until satisfied; optional approval-gated 2nd-pass Neon when Gemini leads; DeepSeek runs self-audit and skips 2nd pass).
5. **Compile & Unit Tests (Once, After Reviews):** Run targeted tests, `:tv:compileDevDebugKotlin` (when shared/`BuildConfig` changed), and fast x86_64 emulator APK via `gradle-ci-scout` (`--console=plain --quiet`). Run `android preview render` for UI edits when useful.
6. **Visible Emulator 3-Way Verification:** Follow [testing.md](../../rules/testing.md) (`adb devices`, `-s <emulator-serial>`, `install -r`, settled PNGs + whole-screen UI review + clean `logcat`/`dex2oat`).

> Part of the ReChord docs: see the [Documentation Map](../../../AGENTS.md#documentation-map).
