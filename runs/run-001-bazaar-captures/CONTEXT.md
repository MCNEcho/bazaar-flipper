---
title: "run-001-bazaar-captures - initial clone-server Bazaar screen dumps"
description: "309 captured Bazaar container screen JSONs across 3 sessions (Direct & Advanced Mode)"
status: captured
mod_version: "0.1.0-alpha.1"
mc_version: "26.3"
---

# run-001-bazaar-captures - clone-server test run

## Build tested
- Jar: `bazaar-flipper-0.1.0-alpha.1.jar`
- Stage / commit: `02_market-and-engine (Step 2c)`

## Attached artifacts
- `session-20261225-055051/` — 162 JSON captures (primarily Direct Mode + categories, enchantments, shards, orders, settings)
- `session-20261225-055615/` — 80 JSON captures (Advanced Mode + oddities, item detail, graphs, sell/buy prompts)
- `session-20261225-055812/` — 67 JSON captures (Advanced Mode + full buy order & sell offer creation/confirmation/order-options flows)

## What was tested
- Mod loaded cleanly on Minecraft `26.3` Fabric and captured 309 Bazaar screens across 188 distinct titles and 1,219 product-tile items (6.00 MiB total).

## Observed behavior
- Expected: Session capture saves settled Bazaar screens and in-place updates with ordered filenames and duplicate skipping.
- Actual: Captured 309 screens cleanly covering 16 Bazaar screen types, Direct Mode, Advanced Mode, and full order placement flows.

## Triage status
Used as Step 2d test fixtures in `mod/src/test/resources/fixtures/bazaar-captures/` for `GuiBazaarMarketSource`. Update `status:` to `triaged` / `resolved` and run `python -I _tools/index.py runs`.
