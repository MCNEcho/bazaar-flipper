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
| `minHourlyVolume` | `5.0/hr` |
| `preferKnownVolume` | `true` |
| `estimatedFillShare` | `0.15` (`15%` of effective hourly volume) |
| `minEstimatedProfitPerHour` | `100,000.0/hr` |
| `maxOrderBudgetCoins` | `50,000,000.0` |
| `budgetFractionOfPurse` | `0.2` (`20%` of live purse) |
| `maxActiveOrders` | `14` |
| `outbidRelistCooldownSec` | `20s` (decoupled from `300s` stale timeout) |
| `marketSourceMode` | `HYBRID` (`bazaarApiPollIntervalSec=15s`) |
| `maxSpreadRatio` | `10.00x` |
| `minOrderCount` | `1` |
| `applyUndercut` | `true` |
| `maxResults` | `20` |

## Ingestion & Known-vs-Unknown Volume Split

Fixtures ingested: **309** files (**217** screens yielded ≥ 1 parsed quote).

| Metric | Total | Known Volume | Unknown Volume |
|---|---:|---:|---:|
| Distinct normalized `itemId` quotes | 1217 | 298 | 919 |
| Two-sided positive prices | 1193 | 297 | 896 |
| Passed all filters (main ranked pool) | 77 | 77 | 0 |
| Rejected by ≥ 1 filter | 1140 | 221 | 919 |
| Returned in Top `20` | 20 | 20 | 0 |
| Truncated by `maxResults` | 57 | 57 | 0 |
| Listed in **Needs Volume** (passed all non-volume checks) | 716 | 0 | 716 |

## Per-Filter Removal Breakdown

- **Primary removals** = first failing rule per quote (sums to `1140`, matching total rejected).
- **Total matching** = every quote that fails that rule even if it also fails an earlier rule.

| Filter Reason | Description | Primary Removals | Total Matching |
|---|---|---:|---:|
| `BLACKLISTED` | Item is blacklisted in Flip Finder | 0 | 0 |
| `CATEGORY_EXCLUDED` | Item root category not in allowedCategories | 0 | 0 |
| `NOT_FAVORITE` | favoritesOnly enabled and item is not pinned | 0 | 0 |
| `EXCLUDED_GARDEN_MUTATION` | Garden/Greenhouse Mutation excluded while excludeGardenMutations=true | 0 | 0 |
| `NOT_IN_BAZAAR_CATALOG` | Item not found in verified /bz menu catalog while requireVerifiedBazaarCatalog=true | 0 | 0 |
| `INVALID_OR_MISSING_PRICE` | Missing, N/A, zero, negative, or non-finite price/value | 24 | 24 |
| `MANIPULATED_SPREAD` | Thin top-of-book order spikes >15% away from level-2 price | 0 | 0 |
| `MANIPULATED_EXCLUDED` | Flagged by ManipulationDetector while excludeManipulatedFlips=true | 0 | 0 |
| `NON_POSITIVE_SPREAD` | Exit sell price <= entry buy price after undercut | 0 | 0 |
| `NON_POSITIVE_NET_PROFIT` | Net profit per unit <= 0 after Bazaar tax | 9 | 9 |
| `BELOW_MIN_MARGIN_COINS` | Net profit per unit below minMarginCoins | 132 | 141 |
| `BELOW_MIN_MARGIN_PERCENT` | Net ROI % below minMarginPercent | 2 | 15 |
| `UNKNOWN_VOLUME` | Hourly volume missing/unknown; excluded from main list while preferKnownVolume=true | 772 | 919 |
| `BELOW_MIN_HOURLY_VOLUME` | Known effective hourly volume below minHourlyVolume | 124 | 125 |
| `SLOW_SELL_LIQUIDITY` | Sell-offer liquidity too slow (Sell Trap) or exceeds FlipStyle fill-time/round-trip limit | 52 | 181 |
| `BELOW_MIN_ESTIMATED_PROFIT_PER_HOUR` | Estimated profit/hr below minEstimatedProfitPerHour | 21 | 140 |
| `EXCEEDS_MAX_SPREAD_RATIO` | Sell-offer / buy-order ratio exceeds maxSpreadRatio | 4 | 115 |
| `EXCEEDS_MAX_PRICE_PER_ITEM` | Entry buy price exceeds maxPricePerItem | 0 | 0 |
| `BELOW_MIN_ORDER_COUNT` | Active buy or sell order count below minOrderCount | 0 | 23 |
| `ZERO_RECOMMENDED_QUANTITY` | Recommended order quantity <= 0 (budget too small) | 0 | 14 |
| `MAX_RESULTS_TRUNCATION` | Passed all filters, ranked below top 20 | 57 | 57 |

