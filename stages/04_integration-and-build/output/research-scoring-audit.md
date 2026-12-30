# Audit: `FlipScorer` Ranking Math, `PurseOptimizer` & Slow-vs-Staple Flip Selection

Verified against [FlipScorer.kt](file:///C:/Development/Bazaar%20Flipper/mod/src/main/kotlin/com/bazaarflipper/engine/FlipScorer.kt), [PurseOptimizer.kt](file:///C:/Development/Bazaar%20Flipper/mod/src/main/kotlin/com/bazaarflipper/engine/PurseOptimizer.kt), [CoflnetBazaarSource.kt](file:///C:/Development/Bazaar%20Flipper/mod/src/main/kotlin/com/bazaarflipper/market/CoflnetBazaarSource.kt), [HybridMarketSource.kt](file:///C:/Development/Bazaar%20Flipper/mod/src/main/kotlin/com/bazaarflipper/market/HybridMarketSource.kt), live `config.json`, and `debug.log` (through `2026-12-26T06:11:27Z`).

---

## 1. Exact Mathematical Formulas Currently in `FlipScorer.kt` (`L308–L400`)

Given `entryBuyPrice = buyOrderPrice + 0.1` (`applyUndercut`), `exitSellPrice = sellOfferPrice - 0.1`, `netProfitPerUnit = exitSellPrice * (1 - taxRate) - entryBuyPrice`, `effectiveHourlyVolume = min(buyVolumePerHour, sellVolumePerHour)`:

1. **`recommendedQuantity` (`FlipScorer.kt:308-329`):**
   - `effectiveOrderBudget = min(maxOrderBudgetCoins, livePurse * min(budgetFractionOfPurse, maxSingleItemPursePercent / 100.0))`
   - `budgetCap = floor(effectiveOrderBudget / entryBuyPrice)`
   - `volumeCap = max(1.0, floor(effectiveHourlyVolume * estimatedFillShare))`
   - `recommendedQuantity = min(min(budgetCap, volumeCap), 71_680, invCap)`

2. **`estimatedBuyFillMinutes` / `estimatedSellFillMinutes` (`L340-363`):**
   - `orderQtyForTiming = max(1.0, recommendedQuantity)`
   - `queueFactor_buy  = 1.0 + min(0.5, (buyOrderQueueUnits  / max(1.0, buyVolumePerHour))  * 0.05)` (`1.0` if `null`)
   - `queueFactor_sell = 1.0 + min(0.5, (sellOfferQueueUnits / max(1.0, sellVolumePerHour)) * 0.05)` (`1.0` if `null`)
   - `estimatedBuyFillMinutes  = (orderQtyForTiming / (buyVolumePerHour  / 60.0)) * queueFactor_buy`
   - `estimatedSellFillMinutes = (orderQtyForTiming / (sellVolumePerHour / 60.0)) * queueFactor_sell`

3. **`estimatedProfitPerHour` (`L365-389`):**
   - `estimatedTotalProfit = netProfitPerUnit * recommendedQuantity`
   - `baseProfitPerHour      = netProfitPerUnit * effectiveHourlyVolume * estimatedFillShare`
   - `roundTripProfitPerHour = estimatedTotalProfit * (60.0 / (estimatedBuyFillMinutes + estimatedSellFillMinutes))`
   - `estimatedProfitPerHour = min(baseProfitPerHour, roundTripProfitPerHour)`

4. **`capitalVelocity`, `score`, & Sort Order (`L68-70, L390-399`):**
   - `capitalRequired = entryBuyPrice * recommendedQuantity`
   - `capitalVelocity = max(0.0, estimatedProfitPerHour / capitalRequired)`
   - `penaltyFactor   = (sessionSlowItemPenalties[itemId] ?: 1.0).coerceIn(0.05, 1.0)`
   - `score = estimatedProfitPerHour * (0.5 + 0.5 * min(1.0, capitalVelocity)) * penaltyFactor` (or `netProfitPerUnit * penaltyFactor` if volume unknown)
   - **Sort order:** `score DESC` → `netProfitPerUnit DESC` → `itemId ASC`.

---

## 2. Specific Flaws Letting Slow / Thin / Manipulated Items Beat Fast Staples

### Flaw 1 — `PurseOptimizer` Silently Overrides User's `minHourlyVolume = 100` Down to `5–8/hr`
In live `config.json`, the user set `filters.minHourlyVolume = 100.0` and `minEstimatedProfitPerHour = 2_000_000.0`, **but** `general.fuckItWeBallMode = true` and `flipStyle = "ACTIVE"`.
- [PurseOptimizer.kt:39-67](file:///C:/Development/Bazaar%20Flipper/mod/src/main/kotlin/com/bazaarflipper/engine/PurseOptimizer.kt#L39-L67) **overwrites** `minHourlyVolume` to **`8.0/hr`** (50M–250M purse) or **`5.0/hr`** (>=250M purse), lowers `minMarginPercent` to **`0.4%–0.6%`**, lowers `minEstimatedProfitPerHour` to **`200k–300k/hr`**, and raises `estimatedFillShare` to **`0.18–0.22`**.
- That re-admits slow `8–25/hr` gemstones and fragments that the user explicitly tried to filter out.

### Flaw 2 — `estimatedSellFillMinutes` & `roundTripProfitPerHour` Are Algebraically Self-Defeating
- Because `recommendedQuantity <= effectiveHourlyVolume * fillShare` (`0.18–0.22`) BEFORE computing fill time, whenever `buyVolumePerHour ≈ sellVolumePerHour`:
  - `estimatedSellFillMinutes <= 0.22 * 60 * 1.5 = 19.8 min` (and `16.2 min` at `0.18`) — **so `ACTIVE`'s `maxSellFillMinutes = 25.0` filter (`L420`) can practically NEVER reject a balanced-volume slow item**, even at `3/hr` (`1 unit / (3/60) = 20 min`)!
  - Likewise, `roundTripProfitPerHour = 0.50 * net * vol` is **2.2x–2.8x larger** than `baseProfitPerHour = (0.18..0.22) * net * vol` whenever `buyVol ≈ sellVol`, so `min(baseProfitPerHour, roundTripProfitPerHour)` collapses straight back to **`netProfitPerUnit * effectiveHourlyVolume * fillShare`** — giving zero time-penalty to items whose single fill actually takes an hour!
  - For expensive `qty = 1` items (`Mithril Plate` at `9.56M`, `Flawless Gemstone` at `3M`), `orderQtyForTiming = 1` estimates e.g. `1 / (20/60) = 3 min` per side even if it only trades ~1–2 times per hour in real time!

### Flaw 3 — Order-Book Competition (`buyOrderCount` / `sellOrderCount`) Is Ignored & Queue Penalty Is Tiny
- **`buyOrderCount` and `sellOrderCount` are NEVER used in `score`, `estimatedBuyFillMinutes`, or `estimatedSellFillMinutes`** (only checked against `minOrderCount = 1` at `L429`). An item with `sellOrderCount = 30` competing sellers gets the exact same fill-time & score as one with `sellOrderCount = 2`!
- **`queueFactor` (`* 0.05`, capped at `+50%` = `1.5x`):** Even if `sellOfferQueueUnits` equals **10 hours** of hourly volume (`queue/vol = 10`), `queueFactor` is only `1.5x` instead of `10x`!
- Both `HypixelBazaarApiSource` (`L65-72`) and `CoflnetBazaarSource` (`L67-72`) DO populate `buyOrderCount`, `sellOrderCount`, `buyOrderQueueUnits`, and `sellOfferQueueUnits` (when present in JSON), **but** `HybridMarketSource.mergeSnapshots` (`L55-73`) drops `buyOrderQueueUnits`/`sellOfferQueueUnits` if the overlay is missing them, and `FlipScorer` barely penalizes queue depth and completely ignores order count.

### Flaw 4 — `capitalVelocity` Is Hard-Capped at `1.0`, Flattening Fast Staples
- `L397`: `estimatedProfitPerHour * (0.5 + 0.5 * min(1.0, capitalVelocity))` clamps `capitalVelocity` at `1.0` (`100%/hr`).
- A staple like `Booster Cookie` or `Enchanted Lapis Lazuli Block` turning over capital 5x–20x/hr gets the exact same `1.0` velocity multiplier as a `1.0x/hr` item — and only `1.33x` more multiplier than a `0.5x/hr` slow item (`0.75`).
- Meanwhile, `Booster Cookie` (`qty = 1` due to `~15–20M` budget cap, `~89k` net profit) gets scored purely on `89k * vol * 0.18`, whereas a manipulated/wide-spread `3M` gemstone with `+850k` spread and `20/hr` 7d avg gets `850k * 20 * 0.18 = 3.06M/hr`!

### Flaw 5 — 7-Day Moving Average (`MovingWeek / 168`), Spread Manipulation & Stale Coflnet Overlay
- **`buyMovingWeek / 168`:** Reflects 7-day history, not current hourly velocity, overstating liquidity after a Mayor spike or manipulation buyout.
- **No manipulation / wide-spread penalty in `FlipScorer`:** `maxSpreadRatio = 10.0` allows up to `1,000%` spreads, and `manipulationWarningEnabled` is never applied in `FlipScorer`.
- **`COFLNET` mode stale-price overwrite (`HybridMarketSource.kt:22-23`):** `config.json` uses `marketSourceMode = "COFLNET"` (`10 tags / 60s` = `3.2h` full cycle across `1,917` tags). `HybridMarketSource` merges Hypixel (`every 30s`) with Coflnet using **`preferOverlayPrices = true`**, overwriting 30s-fresh Hypixel prices with stale cached Coflnet snapshots!

### Flaw 6 — `sessionSlowItemPenalties` Is Never Wired (`penaltyFactor == 1.0` Always)
- Searching all of `mod/src/main/kotlin/` confirms `sessionSlowItemPenalties` is never passed by `BazaarClientController` or `BazaarAutomationEngine` — it always defaults to `emptyMap()`, so repeatedly outbid/slow items suffer zero score penalty within a session.

---

## 3. Real Evidence from User's `debug.log` (Fast Staples vs Slow/Stuck Items)

| Item | Real Behavior Observed in `debug.log` | Why `FlipScorer` / Pipeline Misranked It |
|---|---|---|
| **`Booster Cookie`** (Fast staple) | `05:58:48` claimed buy `@ 13.13M` → `05:58:51` listed sell `@ 13.22M` net → **filled in 2s** (`05:58:53`, `+88.9k` realized = `~64M/hr` pace!) | Budget cap forces `qty=1` & `~89k` unit net profit; capped `capitalVelocity` + `baseProfitPerHour` lets wide-spread thin items beat it. |
| **`Flawless Peridot Gemstone`** (Slow/contested) | Bought `04:47:41` (`4x @ 2.99M`) → cancelled/relisted repeatedly for **80+ min** (`04:48:54` → `06:08:44`), margin eroded `3.84M` net total | Large unit spread (`~850k/unit`) × 7d avg volume inflated `baseProfitPerHour`; `PurseOptimizer` lowered `minHourlyVolume` to `5–8/hr`; zero `sellOrderCount` / `sessionSlowItemPenalties` penalty. |
| **`Flawless Aquamarine Gemstone`** (Slow/contested) | Bought `04:48:04` (`2x @ 2.98M`), `05:19:31` (`1x`) → repeatedly undercut/cancelled/relisted `04:49:00` → `06:08:36`, sell total fell `3.56M` → `3.35M` each | Same wide-spread × 7d avg inflation + zero order-competition / queue-ratio penalty. |
| **`Voidgloom Fragment`** (Slow/contested) | Bought `04:47:59` (`2x @ 3.29M`) → sat unsold & undercut from `04:51:19` until `05:37:53` (**46 min**), margin shrank `8.26M` → `7.44M` | Large unit spread beat high-velocity staples (`Recombobulator 3000`, `Booster Cookie`, `Kismet Feather`). |
| **`Mithril Plate`** (`05:38:27`) & **`Tarantula Silk`** (`03:56`, `04:47`, `06:00`) | `Tarantula Silk` (`53x`/`52x`) filled buy slowly / cancelled outbid (`05:19:11`, `06:01:27`); `Mithril Plate` (`1x @ 9.56M`) sat & later cancelled (`05:59:08`) | `qty=1` `Mithril Plate` estimates tiny fill time `(1/(vol/60))` while `1.5%–2%` staples or fast `Kismet Feather` (`7x` filled & sold in `<3m` at `04:48`–`04:51`) got outranked by thin/wide spreads. |
