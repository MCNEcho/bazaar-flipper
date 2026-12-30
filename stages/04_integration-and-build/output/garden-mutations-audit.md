# Garden Mutations & Hypixel-to-`/bz` Mapping Audit

Audit of (1) every Garden / Greenhouse Mutation item visible in `runs/run-001-bazaar-captures/` and `mod/src/main/resources/bazaar_routes.json`, and (2) why `HypixelBazaarApiSource` produces unsearchable or non-`/bz` display names and how to resolve/filter API products strictly against verified `/bz` items.

---

## 1. Exact Contents of `024-farming-garden.json`

Source: [024-farming-garden.json](file:///C:/Development/Bazaar%20Flipper/runs/run-001-bazaar-captures/session-20261225-055051/024-farming-garden.json)
- **Title:** `Farming ➜ Garden` (`containerSlotCount: 36`, `containerId: 61`, `screenClass: ContainerScreen`)
- **All non-glass-pane container slots:**
  - **Slot 11 (`minecraft:player_head`):** `Rare Crops` (`6 products`)
  - **Slot 12 (`minecraft:paper`):** `Sprayonator` (`7 products`)
  - **Slot 13 (`minecraft:paper`):** `Other` (`17 products`)
  - **Slot 14 (`minecraft:paper`):** `Garden Chips` (`10 products`)
  - **Slot 15 (`minecraft:player_head`):** `Mutations` (`39 products`)
  - **Slot 29 (`minecraft:chest`):** `Sell Inventory Now`
  - **Slot 30 (`minecraft:arrow`):** `Go Back` (`To Bazaar`)
  - **Slot 31 (`minecraft:barrier`):** `Close`
  - **Slot 32 (`minecraft:book`):** `Manage Orders`
  - **Slot 34 (`minecraft:iron_ore`):** `Direct Mode`

Across the 5 sub-group tiles in `024-farming-garden.json`, **79 products** are listed in lore, **0 of which exist in [bazaar_routes.json](file:///C:/Development/Bazaar%20Flipper/mod/src/main/resources/bazaar_routes.json)** because `run-001-bazaar-captures` captured the `Farming ➜ Garden` hub screen without clicking into slots `11..15`.

### 1.1 Sub-group: `Mutations` (Slot 15 — All 39 Bazaar-Tradable Garden / Greenhouse Mutations)

All 39 `▶` entries from slot `15` of `024-farming-garden.json`, in exact lore order, with `GuiBazaarMarketSource.normalizeItemId(...)` slug, Hypixel Bazaar `product_id` notes, and `bazaar_routes.json` status:

| # | `/bz` Lore Display Name | `normalizeItemId` Slug | Hypixel `product_id` | In `bazaar_routes.json`? |
|---|---|---|---|---|
| 1 | `Veilshroom` | `VEILSHROOM` | `VEILSHROOM` *(do NOT confuse with `VEILSHROOM_BUNCH` in Woods & Fishes ➜ Torrhus Canyon)* | No |
| 2 | `Ashwreath` | `ASHWREATH` | `ASHWREATH` | No |
| 3 | `Shellfruit` | `SHELLFRUIT` | `SHELLFRUIT` | No |
| 4 | `Duskbloom` | `DUSKBLOOM` | `DUSKBLOOM` | No |
| 5 | `Shadevine` | `SHADEVINE` | `SHADEVINE` | No |
| 6 | `Chorus Fruit` | `CHORUS_FRUIT` | `CHORUS_FRUIT` | No |
| 7 | `Creambloom` | `CREAMBLOOM` | `CREAMBLOOM` | No |
| 8 | `Lonelily` | `LONELILY` | `LONELILY` | No |
| 9 | `Chloronite` | `CHLORONITE` | `CHLORONITE` | No |
| 10 | `Witherbloom` | `WITHERBLOOM` | `WITHERBLOOM` | No |
| 11 | `Magic Jellybean` | `MAGIC_JELLYBEAN` | `MAGIC_JELLYBEAN` | No |
| 12 | `Cindershade` | `CINDERSHADE` | `CINDERSHADE` | No |
| 13 | `PlantBoy Advance` | `PLANTBOY_ADVANCE` | `PLANTBOY_ADVANCE` | No |
| 14 | `Cheesebite` | `CHEESEBITE` | `CHEESEBITE` | No |
| 15 | `Scourroot` | `SCOURROOT` | `SCOURROOT` | No |
| 16 | `Startlevine` | `STARTLEVINE` | `STARTLEVINE` | No |
| 17 | `Choconut` | `CHOCONUT` | `CHOCONUT` | No |
| 18 | `Thunderling` | `THUNDERLING` | `THUNDERLING` | No |
| 19 | `Do-not-eat-shroom` | `DO_NOT_EAT_SHROOM` | `DO_NOT_EAT_SHROOM` *(Hypixel API title-cases as `Do Not Eat Shroom` without hyphens)* | No |
| 20 | `Chocoberry` | `CHOCOBERRY` | `CHOCOBERRY` | No |
| 21 | `Puffercloud` | `PUFFERCLOUD` | `PUFFERCLOUD` | No |
| 22 | `Blastberry` | `BLASTBERRY` | `BLASTBERRY` | No |
| 23 | `All-in Aloe` | `ALL_IN_ALOE` | `ALL_IN_ALOE` *(Hypixel API title-cases as `All In Aloe` without hyphen)* | No |
| 24 | `Glasscorn` | `GLASSCORN` | `GLASSCORN` | No |
| 25 | `Stoplight Petal` | `STOPLIGHT_PETAL` | `STOPLIGHT_PETAL` | No |
| 26 | `Thornshade` | `THORNSHADE` | `THORNSHADE` | No |
| 27 | `Fleshtrap` | `FLESHTRAP` | `FLESHTRAP` | No |
| 28 | `Noctilume` | `NOCTILUME` | `NOCTILUME` | No |
| 29 | `Zombud` | `ZOMBUD` | `ZOMBUD` | No |
| 30 | `Phantomleaf` | `PHANTOMLEAF` | `PHANTOMLEAF` | No |
| 31 | `Coalroot` | `COALROOT` | `COALROOT` | No |
| 32 | `Dustgrain` | `DUSTGRAIN` | `DUSTGRAIN` | No |
| 33 | `Godseed` | `GODSEED` | `GODSEED` | No |
| 34 | `Snoozling` | `SNOOZLING` | `SNOOZLING` | No |
| 35 | `Soggybud` | `SOGGYBUD` | `SOGGYBUD` | No |
| 36 | `Gloomgourd` | `GLOOMGOURD` | `GLOOMGOURD` | No |
| 37 | `Turtlellini` | `TURTLELLINI` | `TURTLELLINI` | No |
| 38 | `Timestalk` | `TIMESTALK` | `TIMESTALK` | No |
| 39 | `Devourer` | `DEVOURER` | `DEVOURER` | No |

> **Why 39 and not 40?** Hypixel SkyBlock has 40 Greenhouse Crop Mutations, of which **39 are Bazaar-tradable**. The 40th mutation (`Jerryflower` / `JERRYFLOWER`) is **Co-op Soulbound** and cannot be traded on the Bazaar, matching `024-farming-garden.json`'s `"39 products"`.

### 1.2 Other 4 Sub-groups in `024-farming-garden.json` (40 Additional Missing Garden Routes)

None of these 40 items are in `bazaar_routes.json` either (`0` entries under `Farming -> Garden`):

- **Slot 11 — `Rare Crops` (`6`):** `Cropie`, `Squash`, `Fermento`, `Condensed Fermento`, `Helianthus`, `Condensed Helianthus`.
- **Slot 12 — `Sprayonator` (`7`):** `Compost`, `Dung`, `Tasty Cheese`, `Jelly`, `Plant Matter`, `Honey Jar`, `Moondew`.
- **Slot 13 — `Other` (`17`):** `Compost Bundle`, `Wriggling Larva`, `Fine Flour`, `Potted Cactus`, `Warty`, `Fire in a Bottle`, `Tool Exp Capsule`, `Plot Eraser`, `Filled Rosewater Flask`, `Prickly Kiss`, `Ethereal Vine`, `Iridium`, `Dead Plant`, `Bachelor's Rose`, `Visitors' Gratitude`, `Locust Larva`, `"Fragranced" Brown Mushroom "Paste"`.
- **Slot 14 — `Garden Chips` (`10`):** `Vermin Vaporizer Chip`, `Synthesis Chip`, `Sowledge Chip`, `Mechamind Chip`, `Hypercharge Chip`, `Evergreen Chip`, `Overdrive Chip`, `Cropshot Chip`, `Quickdraw Chip`, `Rarefinder Chip`.

### 1.3 Other Garden / Feast / Crop Captures in `runs/run-001-bazaar-captures/`

Scanning all 309 `.json` files in `runs/run-001-bazaar-captures/` found:
- `024-farming-garden.json` is the **only** Garden menu capture.
- [015-farming-sunflower.json](file:///C:/Development/Bazaar%20Flipper/runs/run-001-bazaar-captures/session-20261225-055051/015-farming-sunflower.json) (`Farming ➜ Sunflower`: `Sunflower`, `Enchanted Sunflower`, `Compacted Sunflower`), [016-farming-moonflower.json](file:///C:/Development/Bazaar%20Flipper/runs/run-001-bazaar-captures/session-20261225-055051/016-farming-moonflower.json) (`Moonflower`, `Enchanted Moonflower`, `Compacted Moonflower`), and [017-farming-wild-rose.json](file:///C:/Development/Bazaar%20Flipper/runs/run-001-bazaar-captures/session-20261225-055051/017-farming-wild-rose.json) (`Wild Rose`, `Enchanted Wild Rose`, `Compacted Wild Rose`) **are** fully present in `bazaar_routes.json`.
- [038-events-feast.json](file:///C:/Development/Bazaar%20Flipper/runs/run-001-bazaar-captures/session-20261225-055615/038-events-feast.json) (`Events ➜ Feast`: `Feast Flask`, `Aggourdian`, `Cornucopia`, `Cane Knot`, `Floral Gelatin`, `Designer Coffee Beans`, `Salted Sunflower Seeds`, `Crystalized Moonlight`, `Botroot`, `Deepfries`, `Carrot Zest`, `Feastfungus`, `Cactus Flower`, `Melon Juice`) **is** also present in `bazaar_routes.json` under `Oddities -> Events -> Feast`.
- **Related unclicked sub-hub (`Gemstones`):** [042-mining-gemstones.json](file:///C:/Development/Bazaar%20Flipper/runs/run-001-bazaar-captures/session-20261225-055051/042-mining-gemstones.json) (`Mining ➜ Gemstones`) lists 12 gemstone families (`Jade`, `Amber`, `Topaz`, `Sapphire`, `Amethyst`, `Jasper`, `Ruby`, `Opal`, `Onyx`, `Aquamarine`, `Citrine`, `Peridot` × 5 tiers = `60` products) whose tiles were not clicked into, so those `60` gemstone routes are also absent from `bazaar_routes.json` (`ROUGH_*_GEM` / `FLAWED_*_GEM` / `FINE_*_GEM` / `FLAWLESS_*_GEM` / `PERFECT_*_GEM`).

---

## 2. Why `HypixelBazaarApiSource` Produces Unsearchable or Non-`/bz` Items

In [HypixelBazaarApiSource.kt](file:///C:/Development/Bazaar%20Flipper/mod/src/main/kotlin/com/bazaarflipper/market/HypixelBazaarApiSource.kt#L68-L94) (and identically via `CoflnetBazaarSource.kt:74`), every `product_id` returned by `GET /v2/skyblock/bazaar` is turned into a `BazaarQuote` with:
- `itemId = productId` (raw Hypixel API ID)
- `displayName = formatDisplayName(productId)` — splits on `_` and title-cases each word.

Then [BazaarAutomationEngine.kt](file:///C:/Development/Bazaar%20Flipper/mod/src/main/kotlin/com/bazaarflipper/client/BazaarAutomationEngine.kt#L351-L364) tries `routeIndex.routeFor(targetItemName)` (`GuiBazaarMarketSource.normalizeItemId(itemNameOrId)`); if missing or on `SEARCH_SIGN`, [BazaarAutomationEngine.kt](file:///C:/Development/Bazaar%20Flipper/mod/src/main/kotlin/com/bazaarflipper/client/BazaarAutomationEngine.kt#L679) types `TextSanitizer.buildSignSearchQuery(targetItemName)` into the Bazaar Search sign and [BazaarScreenClassifier.findProductSlot](file:///C:/Development/Bazaar%20Flipper/mod/src/main/kotlin/com/bazaarflipper/client/BazaarScreenClassifier.kt#L226-L243) matches `slot.displayName` against `targetItemName` / `normalizeItemId(targetItemName)`.

This breaks in **5 distinct ways**:

### Failure Mode 1 — No `/bz` Allowlist or Clone-Server Filter
`HypixelBazaarApiSource` keeps **all** live Hypixel `product_id`s without checking whether the item exists in the clone server's `/bz` menu (`bazaar_routes.json` + captured `/bz` screens). Any Hypixel-only or newer/removed product on the clone server gets selected as a flip, searched on the sign, yields **0 matching search results**, and stalls automation.

### Failure Mode 2 — Legacy Minecraft Data-Value / Internal IDs
Hypixel's Bazaar API still uses pre-1.13 Bukkit/MC 1.8 IDs, whereas the 26.3 `/bz` UI (and `bazaar_routes.json`) uses modern SkyBlock display names:

| Hypixel `product_id` | Current `formatDisplayName(...)` | Actual `/bz` Display Name | `bazaar_routes.json` Key |
|---|---|---|---|
| `INK_SACK:3` | `Ink Sack:3` | `Cocoa Beans` | `COCOA_BEANS` |
| `INK_SACK:4` | `Ink Sack:4` | `Lapis Lazuli` | `LAPIS_LAZULI` |
| `CARROT_ITEM` | `Carrot Item` | `Carrot` | `CARROT` |
| `POTATO_ITEM` | `Potato Item` | `Potato` | `POTATO` |
| `NETHER_STALK` | `Nether Stalk` | `Nether Wart` | `NETHER_WART` |
| `RAW_FISH:1` | `Raw Fish:1` | `Raw Salmon` | `RAW_SALMON` |
| `RAW_FISH:2` | `Raw Fish:2` | `Clownfish` / `Tropical Fish` | *(check clone server)* |
| `RAW_FISH:3` | `Raw Fish:3` | `Pufferfish` | `PUFFERFISH` |
| `LOG:1` / `LOG:2` / `LOG:3` | `Log:1` / `Log:2` / `Log:3` | `Spruce Log` / `Birch Log` / `Jungle Log` | `SPRUCE_LOG` / `BIRCH_LOG` / `JUNGLE_LOG` |
| `LOG_2` / `LOG_2:1` | `Log 2` / `Log 2:1` | `Acacia Log` / `Dark Oak Log` | `ACACIA_LOG` / `DARK_OAK_LOG` |
| `HUGE_MUSHROOM_1` / `HUGE_MUSHROOM_2` | `Huge Mushroom 1` / `2` | `Brown Mushroom Block` / `Red Mushroom Block` | `BROWN_MUSHROOM_BLOCK` / `RED_MUSHROOM_BLOCK` |
| `MELON` / `MELON_BLOCK` | `Melon` / `Melon Block` | `Melon Slice` / `Melon` | `MELON_SLICE` / `MELON` |
| `WATER_LILY` | `Water Lily` | `Lily Pad` | `LILY_PAD` |
| `PORK` | `Pork` | `Raw Porkchop` | `RAW_PORKCHOP` |
| `SULPHUR` | `Sulphur` | `Gunpowder` | `GUNPOWDER` |

*(Plus `ROUGH_RUBY_GEM` -> `Rough Ruby Gemstone` when Gemstones are mapped, and legacy variants like `RABBIT_HIDE`, `RAW_CHICKEN`, `RAW_BEEF`, `MUTTON`, `WOOL`, `COBBLESTONE`, etc. — verify exact keys directly against `bazaar_routes.json`.)*

### Failure Mode 3 — Prefix/Suffix Word-Order Inversions (`SHARD_`, `ESSENCE_`, `ENCHANTMENT_`)
`bazaar_routes.json` has `326` Shards, `11` Essences, and `34` Enchantments, and **none** of them start with `SHARD_`, `ESSENCE_`, or `ENCHANTMENT_` in the `/bz` menu:

- **Shards (`326` in `bazaar_routes.json`):**
  - Hypixel API: `SHARD_CROW` → `formatDisplayName` = `"Shard Crow"`
  - `/bz` & `bazaar_routes.json`: `CROW_SHARD` → `"Crow Shard"` (and e.g. `ABYSSAL_LANTERNFISH_SHARD`)
  - Because `normalizeItemId("Shard Crow") == "SHARD_CROW"` != `"CROW_SHARD"`, both `routeFor(...)` AND `findProductSlot(...)` fail, and sign search for `"Shard Crow"` misses or can behave inconsistently if `Shard` matches too many items!
- **Essences (`11` in `bazaar_routes.json`):**
  - Hypixel API: `ESSENCE_WITHER` → `formatDisplayName` = `"Essence Wither"`
  - `/bz` & `bazaar_routes.json`: `WITHER_ESSENCE` → `"Wither Essence"` (`CRIMSON_ESSENCE`, `DIAMOND_ESSENCE`, `DRAGON_ESSENCE`, `FOREST_ESSENCE`, `FOSSIL_ESSENCE`, `GOLD_ESSENCE`, `ICE_ESSENCE`, `SAFARI_ESSENCE`, `SPIDER_ESSENCE`, `UNDEAD_ESSENCE`, `WITHER_ESSENCE`).
- **Enchantments (`34` in `bazaar_routes.json`, all Arabic numerals):**
  - Hypixel API: `ENCHANTMENT_ABSORB_1` → `"Enchantment Absorb 1"` vs `/bz`: `ABSORB_1` → `"Absorb 1"`.
  - Hypixel API: `ENCHANTMENT_ULTIMATE_BANK_1` / `ENCHANTMENT_ULTIMATE_ONE_FOR_ALL_1` → `"Enchantment Ultimate One For All 1"` vs `/bz`: `ONE_FOR_ALL_1` → `"One For All 1"` (both `ENCHANTMENT_` and `ULTIMATE_` stripped!).
  - Furthermore, `bazaar_routes.json` only has **34** enchantment entries (only specific tiers like `Absorb 1`, `Execute 6`, `One For All 1`), whereas Hypixel's API returns hundreds of `ENCHANTMENT_*` tiers (`_1`..`_10`) that do **not** exist in the clone server's `/bz` menu!

### Failure Mode 4 — Hyphens, Apostrophes, and Roman-Numeral Casing
Even when the word order matches, `95 / 1,217` keys in `bazaar_routes.json` differ from `formatDisplayName(key)` on punctuation or casing:
- **Hyphens:** `DO_NOT_EAT_SHROOM` (`Do-not-eat-shroom`), `ALL_IN_ALOE` (`All-in Aloe`), `COUNTER_STRIKE_5` (`Counter-Strike 5`), `TRIPLE_STRIKE_5` (`Triple-Strike 5`), `BOB_OMB` (`Bob-omb`), `BLOOD_SOAKED_COINS` (`Blood-Soaked Coins`). `normalizeItemId` strips hyphens cleanly (`DO_NOT_EAT_SHROOM`), **but** sign search types `displayName` — if `formatDisplayName` puts spaces instead of hyphens (`"Do Not Eat Shroom"`), a literal substring `/bz` search for `"Do Not Eat"` can fail to match `"Do-not-eat-shroom"`!
- **Apostrophes:** `AGATHAS_COUPON` (`Agatha's Coupon`), `BACHELORS_ROSE` (`Bachelor's Rose`), `VISITORS_GRATITUDE` (`Visitors' Gratitude`). Sign search for `"Agathas Coupon"` will **not** substring-match `"Agatha's Coupon"`!
- **Roman numerals:** `ACACIA_MINION_XII_UPGRADE_STONE` → `formatDisplayName` gives `"Acacia Minion Xii Upgrade Stone"`; `normalizeItemId` matches case-insensitively, though the display string looks malformed.

### Failure Mode 5 — Sign 15-Char / 90px Truncation vs `bazaar_routes.json`
`TextSanitizer.buildSignSearchQuery(targetItemName)` truncates to `15` chars / `90` px when `SEARCH_SIGN` is used. If `targetItemName` is `"Enchantment Ultimate One For All 1"` or `"Ink Sack:3"` or `"Shard Abyssal Lanternfish"`, `buildSignSearchQuery` picks words from the wrong prefix (`"Enchantment"` or `"Ink Sack:3"`), whereas resolving `product_id` to the exact `/bz` `displayName` (e.g., `"One For All 1"`, `"Cocoa Beans"`, `"Abyssal Lanternfish Shard"`) + using `MENU_TRAVERSAL` via `bazaar_routes.json` avoids sign-search ambiguity entirely.

---

## 3. Recommended Resolution & Allowlist Strategy

1. **Extend `bazaar_routes.json` (by capturing the 5 Garden sub-screens + 12 Gemstone sub-screens, or seeding routes from verified captures):**
   - Capture `Farming ➜ Garden` slots `11..15` (`Rare Crops`, `Sprayonator`, `Other`, `Garden Chips`, `Mutations`) to add the `79` Garden items (including all `39` Mutations) with real route arrays `["Farming", "Garden", "<SubGroup>", "<Item Display Name>"]`.
   - Capture `Mining ➜ Gemstones` slots `10..16, 20..24` to add the `60` Gemstone items (`["Mining", "Gemstones", "<Gem>", "<Tier Gem>"]`).
   - Treat `bazaar_routes.json` (or an explicit `verified_bz_items` set built from it + verified aliases) as the **strict allowlist** for what can be traded on this server.

2. **Resolve Hypixel `product_id` → Canonical `/bz` Item (`canonicalSlug` + `canonicalDisplayName`) inside `HypixelBazaarApiSource` / `CoflnetBazaarSource`:**
   Use a deterministic lookup order against `BazaarRouteIndex`:
   1. **Explicit `HYPIXEL_ID_ALIASES` map** for legacy MC IDs (`INK_SACK:3 -> COCOA_BEANS`, `INK_SACK:4 -> LAPIS_LAZULI`, `CARROT_ITEM -> CARROT`, `POTATO_ITEM -> POTATO`, `NETHER_STALK -> NETHER_WART`, `RAW_FISH:1 -> RAW_SALMON`, `RAW_FISH:3 -> PUFFERFISH`, `LOG:1 -> SPRUCE_LOG`, `LOG:2 -> BIRCH_LOG`, `LOG:3 -> JUNGLE_LOG`, `LOG_2 -> ACACIA_LOG`, `LOG_2:1 -> DARK_OAK_LOG`, `HUGE_MUSHROOM_1 -> BROWN_MUSHROOM_BLOCK`, `HUGE_MUSHROOM_2 -> RED_MUSHROOM_BLOCK`, `MELON -> MELON_SLICE`, `MELON_BLOCK -> MELON`, `WATER_LILY -> LILY_PAD`, `PORK -> RAW_PORKCHOP`, `SULPHUR -> GUNPOWDER`, etc.).
   2. **Direct `normalizeItemId(productId)` hit** in `BazaarRouteIndex` (covers ~1,000+ regular items and all 39 Garden Mutations once added, including `DO_NOT_EAT_SHROOM` → `"Do-not-eat-shroom"`, `ALL_IN_ALOE` → `"All-in Aloe"`, `AGATHAS_COUPON` → `"Agatha's Coupon"` — using the **route's leaf display name** instead of `formatDisplayName(productId)`!).
   3. **Prefix-to-suffix / prefix-strip rules** before checking `BazaarRouteIndex`:
      - `SHARD_<X>` → `<X>_SHARD` (also handle `SHARD_<X>` exceptions if any exist in `326` shards)
      - `ESSENCE_<X>` → `<X>_ESSENCE`
      - `ENCHANTMENT_ULTIMATE_<X>` → `<X>`
      - `ENCHANTMENT_<X>` → `<X>`
      - `*_GEM` (`ROUGH_RUBY_GEM` etc.) → `*_GEMSTONE` (e.g., `ROUGH_RUBY_GEMSTONE` once Gemstone routes are added, since `/bz` lore shows `Rough Ruby Gemstone`, not `Rough Ruby Gem`!).
   4. **Strict `/bz` gate (`allowUnmappedApiItems` default `false`, or at least reject from automation/scoring candidates):** if a Hypixel `product_id` does **not** resolve to a verified `/bz` entry in `BazaarRouteIndex` (after applying aliases + Garden/Gemstone capture routes), **drop or mark it non-tradable** so the flipper never selects an unsearchable or clone-absent item (such as the ~300+ Hypixel `ENCHANTMENT_*` tiers not present in the clone server's 34-enchantment `/bz` menu, or `JERRYFLOWER`-style non-tradables).

3. **Canonical Quote `itemId` & `displayName`:**
   When resolved, store `itemId = canonicalSlug` (matching `GuiBazaarMarketSource` and `BazaarRouteIndex` keys, e.g. `COCOA_BEANS`, `CROW_SHARD`, `WITHER_ESSENCE`, `DO_NOT_EAT_SHROOM`) and `displayName = route.last()` (exact `/bz` name, e.g. `"Cocoa Beans"`, `"Crow Shard"`, `"Do-not-eat-shroom"`, `"Agatha's Coupon"`). That way:
   - `HypixelBazaarApiSource`, `GuiBazaarMarketSource`, `BazaarRouteIndex`, `BazaarOrderTracker`, and `RealizedProfitLedger` all share the **exact same `itemId`** (fixing duplicate/split tracking between `"INK_SACK:3"` and `"Cocoa Beans"`!).
   - Both `MENU_TRAVERSAL` and `SEARCH_SIGN` receive the exact in-game `/bz` `displayName` with accurate hyphens/apostrophes.
