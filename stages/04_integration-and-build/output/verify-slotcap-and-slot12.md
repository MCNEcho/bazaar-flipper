pass

## Verdict: PASS

Bazaar upgrade slot cap (`14`/`21`/`28`), user-managed `maxActiveOrders`, and slot 12 (`Top Order +0.1`/`Best Offer -0.1`) decoupling passed independently on JDK 25 after Builder's Retry 1 fix in `SettingsSessionTest.kt:48-60`: `.\gradlew.bat clean test build --info` exited `0` (`BUILD SUCCESSFUL in 28s`), **119/119** JUnit 5 tests passed, and `mod/build/libs/bazaar-flipper-0.1.0-beta.1.jar` assembled cleanly.

## Criterion Verdicts

| Check | Verdict | Evidence |
|---|---|---|
| 1. Clean build on JDK 25 | **PASS** | `.\gradlew.bat --version` & `.\gradlew.bat clean test build --info` (full log: `stages/04_integration-and-build/output/verify-slotcap-and-slot12.log`) used `Daemon JVM: Compatible with Java 25` (`C:\Program Files\Zulu\zulu-25`), Gradle `9.8.1`, and exited `0` (`BUILD SUCCESSFUL in 28s`). |
| 2. JUnit 5 test suite | **PASS** | Summed across `25` XML suites in `mod/build/test-results/test/*.xml`: **`119` tests, `0` failures, `0` errors, `0` skipped** (`PartialFillAndSafeguardsTest`: `13/13`; `LivePolishAndLimitsTest`: `5/5`; `SettingsSessionTest`: `4/4`). |
| 3. Release `.jar` inspection | **PASS** | `mod/build/libs/bazaar-flipper-0.1.0-beta.1.jar` (**`928,441` bytes**, `301` total entries, `275` `.class` files) contains `BazaarTaxTier`, `PurseOptimizer`, `BazaarAutomationEngine`, `en_us.json`, `bazaar_routes.json`, and `fabric.mod.json` (`id = "bazaar_flipper"`, `version = "0.1.0-beta.1"`, `adapter = "kotlin"`, `mixins = []`); **`0` `fixtures/`** and **`0` Mixins**. |
| 4. Slot cap & slot 12 decoupling | **PASS** | `BazaarTaxTier.maxBazaarOrderSlots` (`NONE=14`, `TIER_1=21`, `TIER_2=28`); `AppConfig.validated()` clamps `maxActiveOrders`; `PurseOptimizer` preserves `effectiveMaxActiveOrders`; `SettingRegistry` keeps `orders.maxActiveOrders` enabled under FIWB & `advancedOnly = false`; `BazaarAutomationEngine` decouples `expectedReferencePrice` from `targetCustomPrice`, uses `targetCustomPrice = null` on normal BUY/SELL (slot `12`), verifies `targetCustomPrice ?: expectedReferencePrice` in `verifyConfirmPrice`, and enforces live Confirm Stop-Loss floor. |
| 5. Static, untouched & links | **PASS** | `HEX_HITS=0`, `MC_IMPORT_HITS=0`, `TODO_HITS=0`, valid `en_us.json` (`312` entries, `0` missing), `Example Attempts/` untouched (3 zips), `java -version` = `21.0.10`, no `mod/src/main/java`/`.git`, and `python -I _tools/links.py` exited `0` (`70 files, 54 links and inputs checked, 0 broken`). |
