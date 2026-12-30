# Stage 02 High-Throughput Filter Report (309 Captured Bazaar Fixtures)

Generated directly by `GuiBazaarMarketSourceTest` running `GuiBazaarMarketSource` + `FlipScorer.analyzeFlips` over all `309` captured JSON fixtures in chronological order (`session-20261225-055051` → `055615` → `055812`).

## Volume Rule Confirmation

- **Both sides required, lower side governs:** `effectiveHourlyVolume = if (buyVolumePerHour != null && sellVolumePerHour != null) min(buyVolumePerHour, sellVolumePerHour) else null`.
- `buyVolumePerHour` = `insta-sells in 7d / 168.0` (fills buy orders); `sellVolumePerHour` = `insta-buys in 7d / 168.0` (consumes sell offers).
- If either side is missing/`null`, `volumeUnknown = true` and the item is rejected with `UNKNOWN_VOLUME` while `preferKnownVolume = true` (no silent admission into the main ranked list). Unknown-volume items that pass every non-volume check appear separately in **Needs Volume** below.

## Finalized Default `ModConfig` Thresholds

| Setting | Value |
|---|---|
| `bazaarFlipperUpgrade` | `NONE` (`1.25%` tax) |
| `minMarginCoins` | `100.0` |
| `minMarginPercent` | `0.50%` |
| `minHourlyVolume` | `15.0/hr` |
| `preferKnownVolume` | `true` |
| `estimatedFillShare` | `0.15` (`15%` of effective hourly volume) |
| `minEstimatedProfitPerHour` | `100,000.0/hr` |
| `maxOrderBudgetCoins` | `50,000,000.0` |
| `budgetFractionOfPurse` | `0.2` (`20%` of live purse) |
| `maxActiveOrders` | `8` |
| `outbidRelistCooldownSec` | `45s` (decoupled from `300s` stale timeout) |
| `marketSourceMode` | `HYBRID` (`bazaarApiPollIntervalSec=15s`) |
| `maxSpreadRatio` | `1.35x` |
| `minOrderCount` | `1` |
| `applyUndercut` | `true` |
| `maxResults` | `20` |

## Ingestion & Known-vs-Unknown Volume Split

Fixtures ingested: **309** files (**217** screens yielded ≥ 1 parsed quote).

| Metric | Total | Known Volume | Unknown Volume |
|---|---:|---:|---:|
| Distinct normalized `itemId` quotes | 1217 | 298 | 919 |
| Two-sided positive prices | 1193 | 297 | 896 |
| Passed all filters (main ranked pool) | 50 | 50 | 0 |
| Rejected by ≥ 1 filter | 1167 | 248 | 919 |
| Returned in Top `20` | 20 | 20 | 0 |
| Truncated by `maxResults` | 30 | 30 | 0 |
| Listed in **Needs Volume** (passed all non-volume checks) | 331 | 0 | 331 |

## Per-Filter Removal Breakdown

- **Primary removals** = first failing rule per quote (sums to `1167`, matching total rejected).
- **Total matching** = every quote that fails that rule even if it also fails an earlier rule.

| Filter Reason | Description | Primary Removals | Total Matching |
|---|---|---:|---:|
| `BLACKLISTED` | Item is blacklisted in Flip Finder | 0 | 0 |
| `CATEGORY_EXCLUDED` | Item root category not in allowedCategories | 0 | 0 |
| `NOT_FAVORITE` | favoritesOnly enabled and item is not pinned | 0 | 0 |
| `EXCLUDED_GARDEN_MUTATION` | Garden/Greenhouse Mutation excluded while excludeGardenMutations=true | 0 | 0 |
| `EXCLUDED_ESSENCE` | Essence excluded while excludeEssence=true | 0 | 0 |
| `EXCLUDED_UNSTACKABLE` | Unstackable item excluded while excludeUnstackables=true | 0 | 0 |
| `EXCLUDED_ENCHANTED_BOOK` | Enchanted Book excluded while excludeEnchantedBooks=true | 0 | 0 |
| `NOT_IN_BAZAAR_CATALOG` | Item not found in verified /bz menu catalog while requireVerifiedBazaarCatalog=true | 0 | 0 |
| `INVALID_OR_MISSING_PRICE` | Missing, N/A, zero, negative, or non-finite price/value | 24 | 24 |
| `MANIPULATED_SPREAD` | Thin top-of-book order spikes >15% away from level-2 price | 0 | 0 |
| `MANIPULATED_EXCLUDED` | Flagged by ManipulationDetector while excludeManipulatedFlips=true | 0 | 0 |
| `OVERHEATED_SPIKE` | Buy order price spikes above 7d historical median | 0 | 0 |
| `NON_POSITIVE_SPREAD` | Exit sell price <= entry buy price after undercut | 0 | 0 |
| `NON_POSITIVE_NET_PROFIT` | Net profit per unit <= 0 after Bazaar tax | 9 | 9 |
| `BELOW_MIN_MARGIN_COINS` | Net profit per unit below minMarginCoins | 132 | 141 |
| `BELOW_MIN_MARGIN_PERCENT` | Net ROI % below minMarginPercent | 2 | 15 |
| `UNKNOWN_VOLUME` | Hourly volume missing/unknown; excluded from main list while preferKnownVolume=true | 772 | 919 |
| `BELOW_MIN_HOURLY_VOLUME` | Known effective hourly volume below minHourlyVolume | 155 | 156 |
| `SLOW_SELL_LIQUIDITY` | Sell-offer liquidity too slow (Sell Trap) or exceeds FlipStyle fill-time/round-trip limit | 11 | 168 |
| `BELOW_MIN_ESTIMATED_PROFIT_PER_HOUR` | Estimated profit/hr below minEstimatedProfitPerHour | 42 | 180 |
| `BELOW_MIN_ESTIMATED_TOTAL_PROFIT` | Estimated profit per order below minEstimatedTotalProfitCoins | 0 | 0 |
| `EXCEEDS_MAX_SPREAD_RATIO` | Sell-offer / buy-order ratio exceeds maxSpreadRatio | 20 | 703 |
| `EXCEEDS_MAX_PRICE_PER_ITEM` | Entry buy price exceeds maxPricePerItem | 0 | 0 |
| `BELOW_MIN_ORDER_COUNT` | Active buy or sell order count below minOrderCount | 0 | 23 |
| `ZERO_RECOMMENDED_QUANTITY` | Recommended order quantity <= 0 (budget too small) | 0 | 14 |
| `MAX_RESULTS_TRUNCATION` | Passed all filters, ranked below top 20 | 30 | 30 |

## Known-Volume `Est. Profit/Hr` Distribution & Default Proposal