## Known-Volume `Est. Profit/Hr` Distribution & Default Proposal

Sweeping `minEstimatedProfitPerHour` with `estimatedFillShare = 0.15` (all other defaults held constant):

| `minEstimatedProfitPerHour` (coins/hr) | Known-Volume Passing Items |
|---:|---:|
| 0 | 94 |
| 50,000 | 91 |
| 100,000 | 77 |
| 250,000 | 52 |
| 500,000 | 38 |
| 1,000,000 | 20 |

**Data-backed default proposal:**
- Out of `298` known-volume items, `94` pass all non-profit/hr checks (`minMarginCoins=100`, `minMarginPercent=0.50%`, `minHourlyVolume=5.0/hr`, `maxSpreadRatio=10.00x`, `maxOrderBudgetCoins=50,000,000`).
- With active relisting (`estimatedFillShare = 0.15`) and **`minEstimatedProfitPerHour = 100,000`**, **77** known-volume items pass (vs `52` at `250k/hr` and `38` at `500k/hr`), capturing high-velocity low-ROI staples alongside high-ticket flips.
- Ranking uses `estimatedProfitPerHour * (0.5 + 0.5 * min(1.0, capitalVelocity))` where `capitalVelocity = estimatedProfitPerHour / capitalRequired`.

## Projected 14-Slot Portfolio Throughput

- Active concurrent slots modeled: **14** (configured `maxActiveOrders = 14`, diversified across distinct items)
- Projected portfolio profit/hr at `15%` fill share: **40.25M/h** (`40,248,020` coins/hr)
- Total capital required across 14 slots: **110.01M** (`110,008,376` coins)

## New Top 20 Accepted Flips (Known Volume Only)

| Rank | Item | `itemId` | Buy Order | Sell Offer | Net/Unit | ROI % | Vol/Hr | Qty | Capital Req | Velocity | Est. Profit/Hr | Score |
|---:|---|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| 1 | Booster Cookie | `BOOSTER_COOKIE` | 12,728,009.0 | 13,456,265.0 | 560,052.5 | 4.40% | 385.1/hr | 3 | 38,184,027 | 0.42x/h | 16,185,733.7 | 22,689,097.3 |
| 2 | Griffin Feather | `GRIFFIN_FEATHER` | 121,631.0 | 129,412.0 | 6,163.2 | 5.07% | 6,547.6/hr | 219 | 26,637,211 | 0.13x/h | 3,475,971.1 | 3,475,249.9 |
| 3 | Soul Fragment | `SOUL_FRAGMENT` | 800,001.0 | 1,299,987.0 | 483,736.0 | 60.47% | 63.7/hr | 2 | 1,600,002 | 1.73x/h | 2,774,503.2 | 2,850,847.9 |
| 4 | Wither Essence | `WITHER_ESSENCE` | 1,792.2 | 1,949.6 | 132.8 | 7.41% | 238,690.5/hr | 7720 | 13,836,556 | 0.19x/h | 2,636,903.6 | 2,635,355.3 |
| 5 | Voidgloom Fragment | `VOIDGLOOM_FRAGMENT` | 3,068,150.0 | 3,587,425.0 | 474,432.0 | 15.46% | 41.7/hr | 1 | 3,068,150 | 0.63x/h | 1,920,516.1 | 2,157,107.0 |
| 6 | Hypergolic Gabagool | `HYPERGOLIC_GABAGOOL` | 5,200,012.0 | 5,594,682.0 | 324,736.3 | 6.24% | 70.8/hr | 2 | 10,400,024 | 0.19x/h | 1,929,870.5 | 2,001,079.7 |
| 7 | Jacob's Ticket | `JACOBS_TICKET` | 27,165.4 | 33,312.2 | 5,730.2 | 21.09% | 3,375.6/hr | 120 | 3,259,860 | 0.54x/h | 1,769,511.9 | 1,768,808.3 |
| 8 | Fuel Gabagool | `FUEL_GABAGOOL` | 16,514.0 | 39,994.0 | 22,979.9 | 139.15% | 797.6/hr | 27 | 445,881 | 3.60x/h | 1,607,260.4 | 1,609,310.8 |
| 9 | Inferno Fragment | `INFERNO_FRAGMENT` | 227,902.0 | 432,197.0 | 198,892.3 | 87.27% | 85.7/hr | 2 | 455,804 | 3.11x/h | 1,417,421.1 | 1,540,198.6 |
| 10 | Ice Essence | `ICE_ESSENCE` | 889.7 | 1,058.0 | 154.9 | 17.41% | 117,261.9/hr | 3619 | 3,220,186 | 0.45x/h | 1,441,437.3 | 1,440,629.2 |
| 11 | Gold Essence | `GOLD_ESSENCE` | 348.0 | 559.9 | 204.7 | 58.81% | 85,119.0/hr | 2656 | 924,554 | 1.51x/h | 1,398,395.1 | 1,397,657.0 |
| 12 | Fossil Essence | `FOSSIL_ESSENCE` | 1,426.6 | 1,579.7 | 133.2 | 9.33% | 103,571.4/hr | 3836 | 5,472,821 | 0.24x/h | 1,313,696.8 | 1,312,988.4 |
| 13 | Enchanted Wheat | `ENCHANTED_WHEAT` | 435.1 | 681.0 | 237.2 | 54.50% | 47,023.8/hr | 1616 | 703,283 | 1.70x/h | 1,195,019.9 | 1,273,713.2 |
| 14 | Pumpkin Guts | `PUMPKIN_GUTS` | 450,004.0 | 562,221.0 | 105,189.0 | 23.38% | 144.0/hr | 4 | 1,800,016 | 0.66x/h | 1,181,779.7 | 1,207,860.3 |
| 15 | Glossy Gemstone | `GLOSSY_GEMSTONE` | 1,278,979.0 | 1,303,903.0 | 8,625.0 | 0.67% | 1,298.8/hr | 39 | 49,880,185 | 0.02x/h | 1,116,179.5 | 1,190,716.5 |
| 16 | Hemoglass | `HEMOGLASS` | 19,001.0 | 27,130.0 | 7,789.7 | 41.00% | 1,422.0/hr | 48 | 912,053 | 1.24x/h | 1,131,055.8 | 1,178,175.3 |
| 17 | Safari Essence | `SAFARI_ESSENCE` | 2,102.6 | 2,312.6 | 180.9 | 8.60% | 63,690.5/hr | 2473 | 5,199,977 | 0.22x/h | 1,150,513.0 | 1,149,882.5 |
| 18 | Chili Pepper | `CHILI_PEPPER` | 164,267.0 | 171,866.0 | 5,450.5 | 3.32% | 2,007.7/hr | 81 | 13,305,635 | 0.09x/h | 1,146,862.3 | 1,149,139.9 |
| 19 | Purple Candy | `PURPLE_CANDY` | 11,724.0 | 12,685.0 | 802.2 | 6.84% | 13,095.2/hr | 450 | 5,275,845 | 0.20x/h | 1,045,742.0 | 1,077,280.1 |
| 20 | Extremely Real Shuriken | `EXTREMELY_REAL_SHURIKEN` | 70,248.0 | 77,110.0 | 5,897.9 | 8.40% | 1,657.1/hr | 72 | 5,057,863 | 0.21x/h | 1,047,182.8 | 1,049,885.8 |

