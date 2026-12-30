---
title: "run-002-live-test - 0.1.0-beta.1 live clone-server integration test"
description: "First full live test of 0.1.0-beta.1 (Coflnet/Hypixel APIs, HUD, nav modes, purse guard, automation)"
status: awaiting-test
mod_version: "0.1.0-beta.1"
mc_version: "26.3"
---

# run-002-live-test - clone-server test run

## Build tested
- Jar: `bazaar-flipper-0.1.0-beta.1.jar`
- Stage / commit: `04_integration-and-build`

## Attached artifacts
Drop the captured files from your `.minecraft/` folder here after testing:
- Client log: *(drop `.minecraft/logs/latest.log`)*
- Mod debug log: *(drop `.minecraft/config/bazaar_flipper/debug.log`)*
- Mod config: *(drop `.minecraft/config/bazaar_flipper/config.json`)*
- Optional screen captures / screenshots: *(any new captures from `.minecraft/config/bazaar_flipper/captures/`)*

## What was tested
- Mod startup & HUD rendering (`H` toggle, `K` emergency stop)
- `/bzflip status`, `/bzflip top`, `/bzflip source`, `/bzflip nav`
- Live Scoreboard `Purse:` reading & Direct Mode -> Advanced Mode auto-switch
- Controlled single orders (`/bzflip order buy`, `/bzflip order sell`, `/bzflip order manage`) and `/bzflip auto start|stop`

## Observed behavior
- Expected: Mod loads cleanly on MC `26.3`, populates market flips, reads live purse, switches Direct->Advanced Mode if needed, and executes paced/failsafe-guarded orders cleanly.
- Actual: *(fill in after testing on the clone server)*

## Triage status
After dropping logs/runtime files here, change frontmatter `status:` to `captured`, run `python -I _tools/index.py runs`, and proceed to Stage 05 (`05_log-triage-and-iterate`).