Sweeping `minEstimatedProfitPerHour` with `estimatedFillShare = 0.15` (all other defaults held constant):

| `minEstimatedProfitPerHour` (coins/hr) | Known-Volume Passing Items |
|---:|---:|
| 0 | 56 |
| 50,000 | 56 |
| 100,000 | 50 |
| 250,000 | 35 |
| 500,000 | 26 |
| 1,000,000 | 17 |

**Data-backed default proposal:**
- Out of `298` known-volume items, `56` pass all non-profit/hr checks (`minMarginCoins=100`, `minMarginPercent=0.50%`, `minHourlyVolume=15.0/hr`, `maxSpreadRatio=1.35x`, `maxOrderBudgetCoins=50,000,000`).
- With active relisting (`estimatedFillShare = 0.15`) and **`minEstimatedProfitPerHour = 100,000`**, **50** known-volume items pass (vs `35` at `250k/hr` and `26` at `500k/hr`), capturing high-velocity low-ROI staples alongside high-ticket flips.
- Ranking uses `estimatedProfitPerHour * (0.5 + 0.5 * min(1.0, capitalVelocity))` where `capitalVelocity = estimatedProfitPerHour / capitalRequired`.

## Projected 8-Slot Portfolio Throughput

- Active concurrent slots modeled: **8** (configured `maxActiveOrders = 8`, diversified across distinct items)
- Projected portfolio profit/hr at `15%` fill share: **35.41M/h** (`35,406,056` coins/hr)
- Total capital required across 8 slots: **200.91M** (`200,913,049` coins)

## New Top 20 Accepted Flips (Known Volume Only)

| Rank | Item | `itemId` | Buy Order | Sell Offer | Net/Unit | ROI % | Vol/Hr | Qty | Capital Req | Velocity | Est. Profit/Hr | Score |
|---:|---|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| 1 | Booster Cookie | `BOOSTER_COOKIE` | 12,728,009.0 | 13,456,265.0 | 560,052.5 | 4.40% | 385.1/hr | 3 | 38,184,027 | 0.48x/h | 18,428,479.2 | 30,148,737.1 |
| 2 | Griffin Feather | `GRIFFIN_FEATHER` | 121,631.0 | 129,412.0 | 6,163.2 | 5.07% | 6,547.6/hr | 283 | 34,421,601 | 0.10x/h | 3,359,789.2 | 5,527,085.0 |
| 3 | Hypergolic Gabagool | `HYPERGOLIC_GABAGOOL` | 5,200,012.0 | 5,594,682.0 | 324,736.3 | 6.24% | 70.8/hr | 5 | 26,000,061 | 0.12x/h | 3,130,325.1 | 5,095,197.3 |
| 4 | Voidgloom Fragment | `VOIDGLOOM_FRAGMENT` | 3,068,150.0 | 3,587,425.0 | 474,432.0 | 15.46% | 41.7/hr | 3 | 9,204,450 | 0.34x/h | 3,138,128.1 | 5,007,851.7 |
| 5 | Wither Essence | `WITHER_ESSENCE` | 1,792.2 | 1,949.6 | 132.8 | 7.41% | 238,690.5/hr | 10024 | 17,966,015 | 0.14x/h | 2,549,806.8 | 4,027,995.1 |
| 6 | Jacob's Ticket | `JACOBS_TICKET` | 27,165.4 | 33,312.2 | 5,730.2 | 21.09% | 3,375.6/hr | 155 | 4,210,653 | 0.41x/h | 1,710,353.6 | 2,536,420.0 |
| 7 | Stock of Stonks | `STOCK_OF_STONKS` | 3,507,676.0 | 3,679,002.0 | 125,338.3 | 3.57% | 95.8/hr | 6 | 21,046,057 | 0.07x/h | 1,485,147.0 | 2,144,226.5 |
| 8 | Glossy Gemstone | `GLOSSY_GEMSTONE` | 1,278,979.0 | 1,303,903.0 | 8,625.0 | 0.67% | 1,298.8/hr | 39 | 49,880,185 | 0.03x/h | 1,604,027.3 | 2,022,994.0 |
| 9 | Ice Essence | `ICE_ESSENCE` | 889.7 | 1,058.0 | 154.9 | 17.41% | 117,261.9/hr | 4699 | 4,181,170 | 0.33x/h | 1,393,820.2 | 2,001,665.0 |
| 10 | Fossil Essence | `FOSSIL_ESSENCE` | 1,426.6 | 1,579.7 | 133.2 | 9.33% | 103,571.4/hr | 4982 | 7,107,819 | 0.18x/h | 1,270,319.6 | 1,796,863.4 |
| 11 | Pumpkin Guts | `PUMPKIN_GUTS` | 450,004.0 | 562,221.0 | 105,189.0 | 23.38% | 144.0/hr | 5 | 2,250,021 | 0.50x/h | 1,135,704.0 | 1,545,690.2 |
| 12 | Safari Essence | `SAFARI_ESSENCE` | 2,102.6 | 2,312.6 | 180.9 | 8.60% | 63,690.5/hr | 3211 | 6,751,770 | 0.16x/h | 1,112,504.5 | 1,539,440.6 |
| 13 | Chili Pepper | `CHILI_PEPPER` | 164,267.0 | 171,866.0 | 5,450.5 | 3.32% | 2,007.7/hr | 106 | 17,412,313 | 0.06x/h | 1,109,257.4 | 1,533,581.5 |
| 14 | Extremely Real Shuriken | `EXTREMELY_REAL_SHURIKEN` | 70,248.0 | 77,110.0 | 5,897.9 | 8.40% | 1,657.1/hr | 94 | 6,603,321 | 0.16x/h | 1,047,182.8 | 1,437,840.0 |
| 15 | Great White Shark Tooth | `GREAT_WHITE_SHARK_TOOTH` | 4,777,091.0 | 5,289,998.0 | 446,781.8 | 9.35% | 17.3/hr | 1 | 4,777,091 | 0.22x/h | 1,074,032.8 | 1,422,053.8 |
| 16 | Wither Blood | `WITHER_BLOOD` | 1,201,036.0 | 1,470,095.0 | 250,682.6 | 20.87% | 32.1/hr | 2 | 2,402,072 | 0.42x/h | 1,020,579.7 | 1,377,878.1 |
| 17 | Purple Candy | `PURPLE_CANDY` | 11,724.0 | 12,685.0 | 802.2 | 6.84% | 13,095.2/hr | 567 | 6,647,565 | 0.15x/h | 1,004,433.2 | 1,333,956.8 |
| 18 | Cane Knot | `CANE_KNOT` | 317,270.0 | 386,631.0 | 64,527.9 | 20.34% | 126.2/hr | 6 | 1,903,621 | 0.43x/h | 812,287.6 | 1,049,535.2 |
| 19 | Jaderald | `JADERALD` | 953,347.0 | 1,039,041.0 | 72,705.8 | 7.63% | 74.4/hr | 5 | 4,766,736 | 0.15x/h | 722,574.7 | 923,577.7 |
| 20 | Dragon Essence | `DRAGON_ESSENCE` | 4,792.7 | 5,172.0 | 314.5 | 6.56% | 25,595.2/hr | 1181 | 5,660,297 | 0.13x/h | 711,499.8 | 912,762.0 |