## Needs Volume (716 unknown-volume items passing all non-volume checks)

Excluded from the main ranked list while `preferKnownVolume = true`. Ranked by `netProfitPerUnit` DESC, `itemId` ASC. Showing top 20 of 716:

| Rank | Item | `itemId` | Buy Order | Sell Offer | Net/Unit | ROI % | Qty | Est. Total Profit |
|---:|---|---|---:|---:|---:|---:|---:|---:|
| 1 | Jalapeno Book | `JALAPENO_BOOK` | 23,932,117.0 | 40,282,309.0 | 15,846,662.9 | 66.22% | 2 | 31,693,325.9 |
| 2 | Reinforced Netting | `REINFORCED_NETTING` | 29,379,278.0 | 43,437,928.0 | 13,515,675.7 | 46.00% | 1 | 13,515,675.7 |
| 3 | Cleave 6 | `CLEAVE_6` | 35,000,004.0 | 43,099,997.0 | 7,561,242.8 | 21.60% | 1 | 7,561,242.8 |
| 4 | Winter Water Orb | `WINTER_WATER_ORB` | 6,832,153.0 | 13,599,900.0 | 6,597,748.1 | 96.57% | 7 | 46,184,236.4 |
| 5 | The Art of War | `THE_ART_OF_WAR` | 19,273,006.0 | 25,000,000.0 | 5,414,493.8 | 28.09% | 2 | 10,828,987.6 |
| 6 | Hotspot Water Orb | `HOTSPOT_WATER_ORB` | 36,921,383.0 | 42,771,967.0 | 5,315,934.2 | 14.40% | 1 | 5,315,934.2 |
| 7 | Bayou Water Orb | `BAYOU_WATER_ORB` | 7,300,003.0 | 12,220,230.0 | 4,767,473.9 | 65.31% | 6 | 28,604,843.6 |
| 8 | Lotus Water Orb | `LOTUS_WATER_ORB` | 11,239,782.0 | 16,022,318.0 | 4,582,256.8 | 40.77% | 4 | 18,329,027.3 |
| 9 | Counter-Strike 5 | `COUNTER_STRIKE_5` | 19,322,861.0 | 24,190,484.0 | 4,565,241.8 | 23.63% | 2 | 9,130,483.5 |
| 10 | Shark Water Orb | `SHARK_WATER_ORB` | 2,825,605.0 | 7,304,973.0 | 4,388,055.6 | 155.30% | 17 | 74,596,945.9 |
| 11 | Third Master Star | `THIRD_MASTER_STAR` | 31,628,745.0 | 36,096,264.0 | 4,016,315.5 | 12.70% | 1 | 4,016,315.5 |
| 12 | Null Blade | `NULL_BLADE` | 24,757,013.0 | 28,899,993.0 | 3,781,729.9 | 15.28% | 2 | 7,563,459.8 |
| 13 | Perfect Plate | `PERFECT_PLATE` | 37,441,722.0 | 41,399,999.0 | 3,440,776.8 | 9.19% | 1 | 3,440,776.8 |
| 14 | Diamond Lotus | `DIAMOND_LOTUS` | 12,000,000.0 | 15,440,997.0 | 3,247,984.3 | 27.07% | 4 | 12,991,937.4 |
| 15 | Execute 6 | `EXECUTE_6` | 26,538,648.0 | 30,105,544.0 | 3,190,576.5 | 12.02% | 1 | 3,190,576.5 |
| 16 | Pyroclasm 6 | `PYROCLASM_6` | 5,278,367.0 | 8,484,843.0 | 3,100,415.3 | 58.74% | 9 | 27,903,737.4 |
| 17 | The Art of Peace | `THE_ART_OF_PEACE` | 48,000,000.0 | 51,499,981.0 | 2,856,231.0 | 5.95% | 1 | 2,856,231.0 |
| 18 | Spooky Water Orb | `SPOOKY_WATER_ORB` | 1,423,305.0 | 4,254,353.0 | 2,777,868.4 | 195.17% | 35 | 97,225,393.6 |
| 19 | Book of Stats | `BOOK_OF_STATS` | 4,910,008.0 | 7,488,883.0 | 2,485,263.8 | 50.62% | 10 | 24,852,637.6 |
| 20 | Enchanted Turbo Gourd | `ENCHANTED_TURBO_GOURD` | 2,192,763.0 | 4,719,182.0 | 2,467,429.0 | 112.53% | 22 | 54,283,438.6 |

