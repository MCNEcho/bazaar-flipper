# Scoring Engine v2 Inputs: Depth Fields, `HybridMarketSource` Merge Bugs & `BazaarOrderTracker` Feedback

Verified against [HybridMarketSource.kt](file:///C:/Development/Bazaar%20Flipper/mod/src/main/kotlin/com/bazaarflipper/market/HybridMarketSource.kt), [HypixelBazaarApiSource.kt](file:///C:/Development/Bazaar%20Flipper/mod/src/main/kotlin/com/bazaarflipper/market/HypixelBazaarApiSource.kt), [CoflnetBazaarSource.kt](file:///C:/Development/Bazaar%20Flipper/mod/src/main/kotlin/com/bazaarflipper/market/CoflnetBazaarSource.kt), [GuiBazaarMarketSource.kt](file:///C:/Development/Bazaar%20Flipper/mod/src/main/kotlin/com/bazaarflipper/market/GuiBazaarMarketSource.kt), [BazaarOrderTracker.kt](file:///C:/Development/Bazaar%20Flipper/mod/src/main/kotlin/com/bazaarflipper/client/BazaarOrderTracker.kt), and [AppConfig.kt](file:///C:/Development/Bazaar%20Flipper/mod/src/main/kotlin/com/bazaarflipper/config/model/AppConfig.kt).

---

## 1. Depth Fields Available in `HypixelBazaarApiSource` vs `CoflnetBazaarSource` (`HYBRID` vs `COFLNET`)

- **Schema version & defaults ([AppConfig.kt:124-135, 558](file:///C:/Development/Bazaar%20Flipper/mod/src/main/kotlin/com/bazaarflipper/config/model/AppConfig.kt#L124-L135)):**
  `CURRENT_SCHEMA_VERSION = 4`. `DataSourceConfig` defaults are `marketSourceMode = MarketSourceMode.HYBRID`, `bazaarApiPollIntervalSec = 15`, `coflnetPollIntervalSec = 60`, `coflnetBatchSize = 10` (existing migrated configs may still have `marketSourceMode = COFLNET`).
- **`HypixelBazaarApiSource` (`GET /v2/skyblock/bazaar` — unauthenticated, full ~2,262-item catalog every 15s):**
  Each `products.<ID>` JSON object provides:
  - **`buy_summary`** *(active **Sell Offers**, ascending by `pricePerUnit`)* & **`sell_summary`** *(active **Buy Orders**, descending by `pricePerUnit`)*: arrays of order-book levels `0, 1, 2, ...`, where each element has:
    - `amount: Long` (units at that price level)
    - `pricePerUnit: Double` (unit coin price)
    - `orders: Int` (number of orders at that price level)
  - **`quick_status`**: `buyPrice`, `sellPrice`, `buyVolume` (`Long`), `sellVolume` (`Long`), `buyMovingWeek`, `sellMovingWeek`, `buyOrders` (`Int` sell-offer count), `sellOrders` (`Int` buy-order count).
  - **Currently extracted (`HypixelBazaarApiSource.kt:49-80`):** only `[0].pricePerUnit` (`firstSummaryPrice`), scalar `buyOrders`/`sellOrders`, and `buyOrderQueueUnits` / `sellOfferQueueUnits` (`quick_status.sellVolume` / `buyVolume` fallback `sumSummaryAmount`). **Levels `1, 2, ...` (`pricePerUnit`, `amount`, `orders`) are currently discarded**, losing top-level wall thickness, `[0] -> [1]` cliff/manipulation gap, and weighted depth!
- **`CoflnetBazaarSource` (`GET /api/bazaar/{tag}/snapshot`, `CoflnetBazaarSource.kt:50-105, 223-250`):**
  - Polls only `coflnetBatchSize = 10` tags every `coflnetPollIntervalSec = 60s` (~`192 minutes` to rotate 1,917 tags, with 10 separate HTTP requests per batch and no `apiKey` speed advantage).
  - Therefore **`HYBRID`** (`15s` full Hypixel catalog with complete `buy_summary`/`sell_summary` depth + fresh GUI overlay) is strictly fresher and deeper than unauthenticated batch-polled `COFLNET`.

---

## 2. Exact Bugs in `HybridMarketSource.kt` (Plus Source Timestamp Pooling)

1. **Pooled snapshot timestamps make stale quotes look brand new:**
   - [GuiBazaarMarketSource.kt:372-380](file:///C:/Development/Bazaar%20Flipper/mod/src/main/kotlin/com/bazaarflipper/market/GuiBazaarMarketSource.kt#L372-L380) stores all visited items in one `quotesById` map and stamps the **entire** `MarketSnapshot` with the latest `dump.capturedAtUtc` whenever *any* screen (`Bazaar ➜ Oddities`) opens.
   - [CoflnetBazaarSource.kt:238-246](file:///C:/Development/Bazaar%20Flipper/mod/src/main/kotlin/com/bazaarflipper/market/CoflnetBazaarSource.kt#L238-L246) similarly stamps all cached tags in `quotesById` with the latest 10-item batch timestamp.
2. **Stale GUI / Coflnet prices overwrite fresh Hypixel API quotes ([HybridMarketSource.kt:22-24, 49-71](file:///C:/Development/Bazaar%20Flipper/mod/src/main/kotlin/com/bazaarflipper/market/HybridMarketSource.kt#L22-L71)):**
   - `val overlayIsFresher = preferOverlayPrices || overlaySnap.capturedAtEpochMs >= baseSnap.capturedAtEpochMs` (`L49`):
     - In `HYBRID` (`L27`), because `guiSnap.capturedAtEpochMs` updates on every menu click, a **45-minute-old GUI quote** (`Tarantula Silk`) beats a **5-second-old Hypixel API quote**!
     - In `COFLNET` (`L23`), `preferOverlayPrices = true` **always** overwrites 15–30s Hypixel API quotes with up to **3.2-hour-old** Coflnet quotes.
3. **Depth / queue / new v2 fields get nulled out on merge (`HybridMarketSource.kt:55-70`):**
   - `mergeSnapshots` ONLY preserves `displayName`, `buyVolumePerHour`, and `sellVolumePerHour`:
     - When `overlayIsFresher == true` (`L56-61`), `overlayQuote.copy(...)` replaces `existing` wholesale, **dropping `existing.buyOrderQueueUnits` and `existing.sellOfferQueueUnits` to `null`** when the overlay (e.g., `GuiBazaarMarketSource`, which never parses queue units) leaves them `null`!
     - When `overlayIsFresher == false` (`L62-69`), `existing.copy(...)` never backfills `buyOrderQueueUnits`/`sellOfferQueueUnits` from `overlayQuote` either.
   - **Fix for v2:** Add per-quote `capturedAtEpochMs: Long` (or `quoteTimestamps`) on `BazaarQuote`/`MarketSnapshot`, only let GUI overlay prices win when that specific item's GUI quote is newer (or within e.g. `<= 60s` of `apiQuote`), and coalesce non-null `buyOrderQueueUnits` / `sellOfferQueueUnits` / book depth levels across both quotes.

---

## 3. What `BazaarOrderTracker.kt` Currently Tracks vs Needed Adaptive Feedback

Inspecting [BazaarOrderTracker.kt](file:///C:/Development/Bazaar%20Flipper/mod/src/main/kotlin/com/bazaarflipper/client/BazaarOrderTracker.kt#L12-L131) in full confirms it currently tracks **only active-order timing and short cancel suppression**:
- **`trackedOrders: LinkedHashMap<String, TrackedOrder>`** (keyed by `"$SIDE:$SLUG"`):
  `TrackedOrder(key, side, itemName, expectedPrice, quantity, placedAtEpochMs)`.
- **`suppressedUntilMs: LinkedHashMap<String, Long>`**:
  `recordCancelled(...)` sets a `cancelSuppressSec` (`30s`) cooldown and **immediately calls `trackedOrders.remove(key)`** (`L65`).
- **`firstSeenAtMs` / `outbidCount` / `cancelCount` / `fillCount` / fill durations:**
  **NONE of these exist yet.**
  - Specifically: `placedAtEpochMs` is wiped on `recordCancelled` (so relisted orders lose original `firstSeenAtMs` / cumulative open time), and pre-existing orders discovered in `Manage Orders` get `placedAtEpochMs = nowMs` (`L99`).
  - There are **no** per-item counters for outbids (`CancelDecision.OUTBID`), stale cancels (`CancelDecision.STALE`), successful fills, or `filledAt - placedAt` fill-duration averages, and **nothing** in `BazaarClientController` or `BazaarAutomationEngine` builds or passes `sessionSlowItemPenalties` / `sessionItemFeedback` into `FlipScorer.analyzeFlips(...)`.
- **Clean wiring path for v2:** Track a per-`itemId` `SessionItemFeedback(outbidCount, staleCancelCount, completedFlipCount, avgBuyFillMs, avgSellFillMs, lastEventEpochMs)` map inside `BazaarOrderTracker` (updating on `recordOrderPlaced`, `shouldCancel` / `recordCancelled`, and `Manage Orders` claim/flip completion) and pass it from `BazaarClientController.recomputeAnalysis()` (`L350-358`) into `FlipScorer`!