## Needs Volume (331 unknown-volume items passing all non-volume checks)

Excluded from the main ranked list while `preferKnownVolume = true`. Ranked by `netProfitPerUnit` DESC, `itemId` ASC. Showing top 20 of 331:

| Rank | Item | `itemId` | Buy Order | Sell Offer | Net/Unit | ROI % | Qty | Est. Total Profit |
|---:|---|---|---:|---:|---:|---:|---:|---:|
| 1 | Cleave 6 | `CLEAVE_6` | 35,000,004.0 | 43,099,997.0 | 7,561,242.8 | 21.60% | 1 | 7,561,242.8 |
| 2 | The Art of War | `THE_ART_OF_WAR` | 19,273,006.0 | 25,000,000.0 | 5,414,493.8 | 28.09% | 2 | 10,828,987.6 |
| 3 | Hotspot Water Orb | `HOTSPOT_WATER_ORB` | 36,921,383.0 | 42,771,967.0 | 5,315,934.2 | 14.40% | 1 | 5,315,934.2 |
| 4 | Counter-Strike 5 | `COUNTER_STRIKE_5` | 19,322,861.0 | 24,190,484.0 | 4,565,241.8 | 23.63% | 2 | 9,130,483.5 |
| 5 | Third Master Star | `THIRD_MASTER_STAR` | 31,628,745.0 | 36,096,264.0 | 4,016,315.5 | 12.70% | 1 | 4,016,315.5 |
| 6 | Null Blade | `NULL_BLADE` | 24,757,013.0 | 28,899,993.0 | 3,781,729.9 | 15.28% | 2 | 7,563,459.8 |
| 7 | Perfect Plate | `PERFECT_PLATE` | 37,441,722.0 | 41,399,999.0 | 3,440,776.8 | 9.19% | 1 | 3,440,776.8 |
| 8 | Diamond Lotus | `DIAMOND_LOTUS` | 12,000,000.0 | 15,440,997.0 | 3,247,984.3 | 27.07% | 4 | 12,991,937.4 |
| 9 | Execute 6 | `EXECUTE_6` | 26,538,648.0 | 30,105,544.0 | 3,190,576.5 | 12.02% | 1 | 3,190,576.5 |
| 10 | The Art of Peace | `THE_ART_OF_PEACE` | 48,000,000.0 | 51,499,981.0 | 2,856,231.0 | 5.95% | 1 | 2,856,231.0 |
| 11 | Molthorn Shard | `MOLTHORN_SHARD` | 8,556,827.0 | 10,624,976.0 | 1,935,336.6 | 22.62% | 5 | 9,676,683.0 |
| 12 | Fourth Master Star | `FOURTH_MASTER_STAR` | 49,263,250.0 | 51,699,983.0 | 1,790,483.0 | 3.63% | 1 | 1,790,483.0 |
| 13 | Tessellated Ender Pearl | `TESSELLATED_ENDER_PEARL` | 6,357,532.0 | 7,926,102.0 | 1,469,493.5 | 23.11% | 7 | 10,286,454.7 |
| 14 | Gravity 6 | `GRAVITY_6` | 4,513,646.0 | 5,922,170.0 | 1,334,496.7 | 29.57% | 11 | 14,679,463.4 |
| 15 | Toxophilite 1 | `TOXOPHILITE_1` | 4,295,276.0 | 5,599,986.0 | 1,234,710.0 | 28.75% | 11 | 13,581,809.7 |
| 16 | Diamond Magmafish | `DIAMOND_MAGMAFISH` | 5,582,404.0 | 6,858,240.0 | 1,190,107.8 | 21.32% | 8 | 9,520,862.4 |
| 17 | Expertise 1 | `EXPERTISE_1` | 4,286,221.0 | 5,500,000.0 | 1,145,028.8 | 26.71% | 11 | 12,595,316.8 |
| 18 | First Master Star | `FIRST_MASTER_STAR` | 13,615,279.0 | 14,783,598.0 | 983,523.8 | 7.22% | 3 | 2,950,571.5 |
| 19 | Cultivating 1 | `CULTIVATING_1` | 4,400,002.0 | 5,449,234.0 | 981,116.4 | 22.30% | 11 | 10,792,280.1 |
| 20 | Absorb 1 | `ABSORB_1` | 4,424,577.0 | 5,363,940.0 | 872,313.6 | 19.72% | 11 | 9,595,449.1 |

## Notable Removed Items by Primary Filter

### `BLACKLISTED` (0 primary, 0 total matching)

_None._

### `CATEGORY_EXCLUDED` (0 primary, 0 total matching)

_None._

### `NOT_FAVORITE` (0 primary, 0 total matching)

_None._

### `EXCLUDED_GARDEN_MUTATION` (0 primary, 0 total matching)

_None._

### `EXCLUDED_ESSENCE` (0 primary, 0 total matching)

_None._

### `EXCLUDED_UNSTACKABLE` (0 primary, 0 total matching)

_None._

### `EXCLUDED_ENCHANTED_BOOK` (0 primary, 0 total matching)

_None._

### `NOT_IN_BAZAAR_CATALOG` (0 primary, 0 total matching)

_None._

### `INVALID_OR_MISSING_PRICE` (24 primary, 24 total matching)

