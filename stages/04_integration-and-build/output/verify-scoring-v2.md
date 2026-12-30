pass

## Verdict: PASS

Scoring Engine v2, depth-preserving `HYBRID`, `v4 -> v5` migration, live adaptive session feedback, and `Manage Orders` chaining passed independently on JDK 25 after Builder's Retry 2 fix in `FlipScorerTest.kt:348`: `.\gradlew.bat clean test build --info` exited `0` (`BUILD SUCCESSFUL in 28s`), **125/125** JUnit 5 tests passed, and `mod/build/libs/bazaar-flipper-0.1.0-beta.1.jar` assembled cleanly.

## Criterion Verdicts

| Check | Verdict | Evidence |
|---|---|---|
| 1. Clean build on JDK 25 | **PASS** | `.\gradlew.bat --version` & `.\gradlew.bat clean test build --info` (full log: `stages/04_integration-and-build/output/verify-scoring-v2.log`) used `Daemon JVM: Compatible with Java 25` (`C:\Program Files\Zulu\zulu-25`), Gradle `9.8.1`, and exited `0` (`BUILD SUCCESSFUL in 28s`). |
| 2. JUnit 5 test suite | **PASS** | Summed across `26` XML suites in `mod/build/test-results/test/*.xml`: **`125` tests, `0` failures, `0` errors, `0` skipped** (`ScoringEngineV2Test`: `5/5`, `PartialFillAndSafeguardsTest`: `14/14`, `FlipScorerTest`: `10/10`, `EngineThroughputAndProfitTest`: `6/6`, `CoflnetSourceTest`: `4/4`). |
| 3. Release `.jar` inspection | **PASS** | `mod/build/libs/bazaar-flipper-0.1.0-beta.1.jar` (**`947,336` bytes**, `306` total entries, `280` `.class` files) contains `FlipScorer`, `HybridMarketSource`, `HypixelBazaarApiSource`, `BazaarOrderTracker`, `LegacyConfigMigrator`, `en_us.json`, `bazaar_routes.json`, and `fabric.mod.json` (`id = "bazaar_flipper"`, `version = "0.1.0-beta.1"`, `adapter = "kotlin"`, `mixins = []`); **`0` `fixtures/`** and **`0` Mixins**. |
| 4. Scoring Engine v2 & purity | **PASS** | `HypixelBazaarApiSource` parses `[0]`/`[1]` levels; `HybridMarketSource` compares per-quote `capturedAtEpochMs` & preserves depth/volume fields; `CURRENT_SCHEMA_VERSION = 5` migrates unauthenticated `COFLNET -> HYBRID` (`.v4.bak`); `FlipScorer` has competition-adjusted rates, `MANIPULATED_SPREAD` guard, uncapped `ln1p(turnsPerHour)`; `BazaarOrderTracker.sessionItemScoreMultipliers` wired into `BazaarClientController`; `HEX_HITS=0`, `MC_IMPORT_HITS=0` in pure dirs, `TODO_HITS=0`. |
| 5. Untouched & links | **PASS** | `en_us.json` valid (`312` entries, `0` missing of `257` checked keys), `Example Attempts/` untouched (3 zips), `java -version` = `21.0.10`, no `mod/src/main/java`/`.git`, and `python -I _tools/links.py` exited `0` (`75 files, 54 links and inputs checked, 0 broken`). |