## Notable Removed Items by Primary Filter

### `BLACKLISTED` (0 primary, 0 total matching)

_None._

### `CATEGORY_EXCLUDED` (0 primary, 0 total matching)

_None._

### `NOT_FAVORITE` (0 primary, 0 total matching)

_None._

### `EXCLUDED_GARDEN_MUTATION` (0 primary, 0 total matching)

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
| Ink Sac | 73.0 | 173.6 | 98.2 | 134.38% | 2.38x | unknown | N/A | 1/1 | `UNKNOWN_VOLUME` |
| Soul String | 2,402.4 | 2,531.8 | 97.6 | 4.06% | 1.05x | unknown | N/A | 1/1 | `UNKNOWN_VOLUME` |
| Tarantula Web | 855.1 | 963.2 | 95.9 | 11.21% | 1.13x | unknown | N/A | 1/1 | `UNKNOWN_VOLUME` |
| Enchanted Rotten Flesh | 591.4 | 693.3 | 93.0 | 15.73% | 1.17x | unknown | N/A | 1/1 | `UNKNOWN_VOLUME` |
| Crude Gabagool | 506.0 | 606.8 | 93.0 | 18.38% | 1.20x | 4,213.1/hr | 41,987.8 | 359/305 | `SLOW_SELL_LIQUIDITY`, `BELOW_MIN_ESTIMATED_PROFIT_PER_HOUR` |
| Lotus | 76.9 | 171.3 | 92.1 | 119.56% | 2.23x | unknown | N/A | 1/1 | `UNKNOWN_VOLUME` |
| Enchanted Raw Beef | 606.5 | 707.6 | 92.1 | 15.18% | 1.17x | unknown | N/A | 1/1 | `UNKNOWN_VOLUME` |
| Glowstone Dust | 5.1 | 97.7 | 91.2 | 1753.46% | 19.16x | unknown | N/A | 1/1 | `UNKNOWN_VOLUME`, `EXCEEDS_MAX_SPREAD_RATIO` |
| Pyroclastic Scale | 20.3 | 110.0 | 88.1 | 431.99% | 5.42x | unknown | N/A | 1/1 | `UNKNOWN_VOLUME` |
| Dark Oak Log | 1.5 | 88.9 | 86.1 | 5380.63% | 59.27x | unknown | N/A | 1/1 | `UNKNOWN_VOLUME`, `EXCEEDS_MAX_SPREAD_RATIO` |
| Mangrove Log | 14.1 | 99.6 | 84.1 | 591.95% | 7.06x | unknown | N/A | 1/1 | `UNKNOWN_VOLUME` |
| Shark Fin | 122.1 | 208.2 | 83.3 | 68.17% | 1.71x | 244.0/hr | 2,178.1 | 23/896 | `SLOW_SELL_LIQUIDITY`, `BELOW_MIN_ESTIMATED_PROFIT_PER_HOUR` |
| Enchanted Rabbit Foot | 687.4 | 780.4 | 83.0 | 12.08% | 1.14x | unknown | N/A | 1/1 | `UNKNOWN_VOLUME` |
| Enchanted Mithril | 2,110.2 | 2,220.3 | 82.1 | 3.89% | 1.05x | unknown | N/A | 1/1 | `UNKNOWN_VOLUME` |
| Enchanted Rabbit Hide | 702.3 | 792.1 | 79.7 | 11.35% | 1.13x | unknown | N/A | 1/1 | `UNKNOWN_VOLUME` |

