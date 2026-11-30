---
description: Run git diff in the active worktree and invoke Codex in read-only mode to audit uncommitted changes before committing
---
# Codex Adversarial Diff Review Workflow (Worktree-Safe)

Run `/codex-review` in any active Antigravity Desktop App Git worktree before committing:

1. **Inspect active worktree & diff scope** (never assume `main` or `develop`):
   ```powershell
   git branch --show-current; git status --short; git diff --stat
   ```
2. **Verify targeted checks passed** (via `gradle-ci-scout`):
   - `:app:compileDevDebugKotlin --console=plain --quiet`
   - Targeted `:app:testDevDebugUnitTest --tests "<AffectedTest>" --console=plain --quiet`
   - `:tv:compileDevDebugKotlin --console=plain --quiet` (if shared code or `BuildConfig` changed)
   - `LocaleStringsTest` (if `strings.xml` keys changed)
3. **Run Read-Only Audit (Codex Primary → Gemini Self-Audit Fallback):**
   - **If `codex` CLI is available:** Invoke the `codex` plugin (`review` in **read-only** mode) on the active worktree's `git diff` + active `implementation_plan.md` summary.
   - **If `codex` CLI is missing (Cloud Sandbox):** Do not fail. Run `git diff` and execute this strict self-audit checklist directly:
     - Coroutine cancellation, dispatcher hygiene & race conditions
     - `StateFlow` immutability & Compose recomposition stability
     - Nullability & edge-case handling
     - USB DAC bit-perfect & 50%-capped software volume constraints
     - `MainActivity.BitChordApp` 64 KB limit, safe-area insets (`ModalBottomSheet`/`Dialog`/`Popup`), and `reduceAnimation`/`reduceDynamicBlur`/Light-Dark theme parity.
4. **Fix confirmed edge cases** and re-run affected targeted tests via `gradle-ci-scout` before committing.
