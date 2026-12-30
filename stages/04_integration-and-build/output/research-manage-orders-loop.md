# Diagnosis: Why `AUTO_FLIP` Opens `Manage Orders` After Every Single Buy Order

Verified against [BazaarAutomationEngine.kt](file:///C:/Development/Bazaar%20Flipper/mod/src/main/kotlin/com/bazaarflipper/client/BazaarAutomationEngine.kt), [BazaarClientController.kt](file:///C:/Development/Bazaar%20Flipper/mod/src/main/kotlin/com/bazaarflipper/client/BazaarClientController.kt), and live `debug.log` (through `2026-12-26T06:01:35Z`, schema=4).

---

## 1. Exact Code Lines Causing `BUY_ORDER -> MANAGE_ORDERS` After Every Order

1. **`tickBuyOrder` finishes straight into `completeSubFlow(...)`** ([BazaarAutomationEngine.kt:825-851, 888-893](file:///C:/Development/Bazaar%20Flipper/mod/src/main/kotlin/com/bazaarflipper/client/BazaarAutomationEngine.kt#L825-L893)):
   - Clicking `Confirm Buy Order` (`slot 13`) sets `submitSent = true` and `step = Step.AWAIT_SUBMIT` (`L890-891`).
   - On the next tick (`screen == null` or `MAIN_CATEGORY`/`SEARCH_RESULTS`/`ITEM_DETAIL`), `if (submitSent)` immediately calls `completeSubFlow("Submitted buy order: ${targetQuantity}x $targetItemName")` (`L827`, `L835`, `L841`, `L850`).
   - Notice `activeOrdersCount` is **not** incremented on `Confirm Buy Order`; it is only updated inside `MANAGE_ORDERS` (`L1232`).

2. **`completeSubFlow` unconditionally resets `autoNextMode` to `MANAGE_ORDERS`** ([BazaarAutomationEngine.kt:1626, 1804-1807](file:///C:/Development/Bazaar%20Flipper/mod/src/main/kotlin/com/bazaarflipper/client/BazaarAutomationEngine.kt#L1626-L1807)):
   - Inside `completeSubFlow(summary, currentScreen)`:
     - Only `if (autoNextMode == AutomationMode.MANAGE_ORDERS)` (`L1626-1802`) checks `pendingSellItems`, `relistAfterCancel`, and Step 4 (`activeOrdersCount < maxOrders` → pick next `BUY_ORDER`).
     - When `autoNextMode` was `AutomationMode.BUY_ORDER` (or `SELL_OFFER`), execution skips that `if` block and unconditionally hits **lines `1804–1807`**:
       ```kotlin
       // No forced think pause between back-to-back orders: immediately sweep Manage Orders next!
       autoNextMode = AutomationMode.MANAGE_ORDERS
       step = Step.OPEN_MANAGE
       return AutomationAction.None
       ```
   - `BazaarClientController.kt` does not schedule or re-enter `Manage Orders`; it simply runs `automation.tick(classified, signOpen)` on every client end-tick (`L840-873`). Because `BazaarAutomationEngine` has **no** periodic sweep timestamp (`lastManageOrdersSweepMs`) and **no** `was filled!` chat flag, every single `BUY_ORDER` or `SELL_OFFER` forces a full `/bz` → `slot 50` (`Manage Orders`) → `CloseScreen` → `/bz` round-trip before the next `BUY_ORDER` can start.

---

## 2. Confirmation from Latest Live `debug.log` (`2026-12-26T06:00:13Z` – `06:00:31Z`)

In the newest `AUTO_FLIP` run (`06:00:13`–`06:00:31`, paused manually at `06:00:31.076`):
- **Every `Buy Order Setup!` immediately triggered a full `/bz` -> `Manage Orders` -> `Close` -> `/bz` loop:**
  1. `06:00:13.268` `/bz` → `06:00:13.714` `slot=50 (Open Manage Orders)` → `06:00:14.168` `Closing` → `06:00:14.218` `/bz` → buys `318x Enchanted Lapis Lazuli Block` (`06:00:17.363` clicked `slot=12 Top Order +0.1`, confirmed `06:00:17.818`).
  2. `06:00:18.314` `/bz` → `06:00:18.765` `slot=50 (Open Manage Orders)` → `06:00:19.218` `Closing` → `06:00:19.268` `/bz` → buys `1x Booster Cookie` (`06:00:22.412` `slot=12 Top Order +0.1`, confirmed `06:00:22.868`).
  3. `06:00:23.364` `/bz` → `06:00:23.812` `slot=50 (Open Manage Orders)` → `06:00:24.266` `Closing` → `06:00:24.316` `/bz` → buys `52x Tarantula Silk` (`06:00:27.461` `slot=12 Top Order +0.1`, confirmed `06:00:27.916`).
  4. `06:00:28.411` `/bz` → `06:00:28.861` `slot=50 (Open Manage Orders)` → `06:00:29.317` `Closing` → `06:00:29.366` `/bz` → opened `Catacombs Misc. ➜ Kismet Feather` → user pressed `G` to pause at `06:00:31.076`.

- **Time wasted per order:** `4` extra actions (`/bz` + `slot 50` + `CloseScreen` + `/bz` ≈ `1.05s` each time) even when 0 fills/outbids/pending sells occurred.
- **Other checks in this latest session (`05:58:29`–`06:01:35`):**
  - `slot 12` (`Top Order +0.1`) worked cleanly on all 3 buy orders with no stuck timeouts or price-sign failures.
  - Note for fixing: if chaining `BUY_ORDER -> BUY_ORDER` directly until `activeOrdersCount >= maxOrders` or a periodic `Manage Orders` interval (e.g. `15–20s`) / `[Bazaar] Your ... was filled!` chat trigger fires:
    1. Increment `activeOrdersCount++` optimistically on `Confirm Buy Order` / `Confirm Sell Offer` (reconciled when `MANAGE_ORDERS` opens at `L1232`).
    2. Set `manageSweepNeeded = true` whenever `onChatMessage` sees `"was filled"` or the periodic sweep timer expires, or when `pendingSellItems` / `heldSellItemProvider` is non-empty.
    3. When `Manage Orders` *is* already open and selects a `BUY_ORDER` (or `SELL_OFFER`), clicking `Go Back` (`slot 30`) instead of `CloseScreen` + `/bz` also saves a close + `/bz` command round-trip!
