pass

# Audit of `flipperx-analysis.md`

Spot-checked read-only against `mod/` and `Example Attempts/flipperx-assist-main (1).zip` on 2026-12-25.

| # | Criterion | Verdict | Evidence |
|---|---|---|---|
| 1 | Exact `mod/` code citations | **PASS** | Confirmed in `mod/`: `FlipScorer.kt:L245,248` (`netProfitPerUnit * it * config.estimatedFillShare`, `score = netProfitPerUnit * sqrt(effectiveHourlyVolume)`); `ModConfig.kt:L34,35,44,48,49,56,59` (`minMarginPercent=2.0`, `minHourlyVolume=100.0`, `marketSourceMode=COFLNET`, `coflnetPollIntervalSec=60`, `coflnetBatchSize=10`, `maxActiveOrders=5`, `minOrderAgeBeforeCancelSec=300L`); `BazaarOrderTracker.kt:L108-119` (`if (ageMs < minAgeMs) return null` gating `CancelDecision.OUTBID`); `BazaarAutomationEngine.kt:L861,871` (`AUTO_FLIP` cycles `MANAGE_ORDERS` <-> `BUY_ORDER` with no follow-up `SELL_OFFER` chain); `CoflnetBazaarSource.kt:L131-184` (`pollBatch()` batched at `coflnetBatchSize=10` every `coflnetPollIntervalSec=60s`). *(Minor note: exact line numbers shifted slightly after Phase 1/signcap edits; symbols & values match 100%.)* |
| 2 | `flipperx-assist-main (1).zip` read-only citations | **PASS** | Verified inside zip: `Summary.java:L8,55-56` (`Summary(..., Double perHour, ...)` and `sell_off`), `AssistState.java:L195-199` (`profitPerHour`, `runTime`, `record Limit(double used, double cap, double left, Double hoursLeft)`), `AssistClient.java:L777,1909` (`"supersign"` and `finish(...)`), `SettingsScreen.java:L655,710` (`"Go to item after cancel"`, `case "supersign" -> "Fill and close"`), `GotoButton.java`. |
| 3 | Untouched integrity & link check | **PASS** | `Example Attempts/` contains strictly the 3 original `.zip` files (`0` extracted folders); `mod/` and `flipperx-analysis.md` untouched. `python -I _tools/links.py` exited `0` (`57 files, 54 links and inputs checked, 0 broken`). |