### `BELOW_MIN_MARGIN_PERCENT` (2 primary, 15 total matching)

| Item | Buy Order | Sell Offer | Net/Unit | ROI % | Ratio | Vol/Hr | Est. Profit/Hr | Orders (B/S) | Also Failed |
|---|---:|---:|---:|---:|---:|---:|---:|---|---|
| Enchanted Sulphur Cube | 250,011.0 | 254,072.0 | 884.9 | 0.35% | 1.02x | unknown | N/A | 1/1 | `UNKNOWN_VOLUME` |
| Very Crude Gabagool | 88,611.0 | 90,172.0 | 433.7 | 0.49% | 1.02x | 5,952.4/hr | 216,570.6 | 14/1500 | - |

### `UNKNOWN_VOLUME` (772 primary, 919 total matching)

Showing top 15 of 772 primary removals (highest-margin/notable first):

| Item | Buy Order | Sell Offer | Net/Unit | ROI % | Ratio | Vol/Hr | Est. Profit/Hr | Orders (B/S) | Also Failed |
|---|---:|---:|---:|---:|---:|---:|---:|---|---|
| Cubism 6 | 85,212,993.0 | 105,000,000.0 | 18,474,506.8 | 21.68% | 1.23x | unknown | N/A | 1/1 | `ZERO_RECOMMENDED_QUANTITY` |
| Triple-Strike 5 | 63,005,008.0 | 80,996,142.0 | 16,978,682.0 | 26.95% | 1.29x | unknown | N/A | 1/1 | `ZERO_RECOMMENDED_QUANTITY` |
| Jalapeno Book | 23,932,117.0 | 40,282,309.0 | 15,846,662.9 | 66.22% | 1.68x | unknown | N/A | 1/1 | - |
| Reinforced Netting | 29,379,278.0 | 43,437,928.0 | 13,515,675.7 | 46.00% | 1.48x | unknown | N/A | 1/1 | - |
| Titanoboa Shed | 58,000,000.0 | 69,997,989.0 | 11,123,013.9 | 19.18% | 1.21x | unknown | N/A | 1/1 | `ZERO_RECOMMENDED_QUANTITY` |
| First Strike 5 | 96,592,748.0 | 108,373,678.0 | 10,426,258.8 | 10.79% | 1.12x | unknown | N/A | 1/1 | `ZERO_RECOMMENDED_QUANTITY` |
| Cleave 6 | 35,000,004.0 | 43,099,997.0 | 7,561,242.8 | 21.60% | 1.23x | unknown | N/A | 1/1 | - |
| Winter Water Orb | 6,832,153.0 | 13,599,900.0 | 6,597,748.1 | 96.57% | 1.99x | unknown | N/A | 1/1 | - |
| Shadow Warp | 170,000,000.0 | 178,799,998.0 | 6,564,997.8 | 3.86% | 1.05x | unknown | N/A | 1/1 | `ZERO_RECOMMENDED_QUANTITY` |
| Snipe 4 | 52,975,912.0 | 60,000,000.0 | 6,274,087.8 | 11.84% | 1.13x | unknown | N/A | 1/1 | `ZERO_RECOMMENDED_QUANTITY` |
| Implosion | 175,000,002.0 | 183,178,727.0 | 5,888,990.7 | 3.37% | 1.05x | unknown | N/A | 1/1 | `ZERO_RECOMMENDED_QUANTITY` |
| The Art of War | 19,273,006.0 | 25,000,000.0 | 5,414,493.8 | 28.09% | 1.30x | unknown | N/A | 1/1 | - |
| Hotspot Water Orb | 36,921,383.0 | 42,771,967.0 | 5,315,934.2 | 14.40% | 1.16x | unknown | N/A | 1/1 | - |
| Bayou Water Orb | 7,300,003.0 | 12,220,230.0 | 4,767,473.9 | 65.31% | 1.67x | unknown | N/A | 1/1 | - |
| Lotus Water Orb | 11,239,782.0 | 16,022,318.0 | 4,582,256.8 | 40.77% | 1.43x | unknown | N/A | 1/1 | - |

