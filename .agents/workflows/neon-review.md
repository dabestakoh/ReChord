---
description: Run git diff in the active worktree and have the other model (Gemini Neon, or Claude Sonnet when Gemini leads) audit the changes in read-only mode before committing
---
# Neon Diff Review Workflow (Worktree-Safe)

Small diff: review before committing. Large diff/sync: split and review by area before first push, fix valid findings, then push once. Primary reviewer always uses `--effort medium`.

1. **Inspect worktree & diff** (never assume `main`/`develop`):
   ```powershell
   git branch --show-current; git status --short; git diff --stat
   ```
2. **Verify checks passed** (`gradle-ci-scout`): `:app:compileDevDebugKotlin`, targeted `:app:testDevDebugUnitTest`, `:tv:compileDevDebugKotlin` (if shared/`BuildConfig` changed), `LocaleStringsTest` (if `strings.xml` changed).
3. **Run cross-model read-only audit (`--effort medium`):** Never review with the model that wrote the code:
   - **Claude leads:** `agy --model gemini-4-neon-medium --effort medium --mode plan -p "<prompt>"`
   - **Gemini leads:** `claude --model claude-sonnet-5-5 --permission-mode plan --effort medium -p "<prompt>"` (Windows fallback: `& "$env:USERPROFILE\.local\bin\claude.exe"`; never `agy` Sonnet; never `--dangerously-skip-permissions`).
   - Large diffs: split via `.agents/scripts/review-diff.sh [base] [out-dir]` (`build/review-diff/<area>.diff`) and review one area per call.
   - Headless `agy`: tell it to use ONLY `read_file`, pass `--add-dir <dir>` for external paths, keep prompts < 30 KB (`permissions.allow` needs `read_file` + `mcp`).
   - Require **real bugs only** (`file:line`, failure scenario, severity) + **Blast-Radius & Architecture Check** outside the diff: theme roots/callers, old literal constants, sibling screens/menus, and Producer → Cache/Schema → Writer → Consumer ownership.
4. **CLI Fallback Self-Audit:** If CLI is missing/fails/rate-limits, self-audit `git diff` against `.agents/rules/` (coroutines/races, DAP OOM/streaming, `StateFlow`/Compose stability, nullability, USB DAC volume/routing, 64 KB `BitChordApp` + 240 DEX regs + safe-area/Settings parity, Blast-Radius/Architecture) and state the other model did not review.
5. **Fix & Re-Test:** Confirm findings in code, fix, re-run affected tests via `gradle-ci-scout`.
6. **Optional 2nd-Pass Neon Review (Approval-Gated):** Emit a 1-line recommendation and **wait for user approval**:
   - **Primary review is enough:** trivial/docs/copy/simple UI or 0–1 minor findings.
   - **Recommend Neon `low`** (`--model gemini-4-neon-low --effort low`): multi-file features, scoped fixes, or review fixes touching multiple callers.
   - **Recommend Neon `medium`** (`--model gemini-4-neon-medium --effort medium`): C++/USB/audio, concurrency/state machines, or stateful review fixes.

> Part of the ReChord docs: see the [Documentation Map](../../AGENTS.md#documentation-map).
