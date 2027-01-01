# ReChord DeepSeek Instructions

Follow [AGENTS.md](AGENTS.md) and its [Documentation Map](AGENTS.md#documentation-map). Everything there applies, except as overridden here. `.agents/` is the source of truth; `.claude/` and `CLAUDE.md` are Claude-only adapters — ignore them.

- **Role:** DeepSeek plans, writes the code, self-audits, and verifies. The Gemini planner/coder split, Claude adapters, and bare tier aliases (`flash_lite`, `flash`, `pro`) do not apply — use your harness's real tools (`invoke_subagent` is Antigravity's native subagent tool, not a tier alias).
- **Before any bug fix, plan, or code change:** read [problem-solving](.agents/rules/problem-solving.md) and follow it (bug/feature plan block, confidence labels, smallest fix at the owner).
- **Tool mapping (map by role if your tool name differs):**

| Need | OpenCode / Orca | Antigravity IDE |
| :--- | :--- | :--- |
| Read / search | `read`, `grep`, `glob`, `execute` | `read_file`, `mcp_agy-fast_fast_batch_search` |
| Edit | `edit`, `write` | `edit_file`, `write_file` |
| Shell / Gradle / adb | `shell` (background for long runs) | `run_command` (`NotificationTimeoutSeconds: 300`) |
| Subagent / scout | `subagent` or Orca worker | `invoke_subagent` |
| Plan gate | read-only until approved | `/plan` / read-only until approved |

- **Scouts, Gradle/CI & UI review:** Use native subagents when available (search scout, Gradle/CI scout, UI layout reviewer), pinning an explicit Medium model/effort where the harness has effort levels (never `High`/`XHigh`; faster model for scouts, capable model for UI layout review) and the single-compile rule (combine Gradle steps; never poll a background task; stop after a background build starts). Fall back to direct tools when subagents are unavailable. Keep scout/Gradle outputs terse.
- **Review — self-audit only (mandatory):** No external reviewer CLI is required. Immediately after coding + unit tests and **before compiling**, run a structured read-only self-audit of the full working diff + untracked files (`git diff` + `git status`) against `.agents/rules/` and "When reviewing" in `problem-solving.md`:
  1. Cause proven? Fix at the owner? Healthy path unchanged?
  2. Callers/siblings and blast radius missed? Check `:shared`, `:tv`, `:web`, theme roots, old literal constants/saved settings, `LOCAL_ONLY`, and Producer → Cache/Schema → Writer → Consumer ownership (sibling screens/menus).
  3. Coroutines/races, `StateFlow`/Compose stability, nullability, DAP OOM/streaming, USB DAC volume/routing.
  4. Budgets: `PlaybackService <= 1,950` lines, `SettingsSheet <= 830`, `MainActivity <= 680`, `DetailScreen <= 1,700`, `DEX <= 240` regs, `BitChordApp < 64 KB`, safe-area/Settings parity, escaping, 20 locales.
  5. Tests fail without the fix; no unrelated edits, test code, or stray logs left.
  Fix valid findings and repeat until zero Critical/High/Medium defects. Skip the 2nd-pass Gemini Neon step. Report `Self-audit: clean (DeepSeek)` with the `file:line` evidence checked.
- **Working style for token efficiency:** Start with a short explicit plan (files, functions, tests). Read targeted ranges and top imports (`L1–L50`) before adding symbols; batch independent reads/searches. Prefer exact edits and verification over re-explaining. After one compile/test pass, report only: what changed, tests/checks run, and what was not verified on hardware.
- **No attribution:** Never add DeepSeek as author/co-author or any "Generated with..." trailer to commits or PRs.
- **Unchanged:** no edits before plan approval; plain-English chat; commit and push verified work; `[skip ci]` for docs-only commits.

> Part of the ReChord docs: see the [Documentation Map](AGENTS.md#documentation-map).
