fail: :clean failed due to Windows file lock on mod/build/libs/bazaar-flipper-0.1.0-beta.1.jar

## Verdict: FAIL (Blocked by External File Lock)

`.\gradlew.bat clean test build --info` on JDK 25 (`C:\Program Files\Zulu\zulu-25`, Gradle 9.8.1) exited `1` in `:clean` because `C:\Development\Bazaar Flipper\mod\build\libs\bazaar-flipper-0.1.0-beta.1.jar` is locked by another process (likely an open Minecraft/launcher instance or jar handle). Compilation, JUnit 5 tests, and `.jar` assembly did not execute. Code/purity and workspace checks passed.

## Criterion Verdicts

| Check | Verdict | Evidence |
|---|---|---|
| 1. Build, Tests & `.jar` (JDK 25) | **FAIL (Blocker)** | `.\gradlew.bat clean test build --info` failed in `:clean` (`java.io.IOException: Unable to delete directory 'C:\Development\Bazaar Flipper\mod\build' ... bazaar-flipper-0.1.0-beta.1.jar`, log: `stages/04_integration-and-build/output/verify-chain-buys.log` lines 99–123). `:test` and `.jar` build did not run. |
| 2. Chain-buys & engine purity | **PASS (static)** | `BazaarAutomationEngine.kt` has `ENGINE_MC_IMPORTS=0`, `ENGINE_TODOS=0`; optimistically increments `activeOrdersCount` and item exposure maps on Confirm (`L908-913`, `L1100+`); sets `needsManageOrdersSweep = true` on `"was filled"` / filled chat messages (`L472-476`); chains consecutive BUY/inventory-SELL orders in `completeSubFlow` (`L1861-1870`) via `shouldSweepManageOrders(now)` (`L1638-1642`). |
| 3. Untouched items & links | **PASS** | `Example Attempts/` untouched (3 zips: `66387`, `257738`, `793327` bytes); `java -version` = `21.0.10`; `mod/src/main/java` = `False`; `.git` = `False`; `python -I _tools/links.py` exited `0` (`71 files, 54 links and inputs checked, 0 broken`). |

## First Real Error + Surrounding Lines (`verify-chain-buys.log` lines 99–123)

```text
99: > Task :clean FAILED
100: Caching disabled for task ':clean' because:
101:   Build cache is disabled
102: Task ':clean' is not up-to-date because:
103:   Task has not declared any outputs despite executing actions.
104: Build 1818b679-b951-4a25-a31a-6ec365400fc6 is closed
105: 
106: FAILURE: Build failed with an exception.
107: 
108: * What went wrong:
109: Execution failed for task ':clean' (registered by plugin class 'org.gradle.language.base.plugins.LifecycleBasePlugin').
110: > java.io.IOException: Unable to delete directory 'C:\Development\Bazaar Flipper\mod\build'
111:     Failed to delete some children. This might happen because a process has files open or has its working directory set in the target directory.
112:     - C:\Development\Bazaar Flipper\mod\build\libs\bazaar-flipper-0.1.0-beta.1.jar
113:     - C:\Development\Bazaar Flipper\mod\build\libs
114: 
115: * Try:
116: > Run with --stacktrace option to get the stack trace.
117: > Run with --debug option to get more log output.
118: > Run with --scan to get full insights from a Build Scan (powered by Develocity).
119: > Get more help at https://help.gradle.org.
120: 
121: BUILD FAILED in 9s
```
