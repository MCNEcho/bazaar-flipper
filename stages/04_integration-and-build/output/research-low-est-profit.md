# Diagnosis: Why Only `16 / 2262` Pass, Niche Items Lead at `~650k/h`, and `Est. 3.0M–7.3M/h`

Verified against [FlipScorer.kt](file:///C:/Development/Bazaar%20Flipper/mod/src/main/kotlin/com/bazaarflipper/engine/FlipScorer.kt), [PurseOptimizer.kt](file:///C:/Development/Bazaar%20Flipper/mod/src/main/kotlin/com/bazaarflipper/engine/PurseOptimizer.kt), [ProfitEstimator.kt](file:///C:/Development/Bazaar%20Flipper/mod/src/main/kotlin/com/bazaarflipper/engine/ProfitEstimator.kt), [HypixelBazaarApiSource.kt](file:///C:/Development/Bazaar%20Flipper/mod/src/main/kotlin/com/bazaarflipper/market/HypixelBazaarApiSource.kt), [ModConfig.kt](file:///C:/Development/Bazaar%20Flipper/mod/src/main/kotlin/com/bazaarflipper/config/ModConfig.kt), live `config.json`, and `debug.log` (`2026-12-26T08:32:27Z` – `08:35:49Z`).

---

## 1. Exact Math on High-Volume Staples (`100M` Purse, `ACTIVE` + `fuckItWeBallMode=true`)

From [PurseOptimizer.kt:40-48](file:///C:/Development/Bazaar%20Flipper/mod/src/main/kotlin/com/bazaarflipper/engine/PurseOptimizer.kt#L40-L48) and [ModConfig.kt:40-50](file:///C:/Development/Bazaar%20Flipper/mod/src/main/kotlin/com/bazaarflipper/config/ModConfig.kt#L40-L50), at a `100M` purse (`TIER_2` = `1%` tax, `maxActiveOrders = 14`, `flipStyle = ACTIVE`, `flipSpeed = NORMAL`):
- `minHourlyVolume = 40.0`, `minMarginPercent = 0.6%`, `minEstimatedProfitPerHour = 200_000.0`
- `estimatedFillShare = 0.18`, `maxOrderBudget = min(50M, 100M * 0.20) = 20M`
- `ACTIVE` limits: `maxSellFillMinutes = 20.0`, `maxRoundTripMinutes = 35.0`, `minSellToBuyRatio = 0.25`

### Exact `FlipScorer.kt` (`L314-441`) Numbers for Real Staples vs Niche Items

> **Why staples get crushed `100x–233x`:**
> 1. `compShare = clamp(1 / (1 + orderCount * 0.25), 0.03, fillShare)` uses **total** `quick_status.buyOrders`/`sellOrders` (`60–150` resting orders across the whole book, NOT `topBuyLevelOrders`/`topSellLevelOrders` near the spread), slashing share down to **`0.03–0.06`**.
> 2. `wallFactor = 1 + min(6.0, (queueUnits / volHr) * 0.20)` uses **`quick_status.buyVolume`/`sellVolume`** ([HypixelBazaarApiSource.kt:67-70](file:///C:/Development/Bazaar%20Flipper/mod/src/main/kotlin/com/bazaarflipper/market/HypixelBazaarApiSource.kt#L67-L70)) — cumulative volume across **every** dead/lowball/overpriced price level on the book (`15k–35k` units = `30–100h` of volume!), hitting the **`7.0x` max wall penalty** even though `+0.1` / `-0.1` undercutting jumps **in front** of the wall!
> 3. **Multiplying** `compShare (0.03–0.06)` by `1 / wallFactor (1/7.0)` shrinks a `400–500/hr` staple down to **`1.5–4.4 units/hr`** (a **112x–233x** deflation!), pushing `estimatedSellFillMinutes > 20m` (`roundTripMinutes > 35m`) and `estimatedProfitPerHour < 200k`!

| Item (Representative `100M` Purse Case) | `buyCompShare` / `sellCompShare` | `buyWallFactor` / `sellWallFactor` | `realisticBuyRatePerHr` / `realisticSellRatePerHr` | `estBuy` / `estSell` / `RT` | `estimatedProfitPerHour` | Outcome (`RejectionReason`) |
|---|---|---|---|---|---|---|
| **Booster Cookie** (prompt inputs: `60/80` orders, `12k/15k` queue, `500/500` vol/h, `88k` net, `qty=1`) | `0.0476` / `0.0625` | `5.80x` (`24h`) / `7.00x` (`30h`) | `4.11/h` / `4.46/h` *(122x cut!)* | `15.4m` / `14.2m` / `29.6m` | **`267,920/h`** *(down 29.5x from `7.92M/h`)* | **PASS** (barely above `200k` & `<35m`; ranked below `~650k/h` niche items!) |
| **Booster Cookie** (deeper book: `100/120` orders, `20k/25k` queue, `500/500`, `88k`, `qty=1`) | `0.0323` / `0.0385` | `7.00x` / `7.00x` | `2.30/h` / `2.75/h` | `26.8m` / `22.6m` / `49.4m` | **`160,361/h`** | **REJECTED:** `SLOW_SELL_LIQUIDITY` + `BELOW_MIN_ESTIMATED_PROFIT_PER_HOUR` |
| **Recombobulator 3000** (`100/120` orders, `30k/35k` queue, `400/400`, `60k`, `qty=1`) | `0.0323` / `0.0385` | `7.00x` / `7.00x` | `1.84/h` / `2.20/h` | `33.3m` / `28.0m` / `61.4m` | **`88,071/h`** | **REJECTED:** `SLOW_SELL_LIQUIDITY` + `BELOW_MIN_ESTIMATED_PROFIT_PER_HOUR` |
| **Kismet Feather** (`70/90` orders, `18k/20k` queue, `250/250`, `70k`, `qty=1`) | `0.0426` / `0.0541` | `7.00x` / `7.00x` | `1.52/h` / `1.93/h` | `40.2m` / `31.8m` / `72.1m` | **`87,489/h`** | **REJECTED:** `SLOW_SELL_LIQUIDITY` + `BELOW_MIN_ESTIMATED_PROFIT_PER_HOUR` |
| **Tarantula Silk** (`60/80` orders, `10k/12k` queue, `120/120`, `60k`, `qty=1`) | `0.0476` / `0.0625` | `7.00x` / `7.00x` | `0.82/h` / `1.07/h` | `74.2m` / `56.8m` / `131.0m` | **`41,212/h`** | **REJECTED:** `SLOW_SELL_LIQUIDITY` + `BELOW_MIN_ESTIMATED_PROFIT_PER_HOUR` |
| **Niche low-order item** (`Broken Radar`/`Figstone`/`Singed Powder`: `~4/4` orders, `~80` queue, `60/60` vol/h, `120k`, `qty=2`) | `0.1800` / `0.1800` | `1.27x` / `1.27x` | `8.53/h` / `8.53/h` | `14.8m` / `14.8m` / `29.6m` | **`728,452/h`** | **PASS** (avoids both penalties → floats to #1!) |

*(Extra detail in `FlipScorer.kt:384-386`: `estimatedProfitPerHour = min(liqBounded, realizedCoinsPerSlotHour * 1.5)`, so for high-price `qty=1` items (`Booster Cookie` `13.1M`), adding the artificial `+0.75m` per-side overhead pushes `RT` up and caps `slotHr * 1.5` even lower than `liqBounded`.)*

---

## 2. How `ProfitEstimator.kt` Produces `Est. 3.0M–7.3M/h` & `Order sl...`

In [ProfitEstimator.kt:39-89](file:///C:/Development/Bazaar%20Flipper/mod/src/main/kotlin/com/bazaarflipper/engine/ProfitEstimator.kt#L39-L89):
1. **Basket selection (`L39-41`):**
   `effectiveSlots = config.effectiveMaxActiveOrders` (`14` in `config.json`), `activeCount = min(14, 16) = 14`, `basket = knownCandidates.take(14)`.
2. **Purse scaling (`L43-44`):**
   With `14` items under `20M` cap (`totalCapital <= 100M`), `purseScale = 1.0`.
3. **Speed & style multipliers (`L53-62`):**
   `rawHourlyProfit = basket.sumOf { it.estimatedProfitPerHour }`.
   With `flipSpeed = NORMAL` (`speedFactor = 0.90`) and `flipStyle = ACTIVE` (`styleFactor = 1.0`):
   `expected = rawHourlyProfit * 0.90`.
4. **Confidence band (`L84-86`):**
   - `conservativeCoinsPerHour = expected * 0.55`
   - `optimisticCoinsPerHour   = expected * 1.35`
   - **Exact match to UI:** If the top `14` of those `16` niche passing items (`~650k/h` top down to `~210k/h` bottom) sum to `rawHourlyProfit ≈ 6.0M/h`:
     - `expected = 6.0M * 0.90 = 5.40M/h`
     - `conservative = 5.40M * 0.55 = 2.97M/h` → **`3.0M/h`**
     - `optimistic   = 5.40M * 1.35 = 7.29M/h` → **`7.3M/h`**
5. **Why `limitingFactor` displays `Order sl...` (`L77-83`):**
   `dailyLimited == false` and `purseScale == 1.0`, while `activeCount (14) < knownCandidates.size (16)`, so `ProfitEstimator` hits `limitingFactor = "Order slots (14)"` (clipped in the UI widget to `"Order sl..."`).

---

## 3. Live `config.json` & Latest `debug.log` State

- **Live `config.json` (`schemaVersion = 5`):**
  - `fuckItWeBallMode = true`, `flipStyle = "ACTIVE"`, `flipSpeed = "NORMAL"`, `bazaarFlipperUpgrade = "TIER_2"` (`28` max Bazaar slots in `ModConfig.kt:14`)
  - **`orders.maxActiveOrders = 14`** (half of the 28 `TIER_2` Bazaar slots!)
  - `dataSource.marketSourceMode = "HYBRID"`, `bazaarApiPollIntervalSec = 15`
  - `orders.maxSingleItemPursePercent = 25.0`, `filters.budgetFractionOfPurse = 0.2`
- **Latest `debug.log` (`2026-12-26T08:32:27Z` – `08:35:49Z`, 42 lines):**
  - Clean `HYBRID` 15s Bazaar API syncs (`2262 products`) + `08:33:43` settings save (`schema=5, src=HYBRID`). *(Note: `08:32:27` `[init]` logged `tax=NONE` before `config.json` tax tier or check startup log timing.)*
  - No `AUTO_FLIP` run was started in this short session; only manual claim (`1x Rough Amethyst Gemstone`) and manual cancel/relist of pre-existing `4x Flawless Peridot Gemstone` and `2x Flawless Aquamarine Gemstone` sell offers.

---

## 4. Root Summary (Why Fixable in `FlipScorer.kt` & `PurseOptimizer.kt`)

1. **`compShare` (`0.25 * totalOrderCount` down to `0.03`) + `wallFactor` (`0.20 * totalBookVolume/volHr` up to `7.0x`) double-count and misuse whole-book totals** instead of top-of-book active depth (`topBuyLevelUnits`/`topBuyLevelOrders` & `topSellLevelUnits`/`topSellLevelOrders`, which `HypixelBazaarApiSource` already extracts!). Under `+0.1`/`-0.1` undercut, whole-book depth behind the spread does not block our order.
2. **Raising `maxActiveOrders`** (e.g., `TIER_2` supports `28`, `18–24` active concurrent slots instead of `14`) immediately increases multi-slot throughput alongside restoring `Booster Cookie`, `Recombobulator 3000`, `Kismet Feather`, and `Tarantula Silk` back into passing flips!
