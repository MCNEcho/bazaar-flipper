# Bazaar Flipper

ICM workspace for building and iterating on a deployable Minecraft 26.3 Fabric Bazaar Flipper mod for a Skyblock clone test server.

## Where things live

| Folder | What it holds |
|---|---|
| `stages/` | five-checkpoint build pipeline in execution order ([pipeline](CONTEXT.md)) |
| `mod/` | live deployable Fabric 26.3 Gradle codebase ([readme](mod/README.md)) |
| `runs/` | clone-server test run records, logs, and runtime files ([contract](runs/CONTEXT.md)) |
| `_shared/` | factory: toolchain and architecture rules that stay stable across stages |
| `_templates/` | blank starters copied to instantiate new work (`test-run/`) |
| `_tools/` | workspace scripts (`links.py` checks links/inputs; `index.py` builds `runs/_index.md`) |
| `.agents/agents/` | supervisor and sub-agent team ([supervisor](.agents/agents/supervisor.md)) |
| `Example Attempts/` | held raw reference zips (read-only; untouched until example analysis is requested) |

## Route by what just happened

| If | Go to | Then stop at |
|---|---|---|
| starting the build | [01_spec-and-scaffold](stages/01_spec-and-scaffold/CONTEXT.md) | owner reviews spec and compiling skeleton |
| a stage passed its check | next numbered stage in [CONTEXT.md](CONTEXT.md) | that stage's check |
| new server logs or runtime files arrived | [runs](runs/CONTEXT.md), then [05_log-triage-and-iterate](stages/05_log-triage-and-iterate/CONTEXT.md) | owner approves triage and patch |
| asked for status | scan `stages/*/output/`, `runs/_index.md`, and any `check.md` | report what exists on disk |
| verifying workspace integrity | run `python -I _tools/links.py` | zero broken links or inputs |

## GitHub workflow

All changes must be tracked and reviewed through GitHub before reaching `main`:

1. **Open an Issue first** (`gh issue create`) describing the change, bug fix, or feature.
2. **Work in a beta branch** — never commit directly to `main`. Branch from `beta` using `beta-<issue-number>-<short-slug>` (e.g. `beta-12-fix-claim-loop`).
3. **Open a Pull Request into `beta`** (`gh pr create --base beta`) linking the issue (`Refs #<id>` or `Closes #<id>`) with a brief summary and verification results.
4. **Release to `main` via PR** — once `beta` changes are tested and ready for a release, open a PR from `beta` into `main`, merge after approval, build the updated `.jar`, and publish a GitHub Release.

## Claude Code sub-agent workflow

Claude Code CLI (`claude`) reads this file directly and may be invoked alongside Antigravity under these rules:

1. **Invoke via terminal:** Call Claude as a sub-agent using `claude -p` in the terminal.
2. **Dedicated `origin/beta` worktree only:** Always run Claude in its own Git worktree created from `origin/beta` (e.g. `git worktree add ../bazaar-flipper-<slug> -b beta-<id>-<slug> origin/beta`), never in the main checkout. Do not use `claude --worktree`, because it branches from `main`.
3. **Builder & hotspot isolation:** Allow at most one builder per worktree, and only one agent may edit `BazaarAutomationEngine.kt` at a time.
4. **PR reviews first:** Claude starts with PR reviews only. Ask the owner before giving Claude any task that edits code.
5. **Local commits only:** Claude may create local commits in its worktree, but must never push.

## The one rule

Nothing moves to the next stage until the current checkpoint passes review.

*(Intentional layout note: `mod/` lives at the workspace root as a standard Gradle project rather than inside a stage `output/` folder so builds, IDEs, and `.jar` exports stay frictionless; stage `output/` folders hold each checkpoint's design/review artifacts.)*
