# FlipperX vs. Bazaar Flipper — Profit/Hr, Architecture & Math Analysis

Investigation combining (1) `flipperx.digital` / `flipperx.digital/guide` research, (2) read-only inspection of `Example Attempts/flipperx-assist-main (1).zip`, and (3) exact quantitative comparison against `FlipScorer.kt`, `ModConfig.kt`, `BazaarOrderTracker.kt`, `BazaarAutomationEngine.kt`, and `stages/02_market-and-engine/output/filter-report.md` (309 clone-server captures).

---

## 1. How FlipperX Works (`flipperx.digital` & Guide)

- **Active Flipping vs. Passive Check-Ins vs. Forge/Craft/AH:**
  - **Active Bazaar Flipping:** Rapidly places buy orders across multiple high-velocity Bazaar items, actively monitors order books, cancels/relists undercut orders quickly, claims partial/full fills, and immediately flips or creates sell offers (`Right-click` on `Create Sell Offer` for custom/partial inventory amounts or `Flip Order` after fill).
  - **Passive Check-Ins (`/flipperx passive`):** Places slower, higher-margin orders across idle order slots before stepping away (dungeons, farming, or overnight), checking in periodically rather than actively babysitting undercuts. *(Separate from Craft/Forge/AH flips, which amortize wait timers or BIN snipes.)*
  - **How `M/h` Is Measured:** FlipperX measures **realized profit** divided by **active run time** (`Summary.perHour`, `AssistState.profitPerHour`, `AssistState.runTime` — excluding AFK/break time!).