### `BELOW_MIN_HOURLY_VOLUME` (124 primary, 125 total matching)

Showing top 15 of 124 primary removals (highest-margin/notable first):

| Item | Buy Order | Sell Offer | Net/Unit | ROI % | Ratio | Vol/Hr | Est. Profit/Hr | Orders (B/S) | Also Failed |
|---|---:|---:|---:|---:|---:|---:|---:|---|---|
| Shriveled Cornea | 50,223,260.0 | 75,591,305.0 | 24,423,153.5 | 48.63% | 1.51x | 0.2/hr | 0.0 | 34/113 | `SLOW_SELL_LIQUIDITY`, `BELOW_MIN_ESTIMATED_PROFIT_PER_HOUR`, `ZERO_RECOMMENDED_QUANTITY` |
| Bulky Stone | 4,829,787.0 | 18,482,977.0 | 13,422,152.6 | 277.90% | 3.83x | 0.1/hr | 94,160.5 | 77/13 | `SLOW_SELL_LIQUIDITY`, `BELOW_MIN_ESTIMATED_PROFIT_PER_HOUR` |
| Slayer Promotion | 8,938,712.0 | 22,000,000.0 | 12,786,287.8 | 143.04% | 2.46x | 0.1/hr | 187,554.0 | 67/2 | `SLOW_SELL_LIQUIDITY` |
| Rusty Anchor | 4,579,361.0 | 17,199,998.0 | 12,405,636.8 | 270.90% | 3.76x | 0.0/hr | N/A | 77/5 | `SLOW_SELL_LIQUIDITY` |
| Avaricious Chalice | 231,604,574.0 | 246,999,995.0 | 12,307,920.9 | 5.31% | 1.07x | 0.1/hr | 0.0 | 3/24 | `SLOW_SELL_LIQUIDITY`, `BELOW_MIN_ESTIMATED_PROFIT_PER_HOUR`, `ZERO_RECOMMENDED_QUANTITY` |
| Lily Pad Minion XII Upgrade Stone | 16,500,001.0 | 28,768,313.0 | 11,908,707.9 | 72.17% | 1.74x | 0.2/hr | 273,414.2 | 19/54 | `SLOW_SELL_LIQUIDITY` |
| Gleaming Crystal | 40,000,001.0 | 49,999,971.0 | 9,374,970.2 | 23.44% | 1.25x | 0.2/hr | 203,283.8 | 8/548 | `SLOW_SELL_LIQUIDITY` |
| Soulflow Engine | 10,000,000.0 | 19,205,222.0 | 8,965,156.5 | 89.65% | 1.92x | 0.2/hr | 219,961.4 | 23/13 | `SLOW_SELL_LIQUIDITY` |
| Tier Boost Core | 124,117,845.0 | 134,465,062.0 | 8,666,403.5 | 6.98% | 1.08x | 0.1/hr | 0.0 | 17/3 | `SLOW_SELL_LIQUIDITY`, `BELOW_MIN_ESTIMATED_PROFIT_PER_HOUR`, `ZERO_RECOMMENDED_QUANTITY` |
| Blood-Soaked Coins | 1,300,002.0 | 9,999,995.0 | 8,574,992.9 | 659.61% | 7.69x | 2.6/hr | 1,866,502.8 | 8/13 | `SLOW_SELL_LIQUIDITY` |
| Royal Jelly | 9,577,977.0 | 18,000,000.0 | 8,197,022.8 | 85.58% | 1.88x | 0.0/hr | 31,366.2 | 124/8 | `SLOW_SELL_LIQUIDITY`, `BELOW_MIN_ESTIMATED_PROFIT_PER_HOUR` |
| Magic Top Hat | 4,068,467.0 | 11,975,000.0 | 7,756,845.3 | 190.66% | 2.94x | 0.1/hr | 113,780.3 | 34/24 | `SLOW_SELL_LIQUIDITY` |
| Sven Minion XII Upgrade Stone | 10,500,003.0 | 18,400,000.0 | 7,669,996.8 | 73.05% | 1.75x | 0.1/hr | 73,373.7 | 53/10 | `SLOW_SELL_LIQUIDITY`, `BELOW_MIN_ESTIMATED_PROFIT_PER_HOUR` |
| Trunk Polish | 20,243,691.0 | 27,719,998.0 | 7,129,806.8 | 35.22% | 1.37x | 0.1/hr | 40,923.6 | 44/6 | `SLOW_SELL_LIQUIDITY`, `BELOW_MIN_ESTIMATED_PROFIT_PER_HOUR` |
| Frogspawn Bucket | 17,000,007.0 | 24,289,999.0 | 6,986,366.8 | 41.10% | 1.43x | 0.4/hr | 302,016.2 | 15/28 | `SLOW_SELL_LIQUIDITY` |

