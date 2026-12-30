# 04_integration-and-build - wire mod and package deployable jar

One job: connect all mod subsystems end-to-end, package the deployable Minecraft 26.3 `.jar`, and write deployment instructions for the clone-server test run.

## Inputs
- Working (this run): `../01_spec-and-scaffold/output/spec.md`
- Working (this run): `../02_market-and-engine/output/engine-design.md`
- Working (this run): `../03_client-state-and-ui/output/client-flow.md`
- Working (this run): `../../mod/README.md`
- Reference (every run): `../../_shared/toolchain.md`
- Reference (every run): `../../_shared/architecture.md`

Do NOT load: `Example Attempts/` zips or old resolved records in `runs/`.

## Process
1. If any upstream stage output (`spec.md`, `engine-design.md`, `client-flow.md`) is missing or empty, stop and say which.
2. Wire `config/`, `market/`, `engine/`, `client/`, `ui/`, and `telemetry/` together in the Fabric client initializer and verify clean startup/shutdown lifecycle handling.
3. Build the deployable `.jar` in `mod/` (`gradlew.bat clean build`) and verify `fabric.mod.json`, entrypoints, and compiled classes inside the output `.jar`.
4. Write `output/release-notes.md` with the exact `.jar` path, required client mods/JDK version, install steps, and which log/runtime files to capture into `runs/` after testing on the clone server.

## Outputs
- `release-notes.md` -> `output/` (exact `.jar` artifact path, client install checklist, and log-capture checklist)
- Deployable `.jar` -> `../../mod/build/libs/`

## Check
The owner inspects `output/release-notes.md`, deploys the `.jar` to their Minecraft `26.3` client on the clone server, and drops the resulting logs/runtime files into a new `runs/run-NNN-<slug>/` record.