| Item | Buy Order | Sell Offer | Net/Unit | ROI % | Ratio | Vol/Hr | Est. Profit/Hr | Orders (B/S) | Also Failed |
|---|---:|---:|---:|---:|---:|---:|---:|---|---|
| Basic Bait | 0.0 | 18.6 | N/A | N/A | N/A | unknown | N/A | 0/1 | `UNKNOWN_VOLUME`, `BELOW_MIN_ORDER_COUNT` |
| Blessing 6 | 0.0 | 7,861.4 | N/A | N/A | N/A | unknown | N/A | 0/1 | `UNKNOWN_VOLUME`, `BELOW_MIN_ORDER_COUNT` |
| Box of Common Bait | 0.0 | 7,674.8 | N/A | N/A | N/A | unknown | N/A | 0/1 | `UNKNOWN_VOLUME`, `BELOW_MIN_ORDER_COUNT` |
| Corrupted Fragment | 0.0 | 0.1 | N/A | N/A | N/A | unknown | N/A | 0/1 | `UNKNOWN_VOLUME`, `BELOW_MIN_ORDER_COUNT` |
| Dwarven Treasure | 0.0 | 2,999.8 | N/A | N/A | N/A | unknown | N/A | 0/16 | `UNKNOWN_VOLUME`, `BELOW_MIN_ORDER_COUNT` |
| Enchanted Bone Meal | 0.0 | 1.4 | N/A | N/A | N/A | unknown | N/A | 0/1 | `UNKNOWN_VOLUME`, `BELOW_MIN_ORDER_COUNT` |
| End Stone Geode | 0.0 | 481.1 | N/A | N/A | N/A | unknown | N/A | 0/143 | `UNKNOWN_VOLUME`, `BELOW_MIN_ORDER_COUNT` |
| Geometric Oddity | 220,001.0 | 0.0 | N/A | N/A | N/A | unknown | N/A | 5/0 | `UNKNOWN_VOLUME`, `BELOW_MIN_ORDER_COUNT` |
| Gravel | 0.0 | 2.0 | N/A | N/A | N/A | unknown | N/A | 0/1 | `UNKNOWN_VOLUME`, `BELOW_MIN_ORDER_COUNT` |
| Horns of Torment | 284,553.0 | 0.0 | N/A | N/A | N/A | unknown | N/A | 46/0 | `UNKNOWN_VOLUME`, `BELOW_MIN_ORDER_COUNT` |
| Horn of Taurus | 353.4 | 0.0 | N/A | N/A | N/A | unknown | N/A | 1/0 | `UNKNOWN_VOLUME`, `BELOW_MIN_ORDER_COUNT` |
| Ice | 0.0 | 6.5 | N/A | N/A | N/A | unknown | N/A | 0/1 | `UNKNOWN_VOLUME`, `BELOW_MIN_ORDER_COUNT` |
| Lapis Crystal | 0.0 | 44.6 | N/A | N/A | N/A | unknown | N/A | 0/9 | `UNKNOWN_VOLUME`, `BELOW_MIN_ORDER_COUNT` |
| Magnet 6 | 0.0 | 11,889.0 | N/A | N/A | N/A | unknown | N/A | 0/1 | `UNKNOWN_VOLUME`, `BELOW_MIN_ORDER_COUNT` |
| Moil Log | 0.0 | 0.0 | N/A | N/A | N/A | unknown | N/A | 0/0 | `UNKNOWN_VOLUME`, `BELOW_MIN_ORDER_COUNT` |
| Moogma Pelt | 7.1 | 0.0 | N/A | N/A | N/A | unknown | N/A | 1/0 | `UNKNOWN_VOLUME`, `BELOW_MIN_ORDER_COUNT` |
| Netherrack | 0.0 | 5.9 | N/A | N/A | N/A | unknown | N/A | 0/1 | `UNKNOWN_VOLUME`, `BELOW_MIN_ORDER_COUNT` |
| Obsidian | 0.0 | 49.7 | N/A | N/A | N/A | unknown | N/A | 0/1 | `UNKNOWN_VOLUME`, `BELOW_MIN_ORDER_COUNT` |
| Premium Flesh | 0.0 | 0.1 | N/A | N/A | N/A | unknown | N/A | 0/11 | `UNKNOWN_VOLUME`, `BELOW_MIN_ORDER_COUNT` |
| Rare Diamond | 0.0 | 114.6 | N/A | N/A | N/A | unknown | N/A | 0/133 | `UNKNOWN_VOLUME`, `BELOW_MIN_ORDER_COUNT` |
| Slimerald | 0.0 | 8,900.0 | N/A | N/A | N/A | unknown | N/A | 0/24 | `UNKNOWN_VOLUME`, `BELOW_MIN_ORDER_COUNT` |
| Snowball | 0.0 | 0.2 | N/A | N/A | N/A | unknown | N/A | 0/1 | `UNKNOWN_VOLUME`, `BELOW_MIN_ORDER_COUNT` |
| Thorny Vines | 36,524.0 | 0.0 | N/A | N/A | N/A | 0.1/hr | N/A | 50/5 | `BELOW_MIN_HOURLY_VOLUME` |
| Toad Shard | 20,356.0 | 0.0 | N/A | N/A | N/A | unknown | N/A | 1/0 | `UNKNOWN_VOLUME`, `BELOW_MIN_ORDER_COUNT` |

### `MANIPULATED_SPREAD` (0 primary, 0 total matching)

_None._

### `MANIPULATED_EXCLUDED` (0 primary, 0 total matching)

_None._

### `OVERHEATED_SPIKE` (0 primary, 0 total matching)

_None._

### `NON_POSITIVE_SPREAD` (0 primary, 0 total matching)

_None._

### `NON_POSITIVE_NET_PROFIT` (9 primary, 9 total matching)

| Item | Buy Order | Sell Offer | Net/Unit | ROI % | Ratio | Vol/Hr | Est. Profit/Hr | Orders (B/S) | Also Failed |
|---|---:|---:|---:|---:|---:|---:|---:|---|---|
| Enchanted Ender Pearl | 491.9 | 497.0 | -1.3 | -0.27% | 1.01x | unknown | N/A | 1/1 | `BELOW_MIN_MARGIN_COINS`, `BELOW_MIN_MARGIN_PERCENT`, `UNKNOWN_VOLUME` |
| Enchanted Helix Log | 3,220.7 | 3,247.5 | -14.0 | -0.43% | 1.01x | unknown | N/A | 1/1 | `BELOW_MIN_MARGIN_COINS`, `BELOW_MIN_MARGIN_PERCENT`, `UNKNOWN_VOLUME` |
| Enchanted Fig Log | 2,720.5 | 2,737.1 | -17.8 | -0.65% | 1.01x | unknown | N/A | 1/1 | `BELOW_MIN_MARGIN_COINS`, `BELOW_MIN_MARGIN_PERCENT`, `UNKNOWN_VOLUME` |
| Enchanted Diamond Block | 202,376.0 | 204,900.0 | -37.4 | -0.02% | 1.01x | unknown | N/A | 1/1 | `BELOW_MIN_MARGIN_COINS`, `BELOW_MIN_MARGIN_PERCENT`, `UNKNOWN_VOLUME` |
| Enchanted Slime Block | 125,506.0 | 127,021.0 | -73.0 | -0.06% | 1.01x | unknown | N/A | 1/1 | `BELOW_MIN_MARGIN_COINS`, `BELOW_MIN_MARGIN_PERCENT`, `UNKNOWN_VOLUME` |
| FTX 3070 | 37,787.0 | 37,941.0 | -320.5 | -0.85% | 1.00x | unknown | N/A | 1/1 | `BELOW_MIN_MARGIN_COINS`, `BELOW_MIN_MARGIN_PERCENT`, `UNKNOWN_VOLUME` |
| Enchanted Cooked Salmon | 253,000.0 | 255,667.0 | -529.0 | -0.21% | 1.01x | unknown | N/A | 1/1 | `BELOW_MIN_MARGIN_COINS`, `BELOW_MIN_MARGIN_PERCENT`, `UNKNOWN_VOLUME` |
| Wither Catalyst | 1,963,580.0 | 1,985,079.0 | -3,314.7 | -0.17% | 1.01x | unknown | N/A | 1/1 | `BELOW_MIN_MARGIN_COINS`, `BELOW_MIN_MARGIN_PERCENT`, `UNKNOWN_VOLUME` |
| Skeleton Key | 41,000,000.0 | 41,447,747.0 | -70,350.0 | -0.17% | 1.01x | unknown | N/A | 1/1 | `BELOW_MIN_MARGIN_COINS`, `BELOW_MIN_MARGIN_PERCENT`, `UNKNOWN_VOLUME` |

