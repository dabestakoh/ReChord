---
name: codex-review
description: Read-only audit of uncommitted changes in the active worktree before committing, using Codex when available.
---
# Pre-Commit Diff Review

Follow `.agents/workflows/codex-review.md`, with these Claude Code differences:

1. Run builds and tests through the `gradle-ci-scout` agent.
2. Codex review: `codex review --uncommitted -c sandbox_mode="read-only"`. Run it in the background; it can take several minutes.
3. If `codex` is missing, fails or is rate-limited, run the workflow's self-audit checklist on `git diff` yourself and say that Codex did not review.
4. Treat Codex findings as claims: confirm each in the code before fixing it.
