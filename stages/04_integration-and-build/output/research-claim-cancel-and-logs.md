# Diagnosis: Claim/Cancel Loops, Thread Crash, Fill Reaction Latency & Settings UX Gaps

Verified against live `debug.log` (`2026-12-26T08:32:27Z` – `09:18:45Z`, `543` lines), [BazaarAutomationEngine.kt](file:///C:/Development/Bazaar%20Flipper/mod/src/main/kotlin/com/bazaarflipper/client/BazaarAutomationEngine.kt), [BazaarScreenClassifier.kt](file:///C:/Development/Bazaar%20Flipper/mod/src/main/kotlin/com/bazaarflipper/client/BazaarScreenClassifier.kt), [BazaarClientController.kt](file:///C:/Development/Bazaar%20Flipper/mod/src/main/kotlin/com/bazaarflipper/client/BazaarClientController.kt), [SettingRegistry.kt](file:///C:/Development/Bazaar%20Flipper/mod/src/main/kotlin/com/bazaarflipper/config/definitions/SettingRegistry.kt), [ModernSettingsScreen.kt](file:///C:/Development/Bazaar%20Flipper/mod/src/main/kotlin/com/bazaarflipper/ui/screens/ModernSettingsScreen.kt), and [HudEditorScreen.kt](file:///C:/Development/Bazaar%20Flipper/mod/src/main/kotlin/com/bazaarflipper/ui/screens/HudEditorScreen.kt).

---

## 1. Live `debug.log` Errors, Loops & Root Causes (`09:08:32` – `09:18:45`)

### Anomaly A — `Claim All Coins` Infinite Ping-Pong Loop (`09:13:01`–`09:13:06` & `09:18:31`–`09:18:35`)
- **Log lines:**
  ```
  09:13:01.285 [INFO] [auto] Click slot=50 btn=0 (Open Manage Orders)
  09:13:01.730 [INFO] [auto] Click slot=32 btn=0 (Claim All Coins)
  09:13:02.185 [INFO] [auto] Click slot=30 btn=0 (Back to Manage Orders)
  ... (looped 6x until user manually paused with key G at 09:13:06.580; repeated 5x at 09:18:31.877–09:18:35.725!)
  ```
- **Root cause ([BazaarScreenClassifier.kt:136-143](file:///C:/Development/Bazaar%20Flipper/mod/src/main/kotlin/com/bazaarflipper/client/BazaarScreenClassifier.kt#L136-L143)):**
  ```kotlin
  val claimAllSlotObj = if (kind == BazaarScreenKind.MANAGE_ORDERS) {
      containerSlots.firstOrNull {
          it.slotIndex == 32 || it.displayName.trim().equals("Claim All Coins", ignoreCase = true)
      }
  } else null
  val claimAllHasCoins = claimAllSlotObj != null && claimAllSlotObj.lore.none {
      it.contains("don't have any coins", ignoreCase = true)
  }
  ```
  - When `Co-op Bazaar Orders` grows beyond 2 rows (e.g., 45/54 slots with 15+ orders, shifting the bottom bar down a row), **`slot 32` holds an active order (or glass pane) whose lore does NOT say `"don't have any coins"`!**
  - Because `it.slotIndex == 32` is checked **first** without checking `displayName` / `"coins to claim"`, `claimAllCoinsHasCoins` evaluates to `true`, clicks the active order at `slot 32` (opening `Order options`, zero coins claimed!), then `ORDER_OPTIONS` (`pendingCancelOrder == null`, `BazaarAutomationEngine.kt:1168`) clicks `slot 30` (`Back to Manage Orders`), repeating forever!
  - **Fix:** Match `Claim All Coins` strictly by `displayName.trim().equals("Claim All Coins", ignoreCase = true)` (and `itemId == "minecraft:hopper"`), and require `lore.any { it.contains("coins to claim", ignoreCase = true) }`. Also note `ORDER_SLOT_INDICES` (`10..16, 19..25`) misses rows 4–5 (`28..34, 37..43`) when `Co-op Bazaar Orders` expands to 45/54 slots!

### Anomaly B — `Rendersystem called from wrong thread` on Every Outbid Alert (`6x` in log)
- **Log lines (`09:13:01.246–.247`, `09:14:01.407–.409`, `09:15:01.583`, `09:16:01.764`, `09:17:01.948–.949`, `09:18:02.114–.115`):**
  ```
  09:13:01.246 [WARN] [outbid] Sell Offer for 609x Rough Amethyst Gemstone OUTDATED (3.2) — outbid by 0.6 coins (4 orders, 1,470 items ahead)
  09:13:01.247 [INFO] [chat] [BazaarFlipper] Sell Offer for ...
  09:13:01.247 [WARN] [bazaar-api] Bazaar API parse failed: Rendersystem called from wrong thread
  ```
- **Root cause ([BazaarClientController.kt:402, 445](file:///C:/Development/Bazaar%20Flipper/mod/src/main/kotlin/com/bazaarflipper/client/BazaarClientController.kt#L402-L449) & [HypixelBazaarApiSource.kt:238-242](file:///C:/Development/Bazaar%20Flipper/mod/src/main/kotlin/com/bazaarflipper/market/HypixelBazaarApiSource.kt#L238-L242)):**
  `HypixelBazaarApiSource` runs `onSnapshot` → `BazaarClientController.recomputeAnalysis()` → `evaluateBackgroundOutbids()` on the `HttpClient` background thread, and **directly calls `Minecraft.getInstance().player?.sendSystemMessage(...)`** (`L445`) off the render thread! MC 26.3 throws `Rendersystem called from wrong thread`, aborting `evaluateBackgroundOutbids` before `outdatedOrdersRef` or `automation.notifyBackgroundOutbid()` runs!
  - **Fix:** Marshal `sendSystemMessage(...)` onto `Minecraft.getInstance().execute { ... }`, and set `outdatedOrdersRef` / `notifyBackgroundOutbid()` thread-safely first.

---

## 2. Filled-Buy Reaction Latency (`09:12:40` & `09:17:55`)

1. **`38x Tarantula Silk` filled at `09:12:40.708` → NEVER claimed by bot (`20s+` delay until Claim All loop):**
   - `09:12:40.708`: `[CHAT] Your Buy Order for 38x Tarantula Silk was filled!` → sets `needsManageOrdersSweep = true`.
   - `09:12:41.432`: Opens `Manage Orders`, cancels & sells `Flawless Peridot Gemstone` (`09:12:42`–`09:12:44.248`).
   - Because **`lastManageOrdersSweepMs = now` and `needsManageOrdersSweep = false` (`BazaarAutomationEngine.kt:1239-1240`) were cleared at the TOP of `MANAGE_ORDERS` BEFORE `filled` (`L1298`) was ever reached**, after `Flawless Peridot` finished selling at `09:12:44.248`, `shouldSweepManageOrders(now)` (`L1844`) returned `false`!
   - The bot then placed **4 new BUY orders** (`Tarantula Silk`, `Figstone`, `Enchanted Quartz Block`, `Glistening Scale`) over the next **20 seconds** (`09:12:44`–`09:13:00`) before the `20s` sweep timer expired and hit the `Claim All Coins` loop (user manually claimed/sold `38x Tarantula Silk` at `09:13:09`).
2. **`23x Enchanted Quartz Block` filled at `09:17:55.118` → claimed `21.4s` later (`09:18:16.544`):**
   - Chat arrived while `MANAGE_ORDERS` was cancelling `Absolute Ender Pearl` (`09:17:54.874`–`09:17:55.329`).
   - On the return `MANAGE_ORDERS` frame (`09:17:55.1–.3`), `L1240` cleared `needsManageOrdersSweep = false`, then `L1294` (`relistAfterCancel`) exited `MANAGE_ORDERS` **before** checking `L1298` (`filled`)!
   - The bot then placed **4 new BUY orders** (`Absolute Ender Pearl`, `Safari Essence`, `Enchanted Sponge`, `Toxic Arrow Poison`, `Voidgloom Fragment`) until the `20s` timer fired at `09:18:15.624` and claimed `Enchanted Quartz Block` at `09:18:16.544`.
3. **Summary of latency causes:**
   - `L1240` clears `needsManageOrdersSweep = false` **even when exiting `MANAGE_ORDERS` early** for `hasActionableInventorySell` (`L1287`) or `relistAfterCancel` (`L1294`), before claiming filled orders (`L1298`).
   - `L1294` (`relistAfterCancel`) has higher priority than claiming `filled` (`L1298`), AND `tryStartNextBuyOrder` runs when `MANAGE_ORDERS` exits via `relistAfterCancel` even if a fill chat arrived.
   - `onChatMessage` (`L467-470`) does not wake `thinkUntilMs = 0L` if `"was filled!"` arrives during `THINKING` (`2–4s`).

---

## 3. Claim & Cancel Click Delays & Race Risks (`BazaarAutomationEngine.kt`)

- **Current delay:** Only global `actionDelayMs` (`tick()` `L519-522`), which with `fuckItWeBallMode = true` + `flipSpeed = NORMAL` (`PurseOptimizer.kt:8`) is **`410 ms`** (`~450 ms` per tick in `debug.log`; `110 ms` if `MACH_FUCK`!).
- **Missing post-claim / post-cancel guards:**
  1. **No row-removal / chat confirmation wait after `Claim` or `Cancel`:** Clicking `Claim filled ...` (`L1354`) or `Cancel ...` (`L1151`) leaves `MANAGE_ORDERS` immediately eligible for the next `actionDelayMs` click (`110ms–450ms`). If server lag delays removing the claimed row, subsequent rows haven't shifted yet or a stale row can be double-clicked.
  2. **`resolvePendingInventoryVerification` single-tick race (`L1479-1499`):** Checks `if (now <= pending.recordedAtMs) return`, then compares inventory count after just **one** `actionDelayMs` (`~450ms`, or `110ms` in `MACH_FUCK`). If the `[Bazaar] Claimed ...` packet takes `>450ms`, `afterCount == beforeCount` falsely triggers `"routed to Sacks / not in inventory — skipping inventory sell"` and drops the claimed item!

---

## 4. Settings UX Gaps: Blacklist Re-enable & Individual HUD Toggles

1. **Disabling & re-enabling blacklisted flips:**
   - [ModernSettingsScreen.kt:1722-1727](file:///C:/Development/Bazaar%20Flipper/mod/src/main/kotlin/com/bazaarflipper/ui/screens/ModernSettingsScreen.kt#L1722-L1727) has a **`Hide`** button that adds `cand.itemId` to `cfg.filters.blacklist`, and `FlipScorer.kt:248` checks `config.blacklistedItems`.
   - **Missing:** Neither `SettingRegistry.kt` nor `ModernSettingsScreen.kt` has any way to **view, un-blacklist / re-enable, or clear** `filters.blacklist` in-game (editing `config.json` manually is currently required).
2. **Toggling individual HUD elements in Settings (`SettingCategory.HUD`):**
   - `AppConfig.HudLayoutConfig` defines **6** elements with `.visible`: `topFlips`, `activeOrders`, `sessionProfit`, `watchlist`, `miniGraph`, and `dataAge`.
   - [SettingRegistry.kt:588-683](file:///C:/Development/Bazaar%20Flipper/mod/src/main/kotlin/com/bazaarflipper/config/definitions/SettingRegistry.kt#L588-L683) **only exposes `hud.dataAge.visible`** (plus `hud.enabled`, `hideInF1/F3/OutsideSkyBlock`, `topFlips.offsetX/Y/rowCount`).
   - **Missing in `SettingRegistry.kt`:** `hud.topFlips.visible`, `hud.activeOrders.visible`, `hud.sessionProfit.visible`, `hud.watchlist.visible`, `hud.miniGraph.visible` (and `hud.hideInMenus`). *(Currently only reachable via `HudEditorScreen.kt:59`'s `"Vis: ON/OFF"` button after clicking a box.)*