### `BELOW_MIN_MARGIN_COINS` (132 primary, 141 total matching)

Showing top 15 of 132 primary removals (highest-margin/notable first):

| Item | Buy Order | Sell Offer | Net/Unit | ROI % | Ratio | Vol/Hr | Est. Profit/Hr | Orders (B/S) | Also Failed |
|---|---:|---:|---:|---:|---:|---:|---:|---|---|
| Ink Sac | 73.0 | 173.6 | 98.2 | 134.38% | 2.38x | unknown | N/A | 1/1 | `UNKNOWN_VOLUME`, `EXCEEDS_MAX_SPREAD_RATIO` |
| Soul String | 2,402.4 | 2,531.8 | 97.6 | 4.06% | 1.05x | unknown | N/A | 1/1 | `UNKNOWN_VOLUME` |
| Tarantula Web | 855.1 | 963.2 | 95.9 | 11.21% | 1.13x | unknown | N/A | 1/1 | `UNKNOWN_VOLUME` |
| Enchanted Rotten Flesh | 591.4 | 693.3 | 93.0 | 15.73% | 1.17x | unknown | N/A | 1/1 | `UNKNOWN_VOLUME` |
| Crude Gabagool | 506.0 | 606.8 | 93.0 | 18.38% | 1.20x | 4,213.1/hr | 41,987.8 | 359/305 | `SLOW_SELL_LIQUIDITY`, `BELOW_MIN_ESTIMATED_PROFIT_PER_HOUR` |
| Lotus | 76.9 | 171.3 | 92.1 | 119.56% | 2.23x | unknown | N/A | 1/1 | `UNKNOWN_VOLUME`, `EXCEEDS_MAX_SPREAD_RATIO` |
| Enchanted Raw Beef | 606.5 | 707.6 | 92.1 | 15.18% | 1.17x | unknown | N/A | 1/1 | `UNKNOWN_VOLUME` |
| Glowstone Dust | 5.1 | 97.7 | 91.2 | 1753.46% | 19.16x | unknown | N/A | 1/1 | `UNKNOWN_VOLUME`, `EXCEEDS_MAX_SPREAD_RATIO` |
| Pyroclastic Scale | 20.3 | 110.0 | 88.1 | 431.99% | 5.42x | unknown | N/A | 1/1 | `UNKNOWN_VOLUME`, `EXCEEDS_MAX_SPREAD_RATIO` |
| Dark Oak Log | 1.5 | 88.9 | 86.1 | 5380.63% | 59.27x | unknown | N/A | 1/1 | `UNKNOWN_VOLUME`, `EXCEEDS_MAX_SPREAD_RATIO` |
| Mangrove Log | 14.1 | 99.6 | 84.1 | 591.95% | 7.06x | unknown | N/A | 1/1 | `UNKNOWN_VOLUME`, `EXCEEDS_MAX_SPREAD_RATIO` |
| Shark Fin | 122.1 | 208.2 | 83.3 | 68.17% | 1.71x | 244.0/hr | 798.8 | 23/896 | `SLOW_SELL_LIQUIDITY`, `BELOW_MIN_ESTIMATED_PROFIT_PER_HOUR`, `EXCEEDS_MAX_SPREAD_RATIO` |
| Enchanted Rabbit Foot | 687.4 | 780.4 | 83.0 | 12.08% | 1.14x | unknown | N/A | 1/1 | `UNKNOWN_VOLUME` |
| Enchanted Mithril | 2,110.2 | 2,220.3 | 82.1 | 3.89% | 1.05x | unknown | N/A | 1/1 | `UNKNOWN_VOLUME` |
| Enchanted Rabbit Hide | 702.3 | 792.1 | 79.7 | 11.35% | 1.13x | unknown | N/A | 1/1 | `UNKNOWN_VOLUME` |

### `BELOW_MIN_MARGIN_PERCENT` (2 primary, 15 total matching)

| Item | Buy Order | Sell Offer | Net/Unit | ROI % | Ratio | Vol/Hr | Est. Profit/Hr | Orders (B/S) | Also Failed |
|---|---:|---:|---:|---:|---:|---:|---:|---|---|
| Enchanted Sulphur Cube | 250,011.0 | 254,072.0 | 884.9 | 0.35% | 1.02x | unknown | N/A | 1/1 | `UNKNOWN_VOLUME` |
| Very Crude Gabagool | 88,611.0 | 90,172.0 | 433.7 | 0.49% | 1.02x | 5,952.4/hr | 209,415.9 | 14/1500 | - |

### `UNKNOWN_VOLUME` (772 primary, 919 total matching)

Showing top 15 of 772 primary removals (highest-margin/notable first):

