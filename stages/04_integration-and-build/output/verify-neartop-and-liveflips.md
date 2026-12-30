pass

## Verdict: PASS

Near-top-of-book scoring physics and the `Live Flips` sidebar tab passed independently on JDK 25 after Builder's Retry 1 fix in `PurseOptimizer.kt:60-86`: `.\gradlew.bat clean test build --info` exited `0` (`BUILD SUCCESSFUL in 29s`), **126/126** JUnit 5 tests passed, and `mod/build/libs/bazaar-flipper-0.1.0-beta.1.jar` assembled cleanly.

## Criterion Verdicts

| Check | Verdict | Evidence |
|---|---|---|
| 1. Clean build on JDK 25 | **PASS** | `.\gradlew.bat --version` & `.\gradlew.bat clean test build --info` (full log: `stages/04_integration-and-build/output/verify-neartop-and-liveflips.log`) used `Daemon JVM: Compatible with Java 25` (`C:\Program Files\Zulu\zulu-25`), Gradle `9.8.1`, and exited `0` (`BUILD SUCCESSFUL in 29s`). |
| 2. JUnit 5 test suite | **PASS** | Summed across `26` XML suites in `mod/build/test-results/test/*.xml`: **`126` tests, `0` failures, `0` errors, `0` skipped** (`ScoringEngineV2Test`: `6/6`, `FlipScorerTest`: `10/10`, `SettingRegistryTest`: `3/3`, `EngineThroughputAndProfitTest`: `6/6`). |
| 3. Release `.jar` inspection | **PASS** | `mod/build/libs/bazaar-flipper-0.1.0-beta.1.jar` (**`960,553` bytes**, `307` total entries, `281` `.class` files) contains `FlipScorer`, `PurseOptimizer`, `HypixelBazaarApiSource`, `HybridMarketSource`, `ModernSettingsScreen`, `en_us.json`, `bazaar_routes.json`, and `fabric.mod.json` (`id = "bazaar_flipper"`, `version = "0.1.0-beta.1"`, `adapter = "kotlin"`, `mixins = []`); **`0` `fixtures/`** and **`0` Mixins**. |
| 4. Near-top-of-book & `Live Flips` | **PASS** | `HypixelBazaarApiSource` computes `nearTopBuyOrders`/`nearTopSellOrders`/`nearTopBuyUnits`/`nearTopSellUnits` within `1.0%` of `[0].pricePerUnit`; `HybridMarketSource` preserves all 4 fields; `FlipScorer` uses near-top-of-book orders/units; `PurseOptimizer` sets `PASSIVE` `minHourlyVolume` (`8/6/5/4`) and `minEstimatedProfitPerHour <= 100_000.0`; `ModernSettingsScreen` renders `SettingCategory.LIVE_FLIPS` (Portfolio Prediction Card, virtualized table, Item Breakdown) with `McGuiCompat.withScissor` + `ellipsize` and `0` raw hex. |
| 5. Static, purity, untouched & links | **PASS** | `HEX_HITS=0`; `MC_IMPORT_HITS=0` in pure dirs (incl. `PurseOptimizer.kt`); `TODO_HITS=0`; `en_us.json` valid (`317` entries, `0` missing of `260` checked keys); `Example Attempts/` untouched (3 zips); `java -version` = `21.0.10`; no `mod/src/main/java`/`.git`; `python -I _tools/links.py` exited `0` (`77 files, 54 links and inputs checked, 0 broken`). |
