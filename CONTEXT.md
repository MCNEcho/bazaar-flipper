# Bazaar Flipper - workspace pipeline and runs

Recipe: a five-stage **Pipeline** (`stages/`) building the live Fabric 26.3 mod (`mod/`), paired with a **Record library** (`runs/`) for clone-server test logs and runtime files.

The flow in one line: lock spec and scaffold -> build market and flip engine -> build client state and UI -> wire and package `.jar` -> triage server logs and iterate.

| Stage | Job |
|---|---|
| [01_spec-and-scaffold](stages/01_spec-and-scaffold/CONTEXT.md) | Lock mod spec, exact 26.3 versions, and compiling Fabric skeleton |
| [02_market-and-engine](stages/02_market-and-engine/CONTEXT.md) | Build Bazaar data fetcher and flip-scoring engine |
| [03_client-state-and-ui](stages/03_client-state-and-ui/CONTEXT.md) | Build client HUD, commands, screen state parser, and debug logger |
| [04_integration-and-build](stages/04_integration-and-build/CONTEXT.md) | Wire end-to-end flow and package deployable `.jar` |
| [05_log-triage-and-iterate](stages/05_log-triage-and-iterate/CONTEXT.md) | Diagnose clone-server logs/runtime files and patch issues |

Each stage's own `CONTEXT.md` holds its exact inputs, process, outputs, and human check.

- **Factory (stable across runs):** [_shared/toolchain.md](_shared/toolchain.md), [_shared/architecture.md](_shared/architecture.md)
- **Product (live build + per-stage review artifacts):** `mod/`, `stages/*/output/`, and [runs/_index.md](runs/_index.md)
- **Held raw sources:** `Example Attempts/` (untouched until the owner triggers example-project analysis)

Status lives on disk: a stage is complete when its `output/` holds its named deliverable and any `check.md` says `pass` (or the owner approves it). Server test runs carry `status:` in `runs/<run-id>/CONTEXT.md` (`captured -> triaged -> resolved`).
