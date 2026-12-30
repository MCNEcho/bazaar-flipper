# Stage 02 Status - 02_market-and-engine

- **Stage:** `02_market-and-engine`
- **State:** `approved` (Items 1-3 verified PASS; non-empty Top 20; 30/30 tests green)
- **Updated:** 2026-12-24

## Locked Stage 02 Decisions
- **Tax tiers:** `NONE` = `1.25%` (default), `TIER_1` = `1.125%`, `TIER_2` = `1.000%`.
- **Unknown volume:** `preferKnownVolume = true`; `UNKNOWN_VOLUME` status excludes unknown-volume from main list into "Needs Volume"; hourly volume = `min(buyVol/hr, sellVol/hr)`.
- **Thresholds:** `minMarginCoins = 100.0`, `minMarginPercent = 2.0`, `minHourlyVolume = 100.0`, `maxSpreadRatio = 10.0`, `maxOrderBudgetCoins = 10_000_000.0`, `estimatedFillShare = 0.05`, `minEstimatedProfitPerHour = 50_000.0`.

## Tasks (Stage 02 Complete)
1. `[done]` Steps 2a-2d: capture session, 309 fixtures, `GuiBazaarMarketSource`, 27 tests (`verify-02d.md`: PASS)
2. `[done]` Builder (`pro`): items 1-3 + regenerated `filter-report.md` (`30/30` tests, 20 known-vol Top 20, 676 Needs Volume)
3. `[done]` Verifier (`flash`): verified items 1-3, 30/30 tests, `.jar`, `links.py` -> `output/verify-02-final.md` (PASS)

## Blockers
- None (approved; proceeded to Stage 03)
