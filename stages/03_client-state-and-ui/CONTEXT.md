# 03_client-state-and-ui - build HUD, commands, state parser, logger

One job: implement the Fabric client layer — commands, HUD overlay, Bazaar screen/inventory state inspection, and structured runtime telemetry — in `mod/`.

## Inputs
- Working (this run): `../01_spec-and-scaffold/output/spec.md`
- Working (this run): `../02_market-and-engine/output/engine-design.md`
- Working (this run): `../../mod/README.md`
- Reference (every run): `../../_shared/toolchain.md`
- Reference (every run): `../../_shared/architecture.md`

Do NOT load: `Example Attempts/` zips, `runs/`, or Stage 04+ contracts.

## Process
1. If `spec.md` or `engine-design.md` is missing or empty, stop and report which is missing.
2. Implement `telemetry/` structured runtime logging (timestamped events for polls, parses, screen titles/slots, and errors) so clone-server logs returned in `runs/` pinpoint mismatches fast.
3. Implement `client/` commands (toggle HUD, reload config, refresh market, dump current screen/slot debug info) and screen/inventory state parser using configurable GUI title/lore matchers.
4. Implement `ui/` lightweight HUD overlay reading the latest immutable ranked snapshot off the render thread.
5. Document every command, keybind, HUD element, screen matcher, and log file location in `output/client-flow.md`, then verify `gradlew.bat build` compiles cleanly.

## Outputs
- `client-flow.md` -> `output/` (commands, keybinds, HUD layout, screen-parsing assumptions, and log locations)
- `telemetry/`, `client/`, and `ui/` packages -> `../../mod/`

## Check
The owner reviews `output/client-flow.md` to confirm commands, HUD behavior, and screen-parsing assumptions before wiring the release build in Stage 04.