### `SLOW_SELL_LIQUIDITY` (52 primary, 181 total matching)

Showing top 15 of 52 primary removals (highest-margin/notable first):

| Item | Buy Order | Sell Offer | Net/Unit | ROI % | Ratio | Vol/Hr | Est. Profit/Hr | Orders (B/S) | Also Failed |
|---|---:|---:|---:|---:|---:|---:|---:|---|---|
| X-Large Storage | 2,201,001.0 | 18,073,366.0 | 15,646,447.7 | 710.88% | 8.21x | 28.0/hr | 35,236,149.4 | 285/6 | - |
| Deep Sea Orb | 11,768,432.0 | 14,500,000.0 | 2,550,317.8 | 21.67% | 1.23x | 5.5/hr | 1,381,466.6 | 163/107 | - |
| Plasma Bucket | 9,652,405.0 | 11,100,000.0 | 1,308,844.8 | 13.56% | 1.15x | 13.7/hr | 1,718,704.7 | 162/245 | - |
| Mandraa | 1,831,574.0 | 2,567,604.0 | 703,934.8 | 38.43% | 1.40x | 5.8/hr | 423,295.5 | 554/206 | - |
| Free Will | 4,092,058.0 | 4,739,193.0 | 587,894.9 | 14.37% | 1.16x | 11.9/hr | 749,865.9 | 968/68 | - |
| Rainbow Feather | 1,265,687.0 | 1,800,999.0 | 512,799.3 | 40.52% | 1.42x | 7.1/hr | 376,247.9 | 396/35 | - |
| Great White Shark Tooth | 4,777,091.0 | 5,289,998.0 | 446,781.8 | 9.35% | 1.11x | 17.3/hr | 692,512.5 | 167/1100 | - |
| Revenant Fragment | 763,859.0 | 1,217,607.0 | 438,527.7 | 57.41% | 1.59x | 24.4/hr | 1,019,808.5 | 15/44 | - |
| Dragon Claw | 3,852,039.0 | 4,271,604.0 | 366,169.8 | 9.51% | 1.11x | 12.5/hr | 490,405.9 | 763/408 | - |
| Dragon Horn | 1,000,000.0 | 1,336,637.0 | 319,928.8 | 31.99% | 1.34x | 10.1/hr | 289,078.4 | 17/617 | - |
| Purple Jerry Box | 50,003.0 | 362,168.0 | 307,637.7 | 615.24% | 7.24x | 18.5/hr | 554,405.4 | 77/69 | - |
| Overgrown Grass | 1,818,208.0 | 2,132,782.0 | 287,914.0 | 15.84% | 1.17x | 5.5/hr | 167,018.6 | 190/466 | - |
| Wither Blood | 1,201,036.0 | 1,470,095.0 | 250,682.6 | 20.87% | 1.22x | 32.1/hr | 636,834.2 | 1000/1300 | - |
| Enderman Cortex Rewriter | 349,001.0 | 599,990.0 | 243,488.9 | 69.77% | 1.72x | 8.9/hr | 208,457.9 | 269/471 | - |
| Suspicious Vial | 14,550.0 | 250,655.0 | 232,971.6 | 1601.17% | 17.23x | 10.7/hr | 203,010.7 | 61/52 | `EXCEEDS_MAX_SPREAD_RATIO` |

### `BELOW_MIN_ESTIMATED_PROFIT_PER_HOUR` (21 primary, 140 total matching)