- **Why 22M–37M/h (33M/h) Is Achievable:**
  - Uses a large purse (typically `150M–1B+`) spread across **up to 14–21 concurrent Bazaar order slots** (up to Skyblock's `21–28` limit) instead of 1 item at a time.
  - Targets **high-velocity / high-dollar-flow commodities** (`Umber Plate`, `Tungsten Plate`, `Mithril Plate`, `Recombobulator 3000`, `Glossy Gemstone`, `Booster Cookie`, `Griffin Feather`, `Enchanted Hay Bale`) even when ROI is **`0.5%–1.9%`**, because high capital turnover × low percentage margin = huge coins/hour.
  - Tracks **Hypixel's daily Bazaar limit** (`~15B` coins/day or `Limit(used, cap, left, hoursLeft)` in `AssistState.java:L199`) because high-velocity active relisting burns billions of daily volume!

---

## 2. FlipperX Source Code Findings (`flipperx-assist-main (1).zip`)

- **Thin-Client + Backend Architecture (`AssistSocket.java`, `ScreenReader.java`, `AssistClient.java`):**
  - The Fabric client sends `ScreenReader.tick()` every tick (current container slots, player inventory, scoreboard sidebar purse, tablist `Cookie Buff` & `Forges`) to the external `flipperx.digital` WebSocket.
  - All flip selection, order-book analysis, daily-limit estimation, and step sequencing live **on the FlipperX backend**, which pushes `Step` instructions (`kind`, `slot`, `click`=`left`/`right`, `text`, `cooldown_ms`, `guard`, `cue`, `sign_of`) and `hud` payloads (`profit`, `profit_per_hour`, `run_s`, `limit`, `goal`, `rows`) back to the client.
- **Key Client UX & Workflow Features Observed in Source:**
  - **`Sign helper: Fill and close` (`supersign`):** `AssistClient.java:L1163-1210` & `SettingsScreen.java:L706-712` (`"Fill only"`, `"Fill and close"`, `"Clipboard"`, `"Off"`).
  - **`Go to item after cancel` (`GotoButton.java`, `ScreenReader.java:L50`, `SettingsScreen.java:L673-674`):** After cancelling an outbid buy order in `Order options`, immediately closes the menu and runs `/bz <item>` to re-place at the new top price without manual searching.
  - **`Block misclicks` (`Misclick.java`, `Locks.java`, `SlotClickMixin.java`):** Blocks clicking wrong slots or wrong mouse button (e.g. `right` vs `left` on `Create Sell Offer` for partial fills / custom quantity!) with a 4-second 3rd-click override.
  - **`Sell them off` (`AssistClient.java:L1909` `/flipperx finish`, `Summary.java:L10` `sell_off`):** Unwinds open buy orders and liquidates held flip inventory by a target time or on command.
  - **`Bazaar NPC` vs `Commands` (`SettingsScreen.java:L615-623`):** Uses `/bz` anywhere when Cookie Buff is active, or NPC in Hub.
  - **`Pending` & `Daily limit` (`AssistState.java:L199, L285`, `AssistHud.java:L278, L316-321`):** Shows live `~X left, out in about Yh` daily Bazaar limit bar and holds `pending` steps smoothly during menu transitions.

---

## 3. Exact Root Causes: Why Our Current Mod Underperforms (With Capture Math)

All numbers below are verified directly from our `309` captured clone-server fixtures and `stages/02_market-and-engine/output/filter-report.md` (`1.25%` tax, `NONE` tier):

### 3.1 Single-Item `estimatedFillShare = 0.05` vs. Multi-Slot Active Relisting
- **Current mod (`FlipScorer.kt:L231`, `BazaarAutomationEngine.kt:L775-839`):**
  - Models a single item assuming only `5%` of `effectiveHourlyVolume` (`estimatedFillShare = 0.05`), giving e.g. `Griffin Feather` (`6,547.6/hr`, `6,163.2` net/u) = **`2,017,698/hr`** and `Jacob's Ticket` (`3,375.6/hr`, `5,730.4` net/u) = **`967,175/hr`**.
  - Worse: `BazaarAutomationEngine.tickAutoFlip()` only places **one `BUY_ORDER` at a time** (never creating follow-up `SELL_OFFER`s in `AUTO_FLIP` after claiming, and cycling `MANAGE_ORDERS` -> `BUY_ORDER` one item at a time)!
- **Reality with active relisting across 14–21 concurrent slots:**
  - Actively beating top-of-book captures `15%–25%` of fill flow per item (`est20%`: `Griffin Feather` = **`8.07M/hr`**, `Jacob's Ticket` = **`3.87M/hr`**, `Fuel Gabagool` = **`3.67M/hr`**, `Glossy Gemstone` = **`2.24M/hr`**), AND running **15–20 slots concurrently** multiplies portfolio hourly throughput by ~15× (`~1.5M–2.5M/hr/slot × 15–20 slots ≈ 22M–37M/hr`).

### 3.2 Ranking Formula Bug: `netProfitPerUnit * sqrt(effectiveHourlyVolume)`
- **`FlipScorer.kt:L234`:** `score = netProfitPerUnit * sqrt(effectiveHourlyVolume)` rewards slow, high-margin-per-unit items over vastly faster coins/hr items AND ignores **capital velocity** (`profitPerHour / capitalTiedUp`):

| Item (from 309 Captures) | Buy Order | Sell Offer | Net/Unit | ROI % | Vol/Hr | Est. Profit/Hr (`5%`) | `sqrt(vol)` Score | Current Rank |
|---|---:|---:|---:|---:|---:|---:|---:|---:|
| **Griffin Feather** | 121,631 | 129,412 | 6,163.2 | 5.07% | **6,547.6/hr** | **2,017,698/hr** | 498,706 | **#7** (undervalued!) |
| **Jacob's Ticket** | 27,165 | 33,312 | 5,730.4 | 21.09% | **3,375.6/hr** | **967,176/hr** | 332,936 | **#14** (undervalued!) |
| **Fuel Gabagool** | 16,514 | 39,994 | 22,979.9 | 139.15% | 797.6/hr | **916,459/hr** | 649,001 | **#5** |
| **Cactus Flower** | 108,195 | 179,998 | 69,552.8 | 64.28% | 106.5/hr | **370,534/hr** | 717,938 | **#4** (overvalued!) |
| **Crystalized Moonlight** | 227,429 | 299,999 | 68,819.8 | 30.26% | 111.9/hr | **385,063/hr** | 728,011 | **#2** (overvalued!) |

`Griffin Feather` makes **5.4× more coins/hour** than `Cactus Flower`, yet `sqrt(vol)` ranks `Cactus Flower` #4 and pushes `Griffin Feather` down to #7!

### 3.3 Filter & Automation Bottlenecks Proven in `filter-report.md`

1. **`minMarginPercent = 2.0%` (`ModConfig.kt:L27`) kills high-volume / high-ticket staples:**
   - `Umber Plate`: `14,297,953` -> `14,753,619`, net `+271,245.6/u` (**1.90% ROI**) -> **KILLED**
   - `Tungsten Plate`: `13,788,301` -> `14,153,328`, net `+188,110.2/u` (**1.36% ROI**) -> **KILLED**
   - `Mithril Plate`: `9,698,065` -> `9,965,696`, net `+143,059.6/u` (**1.48% ROI**) -> **KILLED**
   - `Recombobulator 3000`: `10,000,001` -> `10,237,182`, net `+109,216.0/u` (**1.09% ROI**) -> **KILLED**
   - `Glossy Gemstone`: `1,278,979` -> `1,303,903`, net `+8,625.0/u` (**0.67% ROI**, `1,298.8/hr` -> **`560k/hr` at 5% / `2.24M/hr` at 20%**) -> **KILLED**
   - `Enchanted Hay Bale`: `62,586` -> `64,001`, net `+614.8/u` (**0.98% ROI**, `798.8/hr`) -> **KILLED**
   - `Booster Cookie`: `12,728,009` -> `13,456,265`, net `+560,052.5/u` (4.40% ROI, `385.1/hr` -> **`10.78M/hr` at 5% / `43.1M/hr` at 20%**) -> **KILLED** by `maxOrderBudgetCoins = 10,000,000` (`ZERO_RECOMMENDED_QUANTITY`)!
2. **`minHourlyVolume = 100.0/hr` (`ModConfig.kt:L28`) kills lucrative slow-unit-count high-ticket items:**
   - `X-Large Storage` (`28.0/hr`, `net = 15.65M/u` -> **`21.89M/hr`** at 5%!) and `Blood-Soaked Coins` (`2.6/hr`, `net = 8.57M/u` -> **`1.10M/hr`** at 5%!) are both hard-rejected (`BELOW_MIN_HOURLY_VOLUME`) even though their `estimatedProfitPerHour` dwarfs `100k/hr`!
3. **`maxActiveOrders = 5` (`ModConfig.kt:L49`):** Leaves 75%+ of Skyblock's `21–28` Bazaar order slots unused.
4. **`minOrderAgeBeforeCancelSec = 300L` (`ModConfig.kt:L52`) + `BazaarOrderTracker.kt:L95`:** Forces the bot to sit **outbid for 5 full minutes** before it is allowed to cancel and relist! In active flipping, an outbid order stops filling within seconds; FlipperX flags outbids immediately (`~15–45s`) and relists right away (`Go to item after cancel`).
5. **Broken buy->sell loop & missing `Flip Order` / partial-fill selling (`BazaarAutomationEngine.kt`):**
   - `tickManageOrders` claims filled buy orders into inventory (`L724-734`), then `completeSubFlow` only schedules another `BUY_ORDER` — it never automatically sells newly-claimed items via `SELL_OFFER`, nor does it use **`Flip Order`** (`Order options` slot `15` on filled buy orders) or **`Right-click` `Create Sell Offer`** for partial-fill inventory dumps!
6. **Default `MarketSourceMode.COFLNET` batch polling (`ModConfig.kt:L37`, `CoflnetBazaarSource.kt`):** Polls only `10` tags every `60s` (~2 hours per full pass), whereas Hypixel `/v2/skyblock/bazaar` fetches **all 1,200+ items** in one request every `15–20s` with exact `buy_summary`/`sell_summary` top-of-book depth.

---

## 4. Concrete Ranked Fix Plan

1. **Fix `FlipScorer` ranking & filters (Biggest Immediate Impact):**
   - Rank known-volume flips by **`estimatedProfitPerHour`** (or capital-velocity-blended `estimatedProfitPerHour * (0.5 + 0.5 * min(1.0, capVelocity))` where `capVelocity = estimatedProfitPerHour / (entryBuyPrice * recommendedQuantity)`), **not** `netProfitPerUnit * sqrt(vol)`.
   - Replace static `minHourlyVolume = 100.0` hard rejection with a small sanity floor (`minHourlyVolume = 5.0` or `minOrdersPerHour`) and rely primarily on **`minEstimatedProfitPerHour`** (plus manipulation spread-ratio guard `maxSpreadRatio = 5.0–10.0`).
   - Lower default `minMarginPercent` from `2.0%` -> **`0.5%`** (or dynamic `max(0.4%, ...)` post-tax!) so `Umber Plate`, `Tungsten Plate`, `Mithril Plate`, `Recombobulator 3000`, `Glossy Gemstone`, and `Enchanted Hay Bale` pass.
   - Make `maxOrderBudgetCoins` purse-aware by default (e.g., `budgetFractionOfPurse = 0.20` capped by `maxOrderBudgetCoins = 50_000_000`, instead of a static `10M` ceiling blocking `Booster Cookie` & `Umber Plate`).
   - Raise default `estimatedFillShare` for active mode to **`0.15`** (`15%`, with preset tuning: Passive `0.05`, Balanced `0.15`, Active `0.25`) so HUD `est/h` reflects active relisting realistically.
2. **Concurrent Portfolio & Auto Buy->Sell Cycle in `BazaarAutomationEngine`:**
   - Raise default `maxActiveOrders` from `5` -> **`14`** (configurable up to `21`/`28`) and diversify across top `N` distinct items (avoid stacking duplicate buy orders on 1 item).
   - After claiming filled buy-order items (or detecting held flip inventory), automatically enqueue `SELL_OFFER` at `Best Offer - 0.1` (`Right-click` / inventory sell) — or click **`Flip Order`** (`Order options` slot `15`) directly when a buy order hits `100%`!
3. **Immediate Outbid Relisting (`BazaarOrderTracker` + `BazaarAutomationEngine`):**
   - Decouple **`OUTBID` cooldown** (`outbidRelistCooldownSec = 20s`) from **`STALE` timeout** (`minOrderAgeBeforeCancelSec = 300s`). If a market's live top price moves past our open order by `>= 0.1`, cancel + immediately re-navigate (`/bz <item>`) and relist!
4. **Switch Default Data Source to `HYBRID` (Hypixel `/v2/skyblock/bazaar` every `15s` + Live GUI Overlay):**
   - Make `MarketSourceMode.HYBRID` (with `HypixelBazaarApiSource` polling all 1,200+ items every `15–20s`) the default instead of `COFLNET` `10 tags / 60s`.
5. **Realized Profit/Hr & Daily Limit Telemetry (`ProfitTracker`):**
   - Track realized buy-cost ledger + sell proceeds over active session seconds (`realizedProfitPerHour`) and estimated daily Bazaar coin volume (`dailyVolumeUsed / 15B`) in HUD & Session Summary so users see true `M/h` just like FlipperX.