| Item | Buy Order | Sell Offer | Net/Unit | ROI % | Ratio | Vol/Hr | Est. Profit/Hr | Orders (B/S) | Also Failed |
|---|---:|---:|---:|---:|---:|---:|---:|---|---|
| Cubism 6 | 85,212,993.0 | 105,000,000.0 | 18,474,506.8 | 21.68% | 1.23x | unknown | N/A | 1/1 | `ZERO_RECOMMENDED_QUANTITY` |
| Triple-Strike 5 | 63,005,008.0 | 80,996,142.0 | 16,978,682.0 | 26.95% | 1.29x | unknown | N/A | 1/1 | `ZERO_RECOMMENDED_QUANTITY` |
| Jalapeno Book | 23,932,117.0 | 40,282,309.0 | 15,846,662.9 | 66.22% | 1.68x | unknown | N/A | 1/1 | `EXCEEDS_MAX_SPREAD_RATIO` |
| Reinforced Netting | 29,379,278.0 | 43,437,928.0 | 13,515,675.7 | 46.00% | 1.48x | unknown | N/A | 1/1 | `EXCEEDS_MAX_SPREAD_RATIO` |
| Titanoboa Shed | 58,000,000.0 | 69,997,989.0 | 11,123,013.9 | 19.18% | 1.21x | unknown | N/A | 1/1 | `ZERO_RECOMMENDED_QUANTITY` |
| First Strike 5 | 96,592,748.0 | 108,373,678.0 | 10,426,258.8 | 10.79% | 1.12x | unknown | N/A | 1/1 | `ZERO_RECOMMENDED_QUANTITY` |
| Cleave 6 | 35,000,004.0 | 43,099,997.0 | 7,561,242.8 | 21.60% | 1.23x | unknown | N/A | 1/1 | - |
| Winter Water Orb | 6,832,153.0 | 13,599,900.0 | 6,597,748.1 | 96.57% | 1.99x | unknown | N/A | 1/1 | `EXCEEDS_MAX_SPREAD_RATIO` |
| Shadow Warp | 170,000,000.0 | 178,799,998.0 | 6,564,997.8 | 3.86% | 1.05x | unknown | N/A | 1/1 | `ZERO_RECOMMENDED_QUANTITY` |
| Snipe 4 | 52,975,912.0 | 60,000,000.0 | 6,274,087.8 | 11.84% | 1.13x | unknown | N/A | 1/1 | `ZERO_RECOMMENDED_QUANTITY` |
| Implosion | 175,000,002.0 | 183,178,727.0 | 5,888,990.7 | 3.37% | 1.05x | unknown | N/A | 1/1 | `ZERO_RECOMMENDED_QUANTITY` |
| The Art of War | 19,273,006.0 | 25,000,000.0 | 5,414,493.8 | 28.09% | 1.30x | unknown | N/A | 1/1 | - |
| Hotspot Water Orb | 36,921,383.0 | 42,771,967.0 | 5,315,934.2 | 14.40% | 1.16x | unknown | N/A | 1/1 | - |
| Bayou Water Orb | 7,300,003.0 | 12,220,230.0 | 4,767,473.9 | 65.31% | 1.67x | unknown | N/A | 1/1 | `EXCEEDS_MAX_SPREAD_RATIO` |
| Lotus Water Orb | 11,239,782.0 | 16,022,318.0 | 4,582,256.8 | 40.77% | 1.43x | unknown | N/A | 1/1 | `EXCEEDS_MAX_SPREAD_RATIO` |

### `BELOW_MIN_HOURLY_VOLUME` (155 primary, 156 total matching)

Showing top 15 of 155 primary removals (highest-margin/notable first):

| Item | Buy Order | Sell Offer | Net/Unit | ROI % | Ratio | Vol/Hr | Est. Profit/Hr | Orders (B/S) | Also Failed |
|---|---:|---:|---:|---:|---:|---:|---:|---|---|
| Shriveled Cornea | 50,223,260.0 | 75,591,305.0 | 24,423,153.5 | 48.63% | 1.51x | 0.2/hr | 0.0 | 34/113 | `SLOW_SELL_LIQUIDITY`, `BELOW_MIN_ESTIMATED_PROFIT_PER_HOUR`, `EXCEEDS_MAX_SPREAD_RATIO`, `ZERO_RECOMMENDED_QUANTITY` |
| Bulky Stone | 4,829,787.0 | 18,482,977.0 | 13,422,152.6 | 277.90% | 3.83x | 0.1/hr | 14,117.7 | 77/13 | `SLOW_SELL_LIQUIDITY`, `BELOW_MIN_ESTIMATED_PROFIT_PER_HOUR`, `EXCEEDS_MAX_SPREAD_RATIO` |
| Slayer Promotion | 8,938,712.0 | 22,000,000.0 | 12,786,287.8 | 143.04% | 2.46x | 0.1/hr | 54,631.8 | 67/2 | `SLOW_SELL_LIQUIDITY`, `BELOW_MIN_ESTIMATED_PROFIT_PER_HOUR`, `EXCEEDS_MAX_SPREAD_RATIO` |
| Rusty Anchor | 4,579,361.0 | 17,199,998.0 | 12,405,636.8 | 270.90% | 3.76x | 0.0/hr | N/A | 77/5 | `SLOW_SELL_LIQUIDITY`, `EXCEEDS_MAX_SPREAD_RATIO` |
| Avaricious Chalice | 231,604,574.0 | 246,999,995.0 | 12,307,920.9 | 5.31% | 1.07x | 0.1/hr | 0.0 | 3/24 | `SLOW_SELL_LIQUIDITY`, `BELOW_MIN_ESTIMATED_PROFIT_PER_HOUR`, `ZERO_RECOMMENDED_QUANTITY` |
| Lily Pad Minion XII Upgrade Stone | 16,500,001.0 | 28,768,313.0 | 11,908,707.9 | 72.17% | 1.74x | 0.2/hr | 157,844.4 | 19/54 | `SLOW_SELL_LIQUIDITY`, `EXCEEDS_MAX_SPREAD_RATIO` |
| Gleaming Crystal | 40,000,001.0 | 49,999,971.0 | 9,374,970.2 | 23.44% | 1.25x | 0.2/hr | 338,806.3 | 8/548 | `SLOW_SELL_LIQUIDITY` |
| Soulflow Engine | 10,000,000.0 | 19,205,222.0 | 8,965,156.5 | 89.65% | 1.92x | 0.2/hr | 102,109.1 | 23/13 | `SLOW_SELL_LIQUIDITY`, `EXCEEDS_MAX_SPREAD_RATIO` |
| Tier Boost Core | 124,117,845.0 | 134,465,062.0 | 8,666,403.5 | 6.98% | 1.08x | 0.1/hr | 0.0 | 17/3 | `SLOW_SELL_LIQUIDITY`, `BELOW_MIN_ESTIMATED_PROFIT_PER_HOUR`, `ZERO_RECOMMENDED_QUANTITY` |
| Blood-Soaked Coins | 1,300,002.0 | 9,999,995.0 | 8,574,992.9 | 659.61% | 7.69x | 2.6/hr | 116,680.9 | 8/13 | `SLOW_SELL_LIQUIDITY`, `EXCEEDS_MAX_SPREAD_RATIO` |
| Royal Jelly | 9,577,977.0 | 18,000,000.0 | 8,197,022.8 | 85.58% | 1.88x | 0.0/hr | 15,271.0 | 124/8 | `SLOW_SELL_LIQUIDITY`, `BELOW_MIN_ESTIMATED_PROFIT_PER_HOUR`, `EXCEEDS_MAX_SPREAD_RATIO` |
| Magic Top Hat | 4,068,467.0 | 11,975,000.0 | 7,756,845.3 | 190.66% | 2.94x | 0.1/hr | 24,865.7 | 34/24 | `SLOW_SELL_LIQUIDITY`, `BELOW_MIN_ESTIMATED_PROFIT_PER_HOUR`, `EXCEEDS_MAX_SPREAD_RATIO` |
| Sven Minion XII Upgrade Stone | 10,500,003.0 | 18,400,000.0 | 7,669,996.8 | 73.05% | 1.75x | 0.1/hr | 41,852.7 | 53/10 | `SLOW_SELL_LIQUIDITY`, `BELOW_MIN_ESTIMATED_PROFIT_PER_HOUR`, `EXCEEDS_MAX_SPREAD_RATIO` |
| Trunk Polish | 20,243,691.0 | 27,719,998.0 | 7,129,806.8 | 35.22% | 1.37x | 0.1/hr | 48,414.4 | 44/6 | `SLOW_SELL_LIQUIDITY`, `BELOW_MIN_ESTIMATED_PROFIT_PER_HOUR`, `EXCEEDS_MAX_SPREAD_RATIO` |
| Frogspawn Bucket | 17,000,007.0 | 24,289,999.0 | 6,986,366.8 | 41.10% | 1.43x | 0.4/hr | 305,572.1 | 15/28 | `SLOW_SELL_LIQUIDITY`, `EXCEEDS_MAX_SPREAD_RATIO` |