| Item | Buy Order | Sell Offer | Net/Unit | ROI % | Ratio | Vol/Hr | Est. Profit/Hr | Orders (B/S) | Also Failed |
|---|---:|---:|---:|---:|---:|---:|---:|---|---|
| Blast o' Lantern | 9,611.7 | 11,246.0 | 1,493.5 | 15.54% | 1.17x | 754.2/hr | 94,744.2 | 218/184 | - |
| Melon Juice | 155,879.0 | 172,548.0 | 14,512.0 | 9.31% | 1.11x | 81.0/hr | 91,970.8 | 18/24 | - |
| Supreme Chocolate Bar | 52.0 | 901.4 | 837.9 | 1608.32% | 17.33x | 1,346.4/hr | 91,300.0 | 14/95 | `EXCEEDS_MAX_SPREAD_RATIO` |
| Deepfries | 41,894.0 | 56,965.0 | 14,358.7 | 34.27% | 1.36x | 75.6/hr | 88,233.9 | 116/30 | - |
| Botroot | 101,764.0 | 114,992.0 | 11,790.4 | 11.59% | 1.13x | 81.0/hr | 84,088.8 | 9/198 | - |
| Blue Shark Tooth | 5,273.7 | 10,294.0 | 4,891.4 | 92.75% | 1.95x | 207.1/hr | 80,396.7 | 9/276 | - |
| Spooky Fragment | 8,262.9 | 11,887.0 | 3,475.3 | 42.06% | 1.44x | 204.8/hr | 76,244.1 | 34/265 | - |
| Medium Storage | 7,108.0 | 23,374.0 | 15,973.6 | 224.72% | 3.29x | 52.4/hr | 73,352.8 | 98/47 | - |
| Thorn Fragment | 9,300.8 | 15,079.0 | 5,589.5 | 60.10% | 1.62x | 145.2/hr | 69,331.4 | 14/109 | - |
| Enchanted Shark Fin | 30,000.0 | 37,357.0 | 6,889.8 | 22.97% | 1.25x | 86.3/hr | 63,713.4 | 7/57 | - |
| Inflatable Jerry | 328.0 | 1,648.7 | 1,299.9 | 396.19% | 5.03x | 423.2/hr | 58,942.8 | 39/252 | - |
| Feastfungus | 47,986.0 | 56,643.0 | 7,948.8 | 16.56% | 1.18x | 73.2/hr | 57,361.8 | 19/92 | - |
| Nurse Shark Tooth | 3,150.1 | 5,169.8 | 1,954.9 | 62.06% | 1.64x | 345.8/hr | 54,004.1 | 12/332 | - |
| Enchanted Hay Bale | 62,586.0 | 64,001.0 | 614.8 | 0.98% | 1.02x | 799.4/hr | 52,657.0 | 404/50 | - |
| Hemovibe | 150.0 | 401.3 | 246.1 | 163.95% | 2.68x | 1,964.3/hr | 51,790.8 | 115/146 | - |
| Dark Candy | 20,500.0 | 28,093.0 | 7,241.6 | 35.32% | 1.37x | 64.9/hr | 47,234.6 | 29/14 | - |
| Luxurious Spool | 11.8 | 7,087.9 | 6,987.3 | 58716.83% | 600.67x | 76.8/hr | 44,682.9 | 90/99 | `EXCEEDS_MAX_SPREAD_RATIO` |
| Expired Pumpkin | 1,201.0 | 4,635.7 | 3,376.6 | 281.12% | 3.86x | 97.6/hr | 42,622.8 | 3/404 | - |
| Scarf Fragment | 9,164.4 | 12,666.0 | 3,343.1 | 36.48% | 1.38x | 76.8/hr | 27,503.6 | 8/65 | - |
| Calcified Heart | 67.4 | 5,319.1 | 5,185.0 | 7681.50% | 78.92x | 35.7/hr | 19,840.6 | 549/367 | `EXCEEDS_MAX_SPREAD_RATIO` |
| Necromancer's Brooch | 0.2 | 1,998.7 | 1,973.3 | 657772.50% | 9993.50x | 59.5/hr | 10,189.9 | 5/507 | `EXCEEDS_MAX_SPREAD_RATIO` |

### `EXCEEDS_MAX_SPREAD_RATIO` (4 primary, 115 total matching)

| Item | Buy Order | Sell Offer | Net/Unit | ROI % | Ratio | Vol/Hr | Est. Profit/Hr | Orders (B/S) | Also Failed |
|---|---:|---:|---:|---:|---:|---:|---:|---|---|
| Sven Fragment | 5.2 | 164,714.0 | 162,649.7 | 3068861.82% | 31675.77x | 101.8/hr | 1,373,320.5 | 37/28 | - |
| Beating Heart | 204.4 | 65,295.0 | 64,274.2 | 31429.93% | 319.45x | 51.2/hr | 255,218.2 | 129/670 | - |
| Scorched Books | 6,016.2 | 174,400.0 | 166,203.6 | 2762.56% | 28.99x | 45.2/hr | 669,137.8 | 244/314 | - |
| Spirit Leap | 56.0 | 998.7 | 930.0 | 1657.79% | 17.83x | 2,138.7/hr | 213,109.2 | 70/322 | - |

### `EXCEEDS_MAX_PRICE_PER_ITEM` (0 primary, 0 total matching)

_None._

### `BELOW_MIN_ORDER_COUNT` (0 primary, 23 total matching)

_None._

### `ZERO_RECOMMENDED_QUANTITY` (0 primary, 14 total matching)

_None._

