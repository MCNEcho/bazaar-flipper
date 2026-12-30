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

## The one rule

Nothing moves to the next stage until the current checkpoint passes review.

*(Intentional layout note: `mod/` lives at the workspace root as a standard Gradle project rather than inside a stage `output/` folder so builds, IDEs, and `.jar` exports stay frictionless; stage `output/` folders hold each checkpoint's design/review artifacts.)*