### `SLOW_SELL_LIQUIDITY` (11 primary, 168 total matching)

| Item | Buy Order | Sell Offer | Net/Unit | ROI % | Ratio | Vol/Hr | Est. Profit/Hr | Orders (B/S) | Also Failed |
|---|---:|---:|---:|---:|---:|---:|---:|---|---|
| Purple Jerry Box | 50,003.0 | 362,168.0 | 307,637.7 | 615.24% | 7.24x | 18.5/hr | 21,660.7 | 77/69 | `BELOW_MIN_ESTIMATED_PROFIT_PER_HOUR`, `EXCEEDS_MAX_SPREAD_RATIO` |
| Dwarven Super Compactor | 62,287.0 | 294,775.0 | 228,803.1 | 367.34% | 4.73x | 19.0/hr | 23,137.6 | 564/599 | `BELOW_MIN_ESTIMATED_PROFIT_PER_HOUR`, `EXCEEDS_MAX_SPREAD_RATIO` |
| Rock Candy | 33,509.0 | 134,999.0 | 99,802.3 | 297.84% | 4.03x | 23.2/hr | 14,742.1 | 209/9 | `BELOW_MIN_ESTIMATED_PROFIT_PER_HOUR`, `EXCEEDS_MAX_SPREAD_RATIO` |
| Squeaky Toy | 37,381.0 | 89,248.0 | 50,751.2 | 135.77% | 2.39x | 21.4/hr | 15,275.5 | 240/297 | `BELOW_MIN_ESTIMATED_PROFIT_PER_HOUR`, `EXCEEDS_MAX_SPREAD_RATIO` |
| Dark Queen's Soul | 4,504.0 | 37,184.0 | 32,215.0 | 715.24% | 8.26x | 72.0/hr | 8,689.4 | 81/38 | `BELOW_MIN_ESTIMATED_PROFIT_PER_HOUR`, `EXCEEDS_MAX_SPREAD_RATIO` |
| Clipped Wings | 18,964.0 | 49,999.0 | 30,409.8 | 160.35% | 2.64x | 16.1/hr | 6,897.2 | 184/106 | `BELOW_MIN_ESTIMATED_PROFIT_PER_HOUR`, `EXCEEDS_MAX_SPREAD_RATIO` |
| Beady Eyes | 18,380.0 | 30,400.0 | 11,639.8 | 63.33% | 1.65x | 16.7/hr | 8,205.4 | 4600/139 | `BELOW_MIN_ESTIMATED_PROFIT_PER_HOUR`, `EXCEEDS_MAX_SPREAD_RATIO` |
| Bonzo Fragment | 9,130.7 | 10,700.0 | 1,435.4 | 15.72% | 1.17x | 32.7/hr | 5,034.7 | 83/19 | `BELOW_MIN_ESTIMATED_PROFIT_PER_HOUR` |
| Hypergolic Ionized Ceramics | 1,010.3 | 1,681.7 | 650.2 | 64.35% | 1.66x | 52.4/hr | 1,417.7 | 15/29 | `BELOW_MIN_ESTIMATED_PROFIT_PER_HOUR`, `EXCEEDS_MAX_SPREAD_RATIO` |
| Trap | 320.9 | 495.7 | 168.4 | 52.46% | 1.54x | 63.7/hr | 547.6 | 102/99 | `BELOW_MIN_ESTIMATED_PROFIT_PER_HOUR`, `EXCEEDS_MAX_SPREAD_RATIO` |
| Enchanted Bread | 20.4 | 189.0 | 166.0 | 809.95% | 9.26x | 7,738.1/hr | 4,249.0 | 64/46 | `BELOW_MIN_ESTIMATED_PROFIT_PER_HOUR`, `EXCEEDS_MAX_SPREAD_RATIO` |

### `BELOW_MIN_ESTIMATED_PROFIT_PER_HOUR` (42 primary, 180 total matching)

Showing top 15 of 42 primary removals (highest-margin/notable first):

