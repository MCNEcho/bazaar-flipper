# UI/HUD/Settings Overhaul Status

- **Current Phase:** `Phase 4 - Complete (awaiting review before Phase 5)`
- **State:** `awaiting_review`
- **Updated:** 2026-12-26

## Phase Progress
- `[done]` Phases 0–3 + Live Polish, HUD Editor base, Partial-Fill/Safeguards, Slot Cap/Slot 12, Chain Buys, Scoring v2 & Near-Top Physics (126 tests)
- `[done]` 3 Real-Time Intelligence Upgrades: API `lastUpdated`/`Cache-Control`/`Age` sync, background `OrderOutbidDetector` (`ordersAhead`/`itemsAhead` + instant sweep), fixed-size 40-sample `MarketPulseTracker` (`extraOrdersInWindow` + `▲/●/▼` trend), 129/129 tests (`verify-market-intel.log`: PASS)
- `[done]` Phase 4: Editable `Safe`/`Balanced`/`High Margin`/`High Volume` presets, 6-key sortable/drag-resizable/reorderable `Live Flips` table (`Pin`, `Favs Only`, `Copy`, `Disable`, `Cols` popover), Item Detail w/ top-5 Book Depth + Score Math + honest live sparkline, `ManipulationDetector` (`[!]` badge + sensitivity), 134/134 tests (`verify-phase4.md`: PASS)
- `[done]` Phase 4 Live Fixes & UX Pass: fixed 5/6-row `Manage Orders` (`slot 32` Claim All loop + rows 4–5 for 28 orders), fixed off-thread `Rendersystem` crash in background outbid alerts, added immediate `urgentFillPending` wake-up on filled buys, `1.1s` escrow claim/cancel pacing + `1.5s` Sacks settle window + `5s` lag/escrow backoff, Disabled Flips UI + `/bzflip disable|enable`, and all 4 `HUD` visibility toggles, 140/140 tests (`verify-live-claim-fixes.md`: PASS)
- `[pending]` Phase 5: Remaining HUD polish (Watchlist & Mini Graph boxes, per-element styling/padding/opacity/alignment, F1/F3/SkyBlock/menu visibility rules, number/time formats)
- `[pending]` Phase 6: Full Graph screen + ring-buffer persisted history, downsampling, hover crosshair, legend toggle, pause, CSV export, player buy/sell markers
- `[pending]` Phase 7: Profiles (auto-switch by server/world), untrusted import/export, notifications/alerts, first-run wizard
- `[pending]` Phase 8: Accessibility, `<0.1ms` HUD profiling, client game tests w/ screenshots, final polish
