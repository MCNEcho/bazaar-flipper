# Diagnosis: `Stuck timeout in AUTO_FLIP/SELL_PICK_PRICE`, Partial Fills & Sell Relist Gaps

Verified against `debug.log` (up to `2026-12-26T05:24:58Z`), [BazaarAutomationEngine.kt](file:///C:/Development/Bazaar%20Flipper/mod/src/main/kotlin/com/bazaarflipper/client/BazaarAutomationEngine.kt), [BazaarScreenClassifier.kt](file:///C:/Development/Bazaar%20Flipper/mod/src/main/kotlin/com/bazaarflipper/client/BazaarScreenClassifier.kt), [BazaarOrderTracker.kt](file:///C:/Development/Bazaar%20Flipper/mod/src/main/kotlin/com/bazaarflipper/client/BazaarOrderTracker.kt), [BazaarClientController.kt](file:///C:/Development/Bazaar%20Flipper/mod/src/main/kotlin/com/bazaarflipper/client/BazaarClientController.kt), and [RealizedProfitLedger.kt](file:///C:/Development/Bazaar%20Flipper/mod/src/main/kotlin/com/bazaarflipper/profit/RealizedProfitLedger.kt).

---

## 1. Exact Root Cause of `Stuck timeout in AUTO_FLIP/SELL_PICK_PRICE`

### Exact `debug.log` Sequence (`2026-12-26T05:20:55Z` – `05:21:39Z`)
1. `05:20:55.576`: `Command: /bz` → `MAIN_CATEGORY/ADVANCED` (`Bazaar ➜ Oddities`).
2. `05:20:56.211`: `Click slot=50 (Open Manage Orders)` → `Co-op Bazaar Orders` (`MANAGE_ORDERS`).
3. `05:21:00.189`: `[CHAT] [Bazaar] Your Buy Order for 1,020x Sludge Juice was filled!`
4. `05:21:11.579`–`05:21:12.446`: Cancels outbid `SELL Voidgloom Fragment` (slot `10` → slot `13`).
5. `05:21:12.881`: `Click slot=23 btn=1 shift=false (Open Flip Order options for filled BUY Sludge Juice)` → opens `Order options`.
6. `05:21:13.517`: `Click slot=15 btn=0 shift=false (Flip filled BUY Sludge Juice)`.
   - In `BazaarAutomationEngine.kt:1012-1028`, this sets:
     `targetCustomPrice = null`, `waitingForFlipResult = true`, `autoNextMode = AutomationMode.SELL_OFFER`, `step = Step.SELL_PICK_PRICE`.
7. **15.003s silence** (`05:21:13.517` → `05:21:28.520`):
   `05:21:28.520 [WARN] [auto] Aborted: Stuck timeout in AUTO_FLIP/SELL_PICK_PRICE`.
8. `05:21:39.183` (10.66s after abort, when the user manually closed the open prompt):
   `[CHAT] [Bazaar] Couldn't parse that price!`

### Why It Never Progressed Out of `SELL_PICK_PRICE`
- On this server, clicking **`Flip Order` (slot `15`)** in `Order options` does **NOT** open the `At what price are you selling?` chest screen (`BazaarScreenKind.SELL_OFFER_PRICE`). Instead, it directly opens a **Sign prompt (`AbstractSignEditScreen`)** asking for the sell unit price!
  - Confirmed twice in `debug.log`: earlier at `04:18:35.221` (`Flip filled BUY Tarantula Silk` → `[Bazaar] Couldn't parse that price!` at `04:18:41.922`, `04:18:42.714`, `04:18:57.477`), and again at `05:21:13.517` → `05:21:39.183`.
- Because `autoNextMode` switched to `AutomationMode.SELL_OFFER`, every subsequent tick runs `tickSellOffer(now, screen = null, signOpen = true)` (`BazaarAutomationEngine.kt:837-850`):
  ```kotlin
  if (signOpen) {
      return when (step) {
          Step.SEARCH_SIGN -> { ... }
          Step.SELL_PRICE_SIGN -> { ... }
          else -> AutomationAction.None
      }
  }
  ```
- Since `step == Step.SELL_PICK_PRICE`, `tickSellOffer` hits `else -> AutomationAction.None` on every tick while `signOpen == true`, never types a price, never updates `lastProgressAtMs`, and hits `DEFAULT_STUCK_TIMEOUT_MS` (`15_000L`, `BazaarAutomationEngine.kt:445-447`).
- **Compounding `waitingForFlipResult` bug (`04:18:42` loop):** When the user/timeout exits that sign (`Couldn't parse that price!`), the server returns to `Co-op Bazaar Orders` (`MANAGE_ORDERS`). Because `waitingForFlipResult` was still `true` and `targetCustomPrice` was `null`, `tickSellOffer`'s `BazaarScreenKind.MANAGE_ORDERS` branch (`BazaarAutomationEngine.kt:899-903`) falsely reported `"Flipped buy order into sell offer"` without placing anything and looped back to right-click the same unflipped BUY order (`04:18:42`, `04:18:43`, `04:18:56`).
- *(Note also: `Flip Order` click at `BazaarAutomationEngine.kt:1012` called `onOrderFilledOrFlipped("BUY", ...)` eagerly **before** any sell price was submitted or confirmed.)*

---

## 2. Other Bugs, Stuck Timeouts & Stranded Items Observed in `debug.log`

1. **Partial-fill right-click claim bug (`05:19:55.604` — `Toxic Arrow Poison`):**
   - `Click slot=23 btn=1 (Open Flip Order options for filled BUY Toxic Arrow Poison)` → server immediately replied `[Bazaar] Claiming order...` → `Claimed 320x Toxic Arrow Poison` (from a `1,242x` BUY order!).
   - **Cause:** In `BazaarScreenClassifier.kt:308-329`, `hasClaimText = true` whenever lore contains `"to claim"` (`"You have 320 items to claim!"` / `"Click to claim!"`), setting **`isFilled = true`** even when `filledAmount (320) < orderAmount (1242)`!
   - On partial-fill BUY orders, `Order options` does NOT have `"Right-click for options!"` — any click (including `btn=1`) claims the 320 items directly instead of opening `Order options`. Because `tickManageOrders` thought it was opening `FLIP_ORDER_OPTIONS`, it did NOT call `enqueuePendingSell("Toxic Arrow Poison", 320)`, stranding 320 items in inventory until manually sold at `05:21:47`.
2. **Cancelled outbid `SELL` offers stranded in inventory (`05:19:05`–`05:19:12` & `05:20:11`–`05:20:14`):**
   - Outbid `SELL` offers (`Flawless Aquamarine Gemstone`, `Flawless Peridot Gemstone`, `Glossy Gemstone`, `Voidgloom Fragment`) were cancelled (`Refunded ... from cancelling Sell Offer!`), returning items to the player's inventory.
   - `BazaarAutomationEngine.kt:1058-1064` ONLY sets `relistAfterCancel` when `order.side == "BUY"` — it **never** calls `enqueuePendingSell(...)` when cancelling an outbid `SELL` offer, so all 4 cancelled sell items sat unsold in inventory until manually sold at `05:21:47`–`05:24:26`.
3. **Unresolved API names in earlier runs (`08:09:35`, `08:11:01`, `08:18:45`):**
   - `08:09:12`–`08:09:35`: `Aborted: Stuck timeout in AUTO_FLIP/SEARCH_SIGN` on `'Giant Fragment Laser'` (`GIANT_FRAGMENT_LASER`, whose `/bz` name is `L.A.S.R.'s Eye`, before `requireVerifiedBazaarCatalog` / catalog resolution).
   - `08:11:01`: `Sign input: 'Shard Apex Dragon'` (pre-resolution).
   - `08:18:45`–`08:18:51`: `Sign input: 'Quartz Block'` on `Bazaar ➜ "Quartz Block"` (`MAIN_CATEGORY` instead of `SEARCH_RESULTS`? Look at `08:18:46.271`: `MAIN_CATEGORY/ADVANCED` — wait: `"Quartz Block"` in `BazaarScreenClassifier.detectKind` matched `lower.startsWith("bazaar ➜")`? Wait: why was `'Bazaar ➜ "Quartz Block"'` classified `MAIN_CATEGORY` instead of `SEARCH_RESULTS` on `08:18:46`, whereas `'Bazaar ➜ "Tarantula Silk"'` was `SEARCH_RESULTS`?! Check! Oh: that log was from `2026-12-25T08:18` before the `SEARCH_RESULTS` classifier fix!).
4. **`filters.minMarginCoins` slider repair (`05:14:47.749`):**
   - `[WARN] [config] filters.minMarginCoins was 8.989653715E10 (>50M slider bug); reset to 100.0`.

---

## 3. Audit: `SELL_PICK_PRICE`, Partial Fills, Outbid Detection & Cost Basis

### 3.1 How `SELL_PICK_PRICE` Works Normally vs After `Flip Order`
- **Normal `SELL_OFFER` path (`BazaarAutomationEngine.kt:858-950`):**
  1. From `MAIN_CATEGORY` / `SEARCH_RESULTS` / `PRODUCT_LIST` / `MANAGE_ORDERS`, `findPlayerInventorySlot(screen, targetItemName)` clicks the inventory item (`step = ITEM_OPEN_SELL`), OR menu/search navigates to `ITEM_DETAIL`.
  2. In `ITEM_DETAIL`, `tickSellOffer` sets `step = Step.SELL_PICK_PRICE` and clicks slot `16` (`button = 1` if `activeSellPartialRightClick` else `0` for `Create Sell Offer`).
  3. Server opens `At what price are you selling?` (`BazaarScreenKind.SELL_OFFER_PRICE`).
  4. `tickSellOffer` clicks slot `12` (`Best Offer -0.1`) if `targetCustomPrice == null`, or slot `16` (`Custom Price` → `Step.SELL_PRICE_SIGN` → sign → `Confirm Sell Offer` slot `13`).
- **`Flip Order` path (`BazaarAutomationEngine.kt:999-1036`):**
  - Clicks slot `15` (`Flip Order`) in `Order options` and sets `step = Step.SELL_PICK_PRICE` with `targetCustomPrice = null` — **broken** because `Flip Order` opens a **sign** directly (`signOpen == true`), not `SELL_OFFER_PRICE` (`At what price are you selling?`).
  - To support `Flip Order` cleanly (or compute the target sell price upfront from `marketTopPriceProvider("SELL", flipOrder.itemName)` / order lore `"Top Offers"` minus `0.1`, guarded by stop-loss/min-profit), `tickSellOffer` must handle `waitingForFlipResult && signOpen` (or better yet, verify slot `15`'s `"Top Offers:"` lore price before clicking `Flip Order`, set `targetCustomPrice`, enter `SELL_PRICE_SIGN`, and only set `waitingForFlipResult` AFTER typing the sign; OR disable `useFlipOrderOnFullFill` and claim-to-inventory + standard `Create Sell Offer` which uses `SELL_OFFER_PRICE` + `Best Offer -0.1` + `Confirm Sell Offer`).

### 3.2 How Partial Fills & Active Orders Are Currently Parsed (`BazaarScreenClassifier.kt:308-356`, `BazaarOrderTracker.kt:85-130`)
- **`Manage Orders` (`BazaarScreenClassifier.parseActiveOrders`):**
  - Scans slots `10..16, 19..25` for `^(BUY|SELL)\s+(.+)$`.
  - Parses:
    - `orderAmount` from `(?:Order|Offer) amount: ([0-9,]+)x`
    - `filledAmount` from `Filled: ([0-9,]+)/([0-9,]+)` (optional; absent when `0` filled)
    - `pricePerUnit` from `Price per unit: ([0-9,.]+) coins`
    - `hasClaimText` if `"to claim"`, `"Left-click to claim"`, or `"100%"` appears in lore.
  - **Bug:** Sets `isFilled = hasClaimText || (filledAmount >= orderAmount)` — conflating **"has partial items/coins ready to claim"** (`hasClaimText == true` while `filledAmount < orderAmount`) with **"100% filled"** (`filledAmount >= orderAmount` / `"100%"` / `"Right-click for options!"`)!
- **`Order options` (`BazaarScreenClassifier.kt:150-169`):**
  - Separates `orderOptionCollectSlot` (`Collect` / `Claim` / `"to claim"` / `"click to collect"`) from `orderOptionCancelSlot` (`Cancel Order`).
  - `BazaarAutomationEngine.kt:1039-1052`: during **cancel**, if `orderOptionCollectSlot != null`, it clicks Collect first and calls `enqueuePendingSell(order.itemName, partialQty, usePartialRightClick = true)` (`BUY` only).
- **Outbid / Stale Detection (`BazaarOrderTracker.shouldCancel`):**
  - Skips any entry where `entry.isFilled == true` (`L92`).
  - Uses `OUTBID_THRESHOLD = 0.095` after `outbidRelistCooldownSec` (PurseOptimizer sets `10s–30s`):
    - `BUY`: `marketTopPrice >= orderPrice + 0.095` → `CancelDecision.OUTBID`
    - `SELL`: `marketTopPrice <= orderPrice - 0.095` → `CancelDecision.OUTBID`
  - Otherwise cancels as `CancelDecision.STALE` after `max(minOrderAgeBeforeCancelSec, valueMillions * orderCancelMinutesPerMillion * 60s)`.
  - **Gap:** When `CancelDecision.OUTBID` cancels a `SELL` offer, `BazaarAutomationEngine` records `recordCancelled` (with `30s` cancel suppression) and returns the refunded items to inventory, but does **not** enqueue them for immediate `SELL_OFFER` relist!

### 3.3 Buy Cost Basis Storage (for Stop-Loss / Sell Guards)
- **`RealizedProfitLedger` (`profit_ledger.json`, [RealizedProfitLedger.kt](file:///C:/Development/Bazaar%20Flipper/mod/src/main/kotlin/com/bazaarflipper/profit/RealizedProfitLedger.kt#L19-L25,L118-L163,L255-L257)):**
  - `positions: Map<String, PositionCost>` (keyed by `GuiBazaarMarketSource.normalizeItemId(itemName)`) stores `displayName`, `quantity: Long`, and `totalCostCoins: Double`, exposing `averageUnitCost` and `positionFor(itemName): PositionCost?`.
  - Updated via `recordBuyFill` (on `onOrderFilledOrFlipped("BUY", ...)` or buy claim) and decremented via `recordSellFill`.
  - **Current gaps:** (1) Nothing in `FlipScorer` or `BazaarAutomationEngine` reads `profitLedger.positionFor(itemName)` to enforce a stop-loss or prevent selling below cost basis (`averageUnitCost`); (2) `Flip Order` calls `onOrderFilledOrFlipped("BUY", ...)` prematurely before the flip sign even submits; (3) `RealizedProfitLedger` does not record manual chat claims (`[Bazaar] Claimed Xx Item worth Y coins bought for Z each!`), only `onOrderFilledOrFlipped` callbacks during `tickManageOrders`.
- **`BazaarOrderTracker` (`BazaarOrderTracker.kt:12-26`):**
  - Stores volatile in-memory `TrackedOrder(expectedPrice, quantity, placedAtEpochMs)` keyed by `BUY:<SLUG>` / `SELL:<SLUG>`, deleted on `recordCancelled` and not persisted across restarts — so `RealizedProfitLedger.positionFor(itemName)` is the authoritative persistent cost-basis store.