| Item | Buy Order | Sell Offer | Net/Unit | ROI % | Ratio | Vol/Hr | Est. Profit/Hr | Orders (B/S) | Also Failed |
|---|---:|---:|---:|---:|---:|---:|---:|---|---|
| Blast o' Lantern | 9,611.7 | 11,246.0 | 1,493.5 | 15.54% | 1.17x | 754.2/hr | 91,714.0 | 218/184 | - |
| Melon Juice | 155,879.0 | 172,548.0 | 14,512.0 | 9.31% | 1.11x | 81.0/hr | 89,349.2 | 18/24 | - |
| Botroot | 101,764.0 | 114,992.0 | 11,790.4 | 11.59% | 1.13x | 81.0/hr | 81,401.1 | 9/198 | - |
| Aggourdian | 55,560.0 | 95,553.0 | 38,798.4 | 69.83% | 1.72x | 72.0/hr | 73,826.0 | 10/15 | `EXCEEDS_MAX_SPREAD_RATIO` |
| Walnut | 9,398.0 | 13,538.0 | 3,970.6 | 42.25% | 1.44x | 291.1/hr | 64,112.6 | 8/170 | `EXCEEDS_MAX_SPREAD_RATIO` |
| Deepfries | 41,894.0 | 56,965.0 | 14,358.7 | 34.27% | 1.36x | 75.6/hr | 62,579.1 | 116/30 | `EXCEEDS_MAX_SPREAD_RATIO` |
| Enchanted Shark Fin | 30,000.0 | 37,357.0 | 6,889.8 | 22.97% | 1.25x | 86.3/hr | 62,392.7 | 7/57 | - |
| Party Gift | 58,850.0 | 104,998.0 | 44,835.3 | 76.19% | 1.78x | 38.1/hr | 60,051.1 | 34/22 | `EXCEEDS_MAX_SPREAD_RATIO` |
| Corrupt Soil | 70,684.0 | 298,642.0 | 224,224.8 | 317.22% | 4.23x | 32.7/hr | 56,890.2 | 143/360 | `EXCEEDS_MAX_SPREAD_RATIO` |
| Feastfungus | 47,986.0 | 56,643.0 | 7,948.8 | 16.56% | 1.18x | 73.2/hr | 55,507.4 | 19/92 | - |
| Tiger Shark Tooth | 39,598.0 | 61,556.0 | 21,188.4 | 53.51% | 1.55x | 70.8/hr | 54,085.0 | 32/17 | `EXCEEDS_MAX_SPREAD_RATIO` |
| Enchanted Hay Bale | 62,586.0 | 64,001.0 | 614.8 | 0.98% | 1.02x | 799.4/hr | 52,657.0 | 404/50 | - |
| Enchanted Lush Berberis | 564.6 | 1,683.0 | 1,097.2 | 194.29% | 2.98x | 4,241.1/hr | 50,279.9 | 74/368 | `EXCEEDS_MAX_SPREAD_RATIO` |
| Spooky Fragment | 8,262.9 | 11,887.0 | 3,475.3 | 42.06% | 1.44x | 204.8/hr | 45,320.0 | 34/265 | `EXCEEDS_MAX_SPREAD_RATIO` |
| Ender Monocle | 24,197.0 | 122,216.0 | 96,491.1 | 398.77% | 5.05x | 74.4/hr | 36,481.6 | 327/121 | `EXCEEDS_MAX_SPREAD_RATIO` |

### `BELOW_MIN_ESTIMATED_TOTAL_PROFIT` (0 primary, 0 total matching)

_None._

### `EXCEEDS_MAX_SPREAD_RATIO` (20 primary, 703 total matching)

| Item | Buy Order | Sell Offer | Net/Unit | ROI % | Ratio | Vol/Hr | Est. Profit/Hr | Orders (B/S) | Also Failed |
|---|---:|---:|---:|---:|---:|---:|---:|---|---|
| X-Large Storage | 2,201,001.0 | 18,073,366.0 | 15,646,447.7 | 710.88% | 8.21x | 28.0/hr | 1,863,258.7 | 285/6 | - |
| Fuel Gabagool | 16,514.0 | 39,994.0 | 22,979.9 | 139.15% | 2.42x | 797.6/hr | 279,117.1 | 169/15 | - |
| Inferno Fragment | 227,902.0 | 432,197.0 | 198,892.3 | 87.27% | 1.90x | 85.7/hr | 393,071.6 | 215/103 | - |
| Bat Firework | 52,000.0 | 93,536.0 | 40,366.6 | 77.63% | 1.80x | 130.4/hr | 181,569.2 | 33/2 | - |
| Hamster Wheel | 19,185.0 | 33,113.0 | 13,513.9 | 70.44% | 1.73x | 671.4/hr | 322,631.4 | 271/32 | - |
| Cornucopia | 55,199.0 | 94,994.0 | 38,607.4 | 69.94% | 1.72x | 98.2/hr | 109,634.8 | 20/21 | - |
| Cactus Flower | 108,195.0 | 179,998.0 | 69,552.8 | 64.28% | 1.66x | 106.5/hr | 219,661.8 | 12/61 | - |
| Soul Fragment | 800,001.0 | 1,299,987.0 | 483,736.0 | 60.47% | 1.62x | 63.7/hr | 1,829,284.6 | 234/37 | - |
| Gold Essence | 348.0 | 559.9 | 204.7 | 58.81% | 1.61x | 85,119.0/hr | 574,861.9 | 18/286 | - |
| Revenant Fragment | 763,859.0 | 1,217,607.0 | 438,527.7 | 57.41% | 1.59x | 24.4/hr | 665,626.5 | 15/44 | - |
| Architect's First Draft | 85,916.0 | 135,500.0 | 47,890.1 | 55.74% | 1.58x | 97.6/hr | 152,938.1 | 198/48 | - |
| Enchanted Wheat | 435.1 | 681.0 | 237.2 | 54.50% | 1.57x | 47,023.8/hr | 548,163.3 | 15/7 | - |
| Heavy Gabagool | 400,040.0 | 619,996.0 | 212,205.9 | 53.05% | 1.55x | 39.3/hr | 385,402.6 | 127/35 | - |
| Designer Coffee Beans | 150,000.0 | 220,433.0 | 67,677.4 | 45.12% | 1.47x | 94.0/hr | 274,606.4 | 25/55 | - |
| Salted Sunflower Seeds | 101,791.0 | 145,945.0 | 42,329.5 | 41.58% | 1.43x | 111.3/hr | 233,856.3 | 11/235 | - |
| Hemoglass | 19,001.0 | 27,130.0 | 7,789.7 | 41.00% | 1.43x | 1,422.0/hr | 661,839.3 | 16/1400 | - |
| Horseman's Candle | 350,008.0 | 499,067.0 | 142,820.5 | 40.80% | 1.43x | 30.4/hr | 284,604.8 | 35/25 | - |
| Tarantula Fragment | 800,008.0 | 1,140,251.0 | 325,989.7 | 40.75% | 1.43x | 29.8/hr | 907,241.5 | 39/55 | - |
| Super Compactor 3000 | 114,464.0 | 158,346.0 | 41,902.5 | 36.61% | 1.38x | 113.1/hr | 314,560.6 | 573/737 | - |
| Large Storage | 601,646.0 | 819,114.0 | 207,228.9 | 34.44% | 1.36x | 32.1/hr | 675,388.5 | 534/35 | - |

### `EXCEEDS_MAX_PRICE_PER_ITEM` (0 primary, 0 total matching)

_None._

### `BELOW_MIN_ORDER_COUNT` (0 primary, 23 total matching)

_None._

### `ZERO_RECOMMENDED_QUANTITY` (0 primary, 14 total matching)

_None._

