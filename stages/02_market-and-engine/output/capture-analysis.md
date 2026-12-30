# Stage 02 Clone-Server Bazaar Capture Analysis (`run-001-bazaar-captures`)

Complete analysis of all **309** captured container screen JSON files across **3** capture sessions under `runs/run-001-bazaar-captures/`.

## Executive Summary

- **Sessions captured:** `session-20261225-055051` (162 files, primarily **Direct Mode**), `session-20261225-055615` (80 files, **Advanced Mode** + order/graph flows), `session-20261225-055812` (67 files, **Advanced Mode** + full buy/sell order placement & flip flow).
- **Distinct screen titles:** `188` across `16` screen types (zero unclassified screens).
- **Distinct Bazaar items captured:** **1219** product-tile items (**1217** with live prices, **2** captured only while `Loading...`), plus **70** additional items appearing only in `▶ <Name> <sell> | <buy>` category-preview lines (**1289** distinct items total).
- **Critical server view-mode finding:** Slot `34` / `43` / `52` toggles between **`Direct Mode`** (`minecraft:iron_ore`, prices only) and **`Advanced Mode`** (`minecraft:gold_ore`, prices + active offer/order counts + 7-day insta-buy/insta-sell volumes + 7d avg price + category arrow previews).
- **Critical price-direction finding:** On this clone server (matching Hypixel), `Buy price:` / `Buy Instantly` / `Create Sell Offer -> Top Offers` is the **lowest Sell Offer** (`BazaarQuote.sellOfferPrice`), while `Sell price:` / `Sell Instantly` / `Create Buy Order -> Top Orders` is the **highest Buy Order** (`BazaarQuote.buyOrderPrice`).

### Screen Type Distribution

| Screen Type | Count | Description |
|---|---:|---|
| `product-list` | 161 | Sub-category or paged list of individual Bazaar product tiles (`Buy price:` / `Sell price:` / `Loading...`) |
| `main/category` | 42 | Top-level category tab screen (`Bazaar ➜ Combat`, `Farming`, `Mining`, `Woods & Fishes`, `Oddities`) |
| `item-detail` | 30 | Single-item action & order-book screen (`Buy Instantly`, `Sell Instantly`, `Create Buy Order`, `Create Sell Offer`) |
| `product-group` | 11 | Intermediate grouping screen linking to sub-lists (`N products`, `▶ ...`, `Click to view products!`) |
| `product-group+list` | 9 | Mixed screen containing both single-product tiles (`Buy price:`) and multi-product group tiles (`Click to view products!`) |
| `manage-orders` | 9 | Co-op Bazaar Orders management screen (`Co-op Bazaar Orders`) |
| `confirm-action` | 9 | Price-deviation warning countdown (`Confirm` / `WARNING`) or whole-inventory sell confirm (`Are you sure?`) |
| `create-buy-order-qty` | 7 | Buy order quantity picker (`How many do you want?`) |
| `instant-buy` | 6 | Instant-buy quantity picker (`<Item> ➜ Instant Buy`) |
| `create-sell-offer-price` | 6 | Sell offer unit-price picker (`At what price are you selling?`) |
| `create-buy-order-price` | 5 | Buy order unit-price picker (`How much do you want to pay?`) |
| `confirm-buy-order` | 5 | Final buy order submission screen (`Confirm Buy Order`) |
| `order-options` | 4 | Active order management/cancel/flip screen (`Order options`) |
| `confirm-sell-offer` | 3 | Final sell offer submission screen (`Confirm Sell Offer`) |
| `settings` | 1 | Bazaar settings screen (`Bazaar ➜ Settings`) |
| `item-graphs` | 1 | ASCII historical price/volume graph screen (`<Item> ➜ Graphs`) |

---

## 1. File Inventory (All 309 Captures)

| Relative Path | Title | `containerSlotCount` | Non-Empty Container Slots | Screen Type |
|---|---|---:|---:|---|
| `session-20261225-055051/001-bazaar-combat.json` | `Bazaar ➜ Combat` | 54 | 43 | `main/category` |
| `session-20261225-055051/002-bazaar-farming.json` | `Bazaar ➜ Farming` | 54 | 49 | `main/category` |
| `session-20261225-055051/003-bazaar-mining.json` | `Bazaar ➜ Mining` | 54 | 54 | `main/category` |
| `session-20261225-055051/004-bazaar-woods-fishes.json` | `Bazaar ➜ Woods & Fishes` | 54 | 48 | `main/category` |
| `session-20261225-055051/005-bazaar-oddities.json` | `Bazaar ➜ Oddities` | 54 | 46 | `main/category` |
| `session-20261225-055051/006-farming-wheat-seeds.json` | `Farming ➜ Wheat & Seeds` | 36 | 36 | `product-list` |
| `session-20261225-055051/007-farming-carrot.json` | `Farming ➜ Carrot` | 36 | 36 | `product-list` |
| `session-20261225-055051/008-farming-potato.json` | `Farming ➜ Potato` | 36 | 36 | `product-list` |
| `session-20261225-055051/009-farming-pumpkin.json` | `Farming ➜ Pumpkin` | 36 | 36 | `product-list` |
| `session-20261225-055051/010-farming-melon.json` | `Farming ➜ Melon` | 36 | 36 | `product-list` |
| `session-20261225-055051/011-farming-mushrooms.json` | `Farming ➜ Mushrooms` | 45 | 45 | `product-list` |
| `session-20261225-055051/012-farming-cocoa-beans.json` | `Farming ➜ Cocoa Beans` | 36 | 36 | `product-list` |
| `session-20261225-055051/013-farming-cactus.json` | `Farming ➜ Cactus` | 36 | 36 | `product-list` |
| `session-20261225-055051/014-farming-sugar-cane.json` | `Farming ➜ Sugar Cane` | 36 | 36 | `product-list` |
| `session-20261225-055051/015-farming-sunflower.json` | `Farming ➜ Sunflower` | 36 | 36 | `product-list` |
| `session-20261225-055051/016-farming-moonflower.json` | `Farming ➜ Moonflower` | 36 | 36 | `product-list` |
| `session-20261225-055051/017-farming-wild-rose.json` | `Farming ➜ Wild Rose` | 36 | 36 | `product-list` |
| `session-20261225-055051/018-farming-leather-beef.json` | `Farming ➜ Leather & Beef` | 36 | 36 | `product-list` |
| `session-20261225-055051/019-farming-pork.json` | `Farming ➜ Pork` | 36 | 36 | `product-list` |
| `session-20261225-055051/020-farming-chicken-feather.json` | `Farming ➜ Chicken & Feather` | 45 | 45 | `product-list` |
| `session-20261225-055051/021-farming-mutton-wool.json` | `Farming ➜ Mutton & Wool` | 36 | 36 | `product-list` |
| `session-20261225-055051/022-farming-rabbit.json` | `Farming ➜ Rabbit` | 45 | 45 | `product-list` |
| `session-20261225-055051/023-farming-nether-warts.json` | `Farming ➜ Nether Warts` | 36 | 36 | `product-list` |
| `session-20261225-055051/024-farming-garden.json` | `Farming ➜ Garden` | 36 | 36 | `product-group` |
| `session-20261225-055051/025-mining-cobblestone.json` | `Mining ➜ Cobblestone` | 36 | 36 | `product-list` |
| `session-20261225-055051/026-mining-coal.json` | `Mining ➜ Coal` | 36 | 36 | `product-list` |
| `session-20261225-055051/027-mining-coal.json` | `Mining ➜ Coal` | 36 | 35 | `product-list` |
| `session-20261225-055051/028-mining-copper.json` | `Mining ➜ Copper` | 36 | 36 | `product-list` |
| `session-20261225-055051/029-mining-iron.json` | `Mining ➜ Iron` | 36 | 36 | `product-list` |
| `session-20261225-055051/030-mining-gold.json` | `Mining ➜ Gold` | 36 | 36 | `product-list` |
| `session-20261225-055051/031-mining-diamond.json` | `Mining ➜ Diamond` | 36 | 36 | `product-list` |
| `session-20261225-055051/032-mining-lapis.json` | `Mining ➜ Lapis` | 36 | 36 | `product-list` |
| `session-20261225-055051/033-mining-emerald.json` | `Mining ➜ Emerald` | 36 | 36 | `product-list` |
| `session-20261225-055051/034-mining-redstone.json` | `Mining ➜ Redstone` | 36 | 36 | `product-list` |
| `session-20261225-055051/035-mining-obsidian.json` | `Mining ➜ Obsidian` | 36 | 36 | `product-list` |
| `session-20261225-055051/036-mining-end-stone.json` | `Mining ➜ End Stone` | 36 | 36 | `product-list` |
| `session-20261225-055051/037-mining-flint-gravel.json` | `Mining ➜ Flint & Gravel` | 36 | 36 | `product-list` |
| `session-20261225-055051/038-mining-sand.json` | `Mining ➜ Sand` | 36 | 36 | `product-list` |
| `session-20261225-055051/039-mining-ice.json` | `Mining ➜ Ice` | 36 | 36 | `product-list` |
| `session-20261225-055051/040-mining-snow.json` | `Mining ➜ Snow` | 36 | 36 | `product-list` |
| `session-20261225-055051/041-mining-hard-stone.json` | `Mining ➜ Hard Stone` | 36 | 36 | `product-list` |
| `session-20261225-055051/042-mining-gemstones.json` | `Mining ➜ Gemstones` | 45 | 45 | `product-group` |
| `session-20261225-055051/043-mining-goblin-eggs.json` | `Mining ➜ Goblin Eggs` | 36 | 36 | `product-list` |
| `session-20261225-055051/044-mining-dwarven-mines.json` | `Mining ➜ Dwarven Mines` | 45 | 45 | `product-list` |
| `session-20261225-055051/045-mining-forge.json` | `Mining ➜ Forge` | 45 | 45 | `product-list` |
| `session-20261225-055051/046-mining-crystal-hollows.json` | `Mining ➜ Crystal Hollows` | 45 | 45 | `product-list` |
| `session-20261225-055051/047-mining-crimson-isle.json` | `Mining ➜ Crimson Isle` | 36 | 36 | `product-group` |
| `session-20261225-055051/048-mining-glacite-tunnels.json` | `Mining ➜ Glacite Tunnels` | 54 | 54 | `product-list` |
| `session-20261225-055051/049-mining-glacite-tunnels.json` | `Mining ➜ Glacite Tunnels` | 54 | 53 | `product-list` |
| `session-20261225-055051/050-mining-fossils.json` | `Mining ➜ Fossils` | 45 | 45 | `product-list` |
| `session-20261225-055051/051-combat-rotten-flesh.json` | `Combat ➜ Rotten Flesh` | 36 | 36 | `product-list` |
| `session-20261225-055051/052-combat-bone.json` | `Combat ➜ Bone` | 36 | 36 | `product-list` |
| `session-20261225-055051/053-bazaar-combat.json` | `Bazaar ➜ Combat` | 54 | 43 | `main/category` |
| `session-20261225-055051/054-combat-arachnids.json` | `Combat ➜ Arachnids` | 45 | 45 | `product-list` |
| `session-20261225-055051/055-combat-gunpowder.json` | `Combat ➜ Gunpowder` | 36 | 36 | `product-list` |
| `session-20261225-055051/056-combat-ender-pearl.json` | `Combat ➜ Ender Pearl` | 36 | 36 | `product-list` |
| `session-20261225-055051/057-bazaar-combat.json` | `Bazaar ➜ Combat` | 54 | 43 | `main/category` |
| `session-20261225-055051/058-combat-ghast-tear.json` | `Combat ➜ Ghast Tear` | 36 | 36 | `product-list` |
| `session-20261225-055051/059-combat-slimes.json` | `Combat ➜ Slimes` | 36 | 36 | `product-list` |
| `session-20261225-055051/060-combat-magma-cream.json` | `Combat ➜ Magma Cream` | 36 | 36 | `product-list` |
| `session-20261225-055051/061-bazaar-combat.json` | `Bazaar ➜ Combat` | 54 | 43 | `main/category` |
| `session-20261225-055051/062-combat-blaze-rod.json` | `Combat ➜ Blaze Rod` | 36 | 36 | `product-list` |
| `session-20261225-055051/063-combat-the-end.json` | `Combat ➜ The End` | 36 | 36 | `product-group+list` |
| `session-20261225-055051/064-combat-crimson-isle.json` | `Combat ➜ Crimson Isle` | 36 | 36 | `product-group` |
| `session-20261225-055051/065-combat-slayers.json` | `Combat ➜ Slayers` | 36 | 36 | `product-group` |
| `session-20261225-055051/066-slayers-revenant-horror.json` | `Slayers ➜ Revenant Horror` | 36 | 36 | `product-list` |
| `session-20261225-055051/067-slayers-tarantula-broodfather.json` | `Slayers ➜ Tarantula Broodfather` | 36 | 36 | `product-list` |
| `session-20261225-055051/068-slayers-sven-packmaster.json` | `Slayers ➜ Sven Packmaster` | 36 | 36 | `product-list` |
| `session-20261225-055051/069-slayers-voidgloom-seraph.json` | `Slayers ➜ Voidgloom Seraph` | 45 | 45 | `product-list` |
| `session-20261225-055051/070-slayers-inferno-demonlord.json` | `Slayers ➜ Inferno Demonlord` | 45 | 45 | `product-list` |
| `session-20261225-055051/071-crimson-isle-mob-drops.json` | `Crimson Isle ➜ Mob Drops` | 45 | 45 | `product-list` |
| `session-20261225-055051/072-crimson-isle-mini-bosses.json` | `Crimson Isle ➜ Mini Bosses` | 36 | 36 | `product-list` |
| `session-20261225-055051/073-crimson-isle-special.json` | `Crimson Isle ➜ Special` | 36 | 36 | `product-list` |
| `session-20261225-055051/074-the-end-dragon-fragments.json` | `The End ➜ Dragon Fragments` | 45 | 45 | `product-list` |
| `session-20261225-055051/075-the-end-draconic-sacrifice.json` | `The End ➜ Draconic Sacrifice` | 36 | 36 | `product-list` |
| `session-20261225-055051/076-combat-catacombs.json` | `Combat ➜ Catacombs` | 36 | 36 | `product-group` |
| `session-20261225-055051/077-catacombs-special-fragments.json` | `Catacombs ➜ Special Fragments` | 36 | 36 | `product-list` |
| `session-20261225-055051/078-catacombs-mob-drops.json` | `Catacombs ➜ Mob Drops` | 36 | 36 | `product-list` |
| `session-20261225-055051/079-catacombs-secret-drops.json` | `Catacombs ➜ Secret Drops` | 36 | 36 | `product-list` |
| `session-20261225-055051/080-catacombs-catacombs-misc.json` | `Catacombs ➜ Catacombs Misc.` | 36 | 36 | `product-list` |
| `session-20261225-055051/081-mining-glacite-tunnels.json` | `Mining ➜ Glacite Tunnels` | 54 | 54 | `product-list` |
| `session-20261225-055051/082-crimson-isle-glowstone.json` | `Crimson Isle ➜ Glowstone` | 36 | 36 | `product-list` |
| `session-20261225-055051/083-crimson-isle-netherrack.json` | `Crimson Isle ➜ Netherrack` | 36 | 36 | `product-list` |
| `session-20261225-055051/084-crimson-isle-quartz.json` | `Crimson Isle ➜ Quartz` | 36 | 36 | `product-list` |
| `session-20261225-055051/085-crimson-isle-red-sand.json` | `Crimson Isle ➜ Red Sand` | 36 | 36 | `product-list` |
| `session-20261225-055051/086-crimson-isle-sulphur.json` | `Crimson Isle ➜ Sulphur` | 36 | 36 | `product-list` |
| `session-20261225-055051/087-crimson-isle-mycelium.json` | `Crimson Isle ➜ Mycelium` | 36 | 36 | `product-list` |
| `session-20261225-055051/088-mining-glacite-tunnels.json` | `Mining ➜ Glacite Tunnels` | 54 | 54 | `product-list` |
| `session-20261225-055051/089-glacite-tunnels-umber.json` | `Glacite Tunnels ➜ Umber` | 36 | 36 | `item-detail` |
| `session-20261225-055051/090-mining-crystal-hollows.json` | `Mining ➜ Crystal Hollows` | 45 | 45 | `product-list` |
| `session-20261225-055051/091-mining-dwarven-mines.json` | `Mining ➜ Dwarven Mines` | 45 | 45 | `product-list` |
| `session-20261225-055051/092-woods-fishes-wood.json` | `Woods & Fishes ➜ Wood` | 45 | 45 | `product-group` |
| `session-20261225-055051/093-wood-oak.json` | `Wood ➜ Oak` | 36 | 36 | `product-list` |
| `session-20261225-055051/094-wood-spruce.json` | `Wood ➜ Spruce` | 36 | 36 | `product-list` |
| `session-20261225-055051/095-wood-birch.json` | `Wood ➜ Birch` | 36 | 36 | `product-list` |
| `session-20261225-055051/096-wood-dark-oak.json` | `Wood ➜ Dark Oak` | 36 | 36 | `product-list` |
| `session-20261225-055051/097-wood-acacia.json` | `Wood ➜ Acacia` | 36 | 36 | `product-list` |
| `session-20261225-055051/098-wood-jungle.json` | `Wood ➜ Jungle` | 36 | 36 | `product-list` |
| `session-20261225-055051/099-wood-fig.json` | `Wood ➜ Fig` | 36 | 36 | `product-list` |
| `session-20261225-055051/100-wood-mangrove.json` | `Wood ➜ Mangrove` | 36 | 36 | `product-list` |
| `session-20261225-055051/101-wood-helix.json` | `Wood ➜ Helix` | 36 | 36 | `product-list` |
| `session-20261225-055051/102-woods-fishes-fish.json` | `Woods & Fishes ➜ Fish` | 36 | 36 | `product-group` |
| `session-20261225-055051/103-fish-cod.json` | `Fish ➜ Cod` | 36 | 36 | `product-list` |
| `session-20261225-055051/104-fish-salmon.json` | `Fish ➜ Salmon` | 36 | 36 | `product-list` |
| `session-20261225-055051/105-fish-tropical-fish.json` | `Fish ➜ Tropical Fish` | 36 | 36 | `product-list` |
| `session-20261225-055051/106-fish-pufferfish.json` | `Fish ➜ Pufferfish` | 36 | 36 | `product-list` |
| `session-20261225-055051/107-woods-fishes-flowers.json` | `Woods & Fishes ➜ Flowers` | 36 | 36 | `product-list` |
| `session-20261225-055051/108-woods-fishes-flowers.json` | `Woods & Fishes ➜ Flowers` | 36 | 36 | `product-list` |
| `session-20261225-055051/109-woods-fishes-prismarine.json` | `Woods & Fishes ➜ Prismarine` | 36 | 36 | `product-list` |
| `session-20261225-055051/110-prismarine-prismarine-shard.json` | `Prismarine ➜ Prismarine Shard` | 36 | 36 | `item-detail` |
| `session-20261225-055051/111-woods-fishes-clay.json` | `Woods & Fishes ➜ Clay` | 36 | 36 | `product-list` |
| `session-20261225-055051/112-bazaar-woods-fishes.json` | `Bazaar ➜ Woods & Fishes` | 54 | 48 | `main/category` |
| `session-20261225-055051/113-woods-fishes-sponge.json` | `Woods & Fishes ➜ Sponge` | 36 | 36 | `product-list` |
| `session-20261225-055051/114-woods-fishes-lily-pad.json` | `Woods & Fishes ➜ Lily Pad` | 36 | 36 | `product-list` |
| `session-20261225-055051/115-woods-fishes-ink-sac.json` | `Woods & Fishes ➜ Ink Sac` | 36 | 36 | `product-list` |
| `session-20261225-055051/116-bazaar-woods-fishes.json` | `Bazaar ➜ Woods & Fishes` | 54 | 47 | `main/category` |
| `session-20261225-055051/117-1-2-woods-fishes-baits.json` | `(1/2) Woods & Fishes ➜ Baits` | 54 | 54 | `product-list` |
| `session-20261225-055051/118-2-2-woods-fishes-baits.json` | `(2/2) Woods & Fishes ➜ Baits` | 54 | 34 | `product-list` |
| `session-20261225-055051/119-woods-fishes-mob-drops.json` | `Woods & Fishes ➜ Mob Drops` | 45 | 45 | `product-list` |
| `session-20261225-055051/120-woods-fishes-magmafish.json` | `Woods & Fishes ➜ Magmafish` | 36 | 36 | `product-list` |
| `session-20261225-055051/121-woods-fishes-lava-fishing.json` | `Woods & Fishes ➜ Lava Fishing` | 45 | 45 | `product-list` |
| `session-20261225-055051/122-woods-fishes-water-orbs.json` | `Woods & Fishes ➜ Water Orbs` | 45 | 45 | `product-list` |
| `session-20261225-055051/123-woods-fishes-chum-fishing.json` | `Woods & Fishes ➜ Chum Fishing` | 36 | 36 | `product-list` |
| `session-20261225-055051/124-woods-fishes-chum-fishing.json` | `Woods & Fishes ➜ Chum Fishing` | 36 | 35 | `product-list` |
| `session-20261225-055051/125-woods-fishes-backwater-bayou.json` | `Woods & Fishes ➜ Backwater Bayou` | 45 | 45 | `product-list` |
| `session-20261225-055051/126-woods-fishes-moonglade-marsh.json` | `Woods & Fishes ➜ Moonglade Marsh` | 45 | 45 | `product-list` |
| `session-20261225-055051/127-woods-fishes-torrhus-canyon.json` | `Woods & Fishes ➜ Torrhus Canyon` | 45 | 45 | `product-list` |
| `session-20261225-055051/128-woods-fishes-lotus-atoll.json` | `Woods & Fishes ➜ Lotus Atoll` | 36 | 36 | `product-list` |
| `session-20261225-055051/129-woods-fishes-lotus-atoll.json` | `Woods & Fishes ➜ Lotus Atoll` | 36 | 35 | `product-list` |
| `session-20261225-055051/130-bazaar-oddities.json` | `Bazaar ➜ Oddities` | 54 | 46 | `main/category` |
| `session-20261225-055051/131-oddities-booster-cookie.json` | `Oddities ➜ Booster Cookie` | 36 | 36 | `item-detail` |
| `session-20261225-055051/132-oddities-modifiers.json` | `Oddities ➜ Modifiers` | 36 | 36 | `product-group` |
| `session-20261225-055051/133-modifiers-item-upgrades.json` | `Modifiers ➜ Item Upgrades` | 45 | 45 | `product-list` |
| `session-20261225-055051/134-modifiers-item-upgrades.json` | `Modifiers ➜ Item Upgrades` | 45 | 45 | `product-list` |
| `session-20261225-055051/135-modifiers-ability-scrolls.json` | `Modifiers ➜ Ability Scrolls` | 36 | 36 | `product-list` |
| `session-20261225-055051/136-modifiers-master-stars.json` | `Modifiers ➜ Master Stars` | 36 | 36 | `product-list` |
| `session-20261225-055051/137-modifiers-book-modifiers.json` | `Modifiers ➜ Book Modifiers` | 45 | 45 | `product-list` |
| `session-20261225-055051/138-modifiers-foraging-boosters.json` | `Modifiers ➜ Foraging Boosters` | 45 | 45 | `product-list` |
| `session-20261225-055051/139-oddities-enchantments.json` | `Oddities ➜ Enchantments` | 36 | 36 | `product-group` |
| `session-20261225-055051/140-1-4-enchantments-normal-enc.json` | `(1/4) Enchantments ➜ Normal Enc` | 54 | 54 | `product-group+list` |
| `session-20261225-055051/141-2-4-enchantments-normal-enc.json` | `(2/4) Enchantments ➜ Normal Enc` | 54 | 54 | `product-group+list` |
| `session-20261225-055051/142-3-4-enchantments-normal-enc.json` | `(3/4) Enchantments ➜ Normal Enc` | 54 | 54 | `product-group+list` |
| `session-20261225-055051/143-4-4-enchantments-normal-enc.json` | `(4/4) Enchantments ➜ Normal Enc` | 54 | 53 | `product-group+list` |
| `session-20261225-055051/144-enchantments-ultimate-enchant.json` | `Enchantments ➜ Ultimate Enchant` | 54 | 54 | `product-group+list` |
| `session-20261225-055051/145-oddities-exp-bottles.json` | `Oddities ➜ EXP Bottles` | 36 | 36 | `product-list` |
| `session-20261225-055051/146-1-12-oddities-shards.json` | `(1/12) Oddities ➜ Shards` | 54 | 54 | `product-list` |
| `session-20261225-055051/147-2-12-oddities-shards.json` | `(2/12) Oddities ➜ Shards` | 54 | 54 | `product-list` |
| `session-20261225-055051/148-3-12-oddities-shards.json` | `(3/12) Oddities ➜ Shards` | 54 | 54 | `product-list` |
| `session-20261225-055051/149-4-12-oddities-shards.json` | `(4/12) Oddities ➜ Shards` | 54 | 54 | `product-list` |
| `session-20261225-055051/150-5-12-oddities-shards.json` | `(5/12) Oddities ➜ Shards` | 54 | 54 | `product-list` |
| `session-20261225-055051/151-6-12-oddities-shards.json` | `(6/12) Oddities ➜ Shards` | 54 | 54 | `product-list` |
| `session-20261225-055051/152-7-12-oddities-shards.json` | `(7/12) Oddities ➜ Shards` | 54 | 54 | `product-list` |
| `session-20261225-055051/153-8-12-oddities-shards.json` | `(8/12) Oddities ➜ Shards` | 54 | 54 | `product-list` |
| `session-20261225-055051/154-9-12-oddities-shards.json` | `(9/12) Oddities ➜ Shards` | 54 | 54 | `product-list` |
| `session-20261225-055051/155-10-12-oddities-shards.json` | `(10/12) Oddities ➜ Shards` | 54 | 54 | `product-list` |
| `session-20261225-055051/156-11-12-oddities-shards.json` | `(11/12) Oddities ➜ Shards` | 54 | 54 | `product-list` |
| `session-20261225-055051/157-12-12-oddities-shards.json` | `(12/12) Oddities ➜ Shards` | 54 | 43 | `product-list` |
| `session-20261225-055051/158-bazaar-oddities.json` | `Bazaar ➜ Oddities` | 54 | 46 | `main/category` |
| `session-20261225-055051/159-co-op-bazaar-orders.json` | `Co-op Bazaar Orders` | 36 | 24 | `manage-orders` |
| `session-20261225-055051/160-co-op-bazaar-orders.json` | `Co-op Bazaar Orders` | 36 | 22 | `manage-orders` |
| `session-20261225-055051/161-bazaar-oddities.json` | `Bazaar ➜ Oddities` | 54 | 46 | `main/category` |
| `session-20261225-055051/162-bazaar-settings.json` | `Bazaar ➜ Settings` | 36 | 36 | `settings` |
| `session-20261225-055615/001-bazaar-oddities.json` | `Bazaar ➜ Oddities` | 54 | 46 | `main/category` |
| `session-20261225-055615/002-1-4-oddities-reforge-stones.json` | `(1/4) Oddities ➜ Reforge Stones` | 54 | 54 | `product-list` |
| `session-20261225-055615/003-2-4-oddities-reforge-stones.json` | `(2/4) Oddities ➜ Reforge Stones` | 54 | 54 | `product-list` |
| `session-20261225-055615/004-3-4-oddities-reforge-stones.json` | `(3/4) Oddities ➜ Reforge Stones` | 54 | 54 | `product-list` |
| `session-20261225-055615/005-4-4-oddities-reforge-stones.json` | `(4/4) Oddities ➜ Reforge Stones` | 54 | 30 | `product-list` |
| `session-20261225-055615/006-bazaar-oddities.json` | `Bazaar ➜ Oddities` | 54 | 46 | `main/category` |
| `session-20261225-055615/007-oddities-power-stones.json` | `Oddities ➜ Power Stones` | 54 | 54 | `product-list` |
| `session-20261225-055615/008-bazaar-oddities.json` | `Bazaar ➜ Oddities` | 54 | 46 | `main/category` |
| `session-20261225-055615/009-oddities-stock-of-stonks.json` | `Oddities ➜ Stock of Stonks` | 36 | 36 | `item-detail` |
| `session-20261225-055615/010-bazaar-oddities.json` | `Bazaar ➜ Oddities` | 54 | 46 | `main/category` |
| `session-20261225-055615/011-1-2-oddities-pet-upgrades.json` | `(1/2) Oddities ➜ Pet Upgrades` | 54 | 54 | `product-group+list` |
| `session-20261225-055615/012-2-2-oddities-pet-upgrades.json` | `(2/2) Oddities ➜ Pet Upgrades` | 54 | 29 | `product-list` |
| `session-20261225-055615/013-bazaar-oddities.json` | `Bazaar ➜ Oddities` | 54 | 46 | `main/category` |
| `session-20261225-055615/014-bazaar-oddities.json` | `Bazaar ➜ Oddities` | 54 | 46 | `main/category` |
| `session-20261225-055615/015-bazaar-oddities.json` | `Bazaar ➜ Oddities` | 54 | 45 | `main/category` |
| `session-20261225-055615/016-oddities-minion-upgrades.json` | `Oddities ➜ Minion Upgrades` | 36 | 36 | `product-group` |
| `session-20261225-055615/017-minion-upgrades-fuel.json` | `Minion Upgrades ➜ Fuel` | 45 | 45 | `product-list` |
| `session-20261225-055615/018-minion-upgrades-automated-shi.json` | `Minion Upgrades ➜ Automated Shi` | 36 | 36 | `product-list` |
| `session-20261225-055615/019-minion-upgrades-upgrade-slot.json` | `Minion Upgrades ➜ Upgrade Slot` | 54 | 54 | `product-list` |
| `session-20261225-055615/020-minion-upgrades-upgrade-stones.json` | `Minion Upgrades ➜ Upgrade Stones` | 45 | 45 | `product-list` |
| `session-20261225-055615/021-minion-upgrades-inferno-minion.json` | `Minion Upgrades ➜ Inferno Minion` | 45 | 45 | `product-list` |
| `session-20261225-055615/022-bazaar-oddities.json` | `Bazaar ➜ Oddities` | 54 | 46 | `main/category` |
| `session-20261225-055615/023-oddities-essence.json` | `Oddities ➜ Essence` | 45 | 45 | `product-list` |
| `session-20261225-055615/024-bazaar-oddities.json` | `Bazaar ➜ Oddities` | 54 | 46 | `main/category` |
| `session-20261225-055615/025-oddities-events.json` | `Oddities ➜ Events` | 45 | 45 | `product-group+list` |
| `session-20261225-055615/026-events-spooky.json` | `Events ➜ Spooky` | 45 | 45 | `product-list` |
| `session-20261225-055615/027-events-spooky.json` | `Events ➜ Spooky` | 45 | 44 | `product-list` |
| `session-20261225-055615/028-events-winter.json` | `Events ➜ Winter` | 45 | 45 | `product-list` |
| `session-20261225-055615/029-events-minerals.json` | `Events ➜ Minerals` | 36 | 36 | `product-list` |
| `session-20261225-055615/030-events-jacob-s-ticket.json` | `Events ➜ Jacob's Ticket` | 36 | 36 | `item-detail` |
| `session-20261225-055615/031-events-coupons.json` | `Events ➜ Coupons` | 36 | 36 | `product-list` |
| `session-20261225-055615/032-events-coupons.json` | `Events ➜ Coupons` | 36 | 35 | `product-list` |
| `session-20261225-055615/033-events-mythological.json` | `Events ➜ Mythological` | 36 | 36 | `product-list` |
| `session-20261225-055615/034-events-fishing-festival.json` | `Events ➜ Fishing Festival` | 36 | 36 | `product-list` |
| `session-20261225-055615/035-events-jerry-boxes.json` | `Events ➜ Jerry Boxes` | 36 | 36 | `product-list` |
| `session-20261225-055615/036-events-diaz.json` | `Events ➜ Diaz` | 36 | 36 | `product-list` |
| `session-20261225-055615/037-events-hoppity-s-hunt.json` | `Events ➜ Hoppity's Hunt` | 36 | 36 | `product-group+list` |
| `session-20261225-055615/038-events-feast.json` | `Events ➜ Feast` | 45 | 45 | `product-list` |
| `session-20261225-055615/039-bazaar-oddities.json` | `Bazaar ➜ Oddities` | 54 | 46 | `main/category` |
| `session-20261225-055615/040-oddities-cross-dimensional.json` | `Oddities ➜ Cross-Dimensional` | 45 | 45 | `product-list` |
| `session-20261225-055615/041-cross-dimensional-lush-berber.json` | `Cross-Dimensional ➜ Lush Berber` | 36 | 36 | `item-detail` |
| `session-20261225-055615/042-cross-dimensional-lush-berber.json` | `Cross-Dimensional ➜ Lush Berber` | 36 | 35 | `item-detail` |
| `session-20261225-055615/043-bazaar-oddities.json` | `Bazaar ➜ Oddities` | 54 | 46 | `main/category` |
| `session-20261225-055615/044-oddities-upgrade-fragments.json` | `Oddities ➜ Upgrade Fragments` | 45 | 45 | `product-list` |
| `session-20261225-055615/045-are-you-sure.json` | `Are you sure?` | 27 | 27 | `confirm-action` |
| `session-20261225-055615/046-bazaar-oddities.json` | `Bazaar ➜ Oddities` | 54 | 46 | `main/category` |
| `session-20261225-055615/047-bazaar-farming.json` | `Bazaar ➜ Farming` | 54 | 49 | `main/category` |
| `session-20261225-055615/048-farming-wheat-seeds.json` | `Farming ➜ Wheat & Seeds` | 36 | 36 | `product-list` |
| `session-20261225-055615/049-wheat-seeds-wheat.json` | `Wheat & Seeds ➜ Wheat` | 36 | 36 | `item-detail` |
| `session-20261225-055615/050-wheat-instant-buy.json` | `Wheat ➜ Instant Buy` | 36 | 36 | `instant-buy` |
| `session-20261225-055615/051-wheat-seeds-wheat.json` | `Wheat & Seeds ➜ Wheat` | 36 | 36 | `item-detail` |
| `session-20261225-055615/052-wheat-instant-buy.json` | `Wheat ➜ Instant Buy` | 36 | 36 | `instant-buy` |
| `session-20261225-055615/053-how-many-do-you-want.json` | `How many do you want?` | 36 | 36 | `create-buy-order-qty` |
| `session-20261225-055615/054-wheat-seeds-wheat.json` | `Wheat & Seeds ➜ Wheat` | 36 | 35 | `item-detail` |
| `session-20261225-055615/055-wheat-instant-buy.json` | `Wheat ➜ Instant Buy` | 36 | 36 | `instant-buy` |
| `session-20261225-055615/056-wheat-seeds-wheat.json` | `Wheat & Seeds ➜ Wheat` | 36 | 36 | `item-detail` |
| `session-20261225-055615/057-farming-wheat-seeds.json` | `Farming ➜ Wheat & Seeds` | 36 | 36 | `product-list` |
| `session-20261225-055615/058-wheat-seeds-wheat.json` | `Wheat & Seeds ➜ Wheat` | 36 | 36 | `item-detail` |
| `session-20261225-055615/059-at-what-price-are-you-selling.json` | `At what price are you selling?` | 36 | 36 | `create-sell-offer-price` |
| `session-20261225-055615/060-confirm.json` | `Confirm` | 36 | 36 | `confirm-action` |
| `session-20261225-055615/061-confirm.json` | `Confirm` | 36 | 36 | `confirm-action` |
| `session-20261225-055615/062-confirm.json` | `Confirm` | 36 | 36 | `confirm-action` |
| `session-20261225-055615/063-confirm.json` | `Confirm` | 36 | 36 | `confirm-action` |
| `session-20261225-055615/064-confirm.json` | `Confirm` | 36 | 36 | `confirm-action` |
| `session-20261225-055615/065-confirm.json` | `Confirm` | 36 | 36 | `confirm-action` |
| `session-20261225-055615/066-confirm.json` | `Confirm` | 36 | 35 | `confirm-action` |
| `session-20261225-055615/067-confirm.json` | `Confirm` | 36 | 35 | `confirm-action` |
| `session-20261225-055615/068-wheat-seeds-wheat.json` | `Wheat & Seeds ➜ Wheat` | 36 | 36 | `item-detail` |
| `session-20261225-055615/069-farming-wheat-seeds.json` | `Farming ➜ Wheat & Seeds` | 36 | 36 | `product-list` |
| `session-20261225-055615/070-bazaar-farming.json` | `Bazaar ➜ Farming` | 54 | 49 | `main/category` |
| `session-20261225-055615/071-secret-drops-superboom-tnt.json` | `Secret Drops ➜ Superboom TNT` | 36 | 36 | `item-detail` |
| `session-20261225-055615/072-catacombs-secret-drops.json` | `Catacombs ➜ Secret Drops` | 36 | 36 | `product-list` |
| `session-20261225-055615/073-secret-drops-superboom-tnt.json` | `Secret Drops ➜ Superboom TNT` | 36 | 35 | `item-detail` |
| `session-20261225-055615/074-superboom-tnt-graphs.json` | `Superboom TNT ➜ Graphs` | 45 | 45 | `item-graphs` |
| `session-20261225-055615/075-secret-drops-superboom-tnt.json` | `Secret Drops ➜ Superboom TNT` | 36 | 36 | `item-detail` |
| `session-20261225-055615/076-co-op-bazaar-orders.json` | `Co-op Bazaar Orders` | 36 | 22 | `manage-orders` |
| `session-20261225-055615/077-secret-drops-superboom-tnt.json` | `Secret Drops ➜ Superboom TNT` | 36 | 36 | `item-detail` |
| `session-20261225-055615/078-bazaar-farming.json` | `Bazaar ➜ Farming` | 54 | 49 | `main/category` |
| `session-20261225-055615/079-bazaar-oddities.json` | `Bazaar ➜ Oddities` | 54 | 46 | `main/category` |
| `session-20261225-055615/080-bazaar-oddities.json` | `Bazaar ➜ Oddities` | 54 | 46 | `main/category` |
| `session-20261225-055812/001-bazaar-oddities.json` | `Bazaar ➜ Oddities` | 54 | 46 | `main/category` |
| `session-20261225-055812/002-bazaar-farming.json` | `Bazaar ➜ Farming` | 54 | 49 | `main/category` |
| `session-20261225-055812/003-farming-wheat-seeds.json` | `Farming ➜ Wheat & Seeds` | 36 | 36 | `product-list` |
| `session-20261225-055812/004-wheat-seeds-wheat.json` | `Wheat & Seeds ➜ Wheat` | 36 | 36 | `item-detail` |
| `session-20261225-055812/005-how-many-do-you-want.json` | `How many do you want?` | 36 | 36 | `create-buy-order-qty` |
| `session-20261225-055812/006-how-much-do-you-want-to-pay.json` | `How much do you want to pay?` | 36 | 36 | `create-buy-order-price` |
| `session-20261225-055812/007-confirm-buy-order.json` | `Confirm Buy Order` | 36 | 36 | `confirm-buy-order` |
| `session-20261225-055812/008-confirm-buy-order.json` | `Confirm Buy Order` | 36 | 36 | `confirm-buy-order` |
| `session-20261225-055812/009-how-much-do-you-want-to-pay.json` | `How much do you want to pay?` | 36 | 35 | `create-buy-order-price` |
| `session-20261225-055812/010-bazaar-farming.json` | `Bazaar ➜ Farming` | 54 | 49 | `main/category` |
| `session-20261225-055812/011-co-op-bazaar-orders.json` | `Co-op Bazaar Orders` | 36 | 23 | `manage-orders` |
| `session-20261225-055812/012-order-options.json` | `Order options` | 36 | 36 | `order-options` |
| `session-20261225-055812/013-bazaar-farming.json` | `Bazaar ➜ Farming` | 54 | 49 | `main/category` |
| `session-20261225-055812/014-bazaar-farming.json` | `Bazaar ➜ Farming` | 54 | 49 | `main/category` |
| `session-20261225-055812/015-farming-wheat-seeds.json` | `Farming ➜ Wheat & Seeds` | 36 | 36 | `product-list` |
| `session-20261225-055812/016-wheat-seeds-wheat.json` | `Wheat & Seeds ➜ Wheat` | 36 | 36 | `item-detail` |
| `session-20261225-055812/017-wheat-seeds-enchanted-wheat.json` | `Wheat & Seeds ➜ Enchanted Wheat` | 36 | 36 | `item-detail` |
| `session-20261225-055812/018-how-many-do-you-want.json` | `How many do you want?` | 36 | 36 | `create-buy-order-qty` |
| `session-20261225-055812/019-how-much-do-you-want-to-pay.json` | `How much do you want to pay?` | 36 | 36 | `create-buy-order-price` |
| `session-20261225-055812/020-bazaar-farming.json` | `Bazaar ➜ Farming` | 54 | 49 | `main/category` |
| `session-20261225-055812/021-co-op-bazaar-orders.json` | `Co-op Bazaar Orders` | 36 | 24 | `manage-orders` |
| `session-20261225-055812/022-co-op-bazaar-orders.json` | `Co-op Bazaar Orders` | 36 | 23 | `manage-orders` |
| `session-20261225-055812/023-wheat-seeds-enchanted-wheat.json` | `Wheat & Seeds ➜ Enchanted Wheat` | 36 | 36 | `item-detail` |
| `session-20261225-055812/024-at-what-price-are-you-selling.json` | `At what price are you selling?` | 36 | 36 | `create-sell-offer-price` |
| `session-20261225-055812/025-bazaar-farming.json` | `Bazaar ➜ Farming` | 54 | 49 | `main/category` |
| `session-20261225-055812/026-co-op-bazaar-orders.json` | `Co-op Bazaar Orders` | 36 | 24 | `manage-orders` |
| `session-20261225-055812/027-order-options.json` | `Order options` | 36 | 35 | `order-options` |
| `session-20261225-055812/028-co-op-bazaar-orders.json` | `Co-op Bazaar Orders` | 36 | 23 | `manage-orders` |
| `session-20261225-055812/029-bazaar-farming.json` | `Bazaar ➜ Farming` | 54 | 49 | `main/category` |
| `session-20261225-055812/030-farming-wheat-seeds.json` | `Farming ➜ Wheat & Seeds` | 36 | 36 | `product-list` |
| `session-20261225-055812/031-wheat-seeds-enchanted-wheat.json` | `Wheat & Seeds ➜ Enchanted Wheat` | 36 | 36 | `item-detail` |
| `session-20261225-055812/032-wheat-seeds-enchanted-wheat.json` | `Wheat & Seeds ➜ Enchanted Wheat` | 36 | 35 | `item-detail` |
| `session-20261225-055812/033-how-many-do-you-want.json` | `How many do you want?` | 36 | 35 | `create-buy-order-qty` |
| `session-20261225-055812/034-how-much-do-you-want-to-pay.json` | `How much do you want to pay?` | 36 | 36 | `create-buy-order-price` |
| `session-20261225-055812/035-confirm-buy-order.json` | `Confirm Buy Order` | 36 | 36 | `confirm-buy-order` |
| `session-20261225-055812/036-confirm-buy-order.json` | `Confirm Buy Order` | 36 | 35 | `confirm-buy-order` |
| `session-20261225-055812/037-how-many-do-you-want.json` | `How many do you want?` | 36 | 36 | `create-buy-order-qty` |
| `session-20261225-055812/038-wheat-seeds-enchanted-wheat.json` | `Wheat & Seeds ➜ Enchanted Wheat` | 36 | 36 | `item-detail` |
| `session-20261225-055812/039-bazaar-farming.json` | `Bazaar ➜ Farming` | 54 | 49 | `main/category` |
| `session-20261225-055812/040-farming-carrot.json` | `Farming ➜ Carrot` | 36 | 36 | `product-list` |
| `session-20261225-055812/041-carrot-enchanted-carrot.json` | `Carrot ➜ Enchanted Carrot` | 36 | 36 | `item-detail` |
| `session-20261225-055812/042-enchanted-carrot-instant-buy.json` | `Enchanted Carrot ➜ Instant Buy` | 36 | 36 | `instant-buy` |
| `session-20261225-055812/043-enchanted-carrot-instant-buy.json` | `Enchanted Carrot ➜ Instant Buy` | 36 | 35 | `instant-buy` |
| `session-20261225-055812/044-enchanted-carrot-instant-buy.json` | `Enchanted Carrot ➜ Instant Buy` | 36 | 36 | `instant-buy` |
| `session-20261225-055812/045-farming-carrot.json` | `Farming ➜ Carrot` | 36 | 36 | `product-list` |
| `session-20261225-055812/046-carrot-enchanted-carrot.json` | `Carrot ➜ Enchanted Carrot` | 36 | 36 | `item-detail` |
| `session-20261225-055812/047-at-what-price-are-you-selling.json` | `At what price are you selling?` | 36 | 36 | `create-sell-offer-price` |
| `session-20261225-055812/048-confirm-sell-offer.json` | `Confirm Sell Offer` | 36 | 36 | `confirm-sell-offer` |
| `session-20261225-055812/049-bazaar-farming.json` | `Bazaar ➜ Farming` | 54 | 49 | `main/category` |
| `session-20261225-055812/050-order-options.json` | `Order options` | 36 | 36 | `order-options` |
| `session-20261225-055812/051-order-options.json` | `Order options` | 36 | 35 | `order-options` |
| `session-20261225-055812/052-co-op-bazaar-orders.json` | `Co-op Bazaar Orders` | 36 | 22 | `manage-orders` |
| `session-20261225-055812/053-wheat-seeds-enchanted-wheat.json` | `Wheat & Seeds ➜ Enchanted Wheat` | 36 | 36 | `item-detail` |
| `session-20261225-055812/054-at-what-price-are-you-selling.json` | `At what price are you selling?` | 36 | 36 | `create-sell-offer-price` |
| `session-20261225-055812/055-confirm-sell-offer.json` | `Confirm Sell Offer` | 36 | 36 | `confirm-sell-offer` |
| `session-20261225-055812/056-at-what-price-are-you-selling.json` | `At what price are you selling?` | 36 | 35 | `create-sell-offer-price` |
| `session-20261225-055812/057-wheat-seeds-enchanted-wheat.json` | `Wheat & Seeds ➜ Enchanted Wheat` | 36 | 36 | `item-detail` |
| `session-20261225-055812/058-bazaar-farming.json` | `Bazaar ➜ Farming` | 54 | 49 | `main/category` |
| `session-20261225-055812/059-wheat-seeds-enchanted-wheat.json` | `Wheat & Seeds ➜ Enchanted Wheat` | 36 | 36 | `item-detail` |
| `session-20261225-055812/060-at-what-price-are-you-selling.json` | `At what price are you selling?` | 36 | 36 | `create-sell-offer-price` |
| `session-20261225-055812/061-confirm-sell-offer.json` | `Confirm Sell Offer` | 36 | 36 | `confirm-sell-offer` |
| `session-20261225-055812/062-bazaar-farming.json` | `Bazaar ➜ Farming` | 54 | 49 | `main/category` |
| `session-20261225-055812/063-carrot-enchanted-carrot.json` | `Carrot ➜ Enchanted Carrot` | 36 | 36 | `item-detail` |
| `session-20261225-055812/064-how-many-do-you-want.json` | `How many do you want?` | 36 | 36 | `create-buy-order-qty` |
| `session-20261225-055812/065-how-many-do-you-want.json` | `How many do you want?` | 36 | 35 | `create-buy-order-qty` |
| `session-20261225-055812/066-how-much-do-you-want-to-pay.json` | `How much do you want to pay?` | 36 | 36 | `create-buy-order-price` |
| `session-20261225-055812/067-confirm-buy-order.json` | `Confirm Buy Order` | 36 | 36 | `confirm-buy-order` |

---

## 2. Verbatim Lore Formats by Screen Type

### 2.1 Main Category Screen (`Bazaar ➜ <Category>`)

- **Container size:** `54` slots (6 rows). Left column (`0, 9, 18, 27, 36`) holds the 5 category tabs (`Farming`, `Mining`, `Combat`, `Woods & Fishes`, `Oddities`). Bottom row holds UI controls (`45` Search, `47` Sell Inventory Now, `48` Sell Sacks Now, `49` Close, `50` Manage Orders, `51` Bazaar History, `52` Bazaar Settings).
- **In Direct Mode** (e.g. `session-20261225-055051/001-bazaar-combat.json` slot `11`, `Rotten Flesh`):
```text
2 products

▶ Rotten Flesh
▶ Enchanted Rotten Flesh

Click to view products!
```
- **In Advanced Mode** (e.g. `session-20261225-055615/001-bazaar-oddities.json`):
  - **Single-product tile directly on main category** (slot `11`, `Booster Cookie`, and slot `21`, `Stock of Stonks`):
```text
1 product

Buy price: 13,453,063 coins
12.4k in 958 offers
81.1k insta-buys in 7d

Sell price: 12,731,646 coins
40.5k in 1.4k orders
64.7k insta-sells in 7d

Click to view product!
```
  - **Multi-product preview tile with compact prices** (slot `14`, `EXP Bottles`, or slot `22`, `Pet Upgrades`):
```text
4 products

▶ Experience Bottle 10 | 70
▶ Grand Experience Bottle 4.6k | 4.9k
▶ Titanic Experience Bottle 569.8k | 594k
▶ Colossal Experience Bottle 2M | 2.4M

Click to view products!
```
  *(Note: format is `▶ <Product Name> <sellPrice> | <buyPrice>`; uses `0` when no orders exist, e.g., `▶ Dwarven O's Ore Oats 0 | 794`, and `k`/`M` suffixes without `coins`. Sub-groups with >1 nesting level like `▶ Pet Candies` omit prices.)*

### 2.2 Product List / Paged Product List (`<Category> ➜ <Group>`, `(p/N) <Group> ➜ <Sub>`)

- **Container sizes:** `36`, `45`, or `54` slots. Product tiles occupy the interior grid (`10..16`, `19..25`, `28..34`, `37..43`).
- **Direct Mode product tile** (`session-20261225-055051/006-farming-wheat-seeds.json` slot `12`, `Enchanted Wheat`):
```text
Uncommon commodity

Buy price: 682.0 coins
Sell price: 411.8 coins

Click to view details!
```
- **Advanced Mode product tile** (`session-20261225-055615/069-farming-wheat-seeds.json` slot `12`, `Enchanted Wheat`):
```text
Uncommon commodity

Buy price: 681.4 coins
97.3k in 70 offers
7.9M insta-buys in 7d

Sell price: 435.1 coins
7M in 158 orders
23.5M insta-sells in 7d

7d Avg. price: 461.8 coins

Click to view details!
```
- **Single-product book/special tile** (`session-20261225-055051/140-1-4-enchantments-normal-enc.json` slot `10`, `Absorb 1`): uses `"1 product"` instead of `"<Rarity> commodity"` and `"Click to view product!"` instead of `"Click to view details!"`:
```text
1 product

Buy price: 5,363,940 coins
Sell price: 4,424,577 coins

Click to view product!
```
- **Missing order-book / async-loading variants (observed verbatim):**
  - Missing buy orders (`session-20261225-055615/002-1-4-oddities-reforge-stones.json` slot `14`, `Dwarven Treasure`):
    - `"Sell price: N/A"` followed by `"No Orders!"` (instead of `<vol> in <count> orders` + `insta-sells in 7d`).
  - Missing sell offers (observed `3` times across dumps):
    - `"Buy price: N/A"` followed by `"No Offers!"`.
  - Singular vs plural counts:
    - `"236 in 1 order"` vs `"977 in 5 orders"`; `"1 in 1 offer"` vs `"14 in 11 offers"`.
  - Async placeholder before server populates prices (`17` tiles across 4 captures, e.g. `107-woods-fishes-flowers.json`):
    - `"Common commodity"`, `""`, `"Loading..."`, `""`, `"Click to view details!"`.
- **Number formatting observed:**
  - `Buy price:` / `Sell price:` / `7d Avg. price:` lines **never** use `k`/`M`/`B` suffixes (`0` occurrences across all 309 files); they always format with commas and optional decimal + ` coins` (e.g. `0.1 coins`, `3.0 coins`, `64,001 coins`, `108,373,678 coins`).
  - Volume & order-count lines (`<vol> in <count> offers/orders`, `<vol> insta-buys/insta-sells in 7d`) use `k` (`889` times) and `M` (`211` times), e.g., `1.7k in 135 offers`, `235.5k in 4.6k orders`, `7.9M insta-buys in 7d`, `17.3M insta-sells in 7d`. (Parser should also support `B` defensively.)

### 2.3 Item Detail Screen (`<Group> ➜ <ItemName>`, `36` slots)

Fixed interactive slots (`session-20261225-055812/031-wheat-seeds-enchanted-wheat.json`, `session-20261225-055615/071-secret-drops-superboom-tnt.json`):
- **Slot `10` (`Buy Instantly`, `minecraft:golden_horse_armor`):**
```text
Enchanted Wheat

Price per unit: 681.1 coins
Stack price: 43,590 coins

Click to pick amount!
```
- **Slot `11` (`Sell Instantly`, `minecraft:hopper`):**
  - *When player inventory has none:*
```text
Enchanted Wheat

Inventory: None!

Price per unit: 435.1 coins

None to sell in your inventory!
```
  - *When player inventory has items (`12` of `30` captures — **CRITICAL: `"Price per unit:"` is omitted!**):*
```text
Wheat

Inventory: 64 items

Amount: 64x
Total: 38.0 coins
Current tax: 1%

Right-Click to pick amount!
Click to sell!
```
- **Slot `13` (Center item preview, e.g. `Enchanted Wheat`):** item icon + rarity/collection lore (no prices).
- **Slot `15` (`Create Buy Order`, `minecraft:filled_map`) — Top Buy Orders book (up to 7 levels):**
```text
Enchanted Wheat

Top Orders:
- 435.2 coins each | 222x in 1 order
- 435.1 coins each | 70,610x in 1 order
- 408.4 coins each | 126x in 1 order
- 408.3 coins each | 53,970x in 1 order
- 408.2 coins each | 1,919x in 1 order
- 408.1 coins each | 627,171x in 9 orders
- 407.9 coins each | 11,666x in 1 order

Click to setup Buy Order!
```
- **Slot `16` (`Create Sell Offer`, `minecraft:map`) — Top Sell Offers book (up to 7 levels):**
```text
Enchanted Wheat

Top Offers:
- 681.1 coins each | 154x from 1 offer
- 681.2 coins each | 10x from 1 offer
- 681.3 coins each | 781x from 1 offer
...

None in inventory!
```
  *(Or when inventory has items: `"Inventory: 52 items"`, `""`, `"Right-Click to pick amount!"`, `"Click to create sell offer!"`. Note: in `session-20261225-055615/054-wheat-seeds-wheat.json`, slot `16` was absent during a mid-update capture.)*
- **Bottom row (`30`..`34`):** `30` `Go Back` (`To <Group>`), `31` `Go Back` (`To Bazaar`, `player_head`), `32` `Manage Orders`, `33` `View Graphs`, `34` `Instasell Ignore`.
- **Note:** `ITEM_DETAIL` screens do **not** show 7d volume (`insta-buys in 7d` / `insta-sells in 7d`); they show exact order-book depth (`<qty>x in <n> order(s)` and `<qty>x from <n> offer(s)`).

### 2.4 Order Placement, Confirmation & Management Screens (Relevant to Stage 03)

- **`How many do you want?` (`36` slots):** `10` `Buy a stack!` (`Amount: 64x`), `12` `Buy a big stack!` (`Amount: 160x`), `14` `Buy a thousand!` (`Amount: 1,024x`), `16` `Custom Amount` (`oak_sign`, up to `71,680x`), `30` `Go Back`, `31` `Close`.
- **`How much do you want to pay?` (`36` slots):** `10` `Same as Top Order`, `12` `Top Order +0.1`, `14` `5% of Spread`, `16` `Custom Price` (includes `Top Orders:` lines), `30` `Go Back`, `31` `Cancel Buy Order`.
- **`At what price are you selling?` (`36` slots):** `10` `Same as Best Offer`, `12` `Best Offer -0.1`, `14` `10% of Spread`, `16` `Custom Price` (includes `Top Offers:` lines), `30` `Go Back`, `31` `Cancel Sell Offer`.
- **`Confirm Buy Order` / `Confirm Sell Offer` (`36` slots):** slot `13` (`Buy Order` / `Sell Offer`) shows `Price per unit: ... coins`, `Order: <qty>x <Item>` or `Selling: <qty>x <Item>`, `Total price:` / `You earn:`, `Current tax: 1%`, and optionally `Placing orders is on cooldown!`.
- **`Confirm` (`36` slots, low/high price warning):** slot `13` starts as `WARNING` (`minecraft:barrier`) with `"Can sell in 5s"` countdown, then switches in-place to `Confirm` (`minecraft:lime_terracotta`? or slot 13 `"Click to confirm"`).
- **`Co-op Bazaar Orders` (`36` slots) & `Order options` (`36` slots):** lists active `BUY`/`SELL` orders (`Offer amount:`, `Filled:`, `Price per unit:`, `Click to claim!`), plus `Claim All Coins` (slot `32`) and `Order options` (`11` `Cancel Order`, `15` `Flip Order`).
- **`<Item> ➜ Instant Buy` (`36` slots):** `10` `Buy only one!`, `12` `Buy a stack!`, `14` `Fill my inventory!`, `16` `Custom Amount`.
- **`<Item> ➜ Graphs` (`45` slots):** ASCII line charts (`10..16` / `19..25`?) of historical price/volume.
- **`Bazaar ➜ Settings` (`36` slots):** `11` `Instasell Ignore List`, `15` `Direct Mode` / `Advanced Mode` toggle.

---

## 3. Exact Field Mapping to `BazaarQuote`

```kotlin
data class BazaarQuote(
    val itemId: String,
    val displayName: String,
    val buyOrderPrice: Double,
    val sellOfferPrice: Double,
    val buyVolumePerHour: Double?,
    val sellVolumePerHour: Double?,
    val buyOrderCount: Int,
    val sellOrderCount: Int,
)
```

| `BazaarQuote` Field | Product Tile (Direct Mode) | Product Tile (Advanced Mode) | Item Detail Screen (`slot 10,11,13,15,16`) |
|---|---|---|---|
| `displayName` | `slot.displayName.trim()` | `slot.displayName.trim()` | `slot 13.displayName.trim()` (fallback: title suffix after ` ➜ `) |
| `itemId` | Normalized slug from `displayName` (e.g. `ENCHANTED_WHEAT`, `JACOBS_TICKET`; **0 collisions across all 1,217 priced items** — do NOT use `slot.itemId` like `minecraft:player_head` as key) | Same normalized slug | Same normalized slug |
| `sellOfferPrice` | Line `"Buy price: <num> coins"` (`N/A` -> reject/skip quote) | Line `"Buy price: <num> coins"` (`N/A` -> reject/skip quote) | First `- <num> coins each` under `slot 16` (`Create Sell Offer` -> `Top Offers:`); fallback `slot 10` (`Buy Instantly` -> `Price per unit: <num> coins`) |
| `buyOrderPrice` | Line `"Sell price: <num> coins"` (`N/A` -> reject/skip quote) | Line `"Sell price: <num> coins"` (`N/A` -> reject/skip quote) | First `- <num> coins each` under `slot 15` (`Create Buy Order` -> `Top Orders:`); fallback `slot 11` (`Sell Instantly` -> `Price per unit: <num> coins` when present) |
| `buyVolumePerHour` | **`null`** (absent in Direct Mode) | Line `"<num>[k\|M\|B] insta-sells in 7d"` divided by **`168.0`** (`7 * 24` hours) | **`null`** (7d volume is not displayed on Item Detail) |
| `sellVolumePerHour` | **`null`** (absent in Direct Mode) | Line `"<num>[k\|M\|B] insta-buys in 7d"` divided by **`168.0`** (`7 * 24` hours) | **`null`** (7d volume is not displayed on Item Detail) |
| `buyOrderCount` | **`1`** when `Sell price:` is numeric (`0` if `N/A`); Direct Mode omits counts so `1` avoids false rejection by `minOrderCount=1` | Parsed `<count>` from `"<vol> in <count> order(s)"` (`0` if `"No Orders!"`) | Sum (or top level count) of `in <n> order(s)` lines under `slot 15` (`Top Orders:`) |
| `sellOrderCount` | **`1`** when `Buy price:` is numeric (`0` if `N/A`) | Parsed `<count>` from `"<vol> in <count> offer(s)"` (`0` if `"No Offers!"`) | Sum (or top level count) of `from <n> offer(s)` lines under `slot 16` (`Top Offers:`) |

### Number & Suffix Parsing Rules

1. Strip commas (`,`) before parsing numbers (`64,001` -> `64001.0`).
2. Support case-sensitive/insensitive compact suffixes on counts & volumes: `k` = `1_000.0`, `M` = `1_000_000.0`, `B` = `1_000_000_000.0` (e.g. `235.5k` -> `235_500.0`, `7.9M` -> `7_900_000.0`).
3. Note on `ITEM_DETAIL` price discrepancy: `Enchanted Carrot` (`041-carrot-enchanted-carrot.json`) showed `Sell Instantly: Price per unit: 232.1 coins` while `Create Buy Order -> Top Orders:` showed `- 232.4 coins each | 27,560x in 1 order` (first line) and `- 232.1 coins each | 942,954x in 14 orders`. Using `Top Orders:` line 1 (`232.4`) and `Top Offers:` line 1 (`275.1`) is both **always present** (even when `Sell Instantly` hides `Price per unit:` because you hold items in inventory!) and reflects the true top of book.

---

## 4. Edge Cases, Non-Item UI Slots & Differences from Standard Hypixel

1. **Non-item / UI control slots to ignore:**
   - Decorative glass panes (`*_stained_glass_pane`, empty `displayName` and `lore`).
   - Category sidebar tabs (`Farming`, `Mining`, `Combat`, `Woods & Fishes`, `Oddities` — lore starts with `"Category"`).
   - Bottom/utility controls: `Search`, `Sell Inventory Now`, `Sell Sacks Now`, `Close`, `Manage Orders`, `Bazaar History`, `Bazaar Settings`, `Go Back`, `Direct Mode`, `Advanced Mode`, `Filter`, `Next Page`, `Previous Page`, `View Graphs`, `Instasell Ignore`, `Claim All Coins`.
   - **Multi-product group tiles** (`lore` contains `"Click to view products!"` and `"<N> products"`): do NOT emit `"Arachnids"` or `"EXP Bottles"` as Bazaar items. *(Optional future enhancement: parse `▶ <Name> <sell> | <buy>` lines on Advanced Mode category tiles, though those use rounded `k`/`M` prices and lack volume/order counts.)*
2. **`Loading...` placeholder frames:** `17` product tiles across `4` captures contain `"Loading..."` instead of `"Buy price:"` / `"Sell price:"`. `GuiBazaarMarketSource` must skip any slot containing `"Loading..."` without throwing or emitting a zero-price quote.
3. **`N/A` / one-sided order books:** `16` tiles have `"Sell price: N/A"` + `"No Orders!"` and `7` tiles have `"Buy price: N/A"` + `"No Offers!"`. Either omit quotes with `N/A` or pass `0.0` / `0` order count so `FlipEngine` rejects them cleanly.
4. **Mixed screens (`product-group+list`, `9` captures):** e.g. `(1/4) Enchantments ➜ Normal Enc` has both single-product books (`"1 product"`, `"Buy price: ..."`, `"Click to view product!"`) and multi-tier books (`"3 products"`, `"▶ Book 1"`, `"Click to view products!"`). The parser must inspect **each slot individually** rather than assuming an entire screen is only groups or only products.
5. **Differences / quirks vs Hypixel documentation:**
   - No legacy `§` color codes appear in captured `displayName` or `lore` strings (already stripped to plain text by `Component.getString()`).
   - Unicode private-use glyph `\ue008` appears inside `Bazaar History` (`896x \ue008 Rough Amethyst Gemstone`), though not on any product tile `displayName`.
   - `Bazaar History` and `Co-op Bazaar Orders` contain player rank tags (`[MVP+] TruthfulEcho`) and total coin values — never parse those screens as market quotes.
   - `Confirm Sell Offer` explicitly confirms `"Current tax: 1%"` on this test account (matching `BazaarTaxTier.TIER_2`).

---

## 5. Summary of All Distinct Bazaar Items Captured

### 5.1 Product-Tile & Detail Items (1219 Distinct Items)

| # | Display Name | Normalized `itemId` | MC `itemId` | Buy Price (`sellOfferPrice`) | Sell Price (`buyOrderPrice`) | Offers | Orders | 7d Insta-Buys | 7d Insta-Sells | Sample Capture |
|---:|---|---|---|---|---|---|---|---|---|---|
| 1 | Absolute Ender Pearl | `ABSOLUTE_ENDER_PEARL` | `minecraft:paper` | 44,996 coins | 40,005 coins | - | - | - | - | `session-20261225-055051/056-combat-ender-pearl.json` |
| 2 | Absorb 1 | `ABSORB_1` | `minecraft:enchanted_book` | 5,363,940 coins | 4,424,577 coins | - | - | - | - | `session-20261225-055051/140-1-4-enchantments-normal-enc.json` |
| 3 | Abyssal Lanternfish Shard | `ABYSSAL_LANTERNFISH_SHARD` | `minecraft:player_head` | 133,948 coins | 83,540 coins | - | - | - | - | `session-20261225-055051/151-6-12-oddities-shards.json` |
| 4 | Abyssal Miner Shard | `ABYSSAL_MINER_SHARD` | `minecraft:player_head` | 49,650 coins | 36,207 coins | - | - | - | - | `session-20261225-055051/154-9-12-oddities-shards.json` |
| 5 | Acacia Birdhouse | `ACACIA_BIRDHOUSE` | `minecraft:paper` | 933,061 coins | 649,452 coins | 2.9k in 189 offers | 2.4k in 116 orders | 2.2k insta-buys in 7d | 165 insta-sells in 7d | `session-20261225-055615/007-oddities-power-stones.json` |
| 6 | Acacia Log | `ACACIA_LOG` | `minecraft:acacia_log` | 23.6 coins | 0.3 coins | - | - | - | - | `session-20261225-055051/097-wood-acacia.json` |
| 7 | Acacia Minion XII Upgrade Stone | `ACACIA_MINION_XII_UPGRADE_STONE` | `minecraft:player_head` | 6,254,487 coins | 2,244,930 coins | 3 in 2 offers | 105 in 39 orders | 81 insta-buys in 7d | 8 insta-sells in 7d | `session-20261225-055615/020-minion-upgrades-upgrade-stones.json` |
| 8 | Aero Shard | `AERO_SHARD` | `minecraft:player_head` | 298,994 coins | 68,095 coins | - | - | - | - | `session-20261225-055051/154-9-12-oddities-shards.json` |
| 9 | Agarimoo Tongue | `AGARIMOO_TONGUE` | `minecraft:mutton` | 7,108.8 coins | 5,903.9 coins | 493.6k in 509 offers | 32.7k in 11 orders | 282k insta-buys in 7d | 595.2k insta-sells in 7d | `session-20261225-055615/040-oddities-cross-dimensional.json` |
| 10 | Agatha's Coupon | `AGATHAS_COUPON` | `minecraft:name_tag` | 10,182 coins | 9,729.7 coins | 374.9k in 998 offers | 2.5M in 254 orders | 1.1M insta-buys in 7d | 2.5M insta-sells in 7d | `session-20261225-055615/031-events-coupons.json` |
| 11 | Agatha's Prize | `AGATHAS_PRIZE` | `minecraft:paper` | 29,712 coins | 15,576 coins | - | - | - | - | `session-20261225-055051/126-woods-fishes-moonglade-marsh.json` |
| 12 | Aggourdian | `AGGOURDIAN` | `minecraft:paper` | 95,553 coins | 55,560 coins | 2.7k in 15 offers | 2.5k in 10 orders | 12.7k insta-buys in 7d | 12.1k insta-sells in 7d | `session-20261225-055615/038-events-feast.json` |
| 13 | Alligator Shard | `ALLIGATOR_SHARD` | `minecraft:player_head` | 64,691 coins | 42,093 coins | - | - | - | - | `session-20261225-055051/154-9-12-oddities-shards.json` |
| 14 | Alligator Skin | `ALLIGATOR_SKIN` | `minecraft:paper` | 336,354 coins | 312,901 coins | - | - | - | - | `session-20261225-055051/125-woods-fishes-backwater-bayou.json` |
| 15 | Amalgamated Crimsonite | `AMALGAMATED_CRIMSONITE` | `minecraft:paper` | 174,145 coins | 142,728 coins | - | - | - | - | `session-20261225-055051/070-slayers-inferno-demonlord.json` |
| 16 | Amber Material | `AMBER_MATERIAL` | `minecraft:paper` | 1,725,005 coins | 1,150,004 coins | 2 in 1 offer | 1.8k in 48 orders | 100 insta-buys in 7d | 5 insta-sells in 7d | `session-20261225-055615/003-2-4-oddities-reforge-stones.json` |
| 17 | Ananke Shard | `ANANKE_SHARD` | `minecraft:player_head` | 643,206 coins | 500,000 coins | - | - | - | - | `session-20261225-055051/156-11-12-oddities-shards.json` |
| 18 | Ancient Claw | `ANCIENT_CLAW` | `minecraft:flint` | 198.8 coins | 182.8 coins | 860.8k in 339 offers | 12.8M in 209 orders | 976.3k insta-buys in 7d | 77.4M insta-sells in 7d | `session-20261225-055615/033-events-mythological.json` |
| 19 | Ancient Rose | `ANCIENT_ROSE` | `minecraft:paper` | 217,335 coins | 188,964 coins | - | - | - | - | `session-20261225-055051/078-catacombs-mob-drops.json` |
| 20 | Andesite Whetstone | `ANDESITE_WHETSTONE` | `minecraft:paper` | 208,260 coins | 20,400 coins | 1k in 140 offers | 5.6k in 56 orders | 279 insta-buys in 7d | 29 insta-sells in 7d | `session-20261225-055615/003-2-4-oddities-reforge-stones.json` |
| 21 | Angler 6 | `ANGLER_6` | `minecraft:enchanted_book` | 258,781 coins | 60,479 coins | - | - | - | - | `session-20261225-055051/140-1-4-enchantments-normal-enc.json` |
| 22 | Ant Shard | `ANT_SHARD` | `minecraft:player_head` | 61,993 coins | 23,117 coins | - | - | - | - | `session-20261225-055051/147-2-12-oddities-shards.json` |
| 23 | Anteater Shard | `ANTEATER_SHARD` | `minecraft:player_head` | 399,994 coins | 300,000 coins | - | - | - | - | `session-20261225-055051/153-8-12-oddities-shards.json` |
| 24 | Apex Dragon Shard | `APEX_DRAGON_SHARD` | `minecraft:player_head` | 391,166 coins | 278,954 coins | - | - | - | - | `session-20261225-055051/156-11-12-oddities-shards.json` |
| 25 | Arachne Fragment | `ARACHNE_FRAGMENT` | `minecraft:paper` | 26,320 coins | 19,497 coins | - | - | - | - | `session-20261225-055051/054-combat-arachnids.json` |
| 26 | Arachne Shard | `ARACHNE_SHARD` | `minecraft:player_head` | 31,507 coins | 22,000 coins | - | - | - | - | `session-20261225-055051/151-6-12-oddities-shards.json` |
| 27 | Arachne's Calling | `ARACHNES_CALLING` | `minecraft:paper` | 483.7 coins | 296.7 coins | - | - | - | - | `session-20261225-055051/054-combat-arachnids.json` |
| 28 | Arachne's Fang | `ARACHNES_FANG` | `minecraft:paper` | 334,931 coins | 310,564 coins | - | - | - | - | `session-20261225-055051/054-combat-arachnids.json` |
| 29 | Architect's First Draft | `ARCHITECTS_FIRST_DRAFT` | `minecraft:paper` | 135,500 coins | 85,916 coins | 1.2k in 48 offers | 63.4k in 198 orders | 16.4k insta-buys in 7d | 16.4k insta-sells in 7d | `session-20261225-055051/079-catacombs-secret-drops.json` |
| 30 | Areita Shard | `AREITA_SHARD` | `minecraft:player_head` | 7,765.8 coins | 2,321.3 coins | - | - | - | - | `session-20261225-055051/149-4-12-oddities-shards.json` |
| 31 | Ascension Rope | `ASCENSION_ROPE` | `minecraft:paper` | 631.0 coins | 116.3 coins | - | - | - | - | `session-20261225-055051/046-mining-crystal-hollows.json` |
| 32 | Auto Smelter | `AUTO_SMELTER` | `minecraft:furnace` | 35,677 coins | 10.8 coins | 522 in 39 offers | 5.6k in 53 orders | 1.9k insta-buys in 7d | 1.1k insta-sells in 7d | `session-20261225-055615/019-minion-upgrades-upgrade-slot.json` |
| 33 | Avaricious Chalice | `AVARICIOUS_CHALICE` | `minecraft:player_head` | 246,999,995 coins | 231,604,574 coins | 307 in 24 offers | 8 in 3 orders | 273 insta-buys in 7d | 25 insta-sells in 7d | `session-20261225-055615/036-events-diaz.json` |
| 34 | Azure Shard | `AZURE_SHARD` | `minecraft:player_head` | 2,688.4 coins | 2,125.3 coins | - | - | - | - | `session-20261225-055051/147-2-12-oddities-shards.json` |
| 35 | Badger Shard | `BADGER_SHARD` | `minecraft:player_head` | 561,664 coins | 498,430 coins | - | - | - | - | `session-20261225-055051/152-7-12-oddities-shards.json` |
| 36 | Bal Shard | `BAL_SHARD` | `minecraft:player_head` | 150,704 coins | 113,416 coins | - | - | - | - | `session-20261225-055051/154-9-12-oddities-shards.json` |
| 37 | Bambloom Shard | `BAMBLOOM_SHARD` | `minecraft:player_head` | 180,948 coins | 126,245 coins | - | - | - | - | `session-20261225-055051/151-6-12-oddities-shards.json` |
| 38 | Bambuleaf Shard | `BAMBULEAF_SHARD` | `minecraft:player_head` | 88,249 coins | 39,000 coins | - | - | - | - | `session-20261225-055051/148-3-12-oddities-shards.json` |
| 39 | Barbarian Duke X Shard | `BARBARIAN_DUKE_X_SHARD` | `minecraft:player_head` | 172,253 coins | 142,532 coins | - | - | - | - | `session-20261225-055051/154-9-12-oddities-shards.json` |
| 40 | Basic Bait | `BASIC_BAIT` | `minecraft:paper` | 18.6 coins | N/A | - | - | - | - | `session-20261225-055051/117-1-2-woods-fishes-baits.json` |
| 41 | Basilisk Shard | `BASILISK_SHARD` | `minecraft:player_head` | 178,998 coins | 98,680 coins | - | - | - | - | `session-20261225-055051/154-9-12-oddities-shards.json` |
| 42 | Bat Firework | `BAT_FIREWORK` | `minecraft:firework_rocket` | 93,536 coins | 52,000 coins | 111 in 2 offers | 104.4k in 33 orders | 58.9k insta-buys in 7d | 21.9k insta-sells in 7d | `session-20261225-055615/026-events-spooky.json` |
| 43 | Bayou Sludge Shard | `BAYOU_SLUDGE_SHARD` | `minecraft:player_head` | 542,916 coins | 380,626 coins | - | - | - | - | `session-20261225-055051/149-4-12-oddities-shards.json` |
| 44 | Bayou Water Orb | `BAYOU_WATER_ORB` | `minecraft:paper` | 12,220,230 coins | 7,300,003 coins | - | - | - | - | `session-20261225-055051/122-woods-fishes-water-orbs.json` |
| 45 | Beaconmite Shard | `BEACONMITE_SHARD` | `minecraft:player_head` | 227,607 coins | 160,005 coins | - | - | - | - | `session-20261225-055051/151-6-12-oddities-shards.json` |
| 46 | Beady Eyes | `BEADY_EYES` | `minecraft:paper` | 30,400 coins | 18,380 coins | 620 in 139 offers | 235.5k in 4.6k orders | 2.8k insta-buys in 7d | 8.2k insta-sells in 7d | `session-20261225-055615/002-1-4-oddities-reforge-stones.json` |
| 47 | Beating Heart | `BEATING_HEART` | `minecraft:paper` | 65,295 coins | 204.4 coins | 4.3k in 670 offers | 11.4k in 129 orders | 9.2k insta-buys in 7d | 8.6k insta-sells in 7d | `session-20261225-055615/007-oddities-power-stones.json` |
| 48 | Beeheemoth Shard | `BEEHEEMOTH_SHARD` | `minecraft:player_head` | 124,172 coins | 90,429 coins | - | - | - | - | `session-20261225-055051/155-10-12-oddities-shards.json` |
| 49 | Beetle Shard | `BEETLE_SHARD` | `minecraft:player_head` | 65,154 coins | 37,146 coins | - | - | - | - | `session-20261225-055051/151-6-12-oddities-shards.json` |
| 50 | Behemoth Pot of Honeycomb | `BEHEMOTH_POT_OF_HONEYCOMB` | `minecraft:paper` | 3,749,996 coins | 2,313,408 coins | - | - | - | - | `session-20261225-055051/127-woods-fishes-torrhus-canyon.json` |
| 51 | Bejeweled Handle | `BEJEWELED_HANDLE` | `minecraft:paper` | 290,649 coins | 253,234 coins | - | - | - | - | `session-20261225-055051/045-mining-forge.json` |
| 52 | Berberis Fuel Injector | `BERBERIS_FUEL_INJECTOR` | `minecraft:oak_trapdoor` | 179,514 coins | 100,000 coins | 5.9k in 548 offers | 5.5k in 43 orders | 2.1k insta-buys in 7d | 2.2k insta-sells in 7d | `session-20261225-055615/019-minion-upgrades-upgrade-slot.json` |
| 53 | Bezal Shard | `BEZAL_SHARD` | `minecraft:player_head` | 19,318 coins | 13,837 coins | - | - | - | - | `session-20261225-055051/147-2-12-oddities-shards.json` |
| 54 | Bezos | `BEZOS` | `minecraft:paper` | 5,428.6 coins | 360.8 coins | - | - | - | - | `session-20261225-055051/071-crimson-isle-mob-drops.json` |
| 55 | Bigfoot's Bola | `BIGFOOTS_BOLA` | `minecraft:lead` | 57,887 coins | 47,936 coins | - | - | - | - | `session-20261225-055051/077-catacombs-special-fragments.json` |
| 56 | Billygoat Shard | `BILLYGOAT_SHARD` | `minecraft:player_head` | 12,452 coins | 6,816.2 coins | - | - | - | - | `session-20261225-055051/153-8-12-oddities-shards.json` |
| 57 | Birch Log | `BIRCH_LOG` | `minecraft:birch_log` | 29.5 coins | 2.4 coins | - | - | - | - | `session-20261225-055051/095-wood-birch.json` |
| 58 | Birch Minion XII Upgrade Stone | `BIRCH_MINION_XII_UPGRADE_STONE` | `minecraft:player_head` | 6,973,628 coins | 3,685,105 coins | 656 in 67 offers | 4 in 4 orders | 64 insta-buys in 7d | 12 insta-sells in 7d | `session-20261225-055615/020-minion-upgrades-upgrade-stones.json` |
| 59 | Birries Shard | `BIRRIES_SHARD` | `minecraft:player_head` | 3,541.5 coins | 2,000 coins | - | - | - | - | `session-20261225-055051/146-1-12-oddities-shards.json` |
| 60 | Bitbug Shard | `BITBUG_SHARD` | `minecraft:player_head` | 5,453,538 coins | 5,156,001 coins | - | - | - | - | `session-20261225-055051/151-6-12-oddities-shards.json` |
| 61 | Black Diamond | `BLACK_DIAMOND` | `minecraft:paper` | 7,999.6 coins | 1.0 coins | 379 in 25 offers | 236 in 1 order | 736 insta-buys in 7d | 768 insta-sells in 7d | `session-20261225-055615/002-1-4-oddities-reforge-stones.json` |
| 62 | Black Widow Shard | `BLACK_WIDOW_SHARD` | `minecraft:player_head` | 555,806 coins | 485,500 coins | - | - | - | - | `session-20261225-055051/153-8-12-oddities-shards.json` |
| 63 | Black Woolen Yarn | `BLACK_WOOLEN_YARN` | `minecraft:paper` | 6,186,992 coins | 4,213,234 coins | 2.3k in 247 offers | 777 in 93 orders | 307 insta-buys in 7d | 41 insta-sells in 7d | `session-20261225-055615/011-1-2-oddities-pet-upgrades.json` |
| 64 | Blast o' Lantern | `BLAST_O_LANTERN` | `minecraft:player_head` | 11,246 coins | 9,611.7 coins | 26.1k in 184 offers | 995.8k in 218 orders | 153.3k insta-buys in 7d | 126.7k insta-sells in 7d | `session-20261225-055615/026-events-spooky.json` |
| 65 | Blaze Ashes | `BLAZE_ASHES` | `minecraft:paper` | 499.0 coins | 20.6 coins | - | - | - | - | `session-20261225-055051/071-crimson-isle-mob-drops.json` |
| 66 | Blaze Rod | `BLAZE_ROD` | `minecraft:blaze_rod` | 60.4 coins | 30.3 coins | - | - | - | - | `session-20261225-055051/062-combat-blaze-rod.json` |
| 67 | Blaze Rod Distillate | `BLAZE_ROD_DISTILLATE` | `minecraft:paper` | 30,933 coins | 18,001 coins | - | - | - | - | `session-20261225-055051/070-slayers-inferno-demonlord.json` |
| 68 | Blaze Wax | `BLAZE_WAX` | `minecraft:paper` | 999,983 coins | 493,916 coins | 4k in 214 offers | 1.5k in 155 orders | 5.2k insta-buys in 7d | 236 insta-sells in 7d | `session-20261225-055615/002-1-4-oddities-reforge-stones.json` |
| 69 | Blazen Sphere | `BLAZEN_SPHERE` | `minecraft:paper` | 209,991 coins | 46,000 coins | 12.8k in 1.1k offers | 3.7k in 33 orders | 8.5k insta-buys in 7d | 2.2k insta-sells in 7d | `session-20261225-055615/002-1-4-oddities-reforge-stones.json` |
| 70 | Blessed Bait | `BLESSED_BAIT` | `minecraft:paper` | 625.2 coins | 94.0 coins | - | - | - | - | `session-20261225-055051/117-1-2-woods-fishes-baits.json` |
| 71 | Blessed Fruit | `BLESSED_FRUIT` | `minecraft:paper` | 1,484,641 coins | 786,626 coins | 7.2k in 825 offers | 476 in 67 orders | 872 insta-buys in 7d | 243 insta-sells in 7d | `session-20261225-055615/002-1-4-oddities-reforge-stones.json` |
| 72 | Blessing 6 | `BLESSING_6` | `minecraft:enchanted_book` | 7,861.4 coins | N/A | - | - | - | - | `session-20261225-055051/140-1-4-enchantments-normal-enc.json` |
| 73 | Blizzard in a Bottle Mixin | `BLIZZARD_IN_A_BOTTLE_MIXIN` | `minecraft:paper` | 399,999 coins | 223,045 coins | 3.3k in 256 offers | 2.1k in 54 orders | 748 insta-buys in 7d | 28 insta-sells in 7d | `session-20261225-055615/028-events-winter.json` |
| 74 | Blizzard Shard | `BLIZZARD_SHARD` | `minecraft:player_head` | 429,999 coins | 147,069 coins | - | - | - | - | `session-20261225-055051/155-10-12-oddities-shards.json` |
| 75 | Blood-Soaked Coins | `BLOOD_SOAKED_COINS` | `minecraft:player_head` | 9,999,995 coins | 1,300,002 coins | 567 in 13 offers | 257 in 8 orders | 430 insta-buys in 7d | 487 insta-sells in 7d | `session-20261225-055615/036-events-diaz.json` |
| 76 | Blood-Stained Coins | `BLOOD_STAINED_COINS` | `minecraft:player_head` | 7,733,907 coins | 4,338,476 coins | 175 in 7 offers | 62 in 2 orders | 253 insta-buys in 7d | 88 insta-sells in 7d | `session-20261225-055615/036-events-diaz.json` |
| 77 | Bloodbat Shard | `BLOODBAT_SHARD` | `minecraft:player_head` | 6,422.9 coins | 2,158.2 coins | - | - | - | - | `session-20261225-055051/150-5-12-oddities-shards.json` |
| 78 | Blooming Thorns | `BLOOMING_THORNS` | `minecraft:paper` | 7,100,000 coins | 3,680,001 coins | 647 in 102 offers | 38 in 10 orders | 296 insta-buys in 7d | 9 insta-sells in 7d | `session-20261225-055615/004-3-4-oddities-reforge-stones.json` |
| 79 | Blue Crab Shard | `BLUE_CRAB_SHARD` | `minecraft:player_head` | 131,234 coins | 15,002 coins | - | - | - | - | `session-20261225-055051/154-9-12-oddities-shards.json` |
| 80 | Blue Goblin Egg | `BLUE_GOBLIN_EGG` | `minecraft:paper` | 1,893,782 coins | 1,851,002 coins | - | - | - | - | `session-20261225-055051/043-mining-goblin-eggs.json` |
| 81 | Blue Jay Shard | `BLUE_JAY_SHARD` | `minecraft:player_head` | 72,674 coins | 34,680 coins | - | - | - | - | `session-20261225-055051/147-2-12-oddities-shards.json` |
| 82 | Blue Jerry Box | `BLUE_JERRY_BOX` | `minecraft:player_head` | 303,612 coins | 195,003 coins | 2.1k in 26 offers | 27.7k in 46 orders | 6.4k insta-buys in 7d | 1.3k insta-sells in 7d | `session-20261225-055615/035-events-jerry-boxes.json` |
| 83 | Blue Ring | `BLUE_RING` | `minecraft:paper` | 205,692 coins | 180,016 coins | - | - | - | - | `session-20261225-055051/119-woods-fishes-mob-drops.json` |
| 84 | Blue Shark Tooth | `BLUE_SHARK_TOOTH` | `minecraft:paper` | 10,294 coins | 5,273.7 coins | 105.2k in 276 offers | 5.3k in 9 orders | 37.3k insta-buys in 7d | 34.8k insta-sells in 7d | `session-20261225-055615/034-events-fishing-festival.json` |
| 85 | Bluebird Shard | `BLUEBIRD_SHARD` | `minecraft:player_head` | 28,860 coins | 25,012 coins | - | - | - | - | `session-20261225-055051/149-4-12-oddities-shards.json` |
| 86 | Bob-omb | `BOB_OMB` | `minecraft:paper` | 990.7 coins | 832.1 coins | - | - | - | - | `session-20261225-055051/046-mining-crystal-hollows.json` |
| 87 | Bobbin' Scriptures | `BOBBIN_SCRIPTURES` | `minecraft:paper` | 289,048 coins | 230,006 coins | - | - | - | - | `session-20261225-055051/119-woods-fishes-mob-drops.json` |
| 88 | Bogged Shard | `BOGGED_SHARD` | `minecraft:player_head` | 3,477.3 coins | 1,831.2 coins | - | - | - | - | `session-20261225-055051/146-1-12-oddities-shards.json` |
| 89 | Bolt Shard | `BOLT_SHARD` | `minecraft:player_head` | 72,997 coins | 45,760 coins | - | - | - | - | `session-20261225-055051/150-5-12-oddities-shards.json` |
| 90 | Bone | `BONE` | `minecraft:bone` | 27.0 coins | 3.1 coins | - | - | - | - | `session-20261225-055051/052-combat-bone.json` |
| 91 | Bonzo Fragment | `BONZO_FRAGMENT` | `minecraft:red_mushroom` | 10,700 coins | 9,130.7 coins | 8.8k in 19 offers | 820.4k in 83 orders | 5.5k insta-buys in 7d | 58.9k insta-sells in 7d | `session-20261225-055615/044-oddities-upgrade-fragments.json` |
| 92 | Bonzo Shard | `BONZO_SHARD` | `minecraft:player_head` | 588,261 coins | 500,000 coins | - | - | - | - | `session-20261225-055051/155-10-12-oddities-shards.json` |
| 93 | Book of Stats | `BOOK_OF_STATS` | `minecraft:book` | 7,488,883 coins | 4,910,008 coins | - | - | - | - | `session-20261225-055051/137-modifiers-book-modifiers.json` |
| 94 | Bookworm's Favorite Book | `BOOKWORMS_FAVORITE_BOOK` | `minecraft:book` | 14,716 coins | 1,002.2 coins | - | - | - | - | `session-20261225-055051/137-modifiers-book-modifiers.json` |
| 95 | Booster Cookie | `BOOSTER_COOKIE` | `minecraft:cookie` | 13,453,063 coins | 12,731,646 coins | 12.4k in 958 offers | 40.5k in 1.4k orders | 81.1k insta-buys in 7d | 64.7k insta-sells in 7d | `session-20261225-055051/005-bazaar-oddities.json` |
| 96 | Boreal Owl Shard | `BOREAL_OWL_SHARD` | `minecraft:player_head` | 134,695 coins | 80,595 coins | - | - | - | - | `session-20261225-055051/147-2-12-oddities-shards.json` |
| 97 | Botroot | `BOTROOT` | `minecraft:paper` | 114,992 coins | 101,764 coins | 25k in 198 offers | 1.7k in 9 orders | 19k insta-buys in 7d | 13.6k insta-sells in 7d | `session-20261225-055615/038-events-feast.json` |
| 98 | Bottle of Sand | `BOTTLE_OF_SAND` | `minecraft:paper` | 1,161,165 coins | 154,543 coins | 49 in 7 offers | 34 in 15 orders | 410 insta-buys in 7d | 35 insta-sells in 7d | `session-20261225-055615/002-1-4-oddities-reforge-stones.json` |
| 99 | Bottled Mischief | `BOTTLED_MISCHIEF` | `minecraft:paper` | 1,542,476 coins | 1,256,159 coins | - | - | - | - | `session-20261225-055051/127-woods-fishes-torrhus-canyon.json` |
| 100 | Box of Basic Bait | `BOX_OF_BASIC_BAIT` | `minecraft:paper` | 3,921 coins | 10.1 coins | - | - | - | - | `session-20261225-055051/117-1-2-woods-fishes-baits.json` |
| 101 | Box of Carrot Bait | `BOX_OF_CARROT_BAIT` | `minecraft:paper` | 10,976 coins | 1.6 coins | - | - | - | - | `session-20261225-055051/117-1-2-woods-fishes-baits.json` |
| 102 | Box of Common Bait | `BOX_OF_COMMON_BAIT` | `minecraft:paper` | 7,674.8 coins | N/A | - | - | - | - | `session-20261225-055051/117-1-2-woods-fishes-baits.json` |
| 103 | Box of Epic Bait | `BOX_OF_EPIC_BAIT` | `minecraft:paper` | 38,645 coins | 13,000 coins | - | - | - | - | `session-20261225-055051/118-2-2-woods-fishes-baits.json` |
| 104 | Box of Fish Bait | `BOX_OF_FISH_BAIT` | `minecraft:paper` | 9,982.7 coins | 4,138.1 coins | - | - | - | - | `session-20261225-055051/117-1-2-woods-fishes-baits.json` |
| 105 | Box of Ice Bait | `BOX_OF_ICE_BAIT` | `minecraft:paper` | 13,426 coins | 1,000.7 coins | - | - | - | - | `session-20261225-055051/117-1-2-woods-fishes-baits.json` |
| 106 | Box of Legendary Bait | `BOX_OF_LEGENDARY_BAIT` | `minecraft:paper` | 624,997 coins | 289,717 coins | - | - | - | - | `session-20261225-055051/118-2-2-woods-fishes-baits.json` |
| 107 | Box of Mythic Bait | `BOX_OF_MYTHIC_BAIT` | `minecraft:paper` | 999,999 coins | 335,008 coins | - | - | - | - | `session-20261225-055051/118-2-2-woods-fishes-baits.json` |
| 108 | Box of Rare Bait | `BOX_OF_RARE_BAIT` | `minecraft:paper` | 16,566 coins | 1,970 coins | - | - | - | - | `session-20261225-055051/118-2-2-woods-fishes-baits.json` |
| 109 | Box of Seeds | `BOX_OF_SEEDS` | `minecraft:paper` | 27,568 coins | 25,150 coins | 64.9k in 148 offers | 280k in 122 orders | 192.5k insta-buys in 7d | 340.3k insta-sells in 7d | `session-20261225-055051/006-farming-wheat-seeds.json` |
| 110 | Box of Spooky Bait | `BOX_OF_SPOOKY_BAIT` | `minecraft:paper` | 4,837.1 coins | 1,000.5 coins | - | - | - | - | `session-20261225-055051/117-1-2-woods-fishes-baits.json` |
| 111 | Box of Uncommon Bait | `BOX_OF_UNCOMMON_BAIT` | `minecraft:paper` | 14,998 coins | 0.3 coins | - | - | - | - | `session-20261225-055051/117-1-2-woods-fishes-baits.json` |
| 112 | Box of Whale Bait | `BOX_OF_WHALE_BAIT` | `minecraft:paper` | 1,319,092 coins | 604,348 coins | - | - | - | - | `session-20261225-055051/117-1-2-woods-fishes-baits.json` |
| 113 | Braided Griffin Feather | `BRAIDED_GRIFFIN_FEATHER` | `minecraft:string` | 21,580,635 coins | 20,000,000 coins | 626 in 49 offers | 31 in 7 orders | 4.6k insta-buys in 7d | 715 insta-sells in 7d | `session-20261225-055615/033-events-mythological.json` |
| 114 | Bramble Shard | `BRAMBLE_SHARD` | `minecraft:player_head` | 59,991 coins | 35,619 coins | - | - | - | - | `session-20261225-055051/148-3-12-oddities-shards.json` |
| 115 | Brimstone Handle | `BRIMSTONE_HANDLE` | `minecraft:paper` | 4,080,656 coins | 3,000,000 coins | - | - | - | - | `session-20261225-055051/119-woods-fishes-mob-drops.json` |
| 116 | Brine Tonic | `BRINE_TONIC` | `minecraft:paper` | 489,995 coins | 186,519 coins | - | - | - | - | `session-20261225-055051/126-woods-fishes-moonglade-marsh.json` |
| 117 | Brineling Shard | `BRINELING_SHARD` | `minecraft:player_head` | 34,028 coins | 26,130 coins | - | - | - | - | `session-20261225-055051/147-2-12-oddities-shards.json` |
| 118 | Broken Radar | `BROKEN_RADAR` | `minecraft:paper` | 919,231 coins | 850,003 coins | - | - | - | - | `session-20261225-055051/119-woods-fishes-mob-drops.json` |
| 119 | Bronze Bowl | `BRONZE_BOWL` | `minecraft:paper` | 6,344.4 coins | 4,602.7 coins | - | - | - | - | `session-20261225-055051/125-woods-fishes-backwater-bayou.json` |
| 120 | Brown Mushroom | `BROWN_MUSHROOM` | `minecraft:brown_mushroom` | 7.9 coins | 0.2 coins | - | - | - | - | `session-20261225-055051/011-farming-mushrooms.json` |
| 121 | Brown Mushroom Block | `BROWN_MUSHROOM_BLOCK` | `minecraft:brown_mushroom_block` | 497.1 coins | 0.2 coins | - | - | - | - | `session-20261225-055051/011-farming-mushrooms.json` |
| 122 | Bubba Blister | `BUBBA_BLISTER` | `minecraft:paper` | 899,999 coins | 299,952 coins | 70 in 28 offers | 2.5k in 161 orders | 1.4k insta-buys in 7d | 721 insta-sells in 7d | `session-20261225-055615/007-oddities-power-stones.json` |
| 123 | Bulky Stone | `BULKY_STONE` | `minecraft:paper` | 18,482,977 coins | 4,829,787 coins | 24 in 13 offers | 325 in 77 orders | 28 insta-buys in 7d | 11 insta-sells in 7d | `session-20261225-055615/002-1-4-oddities-reforge-stones.json` |
| 124 | Bullfrog Shard | `BULLFROG_SHARD` | `minecraft:player_head` | 116,978 coins | 53,313 coins | - | - | - | - | `session-20261225-055051/152-7-12-oddities-shards.json` |
| 125 | Bunbun Shard | `BUNBUN_SHARD` | `minecraft:player_head` | 24,068 coins | 20,000 coins | - | - | - | - | `session-20261225-055051/147-2-12-oddities-shards.json` |
| 126 | Bundle of Magma Arrows | `BUNDLE_OF_MAGMA_ARROWS` | `minecraft:paper` | 33,457 coins | 28,746 coins | - | - | - | - | `session-20261225-055051/070-slayers-inferno-demonlord.json` |
| 127 | Burning Eye | `BURNING_EYE` | `minecraft:paper` | 1,309.1 coins | 895.0 coins | - | - | - | - | `session-20261225-055051/071-crimson-isle-mob-drops.json` |
| 128 | Burrowing Spores | `BURROWING_SPORES` | `minecraft:paper` | 5,999,998 coins | 3,000,002 coins | 129 in 96 offers | 566 in 88 orders | 1.6k insta-buys in 7d | 720 insta-sells in 7d | `session-20261225-055615/004-3-4-oddities-reforge-stones.json` |
| 129 | Busted Belt Buckle | `BUSTED_BELT_BUCKLE` | `minecraft:paper` | 12,378 coins | 9,386.8 coins | - | - | - | - | `session-20261225-055051/125-woods-fishes-backwater-bayou.json` |
| 130 | Cactus | `CACTUS` | `minecraft:cactus` | 14.8 coins | 1.0 coins | - | - | - | - | `session-20261225-055051/013-farming-cactus.json` |
| 131 | Cactus Flower | `CACTUS_FLOWER` | `minecraft:paper` | 179,998 coins | 108,195 coins | 7.9k in 61 offers | 4.2k in 12 orders | 17.9k insta-buys in 7d | 19k insta-sells in 7d | `session-20261225-055615/038-events-feast.json` |
| 132 | Caiman Shard | `CAIMAN_SHARD` | `minecraft:player_head` | 119,867 coins | 65,842 coins | - | - | - | - | `session-20261225-055051/155-10-12-oddities-shards.json` |
| 133 | Calcified Heart | `CALCIFIED_HEART` | `minecraft:paper` | 5,319.1 coins | 67.4 coins | 3.6k in 367 offers | 20.6k in 549 orders | 6k insta-buys in 7d | 17.2k insta-sells in 7d | `session-20261225-055615/002-1-4-oddities-reforge-stones.json` |
| 134 | Can of Worms | `CAN_OF_WORMS` | `minecraft:paper` | 6,099.8 coins | 1,604.9 coins | - | - | - | - | `session-20261225-055051/125-woods-fishes-backwater-bayou.json` |
| 135 | Candy Corn | `CANDY_CORN` | `minecraft:paper` | 2,246.9 coins | 0.1 coins | 540 in 39 offers | 977 in 5 orders | 2k insta-buys in 7d | 3.9k insta-sells in 7d | `session-20261225-055615/002-1-4-oddities-reforge-stones.json` |
| 136 | Candycomb | `CANDYCOMB` | `minecraft:paper` | 899.9 coins | 73.9 coins | - | - | - | - | `session-20261225-055051/126-woods-fishes-moonglade-marsh.json` |
| 137 | Cane Knot | `CANE_KNOT` | `minecraft:paper` | 386,631 coins | 317,270 coins | 36.9k in 138 offers | 4.1k in 19 orders | 44.2k insta-buys in 7d | 21.2k insta-sells in 7d | `session-20261225-055615/038-events-feast.json` |
| 138 | Capsaicin Eyedrops | `CAPSAICIN_EYEDROPS` | `minecraft:player_head` | 1,290,387 coins | 1,118,568 coins | 2.6k in 22 offers | 2.4k in 28 orders | 5k insta-buys in 7d | 2.7k insta-sells in 7d | `session-20261225-055615/021-minion-upgrades-inferno-minion.json` |
| 139 | Carrot | `CARROT` | `minecraft:carrot` | 9.4 coins | 1.5 coins | 8.3M in 279 offers | 1.7M in 31 orders | 11.8M insta-buys in 7d | 36M insta-sells in 7d | `session-20261225-055051/007-farming-carrot.json` |
| 140 | Carrot Bait | `CARROT_BAIT` | `minecraft:paper` | 159.0 coins | 1.6 coins | - | - | - | - | `session-20261225-055051/117-1-2-woods-fishes-baits.json` |
| 141 | Carrot King Shard | `CARROT_KING_SHARD` | `minecraft:player_head` | 171,842 coins | 58,119 coins | - | - | - | - | `session-20261225-055051/152-7-12-oddities-shards.json` |
| 142 | Carrot Zest | `CARROT_ZEST` | `minecraft:paper` | 304,291 coins | 280,002 coins | 4.6k in 17 offers | 5.3k in 36 orders | 32.4k insta-buys in 7d | 22.5k insta-sells in 7d | `session-20261225-055615/038-events-feast.json` |
| 143 | Cascade Shard | `CASCADE_SHARD` | `minecraft:player_head` | 94,421 coins | 51,509 coins | - | - | - | - | `session-20261225-055051/150-5-12-oddities-shards.json` |
| 144 | Caster 6 | `CASTER_6` | `minecraft:enchanted_book` | 1,689,397 coins | 159,512 coins | - | - | - | - | `session-20261225-055051/140-1-4-enchantments-normal-enc.json` |
| 145 | Catalyst | `CATALYST` | `minecraft:nether_star` | 266,299 coins | 248,000 coins | 9.2k in 32 offers | 105.7k in 112 orders | 5.9k insta-buys in 7d | 1.9k insta-sells in 7d | `session-20261225-055615/017-minion-upgrades-fuel.json` |
| 146 | Cavernfish Shard | `CAVERNFISH_SHARD` | `minecraft:player_head` | 10,142 coins | 4,136.9 coins | - | - | - | - | `session-20261225-055051/147-2-12-oddities-shards.json` |
| 147 | Cavernshade Shard | `CAVERNSHADE_SHARD` | `minecraft:player_head` | 85,000 coins | 39,293 coins | - | - | - | - | `session-20261225-055051/155-10-12-oddities-shards.json` |
| 148 | Chameleon Shard | `CHAMELEON_SHARD` | `minecraft:player_head` | 636,076 coins | 598,633 coins | - | - | - | - | `session-20261225-055051/156-11-12-oddities-shards.json` |
| 149 | Champion 1 | `CHAMPION_1` | `minecraft:enchanted_book` | 5,128,932 coins | 4,328,521 coins | - | - | - | - | `session-20261225-055051/140-1-4-enchantments-normal-enc.json` |
| 150 | Cheeky Tiki Shard | `CHEEKY_TIKI_SHARD` | `minecraft:player_head` | 36,429 coins | 24,989 coins | - | - | - | - | `session-20261225-055051/150-5-12-oddities-shards.json` |
| 151 | Chili Pepper | `CHILI_PEPPER` | `minecraft:player_head` | 171,866 coins | 164,267 coins | 388.3k in 864 offers | 38.9k in 22 orders | 722.1k insta-buys in 7d | 337.3k insta-sells in 7d | `session-20261225-055615/021-minion-upgrades-inferno-minion.json` |
| 152 | Chill Shard | `CHILL_SHARD` | `minecraft:player_head` | 3,668.9 coins | 1,738.6 coins | - | - | - | - | `session-20261225-055051/146-1-12-oddities-shards.json` |
| 153 | Chocobun Shard | `CHOCOBUN_SHARD` | `minecraft:player_head` | 398,994 coins | 328,550 coins | - | - | - | - | `session-20261225-055051/147-2-12-oddities-shards.json` |
| 154 | Chocolate Syringe | `CHOCOLATE_SYRINGE` | `minecraft:player_head` | 124,730 coins | 17,003 coins | 1k in 172 offers | 2.8k in 49 orders | 161 insta-buys in 7d | 231 insta-sells in 7d | `session-20261225-055615/011-1-2-oddities-pet-upgrades.json` |
| 155 | Chuckwalla Shard | `CHUCKWALLA_SHARD` | `minecraft:player_head` | 37,079 coins | 26,286 coins | - | - | - | - | `session-20261225-055051/153-8-12-oddities-shards.json` |
| 156 | Chum | `CHUM` | `minecraft:paper` | 55.0 coins | 3.0 coins | - | - | - | - | `session-20261225-055051/123-woods-fishes-chum-fishing.json` |
| 157 | Cinderbat Shard | `CINDERBAT_SHARD` | `minecraft:player_head` | 100,000 coins | 32,607 coins | - | - | - | - | `session-20261225-055051/156-11-12-oddities-shards.json` |
| 158 | Claw Fossil | `CLAW_FOSSIL` | `minecraft:paper` | 108,395 coins | 63,501 coins | - | - | - | - | `session-20261225-055051/050-mining-fossils.json` |
| 159 | Clay Ball | `CLAY_BALL` | `minecraft:clay_ball` | 33.0 coins | 1.0 coins | - | - | - | - | `session-20261225-055051/111-woods-fishes-clay.json` |
| 160 | Clay Minion XII Upgrade Stone | `CLAY_MINION_XII_UPGRADE_STONE` | `minecraft:player_head` | 10,999,999 coins | 6,654,030 coins | 1.3k in 69 offers | 16 in 7 orders | 222 insta-buys in 7d | 67 insta-sells in 7d | `session-20261225-055615/020-minion-upgrades-upgrade-stones.json` |
| 161 | Cleave 6 | `CLEAVE_6` | `minecraft:enchanted_book` | 43,099,997 coins | 35,000,004 coins | - | - | - | - | `session-20261225-055051/140-1-4-enchantments-normal-enc.json` |
| 162 | Clipped Wings | `CLIPPED_WINGS` | `minecraft:paper` | 49,999 coins | 18,964 coins | 471 in 106 offers | 19k in 184 orders | 2.7k insta-buys in 7d | 4k insta-sells in 7d | `session-20261225-055615/002-1-4-oddities-reforge-stones.json` |
| 163 | Clubbed Fossil | `CLUBBED_FOSSIL` | `minecraft:paper` | 111,479 coins | 31,001 coins | - | - | - | - | `session-20261225-055051/050-mining-fossils.json` |
| 164 | Coal | `COAL` | `minecraft:coal` | 8.0 coins | 2.8 coins | - | - | - | - | `session-20261225-055051/026-mining-coal.json` |
| 165 | Cobblestone | `COBBLESTONE` | `minecraft:cobblestone` | 1.9 coins | 0.1 coins | - | - | - | - | `session-20261225-055051/025-mining-cobblestone.json` |
| 166 | Cocoa Beans | `COCOA_BEANS` | `minecraft:cocoa_beans` | 11.5 coins | 0.8 coins | - | - | - | - | `session-20261225-055051/012-farming-cocoa-beans.json` |
| 167 | Cocoaleech Shard | `COCOALEECH_SHARD` | `minecraft:player_head` | 1,124,291 coins | 872,768 coins | - | - | - | - | `session-20261225-055051/157-12-12-oddities-shards.json` |
| 168 | Cod Minion XII Upgrade Stone | `COD_MINION_XII_UPGRADE_STONE` | `minecraft:player_head` | 11,800,000 coins | 7,000,004 coins | 410 in 57 offers | 284 in 57 orders | 305 insta-buys in 7d | 177 insta-sells in 7d | `session-20261225-055615/020-minion-upgrades-upgrade-stones.json` |
| 169 | Cod Shard | `COD_SHARD` | `minecraft:player_head` | 3,068.1 coins | 2,158.1 coins | - | - | - | - | `session-20261225-055051/146-1-12-oddities-shards.json` |
| 170 | Colossal Experience Bottle | `COLOSSAL_EXPERIENCE_BOTTLE` | `minecraft:experience_bottle` | 2,399,996 coins | 2,000,009 coins | - | - | - | - | `session-20261225-055051/145-oddities-exp-bottles.json` |
| 171 | Common Bait | `COMMON_BAIT` | `minecraft:paper` | 1,749.3 coins | 2.2 coins | - | - | - | - | `session-20261225-055051/117-1-2-woods-fishes-baits.json` |
| 172 | Common Fighting Booster | `COMMON_FIGHTING_BOOSTER` | `minecraft:paper` | 1,159,996 coins | 176,757 coins | - | - | - | - | `session-20261225-055051/138-modifiers-foraging-boosters.json` |
| 173 | Common Foraging Fortune Booster | `COMMON_FORAGING_FORTUNE_BOOSTER` | `minecraft:paper` | 65,834 coins | 26,804 coins | - | - | - | - | `session-20261225-055051/138-modifiers-foraging-boosters.json` |
| 174 | Common Foraging Wisdom Booster | `COMMON_FORAGING_WISDOM_BOOSTER` | `minecraft:paper` | 27,965 coins | 23,577 coins | - | - | - | - | `session-20261225-055051/138-modifiers-foraging-boosters.json` |
| 175 | Common Hunting Wisdom Booster | `COMMON_HUNTING_WISDOM_BOOSTER` | `minecraft:paper` | 95,416 coins | 12,692 coins | - | - | - | - | `session-20261225-055051/138-modifiers-foraging-boosters.json` |
| 176 | Common Sweep Booster | `COMMON_SWEEP_BOOSTER` | `minecraft:paper` | 25,033 coins | 23,657 coins | - | - | - | - | `session-20261225-055051/138-modifiers-foraging-boosters.json` |
| 177 | Compact 1 | `COMPACT_1` | `minecraft:enchanted_book` | 4,949,999 coins | 4,433,420 coins | - | - | - | - | `session-20261225-055051/140-1-4-enchantments-normal-enc.json` |
| 178 | Compact Ooze | `COMPACT_OOZE` | `minecraft:paper` | 59,437 coins | 31,207 coins | - | - | - | - | `session-20261225-055051/072-crimson-isle-mini-bosses.json` |
| 179 | Compacted Moonflower | `COMPACTED_MOONFLOWER` | `minecraft:paper` | 51,524 coins | 50,086 coins | - | - | - | - | `session-20261225-055051/016-farming-moonflower.json` |
| 180 | Compacted Sunflower | `COMPACTED_SUNFLOWER` | `minecraft:paper` | 51,839 coins | 50,000 coins | - | - | - | - | `session-20261225-055051/015-farming-sunflower.json` |
| 181 | Compacted Wild Rose | `COMPACTED_WILD_ROSE` | `minecraft:paper` | 52,251 coins | 50,088 coins | - | - | - | - | `session-20261225-055051/017-farming-wild-rose.json` |
| 182 | Compactor | `COMPACTOR` | `minecraft:dropper` | 12,425 coins | 1.6 coins | 2.1k in 124 offers | 873 in 9 orders | 3k insta-buys in 7d | 2.2k insta-sells in 7d | `session-20261225-055615/019-minion-upgrades-upgrade-slot.json` |
| 183 | Concentrated Stone | `CONCENTRATED_STONE` | `minecraft:paper` | 332,126 coins | 323,612 coins | - | - | - | - | `session-20261225-055051/041-mining-hard-stone.json` |
| 184 | Condensed Lily Pad | `CONDENSED_LILY_PAD` | `minecraft:paper` | 257,604 coins | 248,779 coins | - | - | - | - | `session-20261225-055051/114-woods-fishes-lily-pad.json` |
| 185 | Condor Shard | `CONDOR_SHARD` | `minecraft:player_head` | 190,168 coins | 105,299 coins | - | - | - | - | `session-20261225-055051/156-11-12-oddities-shards.json` |
| 186 | Control Switch | `CONTROL_SWITCH` | `minecraft:paper` | 75,722 coins | 65,001 coins | - | - | - | - | `session-20261225-055051/046-mining-crystal-hollows.json` |
| 187 | Copper Ingot | `COPPER_INGOT` | `minecraft:paper` | 18.7 coins | 6.4 coins | - | - | - | - | `session-20261225-055051/028-mining-copper.json` |
| 188 | Coralot Shard | `CORALOT_SHARD` | `minecraft:player_head` | 70,591 coins | 33,604 coins | - | - | - | - | `session-20261225-055051/146-1-12-oddities-shards.json` |
| 189 | Corleonite | `CORLEONITE` | `minecraft:paper` | 873,045 coins | 805,475 coins | - | - | - | - | `session-20261225-055051/046-mining-crystal-hollows.json` |
| 190 | Cornucopia | `CORNUCOPIA` | `minecraft:paper` | 94,994 coins | 55,199 coins | 1.8k in 21 offers | 219.4k in 20 orders | 16.5k insta-buys in 7d | 19.8k insta-sells in 7d | `session-20261225-055615/038-events-feast.json` |
| 191 | Corrupt Soil | `CORRUPT_SOIL` | `minecraft:player_head` | 298,642 coins | 70,684 coins | 7.1k in 360 offers | 7.9k in 143 orders | 12.8k insta-buys in 7d | 5.5k insta-sells in 7d | `session-20261225-055615/019-minion-upgrades-upgrade-slot.json` |
| 192 | Corrupted Bait | `CORRUPTED_BAIT` | `minecraft:paper` | 345.3 coins | 19.1 coins | - | - | - | - | `session-20261225-055051/117-1-2-woods-fishes-baits.json` |
| 193 | Corrupted Fragment | `CORRUPTED_FRAGMENT` | `minecraft:paper` | 0.1 coins | N/A | - | - | - | - | `session-20261225-055051/071-crimson-isle-mob-drops.json` |
| 194 | Counter-Strike 5 | `COUNTER_STRIKE_5` | `minecraft:enchanted_book` | 24,190,484 coins | 19,322,861 coins | - | - | - | - | `session-20261225-055051/140-1-4-enchantments-normal-enc.json` |
| 195 | Cretan Bull Shard | `CRETAN_BULL_SHARD` | `minecraft:player_head` | 75,863 coins | 45,006 coins | - | - | - | - | `session-20261225-055051/147-2-12-oddities-shards.json` |
| 196 | Cricket Shard | `CRICKET_SHARD` | `minecraft:player_head` | 70,088 coins | 25,608 coins | - | - | - | - | `session-20261225-055051/148-3-12-oddities-shards.json` |
| 197 | Crimson Essence | `CRIMSON_ESSENCE` | `minecraft:player_head` | 1,175.5 coins | 1,156.5 coins | 222.7M in 1.1k offers | 988.6k in 24 orders | 307M insta-buys in 7d | 94M insta-sells in 7d | `session-20261225-055615/023-oddities-essence.json` |
| 198 | Crocodile Shard | `CROCODILE_SHARD` | `minecraft:player_head` | 317,118 coins | 290,500 coins | - | - | - | - | `session-20261225-055051/152-7-12-oddities-shards.json` |
| 199 | Crossguard Polish | `CROSSGUARD_POLISH` | `minecraft:paper` | 349,999 coins | 1,000.4 coins | 475 in 71 offers | 6.9k in 44 orders | 91 insta-buys in 7d | 8 insta-sells in 7d | `session-20261225-055615/002-1-4-oddities-reforge-stones.json` |
| 200 | Crow Shard | `CROW_SHARD` | `minecraft:player_head` | 169,999 coins | 144,266 coins | - | - | - | - | `session-20261225-055051/146-1-12-oddities-shards.json` |
| 201 | Crude Gabagool | `CRUDE_GABAGOOL` | `minecraft:player_head` | 606.8 coins | 506.0 coins | 683.8k in 305 offers | 19.3M in 359 orders | 707.8k insta-buys in 7d | 14.6M insta-sells in 7d | `session-20261225-055615/021-minion-upgrades-inferno-minion.json` |
| 202 | Cryo Shard | `CRYO_SHARD` | `minecraft:player_head` | 166,666 coins | 95,446 coins | - | - | - | - | `session-20261225-055051/154-9-12-oddities-shards.json` |
| 203 | Crystal Fragment | `CRYSTAL_FRAGMENT` | `minecraft:quartz` | 248,708 coins | 240,002 coins | - | - | - | - | `session-20261225-055051/063-combat-the-end.json` |
| 204 | Crystalized Moonlight | `CRYSTALIZED_MOONLIGHT` | `minecraft:paper` | 299,999 coins | 227,429 coins | 12.6k in 84 offers | 13.7k in 32 orders | 39k insta-buys in 7d | 18.8k insta-sells in 7d | `session-20261225-055615/038-events-feast.json` |
| 205 | Cubism 6 | `CUBISM_6` | `minecraft:enchanted_book` | 105,000,000 coins | 85,212,993 coins | - | - | - | - | `session-20261225-055051/140-1-4-enchantments-normal-enc.json` |
| 206 | Cuboa Shard | `CUBOA_SHARD` | `minecraft:player_head` | 128,653 coins | 54,907 coins | - | - | - | - | `session-20261225-055051/148-3-12-oddities-shards.json` |
| 207 | Cultivating 1 | `CULTIVATING_1` | `minecraft:enchanted_book` | 5,449,234 coins | 4,400,002 coins | - | - | - | - | `session-20261225-055051/140-1-4-enchantments-normal-enc.json` |
| 208 | Cup of Blood | `CUP_OF_BLOOD` | `minecraft:paper` | 440.0 coins | 132.0 coins | - | - | - | - | `session-20261225-055051/121-woods-fishes-lava-fishing.json` |
| 209 | Daedalus Stick | `DAEDALUS_STICK` | `minecraft:stick` | 535,632 coins | 460,001 coins | 2.2k in 467 offers | 36.7k in 1k orders | 1.7k insta-buys in 7d | 1.9k insta-sells in 7d | `session-20261225-055615/033-events-mythological.json` |
| 210 | Daedalus' Notes | `DAEDALUS_NOTES` | `minecraft:paper` | 11,000,000 coins | 7,834,476 coins | 2k in 473 offers | 22 in 7 orders | 332 insta-buys in 7d | 20 insta-sells in 7d | `session-20261225-055615/004-3-4-oddities-reforge-stones.json` |
| 211 | Daemon Shard | `DAEMON_SHARD` | `minecraft:player_head` | 1,096,532 coins | 936,734 coins | - | - | - | - | `session-20261225-055051/156-11-12-oddities-shards.json` |
| 212 | Dandelion | `DANDELION` | `minecraft:dandelion` | 259.9 coins | 61.5 coins | - | - | - | - | `session-20261225-055051/107-woods-fishes-flowers.json` |
| 213 | Dark Candy | `DARK_CANDY` | `minecraft:paper` | 28,093 coins | 20,500 coins | 2.4k in 14 offers | 98.9k in 29 orders | 10.9k insta-buys in 7d | 21.3k insta-sells in 7d | `session-20261225-055615/026-events-spooky.json` |
| 214 | Dark Oak Log | `DARK_OAK_LOG` | `minecraft:dark_oak_log` | 88.9 coins | 1.5 coins | - | - | - | - | `session-20261225-055051/096-wood-dark-oak.json` |
| 215 | Dark Oak Minion XII Upgrade Stone | `DARK_OAK_MINION_XII_UPGRADE_STONE` | `minecraft:player_head` | 8,000,000 coins | 3,000,000 coins | 5 in 4 offers | 69 in 34 orders | 83 insta-buys in 7d | 7 insta-sells in 7d | `session-20261225-055615/020-minion-upgrades-upgrade-stones.json` |
| 216 | Dark Orb | `DARK_ORB` | `minecraft:paper` | 101,061 coins | 30,541 coins | 6.2k in 782 offers | 5.7k in 86 orders | 6.3k insta-buys in 7d | 7.6k insta-sells in 7d | `session-20261225-055615/007-oddities-power-stones.json` |
| 217 | Dark Queen's Soul | `DARK_QUEENS_SOUL` | `minecraft:clay_ball` | 37,184 coins | 4,504 coins | 79.7k in 38 offers | 461.2k in 81 orders | 12.1k insta-buys in 7d | 209.3k insta-sells in 7d | `session-20261225-055615/044-oddities-upgrade-fragments.json` |
| 218 | Dayswitch | `DAYSWITCH` | `minecraft:player_head` | 445,499 coins | 10.2 coins | 40 in 11 offers | 2.7k in 24 orders | 78 insta-buys in 7d | 13 insta-sells in 7d | `session-20261225-055615/017-minion-upgrades-fuel.json` |
| 219 | Decoy | `DECOY` | `minecraft:polar_bear_spawn_egg` | 2,097.2 coins | 550.1 coins | 442.1k in 346 offers | 4.5M in 134 orders | 124.9k insta-buys in 7d | 273.9k insta-sells in 7d | `session-20261225-055051/079-catacombs-secret-drops.json` |
| 220 | Deep Root | `DEEP_ROOT` | `minecraft:paper` | 5,493.6 coins | 3,009.1 coins | - | - | - | - | `session-20261225-055051/126-woods-fishes-moonglade-marsh.json` |
| 221 | Deep Sea Orb | `DEEP_SEA_ORB` | `minecraft:paper` | 14,500,000 coins | 11,768,432 coins | 415 in 107 offers | 1.5k in 163 orders | 1.5k insta-buys in 7d | 923 insta-sells in 7d | `session-20261225-055615/004-3-4-oddities-reforge-stones.json` |
| 222 | Deepfries | `DEEPFRIES` | `minecraft:paper` | 56,965 coins | 41,894 coins | 2.9k in 30 offers | 98.5k in 116 orders | 12.7k insta-buys in 7d | 14.5k insta-sells in 7d | `session-20261225-055615/038-events-feast.json` |
| 223 | Delicate 5 | `DELICATE_5` | `minecraft:enchanted_book` | 1,861,998 coins | 700,001 coins | - | - | - | - | `session-20261225-055051/140-1-4-enchantments-normal-enc.json` |
| 224 | Derelict Ashe | `DERELICT_ASHE` | `minecraft:gunpowder` | 1,595.8 coins | 1,387.9 coins | - | - | - | - | `session-20261225-055051/070-slayers-inferno-demonlord.json` |
| 225 | Designer Coffee Beans | `DESIGNER_COFFEE_BEANS` | `minecraft:paper` | 220,433 coins | 150,000 coins | 1.9k in 55 offers | 7.5k in 25 orders | 15.8k insta-buys in 7d | 18.2k insta-sells in 7d | `session-20261225-055615/038-events-feast.json` |
| 226 | Diamante's Handle | `DIAMANTES_HANDLE` | `minecraft:paper` | 1,041,928 coins | 963,509 coins | - | - | - | - | `session-20261225-055051/077-catacombs-special-fragments.json` |
| 227 | Diamond | `DIAMOND` | `minecraft:diamond` | 15.8 coins | 7.0 coins | - | - | - | - | `session-20261225-055051/031-mining-diamond.json` |
| 228 | Diamond Atom | `DIAMOND_ATOM` | `minecraft:paper` | 186,000 coins | 10,051 coins | 587 in 126 offers | 6.3k in 51 orders | 389 insta-buys in 7d | 234 insta-sells in 7d | `session-20261225-055615/004-3-4-oddities-reforge-stones.json` |
| 229 | Diamond Essence | `DIAMOND_ESSENCE` | `minecraft:player_head` | 318.5 coins | 273.4 coins | 23.5M in 503 offers | 241.9k in 5 orders | 14.7M insta-buys in 7d | 15.8M insta-sells in 7d | `session-20261225-055615/023-oddities-essence.json` |
| 230 | Diamond Flesh | `DIAMOND_FLESH` | `minecraft:paper` | 1,330,037 coins | 592,494 coins | 3.8k in 379 offers | 2.1k in 234 orders | 895 insta-buys in 7d | 28 insta-sells in 7d | `session-20261225-055615/007-oddities-power-stones.json` |
| 231 | Diamond Lotus | `DIAMOND_LOTUS` | `minecraft:paper` | 15,440,997 coins | 12,000,000 coins | - | - | - | - | `session-20261225-055051/128-woods-fishes-lotus-atoll.json` |
| 232 | Diamond Magmafish | `DIAMOND_MAGMAFISH` | `minecraft:paper` | 6,858,240 coins | 5,582,404 coins | - | - | - | - | `session-20261225-055051/120-woods-fishes-magmafish.json` |
| 233 | Diamond Spreading | `DIAMOND_SPREADING` | `minecraft:diamond` | 23,707 coins | 3,000.1 coins | 1.6k in 74 offers | 7.6k in 73 orders | 20.5k insta-buys in 7d | 10.6k insta-sells in 7d | `session-20261225-055615/019-minion-upgrades-upgrade-slot.json` |
| 234 | Diamonite | `DIAMONITE` | `minecraft:paper` | 5,015,617 coins | 3,525,007 coins | 114 in 35 offers | 142 in 61 orders | 1.6k insta-buys in 7d | 146 insta-sells in 7d | `session-20261225-055615/004-3-4-oddities-reforge-stones.json` |
| 235 | Digested Mushrooms | `DIGESTED_MUSHROOMS` | `minecraft:paper` | 3,430.1 coins | 578.8 coins | - | - | - | - | `session-20261225-055051/071-crimson-isle-mob-drops.json` |
| 236 | Displaced Leech | `DISPLACED_LEECH` | `minecraft:paper` | 550,000 coins | 265,001 coins | 85 in 6 offers | 2k in 94 orders | 1.4k insta-buys in 7d | 110 insta-sells in 7d | `session-20261225-055615/007-oddities-power-stones.json` |
| 237 | Divan Fragment | `DIVAN_FRAGMENT` | `minecraft:paper` | 366,571 coins | 346,383 coins | - | - | - | - | `session-20261225-055051/046-mining-crystal-hollows.json` |
| 238 | Divan's Powder Coating | `DIVANS_POWDER_COATING` | `minecraft:player_head` | 57,232,962 coins | 52,337,965 coins | - | - | - | - | `session-20261225-055051/133-modifiers-item-upgrades.json` |
| 239 | Dive Ghast Shard | `DIVE_GHAST_SHARD` | `minecraft:player_head` | 192,438 coins | 96,277 coins | - | - | - | - | `session-20261225-055051/155-10-12-oddities-shards.json` |
| 240 | Dodo Shard | `DODO_SHARD` | `minecraft:player_head` | 454,637 coins | 372,708 coins | - | - | - | - | `session-20261225-055051/157-12-12-oddities-shards.json` |
| 241 | Doomspiral Shard | `DOOMSPIRAL_SHARD` | `minecraft:player_head` | 94,961 coins | 71,418 coins | - | - | - | - | `session-20261225-055051/156-11-12-oddities-shards.json` |
| 242 | Draconic Shard | `DRACONIC_SHARD` | `minecraft:player_head` | 54,443 coins | 32,016 coins | - | - | - | - | `session-20261225-055051/152-7-12-oddities-shards.json` |
| 243 | Dragon Claw | `DRAGON_CLAW` | `minecraft:paper` | 4,271,604 coins | 3,852,039 coins | 2.7k in 408 offers | 3.2k in 763 orders | 5.4k insta-buys in 7d | 2.1k insta-sells in 7d | `session-20261225-055615/002-1-4-oddities-reforge-stones.json` |
| 244 | Dragon Essence | `DRAGON_ESSENCE` | `minecraft:player_head` | 5,172 coins | 4,792.7 coins | 11M in 1.2k offers | 717.4k in 33 orders | 6.3M insta-buys in 7d | 4.3M insta-sells in 7d | `session-20261225-055615/023-oddities-essence.json` |
| 245 | Dragon Horn | `DRAGON_HORN` | `minecraft:paper` | 1,336,637 coins | 1,000,000 coins | 2.7k in 617 offers | 1.7k in 17 orders | 2.2k insta-buys in 7d | 1.7k insta-sells in 7d | `session-20261225-055615/004-3-4-oddities-reforge-stones.json` |
| 246 | Dragon Scale | `DRAGON_SCALE` | `minecraft:paper` | 102,454 coins | 29,898 coins | 1.9k in 362 offers | 6.2k in 85 orders | 843 insta-buys in 7d | 702 insta-sells in 7d | `session-20261225-055615/002-1-4-oddities-reforge-stones.json` |
| 247 | Dragonfly Shard | `DRAGONFLY_SHARD` | `minecraft:player_head` | 102,571 coins | 66,704 coins | - | - | - | - | `session-20261225-055051/155-10-12-oddities-shards.json` |
| 248 | Dreadwing Shard | `DREADWING_SHARD` | `minecraft:player_head` | 62,583 coins | 44,783 coins | - | - | - | - | `session-20261225-055051/152-7-12-oddities-shards.json` |
| 249 | Driftling Shard | `DRIFTLING_SHARD` | `minecraft:player_head` | 10,130 coins | 5,001.1 coins | - | - | - | - | `session-20261225-055051/149-4-12-oddities-shards.json` |
| 250 | Drill Motor | `DRILL_MOTOR` | `minecraft:paper` | 4,828,043 coins | 4,500,009 coins | - | - | - | - | `session-20261225-055051/045-mining-forge.json` |
| 251 | Drowned Shard | `DROWNED_SHARD` | `minecraft:player_head` | 20,713 coins | 11,532 coins | - | - | - | - | `session-20261225-055051/151-6-12-oddities-shards.json` |
| 252 | Drybark Shard | `DRYBARK_SHARD` | `minecraft:player_head` | 16,173 coins | 9,117.9 coins | - | - | - | - | `session-20261225-055051/153-8-12-oddities-shards.json` |
| 253 | Dumpster Diver Shard | `DUMPSTER_DIVER_SHARD` | `minecraft:player_head` | 50,148 coins | 32,301 coins | - | - | - | - | `session-20261225-055051/146-1-12-oddities-shards.json` |
| 254 | Dung Beetle Shard | `DUNG_BEETLE_SHARD` | `minecraft:player_head` | 28,962 coins | 11,719 coins | - | - | - | - | `session-20261225-055051/150-5-12-oddities-shards.json` |
| 255 | Dungeon Chest Key | `DUNGEON_CHEST_KEY` | `minecraft:paper` | 489,994 coins | 404,554 coins | 2.5k in 54 offers | 2.6k in 22 orders | 14.9k insta-buys in 7d | 15.2k insta-sells in 7d | `session-20261225-055051/079-catacombs-secret-drops.json` |
| 256 | Duplico Shard | `DUPLICO_SHARD` | `minecraft:player_head` | 14,154 coins | 10,565 coins | - | - | - | - | `session-20261225-055051/149-4-12-oddities-shards.json` |
| 257 | Dustybit Shard | `DUSTYBIT_SHARD` | `minecraft:player_head` | 35,128 coins | 17,302 coins | - | - | - | - | `session-20261225-055051/150-5-12-oddities-shards.json` |
| 258 | Dwarven Geode | `DWARVEN_GEODE` | `minecraft:paper` | 4,520,792 coins | 1,185,469 coins | 2.5k in 430 offers | 1.4k in 62 orders | 1.4k insta-buys in 7d | 149 insta-sells in 7d | `session-20261225-055615/004-3-4-oddities-reforge-stones.json` |
| 259 | Dwarven Super Compactor | `DWARVEN_SUPER_COMPACTOR` | `minecraft:dropper` | 294,775 coins | 62,287 coins | 9.3k in 599 offers | 7.9k in 564 orders | 3.4k insta-buys in 7d | 3.2k insta-sells in 7d | `session-20261225-055615/019-minion-upgrades-upgrade-slot.json` |
| 260 | Dwarven Treasure | `DWARVEN_TREASURE` | `minecraft:paper` | 2,999.8 coins | N/A | 349 in 16 offers | No Orders! | 10.7k insta-buys in 7d | - | `session-20261225-055615/002-1-4-oddities-reforge-stones.json` |
| 261 | Earthworm Shard | `EARTHWORM_SHARD` | `minecraft:player_head` | 56,896 coins | 24,423 coins | - | - | - | - | `session-20261225-055051/149-4-12-oddities-shards.json` |
| 262 | Eccentric Painting | `ECCENTRIC_PAINTING` | `minecraft:paper` | 14,999,999 coins | 13,248,760 coins | 1.9k in 224 offers | 1.8k in 237 orders | 1k insta-buys in 7d | 243 insta-sells in 7d | `session-20261225-055615/007-oddities-power-stones.json` |
| 263 | Ectoplasm | `ECTOPLASM` | `minecraft:paper` | 288,398 coins | 243,083 coins | 977 in 31 offers | 4.8k in 16 orders | 28.9k insta-buys in 7d | 37k insta-sells in 7d | `session-20261225-055615/026-events-spooky.json` |
| 264 | Eel Shard | `EEL_SHARD` | `minecraft:player_head` | 100,394 coins | 76,273 coins | - | - | - | - | `session-20261225-055051/152-7-12-oddities-shards.json` |
| 265 | Egg | `EGG` | `minecraft:egg` | 70.0 coins | 3.9 coins | - | - | - | - | `session-20261225-055051/020-farming-chicken-feather.json` |
| 266 | Electron Transmitter | `ELECTRON_TRANSMITTER` | `minecraft:paper` | 62,033 coins | 54,815 coins | - | - | - | - | `session-20261225-055051/046-mining-crystal-hollows.json` |
| 267 | Ember Shard | `EMBER_SHARD` | `minecraft:player_head` | 7,534.5 coins | 4,224.4 coins | - | - | - | - | `session-20261225-055051/150-5-12-oddities-shards.json` |
| 268 | Emerald | `EMERALD` | `minecraft:emerald` | 18.9 coins | 5.0 coins | - | - | - | - | `session-20261225-055051/033-mining-emerald.json` |
| 269 | Emperor's Skull | `EMPERORS_SKULL` | `minecraft:paper` | 2,835,940 coins | 2,495,701 coins | - | - | - | - | `session-20261225-055051/119-woods-fishes-mob-drops.json` |
| 270 | Empty Chum Bucket | `EMPTY_CHUM_BUCKET` | `minecraft:player_head` | 20,052 coins | 12,638 coins | - | - | - | - | `session-20261225-055051/123-woods-fishes-chum-fishing.json` |
| 271 | Enchanted Acacia Log | `ENCHANTED_ACACIA_LOG` | `minecraft:acacia_log` | 1,929.1 coins | 1,648 coins | - | - | - | - | `session-20261225-055051/097-wood-acacia.json` |
| 272 | Enchanted Ancient Claw | `ENCHANTED_ANCIENT_CLAW` | `minecraft:flint` | 31,880 coins | 31,000 coins | 27.6k in 64 offers | 46.6k in 21 orders | 597k insta-buys in 7d | 1.8M insta-sells in 7d | `session-20261225-055615/033-events-mythological.json` |
| 273 | Enchanted Baked Potato | `ENCHANTED_BAKED_POTATO` | `minecraft:baked_potato` | 39,388 coins | 37,551 coins | - | - | - | - | `session-20261225-055051/008-farming-potato.json` |
| 274 | Enchanted Birch Log | `ENCHANTED_BIRCH_LOG` | `minecraft:birch_log` | 1,773.6 coins | 1,468.9 coins | - | - | - | - | `session-20261225-055051/095-wood-birch.json` |
| 275 | Enchanted Blaze Powder | `ENCHANTED_BLAZE_POWDER` | `minecraft:blaze_powder` | 5,870.8 coins | 5,403.9 coins | - | - | - | - | `session-20261225-055051/062-combat-blaze-rod.json` |
| 276 | Enchanted Blaze Rod | `ENCHANTED_BLAZE_ROD` | `minecraft:blaze_rod` | 929,999 coins | 882,501 coins | - | - | - | - | `session-20261225-055051/062-combat-blaze-rod.json` |
| 277 | Enchanted Bone | `ENCHANTED_BONE` | `minecraft:bone` | 2,960.4 coins | 2,563.9 coins | - | - | - | - | `session-20261225-055051/052-combat-bone.json` |
| 278 | Enchanted Bone Block | `ENCHANTED_BONE_BLOCK` | `minecraft:paper` | 88,996 coins | 76,419 coins | - | - | - | - | `session-20261225-055051/052-combat-bone.json` |
| 279 | Enchanted Bone Meal | `ENCHANTED_BONE_MEAL` | `minecraft:bone_meal` | 1.4 coins | N/A | - | - | - | - | `session-20261225-055051/052-combat-bone.json` |
| 280 | Enchanted Bread | `ENCHANTED_BREAD` | `minecraft:bread` | 189.0 coins | 20.4 coins | 244.5k in 46 offers | 4M in 66 orders | 1.3M insta-buys in 7d | 17.3M insta-sells in 7d | `session-20261225-055051/006-farming-wheat-seeds.json` |
| 281 | Enchanted Brown Mushroom | `ENCHANTED_BROWN_MUSHROOM` | `minecraft:brown_mushroom` | 686.9 coins | 555.2 coins | - | - | - | - | `session-20261225-055051/011-farming-mushrooms.json` |
| 282 | Enchanted Brown Mushroom Block | `ENCHANTED_BROWN_MUSHROOM_BLOCK` | `minecraft:brown_mushroom_block` | 99,161 coins | 88,574 coins | - | - | - | - | `session-20261225-055051/011-farming-mushrooms.json` |
| 283 | Enchanted Cactus | `ENCHANTED_CACTUS` | `minecraft:cactus` | 38,555 coins | 36,561 coins | - | - | - | - | `session-20261225-055051/013-farming-cactus.json` |
| 284 | Enchanted Cactus Green | `ENCHANTED_CACTUS_GREEN` | `minecraft:green_dye` | 333.5 coins | 223.7 coins | - | - | - | - | `session-20261225-055051/013-farming-cactus.json` |
| 285 | Enchanted Cake | `ENCHANTED_CAKE` | `minecraft:cake` | 202,977 coins | 2,527 coins | - | - | - | - | `session-20261225-055051/020-farming-chicken-feather.json` |
| 286 | Enchanted Carrot | `ENCHANTED_CARROT` | `minecraft:carrot` | 275.1 coins | 232.1 coins | 8.8M in 864 offers | 17.3M in 363 orders | 4.4M insta-buys in 7d | 30.4M insta-sells in 7d | `session-20261225-055051/007-farming-carrot.json` |
| 287 | Enchanted Charcoal | `ENCHANTED_CHARCOAL` | `minecraft:charcoal` | 13,959 coins | 5,142.8 coins | - | - | - | - | `session-20261225-055051/026-mining-coal.json` |
| 288 | Enchanted Clay | `ENCHANTED_CLAY` | `minecraft:clay` | 76,369 coins | 75,382 coins | - | - | - | - | `session-20261225-055051/111-woods-fishes-clay.json` |
| 289 | Enchanted Clay Ball | `ENCHANTED_CLAY_BALL` | `minecraft:clay_ball` | 540.0 coins | 467.9 coins | - | - | - | - | `session-20261225-055051/111-woods-fishes-clay.json` |
| 290 | Enchanted Coal | `ENCHANTED_COAL` | `minecraft:coal` | 1,317.3 coins | 990.0 coins | - | - | - | - | `session-20261225-055051/026-mining-coal.json` |
| 291 | Enchanted Coal Block | `ENCHANTED_COAL_BLOCK` | `minecraft:coal_block` | 28,845 coins | 27,000 coins | - | - | - | - | `session-20261225-055051/026-mining-coal.json` |
| 292 | Enchanted Cobblestone | `ENCHANTED_COBBLESTONE` | `minecraft:cobblestone` | 368.9 coins | 247.4 coins | - | - | - | - | `session-20261225-055051/025-mining-cobblestone.json` |
| 293 | Enchanted Cocoa Beans | `ENCHANTED_COCOA_BEANS` | `minecraft:cocoa_beans` | 204.9 coins | 129.6 coins | - | - | - | - | `session-20261225-055051/012-farming-cocoa-beans.json` |
| 294 | Enchanted Cooked Cod | `ENCHANTED_COOKED_COD` | `minecraft:cooked_cod` | 148,205 coins | 138,661 coins | - | - | - | - | `session-20261225-055051/103-fish-cod.json` |
| 295 | Enchanted Cooked Mutton | `ENCHANTED_COOKED_MUTTON` | `minecraft:cooked_mutton` | 127,424 coins | 123,506 coins | - | - | - | - | `session-20261225-055051/021-farming-mutton-wool.json` |
| 296 | Enchanted Cooked Porkchop | `ENCHANTED_COOKED_PORKCHOP` | `minecraft:cooked_porkchop` | 133,397 coins | 122,815 coins | - | - | - | - | `session-20261225-055051/019-farming-pork.json` |
| 297 | Enchanted Cooked Pufferfish | `ENCHANTED_COOKED_PUFFERFISH` | `minecraft:paper` | 1,899,992 coins | 1,573,358 coins | - | - | - | - | `session-20261225-055051/106-fish-pufferfish.json` |
| 298 | Enchanted Cooked Rabbit | `ENCHANTED_COOKED_RABBIT` | `minecraft:cooked_rabbit` | 109,223 coins | 99,058 coins | - | - | - | - | `session-20261225-055051/022-farming-rabbit.json` |
| 299 | Enchanted Cooked Salmon | `ENCHANTED_COOKED_SALMON` | `minecraft:cooked_salmon` | 255,667 coins | 253,000 coins | - | - | - | - | `session-20261225-055051/104-fish-salmon.json` |
| 300 | Enchanted Cooked Tropical Fish | `ENCHANTED_COOKED_TROPICAL_FISH` | `minecraft:paper` | 3,999,997 coins | 2,780,002 coins | - | - | - | - | `session-20261225-055051/105-fish-tropical-fish.json` |
| 301 | Enchanted Cookie | `ENCHANTED_COOKIE` | `minecraft:cookie` | 27,209 coins | 24,900 coins | - | - | - | - | `session-20261225-055051/012-farming-cocoa-beans.json` |
| 302 | Enchanted Copper Block | `ENCHANTED_COPPER_BLOCK` | `minecraft:paper` | 212,276 coins | 200,011 coins | - | - | - | - | `session-20261225-055051/028-mining-copper.json` |
| 303 | Enchanted Copper Ingot | `ENCHANTED_COPPER_INGOT` | `minecraft:paper` | 1,299.7 coins | 1,127.7 coins | - | - | - | - | `session-20261225-055051/028-mining-copper.json` |
| 304 | Enchanted Dandelion | `ENCHANTED_DANDELION` | `minecraft:dandelion` | 14,216 coins | 11,217 coins | - | - | - | - | `session-20261225-055051/107-woods-fishes-flowers.json` |
| 305 | Enchanted Dark Oak Log | `ENCHANTED_DARK_OAK_LOG` | `minecraft:dark_oak_log` | 1,423.4 coins | 1,155.4 coins | - | - | - | - | `session-20261225-055051/096-wood-dark-oak.json` |
| 306 | Enchanted Diamond | `ENCHANTED_DIAMOND` | `minecraft:diamond` | 1,432.5 coins | 1,280.1 coins | - | - | - | - | `session-20261225-055051/031-mining-diamond.json` |
| 307 | Enchanted Diamond Block | `ENCHANTED_DIAMOND_BLOCK` | `minecraft:diamond_block` | 204,900 coins | 202,376 coins | - | - | - | - | `session-20261225-055051/031-mining-diamond.json` |
| 308 | Enchanted Egg | `ENCHANTED_EGG` | `minecraft:egg` | 3,901.4 coins | 1,015.9 coins | - | - | - | - | `session-20261225-055051/020-farming-chicken-feather.json` |
| 309 | Enchanted Emerald | `ENCHANTED_EMERALD` | `minecraft:emerald` | 1,438.5 coins | 1,285.1 coins | - | - | - | - | `session-20261225-055051/033-mining-emerald.json` |
| 310 | Enchanted Emerald Block | `ENCHANTED_EMERALD_BLOCK` | `minecraft:emerald_block` | 163,095 coins | 150,116 coins | - | - | - | - | `session-20261225-055051/033-mining-emerald.json` |
| 311 | Enchanted End Stone | `ENCHANTED_END_STONE` | `minecraft:end_stone` | 338.5 coins | 288.2 coins | - | - | - | - | `session-20261225-055051/036-mining-end-stone.json` |
| 312 | Enchanted Ender Pearl | `ENCHANTED_ENDER_PEARL` | `minecraft:ender_pearl` | 497.0 coins | 491.9 coins | - | - | - | - | `session-20261225-055051/056-combat-ender-pearl.json` |
| 313 | Enchanted Eye of Ender | `ENCHANTED_EYE_OF_ENDER` | `minecraft:ender_eye` | 17,468 coins | 11,386 coins | - | - | - | - | `session-20261225-055051/056-combat-ender-pearl.json` |
| 314 | Enchanted Feather | `ENCHANTED_FEATHER` | `minecraft:feather` | 449.4 coins | 401.2 coins | - | - | - | - | `session-20261225-055051/020-farming-chicken-feather.json` |
| 315 | Enchanted Fermented Spider Eye | `ENCHANTED_FERMENTED_SPIDER_EYE` | `minecraft:fermented_spider_eye` | 83,471 coins | 78,942 coins | - | - | - | - | `session-20261225-055051/054-combat-arachnids.json` |
| 316 | Enchanted Fig Log | `ENCHANTED_FIG_LOG` | `minecraft:player_head` | 2,737.1 coins | 2,720.5 coins | - | - | - | - | `session-20261225-055051/099-wood-fig.json` |
| 317 | Enchanted Firework Rocket | `ENCHANTED_FIREWORK_ROCKET` | `minecraft:firework_rocket` | 439,538 coins | 302,227 coins | - | - | - | - | `session-20261225-055051/055-combat-gunpowder.json` |
| 318 | Enchanted Flint | `ENCHANTED_FLINT` | `minecraft:flint` | 2,963.7 coins | 2,901.2 coins | - | - | - | - | `session-20261225-055051/037-mining-flint-gravel.json` |
| 319 | Enchanted Ghast Tear | `ENCHANTED_GHAST_TEAR` | `minecraft:ghast_tear` | 854.0 coins | 453.0 coins | - | - | - | - | `session-20261225-055051/058-combat-ghast-tear.json` |
| 320 | Enchanted Glacite | `ENCHANTED_GLACITE` | `minecraft:packed_ice` | 1,899.8 coins | 1,823.8 coins | - | - | - | - | `session-20261225-055051/048-mining-glacite-tunnels.json` |
| 321 | Enchanted Glass | `ENCHANTED_GLASS` | `minecraft:paper` | 240,639 coins | 193,782 coins | - | - | - | - | `session-20261225-055051/038-mining-sand.json` |
| 322 | Enchanted Glistering Melon Slice | `ENCHANTED_GLISTERING_MELON_SLICE` | `minecraft:glistering_melon_slice` | 49,818 coins | 1.5 coins | - | - | - | - | `session-20261225-055051/010-farming-melon.json` |
| 323 | Enchanted Glowstone | `ENCHANTED_GLOWSTONE` | `minecraft:glowstone` | 138,763 coins | 125,918 coins | - | - | - | - | `session-20261225-055051/082-crimson-isle-glowstone.json` |
| 324 | Enchanted Glowstone Dust | `ENCHANTED_GLOWSTONE_DUST` | `minecraft:glowstone_dust` | 2,114 coins | 1,898 coins | - | - | - | - | `session-20261225-055051/082-crimson-isle-glowstone.json` |
| 325 | Enchanted Gold Block | `ENCHANTED_GOLD_BLOCK` | `minecraft:gold_block` | 77,438 coins | 73,555 coins | - | - | - | - | `session-20261225-055051/030-mining-gold.json` |
| 326 | Enchanted Gold Ingot | `ENCHANTED_GOLD_INGOT` | `minecraft:gold_ingot` | 494.2 coins | 468.5 coins | - | - | - | - | `session-20261225-055051/030-mining-gold.json` |
| 327 | Enchanted Golden Carrot | `ENCHANTED_GOLDEN_CARROT` | `minecraft:golden_carrot` | 39,548 coins | 37,646 coins | 44.6k in 74 offers | 49.6k in 20 orders | 313.1k insta-buys in 7d | 469.3k insta-sells in 7d | `session-20261225-055051/007-farming-carrot.json` |
| 328 | Enchanted Golden Hopper | `ENCHANTED_GOLDEN_HOPPER` | `minecraft:paper` | 462,964 coins | 403,190 coins | 18.4k in 764 offers | 15.3k in 384 orders | 15.6k insta-buys in 7d | 7.8k insta-sells in 7d | `session-20261225-055615/018-minion-upgrades-automated-shi.json` |
| 329 | Enchanted Gunpowder | `ENCHANTED_GUNPOWDER` | `minecraft:gunpowder` | 5,484.3 coins | 4,735.2 coins | - | - | - | - | `session-20261225-055051/055-combat-gunpowder.json` |
| 330 | Enchanted Hard Stone | `ENCHANTED_HARD_STONE` | `minecraft:stone` | 599.9 coins | 527.0 coins | - | - | - | - | `session-20261225-055051/041-mining-hard-stone.json` |
| 331 | Enchanted Hay Bale | `ENCHANTED_HAY_BALE` | `minecraft:hay_block` | 64,001 coins | 62,586 coins | 21.5k in 50 offers | 1.2M in 404 orders | 134.2k insta-buys in 7d | 385.8k insta-sells in 7d | `session-20261225-055051/006-farming-wheat-seeds.json` |
| 332 | Enchanted Helix Log | `ENCHANTED_HELIX_LOG` | `minecraft:paper` | 3,247.5 coins | 3,220.7 coins | - | - | - | - | `session-20261225-055051/101-wood-helix.json` |
| 333 | Enchanted Honeycomb | `ENCHANTED_HONEYCOMB` | `minecraft:paper` | 15,822 coins | 14,508 coins | - | - | - | - | `session-20261225-055051/127-woods-fishes-torrhus-canyon.json` |
| 334 | Enchanted Honeycomb Block | `ENCHANTED_HONEYCOMB_BLOCK` | `minecraft:paper` | 2,499,997 coins | 2,094,386 coins | - | - | - | - | `session-20261225-055051/127-woods-fishes-torrhus-canyon.json` |
| 335 | Enchanted Ice | `ENCHANTED_ICE` | `minecraft:ice` | 241.0 coins | 111.1 coins | - | - | - | - | `session-20261225-055051/039-mining-ice.json` |
| 336 | Enchanted Ink Puddle | `ENCHANTED_INK_PUDDLE` | `minecraft:paper` | 1,983,000 coins | 1,700,001 coins | - | - | - | - | `session-20261225-055051/115-woods-fishes-ink-sac.json` |
| 337 | Enchanted Ink Sac | `ENCHANTED_INK_SAC` | `minecraft:ink_sac` | 10,930 coins | 9,804.7 coins | - | - | - | - | `session-20261225-055051/115-woods-fishes-ink-sac.json` |
| 338 | Enchanted Iron Block | `ENCHANTED_IRON_BLOCK` | `minecraft:iron_block` | 76,998 coins | 72,441 coins | - | - | - | - | `session-20261225-055051/029-mining-iron.json` |
| 339 | Enchanted Iron Ingot | `ENCHANTED_IRON_INGOT` | `minecraft:iron_ingot` | 513.0 coins | 432.2 coins | - | - | - | - | `session-20261225-055051/029-mining-iron.json` |
| 340 | Enchanted Jungle Log | `ENCHANTED_JUNGLE_LOG` | `minecraft:jungle_log` | 2,114.4 coins | 1,410.8 coins | - | - | - | - | `session-20261225-055051/098-wood-jungle.json` |
| 341 | Enchanted Lapis Lazuli | `ENCHANTED_LAPIS_LAZULI` | `minecraft:lapis_lazuli` | 858.0 coins | 704.6 coins | - | - | - | - | `session-20261225-055051/032-mining-lapis.json` |
| 342 | Enchanted Lapis Lazuli Block | `ENCHANTED_LAPIS_LAZULI_BLOCK` | `minecraft:lapis_block` | 99,443 coins | 97,116 coins | - | - | - | - | `session-20261225-055051/032-mining-lapis.json` |
| 343 | Enchanted Lava Bucket | `ENCHANTED_LAVA_BUCKET` | `minecraft:lava_bucket` | 71,680 coins | 58,135 coins | 11.5k in 412 offers | 40.5k in 664 orders | 41k insta-buys in 7d | 16k insta-sells in 7d | `session-20261225-055615/017-minion-upgrades-fuel.json` |
| 344 | Enchanted Leather | `ENCHANTED_LEATHER` | `minecraft:leather` | 1,446.2 coins | 1,269.7 coins | - | - | - | - | `session-20261225-055051/018-farming-leather-beef.json` |
| 345 | Enchanted Lily Pad | `ENCHANTED_LILY_PAD` | `minecraft:lily_pad` | 5,181.5 coins | 4,112.1 coins | - | - | - | - | `session-20261225-055051/114-woods-fishes-lily-pad.json` |
| 346 | Enchanted Lush Berberis | `ENCHANTED_LUSH_BERBERIS` | `minecraft:large_fern` | 1,683 coins | 564.6 coins | 461.3k in 368 offers | 1.2M in 74 orders | 712.5k insta-buys in 7d | 926.6k insta-sells in 7d | `session-20261225-055615/040-oddities-cross-dimensional.json` |
| 347 | Enchanted Magma Cream | `ENCHANTED_MAGMA_CREAM` | `minecraft:magma_cream` | 2,590.5 coins | 1,727 coins | - | - | - | - | `session-20261225-055051/060-combat-magma-cream.json` |
| 348 | Enchanted Mangrove Log | `ENCHANTED_MANGROVE_LOG` | `minecraft:player_head` | 3,218.3 coins | 2,959.4 coins | - | - | - | - | `session-20261225-055051/100-wood-mangrove.json` |
| 349 | Enchanted Melon | `ENCHANTED_MELON` | `minecraft:melon` | 12,895 coins | 12,279 coins | - | - | - | - | `session-20261225-055051/010-farming-melon.json` |
| 350 | Enchanted Melon Slice | `ENCHANTED_MELON_SLICE` | `minecraft:melon_slice` | 93.0 coins | 74.5 coins | - | - | - | - | `session-20261225-055051/010-farming-melon.json` |
| 351 | Enchanted Mithril | `ENCHANTED_MITHRIL` | `minecraft:prismarine_crystals` | 2,219.6 coins | 2,110.2 coins | - | - | - | - | `session-20261225-055051/044-mining-dwarven-mines.json` |
| 352 | Enchanted Moonflower | `ENCHANTED_MOONFLOWER` | `minecraft:blue_orchid` | 451.2 coins | 293.8 coins | - | - | - | - | `session-20261225-055051/016-farming-moonflower.json` |
| 353 | Enchanted Mycelium | `ENCHANTED_MYCELIUM` | `minecraft:mycelium` | 2,006 coins | 1,572.6 coins | - | - | - | - | `session-20261225-055051/087-crimson-isle-mycelium.json` |
| 354 | Enchanted Mycelium Cube | `ENCHANTED_MYCELIUM_CUBE` | `minecraft:paper` | 175,375 coins | 148,814 coins | - | - | - | - | `session-20261225-055051/087-crimson-isle-mycelium.json` |
| 355 | Enchanted Nether Quartz | `ENCHANTED_NETHER_QUARTZ` | `minecraft:quartz` | 1,773.7 coins | 911.2 coins | - | - | - | - | `session-20261225-055051/084-crimson-isle-quartz.json` |
| 356 | Enchanted Nether Wart | `ENCHANTED_NETHER_WART` | `minecraft:nether_wart` | 303.0 coins | 228.1 coins | - | - | - | - | `session-20261225-055051/023-farming-nether-warts.json` |
| 357 | Enchanted Netherrack | `ENCHANTED_NETHERRACK` | `minecraft:netherrack` | 827.3 coins | 162.0 coins | - | - | - | - | `session-20261225-055051/083-crimson-isle-netherrack.json` |
| 358 | Enchanted Oak Log | `ENCHANTED_OAK_LOG` | `minecraft:oak_log` | 2,768.5 coins | 2,500.7 coins | - | - | - | - | `session-20261225-055051/093-wood-oak.json` |
| 359 | Enchanted Obsidian | `ENCHANTED_OBSIDIAN` | `minecraft:obsidian` | 3,472.4 coins | 3,158.7 coins | - | - | - | - | `session-20261225-055051/035-mining-obsidian.json` |
| 360 | Enchanted Packed Ice | `ENCHANTED_PACKED_ICE` | `minecraft:packed_ice` | 15,261 coins | 10,590 coins | - | - | - | - | `session-20261225-055051/039-mining-ice.json` |
| 361 | Enchanted Paper | `ENCHANTED_PAPER` | `minecraft:paper` | 4,398.5 coins | 2,446.7 coins | - | - | - | - | `session-20261225-055051/014-farming-sugar-cane.json` |
| 362 | Enchanted Poisonous Potato | `ENCHANTED_POISONOUS_POTATO` | `minecraft:poisonous_potato` | 1,788 coins | 1,296.7 coins | - | - | - | - | `session-20261225-055051/008-farming-potato.json` |
| 363 | Enchanted Poppy | `ENCHANTED_POPPY` | `minecraft:poppy` | 1,789.1 coins | 1,500 coins | - | - | - | - | `session-20261225-055051/107-woods-fishes-flowers.json` |
| 364 | Enchanted Potato | `ENCHANTED_POTATO` | `minecraft:potato` | 284.3 coins | 230.5 coins | - | - | - | - | `session-20261225-055051/008-farming-potato.json` |
| 365 | Enchanted Prismarine Crystals | `ENCHANTED_PRISMARINE_CRYSTALS` | `minecraft:prismarine_crystals` | 587.5 coins | 416.1 coins | - | - | - | - | `session-20261225-055051/109-woods-fishes-prismarine.json` |
| 366 | Enchanted Prismarine Shard | `ENCHANTED_PRISMARINE_SHARD` | `minecraft:prismarine_shard` | 799.7 coins | 445.9 coins | - | - | - | - | `session-20261225-055051/109-woods-fishes-prismarine.json` |
| 367 | Enchanted Pufferfish | `ENCHANTED_PUFFERFISH` | `minecraft:pufferfish` | 10,610 coins | 9,641.4 coins | - | - | - | - | `session-20261225-055051/106-fish-pufferfish.json` |
| 368 | Enchanted Pumpkin | `ENCHANTED_PUMPKIN` | `minecraft:carved_pumpkin` | 519.1 coins | 442.0 coins | - | - | - | - | `session-20261225-055051/009-farming-pumpkin.json` |
| 369 | Enchanted Quartz Block | `ENCHANTED_QUARTZ_BLOCK` | `minecraft:quartz_block` | 168,501 coins | 156,635 coins | - | - | - | - | `session-20261225-055051/084-crimson-isle-quartz.json` |
| 370 | Enchanted Rabbit Foot | `ENCHANTED_RABBIT_FOOT` | `minecraft:rabbit_foot` | 780.4 coins | 687.4 coins | - | - | - | - | `session-20261225-055051/022-farming-rabbit.json` |
| 371 | Enchanted Rabbit Hide | `ENCHANTED_RABBIT_HIDE` | `minecraft:rabbit_hide` | 792.1 coins | 702.3 coins | - | - | - | - | `session-20261225-055051/022-farming-rabbit.json` |
| 372 | Enchanted Raw Beef | `ENCHANTED_RAW_BEEF` | `minecraft:beef` | 707.6 coins | 606.5 coins | - | - | - | - | `session-20261225-055051/018-farming-leather-beef.json` |
| 373 | Enchanted Raw Chicken | `ENCHANTED_RAW_CHICKEN` | `minecraft:chicken` | 746.2 coins | 584.9 coins | - | - | - | - | `session-20261225-055051/020-farming-chicken-feather.json` |
| 374 | Enchanted Raw Cod | `ENCHANTED_RAW_COD` | `minecraft:cod` | 988.9 coins | 860.4 coins | - | - | - | - | `session-20261225-055051/103-fish-cod.json` |
| 375 | Enchanted Raw Mutton | `ENCHANTED_RAW_MUTTON` | `minecraft:mutton` | 1,668.9 coins | 1,380.2 coins | - | - | - | - | `session-20261225-055051/021-farming-mutton-wool.json` |
| 376 | Enchanted Raw Porkchop | `ENCHANTED_RAW_PORKCHOP` | `minecraft:porkchop` | 1,189.4 coins | 803.2 coins | - | - | - | - | `session-20261225-055051/019-farming-pork.json` |
| 377 | Enchanted Raw Rabbit | `ENCHANTED_RAW_RABBIT` | `minecraft:rabbit` | 1,920.8 coins | 1,421.4 coins | - | - | - | - | `session-20261225-055051/022-farming-rabbit.json` |
| 378 | Enchanted Raw Salmon | `ENCHANTED_RAW_SALMON` | `minecraft:salmon` | 2,255.9 coins | 1,775.5 coins | - | - | - | - | `session-20261225-055051/104-fish-salmon.json` |
| 379 | Enchanted Red Mushroom | `ENCHANTED_RED_MUSHROOM` | `minecraft:red_mushroom` | 670.5 coins | 555.3 coins | - | - | - | - | `session-20261225-055051/011-farming-mushrooms.json` |
| 380 | Enchanted Red Mushroom Block | `ENCHANTED_RED_MUSHROOM_BLOCK` | `minecraft:red_mushroom_block` | 90,274 coins | 86,198 coins | - | - | - | - | `session-20261225-055051/011-farming-mushrooms.json` |
| 381 | Enchanted Red Sand | `ENCHANTED_RED_SAND` | `minecraft:red_sand` | 1,910 coins | 1,431.4 coins | - | - | - | - | `session-20261225-055051/085-crimson-isle-red-sand.json` |
| 382 | Enchanted Red Sand Cube | `ENCHANTED_RED_SAND_CUBE` | `minecraft:paper` | 291,092 coins | 268,771 coins | - | - | - | - | `session-20261225-055051/085-crimson-isle-red-sand.json` |
| 383 | Enchanted Redstone Block | `ENCHANTED_REDSTONE_BLOCK` | `minecraft:redstone_block` | 25,660 coins | 24,846 coins | - | - | - | - | `session-20261225-055051/034-mining-redstone.json` |
| 384 | Enchanted Redstone Dust | `ENCHANTED_REDSTONE_DUST` | `minecraft:redstone` | 210.0 coins | 180.1 coins | - | - | - | - | `session-20261225-055051/034-mining-redstone.json` |
| 385 | Enchanted Redstone Lamp | `ENCHANTED_REDSTONE_LAMP` | `minecraft:redstone_lamp` | 144,997 coins | 74,730 coins | - | - | - | - | `session-20261225-055051/082-crimson-isle-glowstone.json` |
| 386 | Enchanted Rotten Flesh | `ENCHANTED_ROTTEN_FLESH` | `minecraft:rotten_flesh` | 693.3 coins | 591.4 coins | - | - | - | - | `session-20261225-055051/051-combat-rotten-flesh.json` |
| 387 | Enchanted Ruby Veilshroom | `ENCHANTED_RUBY_VEILSHROOM` | `minecraft:paper` | 9,931 coins | 7,471.3 coins | - | - | - | - | `session-20261225-055051/127-woods-fishes-torrhus-canyon.json` |
| 388 | Enchanted Sand | `ENCHANTED_SAND` | `minecraft:sand` | 1,994.9 coins | 1,128.1 coins | - | - | - | - | `session-20261225-055051/038-mining-sand.json` |
| 389 | Enchanted Sea Lumies | `ENCHANTED_SEA_LUMIES` | `minecraft:paper` | 32,283 coins | 28,420 coins | - | - | - | - | `session-20261225-055051/126-woods-fishes-moonglade-marsh.json` |
| 390 | Enchanted Seeds | `ENCHANTED_SEEDS` | `minecraft:wheat_seeds` | 183.5 coins | 151.4 coins | 2.4M in 390 offers | 16.2M in 312 orders | 447.4k insta-buys in 7d | 18.9M insta-sells in 7d | `session-20261225-055051/006-farming-wheat-seeds.json` |
| 391 | Enchanted Shark Fin | `ENCHANTED_SHARK_FIN` | `minecraft:paper` | 37,357 coins | 30,000 coins | 28.7k in 57 offers | 5.4k in 7 orders | 14.5k insta-buys in 7d | 41.2k insta-sells in 7d | `session-20261225-055615/034-events-fishing-festival.json` |
| 392 | Enchanted Slime Block | `ENCHANTED_SLIME_BLOCK` | `minecraft:slime_block` | 127,021 coins | 125,506 coins | - | - | - | - | `session-20261225-055051/059-combat-slimes.json` |
| 393 | Enchanted Slimeball | `ENCHANTED_SLIMEBALL` | `minecraft:slime_ball` | 1,090 coins | 912.8 coins | - | - | - | - | `session-20261225-055051/059-combat-slimes.json` |
| 394 | Enchanted Snow Block | `ENCHANTED_SNOW_BLOCK` | `minecraft:snow_block` | 573.8 coins | 565.2 coins | - | - | - | - | `session-20261225-055051/040-mining-snow.json` |
| 395 | Enchanted Spider Eye | `ENCHANTED_SPIDER_EYE` | `minecraft:spider_eye` | 1,080.5 coins | 1,004.1 coins | - | - | - | - | `session-20261225-055051/054-combat-arachnids.json` |
| 396 | Enchanted Sponge | `ENCHANTED_SPONGE` | `minecraft:sponge` | 14,057 coins | 11,427 coins | - | - | - | - | `session-20261225-055051/113-woods-fishes-sponge.json` |
| 397 | Enchanted Spruce Log | `ENCHANTED_SPRUCE_LOG` | `minecraft:spruce_log` | 4,656.2 coins | 4,182.6 coins | - | - | - | - | `session-20261225-055051/094-wood-spruce.json` |
| 398 | Enchanted String | `ENCHANTED_STRING` | `minecraft:string` | 948.9 coins | 900.6 coins | - | - | - | - | `session-20261225-055051/054-combat-arachnids.json` |
| 399 | Enchanted Sugar | `ENCHANTED_SUGAR` | `minecraft:sugar` | 362.1 coins | 216.8 coins | - | - | - | - | `session-20261225-055051/014-farming-sugar-cane.json` |
| 400 | Enchanted Sugar Cane | `ENCHANTED_SUGAR_CANE` | `minecraft:sugar_cane` | 48,623 coins | 46,131 coins | - | - | - | - | `session-20261225-055051/014-farming-sugar-cane.json` |
| 401 | Enchanted Sulphur | `ENCHANTED_SULPHUR` | `minecraft:glowstone_dust` | 8,900 coins | 8,535 coins | - | - | - | - | `session-20261225-055051/086-crimson-isle-sulphur.json` |
| 402 | Enchanted Sulphur Cube | `ENCHANTED_SULPHUR_CUBE` | `minecraft:paper` | 254,072 coins | 250,011 coins | - | - | - | - | `session-20261225-055051/086-crimson-isle-sulphur.json` |
| 403 | Enchanted Sunflower | `ENCHANTED_SUNFLOWER` | `minecraft:sunflower` | 551.1 coins | 311.5 coins | - | - | - | - | `session-20261225-055051/015-farming-sunflower.json` |
| 404 | Enchanted Tender Wood | `ENCHANTED_TENDER_WOOD` | `minecraft:paper` | 33,266 coins | 30,200 coins | - | - | - | - | `session-20261225-055051/126-woods-fishes-moonglade-marsh.json` |
| 405 | Enchanted Titanium | `ENCHANTED_TITANIUM` | `minecraft:paper` | 19,295 coins | 17,970 coins | - | - | - | - | `session-20261225-055051/044-mining-dwarven-mines.json` |
| 406 | Enchanted Tropical Fish | `ENCHANTED_TROPICAL_FISH` | `minecraft:tropical_fish` | 18,994 coins | 16,515 coins | - | - | - | - | `session-20261225-055051/105-fish-tropical-fish.json` |
| 407 | Enchanted Tungsten | `ENCHANTED_TUNGSTEN` | `minecraft:paper` | 14,782 coins | 12,912 coins | - | - | - | - | `session-20261225-055051/048-mining-glacite-tunnels.json` |
| 408 | Enchanted Turbo Gourd | `ENCHANTED_TURBO_GOURD` | `minecraft:player_head` | 4,719,182 coins | 2,192,763 coins | - | - | - | - | `session-20261225-055051/133-modifiers-item-upgrades.json` |
| 409 | Enchanted Umber | `ENCHANTED_UMBER` | `minecraft:paper` | 16,332 coins | 14,501 coins | - | - | - | - | `session-20261225-055051/048-mining-glacite-tunnels.json` |
| 410 | Enchanted Vinesap | `ENCHANTED_VINESAP` | `minecraft:paper` | 178,671 coins | 156,398 coins | - | - | - | - | `session-20261225-055051/126-woods-fishes-moonglade-marsh.json` |
| 411 | Enchanted Wet Sponge | `ENCHANTED_WET_SPONGE` | `minecraft:wet_sponge` | 516,314 coins | 502,240 coins | - | - | - | - | `session-20261225-055051/113-woods-fishes-sponge.json` |
| 412 | Enchanted Wheat | `ENCHANTED_WHEAT` | `minecraft:wheat` | 681.4 coins | 435.1 coins | 95.3k in 69 offers | 6.9M in 157 orders | 7.9M insta-buys in 7d | 23.5M insta-sells in 7d | `session-20261225-055051/006-farming-wheat-seeds.json` |
| 413 | Enchanted Wild Rose | `ENCHANTED_WILD_ROSE` | `minecraft:rose_bush` | 357.6 coins | 300.7 coins | - | - | - | - | `session-20261225-055051/017-farming-wild-rose.json` |
| 414 | Enchanted Wool | `ENCHANTED_WOOL` | `minecraft:white_wool` | 302.8 coins | 285.1 coins | - | - | - | - | `session-20261225-055051/021-farming-mutton-wool.json` |
| 415 | End Stone | `END_STONE` | `minecraft:end_stone` | 8.0 coins | 0.2 coins | - | - | - | - | `session-20261225-055051/036-mining-end-stone.json` |
| 416 | End Stone Geode | `END_STONE_GEODE` | `minecraft:paper` | 481.1 coins | N/A | 1.5k in 143 offers | No Orders! | 594 insta-buys in 7d | - | `session-20261225-055615/003-2-4-oddities-reforge-stones.json` |
| 417 | End Stone Protector Shard | `END_STONE_PROTECTOR_SHARD` | `minecraft:player_head` | 227,800 coins | 165,780 coins | - | - | - | - | `session-20261225-055051/156-11-12-oddities-shards.json` |
| 418 | End Stone Shulker | `END_STONE_SHULKER` | `minecraft:paper` | 10,496 coins | 2.0 coins | 3.7k in 222 offers | 1.7k in 9 orders | 5.1k insta-buys in 7d | 5k insta-sells in 7d | `session-20261225-055615/007-oddities-power-stones.json` |
| 419 | Ender Monocle | `ENDER_MONOCLE` | `minecraft:paper` | 122,216 coins | 24,197 coins | 692 in 121 offers | 26.2k in 327 orders | 15.1k insta-buys in 7d | 12.5k insta-sells in 7d | `session-20261225-055615/007-oddities-power-stones.json` |
| 420 | Ender Pearl | `ENDER_PEARL` | `minecraft:ender_pearl` | 46.2 coins | 14.2 coins | - | - | - | - | `session-20261225-055051/056-combat-ender-pearl.json` |
| 421 | Enderman Cortex Rewriter | `ENDERMAN_CORTEX_REWRITER` | `minecraft:player_head` | 599,990 coins | 349,001 coins | 4k in 471 offers | 7.3k in 269 orders | 2.3k insta-buys in 7d | 1.5k insta-sells in 7d | `session-20261225-055615/011-1-2-oddities-pet-upgrades.json` |
| 422 | Ent Shard | `ENT_SHARD` | `minecraft:player_head` | 6,999.9 coins | 3,306.4 coins | - | - | - | - | `session-20261225-055051/148-3-12-oddities-shards.json` |
| 423 | Entropy Suppressor | `ENTROPY_SUPPRESSOR` | `minecraft:paper` | 17,174,440 coins | 10,000,002 coins | 1.8k in 259 offers | 15 in 8 orders | 139 insta-buys in 7d | 6 insta-sells in 7d | `session-20261225-055615/004-3-4-oddities-reforge-stones.json` |
| 424 | Epic Bait | `EPIC_BAIT` | `minecraft:paper` | 206.6 coins | 14.7 coins | - | - | - | - | `session-20261225-055051/118-2-2-woods-fishes-baits.json` |
| 425 | eroC enotS egrofeR | `EROC_ENOTS_EGROFER` | `minecraft:paper` | 34,149 coins | 23,562 coins | - | - | - | - | `session-20261225-055051/128-woods-fishes-lotus-atoll.json` |
| 426 | Etherdrake Shard | `ETHERDRAKE_SHARD` | `minecraft:player_head` | 1,575,000 coins | 849,582 coins | - | - | - | - | `session-20261225-055051/157-12-12-oddities-shards.json` |
| 427 | Exalted Lushlilac Bonbon | `EXALTED_LUSHLILAC_BONBON` | `minecraft:paper` | 210,099 coins | 142,218 coins | - | - | - | - | `session-20261225-055051/126-woods-fishes-moonglade-marsh.json` |
| 428 | Execute 6 | `EXECUTE_6` | `minecraft:enchanted_book` | 30,105,544 coins | 26,538,648 coins | - | - | - | - | `session-20261225-055051/140-1-4-enchantments-normal-enc.json` |
| 429 | Exp Share Core | `EXP_SHARE_CORE` | `minecraft:yellow_dye` | 1,996,975 coins | 1,689,198 coins | 458 in 52 offers | 46.6k in 12 orders | 205 insta-buys in 7d | 377 insta-sells in 7d | `session-20261225-055615/011-1-2-oddities-pet-upgrades.json` |
| 430 | Experience Bottle | `EXPERIENCE_BOTTLE` | `minecraft:experience_bottle` | 70.2 coins | 10.1 coins | - | - | - | - | `session-20261225-055051/145-oddities-exp-bottles.json` |
| 431 | Expertise 1 | `EXPERTISE_1` | `minecraft:enchanted_book` | 5,500,000 coins | 4,286,221 coins | - | - | - | - | `session-20261225-055051/140-1-4-enchantments-normal-enc.json` |
| 432 | Expired Pumpkin | `EXPIRED_PUMPKIN` | `minecraft:paper` | 4,635.7 coins | 1,201 coins | 963k in 404 offers | 42.7k in 3 orders | 114.1k insta-buys in 7d | 16.4k insta-sells in 7d | `session-20261225-055615/026-events-spooky.json` |
| 433 | Exportable Carrots | `EXPORTABLE_CARROTS` | `minecraft:player_head` | 11,886 coins | 10,878 coins | 977.6k in 833 offers | 1M in 364 orders | 630k insta-buys in 7d | 907.5k insta-sells in 7d | `session-20261225-055615/040-oddities-cross-dimensional.json` |
| 434 | Extremely Mild Adhesive | `EXTREMELY_MILD_ADHESIVE` | `minecraft:paper` | 2,113,714 coins | 1,012,372 coins | 765 in 174 offers | 78 in 12 orders | 177 insta-buys in 7d | 20 insta-sells in 7d | `session-20261225-055615/003-2-4-oddities-reforge-stones.json` |
| 435 | Extremely Real Shuriken | `EXTREMELY_REAL_SHURIKEN` | `minecraft:paper` | 77,110 coins | 70,248 coins | 33.1k in 53 offers | 270k in 719 orders | 775.6k insta-buys in 7d | 278.4k insta-sells in 7d | `session-20261225-055615/040-oddities-cross-dimensional.json` |
| 436 | Falcon Shard | `FALCON_SHARD` | `minecraft:player_head` | 167,860 coins | 92,099 coins | - | - | - | - | `session-20261225-055051/152-7-12-oddities-shards.json` |
| 437 | Family-Sized Pot of Honeycomb | `FAMILY_SIZED_POT_OF_HONEYCOMB` | `minecraft:paper` | 28,078 coins | 17,099 coins | - | - | - | - | `session-20261225-055051/127-woods-fishes-torrhus-canyon.json` |
| 438 | Fang-tastic Chocolate Chip | `FANG_TASTIC_CHOCOLATE_CHIP` | `minecraft:paper` | 3,306,498 coins | 350,000 coins | 180 in 39 offers | 4.2k in 139 orders | 1.5k insta-buys in 7d | 621 insta-sells in 7d | `session-20261225-055615/007-oddities-power-stones.json` |
| 439 | Farming for Dummies | `FARMING_FOR_DUMMIES` | `minecraft:book` | 193,911 coins | 83,387 coins | - | - | - | - | `session-20261225-055051/137-modifiers-book-modifiers.json` |
| 440 | Feast Flask | `FEAST_FLASK` | `minecraft:player_head` | 309,832 coins | 263,749 coins | 20.8k in 183 offers | 291.6k in 790 orders | 8.8k insta-buys in 7d | 5.9k insta-sells in 7d | `session-20261225-055615/038-events-feast.json` |
| 441 | Feastfungus | `FEASTFUNGUS` | `minecraft:paper` | 56,643 coins | 47,986 coins | 35.8k in 92 offers | 6.1k in 19 orders | 12.3k insta-buys in 7d | 23.1k insta-sells in 7d | `session-20261225-055615/038-events-feast.json` |
| 442 | Feather | `FEATHER` | `minecraft:feather` | 8.9 coins | 0.2 coins | - | - | - | - | `session-20261225-055051/020-farming-chicken-feather.json` |
| 443 | Fel Pearl | `FEL_PEARL` | `minecraft:paper` | 10,204 coins | 9,606.4 coins | - | - | - | - | `session-20261225-055051/078-catacombs-mob-drops.json` |
| 444 | Fenlord Shard | `FENLORD_SHARD` | `minecraft:player_head` | 145,561 coins | 107,882 coins | - | - | - | - | `session-20261225-055051/154-9-12-oddities-shards.json` |
| 445 | Field Mouse Shard | `FIELD_MOUSE_SHARD` | `minecraft:player_head` | 4,978.5 coins | 657.3 coins | - | - | - | - | `session-20261225-055051/148-3-12-oddities-shards.json` |
| 446 | Fifth Master Star | `FIFTH_MASTER_STAR` | `minecraft:player_head` | 104,999,986 coins | 100,713,140 coins | - | - | - | - | `session-20261225-055051/136-modifiers-master-stars.json` |
| 447 | Fig Log | `FIG_LOG` | `minecraft:player_head` | 15.8 coins | 11.4 coins | - | - | - | - | `session-20261225-055051/099-wood-fig.json` |
| 448 | Figstone | `FIGSTONE` | `minecraft:paper` | 467,168 coins | 440,195 coins | - | - | - | - | `session-20261225-055051/099-wood-fig.json` |
| 449 | Fire Aspect 3 | `FIRE_ASPECT_3` | `minecraft:enchanted_book` | 953,311 coins | 586,646 coins | - | - | - | - | `session-20261225-055051/141-2-4-enchantments-normal-enc.json` |
| 450 | Fire Eel Shard | `FIRE_EEL_SHARD` | `minecraft:player_head` | 47,744 coins | 35,002 coins | - | - | - | - | `session-20261225-055051/154-9-12-oddities-shards.json` |
| 451 | Firefly Shard | `FIREFLY_SHARD` | `minecraft:player_head` | 95,951 coins | 79,582 coins | - | - | - | - | `session-20261225-055051/155-10-12-oddities-shards.json` |
| 452 | Firefox Shard | `FIREFOX_SHARD` | `minecraft:player_head` | 15,026 coins | 6,898.4 coins | - | - | - | - | `session-20261225-055051/147-2-12-oddities-shards.json` |
| 453 | First Master Star | `FIRST_MASTER_STAR` | `minecraft:player_head` | 14,783,598 coins | 13,615,279 coins | - | - | - | - | `session-20261225-055051/136-modifiers-master-stars.json` |
| 454 | First Strike 5 | `FIRST_STRIKE_5` | `minecraft:enchanted_book` | 108,373,678 coins | 96,592,748 coins | - | - | - | - | `session-20261225-055051/141-2-4-enchantments-normal-enc.json` |
| 455 | Fish Bait | `FISH_BAIT` | `minecraft:paper` | 64.0 coins | 7.0 coins | - | - | - | - | `session-20261225-055051/117-1-2-woods-fishes-baits.json` |
| 456 | Flames | `FLAMES` | `minecraft:blaze_powder` | 167,019 coins | 132,964 coins | - | - | - | - | `session-20261225-055051/071-crimson-isle-mob-drops.json` |
| 457 | Flaming Heart | `FLAMING_HEART` | `minecraft:paper` | 535.4 coins | 119.8 coins | - | - | - | - | `session-20261225-055051/121-woods-fishes-lava-fishing.json` |
| 458 | Flaming Spider Shard | `FLAMING_SPIDER_SHARD` | `minecraft:player_head` | 18,510 coins | 14,326 coins | - | - | - | - | `session-20261225-055051/149-4-12-oddities-shards.json` |
| 459 | Flare Shard | `FLARE_SHARD` | `minecraft:player_head` | 38,814 coins | 26,205 coins | - | - | - | - | `session-20261225-055051/154-9-12-oddities-shards.json` |
| 460 | Flash Shard | `FLASH_SHARD` | `minecraft:player_head` | 28,998 coins | 1,451.3 coins | - | - | - | - | `session-20261225-055051/146-1-12-oddities-shards.json` |
| 461 | Flexbone | `FLEXBONE` | `minecraft:paper` | 98,099 coins | 51,654 coins | - | - | - | - | `session-20261225-055051/126-woods-fishes-moonglade-marsh.json` |
| 462 | Flint | `FLINT` | `minecraft:flint` | 41.0 coins | 13.2 coins | - | - | - | - | `session-20261225-055051/037-mining-flint-gravel.json` |
| 463 | Flipflopper Shard | `FLIPFLOPPER_SHARD` | `minecraft:player_head` | 80,911 coins | 66,724 coins | - | - | - | - | `session-20261225-055051/149-4-12-oddities-shards.json` |
| 464 | Flitter Shard | `FLITTER_SHARD` | `minecraft:player_head` | 22,126 coins | 5,676.8 coins | - | - | - | - | `session-20261225-055051/147-2-12-oddities-shards.json` |
| 465 | Flora Shard | `FLORA_SHARD` | `minecraft:sunflower` | 549,988 coins | 361,529 coins | - | - | - | - | `session-20261225-055051/157-12-12-oddities-shards.json` |
| 466 | Floral Gelatin | `FLORAL_GELATIN` | `minecraft:paper` | 171,549 coins | 130,006 coins | 1.8k in 23 offers | 123.4k in 258 orders | 22.3k insta-buys in 7d | 16.5k insta-sells in 7d | `session-20261225-055615/038-events-feast.json` |
| 467 | Flowering Bouquet | `FLOWERING_BOUQUET` | `minecraft:paper` | 6,624.5 coins | 5,322.2 coins | 316 in 205 offers | 61.5k in 318 orders | 2.2k insta-buys in 7d | 6.2k insta-sells in 7d | `session-20261225-055615/003-2-4-oddities-reforge-stones.json` |
| 468 | Fluffling Shard | `FLUFFLING_SHARD` | `minecraft:player_head` | 51,328 coins | 31,762 coins | - | - | - | - | `session-20261225-055051/153-8-12-oddities-shards.json` |
| 469 | Fly Shard | `FLY_SHARD` | `minecraft:player_head` | 57,444 coins | 41,121 coins | - | - | - | - | `session-20261225-055051/146-1-12-oddities-shards.json` |
| 470 | Fly Swatter | `FLY_SWATTER` | `minecraft:paper` | 595,903 coins | 450,017 coins | - | - | - | - | `session-20261225-055051/067-slayers-tarantula-broodfather.json` |
| 471 | Flycatcher | `FLYCATCHER` | `minecraft:cobweb` | 24,399,221 coins | 21,015,621 coins | 219 in 43 offers | 4.6k in 637 orders | 1.7k insta-buys in 7d | 784 insta-sells in 7d | `session-20261225-055615/019-minion-upgrades-upgrade-slot.json` |
| 472 | Folf Shard | `FOLF_SHARD` | `minecraft:player_head` | 144,992 coins | 100,645 coins | - | - | - | - | `session-20261225-055051/151-6-12-oddities-shards.json` |
| 473 | Footprint Fossil | `FOOTPRINT_FOSSIL` | `minecraft:paper` | 329,998 coins | 103,502 coins | - | - | - | - | `session-20261225-055051/050-mining-fossils.json` |
| 474 | Forest Essence | `FOREST_ESSENCE` | `minecraft:player_head` | 185.3 coins | 167.6 coins | 62.2M in 605 offers | 743.2k in 16 orders | 73.1M insta-buys in 7d | 72.7M insta-sells in 7d | `session-20261225-055615/023-oddities-essence.json` |
| 475 | Fortune 4 | `FORTUNE_4` | `minecraft:enchanted_book` | 10,870 coins | 0.3 coins | - | - | - | - | `session-20261225-055051/141-2-4-enchantments-normal-enc.json` |
| 476 | Fossil Essence | `FOSSIL_ESSENCE` | `minecraft:player_head` | 1,579.7 coins | 1,426.6 coins | 29.1M in 609 offers | 453.3k in 12 orders | 28.3M insta-buys in 7d | 17.4M insta-sells in 7d | `session-20261225-055615/023-oddities-essence.json` |
| 477 | Foul Flesh | `FOUL_FLESH` | `minecraft:charcoal` | 11,302 coins | 9,955.7 coins | 17.3k in 65 offers | 471.9k in 100 orders | 251.1k insta-buys in 7d | 285.2k insta-sells in 7d | `session-20261225-055615/017-minion-upgrades-fuel.json` |
| 478 | Fourth Master Star | `FOURTH_MASTER_STAR` | `minecraft:player_head` | 51,699,983 coins | 49,263,250 coins | - | - | - | - | `session-20261225-055051/136-modifiers-master-stars.json` |
| 479 | Foxtrot Shard | `FOXTROT_SHARD` | `minecraft:player_head` | 4,827.2 coins | 2,033.8 coins | - | - | - | - | `session-20261225-055051/147-2-12-oddities-shards.json` |
| 480 | Free Will | `FREE_WILL` | `minecraft:paper` | 4,739,193 coins | 4,092,058 coins | 339 in 68 offers | 14.7k in 968 orders | 6.2k insta-buys in 7d | 2k insta-sells in 7d | `session-20261225-055615/019-minion-upgrades-upgrade-slot.json` |
| 481 | Freshly-Minted Coins | `FRESHLY_MINTED_COINS` | `minecraft:player_head` | 4,870,044 coins | 4,155,000 coins | 1.9k in 18 offers | 28 in 2 orders | 2.3k insta-buys in 7d | 412 insta-sells in 7d | `session-20261225-055615/036-events-diaz.json` |
| 482 | Fried Feather | `FRIED_FEATHER` | `minecraft:paper` | 92,625 coins | 80,682 coins | - | - | - | - | `session-20261225-055051/119-woods-fishes-mob-drops.json` |
| 483 | Frigid Husk | `FRIGID_HUSK` | `minecraft:paper` | 13,859,981 coins | 6,929,992 coins | 1.5k in 314 offers | 1 in 1 order | 497 insta-buys in 7d | 23 insta-sells in 7d | `session-20261225-055615/004-3-4-oddities-reforge-stones.json` |
| 484 | Frog's Spirit | `FROGS_SPIRIT` | `minecraft:paper` | 1,460,000 coins | 900,001 coins | - | - | - | - | `session-20261225-055051/135-modifiers-ability-scrolls.json` |
| 485 | Frogcoin | `FROGCOIN` | `minecraft:paper` | 6,542 coins | 1,598 coins | - | - | - | - | `session-20261225-055051/128-woods-fishes-lotus-atoll.json` |
| 486 | Frogspawn Bucket | `FROGSPAWN_BUCKET` | `minecraft:paper` | 24,289,999 coins | 17,000,007 coins | 68 in 28 offers | 45 in 15 orders | 135 insta-buys in 7d | 68 insta-sells in 7d | `session-20261225-055615/012-2-2-oddities-pet-upgrades.json` |
| 487 | Frozen Bait | `FROZEN_BAIT` | `minecraft:paper` | 6,742.5 coins | 1,811.4 coins | - | - | - | - | `session-20261225-055051/117-1-2-woods-fishes-baits.json` |
| 488 | Frozen Bauble | `FROZEN_BAUBLE` | `minecraft:paper` | 6,353,458 coins | 5,169,261 coins | 9.3k in 787 offers | 91 in 23 orders | 895 insta-buys in 7d | 10 insta-sells in 7d | `session-20261225-055615/004-3-4-oddities-reforge-stones.json` |
| 489 | Frozen Scute | `FROZEN_SCUTE` | `minecraft:player_head` | 6,000,000 coins | 4,920,000 coins | 150 in 53 offers | 4.3k in 251 orders | 276 insta-buys in 7d | 449 insta-sells in 7d | `session-20261225-055615/011-1-2-oddities-pet-upgrades.json` |
| 490 | FTX 3070 | `FTX_3070` | `minecraft:paper` | 37,941 coins | 37,787 coins | - | - | - | - | `session-20261225-055051/046-mining-crystal-hollows.json` |
| 491 | Fuel Canister | `FUEL_CANISTER` | `minecraft:paper` | 452,242 coins | 345,378 coins | - | - | - | - | `session-20261225-055051/045-mining-forge.json` |
| 492 | Fuel Gabagool | `FUEL_GABAGOOL` | `minecraft:player_head` | 39,994 coins | 16,514 coins | 10.8k in 15 offers | 470.5k in 169 orders | 177.8k insta-buys in 7d | 134k insta-sells in 7d | `session-20261225-055615/021-minion-upgrades-inferno-minion.json` |
| 493 | Full Chum Bucket | `FULL_CHUM_BUCKET` | `minecraft:player_head` | 29,359 coins | 14,903 coins | - | - | - | - | `session-20261225-055051/123-woods-fishes-chum-fishing.json` |
| 494 | Full-Jaw Fanging Kit | `FULL_JAW_FANGING_KIT` | `minecraft:paper` | 2,230,862 coins | 1,000,002 coins | 674 in 70 offers | 66 in 8 orders | 158 insta-buys in 7d | 21 insta-sells in 7d | `session-20261225-055615/003-2-4-oddities-reforge-stones.json` |
| 495 | Fuming Potato Book | `FUMING_POTATO_BOOK` | `minecraft:book` | 1,397,441 coins | 1,323,904 coins | - | - | - | - | `session-20261225-055051/137-modifiers-book-modifiers.json` |
| 496 | Fun-Sized Pot of Honeycomb | `FUN_SIZED_POT_OF_HONEYCOMB` | `minecraft:paper` | 45,971 coins | 7,502.3 coins | - | - | - | - | `session-20261225-055051/127-woods-fishes-torrhus-canyon.json` |
| 497 | Fungloom Shard | `FUNGLOOM_SHARD` | `minecraft:player_head` | 169,999 coins | 126,003 coins | - | - | - | - | `session-20261225-055051/152-7-12-oddities-shards.json` |
| 498 | Furball | `FURBALL` | `minecraft:paper` | 3.9 coins | 2.6 coins | 4 in 1 offer | 3.1k in 25 orders | 10.7k insta-buys in 7d | 8.7k insta-sells in 7d | `session-20261225-055615/007-oddities-power-stones.json` |
| 499 | Gabagool Distillate | `GABAGOOL_DISTILLATE` | `minecraft:paper` | 4,616.6 coins | 3,499.6 coins | - | - | - | - | `session-20261225-055051/070-slayers-inferno-demonlord.json` |
| 500 | Galaxy Fish Shard | `GALAXY_FISH_SHARD` | `minecraft:player_head` | 1,699,999 coins | 1,493,065 coins | - | - | - | - | `session-20261225-055051/157-12-12-oddities-shards.json` |
| 501 | Gazer Shard | `GAZER_SHARD` | `minecraft:player_head` | 23,191 coins | 6,966.1 coins | - | - | - | - | `session-20261225-055051/149-4-12-oddities-shards.json` |
| 502 | Gazing Pearl | `GAZING_PEARL` | `minecraft:paper` | 2,498.1 coins | 127.3 coins | - | - | - | - | `session-20261225-055051/071-crimson-isle-mob-drops.json` |
| 503 | Gecko Shard | `GECKO_SHARD` | `minecraft:player_head` | 797,531 coins | 754,135 coins | - | - | - | - | `session-20261225-055051/152-7-12-oddities-shards.json` |
| 504 | Gemstone Mixture | `GEMSTONE_MIXTURE` | `minecraft:paper` | 2,012,434 coins | 1,972,633 coins | - | - | - | - | `session-20261225-055051/045-mining-forge.json` |
| 505 | Gemzie Shard | `GEMZIE_SHARD` | `minecraft:player_head` | 15,841 coins | 12,557 coins | - | - | - | - | `session-20261225-055051/155-10-12-oddities-shards.json` |
| 506 | Geometric Oddity | `GEOMETRIC_ODDITY` | `minecraft:paper` | N/A | 220,001 coins | No Offers! | 7 in 5 orders | - | 10 insta-sells in 7d | `session-20261225-055615/003-2-4-oddities-reforge-stones.json` |
| 507 | Ghast Tear | `GHAST_TEAR` | `minecraft:ghast_tear` | 460.5 coins | 100.0 coins | - | - | - | - | `session-20261225-055051/058-combat-ghast-tear.json` |
| 508 | Ghost Crab Shard | `GHOST_CRAB_SHARD` | `minecraft:player_head` | 433,082 coins | 253,837 coins | - | - | - | - | `session-20261225-055051/157-12-12-oddities-shards.json` |
| 509 | Ghost Shard | `GHOST_SHARD` | `minecraft:player_head` | 9,095.7 coins | 8,293.6 coins | - | - | - | - | `session-20261225-055051/155-10-12-oddities-shards.json` |
| 510 | Giant Isopod Shard | `GIANT_ISOPOD_SHARD` | `minecraft:player_head` | 164,341 coins | 68,453 coins | - | - | - | - | `session-20261225-055051/155-10-12-oddities-shards.json` |
| 511 | Giant Tooth | `GIANT_TOOTH` | `minecraft:paper` | 66,219 coins | 7,502 coins | 2.5k in 303 offers | 7.8k in 69 orders | 1.9k insta-buys in 7d | 2k insta-sells in 7d | `session-20261225-055615/004-3-4-oddities-reforge-stones.json` |
| 512 | Giant Water Bug Shard | `GIANT_WATER_BUG_SHARD` | `minecraft:player_head` | 211,761 coins | 111,121 coins | - | - | - | - | `session-20261225-055051/153-8-12-oddities-shards.json` |
| 513 | Gill Membrane | `GILL_MEMBRANE` | `minecraft:paper` | 396.4 coins | 31.1 coins | - | - | - | - | `session-20261225-055051/126-woods-fishes-moonglade-marsh.json` |
| 514 | Gimmiegold Shard | `GIMMIEGOLD_SHARD` | `minecraft:player_head` | 17,837 coins | 14,133 coins | - | - | - | - | `session-20261225-055051/153-8-12-oddities-shards.json` |
| 515 | Glacial Fragment | `GLACIAL_FRAGMENT` | `minecraft:paper` | 95,628 coins | 80,587 coins | - | - | - | - | `session-20261225-055051/039-mining-ice.json` |
| 516 | Glacite | `GLACITE` | `minecraft:packed_ice` | 12.2 coins | 8.7 coins | - | - | - | - | `session-20261225-055051/048-mining-glacite-tunnels.json` |
| 517 | Glacite Amalgamation | `GLACITE_AMALGAMATION` | `minecraft:paper` | 1,921,503 coins | 1,867,064 coins | - | - | - | - | `session-20261225-055051/048-mining-glacite-tunnels.json` |
| 518 | Glacite Chunk | `GLACITE_CHUNK` | `minecraft:paper` | 89,191 coins | 23,080 coins | 1.6k in 396 offers | 33.8k in 256 orders | 4.8k insta-buys in 7d | 8.7k insta-sells in 7d | `session-20261225-055615/007-oddities-power-stones.json` |
| 519 | Glacite Jewel | `GLACITE_JEWEL` | `minecraft:paper` | 82,500 coins | 79,063 coins | - | - | - | - | `session-20261225-055051/045-mining-forge.json` |
| 520 | Glacite Walker Shard | `GLACITE_WALKER_SHARD` | `minecraft:packed_ice` | 8,990.8 coins | 6,500.1 coins | - | - | - | - | `session-20261225-055051/151-6-12-oddities-shards.json` |
| 521 | Gleaming Crystal | `GLEAMING_CRYSTAL` | `minecraft:paper` | 49,999,971 coins | 40,000,001 coins | 1.5k in 548 offers | 8 in 8 orders | 541 insta-buys in 7d | 34 insta-sells in 7d | `session-20261225-055615/004-3-4-oddities-reforge-stones.json` |
| 522 | Glistening Scale | `GLISTENING_SCALE` | `minecraft:paper` | 457,439 coins | 427,009 coins | - | - | - | - | `session-20261225-055051/119-woods-fishes-mob-drops.json` |
| 523 | Glossy Gemstone | `GLOSSY_GEMSTONE` | `minecraft:paper` | 1,303,903 coins | 1,278,979 coins | 47.9k in 197 offers | 6.8k in 43 orders | 218.2k insta-buys in 7d | 416.6k insta-sells in 7d | `session-20261225-055615/029-events-minerals.json` |
| 524 | Glowing Mushroom | `GLOWING_MUSHROOM` | `minecraft:paper` | 2,748.8 coins | 873.1 coins | - | - | - | - | `session-20261225-055051/123-woods-fishes-chum-fishing.json` |
| 525 | Glowstone Distillate | `GLOWSTONE_DISTILLATE` | `minecraft:paper` | 101,857 coins | 4,000 coins | - | - | - | - | `session-20261225-055051/070-slayers-inferno-demonlord.json` |
| 526 | Glowstone Dust | `GLOWSTONE_DUST` | `minecraft:glowstone_dust` | 97.7 coins | 5.1 coins | - | - | - | - | `session-20261225-055051/082-crimson-isle-glowstone.json` |
| 527 | Glowy Chum Bait | `GLOWY_CHUM_BAIT` | `minecraft:paper` | 750.0 coins | 3.4 coins | - | - | - | - | `session-20261225-055051/117-1-2-woods-fishes-baits.json` |
| 528 | Goblin Egg | `GOBLIN_EGG` | `minecraft:paper` | 1,157.4 coins | 629.3 coins | - | - | - | - | `session-20261225-055051/043-mining-goblin-eggs.json` |
| 529 | Gold Essence | `GOLD_ESSENCE` | `minecraft:player_head` | 559.9 coins | 348.0 coins | 7.4M in 286 offers | 629.3k in 18 orders | 14.3M insta-buys in 7d | 15.6M insta-sells in 7d | `session-20261225-055615/023-oddities-essence.json` |
| 530 | Gold Ingot | `GOLD_INGOT` | `minecraft:gold_ingot` | 2.9 coins | 1.7 coins | - | - | - | - | `session-20261225-055051/030-mining-gold.json` |
| 531 | Gold Lotus | `GOLD_LOTUS` | `minecraft:paper` | 791,376 coins | 651,129 coins | - | - | - | - | `session-20261225-055051/128-woods-fishes-lotus-atoll.json` |
| 532 | Gold Magmafish | `GOLD_MAGMAFISH` | `minecraft:paper` | 395,588 coins | 357,810 coins | - | - | - | - | `session-20261225-055051/120-woods-fishes-magmafish.json` |
| 533 | Golden Bait | `GOLDEN_BAIT` | `minecraft:paper` | 22,996 coins | 100.0 coins | - | - | - | - | `session-20261225-055051/117-1-2-woods-fishes-baits.json` |
| 534 | Golden Ball | `GOLDEN_BALL` | `minecraft:paper` | 1,499,954 coins | 721,634 coins | 4.3k in 249 offers | 13 in 11 orders | 870 insta-buys in 7d | 47 insta-sells in 7d | `session-20261225-055615/005-4-4-oddities-reforge-stones.json` |
| 535 | Golden Fragment | `GOLDEN_FRAGMENT` | `minecraft:player_head` | 16,594,136 coins | 12,700,003 coins | 5.7k in 56 offers | 194 in 21 orders | 3k insta-buys in 7d | 568 insta-sells in 7d | `session-20261225-055615/044-oddities-upgrade-fragments.json` |
| 536 | Golden Ghoul Shard | `GOLDEN_GHOUL_SHARD` | `minecraft:player_head` | 14,907 coins | 12,854 coins | - | - | - | - | `session-20261225-055051/146-1-12-oddities-shards.json` |
| 537 | Golden Hopper | `GOLDEN_HOPPER` | `minecraft:paper` | 29,996 coins | 1,345.9 coins | 5.2k in 311 offers | 2.6k in 19 orders | 3.8k insta-buys in 7d | 2.5k insta-sells in 7d | `session-20261225-055615/018-minion-upgrades-automated-shi.json` |
| 538 | Golden Jerry Box | `GOLDEN_JERRY_BOX` | `minecraft:player_head` | 1,073,113 coins | 550,198 coins | 980 in 92 offers | 4.7k in 69 orders | 2.1k insta-buys in 7d | 200 insta-sells in 7d | `session-20261225-055615/035-events-jerry-boxes.json` |
| 539 | Golden Plate | `GOLDEN_PLATE` | `minecraft:paper` | 2,433,005 coins | 2,357,046 coins | - | - | - | - | `session-20261225-055051/045-mining-forge.json` |
| 540 | Golden Powder | `GOLDEN_POWDER` | `minecraft:glowstone_dust` | 27,528 coins | 13,224 coins | - | - | - | - | `session-20261225-055051/066-slayers-revenant-horror.json` |
| 541 | Golden Tooth | `GOLDEN_TOOTH` | `minecraft:gold_nugget` | 212,651 coins | 202,130 coins | - | - | - | - | `session-20261225-055051/068-slayers-sven-packmaster.json` |
| 542 | Goldfin Shard | `GOLDFIN_SHARD` | `minecraft:player_head` | 71,831 coins | 44,719 coins | - | - | - | - | `session-20261225-055051/148-3-12-oddities-shards.json` |
| 543 | Goldolot Shard | `GOLDOLOT_SHARD` | `minecraft:player_head` | 260,939 coins | 150,315 coins | - | - | - | - | `session-20261225-055051/153-8-12-oddities-shards.json` |
| 544 | Grand Experience Bottle | `GRAND_EXPERIENCE_BOTTLE` | `minecraft:experience_bottle` | 4,899.3 coins | 4,606.3 coins | - | - | - | - | `session-20261225-055051/145-oddities-exp-bottles.json` |
| 545 | Gravel | `GRAVEL` | `minecraft:gravel` | 2.0 coins | N/A | - | - | - | - | `session-20261225-055051/037-mining-flint-gravel.json` |
| 546 | Gravity 6 | `GRAVITY_6` | `minecraft:enchanted_book` | 5,922,170 coins | 4,513,646 coins | - | - | - | - | `session-20261225-055051/141-2-4-enchantments-normal-enc.json` |
| 547 | Great White Shark Tooth | `GREAT_WHITE_SHARK_TOOTH` | `minecraft:paper` | 5,289,998 coins | 4,777,091 coins | 11.6k in 1.1k offers | 5.1k in 167 orders | 3.9k insta-buys in 7d | 2.9k insta-sells in 7d | `session-20261225-055615/034-events-fishing-festival.json` |
| 548 | Great White Tooth Meal | `GREAT_WHITE_TOOTH_MEAL` | `minecraft:bone_meal` | 22,999,997 coins | 19,100,043 coins | 57 in 11 offers | 169 in 49 orders | 227 insta-buys in 7d | 9 insta-sells in 7d | `session-20261225-055615/034-events-fishing-festival.json` |
| 549 | Green Candy | `GREEN_CANDY` | `minecraft:paper` | 573.8 coins | 552.9 coins | 585.9k in 580 offers | 3M in 55 orders | 3M insta-buys in 7d | 17.3M insta-sells in 7d | `session-20261225-055615/026-events-spooky.json` |
| 550 | Green Gift | `GREEN_GIFT` | `minecraft:player_head` | 6,174.1 coins | 5,669 coins | 51.4k in 68 offers | 13.9M in 461 orders | 1.4M insta-buys in 7d | 4.6M insta-sells in 7d | `session-20261225-055615/028-events-winter.json` |
| 551 | Green Goblin Egg | `GREEN_GOBLIN_EGG` | `minecraft:paper` | 1,115.8 coins | 900.0 coins | - | - | - | - | `session-20261225-055051/043-mining-goblin-eggs.json` |
| 552 | Green Jerry Box | `GREEN_JERRY_BOX` | `minecraft:player_head` | 289,989 coins | 200,004 coins | 1.8k in 38 offers | 18.5k in 56 orders | 6.3k insta-buys in 7d | 1.8k insta-sells in 7d | `session-20261225-055615/035-events-jerry-boxes.json` |
| 553 | Griffin Feather | `GRIFFIN_FEATHER` | `minecraft:feather` | 129,412 coins | 121,631 coins | 170k in 537 offers | 321.3k in 47 orders | 1.1M insta-buys in 7d | 1.4M insta-sells in 7d | `session-20261225-055615/033-events-mythological.json` |
| 554 | Grizzly Bear Shard | `GRIZZLY_BEAR_SHARD` | `minecraft:player_head` | 151,283 coins | 100,595 coins | - | - | - | - | `session-20261225-055051/157-12-12-oddities-shards.json` |
| 555 | Groundhog Shard | `GROUNDHOG_SHARD` | `minecraft:player_head` | 31,270 coins | 11,110 coins | - | - | - | - | `session-20261225-055051/147-2-12-oddities-shards.json` |
| 556 | Grove Shard | `GROVE_SHARD` | `minecraft:player_head` | 31,345 coins | 22,875 coins | - | - | - | - | `session-20261225-055051/146-1-12-oddities-shards.json` |
| 557 | Guardian Lucky Block | `GUARDIAN_LUCKY_BLOCK` | `minecraft:player_head` | 2,199,996 coins | 1,820,006 coins | 379 in 110 offers | 1.7k in 206 orders | 994 insta-buys in 7d | 588 insta-sells in 7d | `session-20261225-055615/011-1-2-oddities-pet-upgrades.json` |
| 558 | Gunpowder | `GUNPOWDER` | `minecraft:gunpowder` | 62.0 coins | 19.2 coins | - | - | - | - | `session-20261225-055051/055-combat-gunpowder.json` |
| 559 | Haggard Shard | `HAGGARD_SHARD` | `minecraft:player_head` | 8,407 coins | 4,506.8 coins | - | - | - | - | `session-20261225-055051/147-2-12-oddities-shards.json` |
| 560 | Half-Eaten Mushroom | `HALF_EATEN_MUSHROOM` | `minecraft:paper` | 618.4 coins | 372.3 coins | - | - | - | - | `session-20261225-055051/119-woods-fishes-mob-drops.json` |
| 561 | Hallowed Skull | `HALLOWED_SKULL` | `minecraft:paper` | 35,000 coins | 11,877 coins | - | - | - | - | `session-20261225-055051/072-crimson-isle-mini-bosses.json` |
| 562 | Hamster Wheel | `HAMSTER_WHEEL` | `minecraft:oak_trapdoor` | 33,113 coins | 19,185 coins | 6.9k in 32 offers | 1.3M in 271 orders | 112.8k insta-buys in 7d | 245.5k insta-sells in 7d | `session-20261225-055615/017-minion-upgrades-fuel.json` |
| 563 | Hard Stone | `HARD_STONE` | `minecraft:stone` | 0.7 coins | 0.2 coins | - | - | - | - | `session-20261225-055051/041-mining-hard-stone.json` |
| 564 | Hardened Wood | `HARDENED_WOOD` | `minecraft:paper` | 362,074 coins | 801.1 coins | 416 in 28 offers | 308 in 8 orders | 413 insta-buys in 7d | 55 insta-sells in 7d | `session-20261225-055615/002-1-4-oddities-reforge-stones.json` |
| 565 | Harpy Shard | `HARPY_SHARD` | `minecraft:player_head` | 97,282 coins | 25,004 coins | - | - | - | - | `session-20261225-055051/146-1-12-oddities-shards.json` |
| 566 | Harvesting 6 | `HARVESTING_6` | `minecraft:enchanted_book` | 1,289,721 coins | 763,207 coins | - | - | - | - | `session-20261225-055051/141-2-4-enchantments-normal-enc.json` |
| 567 | Hashbrown | `HASHBROWN` | `minecraft:paper` | 2,540,268 coins | 1,219,682 coins | 2.5k in 238 offers | 2k in 59 orders | 89 insta-buys in 7d | 2 insta-sells in 7d | `session-20261225-055615/004-3-4-oddities-reforge-stones.json` |
| 568 | Hawk Shard | `HAWK_SHARD` | `minecraft:player_head` | 266,998 coins | 30,001 coins | - | - | - | - | `session-20261225-055051/150-5-12-oddities-shards.json` |
| 569 | Hazmat Enderman | `HAZMAT_ENDERMAN` | `minecraft:paper` | 21,998 coins | 3,016 coins | 1.8k in 189 offers | 29.7k in 450 orders | 4.6k insta-buys in 7d | 10.6k insta-sells in 7d | `session-20261225-055615/007-oddities-power-stones.json` |
| 570 | Healing Tissue | `HEALING_TISSUE` | `minecraft:rotten_flesh` | 25,000 coins | 20,296 coins | - | - | - | - | `session-20261225-055051/078-catacombs-mob-drops.json` |
| 571 | Heavy Gabagool | `HEAVY_GABAGOOL` | `minecraft:player_head` | 619,996 coins | 400,040 coins | 14.4k in 35 offers | 78.7k in 127 orders | 12.8k insta-buys in 7d | 6.6k insta-sells in 7d | `session-20261225-055615/021-minion-upgrades-inferno-minion.json` |
| 572 | Heavy Pearl | `HEAVY_PEARL` | `minecraft:paper` | 387,309 coins | 350,018 coins | - | - | - | - | `session-20261225-055051/073-crimson-isle-special.json` |
| 573 | Hecatomb 1 | `HECATOMB_1` | `minecraft:enchanted_book` | 7,301,055 coins | 6,626,015 coins | - | - | - | - | `session-20261225-055051/141-2-4-enchantments-normal-enc.json` |
| 574 | Helix Fossil | `HELIX_FOSSIL` | `minecraft:paper` | 30,461 coins | 9,840.1 coins | - | - | - | - | `session-20261225-055051/050-mining-fossils.json` |
| 575 | Helix Log | `HELIX_LOG` | `minecraft:paper` | 21.1 coins | 15.6 coins | - | - | - | - | `session-20261225-055051/101-wood-helix.json` |
| 576 | Helixis | `HELIXIS` | `minecraft:paper` | 519,818 coins | 505,340 coins | - | - | - | - | `session-20261225-055051/101-wood-helix.json` |
| 577 | Hellwisp Shard | `HELLWISP_SHARD` | `minecraft:player_head` | 37,584 coins | 14,049 coins | - | - | - | - | `session-20261225-055051/156-11-12-oddities-shards.json` |
| 578 | Hemobomb | `HEMOBOMB` | `minecraft:player_head` | 387,239 coins | 335,625 coins | 2.8k in 32 offers | 1.2k in 4 orders | 7.2k insta-buys in 7d | 5.6k insta-sells in 7d | `session-20261225-055615/040-oddities-cross-dimensional.json` |
| 579 | Hemoglass | `HEMOGLASS` | `minecraft:player_head` | 27,130 coins | 19,001 coins | 796.7k in 1.4k offers | 143.2k in 16 orders | 238.9k insta-buys in 7d | 483k insta-sells in 7d | `session-20261225-055615/040-oddities-cross-dimensional.json` |
| 580 | Hemovibe | `HEMOVIBE` | `minecraft:redstone_ore` | 401.3 coins | 150.0 coins | 173.1k in 146 offers | 4.8M in 115 orders | 330k insta-buys in 7d | 892.6k insta-sells in 7d | `session-20261225-055615/040-oddities-cross-dimensional.json` |
| 581 | Heron Shard | `HERON_SHARD` | `minecraft:player_head` | 173,549 coins | 153,353 coins | - | - | - | - | `session-20261225-055051/148-3-12-oddities-shards.json` |
| 582 | Hewver Shard | `HEWVER_SHARD` | `minecraft:player_head` | 114,717 coins | 96,852 coins | - | - | - | - | `session-20261225-055051/152-7-12-oddities-shards.json` |
| 583 | Hideonbox Shard | `HIDEONBOX_SHARD` | `minecraft:player_head` | 917,962 coins | 700,001 coins | - | - | - | - | `session-20261225-055051/156-11-12-oddities-shards.json` |
| 584 | Hideoncave Shard | `HIDEONCAVE_SHARD` | `minecraft:player_head` | 149,984 coins | 100,016 coins | - | - | - | - | `session-20261225-055051/148-3-12-oddities-shards.json` |
| 585 | Hideondra Shard | `HIDEONDRA_SHARD` | `minecraft:player_head` | 201,768 coins | 127,964 coins | - | - | - | - | `session-20261225-055051/151-6-12-oddities-shards.json` |
| 586 | Hideonfloor Shard | `HIDEONFLOOR_SHARD` | `minecraft:player_head` | 142,275 coins | 106,848 coins | - | - | - | - | `session-20261225-055051/153-8-12-oddities-shards.json` |
| 587 | Hideongeon Shard | `HIDEONGEON_SHARD` | `minecraft:player_head` | 715,395 coins | 622,313 coins | - | - | - | - | `session-20261225-055051/151-6-12-oddities-shards.json` |
| 588 | Hideongift Shard | `HIDEONGIFT_SHARD` | `minecraft:player_head` | 151,973 coins | 70,003 coins | - | - | - | - | `session-20261225-055051/146-1-12-oddities-shards.json` |
| 589 | Hideonleaf Shard | `HIDEONLEAF_SHARD` | `minecraft:player_head` | 35,066 coins | 18,958 coins | - | - | - | - | `session-20261225-055051/146-1-12-oddities-shards.json` |
| 590 | Hideonring Shard | `HIDEONRING_SHARD` | `minecraft:player_head` | 340,356 coins | 305,000 coins | - | - | - | - | `session-20261225-055051/151-6-12-oddities-shards.json` |
| 591 | Hideonsack Shard | `HIDEONSACK_SHARD` | `minecraft:player_head` | 370,000 coins | 229,233 coins | - | - | - | - | `session-20261225-055051/154-9-12-oddities-shards.json` |
| 592 | Hideonsun Shard | `HIDEONSUN_SHARD` | `minecraft:player_head` | 39,175 coins | 22,904 coins | - | - | - | - | `session-20261225-055051/147-2-12-oddities-shards.json` |
| 593 | Hideonwall Shard | `HIDEONWALL_SHARD` | `minecraft:player_head` | 133,337 coins | 107,576 coins | - | - | - | - | `session-20261225-055051/153-8-12-oddities-shards.json` |
| 594 | Hideyho Shard | `HIDEYHO_SHARD` | `minecraft:player_head` | 18,117 coins | 12,989 coins | - | - | - | - | `session-20261225-055051/153-8-12-oddities-shards.json` |
| 595 | Highlite | `HIGHLITE` | `minecraft:player_head` | 1,679,783 coins | 1,497,844 coins | 446 in 21 offers | 6.9k in 123 orders | 1.7k insta-buys in 7d | 1.5k insta-sells in 7d | `session-20261225-055615/040-oddities-cross-dimensional.json` |
| 596 | Hivethief Shard | `HIVETHIEF_SHARD` | `minecraft:player_head` | 21,740 coins | 18,004 coins | - | - | - | - | `session-20261225-055051/152-7-12-oddities-shards.json` |
| 597 | Holy Dragon Fragment | `HOLY_DRAGON_FRAGMENT` | `minecraft:paper` | 7,673.3 coins | 6,735.8 coins | - | - | - | - | `session-20261225-055051/074-the-end-dragon-fragments.json` |
| 598 | Honey Badger Shard | `HONEY_BADGER_SHARD` | `minecraft:player_head` | 280,000 coins | 270,000 coins | - | - | - | - | `session-20261225-055051/149-4-12-oddities-shards.json` |
| 599 | Honeybug Shard | `HONEYBUG_SHARD` | `minecraft:player_head` | 6,447.6 coins | 2,835 coins | - | - | - | - | `session-20261225-055051/149-4-12-oddities-shards.json` |
| 600 | Honeybuzz Shard | `HONEYBUZZ_SHARD` | `minecraft:player_head` | 5,385.9 coins | 3,199.7 coins | - | - | - | - | `session-20261225-055051/147-2-12-oddities-shards.json` |
| 601 | Honeycomb | `HONEYCOMB` | `minecraft:paper` | 145.0 coins | 70.9 coins | - | - | - | - | `session-20261225-055051/127-woods-fishes-torrhus-canyon.json` |
| 602 | Honeyhog Shard | `HONEYHOG_SHARD` | `minecraft:player_head` | 108,239 coins | 30,006 coins | - | - | - | - | `session-20261225-055051/147-2-12-oddities-shards.json` |
| 603 | Honeymite Shard | `HONEYMITE_SHARD` | `minecraft:player_head` | 73,234 coins | 55,486 coins | - | - | - | - | `session-20261225-055051/150-5-12-oddities-shards.json` |
| 604 | Horn of Taurus | `HORN_OF_TAURUS` | `minecraft:paper` | N/A | 353.4 coins | - | - | - | - | `session-20261225-055051/121-woods-fishes-lava-fishing.json` |
| 605 | Horns of Torment | `HORNS_OF_TORMENT` | `minecraft:paper` | N/A | 284,553 coins | No Offers! | 1.3k in 46 orders | - | 139 insta-sells in 7d | `session-20261225-055615/007-oddities-power-stones.json` |
| 606 | Horseman's Candle | `HORSEMANS_CANDLE` | `minecraft:paper` | 499,067 coins | 350,008 coins | 12.1k in 25 offers | 28.7k in 35 orders | 37.7k insta-buys in 7d | 5.1k insta-sells in 7d | `session-20261225-055615/026-events-spooky.json` |
| 607 | Hot Bait | `HOT_BAIT` | `minecraft:paper` | 150.0 coins | 30.0 coins | - | - | - | - | `session-20261225-055051/117-1-2-woods-fishes-baits.json` |
| 608 | Hot Potato Book | `HOT_POTATO_BOOK` | `minecraft:book` | 52,499 coins | 36,208 coins | - | - | - | - | `session-20261225-055051/137-modifiers-book-modifiers.json` |
| 609 | Hotspot Bait | `HOTSPOT_BAIT` | `minecraft:paper` | 2,964.4 coins | 1,332 coins | - | - | - | - | `session-20261225-055051/117-1-2-woods-fishes-baits.json` |
| 610 | Hotspot Water Orb | `HOTSPOT_WATER_ORB` | `minecraft:paper` | 42,771,967 coins | 36,921,383 coins | - | - | - | - | `session-20261225-055051/122-woods-fishes-water-orbs.json` |
| 611 | Howling Spirit Shard | `HOWLING_SPIRIT_SHARD` | `minecraft:player_head` | 8,894.4 coins | 5,873.2 coins | - | - | - | - | `session-20261225-055051/146-1-12-oddities-shards.json` |
| 612 | Hummingbird Shard | `HUMMINGBIRD_SHARD` | `minecraft:player_head` | 31,055 coins | 23,245 coins | - | - | - | - | `session-20261225-055051/152-7-12-oddities-shards.json` |
| 613 | Hunk of Blue Ice | `HUNK_OF_BLUE_ICE` | `minecraft:paper` | 192,856 coins | 182,606 coins | - | - | - | - | `session-20261225-055051/119-woods-fishes-mob-drops.json` |
| 614 | Hunk of Ice | `HUNK_OF_ICE` | `minecraft:paper` | 1,245.4 coins | 998.7 coins | - | - | - | - | `session-20261225-055051/119-woods-fishes-mob-drops.json` |
| 615 | Hydra Heart | `HYDRA_HEART` | `minecraft:paper` | 856,645 coins | 671,991 coins | - | - | - | - | `session-20261225-055051/119-woods-fishes-mob-drops.json` |
| 616 | Hyper Catalyst | `HYPER_CATALYST` | `minecraft:nether_star` | 309,999 coins | 294,200 coins | 143.9k in 305 offers | 178.3k in 184 orders | 72k insta-buys in 7d | 21k insta-sells in 7d | `session-20261225-055615/017-minion-upgrades-fuel.json` |
| 617 | Hypergolic Gabagool | `HYPERGOLIC_GABAGOOL` | `minecraft:player_head` | 5,594,682 coins | 5,200,012 coins | 18.2k in 1.2k offers | 21.9k in 980 orders | 14.5k insta-buys in 7d | 11.9k insta-sells in 7d | `session-20261225-055615/021-minion-upgrades-inferno-minion.json` |
| 618 | Hypergolic Ionized Ceramics | `HYPERGOLIC_IONIZED_CERAMICS` | `minecraft:player_head` | 1,681.7 coins | 1,010.3 coins | 343 in 29 offers | 158.1k in 15 orders | 8.8k insta-buys in 7d | 46.8k insta-sells in 7d | `session-20261225-055615/021-minion-upgrades-inferno-minion.json` |
| 619 | Ice | `ICE` | `minecraft:ice` | 6.5 coins | N/A | - | - | - | - | `session-20261225-055051/039-mining-ice.json` |
| 620 | Ice Bait | `ICE_BAIT` | `minecraft:paper` | 18.0 coins | 0.2 coins | - | - | - | - | `session-20261225-055051/117-1-2-woods-fishes-baits.json` |
| 621 | Ice Essence | `ICE_ESSENCE` | `minecraft:player_head` | 1,058 coins | 889.7 coins | 41.2M in 1.4k offers | 563.9k in 16 orders | 19.7M insta-buys in 7d | 21M insta-sells in 7d | `session-20261225-055615/023-oddities-essence.json` |
| 622 | Iguana Shard | `IGUANA_SHARD` | `minecraft:player_head` | 844,835 coins | 646,526 coins | - | - | - | - | `session-20261225-055051/154-9-12-oddities-shards.json` |
| 623 | Implosion | `IMPLOSION` | `minecraft:paper` | 183,178,727 coins | 175,000,002 coins | - | - | - | - | `session-20261225-055051/135-modifiers-ability-scrolls.json` |
| 624 | Inferno Apex | `INFERNO_APEX` | `minecraft:player_head` | 5,661,898 coins | 4,578,249 coins | 242 in 81 offers | 1.7k in 146 orders | 324 insta-buys in 7d | 128 insta-sells in 7d | `session-20261225-055615/021-minion-upgrades-inferno-minion.json` |
| 625 | Inferno Demonlord Shard | `INFERNO_DEMONLORD_SHARD` | `minecraft:player_head` | 94,820 coins | 76,783 coins | - | - | - | - | `session-20261225-055051/155-10-12-oddities-shards.json` |
| 626 | Inferno Fragment | `INFERNO_FRAGMENT` | `minecraft:paper` | 432,197 coins | 227,902 coins | 4.4k in 103 offers | 4.6M in 215 orders | 17.6k insta-buys in 7d | 14.4k insta-sells in 7d | `session-20261225-055615/044-oddities-upgrade-fragments.json` |
| 627 | Inferno Fuel Block | `INFERNO_FUEL_BLOCK` | `minecraft:player_head` | 66,971 coins | 62,857 coins | 324.4k in 391 offers | 135k in 179 orders | 244.2k insta-buys in 7d | 144.4k insta-sells in 7d | `session-20261225-055615/021-minion-upgrades-inferno-minion.json` |
| 628 | Inferno Koi Shard | `INFERNO_KOI_SHARD` | `minecraft:player_head` | 126,748 coins | 83,384 coins | - | - | - | - | `session-20261225-055051/152-7-12-oddities-shards.json` |
| 629 | Inferno Vertex | `INFERNO_VERTEX` | `minecraft:player_head` | 226,225 coins | 192,003 coins | 9k in 200 offers | 9.8k in 36 orders | 34.4k insta-buys in 7d | 10.2k insta-sells in 7d | `session-20261225-055615/021-minion-upgrades-inferno-minion.json` |
| 630 | Inflatable Jerry | `INFLATABLE_JERRY` | `minecraft:polar_bear_spawn_egg` | 1,648.7 coins | 328.0 coins | 144.5k in 252 offers | 1.5M in 39 orders | 71.1k insta-buys in 7d | 522.5k insta-sells in 7d | `session-20261225-055051/079-catacombs-secret-drops.json` |
| 631 | Ink Sac | `INK_SAC` | `minecraft:ink_sac` | 173.6 coins | 73.0 coins | - | - | - | - | `session-20261225-055051/115-woods-fishes-ink-sac.json` |
| 632 | Ink Splat | `INK_SPLAT` | `minecraft:paper` | 31,729 coins | 27,183 coins | - | - | - | - | `session-20261225-055051/119-woods-fishes-mob-drops.json` |
| 633 | Inkling Shard | `INKLING_SHARD` | `minecraft:player_head` | 56,999 coins | 8,223.6 coins | - | - | - | - | `session-20261225-055051/147-2-12-oddities-shards.json` |
| 634 | Invisibug Shard | `INVISIBUG_SHARD` | `minecraft:player_head` | 16,356 coins | 12,910 coins | - | - | - | - | `session-20261225-055051/151-6-12-oddities-shards.json` |
| 635 | Iron Ingot | `IRON_INGOT` | `minecraft:iron_ingot` | 8.5 coins | 0.7 coins | - | - | - | - | `session-20261225-055051/029-mining-iron.json` |
| 636 | Jacob's Ticket | `JACOBS_TICKET` | `minecraft:paper` | 33,312 coins | 27,165 coins | 167.5k in 214 offers | 140.3k in 59 orders | 832.2k insta-buys in 7d | 567.1k insta-sells in 7d | `session-20261225-055615/025-oddities-events.json` |
| 637 | Jaderald | `JADERALD` | `minecraft:paper` | 1,039,041 coins | 953,347 coins | 3.9k in 695 offers | 16.7k in 973 orders | 14.7k insta-buys in 7d | 12.5k insta-sells in 7d | `session-20261225-055615/004-3-4-oddities-reforge-stones.json` |
| 638 | Jalapeno Book | `JALAPENO_BOOK` | `minecraft:book` | 40,282,309 coins | 23,932,117 coins | - | - | - | - | `session-20261225-055051/137-modifiers-book-modifiers.json` |
| 639 | Jerry 3D Glasses | `JERRY_3D_GLASSES` | `minecraft:player_head` | 155,270 coins | 43,430 coins | 646 in 51 offers | 1k in 28 orders | 251 insta-buys in 7d | 210 insta-sells in 7d | `session-20261225-055615/011-1-2-oddities-pet-upgrades.json` |
| 640 | Jerry Stone | `JERRY_STONE` | `minecraft:paper` | 3,827.6 coins | 1.2 coins | 1.2k in 99 offers | 405 in 3 orders | 140 insta-buys in 7d | 219 insta-sells in 7d | `session-20261225-055615/002-1-4-oddities-reforge-stones.json` |
| 641 | Jolly Pink Rock | `JOLLY_PINK_ROCK` | `minecraft:paper` | 51,899 coins | 47,798 coins | - | - | - | - | `session-20261225-055051/077-catacombs-special-fragments.json` |
| 642 | Jormung Shard | `JORMUNG_SHARD` | `minecraft:player_head` | 2,099,038 coins | 1,932,364 coins | - | - | - | - | `session-20261225-055051/157-12-12-oddities-shards.json` |
| 643 | Joydive Shard | `JOYDIVE_SHARD` | `minecraft:player_head` | 14,179 coins | 9,002.1 coins | - | - | - | - | `session-20261225-055051/152-7-12-oddities-shards.json` |
| 644 | Jumbo Pot of Honeycomb | `JUMBO_POT_OF_HONEYCOMB` | `minecraft:paper` | 103,341 coins | 93,747 coins | - | - | - | - | `session-20261225-055051/127-woods-fishes-torrhus-canyon.json` |
| 645 | June Bug Shard | `JUNE_BUG_SHARD` | `minecraft:player_head` | 259,204 coins | 240,000 coins | - | - | - | - | `session-20261225-055051/150-5-12-oddities-shards.json` |
| 646 | Jungle Heart | `JUNGLE_HEART` | `minecraft:paper` | 96,972 coins | 86,784 coins | - | - | - | - | `session-20261225-055051/046-mining-crystal-hollows.json` |
| 647 | Jungle Key | `JUNGLE_KEY` | `minecraft:tripwire_hook` | 227,469 coins | 211,272 coins | - | - | - | - | `session-20261225-055051/046-mining-crystal-hollows.json` |
| 648 | Jungle Log | `JUNGLE_LOG` | `minecraft:jungle_log` | 24.8 coins | 3.6 coins | - | - | - | - | `session-20261225-055051/098-wood-jungle.json` |
| 649 | Jungle Minion XII Upgrade Stone | `JUNGLE_MINION_XII_UPGRADE_STONE` | `minecraft:player_head` | 5,179,348 coins | 956,238 coins | 1.9k in 131 offers | 47 in 19 orders | 70 insta-buys in 7d | 13 insta-sells in 7d | `session-20261225-055615/020-minion-upgrades-upgrade-stones.json` |
| 650 | Kada Knight Shard | `KADA_KNIGHT_SHARD` | `minecraft:player_head` | 14,378 coins | 8,813.4 coins | - | - | - | - | `session-20261225-055051/152-7-12-oddities-shards.json` |
| 651 | Kada Lead | `KADA_LEAD` | `minecraft:lead` | 20,815 coins | 15,147 coins | - | - | - | - | `session-20261225-055051/071-crimson-isle-mob-drops.json` |
| 652 | Kaleidoscopic Mineral | `KALEIDOSCOPIC_MINERAL` | `minecraft:paper` | 2,058 coins | 10.0 coins | 365 in 19 offers | 177 in 2 orders | 501 insta-buys in 7d | 2.9k insta-sells in 7d | `session-20261225-055615/002-1-4-oddities-reforge-stones.json` |
| 653 | Keeled Slug Shard | `KEELED_SLUG_SHARD` | `minecraft:player_head` | 23,947 coins | 16,379 coins | - | - | - | - | `session-20261225-055051/150-5-12-oddities-shards.json` |
| 654 | Kelvin Inverter | `KELVIN_INVERTER` | `minecraft:paper` | 27,788 coins | 20,027 coins | - | - | - | - | `session-20261225-055051/070-slayers-inferno-demonlord.json` |
| 655 | King Cobra Shard | `KING_COBRA_SHARD` | `minecraft:player_head` | 154,998 coins | 52,206 coins | - | - | - | - | `session-20261225-055051/152-7-12-oddities-shards.json` |
| 656 | King Minos Shard | `KING_MINOS_SHARD` | `minecraft:player_head` | 11,915 coins | 6,666.2 coins | - | - | - | - | `session-20261225-055051/155-10-12-oddities-shards.json` |
| 657 | Kismet Feather | `KISMET_FEATHER` | `minecraft:feather` | 1,531,427 coins | 1,484,139 coins | - | - | - | - | `session-20261225-055051/080-catacombs-catacombs-misc.json` |
| 658 | Kiwi Shard | `KIWI_SHARD` | `minecraft:player_head` | 114,609 coins | 70,001 coins | - | - | - | - | `session-20261225-055051/149-4-12-oddities-shards.json` |
| 659 | Komodo Dragon Shard | `KOMODO_DRAGON_SHARD` | `minecraft:player_head` | 743,997 coins | 568,136 coins | - | - | - | - | `session-20261225-055051/154-9-12-oddities-shards.json` |
| 660 | Kraken Shard | `KRAKEN_SHARD` | `minecraft:player_head` | 193,194 coins | 180,193 coins | - | - | - | - | `session-20261225-055051/156-11-12-oddities-shards.json` |
| 661 | Kuudra Mandible | `KUUDRA_MANDIBLE` | `minecraft:paper` | 597,066 coins | 476,434 coins | 623 in 169 offers | 10.9k in 113 orders | 533 insta-buys in 7d | 1.7k insta-sells in 7d | `session-20261225-055615/005-4-4-oddities-reforge-stones.json` |
| 662 | Kuudra Teeth | `KUUDRA_TEETH` | `minecraft:paper` | 8,624.3 coins | 6,122.9 coins | - | - | - | - | `session-20261225-055051/073-crimson-isle-special.json` |
| 663 | Kuudra Tentacle | `KUUDRA_TENTACLE` | `minecraft:paper` | 3,063,743 coins | 2,919,582 coins | - | - | - | - | `session-20261225-055051/073-crimson-isle-special.json` |
| 664 | L.A.S.R.'s Eye | `L_A_S_R_S_EYE` | `minecraft:paper` | 2,109,320 coins | 1,934,509 coins | - | - | - | - | `session-20261225-055051/077-catacombs-special-fragments.json` |
| 665 | Ladybug Shard | `LADYBUG_SHARD` | `minecraft:player_head` | 212,393 coins | 110,038 coins | - | - | - | - | `session-20261225-055051/152-7-12-oddities-shards.json` |
| 666 | Lapis Creeper Shard | `LAPIS_CREEPER_SHARD` | `minecraft:player_head` | 198,022 coins | 104,502 coins | - | - | - | - | `session-20261225-055051/156-11-12-oddities-shards.json` |
| 667 | Lapis Crystal | `LAPIS_CRYSTAL` | `minecraft:paper` | 44.6 coins | N/A | 64 in 9 offers | No Orders! | 2.5k insta-buys in 7d | - | `session-20261225-055615/002-1-4-oddities-reforge-stones.json` |
| 668 | Lapis Lazuli | `LAPIS_LAZULI` | `minecraft:lapis_lazuli` | 5.0 coins | 3.1 coins | - | - | - | - | `session-20261225-055051/032-mining-lapis.json` |
| 669 | Lapis Skeleton Shard | `LAPIS_SKELETON_SHARD` | `minecraft:player_head` | 75,999 coins | 38,202 coins | - | - | - | - | `session-20261225-055051/151-6-12-oddities-shards.json` |
| 670 | Lapis Zombie Shard | `LAPIS_ZOMBIE_SHARD` | `minecraft:sea_lantern` | 6,678.3 coins | 4,495.2 coins | - | - | - | - | `session-20261225-055051/146-1-12-oddities-shards.json` |
| 671 | Large Storage | `LARGE_STORAGE` | `minecraft:chest` | 819,114 coins | 601,646 coins | 658 in 35 offers | 22.6k in 534 orders | 7.2k insta-buys in 7d | 5.4k insta-sells in 7d | `session-20261225-055615/019-minion-upgrades-upgrade-slot.json` |
| 672 | Large Walnut | `LARGE_WALNUT` | `minecraft:paper` | 297,215 coins | 92,197 coins | 3.4k in 248 offers | 369 in 11 orders | 533 insta-buys in 7d | 54 insta-sells in 7d | `session-20261225-055615/002-1-4-oddities-reforge-stones.json` |
| 673 | Lava Flame Shard | `LAVA_FLAME_SHARD` | `minecraft:player_head` | 21,927 coins | 8,000.5 coins | - | - | - | - | `session-20261225-055051/152-7-12-oddities-shards.json` |
| 674 | Lava Leech Shard | `LAVA_LEECH_SHARD` | `minecraft:player_head` | 76,629 coins | 46,348 coins | - | - | - | - | `session-20261225-055051/151-6-12-oddities-shards.json` |
| 675 | Lava Shell | `LAVA_SHELL` | `minecraft:paper` | 365,548 coins | 300,002 coins | - | - | - | - | `session-20261225-055051/121-woods-fishes-lava-fishing.json` |
| 676 | Lava Water Orb | `LAVA_WATER_ORB` | `minecraft:paper` | 3,064,998 coins | 1,500,000 coins | - | - | - | - | `session-20261225-055051/122-woods-fishes-water-orbs.json` |
| 677 | Lazulian Brain | `LAZULIAN_BRAIN` | `minecraft:paper` | 252,369 coins | 62,651 coins | 4.5k in 267 offers | 2.1k in 47 orders | 3.4k insta-buys in 7d | 399 insta-sells in 7d | `session-20261225-055615/019-minion-upgrades-upgrade-slot.json` |
| 678 | Leather | `LEATHER` | `minecraft:leather` | 117.5 coins | 46.1 coins | - | - | - | - | `session-20261225-055051/018-farming-leather-beef.json` |
| 679 | Leather Cloth | `LEATHER_CLOTH` | `minecraft:leather` | 34,972 coins | 24,005 coins | - | - | - | - | `session-20261225-055051/072-crimson-isle-mini-bosses.json` |
| 680 | Leatherback Shard | `LEATHERBACK_SHARD` | `minecraft:player_head` | 74,219 coins | 34,368 coins | - | - | - | - | `session-20261225-055051/155-10-12-oddities-shards.json` |
| 681 | Leech Sucker | `LEECH_SUCKER` | `minecraft:paper` | 11,485 coins | 4,000.8 coins | - | - | - | - | `session-20261225-055051/119-woods-fishes-mob-drops.json` |
| 682 | Legendary Bait | `LEGENDARY_BAIT` | `minecraft:paper` | 4,380 coins | 1,992.5 coins | - | - | - | - | `session-20261225-055051/118-2-2-woods-fishes-baits.json` |
| 683 | Lesser Soulflow Engine | `LESSER_SOULFLOW_ENGINE` | `minecraft:player_head` | 2,515,553 coins | 2,000,000 coins | 3.1k in 286 offers | 1.1k in 48 orders | 614 insta-buys in 7d | 359 insta-sells in 7d | `session-20261225-055615/019-minion-upgrades-upgrade-slot.json` |
| 684 | Lethality 6 | `LETHALITY_6` | `minecraft:enchanted_book` | 128,048 coins | 319.9 coins | - | - | - | - | `session-20261225-055051/141-2-4-enchantments-normal-enc.json` |
| 685 | Leviathan Shard | `LEVIATHAN_SHARD` | `minecraft:player_head` | 77,000 coins | 52,060 coins | - | - | - | - | `session-20261225-055051/154-9-12-oddities-shards.json` |
| 686 | Lily Pad | `LILY_PAD` | `minecraft:lily_pad` | 50.0 coins | 15.9 coins | - | - | - | - | `session-20261225-055051/114-woods-fishes-lily-pad.json` |
| 687 | Lily Pad Minion XII Upgrade Stone | `LILY_PAD_MINION_XII_UPGRADE_STONE` | `minecraft:player_head` | 28,768,313 coins | 16,500,001 coins | 175 in 54 offers | 43 in 19 orders | 111 insta-buys in 7d | 36 insta-sells in 7d | `session-20261225-055615/020-minion-upgrades-upgrade-stones.json` |
| 688 | Litterbug Shard | `LITTERBUG_SHARD` | `minecraft:player_head` | 10,267 coins | 3,513.8 coins | - | - | - | - | `session-20261225-055051/149-4-12-oddities-shards.json` |
| 689 | Littlefoot Shard | `LITTLEFOOT_SHARD` | `minecraft:player_head` | 12,217 coins | 5,568.8 coins | - | - | - | - | `session-20261225-055051/155-10-12-oddities-shards.json` |
| 690 | Livid Fragment | `LIVID_FRAGMENT` | `minecraft:nether_brick` | 312,351 coins | 270,000 coins | 1.2k in 56 offers | 1.6k in 9 orders | 22.8k insta-buys in 7d | 22.6k insta-sells in 7d | `session-20261225-055615/044-oddities-upgrade-fragments.json` |
| 691 | Living Alloy | `LIVING_ALLOY` | `minecraft:paper` | 499,996 coins | 10,004 coins | 17 in 6 offers | 855 in 26 orders | 401 insta-buys in 7d | 52 insta-sells in 7d | `session-20261225-055615/002-1-4-oddities-reforge-stones.json` |
| 692 | Lizard King Shard | `LIZARD_KING_SHARD` | `minecraft:player_head` | 60,767 coins | 30,002 coins | - | - | - | - | `session-20261225-055051/151-6-12-oddities-shards.json` |
| 693 | Loch Emperor Shard | `LOCH_EMPEROR_SHARD` | `minecraft:player_head` | 16,399 coins | 8,316.8 coins | - | - | - | - | `session-20261225-055051/154-9-12-oddities-shards.json` |
| 694 | Locust Shard | `LOCUST_SHARD` | `minecraft:player_head` | 55,229 coins | 44,891 coins | - | - | - | - | `session-20261225-055051/146-1-12-oddities-shards.json` |
| 695 | Lord Jawbus Shard | `LORD_JAWBUS_SHARD` | `minecraft:player_head` | 30,111 coins | 20,963 coins | - | - | - | - | `session-20261225-055051/156-11-12-oddities-shards.json` |
| 696 | Lotum Shard | `LOTUM_SHARD` | `minecraft:player_head` | 42,761 coins | 26,471 coins | - | - | - | - | `session-20261225-055051/148-3-12-oddities-shards.json` |
| 697 | Lotus | `LOTUS` | `minecraft:paper` | 171.3 coins | 76.9 coins | - | - | - | - | `session-20261225-055051/128-woods-fishes-lotus-atoll.json` |
| 698 | Lotus Water Orb | `LOTUS_WATER_ORB` | `minecraft:paper` | 16,022,318 coins | 11,239,782 coins | - | - | - | - | `session-20261225-055051/122-woods-fishes-water-orbs.json` |
| 699 | Lotusfish Shard | `LOTUSFISH_SHARD` | `minecraft:player_head` | 4,939.5 coins | 1,861.5 coins | - | - | - | - | `session-20261225-055051/146-1-12-oddities-shards.json` |
| 700 | Lucky Clover Core | `LUCKY_CLOVER_CORE` | `minecraft:lime_dye` | 325,641 coins | 150,000 coins | 357 in 39 offers | 11.3k in 66 orders | 340 insta-buys in 7d | 149 insta-sells in 7d | `session-20261225-055615/011-1-2-oddities-pet-upgrades.json` |
| 701 | Lucky Dice | `LUCKY_DICE` | `minecraft:paper` | 1,341,420 coins | 0.6 coins | 1.4k in 94 offers | 285 in 8 orders | 330 insta-buys in 7d | 9 insta-sells in 7d | `session-20261225-055615/004-3-4-oddities-reforge-stones.json` |
| 702 | Lumino Fiber | `LUMINO_FIBER` | `minecraft:paper` | 470,000 coins | 410,077 coins | - | - | - | - | `session-20261225-055051/072-crimson-isle-mini-bosses.json` |
| 703 | Lumisquid Shard | `LUMISQUID_SHARD` | `minecraft:player_head` | 44,999 coins | 26,045 coins | - | - | - | - | `session-20261225-055051/152-7-12-oddities-shards.json` |
| 704 | Lump of Magma | `LUMP_OF_MAGMA` | `minecraft:paper` | 74.8 coins | 8.4 coins | - | - | - | - | `session-20261225-055051/121-woods-fishes-lava-fishing.json` |
| 705 | Lunar Moth Shard | `LUNAR_MOTH_SHARD` | `minecraft:player_head` | 151,749 coins | 125,917 coins | - | - | - | - | `session-20261225-055051/154-9-12-oddities-shards.json` |
| 706 | Lure 6 | `LURE_6` | `minecraft:enchanted_book` | 450,000 coins | 50,704 coins | - | - | - | - | `session-20261225-055051/141-2-4-enchantments-normal-enc.json` |
| 707 | Lush Berberis | `LUSH_BERBERIS` | `minecraft:large_fern` | 31.4 coins | 2.4 coins | 462.6k in 116 offers | 145.5k in 5 orders | 743.9k insta-buys in 7d | 1.8M insta-sells in 7d | `session-20261225-055615/040-oddities-cross-dimensional.json` |
| 708 | Lushlilac | `LUSHLILAC` | `minecraft:paper` | 3.8 coins | 0.2 coins | - | - | - | - | `session-20261225-055051/126-woods-fishes-moonglade-marsh.json` |
| 709 | Lushlilac Bonbon | `LUSHLILAC_BONBON` | `minecraft:paper` | 35,000 coins | 0.6 coins | - | - | - | - | `session-20261225-055051/126-woods-fishes-moonglade-marsh.json` |
| 710 | Luxurious Spool | `LUXURIOUS_SPOOL` | `minecraft:paper` | 7,087.9 coins | 11.8 coins | 1.5k in 99 offers | 11.2k in 90 orders | 15.6k insta-buys in 7d | 12.9k insta-sells in 7d | `session-20261225-055615/007-oddities-power-stones.json` |
| 711 | Macaw Shard | `MACAW_SHARD` | `minecraft:player_head` | 50,293 coins | 31,721 coins | - | - | - | - | `session-20261225-055051/156-11-12-oddities-shards.json` |
| 712 | Maggot Shard | `MAGGOT_SHARD` | `minecraft:player_head` | 68,990 coins | 28,908 coins | - | - | - | - | `session-20261225-055051/152-7-12-oddities-shards.json` |
| 713 | Magic Top Hat | `MAGIC_TOP_HAT` | `minecraft:player_head` | 11,975,000 coins | 4,068,467 coins | 32 in 24 offers | 179 in 34 orders | 71 insta-buys in 7d | 23 insta-sells in 7d | `session-20261225-055615/011-1-2-oddities-pet-upgrades.json` |
| 714 | Magma Bucket | `MAGMA_BUCKET` | `minecraft:paper` | 3,872,294 coins | 3,715,930 coins | 4.6k in 462 offers | 3k in 74 orders | 3.2k insta-buys in 7d | 2.9k insta-sells in 7d | `session-20261225-055615/017-minion-upgrades-fuel.json` |
| 715 | Magma Chunk | `MAGMA_CHUNK` | `minecraft:paper` | 269.3 coins | 10.0 coins | - | - | - | - | `session-20261225-055051/071-crimson-isle-mob-drops.json` |
| 716 | Magma Core | `MAGMA_CORE` | `minecraft:paper` | 1,972,909 coins | 1,451,662 coins | - | - | - | - | `session-20261225-055051/119-woods-fishes-mob-drops.json` |
| 717 | Magma Cream | `MAGMA_CREAM` | `minecraft:magma_cream` | 11.6 coins | 5.1 coins | - | - | - | - | `session-20261225-055051/060-combat-magma-cream.json` |
| 718 | Magma Cream Distillate | `MAGMA_CREAM_DISTILLATE` | `minecraft:paper` | 59,960 coins | 4,000 coins | - | - | - | - | `session-20261225-055051/070-slayers-inferno-demonlord.json` |
| 719 | Magma Lord Fragment | `MAGMA_LORD_FRAGMENT` | `minecraft:paper` | 4,206,783 coins | 3,809,483 coins | - | - | - | - | `session-20261225-055051/121-woods-fishes-lava-fishing.json` |
| 720 | Magma Slug Shard | `MAGMA_SLUG_SHARD` | `minecraft:player_head` | 7,313.4 coins | 1,709 coins | - | - | - | - | `session-20261225-055051/149-4-12-oddities-shards.json` |
| 721 | Magma Urchin | `MAGMA_URCHIN` | `minecraft:paper` | 14,657,354 coins | 14,317,868 coins | 554 in 249 offers | 2.5k in 330 orders | 2.8k insta-buys in 7d | 1.7k insta-sells in 7d | `session-20261225-055615/007-oddities-power-stones.json` |
| 722 | Magmafish | `MAGMAFISH` | `minecraft:paper` | 72.4 coins | 38.5 coins | - | - | - | - | `session-20261225-055051/120-woods-fishes-magmafish.json` |
| 723 | Magmag | `MAGMAG` | `minecraft:paper` | 2,259.4 coins | 5.2 coins | - | - | - | - | `session-20261225-055051/071-crimson-isle-mob-drops.json` |
| 724 | Magnet 6 | `MAGNET_6` | `minecraft:enchanted_book` | 11,889 coins | N/A | - | - | - | - | `session-20261225-055051/141-2-4-enchantments-normal-enc.json` |
| 725 | Mana Disintegrator | `MANA_DISINTEGRATOR` | `minecraft:player_head` | 14,303 coins | 131.4 coins | - | - | - | - | `session-20261225-055051/133-modifiers-item-upgrades.json` |
| 726 | Mandraa | `MANDRAA` | `minecraft:paper` | 2,567,604 coins | 1,831,574 coins | 678 in 206 offers | 4.8k in 554 orders | 1.8k insta-buys in 7d | 981 insta-sells in 7d | `session-20261225-055615/007-oddities-power-stones.json` |
| 727 | Mangcore | `MANGCORE` | `minecraft:paper` | 507,948 coins | 462,216 coins | - | - | - | - | `session-20261225-055051/100-wood-mangrove.json` |
| 728 | Mangrove Gem | `MANGROVE_GEM` | `minecraft:paper` | 812,744 coins | 465,084 coins | 9.3k in 616 offers | 34 in 6 orders | 3.7k insta-buys in 7d | 690 insta-sells in 7d | `session-20261225-055615/003-2-4-oddities-reforge-stones.json` |
| 729 | Mangrove Log | `MANGROVE_LOG` | `minecraft:player_head` | 99.6 coins | 14.1 coins | - | - | - | - | `session-20261225-055051/100-wood-mangrove.json` |
| 730 | Mantid Claw | `MANTID_CLAW` | `minecraft:paper` | 77,656 coins | 60,003 coins | 667 in 137 offers | 36.6k in 361 orders | 1.7k insta-buys in 7d | 4.4k insta-sells in 7d | `session-20261225-055615/004-3-4-oddities-reforge-stones.json` |
| 731 | Mantis Shrimp Shard | `MANTIS_SHRIMP_SHARD` | `minecraft:player_head` | 15,987 coins | 13,003 coins | - | - | - | - | `session-20261225-055051/153-8-12-oddities-shards.json` |
| 732 | Marshroom | `MARSHROOM` | `minecraft:paper` | 1,999,981 coins | 1,000,000 coins | 6.5k in 519 offers | 1.1k in 67 orders | 2.6k insta-buys in 7d | 282 insta-sells in 7d | `session-20261225-055615/002-1-4-oddities-reforge-stones.json` |
| 733 | Match-Sticks | `MATCH_STICKS` | `minecraft:paper` | 4,891.7 coins | 174.1 coins | - | - | - | - | `session-20261225-055051/071-crimson-isle-mob-drops.json` |
| 734 | Matcho Shard | `MATCHO_SHARD` | `minecraft:player_head` | 163,279 coins | 66,077 coins | - | - | - | - | `session-20261225-055051/152-7-12-oddities-shards.json` |
| 735 | Medium Storage | `MEDIUM_STORAGE` | `minecraft:chest` | 23,374 coins | 7,108 coins | 4k in 47 offers | 237.5k in 98 orders | 12.7k insta-buys in 7d | 8.8k insta-sells in 7d | `session-20261225-055615/019-minion-upgrades-upgrade-slot.json` |
| 736 | Megalith Shard | `MEGALITH_SHARD` | `minecraft:player_head` | 143,974 coins | 83,208 coins | - | - | - | - | `session-20261225-055051/156-11-12-oddities-shards.json` |
| 737 | Melon | `MELON` | `minecraft:melon` | 199.5 coins | 10.7 coins | - | - | - | - | `session-20261225-055051/010-farming-melon.json` |
| 738 | Melon Juice | `MELON_JUICE` | `minecraft:paper` | 172,548 coins | 155,879 coins | 17.5k in 24 offers | 5.3k in 18 orders | 14.4k insta-buys in 7d | 13.6k insta-sells in 7d | `session-20261225-055615/038-events-feast.json` |
| 739 | Melon Slice | `MELON_SLICE` | `minecraft:melon_slice` | 5.8 coins | 0.1 coins | - | - | - | - | `session-20261225-055051/010-farming-melon.json` |
| 740 | Meteor Chunk | `METEOR_CHUNK` | `minecraft:paper` | 1,799,997 coins | 374,060 coins | 552 in 36 offers | 214 in 23 orders | 207 insta-buys in 7d | 14 insta-sells in 7d | `session-20261225-055615/003-2-4-oddities-reforge-stones.json` |
| 741 | Midas Jewel | `MIDAS_JEWEL` | `minecraft:paper` | 86,524 coins | 20,000 coins | 939 in 268 offers | 6.9k in 56 orders | 388 insta-buys in 7d | 561 insta-sells in 7d | `session-20261225-055615/005-4-4-oddities-reforge-stones.json` |
| 742 | Millennia-Old Blaze Ashes | `MILLENNIA_OLD_BLAZE_ASHES` | `minecraft:paper` | 3,344.7 coins | 1,000.1 coins | - | - | - | - | `session-20261225-055051/071-crimson-isle-mob-drops.json` |
| 743 | Mimic Fragment | `MIMIC_FRAGMENT` | `minecraft:paper` | 1,108.7 coins | 705.2 coins | - | - | - | - | `session-20261225-055051/078-catacombs-mob-drops.json` |
| 744 | Mimic Shard | `MIMIC_SHARD` | `minecraft:player_head` | 1,599,999 coins | 1,100,001 coins | - | - | - | - | `session-20261225-055051/154-9-12-oddities-shards.json` |
| 745 | Miner Zombie Shard | `MINER_ZOMBIE_SHARD` | `minecraft:diamond_block` | 9,328 coins | 7,371.8 coins | - | - | - | - | `session-20261225-055051/147-2-12-oddities-shards.json` |
| 746 | Minion Expander | `MINION_EXPANDER` | `minecraft:command_block` | 68,299 coins | 9,999.9 coins | 1.4k in 71 offers | 21.3k in 220 orders | 9.1k insta-buys in 7d | 4.9k insta-sells in 7d | `session-20261225-055615/019-minion-upgrades-upgrade-slot.json` |
| 747 | Minos Hunter Shard | `MINOS_HUNTER_SHARD` | `minecraft:player_head` | 73,999 coins | 28,098 coins | - | - | - | - | `session-20261225-055051/149-4-12-oddities-shards.json` |
| 748 | Minotaur Shard | `MINOTAUR_SHARD` | `minecraft:player_head` | 63,129 coins | 45,282 coins | - | - | - | - | `session-20261225-055051/152-7-12-oddities-shards.json` |
| 749 | Miria's Coupon | `MIRIAS_COUPON` | `minecraft:name_tag` | 16,841 coins | 16,589 coins | 86.5k in 268 offers | 63.3k in 7 orders | 829.8k insta-buys in 7d | 1.8M insta-sells in 7d | `session-20261225-055615/031-events-coupons.json` |
| 750 | Miria's Prize | `MIRIAS_PRIZE` | `minecraft:paper` | 1,613,157 coins | 1,312,869 coins | - | - | - | - | `session-20261225-055051/127-woods-fishes-torrhus-canyon.json` |
| 751 | Mist Shard | `MIST_SHARD` | `minecraft:player_head` | 24,743 coins | 3,529.9 coins | - | - | - | - | `session-20261225-055051/146-1-12-oddities-shards.json` |
| 752 | Mite Gel | `MITE_GEL` | `minecraft:purple_dye` | 2,244.7 coins | 1,665 coins | - | - | - | - | `session-20261225-055051/075-the-end-draconic-sacrifice.json` |
| 753 | Mite Shard | `MITE_SHARD` | `minecraft:player_head` | 48,929 coins | 10,661 coins | - | - | - | - | `session-20261225-055051/150-5-12-oddities-shards.json` |
| 754 | Mithril | `MITHRIL` | `minecraft:prismarine_crystals` | 19.4 coins | 10.4 coins | - | - | - | - | `session-20261225-055051/044-mining-dwarven-mines.json` |
| 755 | Mithril Infusion | `MITHRIL_INFUSION` | `minecraft:player_head` | 5,099,999 coins | 4,705,909 coins | 479 in 17 offers | 2.7k in 219 orders | 4.8k insta-buys in 7d | 371 insta-sells in 7d | `session-20261225-055615/019-minion-upgrades-upgrade-slot.json` |
| 756 | Mithril Plate | `MITHRIL_PLATE` | `minecraft:paper` | 9,965,696 coins | 9,698,065 coins | - | - | - | - | `session-20261225-055051/045-mining-forge.json` |
| 757 | Mixed Mite Gel | `MIXED_MITE_GEL` | `minecraft:orange_dye` | 750,000 coins | 108,682 coins | 19 in 8 offers | 9.8k in 112 orders | 111 insta-buys in 7d | 53 insta-sells in 7d | `session-20261225-055615/011-1-2-oddities-pet-upgrades.json` |
| 758 | Mochibear Shard | `MOCHIBEAR_SHARD` | `minecraft:player_head` | 52,222 coins | 40,290 coins | - | - | - | - | `session-20261225-055051/149-4-12-oddities-shards.json` |
| 759 | Moil Log | `MOIL_LOG` | `minecraft:paper` | N/A | N/A | No Offers! | No Orders! | - | - | `session-20261225-055615/002-1-4-oddities-reforge-stones.json` |
| 760 | Molten Cube | `MOLTEN_CUBE` | `minecraft:paper` | 16,207 coins | 100.2 coins | 73 in 17 offers | 800 in 4 orders | 60 insta-buys in 7d | 89 insta-sells in 7d | `session-20261225-055615/003-2-4-oddities-reforge-stones.json` |
| 761 | Molten Powder | `MOLTEN_POWDER` | `minecraft:blaze_powder` | 370,068 coins | 353,559 coins | - | - | - | - | `session-20261225-055051/070-slayers-inferno-demonlord.json` |
| 762 | Moltenfish Shard | `MOLTENFISH_SHARD` | `minecraft:player_head` | Loading... | Loading... | - | - | - | - | `session-20261225-055051/156-11-12-oddities-shards.json` |
| 763 | Molthorn Shard | `MOLTHORN_SHARD` | `minecraft:player_head` | 10,624,976 coins | 8,556,827 coins | - | - | - | - | `session-20261225-055051/157-12-12-oddities-shards.json` |
| 764 | Moogma Pelt | `MOOGMA_PELT` | `minecraft:paper` | N/A | 7.1 coins | - | - | - | - | `session-20261225-055051/121-woods-fishes-lava-fishing.json` |
| 765 | Moonflower | `MOONFLOWER` | `minecraft:blue_orchid` | 1.0 coins | 0.1 coins | - | - | - | - | `session-20261225-055051/016-farming-moonflower.json` |
| 766 | Moonglade Jewel | `MOONGLADE_JEWEL` | `minecraft:paper` | 878,550 coins | 434,852 coins | 152 in 21 offers | 3.5k in 103 orders | 1.2k insta-buys in 7d | 177 insta-sells in 7d | `session-20261225-055615/003-2-4-oddities-reforge-stones.json` |
| 767 | Moonstone | `MOONSTONE` | `minecraft:paper` | 1,549,998 coins | 207,028 coins | 394 in 50 offers | 26 in 5 orders | 149 insta-buys in 7d | 3 insta-sells in 7d | `session-20261225-055615/003-2-4-oddities-reforge-stones.json` |
| 768 | Moray Eel Shard | `MORAY_EEL_SHARD` | `minecraft:player_head` | 159,996 coins | 111,111 coins | - | - | - | - | `session-20261225-055051/154-9-12-oddities-shards.json` |
| 769 | Morning Dew | `MORNING_DEW` | `minecraft:paper` | 8,197,887 coins | 5,492,295 coins | 16 in 6 offers | 727 in 91 orders | 269 insta-buys in 7d | 55 insta-sells in 7d | `session-20261225-055615/004-3-4-oddities-reforge-stones.json` |
| 770 | Mosquito Shard | `MOSQUITO_SHARD` | `minecraft:player_head` | 60,000 coins | 50,141 coins | - | - | - | - | `session-20261225-055051/150-5-12-oddities-shards.json` |
| 771 | Mossybit Shard | `MOSSYBIT_SHARD` | `minecraft:player_head` | 74,319 coins | 21,086 coins | - | - | - | - | `session-20261225-055051/148-3-12-oddities-shards.json` |
| 772 | Moth Shard | `MOTH_SHARD` | `minecraft:player_head` | 46,874 coins | 23,993 coins | - | - | - | - | `session-20261225-055051/150-5-12-oddities-shards.json` |
| 773 | Mountain Goat Shard | `MOUNTAIN_GOAT_SHARD` | `minecraft:player_head` | 47,117 coins | 30,235 coins | - | - | - | - | `session-20261225-055051/155-10-12-oddities-shards.json` |
| 774 | Mudworm Shard | `MUDWORM_SHARD` | `minecraft:player_head` | 31,183 coins | 23,646 coins | - | - | - | - | `session-20261225-055051/146-1-12-oddities-shards.json` |
| 775 | Murderwing Shard | `MURDERWING_SHARD` | `minecraft:player_head` | 67,551 coins | 40,883 coins | - | - | - | - | `session-20261225-055051/154-9-12-oddities-shards.json` |
| 776 | Murkbat Shard | `MURKBAT_SHARD` | `minecraft:player_head` | 321,714 coins | 267,800 coins | - | - | - | - | `session-20261225-055051/153-8-12-oddities-shards.json` |
| 777 | Mutant Nether Wart | `MUTANT_NETHER_WART` | `minecraft:paper` | 40,198 coins | 38,044 coins | - | - | - | - | `session-20261225-055051/023-farming-nether-warts.json` |
| 778 | Mutated Blaze Ashes | `MUTATED_BLAZE_ASHES` | `minecraft:paper` | 1,213.2 coins | 200.2 coins | - | - | - | - | `session-20261225-055051/071-crimson-isle-mob-drops.json` |
| 779 | Mycelium | `MYCELIUM` | `minecraft:mycelium` | 22.3 coins | 2.6 coins | - | - | - | - | `session-20261225-055051/087-crimson-isle-mycelium.json` |
| 780 | Mythic Bait | `MYTHIC_BAIT` | `minecraft:paper` | 6,657.5 coins | 2.2 coins | - | - | - | - | `session-20261225-055051/118-2-2-woods-fishes-baits.json` |
| 781 | Mythos Fragment | `MYTHOS_FRAGMENT` | `minecraft:player_head` | 27,448 coins | 23,018 coins | 17.2k in 52 offers | 55.6k in 24 orders | 98k insta-buys in 7d | 203.3k insta-sells in 7d | `session-20261225-055615/033-events-mythological.json` |
| 782 | Naga Shard | `NAGA_SHARD` | `minecraft:player_head` | 210,000 coins | 135,000 coins | - | - | - | - | `session-20261225-055051/156-11-12-oddities-shards.json` |
| 783 | Necromancer's Brooch | `NECROMANCERS_BROOCH` | `minecraft:paper` | 1,998.7 coins | 0.2 coins | 9.5k in 507 offers | 694 in 5 orders | 10k insta-buys in 7d | 12.2k insta-sells in 7d | `session-20261225-055615/003-2-4-oddities-reforge-stones.json` |
| 784 | Nessie Shard | `NESSIE_SHARD` | `minecraft:player_head` | 93,573 coins | 71,307 coins | - | - | - | - | `session-20261225-055051/156-11-12-oddities-shards.json` |
| 785 | Nether Quartz | `NETHER_QUARTZ` | `minecraft:quartz` | 25.6 coins | 3.5 coins | - | - | - | - | `session-20261225-055051/084-crimson-isle-quartz.json` |
| 786 | Nether Star | `NETHER_STAR` | `minecraft:nether_star` | 15,138 coins | 14,157 coins | - | - | - | - | `session-20261225-055051/073-crimson-isle-special.json` |
| 787 | Nether Wart | `NETHER_WART` | `minecraft:nether_wart` | 6.3 coins | 0.2 coins | - | - | - | - | `session-20261225-055051/023-farming-nether-warts.json` |
| 788 | Nether Wart Distillate | `NETHER_WART_DISTILLATE` | `minecraft:paper` | 294,717 coins | 1,500 coins | - | - | - | - | `session-20261225-055051/070-slayers-inferno-demonlord.json` |
| 789 | Netherrack | `NETHERRACK` | `minecraft:netherrack` | 5.9 coins | N/A | - | - | - | - | `session-20261225-055051/083-crimson-isle-netherrack.json` |
| 790 | Newt Shard | `NEWT_SHARD` | `minecraft:player_head` | 67,000 coins | 41,773 coins | - | - | - | - | `session-20261225-055051/147-2-12-oddities-shards.json` |
| 791 | Nightswitch | `NIGHTSWITCH` | `minecraft:player_head` | 98,550 coins | 405.7 coins | 45 in 2 offers | 107k in 50 orders | 85 insta-buys in 7d | 13 insta-sells in 7d | `session-20261225-055615/017-minion-upgrades-fuel.json` |
| 792 | Nilbog Shard | `NILBOG_SHARD` | `minecraft:player_head` | 154,298 coins | 103,006 coins | - | - | - | - | `session-20261225-055051/155-10-12-oddities-shards.json` |
| 793 | Nozzlenose Shard | `NOZZLENOSE_SHARD` | `minecraft:player_head` | 12,568 coins | 4,754.1 coins | - | - | - | - | `session-20261225-055051/153-8-12-oddities-shards.json` |
| 794 | Null Atom | `NULL_ATOM` | `minecraft:paper` | 16,020 coins | 10,001 coins | - | - | - | - | `session-20261225-055051/069-slayers-voidgloom-seraph.json` |
| 795 | Null Blade | `NULL_BLADE` | `minecraft:paper` | 28,899,993 coins | 24,757,013 coins | - | - | - | - | `session-20261225-055051/069-slayers-voidgloom-seraph.json` |
| 796 | Null Edge | `NULL_EDGE` | `minecraft:stick` | 449,988 coins | 322,368 coins | - | - | - | - | `session-20261225-055051/069-slayers-voidgloom-seraph.json` |
| 797 | Null Ovoid | `NULL_OVOID` | `minecraft:paper` | 244,978 coins | 173,442 coins | - | - | - | - | `session-20261225-055051/069-slayers-voidgloom-seraph.json` |
| 798 | Null Sphere | `NULL_SPHERE` | `minecraft:paper` | 749.6 coins | 583.7 coins | - | - | - | - | `session-20261225-055051/069-slayers-voidgloom-seraph.json` |
| 799 | Nurse Shark Tooth | `NURSE_SHARK_TOOTH` | `minecraft:paper` | 5,169.8 coins | 3,150.1 coins | 204.2k in 332 offers | 5.2k in 12 orders | 63.2k insta-buys in 7d | 58.1k insta-sells in 7d | `session-20261225-055615/034-events-fishing-festival.json` |
| 800 | Oak Log | `OAK_LOG` | `minecraft:oak_log` | 34.6 coins | 10.3 coins | - | - | - | - | `session-20261225-055051/093-wood-oak.json` |
| 801 | Oak Minion XII Upgrade Stone | `OAK_MINION_XII_UPGRADE_STONE` | `minecraft:player_head` | 8,464,200 coins | 3,100,003 coins | 442 in 51 offers | 28 in 18 orders | 88 insta-buys in 7d | 6 insta-sells in 7d | `session-20261225-055615/020-minion-upgrades-upgrade-stones.json` |
| 802 | Obsidian | `OBSIDIAN` | `minecraft:obsidian` | 49.7 coins | N/A | - | - | - | - | `session-20261225-055051/035-mining-obsidian.json` |
| 803 | Obsidian Defender Shard | `OBSIDIAN_DEFENDER_SHARD` | `minecraft:obsidian` | 8,977.4 coins | 4,002.9 coins | - | - | - | - | `session-20261225-055051/148-3-12-oddities-shards.json` |
| 804 | Obsidian Tablet | `OBSIDIAN_TABLET` | `minecraft:paper` | 2,802,821 coins | 1,478,333 coins | 899 in 77 offers | 226 in 28 orders | 382 insta-buys in 7d | 42 insta-sells in 7d | `session-20261225-055615/007-oddities-power-stones.json` |
| 805 | Oceandy | `OCEANDY` | `minecraft:paper` | 85,609 coins | 20,015 coins | - | - | - | - | `session-20261225-055051/126-woods-fishes-moonglade-marsh.json` |
| 806 | Old Dragon Fragment | `OLD_DRAGON_FRAGMENT` | `minecraft:paper` | 6,929.8 coins | 5,141.6 coins | - | - | - | - | `session-20261225-055051/074-the-end-dragon-fragments.json` |
| 807 | Old Leather Boot | `OLD_LEATHER_BOOT` | `minecraft:paper` | 126,556 coins | 94,047 coins | - | - | - | - | `session-20261225-055051/125-woods-fishes-backwater-bayou.json` |
| 808 | Omega Enchanted Egg | `OMEGA_ENCHANTED_EGG` | `minecraft:paper` | 43,852 coins | 33,546 coins | - | - | - | - | `session-20261225-055051/020-farming-chicken-feather.json` |
| 809 | One For All 1 | `ONE_FOR_ALL_1` | `minecraft:enchanted_book` | 1,672,562 coins | 1,275,003 coins | - | - | - | - | `session-20261225-055051/144-enchantments-ultimate-enchant.json` |
| 810 | Optical Lens | `OPTICAL_LENS` | `minecraft:paper` | 163,374 coins | 13,756 coins | 2.1k in 403 offers | 10.5k in 78 orders | 1.3k insta-buys in 7d | 813 insta-sells in 7d | `session-20261225-055615/003-2-4-oddities-reforge-stones.json` |
| 811 | Orb of Energy | `ORB_OF_ENERGY` | `minecraft:paper` | 4,932.5 coins | 3,096.3 coins | - | - | - | - | `session-20261225-055051/121-woods-fishes-lava-fishing.json` |
| 812 | Osedax Shard | `OSEDAX_SHARD` | `minecraft:player_head` | 269,040 coins | 220,000 coins | - | - | - | - | `session-20261225-055051/149-4-12-oddities-shards.json` |
| 813 | Overclocker 3000 | `OVERCLOCKER_3000` | `minecraft:paper` | 250,370 coins | 241,740 coins | - | - | - | - | `session-20261225-055051/133-modifiers-item-upgrades.json` |
| 814 | Overflowing Trash Can | `OVERFLOWING_TRASH_CAN` | `minecraft:paper` | 10,722 coins | 3,247.7 coins | 1.1k in 162 offers | 376.7k in 5.2k orders | 2.1k insta-buys in 7d | 14.7k insta-sells in 7d | `session-20261225-055615/002-1-4-oddities-reforge-stones.json` |
| 815 | Overgrown Grass | `OVERGROWN_GRASS` | `minecraft:paper` | 2,132,782 coins | 1,818,208 coins | 838 in 466 offers | 2.3k in 190 orders | 1.8k insta-buys in 7d | 928 insta-sells in 7d | `session-20261225-055615/004-3-4-oddities-reforge-stones.json` |
| 816 | Overpriced Drink | `OVERPRICED_DRINK` | `minecraft:paper` | 2,688,388 coins | 588,198 coins | 6.8k in 664 offers | 111 in 28 orders | 565 insta-buys in 7d | 56 insta-sells in 7d | `session-20261225-055615/004-3-4-oddities-reforge-stones.json` |
| 817 | Oxidizing Substance | `OXIDIZING_SUBSTANCE` | `minecraft:paper` | 90,500 coins | 5,000.6 coins | 13 in 2 offers | 2.9k in 45 orders | 584 insta-buys in 7d | 192 insta-sells in 7d | `session-20261225-055615/002-1-4-oddities-reforge-stones.json` |
| 818 | Packed Ice | `PACKED_ICE` | `minecraft:packed_ice` | 44.8 coins | 4.6 coins | - | - | - | - | `session-20261225-055051/039-mining-ice.json` |
| 819 | Packmaster Shard | `PACKMASTER_SHARD` | `minecraft:player_head` | 3,210,650 coins | 3,000,000 coins | - | - | - | - | `session-20261225-055051/157-12-12-oddities-shards.json` |
| 820 | Packrat Shard | `PACKRAT_SHARD` | `minecraft:player_head` | 1,000,000 coins | 227,668 coins | - | - | - | - | `session-20261225-055051/150-5-12-oddities-shards.json` |
| 821 | Pandarai Shard | `PANDARAI_SHARD` | `minecraft:player_head` | 183,292 coins | 113,615 coins | - | - | - | - | `session-20261225-055051/154-9-12-oddities-shards.json` |
| 822 | Pangolin Shard | `PANGOLIN_SHARD` | `minecraft:player_head` | 56,468 coins | 40,004 coins | - | - | - | - | `session-20261225-055051/153-8-12-oddities-shards.json` |
| 823 | Paragon Shard | `PARAGON_SHARD` | `minecraft:player_head` | 1,396,182 coins | 1,015,496 coins | - | - | - | - | `session-20261225-055051/157-12-12-oddities-shards.json` |
| 824 | Parakeet Shard | `PARAKEET_SHARD` | `minecraft:player_head` | 28,993 coins | 25,002 coins | - | - | - | - | `session-20261225-055051/153-8-12-oddities-shards.json` |
| 825 | Parched Shard | `PARCHED_SHARD` | `minecraft:player_head` | 25,368 coins | 6,312.7 coins | - | - | - | - | `session-20261225-055051/150-5-12-oddities-shards.json` |
| 826 | Party Gift | `PARTY_GIFT` | `minecraft:player_head` | 104,998 coins | 58,850 coins | 20.9k in 22 offers | 38.9k in 34 orders | 16.8k insta-buys in 7d | 6.4k insta-sells in 7d | `session-20261225-055615/028-events-winter.json` |
| 827 | Perfect Plate | `PERFECT_PLATE` | `minecraft:paper` | 41,399,999 coins | 37,441,722 coins | - | - | - | - | `session-20261225-055051/048-mining-glacite-tunnels.json` |
| 828 | Petrified Starfall | `PETRIFIED_STARFALL` | `minecraft:paper` | 1,512,999 coins | 657,447 coins | 909 in 163 offers | 4 in 3 orders | 403 insta-buys in 7d | 66 insta-sells in 7d | `session-20261225-055615/004-3-4-oddities-reforge-stones.json` |
| 829 | Phanflare Shard | `PHANFLARE_SHARD` | `minecraft:player_head` | 56,158 coins | 32,747 coins | - | - | - | - | `session-20261225-055051/146-1-12-oddities-shards.json` |
| 830 | Phanpyre Shard | `PHANPYRE_SHARD` | `minecraft:player_head` | 69,376 coins | 17,029 coins | - | - | - | - | `session-20261225-055051/146-1-12-oddities-shards.json` |
| 831 | Piranha Shard | `PIRANHA_SHARD` | `minecraft:player_head` | 18,364 coins | 13,002 coins | - | - | - | - | `session-20261225-055051/151-6-12-oddities-shards.json` |
| 832 | Pitchin' Koi | `PITCHIN_KOI` | `minecraft:paper` | 120,000 coins | 105.8 coins | 123 in 7 offers | 39.6k in 596 orders | 2.3k insta-buys in 7d | 3.7k insta-sells in 7d | `session-20261225-055615/003-2-4-oddities-reforge-stones.json` |
| 833 | Plasma | `PLASMA` | `minecraft:paper` | 276,113 coins | 256,994 coins | - | - | - | - | `session-20261225-055051/045-mining-forge.json` |
| 834 | Plasma Bucket | `PLASMA_BUCKET` | `minecraft:paper` | 11,100,000 coins | 9,652,405 coins | 1.8k in 245 offers | 1.4k in 162 orders | 3.6k insta-buys in 7d | 2.3k insta-sells in 7d | `session-20261225-055615/017-minion-upgrades-fuel.json` |
| 835 | Pocket Iceberg | `POCKET_ICEBERG` | `minecraft:paper` | 1,849,324 coins | 413,983 coins | 636 in 133 offers | 2.1k in 120 orders | 605 insta-buys in 7d | 144 insta-sells in 7d | `session-20261225-055615/003-2-4-oddities-reforge-stones.json` |
| 836 | Pocket-sized Igloo | `POCKET_SIZED_IGLOO` | `minecraft:player_head` | 9,775,481 coins | 4,437,003 coins | 19 in 10 offers | 223 in 50 orders | 227 insta-buys in 7d | 54 insta-sells in 7d | `session-20261225-055615/012-2-2-oddities-pet-upgrades.json` |
| 837 | Poison Sample | `POISON_SAMPLE` | `minecraft:paper` | 341,419 coins | 272,810 coins | - | - | - | - | `session-20261225-055051/059-combat-slimes.json` |
| 838 | Poisonous Potato | `POISONOUS_POTATO` | `minecraft:poisonous_potato` | 39.6 coins | 1.0 coins | - | - | - | - | `session-20261225-055051/008-farming-potato.json` |
| 839 | Polaris Shard | `POLARIS_SHARD` | `minecraft:player_head` | 7,600.5 coins | 3,002 coins | - | - | - | - | `session-20261225-055051/149-4-12-oddities-shards.json` |
| 840 | Polarvoid Book | `POLARVOID_BOOK` | `minecraft:book` | 3,400,000 coins | 2,281,509 coins | - | - | - | - | `session-20261225-055051/137-modifiers-book-modifiers.json` |
| 841 | Polished Pumpkin | `POLISHED_PUMPKIN` | `minecraft:paper` | 77,389 coins | 75,001 coins | - | - | - | - | `session-20261225-055051/009-farming-pumpkin.json` |
| 842 | Pollendart Shard | `POLLENDART_SHARD` | `minecraft:player_head` | 6,569.5 coins | 4,950 coins | - | - | - | - | `session-20261225-055051/147-2-12-oddities-shards.json` |
| 843 | Poppy | `POPPY` | `minecraft:poppy` | 1,585.7 coins | 105.1 coins | - | - | - | - | `session-20261225-055051/107-woods-fishes-flowers.json` |
| 844 | Potato | `POTATO` | `minecraft:potato` | 8.4 coins | 1.1 coins | - | - | - | - | `session-20261225-055051/008-farming-potato.json` |
| 845 | Potato Spreading | `POTATO_SPREADING` | `minecraft:player_head` | 251,994 coins | 216,853 coins | 1.6k in 108 offers | 35.7k in 1.5k orders | 1.2k insta-buys in 7d | 1.7k insta-sells in 7d | `session-20261225-055615/019-minion-upgrades-upgrade-slot.json` |
| 846 | Power Dragon Shard | `POWER_DRAGON_SHARD` | `minecraft:player_head` | 571,277 coins | 514,205 coins | - | - | - | - | `session-20261225-055051/156-11-12-oddities-shards.json` |
| 847 | Praying Mantis Shard | `PRAYING_MANTIS_SHARD` | `minecraft:player_head` | 32,741 coins | 10,918 coins | - | - | - | - | `session-20261225-055051/148-3-12-oddities-shards.json` |
| 848 | Precious Pearl | `PRECIOUS_PEARL` | `minecraft:paper` | 504,983 coins | 403,104 coins | 1.5k in 591 offers | 63.4k in 1.9k orders | 1.6k insta-buys in 7d | 4.7k insta-sells in 7d | `session-20261225-055615/007-oddities-power-stones.json` |
| 849 | Precursor Apparatus | `PRECURSOR_APPARATUS` | `minecraft:paper` | 329,999 coins | 315,845 coins | - | - | - | - | `session-20261225-055051/046-mining-crystal-hollows.json` |
| 850 | Precursor Gear | `PRECURSOR_GEAR` | `minecraft:paper` | 411,777 coins | 375,207 coins | 32.5k in 4.4k offers | 29.3k in 678 orders | 30.9k insta-buys in 7d | 32.7k insta-sells in 7d | `session-20261225-055615/004-3-4-oddities-reforge-stones.json` |
| 851 | Premium Flesh | `PREMIUM_FLESH` | `minecraft:paper` | 0.1 coins | N/A | 14 in 11 offers | No Orders! | 760 insta-buys in 7d | - | `session-20261225-055615/002-1-4-oddities-reforge-stones.json` |
| 852 | Presumed Gallon of Red Paint | `PRESUMED_GALLON_OF_RED_PAINT` | `minecraft:paper` | 2,299,990 coins | 287,129 coins | 1.2k in 94 offers | 4.5k in 103 orders | 302 insta-buys in 7d | 54 insta-sells in 7d | `session-20261225-055615/003-2-4-oddities-reforge-stones.json` |
| 853 | Prickly Creeper | `PRICKLY_CREEPER` | `minecraft:player_head` | 3,999,988 coins | 2,801,575 coins | - | - | - | - | `session-20261225-055051/133-modifiers-item-upgrades.json` |
| 854 | Prime Lushlilac Bonbon | `PRIME_LUSHLILAC_BONBON` | `minecraft:paper` | 58,408 coins | 9,038.5 coins | - | - | - | - | `session-20261225-055051/126-woods-fishes-moonglade-marsh.json` |
| 855 | Primordial Shard | `PRIMORDIAL_SHARD` | `minecraft:player_head` | 884,572 coins | 689,867 coins | - | - | - | - | `session-20261225-055051/157-12-12-oddities-shards.json` |
| 856 | Prince Shard | `PRINCE_SHARD` | `minecraft:player_head` | 251,983 coins | 161,901 coins | - | - | - | - | `session-20261225-055051/154-9-12-oddities-shards.json` |
| 857 | Prismarine Crystals | `PRISMARINE_CRYSTALS` | `minecraft:prismarine_crystals` | 13.0 coins | 0.2 coins | - | - | - | - | `session-20261225-055051/109-woods-fishes-prismarine.json` |
| 858 | Prismarine Shard | `PRISMARINE_SHARD` | `minecraft:prismarine_shard` | 4.0 coins | 0.3 coins | - | - | - | - | `session-20261225-055051/109-woods-fishes-prismarine.json` |
| 859 | Prosecute 6 | `PROSECUTE_6` | `minecraft:enchanted_book` | 99,905,562 coins | 95,455,628 coins | - | - | - | - | `session-20261225-055051/142-3-4-enchantments-normal-enc.json` |
| 860 | Protector Dragon Fragment | `PROTECTOR_DRAGON_FRAGMENT` | `minecraft:paper` | 8,481.8 coins | 4,362.1 coins | - | - | - | - | `session-20261225-055051/074-the-end-dragon-fragments.json` |
| 861 | Puck Shard | `PUCK_SHARD` | `minecraft:player_head` | 15,855 coins | 12,322 coins | - | - | - | - | `session-20261225-055051/153-8-12-oddities-shards.json` |
| 862 | Pufferfish | `PUFFERFISH` | `minecraft:pufferfish` | 193.6 coins | 54.3 coins | - | - | - | - | `session-20261225-055051/106-fish-pufferfish.json` |
| 863 | Pumpkin | `PUMPKIN` | `minecraft:carved_pumpkin` | 4.9 coins | 0.6 coins | - | - | - | - | `session-20261225-055051/009-farming-pumpkin.json` |
| 864 | Pumpkin Guts | `PUMPKIN_GUTS` | `minecraft:paper` | 562,221 coins | 450,004 coins | 31.5k in 171 offers | 32.7k in 166 orders | 24.2k insta-buys in 7d | 25.1k insta-sells in 7d | `session-20261225-055615/026-events-spooky.json` |
| 865 | Pure Mithril | `PURE_MITHRIL` | `minecraft:paper` | 3,780,052 coins | 1,300,001 coins | 594 in 169 offers | 62 in 15 orders | 80 insta-buys in 7d | 52 insta-sells in 7d | `session-20261225-055615/004-3-4-oddities-reforge-stones.json` |
| 866 | Pure Mithril Gem | `PURE_MITHRIL_GEM` | `minecraft:player_head` | 1,338,911 coins | 965,353 coins | 234 in 66 offers | 1.3k in 181 orders | 1.4k insta-buys in 7d | 690 insta-sells in 7d | `session-20261225-055615/011-1-2-oddities-pet-upgrades.json` |
| 867 | Purple Candy | `PURPLE_CANDY` | `minecraft:paper` | 12,685 coins | 11,724 coins | 898k in 887 offers | 183.8k in 21 orders | 2.2M insta-buys in 7d | 4.1M insta-sells in 7d | `session-20261225-055615/026-events-spooky.json` |
| 868 | Purple Jerry Box | `PURPLE_JERRY_BOX` | `minecraft:player_head` | 362,168 coins | 50,003 coins | 18k in 69 offers | 135.4k in 77 orders | 5.2k insta-buys in 7d | 3.1k insta-sells in 7d | `session-20261225-055615/035-events-jerry-boxes.json` |
| 869 | Pyroclasm 6 | `PYROCLASM_6` | `minecraft:enchanted_book` | 8,484,843 coins | 5,278,367 coins | - | - | - | - | `session-20261225-055051/142-3-4-enchantments-normal-enc.json` |
| 870 | Pyroclastic Scale | `PYROCLASTIC_SCALE` | `minecraft:paper` | 110.0 coins | 20.3 coins | - | - | - | - | `session-20261225-055051/121-woods-fishes-lava-fishing.json` |
| 871 | Python Shard | `PYTHON_SHARD` | `minecraft:player_head` | 144,771 coins | 109,602 coins | - | - | - | - | `session-20261225-055051/151-6-12-oddities-shards.json` |
| 872 | Quake Shard | `QUAKE_SHARD` | `minecraft:player_head` | 69,662 coins | 40,439 coins | - | - | - | - | `session-20261225-055051/148-3-12-oddities-shards.json` |
| 873 | Quartzfang Shard | `QUARTZFANG_SHARD` | `minecraft:player_head` | 219,990 coins | 113,492 coins | - | - | - | - | `session-20261225-055051/151-6-12-oddities-shards.json` |
| 874 | Queen Ant Shard | `QUEEN_ANT_SHARD` | `minecraft:player_head` | 74,041 coins | 51,337 coins | - | - | - | - | `session-20261225-055051/150-5-12-oddities-shards.json` |
| 875 | Queen Bee Shard | `QUEEN_BEE_SHARD` | `minecraft:player_head` | 572,851 coins | 522,710 coins | - | - | - | - | `session-20261225-055051/155-10-12-oddities-shards.json` |
| 876 | Queen Snake Shard | `QUEEN_SNAKE_SHARD` | `minecraft:player_head` | 1,938,145 coins | 1,524,208 coins | - | - | - | - | `session-20261225-055051/157-12-12-oddities-shards.json` |
| 877 | Rabbit Cat Shard | `RABBIT_CAT_SHARD` | `minecraft:player_head` | 232,638 coins | 196,184 coins | - | - | - | - | `session-20261225-055051/150-5-12-oddities-shards.json` |
| 878 | Rabbit Godfather Shard | `RABBIT_GODFATHER_SHARD` | `minecraft:player_head` | 753,274 coins | 630,278 coins | - | - | - | - | `session-20261225-055051/156-11-12-oddities-shards.json` |
| 879 | Rabbit Godmother Shard | `RABBIT_GODMOTHER_SHARD` | `minecraft:player_head` | 602,681 coins | 479,670 coins | - | - | - | - | `session-20261225-055051/155-10-12-oddities-shards.json` |
| 880 | Rabbit Hide | `RABBIT_HIDE` | `minecraft:rabbit_hide` | 11.9 coins | 0.3 coins | - | - | - | - | `session-20261225-055051/022-farming-rabbit.json` |
| 881 | Rabbit Mafioso Shard | `RABBIT_MAFIOSO_SHARD` | `minecraft:player_head` | 135,007 coins | 90,006 coins | - | - | - | - | `session-20261225-055051/146-1-12-oddities-shards.json` |
| 882 | Rabbit Neighbor Shard | `RABBIT_NEIGHBOR_SHARD` | `minecraft:player_head` | 649,999 coins | 547,157 coins | - | - | - | - | `session-20261225-055051/153-8-12-oddities-shards.json` |
| 883 | Rabbit's Foot | `RABBITS_FOOT` | `minecraft:rabbit_foot` | 3.8 coins | 0.2 coins | - | - | - | - | `session-20261225-055051/022-farming-rabbit.json` |
| 884 | Radioactive Vial | `RADIOACTIVE_VIAL` | `minecraft:player_head` | 16,280,369 coins | 14,380,995 coins | 16 in 13 offers | 55 in 20 orders | 306 insta-buys in 7d | 150 insta-sells in 7d | `session-20261225-055615/011-1-2-oddities-pet-upgrades.json` |
| 885 | Rain Slime Shard | `RAIN_SLIME_SHARD` | `minecraft:player_head` | 14,900 coins | 3,256.7 coins | - | - | - | - | `session-20261225-055051/148-3-12-oddities-shards.json` |
| 886 | Rainbow Feather | `RAINBOW_FEATHER` | `minecraft:paper` | 1,800,999 coins | 1,265,687 coins | 132 in 35 offers | 15.5k in 396 orders | 2.2k insta-buys in 7d | 1.2k insta-sells in 7d | `session-20261225-055615/012-2-2-oddities-pet-upgrades.json` |
| 887 | Rana Shard | `RANA_SHARD` | `minecraft:player_head` | 69,966 coins | 10,006 coins | - | - | - | - | `session-20261225-055051/149-4-12-oddities-shards.json` |
| 888 | Rare Bait | `RARE_BAIT` | `minecraft:paper` | 322.7 coins | 2.8 coins | - | - | - | - | `session-20261225-055051/118-2-2-woods-fishes-baits.json` |
| 889 | Rare Diamond | `RARE_DIAMOND` | `minecraft:paper` | 114.6 coins | N/A | 895 in 133 offers | No Orders! | 540 insta-buys in 7d | - | `session-20261225-055615/003-2-4-oddities-reforge-stones.json` |
| 890 | Rat Shard | `RAT_SHARD` | `minecraft:player_head` | 42,724 coins | 25,555 coins | - | - | - | - | `session-20261225-055051/150-5-12-oddities-shards.json` |
| 891 | Raw Beef | `RAW_BEEF` | `minecraft:beef` | 29.2 coins | 0.6 coins | - | - | - | - | `session-20261225-055051/018-farming-leather-beef.json` |
| 892 | Raw Chicken | `RAW_CHICKEN` | `minecraft:chicken` | 24.9 coins | 4.0 coins | - | - | - | - | `session-20261225-055051/020-farming-chicken-feather.json` |
| 893 | Raw Cod | `RAW_COD` | `minecraft:cod` | 12.8 coins | 1.0 coins | - | - | - | - | `session-20261225-055051/103-fish-cod.json` |
| 894 | Raw Mutton | `RAW_MUTTON` | `minecraft:mutton` | 75.0 coins | 20.0 coins | - | - | - | - | `session-20261225-055051/021-farming-mutton-wool.json` |
| 895 | Raw Porkchop | `RAW_PORKCHOP` | `minecraft:porkchop` | 5.4 coins | 1.2 coins | - | - | - | - | `session-20261225-055051/019-farming-pork.json` |
| 896 | Raw Rabbit | `RAW_RABBIT` | `minecraft:rabbit` | 120.0 coins | 12.6 coins | - | - | - | - | `session-20261225-055051/022-farming-rabbit.json` |
| 897 | Raw Salmon | `RAW_SALMON` | `minecraft:salmon` | 79.0 coins | 7.9 coins | - | - | - | - | `session-20261225-055051/104-fish-salmon.json` |
| 898 | Raw Soulflow | `RAW_SOULFLOW` | `minecraft:paper` | 500.0 coins | 194.4 coins | - | - | - | - | `session-20261225-055051/069-slayers-voidgloom-seraph.json` |
| 899 | Re-heated Gummy Polar Bear | `RE_HEATED_GUMMY_POLAR_BEAR` | `minecraft:player_head` | 782,398 coins | 710,001 coins | 2.4k in 16 offers | 3.7k in 108 orders | 39.4k insta-buys in 7d | 4.9k insta-sells in 7d | `session-20261225-055615/021-minion-upgrades-inferno-minion.json` |
| 900 | Reaper Pepper | `REAPER_PEPPER` | `minecraft:player_head` | 19,957,999 coins | 18,500,007 coins | 303 in 204 offers | 1.8k in 536 orders | 583 insta-buys in 7d | 153 insta-sells in 7d | `session-20261225-055615/021-minion-upgrades-inferno-minion.json` |
| 901 | Recombobulator 3000 | `RECOMBOBULATOR_3000` | `minecraft:player_head` | 10,237,182 coins | 10,000,001 coins | - | - | - | - | `session-20261225-055051/133-modifiers-item-upgrades.json` |
| 902 | Red Gift | `RED_GIFT` | `minecraft:player_head` | 19,442 coins | 18,192 coins | 78.7k in 79 offers | 1.2M in 202 orders | 1.1M insta-buys in 7d | 1.5M insta-sells in 7d | `session-20261225-055615/028-events-winter.json` |
| 903 | Red Goblin Egg | `RED_GOBLIN_EGG` | `minecraft:paper` | 25,009 coins | 23,849 coins | - | - | - | - | `session-20261225-055051/043-mining-goblin-eggs.json` |
| 904 | Red Mushroom | `RED_MUSHROOM` | `minecraft:red_mushroom` | 4.3 coins | 0.5 coins | - | - | - | - | `session-20261225-055051/011-farming-mushrooms.json` |
| 905 | Red Mushroom Block | `RED_MUSHROOM_BLOCK` | `minecraft:red_mushroom_block` | 449.6 coins | 0.6 coins | - | - | - | - | `session-20261225-055051/011-farming-mushrooms.json` |
| 906 | Red Nose | `RED_NOSE` | `minecraft:paper` | 165.3 coins | 0.1 coins | 919 in 161 offers | 169 in 1 order | 87 insta-buys in 7d | 1.2k insta-sells in 7d | `session-20261225-055615/003-2-4-oddities-reforge-stones.json` |
| 907 | Red Panda Shard | `RED_PANDA_SHARD` | `minecraft:player_head` | 294,096 coins | 241,002 coins | - | - | - | - | `session-20261225-055051/150-5-12-oddities-shards.json` |
| 908 | Red Sand | `RED_SAND` | `minecraft:red_sand` | 13.0 coins | 1.3 coins | - | - | - | - | `session-20261225-055051/085-crimson-isle-red-sand.json` |
| 909 | Red Scarf | `RED_SCARF` | `minecraft:paper` | 409,162 coins | 250,001 coins | 1.6k in 470 offers | 834 in 19 orders | 1.6k insta-buys in 7d | 1.3k insta-sells in 7d | `session-20261225-055615/003-2-4-oddities-reforge-stones.json` |
| 910 | Redstone Dust | `REDSTONE_DUST` | `minecraft:redstone` | 7.2 coins | 0.1 coins | - | - | - | - | `session-20261225-055051/034-mining-redstone.json` |
| 911 | Refined Bottle of Jyrre | `REFINED_BOTTLE_OF_JYRRE` | `minecraft:potion` | 960,895 coins | 607,235 coins | 115 in 29 offers | 5.3k in 173 orders | 1.2k insta-buys in 7d | 368 insta-sells in 7d | `session-20261225-055615/028-events-winter.json` |
| 912 | Refined Dark Cacao Truffle | `REFINED_DARK_CACAO_TRUFFLE` | `minecraft:player_head` | 292,911 coins | 177,429 coins | 971 in 209 offers | 642 in 28 orders | 1.2k insta-buys in 7d | 516 insta-sells in 7d | `session-20261225-055615/037-events-hoppity-s-hunt.json` |
| 913 | Refined Diamond | `REFINED_DIAMOND` | `minecraft:paper` | 999,502 coins | 964,694 coins | - | - | - | - | `session-20261225-055051/031-mining-diamond.json` |
| 914 | Refined Mineral | `REFINED_MINERAL` | `minecraft:paper` | 106,073 coins | 101,256 coins | 232.4k in 734 offers | 27.9k in 49 orders | 248.5k insta-buys in 7d | 695.2k insta-sells in 7d | `session-20261225-055615/029-events-minerals.json` |
| 915 | Refined Mithril | `REFINED_MITHRIL` | `minecraft:paper` | 900,000 coins | 878,447 coins | - | - | - | - | `session-20261225-055051/044-mining-dwarven-mines.json` |
| 916 | Refined Titanium | `REFINED_TITANIUM` | `minecraft:paper` | 897,657 coins | 870,598 coins | - | - | - | - | `session-20261225-055051/044-mining-dwarven-mines.json` |
| 917 | Refined Tungsten | `REFINED_TUNGSTEN` | `minecraft:paper` | 2,783,926 coins | 2,727,250 coins | - | - | - | - | `session-20261225-055051/048-mining-glacite-tunnels.json` |
| 918 | Refined Umber | `REFINED_UMBER` | `minecraft:paper` | 2,930,829 coins | 2,851,998 coins | - | - | - | - | `session-20261225-055051/048-mining-glacite-tunnels.json` |
| 919 | Reinforced Netting | `REINFORCED_NETTING` | `minecraft:paper` | 43,437,928 coins | 29,379,278 coins | - | - | - | - | `session-20261225-055051/127-woods-fishes-torrhus-canyon.json` |
| 920 | Rekindled Ember Fragment | `REKINDLED_EMBER_FRAGMENT` | `minecraft:paper` | 72,986 coins | 54,005 coins | - | - | - | - | `session-20261225-055051/072-crimson-isle-mini-bosses.json` |
| 921 | Replenish 1 | `REPLENISH_1` | `minecraft:enchanted_book` | 587,530 coins | 409,112 coins | - | - | - | - | `session-20261225-055051/142-3-4-enchantments-normal-enc.json` |
| 922 | Respiration 4 | `RESPIRATION_4` | `minecraft:enchanted_book` | 4,499,998 coins | 3,282,024 coins | - | - | - | - | `session-20261225-055051/142-3-4-enchantments-normal-enc.json` |
| 923 | Revenant Catalyst | `REVENANT_CATALYST` | `minecraft:paper` | 18,306 coins | 8,519.1 coins | - | - | - | - | `session-20261225-055051/066-slayers-revenant-horror.json` |
| 924 | Revenant Flesh | `REVENANT_FLESH` | `minecraft:rotten_flesh` | 19.0 coins | 15.7 coins | - | - | - | - | `session-20261225-055051/066-slayers-revenant-horror.json` |
| 925 | Revenant Fragment | `REVENANT_FRAGMENT` | `minecraft:paper` | 1,217,607 coins | 763,859 coins | 862 in 44 offers | 472 in 15 orders | 6.6k insta-buys in 7d | 4.1k insta-sells in 7d | `session-20261225-055615/044-oddities-upgrade-fragments.json` |
| 926 | Revenant Minion XII Upgrade Stone | `REVENANT_MINION_XII_UPGRADE_STONE` | `minecraft:player_head` | 6,499,999 coins | 1,000,001 coins | 206 in 34 offers | 967 in 28 orders | 44 insta-buys in 7d | 5 insta-sells in 7d | `session-20261225-055615/020-minion-upgrades-upgrade-stones.json` |
| 927 | Revenant Shard | `REVENANT_SHARD` | `minecraft:player_head` | 33,434 coins | 18,344 coins | - | - | - | - | `session-20261225-055051/151-6-12-oddities-shards.json` |
| 928 | Revenant Viscera | `REVENANT_VISCERA` | `minecraft:cooked_porkchop` | 37,172 coins | 34,507 coins | - | - | - | - | `session-20261225-055051/066-slayers-revenant-horror.json` |
| 929 | Ritual Residue | `RITUAL_RESIDUE` | `minecraft:paper` | 1,379,138 coins | 1,177,106 coins | - | - | - | - | `session-20261225-055051/075-the-end-draconic-sacrifice.json` |
| 930 | Robotron Reflector | `ROBOTRON_REFLECTOR` | `minecraft:paper` | 44,943 coins | 41,274 coins | - | - | - | - | `session-20261225-055051/046-mining-crystal-hollows.json` |
| 931 | Rock Candy | `ROCK_CANDY` | `minecraft:paper` | 134,999 coins | 33,509 coins | 541 in 9 offers | 10.1k in 209 orders | 4k insta-buys in 7d | 3.9k insta-sells in 7d | `session-20261225-055615/007-oddities-power-stones.json` |
| 932 | Rockmite Shard | `ROCKMITE_SHARD` | `minecraft:player_head` | 16,691 coins | 7,799.1 coins | - | - | - | - | `session-20261225-055051/153-8-12-oddities-shards.json` |
| 933 | Rotten Flesh | `ROTTEN_FLESH` | `minecraft:rotten_flesh` | 6.0 coins | 0.7 coins | - | - | - | - | `session-20261225-055051/051-combat-rotten-flesh.json` |
| 934 | Royal Jelly | `ROYAL_JELLY` | `minecraft:player_head` | 18,000,000 coins | 9,577,977 coins | 15 in 8 offers | 567 in 124 orders | 39 insta-buys in 7d | 6 insta-sells in 7d | `session-20261225-055615/011-1-2-oddities-pet-upgrades.json` |
| 935 | Ruby Veilshroom | `RUBY_VEILSHROOM` | `minecraft:paper` | 97.0 coins | 20.7 coins | - | - | - | - | `session-20261225-055051/127-woods-fishes-torrhus-canyon.json` |
| 936 | Rusty Anchor | `RUSTY_ANCHOR` | `minecraft:paper` | 17,199,998 coins | 4,579,361 coins | 6 in 5 offers | 145 in 77 orders | 8 insta-buys in 7d | 0 insta-sells in 7d | `session-20261225-055615/003-2-4-oddities-reforge-stones.json` |
| 937 | Rusty Coin | `RUSTY_COIN` | `minecraft:paper` | 32,354 coins | 30,101 coins | - | - | - | - | `session-20261225-055051/125-woods-fishes-backwater-bayou.json` |
| 938 | Sadan's Brooch | `SADANS_BROOCH` | `minecraft:paper` | 99,999 coins | 1,002 coins | 854 in 126 offers | 6k in 35 orders | 208 insta-buys in 7d | 195 insta-sells in 7d | `session-20261225-055615/004-3-4-oddities-reforge-stones.json` |
| 939 | Safari Essence | `SAFARI_ESSENCE` | `minecraft:player_head` | 2,312.6 coins | 2,102.6 coins | 14.9M in 901 offers | 509.6k in 16 orders | 19.8M insta-buys in 7d | 10.7M insta-sells in 7d | `session-20261225-055615/023-oddities-essence.json` |
| 940 | Salamander Shard | `SALAMANDER_SHARD` | `minecraft:player_head` | 48,968 coins | 30,014 coins | - | - | - | - | `session-20261225-055051/148-3-12-oddities-shards.json` |
| 941 | Salmon Shard | `SALMON_SHARD` | `minecraft:player_head` | 3,451.1 coins | 2,485 coins | - | - | - | - | `session-20261225-055051/148-3-12-oddities-shards.json` |
| 942 | Salt Cube | `SALT_CUBE` | `minecraft:paper` | 99,999 coins | 1,201.2 coins | 1k in 90 offers | 2.7k in 29 orders | 268 insta-buys in 7d | 81 insta-sells in 7d | `session-20261225-055615/002-1-4-oddities-reforge-stones.json` |
| 943 | Salted Sunflower Seeds | `SALTED_SUNFLOWER_SEEDS` | `minecraft:paper` | 145,945 coins | 101,791 coins | 53.3k in 235 offers | 3.4k in 11 orders | 24.2k insta-buys in 7d | 18.7k insta-sells in 7d | `session-20261225-055615/038-events-feast.json` |
| 944 | Sand | `SAND` | `minecraft:sand` | 39.2 coins | 6.5 coins | - | - | - | - | `session-20261225-055051/038-mining-sand.json` |
| 945 | Scarf Fragment | `SCARF_FRAGMENT` | `minecraft:poppy` | 12,666 coins | 9,164.4 coins | 16.2k in 65 offers | 19.8k in 8 orders | 12.9k insta-buys in 7d | 40.6k insta-sells in 7d | `session-20261225-055615/044-oddities-upgrade-fragments.json` |
| 946 | Scarf Shard | `SCARF_SHARD` | `minecraft:player_head` | 584,892 coins | 300,001 coins | - | - | - | - | `session-20261225-055051/155-10-12-oddities-shards.json` |
| 947 | Scatha Shard | `SCATHA_SHARD` | `minecraft:player_head` | 19,314 coins | 12,535 coins | - | - | - | - | `session-20261225-055051/155-10-12-oddities-shards.json` |
| 948 | Scorched Books | `SCORCHED_BOOKS` | `minecraft:paper` | 174,400 coins | 6,016.2 coins | 3.8k in 314 offers | 27.9k in 244 orders | 7.6k insta-buys in 7d | 11.1k insta-sells in 7d | `session-20261225-055615/007-oddities-power-stones.json` |
| 949 | Scorched Crab Stick | `SCORCHED_CRAB_STICK` | `minecraft:paper` | 53,256 coins | 37,694 coins | - | - | - | - | `session-20261225-055051/119-woods-fishes-mob-drops.json` |
| 950 | Scorched Topaz | `SCORCHED_TOPAZ` | `minecraft:paper` | 3,981,196 coins | 2,590,374 coins | 15 in 3 offers | 599 in 29 orders | 257 insta-buys in 7d | 41 insta-sells in 7d | `session-20261225-055615/004-3-4-oddities-reforge-stones.json` |
| 951 | Scrappy Shard | `SCRAPPY_SHARD` | `minecraft:player_head` | 27,270 coins | 6,401.8 coins | - | - | - | - | `session-20261225-055051/153-8-12-oddities-shards.json` |
| 952 | Scuttler Shell | `SCUTTLER_SHELL` | `minecraft:player_head` | 17,206,553 coins | 10,422,616 coins | 23 in 17 offers | 727 in 338 orders | 149 insta-buys in 7d | 44 insta-sells in 7d | `session-20261225-055615/011-1-2-oddities-pet-upgrades.json` |
| 953 | Sea Brine | `SEA_BRINE` | `minecraft:paper` | 1,544.8 coins | 1,100.4 coins | - | - | - | - | `session-20261225-055051/127-woods-fishes-torrhus-canyon.json` |
| 954 | Sea Lumies | `SEA_LUMIES` | `minecraft:paper` | 418.5 coins | 160.8 coins | - | - | - | - | `session-20261225-055051/126-woods-fishes-moonglade-marsh.json` |
| 955 | Sea Serpent Shard | `SEA_SERPENT_SHARD` | `minecraft:player_head` | 169,100 coins | 89,001 coins | - | - | - | - | `session-20261225-055051/155-10-12-oddities-shards.json` |
| 956 | Sea Witch Shard | `SEA_WITCH_SHARD` | `minecraft:player_head` | 175,000 coins | 48,948 coins | - | - | - | - | `session-20261225-055051/148-3-12-oddities-shards.json` |
| 957 | Seagull Shard | `SEAGULL_SHARD` | `minecraft:player_head` | 221,996 coins | 150,006 coins | - | - | - | - | `session-20261225-055051/148-3-12-oddities-shards.json` |
| 958 | Seared Escargot | `SEARED_ESCARGOT` | `minecraft:paper` | 83,448 coins | 69,506 coins | - | - | - | - | `session-20261225-055051/119-woods-fishes-mob-drops.json` |
| 959 | Searing Stone | `SEARING_STONE` | `minecraft:paper` | 399,990 coins | 129,827 coins | 9.8k in 435 offers | 4 in 1 order | 8.9k insta-buys in 7d | 217 insta-sells in 7d | `session-20261225-055615/003-2-4-oddities-reforge-stones.json` |
| 960 | Seashine Shard | `SEASHINE_SHARD` | `minecraft:player_head` | 116,200 coins | 88,815 coins | - | - | - | - | `session-20261225-055051/151-6-12-oddities-shards.json` |
| 961 | Second Master Star | `SECOND_MASTER_STAR` | `minecraft:player_head` | 18,953,323 coins | 17,929,212 coins | - | - | - | - | `session-20261225-055051/136-modifiers-master-stars.json` |
| 962 | Seeds | `SEEDS` | `minecraft:wheat_seeds` | 13.5 coins | 0.3 coins | 7.5M in 186 offers | 1.5M in 22 orders | 14.1M insta-buys in 7d | 79.4M insta-sells in 7d | `session-20261225-055051/006-farming-wheat-seeds.json` |
| 963 | Seer Shard | `SEER_SHARD` | `minecraft:player_head` | 15,656 coins | 7,277.2 coins | - | - | - | - | `session-20261225-055051/148-3-12-oddities-shards.json` |
| 964 | Sepialot Shard | `SEPIALOT_SHARD` | `minecraft:player_head` | 34,197 coins | 29,118 coins | - | - | - | - | `session-20261225-055051/149-4-12-oddities-shards.json` |
| 965 | Shadow Warp | `SHADOW_WARP` | `minecraft:paper` | 178,799,998 coins | 170,000,000 coins | - | - | - | - | `session-20261225-055051/135-modifiers-ability-scrolls.json` |
| 966 | Shark Bait | `SHARK_BAIT` | `minecraft:paper` | 6.0 coins | 0.9 coins | - | - | - | - | `session-20261225-055051/117-1-2-woods-fishes-baits.json` |
| 967 | Shark Fin | `SHARK_FIN` | `minecraft:paper` | 208.2 coins | 122.1 coins | 3.4M in 896 offers | 962.7k in 23 orders | 41k insta-buys in 7d | 2.4M insta-sells in 7d | `session-20261225-055615/034-events-fishing-festival.json` |
| 968 | Shark Water Orb | `SHARK_WATER_ORB` | `minecraft:paper` | 7,304,973 coins | 2,825,605 coins | - | - | - | - | `session-20261225-055051/122-woods-fishes-water-orbs.json` |
| 969 | Shellwise Shard | `SHELLWISE_SHARD` | `minecraft:player_head` | 29,834 coins | 28,343 coins | - | - | - | - | `session-20261225-055051/154-9-12-oddities-shards.json` |
| 970 | Shiny Prism | `SHINY_PRISM` | `minecraft:paper` | 404,371 coins | 187,065 coins | 6k in 357 offers | 66 in 6 orders | 1.8k insta-buys in 7d | 80 insta-sells in 7d | `session-20261225-055615/003-2-4-oddities-reforge-stones.json` |
| 971 | Shinyfish Shard | `SHINYFISH_SHARD` | `minecraft:player_head` | 110,999 coins | 85,310 coins | - | - | - | - | `session-20261225-055051/156-11-12-oddities-shards.json` |
| 972 | Shrieky Tiki Shard | `SHRIEKY_TIKI_SHARD` | `minecraft:player_head` | 95,999 coins | 56,022 coins | - | - | - | - | `session-20261225-055051/150-5-12-oddities-shards.json` |
| 973 | Shriveled Cornea | `SHRIVELED_CORNEA` | `minecraft:paper` | 75,591,305 coins | 50,223,260 coins | 198 in 113 offers | 435 in 34 orders | 336 insta-buys in 7d | 31 insta-sells in 7d | `session-20261225-055615/005-4-4-oddities-reforge-stones.json` |
| 974 | Shuddersquid Shard | `SHUDDERSQUID_SHARD` | `minecraft:player_head` | 4,556.6 coins | 1,883.8 coins | - | - | - | - | `session-20261225-055051/149-4-12-oddities-shards.json` |
| 975 | Shyworm Shard | `SHYWORM_SHARD` | `minecraft:player_head` | 9,303.7 coins | 4,104.7 coins | - | - | - | - | `session-20261225-055051/147-2-12-oddities-shards.json` |
| 976 | Signal Enhancer | `SIGNAL_ENHANCER` | `minecraft:paper` | 13,607 coins | 1,094.3 coins | - | - | - | - | `session-20261225-055051/126-woods-fishes-moonglade-marsh.json` |
| 977 | Silentdepth Shard | `SILENTDEPTH_SHARD` | `minecraft:player_head` | 171,324 coins | 83,401 coins | - | - | - | - | `session-20261225-055051/151-6-12-oddities-shards.json` |
| 978 | Silex | `SILEX` | `minecraft:flint` | 3,169,993 coins | 2,847,648 coins | - | - | - | - | `session-20261225-055051/133-modifiers-item-upgrades.json` |
| 979 | Silkbreeze Shard | `SILKBREEZE_SHARD` | `minecraft:player_head` | 17,657 coins | 8,773.4 coins | - | - | - | - | `session-20261225-055051/155-10-12-oddities-shards.json` |
| 980 | Silver Fang | `SILVER_FANG` | `minecraft:ghast_tear` | 19,496 coins | 15,000 coins | - | - | - | - | `session-20261225-055051/058-combat-ghast-tear.json` |
| 981 | Silver Lotus | `SILVER_LOTUS` | `minecraft:paper` | 7,900.3 coins | 7,184.7 coins | - | - | - | - | `session-20261225-055051/128-woods-fishes-lotus-atoll.json` |
| 982 | Silver Magmafish | `SILVER_MAGMAFISH` | `minecraft:paper` | 4,629 coins | 4,038.2 coins | - | - | - | - | `session-20261225-055051/120-woods-fishes-magmafish.json` |
| 983 | Singed Powder | `SINGED_POWDER` | `minecraft:paper` | 2,505,267 coins | 2,362,064 coins | - | - | - | - | `session-20261225-055051/119-woods-fishes-mob-drops.json` |
| 984 | Skeleton Key | `SKELETON_KEY` | `minecraft:paper` | 41,447,747 coins | 41,000,000 coins | - | - | - | - | `session-20261225-055051/048-mining-glacite-tunnels.json` |
| 985 | Skeletor Shard | `SKELETOR_SHARD` | `minecraft:player_head` | 189,979 coins | 121,430 coins | - | - | - | - | `session-20261225-055051/151-6-12-oddities-shards.json` |
| 986 | SkyMart Brochure | `SKYMART_BROCHURE` | `minecraft:paper` | 313,193 coins | 150,000 coins | 1.7k in 135 offers | 1.1k in 47 orders | 805 insta-buys in 7d | 121 insta-sells in 7d | `session-20261225-055615/002-1-4-oddities-reforge-stones.json` |
| 987 | Slayer Promotion | `SLAYER_PROMOTION` | `minecraft:paper` | 22,000,000 coins | 8,938,712 coins | 3 in 2 offers | 400 in 67 orders | 88 insta-buys in 7d | 23 insta-sells in 7d | `session-20261225-055615/019-minion-upgrades-upgrade-slot.json` |
| 988 | Sleepy Hollow | `SLEEPY_HOLLOW` | `minecraft:paper` | 7,500,000 coins | 6,806,202 coins | 466 in 123 offers | 39 in 7 orders | 40 insta-buys in 7d | 39 insta-sells in 7d | `session-20261225-055615/019-minion-upgrades-upgrade-slot.json` |
| 989 | Slimeball | `SLIMEBALL` | `minecraft:slime_ball` | 14.0 coins | 2.4 coins | - | - | - | - | `session-20261225-055051/059-combat-slimes.json` |
| 990 | Slimerald | `SLIMERALD` | `minecraft:paper` | 8,900 coins | N/A | 562 in 24 offers | No Orders! | 1.3k insta-buys in 7d | - | `session-20261225-055615/002-1-4-oddities-reforge-stones.json` |
| 991 | Sludge Juice | `SLUDGE_JUICE` | `minecraft:paper` | 2,126.4 coins | 1,963.2 coins | - | - | - | - | `session-20261225-055051/046-mining-crystal-hollows.json` |
| 992 | Small Storage | `SMALL_STORAGE` | `minecraft:chest` | 2,207.5 coins | 135.2 coins | 2.4k in 9 offers | 10.4k in 2 orders | 3.1k insta-buys in 7d | 1.5k insta-sells in 7d | `session-20261225-055615/019-minion-upgrades-upgrade-slot.json` |
| 993 | Smoldering 6 | `SMOLDERING_6` | `minecraft:enchanted_book` | 4,946,938 coins | 2,717,922 coins | - | - | - | - | `session-20261225-055051/142-3-4-enchantments-normal-enc.json` |
| 994 | Sneaky Tiki Shard | `SNEAKY_TIKI_SHARD` | `minecraft:player_head` | 37,708 coins | 15,009 coins | - | - | - | - | `session-20261225-055051/150-5-12-oddities-shards.json` |
| 995 | Snipe 4 | `SNIPE_4` | `minecraft:enchanted_book` | 60,000,000 coins | 52,975,912 coins | - | - | - | - | `session-20261225-055051/142-3-4-enchantments-normal-enc.json` |
| 996 | Snoozle Shard | `SNOOZLE_SHARD` | `minecraft:player_head` | 52,998 coins | 43,014 coins | - | - | - | - | `session-20261225-055051/153-8-12-oddities-shards.json` |
| 997 | Snow Block | `SNOW_BLOCK` | `minecraft:snow_block` | 13.8 coins | 0.2 coins | - | - | - | - | `session-20261225-055051/040-mining-snow.json` |
| 998 | Snowball | `SNOWBALL` | `minecraft:snowball` | 0.2 coins | N/A | - | - | - | - | `session-20261225-055051/040-mining-snow.json` |
| 999 | Snowfin Shard | `SNOWFIN_SHARD` | `minecraft:player_head` | 114,098 coins | 102,500 coins | - | - | - | - | `session-20261225-055051/151-6-12-oddities-shards.json` |
| 1000 | Soggy Skull | `SOGGY_SKULL` | `minecraft:paper` | 3,983.7 coins | 2,060.8 coins | - | - | - | - | `session-20261225-055051/119-woods-fishes-mob-drops.json` |
| 1001 | Solar Panel | `SOLAR_PANEL` | `minecraft:daylight_detector` | 666,666 coins | 10,001 coins | 15 in 3 offers | 196k in 28 orders | 59 insta-buys in 7d | 83 insta-sells in 7d | `session-20261225-055615/017-minion-upgrades-fuel.json` |
| 1002 | Solar Shard | `SOLAR_SHARD` | `minecraft:player_head` | 3,434.2 coins | 539.3 coins | - | - | - | - | `session-20261225-055051/150-5-12-oddities-shards.json` |
| 1003 | Solsnatcher Shard | `SOLSNATCHER_SHARD` | `minecraft:player_head` | 6,115.8 coins | 3,401.4 coins | - | - | - | - | `session-20261225-055051/149-4-12-oddities-shards.json` |
| 1004 | Sorrow | `SORROW` | `minecraft:ghast_tear` | 143,612 coins | 125,008 coins | - | - | - | - | `session-20261225-055051/044-mining-dwarven-mines.json` |
| 1005 | Soul Fragment | `SOUL_FRAGMENT` | `minecraft:paper` | 1,299,987 coins | 800,001 coins | 660 in 37 offers | 37.5k in 234 orders | 15.3k insta-buys in 7d | 10.7k insta-sells in 7d | `session-20261225-055615/026-events-spooky.json` |
| 1006 | Soul of the Alpha Shard | `SOUL_OF_THE_ALPHA_SHARD` | `minecraft:player_head` | 39,979 coins | 23,405 coins | - | - | - | - | `session-20261225-055051/149-4-12-oddities-shards.json` |
| 1007 | Soul String | `SOUL_STRING` | `minecraft:paper` | 2,531.8 coins | 2,402.4 coins | - | - | - | - | `session-20261225-055051/054-combat-arachnids.json` |
| 1008 | Soulflow | `SOULFLOW` | `minecraft:paper` | 55,983 coins | 47,711 coins | - | - | - | - | `session-20261225-055051/069-slayers-voidgloom-seraph.json` |
| 1009 | Soulflow Engine | `SOULFLOW_ENGINE` | `minecraft:player_head` | 19,205,222 coins | 10,000,000 coins | 50 in 13 offers | 457 in 23 orders | 75 insta-buys in 7d | 39 insta-sells in 7d | `session-20261225-055615/019-minion-upgrades-upgrade-slot.json` |
| 1010 | Sparrow Shard | `SPARROW_SHARD` | `minecraft:player_head` | 211,980 coins | 161,725 coins | - | - | - | - | `session-20261225-055051/148-3-12-oddities-shards.json` |
| 1011 | Special Zealot Shard | `SPECIAL_ZEALOT_SHARD` | `minecraft:player_head` | 19,205 coins | 10,000 coins | - | - | - | - | `session-20261225-055051/154-9-12-oddities-shards.json` |
| 1012 | Spectre Dust | `SPECTRE_DUST` | `minecraft:paper` | 1,724.9 coins | 50.0 coins | - | - | - | - | `session-20261225-055051/071-crimson-isle-mob-drops.json` |
| 1013 | Spell Powder | `SPELL_POWDER` | `minecraft:glowstone_dust` | 17,060 coins | 11,110 coins | - | - | - | - | `session-20261225-055051/072-crimson-isle-mini-bosses.json` |
| 1014 | Sphinx Shard | `SPHINX_SHARD` | `minecraft:player_head` | 8,898.4 coins | 6,334.9 coins | - | - | - | - | `session-20261225-055051/155-10-12-oddities-shards.json` |
| 1015 | Spider Catalyst | `SPIDER_CATALYST` | `minecraft:paper` | 9,985.9 coins | 4,001.3 coins | - | - | - | - | `session-20261225-055051/067-slayers-tarantula-broodfather.json` |
| 1016 | Spider Essence | `SPIDER_ESSENCE` | `minecraft:player_head` | 1,760.7 coins | 1,671.5 coins | 8.1M in 586 offers | 11.3M in 361 orders | 6.7M insta-buys in 7d | 7.9M insta-sells in 7d | `session-20261225-055615/023-oddities-essence.json` |
| 1017 | Spider Eye | `SPIDER_EYE` | `minecraft:spider_eye` | 6.5 coins | 0.9 coins | - | - | - | - | `session-20261225-055051/054-combat-arachnids.json` |
| 1018 | Spike Shard | `SPIKE_SHARD` | `minecraft:player_head` | 42,371 coins | 26,508 coins | - | - | - | - | `session-20261225-055051/156-11-12-oddities-shards.json` |
| 1019 | Spiked Bait | `SPIKED_BAIT` | `minecraft:paper` | 230.0 coins | 3.4 coins | - | - | - | - | `session-20261225-055051/117-1-2-woods-fishes-baits.json` |
| 1020 | Spine Fossil | `SPINE_FOSSIL` | `minecraft:paper` | 188,732 coins | 42,355 coins | - | - | - | - | `session-20261225-055051/050-mining-fossils.json` |
| 1021 | Spirit Bone | `SPIRIT_BONE` | `minecraft:paper` | 2,062,146 coins | 2,000,001 coins | - | - | - | - | `session-20261225-055051/080-catacombs-catacombs-misc.json` |
| 1022 | Spirit Leap | `SPIRIT_LEAP` | `minecraft:ender_pearl` | 998.7 coins | 56.0 coins | 125.8k in 322 offers | 2.6M in 70 orders | 359.3k insta-buys in 7d | 1.1M insta-sells in 7d | `session-20261225-055051/079-catacombs-secret-drops.json` |
| 1023 | Spirit Stone | `SPIRIT_STONE` | `minecraft:paper` | 721,188 coins | 35,937 coins | 283 in 97 offers | 8.2k in 181 orders | 1.1k insta-buys in 7d | 768 insta-sells in 7d | `session-20261225-055615/004-3-4-oddities-reforge-stones.json` |
| 1024 | Spirit Wing | `SPIRIT_WING` | `minecraft:paper` | 2,596,393 coins | 2,500,251 coins | - | - | - | - | `session-20261225-055051/080-catacombs-catacombs-misc.json` |
| 1025 | Sponge | `SPONGE` | `minecraft:sponge` | 268.9 coins | 75.3 coins | - | - | - | - | `session-20261225-055051/113-woods-fishes-sponge.json` |
| 1026 | Spooky Bait | `SPOOKY_BAIT` | `minecraft:paper` | 196.6 coins | 14.1 coins | - | - | - | - | `session-20261225-055051/117-1-2-woods-fishes-baits.json` |
| 1027 | Spooky Fragment | `SPOOKY_FRAGMENT` | `minecraft:paper` | 11,887 coins | 8,262.9 coins | 170.8k in 265 offers | 165.9k in 34 orders | 34.4k insta-buys in 7d | 265.1k insta-sells in 7d | `session-20261225-055615/026-events-spooky.json` |
| 1028 | Spooky Water Orb | `SPOOKY_WATER_ORB` | `minecraft:paper` | 4,254,353 coins | 1,423,305 coins | - | - | - | - | `session-20261225-055051/122-woods-fishes-water-orbs.json` |
| 1029 | Sprawl Shard | `SPRAWL_SHARD` | `minecraft:player_head` | 77,682 coins | 50,023 coins | - | - | - | - | `session-20261225-055051/150-5-12-oddities-shards.json` |
| 1030 | Spruce Log | `SPRUCE_LOG` | `minecraft:spruce_log` | 99.9 coins | 26.7 coins | - | - | - | - | `session-20261225-055051/094-wood-spruce.json` |
| 1031 | Spruce Minion XII Upgrade Stone | `SPRUCE_MINION_XII_UPGRADE_STONE` | `minecraft:player_head` | 10,999,993 coins | 5,744,106 coins | 28 in 6 offers | 17 in 11 orders | 69 insta-buys in 7d | 8 insta-sells in 7d | `session-20261225-055615/020-minion-upgrades-upgrade-stones.json` |
| 1032 | Squeaky Toy | `SQUEAKY_TOY` | `minecraft:paper` | 89,248 coins | 37,381 coins | 931 in 297 offers | 30.7k in 240 orders | 3.7k insta-buys in 7d | 3.6k insta-sells in 7d | `session-20261225-055615/004-3-4-oddities-reforge-stones.json` |
| 1033 | Stag Beetle Shard | `STAG_BEETLE_SHARD` | `minecraft:player_head` | 36,827 coins | 24,743 coins | - | - | - | - | `session-20261225-055051/147-2-12-oddities-shards.json` |
| 1034 | Stalagmight Shard | `STALAGMIGHT_SHARD` | `minecraft:player_head` | 431,695 coins | 307,325 coins | - | - | - | - | `session-20261225-055051/152-7-12-oddities-shards.json` |
| 1035 | Star Sentry Shard | `STAR_SENTRY_SHARD` | `minecraft:player_head` | 40,000 coins | 26,808 coins | - | - | - | - | `session-20261225-055051/151-6-12-oddities-shards.json` |
| 1036 | Starborn Shard | `STARBORN_SHARD` | `minecraft:player_head` | 4,399,969 coins | 3,500,007 coins | - | - | - | - | `session-20261225-055051/157-12-12-oddities-shards.json` |
| 1037 | Starfall | `STARFALL` | `minecraft:paper` | 822.0 coins | 509.9 coins | - | - | - | - | `session-20261225-055051/044-mining-dwarven-mines.json` |
| 1038 | Stingray Shard | `STINGRAY_SHARD` | `minecraft:player_head` | 43,434 coins | 33,864 coins | - | - | - | - | `session-20261225-055051/153-8-12-oddities-shards.json` |
| 1039 | Stock of Stonks | `STOCK_OF_STONKS` | `minecraft:paper` | 3,679,002 coins | 3,507,676 coins | 3.4k in 58 offers | 152.1k in 818 orders | 16.1k insta-buys in 7d | 16.1k insta-sells in 7d | `session-20261225-055051/005-bazaar-oddities.json` |
| 1040 | Stoneworm Shard | `STONEWORM_SHARD` | `minecraft:player_head` | 109,977 coins | 72,460 coins | - | - | - | - | `session-20261225-055051/153-8-12-oddities-shards.json` |
| 1041 | Stretching Sticks | `STRETCHING_STICKS` | `minecraft:paper` | 638.6 coins | 133.0 coins | - | - | - | - | `session-20261225-055051/126-woods-fishes-moonglade-marsh.json` |
| 1042 | Stridersurfer Shard | `STRIDERSURFER_SHARD` | `minecraft:player_head` | 11,999 coins | 6,258.4 coins | - | - | - | - | `session-20261225-055051/149-4-12-oddities-shards.json` |
| 1043 | String | `STRING` | `minecraft:string` | 13.8 coins | 3.0 coins | - | - | - | - | `session-20261225-055051/054-combat-arachnids.json` |
| 1044 | Strong Dragon Fragment | `STRONG_DRAGON_FRAGMENT` | `minecraft:paper` | 10,659 coins | 8,021.3 coins | - | - | - | - | `session-20261225-055051/074-the-end-dragon-fragments.json` |
| 1045 | Strong Wolf Catalyst | `STRONG_WOLF_CATALYST` | `minecraft:paper` | 159,147 coins | 70,004 coins | - | - | - | - | `session-20261225-055051/068-slayers-sven-packmaster.json` |
| 1046 | Strongarm Shard | `STRONGARM_SHARD` | `minecraft:player_head` | 14,511 coins | 6,724.5 coins | - | - | - | - | `session-20261225-055051/147-2-12-oddities-shards.json` |
| 1047 | Stuffed Chili Pepper | `STUFFED_CHILI_PEPPER` | `minecraft:player_head` | 27,777,777 coins | 21,444,277 coins | 114 in 12 offers | 1k in 17 orders | 311 insta-buys in 7d | 86 insta-sells in 7d | `session-20261225-055615/021-minion-upgrades-inferno-minion.json` |
| 1048 | Sturdy Bone | `STURDY_BONE` | `minecraft:paper` | 1,328.6 coins | 225.0 coins | - | - | - | - | `session-20261225-055051/126-woods-fishes-moonglade-marsh.json` |
| 1049 | Sublime Silk | `SUBLIME_SILK` | `minecraft:paper` | 61,302 coins | 48,501 coins | - | - | - | - | `session-20261225-055051/127-woods-fishes-torrhus-canyon.json` |
| 1050 | Subzero Inverter | `SUBZERO_INVERTER` | `minecraft:paper` | 1,388,906 coins | 1,175,009 coins | - | - | - | - | `session-20261225-055051/070-slayers-inferno-demonlord.json` |
| 1051 | Sugar Cane | `SUGAR_CANE` | `minecraft:sugar_cane` | 15.0 coins | 0.3 coins | - | - | - | - | `session-20261225-055051/014-farming-sugar-cane.json` |
| 1052 | Sulphur | `SULPHUR` | `minecraft:glowstone_dust` | 70.1 coins | 46.4 coins | - | - | - | - | `session-20261225-055051/086-crimson-isle-sulphur.json` |
| 1053 | Sulphuric Coal | `SULPHURIC_COAL` | `minecraft:player_head` | 6,953.4 coins | 6,242.6 coins | 1.8M in 982 offers | 994.7k in 61 orders | 1.7M insta-buys in 7d | 1.9M insta-sells in 7d | `session-20261225-055615/021-minion-upgrades-inferno-minion.json` |
| 1054 | Summoning Eye | `SUMMONING_EYE` | `minecraft:paper` | 1,240,814 coins | 1,182,322 coins | - | - | - | - | `session-20261225-055051/063-combat-the-end.json` |
| 1055 | Sun Fish Shard | `SUN_FISH_SHARD` | `minecraft:player_head` | 384,831 coins | 246,001 coins | - | - | - | - | `session-20261225-055051/156-11-12-oddities-shards.json` |
| 1056 | Sunflower | `SUNFLOWER` | `minecraft:sunflower` | 20.0 coins | 1.0 coins | - | - | - | - | `session-20261225-055051/015-farming-sunflower.json` |
| 1057 | Sunflower Butter | `SUNFLOWER_BUTTER` | `minecraft:paper` | 1,809,405 coins | 994,090 coins | 5.5k in 305 offers | 80 in 5 orders | 957 insta-buys in 7d | 106 insta-sells in 7d | `session-20261225-055615/007-oddities-power-stones.json` |
| 1058 | Sunstone | `SUNSTONE` | `minecraft:paper` | 1,563,992 coins | 700,001 coins | 3.2k in 309 offers | 452 in 24 orders | 329 insta-buys in 7d | 18 insta-sells in 7d | `session-20261225-055615/003-2-4-oddities-reforge-stones.json` |
| 1059 | Super Compactor 3000 | `SUPER_COMPACTOR_3000` | `minecraft:dropper` | 158,346 coins | 114,464 coins | 11.9k in 737 offers | 18.1k in 573 orders | 37.1k insta-buys in 7d | 19k insta-sells in 7d | `session-20261225-055615/019-minion-upgrades-upgrade-slot.json` |
| 1060 | Super Enchanted Egg | `SUPER_ENCHANTED_EGG` | `minecraft:paper` | 40,245 coins | 26,504 coins | - | - | - | - | `session-20261225-055051/020-farming-chicken-feather.json` |
| 1061 | Superboom TNT | `SUPERBOOM_TNT` | `minecraft:paper` | 344.9 coins | 143.3 coins | 390.1k in 312 offers | 3M in 96 orders | 1.7M insta-buys in 7d | 2.2M insta-sells in 7d | `session-20261225-055051/079-catacombs-secret-drops.json` |
| 1062 | Superior Dragon Fragment | `SUPERIOR_DRAGON_FRAGMENT` | `minecraft:paper` | 19,965 coins | 15,729 coins | - | - | - | - | `session-20261225-055051/074-the-end-dragon-fragments.json` |
| 1063 | Superlite Motor | `SUPERLITE_MOTOR` | `minecraft:paper` | 20,738 coins | 18,926 coins | - | - | - | - | `session-20261225-055051/046-mining-crystal-hollows.json` |
| 1064 | Supreme Chocolate Bar | `SUPREME_CHOCOLATE_BAR` | `minecraft:player_head` | 901.4 coins | 52.0 coins | 104.8k in 95 offers | 291.5k in 14 orders | 226.2k insta-buys in 7d | 251.3k insta-sells in 7d | `session-20261225-055615/037-events-hoppity-s-hunt.json` |
| 1065 | Suspicious Scrap | `SUSPICIOUS_SCRAP` | `minecraft:paper` | 139,993 coins | 132,796 coins | - | - | - | - | `session-20261225-055051/048-mining-glacite-tunnels.json` |
| 1066 | Suspicious Vial | `SUSPICIOUS_VIAL` | `minecraft:paper` | 250,655 coins | 14,550 coins | 101 in 52 offers | 8.7k in 61 orders | 1.9k insta-buys in 7d | 1.8k insta-sells in 7d | `session-20261225-055615/003-2-4-oddities-reforge-stones.json` |
| 1067 | Sven Fragment | `SVEN_FRAGMENT` | `minecraft:paper` | 164,714 coins | 5.2 coins | 2.3k in 28 offers | 100k in 37 orders | 20.2k insta-buys in 7d | 17.1k insta-sells in 7d | `session-20261225-055615/044-oddities-upgrade-fragments.json` |
| 1068 | Sven Minion XII Upgrade Stone | `SVEN_MINION_XII_UPGRADE_STONE` | `minecraft:player_head` | 18,400,000 coins | 10,500,003 coins | 30 in 10 offers | 472 in 53 orders | 34 insta-buys in 7d | 15 insta-sells in 7d | `session-20261225-055615/020-minion-upgrades-upgrade-stones.json` |
| 1069 | Sycophant Shard | `SYCOPHANT_SHARD` | `minecraft:player_head` | 59,985 coins | 27,817 coins | - | - | - | - | `session-20261225-055051/148-3-12-oddities-shards.json` |
| 1070 | Sylvan Shard | `SYLVAN_SHARD` | `minecraft:player_head` | 91,943 coins | 64,109 coins | - | - | - | - | `session-20261225-055051/150-5-12-oddities-shards.json` |
| 1071 | Synthetic Heart | `SYNTHETIC_HEART` | `minecraft:paper` | 91,648 coins | 75,729 coins | - | - | - | - | `session-20261225-055051/046-mining-crystal-hollows.json` |
| 1072 | Tadgang Shard | `TADGANG_SHARD` | `minecraft:player_head` | 15,000 coins | 8,369.1 coins | - | - | - | - | `session-20261225-055051/146-1-12-oddities-shards.json` |
| 1073 | Tank Zombie Shard | `TANK_ZOMBIE_SHARD` | `minecraft:player_head` | 14,309 coins | 5,591.4 coins | - | - | - | - | `session-20261225-055051/146-1-12-oddities-shards.json` |
| 1074 | Tarantula Catalyst | `TARANTULA_CATALYST` | `minecraft:paper` | 148,720 coins | 100,357 coins | - | - | - | - | `session-20261225-055051/067-slayers-tarantula-broodfather.json` |
| 1075 | Tarantula Fragment | `TARANTULA_FRAGMENT` | `minecraft:paper` | 1,140,251 coins | 800,008 coins | 769 in 55 offers | 2.8k in 39 orders | 8.3k insta-buys in 7d | 5k insta-sells in 7d | `session-20261225-055615/044-oddities-upgrade-fragments.json` |
| 1076 | Tarantula Minion XII Upgrade Stone | `TARANTULA_MINION_XII_UPGRADE_STONE` | `minecraft:player_head` | 18,520,792 coins | 14,250,001 coins | 37 in 9 offers | 6 in 2 orders | 46 insta-buys in 7d | 13 insta-sells in 7d | `session-20261225-055615/020-minion-upgrades-upgrade-stones.json` |
| 1077 | Tarantula Silk | `TARANTULA_SILK` | `minecraft:paper` | 216,168 coins | 209,621 coins | - | - | - | - | `session-20261225-055051/067-slayers-tarantula-broodfather.json` |
| 1078 | Tarantula Web | `TARANTULA_WEB` | `minecraft:paper` | 963.2 coins | 855.1 coins | - | - | - | - | `session-20261225-055051/067-slayers-tarantula-broodfather.json` |
| 1079 | Taurus Shard | `TAURUS_SHARD` | `minecraft:player_head` | 113,632 coins | 74,875 coins | - | - | - | - | `session-20261225-055051/156-11-12-oddities-shards.json` |
| 1080 | Tempest Shard | `TEMPEST_SHARD` | `minecraft:player_head` | 217,219 coins | 174,213 coins | - | - | - | - | `session-20261225-055051/155-10-12-oddities-shards.json` |
| 1081 | Tender Wood | `TENDER_WOOD` | `minecraft:paper` | 329.6 coins | 167.7 coins | - | - | - | - | `session-20261225-055051/126-woods-fishes-moonglade-marsh.json` |
| 1082 | Tenebris Shard | `TENEBRIS_SHARD` | `minecraft:player_head` | 285,000 coins | 200,001 coins | - | - | - | - | `session-20261225-055051/155-10-12-oddities-shards.json` |
| 1083 | Tentacle Meat | `TENTACLE_MEAT` | `minecraft:paper` | 2,761.2 coins | 140.1 coins | - | - | - | - | `session-20261225-055051/071-crimson-isle-mob-drops.json` |
| 1084 | Tepid Shard | `TEPID_SHARD` | `minecraft:player_head` | 3,512.9 coins | 1,703.3 coins | - | - | - | - | `session-20261225-055051/147-2-12-oddities-shards.json` |
| 1085 | Terra Shard | `TERRA_SHARD` | `minecraft:player_head` | 323,184 coins | 161,414 coins | - | - | - | - | `session-20261225-055051/154-9-12-oddities-shards.json` |
| 1086 | Terry's Snowglobe | `TERRYS_SNOWGLOBE` | `minecraft:paper` | 1,953,690 coins | 1,332,687 coins | 30.6k in 2.6k offers | 25 in 9 orders | 2.2k insta-buys in 7d | 105 insta-sells in 7d | `session-20261225-055615/003-2-4-oddities-reforge-stones.json` |
| 1087 | Tessellated Ender Pearl | `TESSELLATED_ENDER_PEARL` | `minecraft:paper` | 7,926,102 coins | 6,357,532 coins | - | - | - | - | `session-20261225-055051/056-combat-ender-pearl.json` |
| 1088 | Tewtil Shard | `TEWTIL_SHARD` | `minecraft:player_head` | 67,654 coins | 20,217 coins | - | - | - | - | `session-20261225-055051/149-4-12-oddities-shards.json` |
| 1089 | The Art of Peace | `THE_ART_OF_PEACE` | `minecraft:book` | 51,499,981 coins | 48,000,000 coins | - | - | - | - | `session-20261225-055051/137-modifiers-book-modifiers.json` |
| 1090 | The Art of War | `THE_ART_OF_WAR` | `minecraft:book` | 25,000,000 coins | 19,273,006 coins | - | - | - | - | `session-20261225-055051/137-modifiers-book-modifiers.json` |
| 1091 | Third Master Star | `THIRD_MASTER_STAR` | `minecraft:player_head` | 36,096,264 coins | 31,628,745 coins | - | - | - | - | `session-20261225-055051/136-modifiers-master-stars.json` |
| 1092 | Thorn Fragment | `THORN_FRAGMENT` | `minecraft:ghast_tear` | 15,079 coins | 9,300.8 coins | 42.3k in 109 offers | 6.8k in 14 orders | 24.4k insta-buys in 7d | 31.1k insta-sells in 7d | `session-20261225-055615/044-oddities-upgrade-fragments.json` |
| 1093 | Thorn Shard | `THORN_SHARD` | `minecraft:player_head` | 222,325 coins | 11,124 coins | - | - | - | - | `session-20261225-055051/155-10-12-oddities-shards.json` |
| 1094 | Thorny Vines | `THORNY_VINES` | `minecraft:vine` | N/A | 36,524 coins | 86 in 5 offers | 1.7k in 50 orders | 121 insta-buys in 7d | 18 insta-sells in 7d | `session-20261225-055615/017-minion-upgrades-fuel.json` |
| 1095 | Thunder Fragment | `THUNDER_FRAGMENT` | `minecraft:paper` | 54,093 coins | 43,360 coins | - | - | - | - | `session-20261225-055051/121-woods-fishes-lava-fishing.json` |
| 1096 | Thunder Shard | `THUNDER_SHARD` | `minecraft:player_head` | 11,279 coins | 4,757 coins | - | - | - | - | `session-20261225-055051/153-8-12-oddities-shards.json` |
| 1097 | Thyst Shard | `THYST_SHARD` | `minecraft:player_head` | 72,995 coins | 43,750 coins | - | - | - | - | `session-20261225-055051/151-6-12-oddities-shards.json` |
| 1098 | Tiamat Shard | `TIAMAT_SHARD` | `minecraft:player_head` | 135,209 coins | 92,119 coins | - | - | - | - | `session-20261225-055051/156-11-12-oddities-shards.json` |
| 1099 | Tide Shard | `TIDE_SHARD` | `minecraft:player_head` | 54,991 coins | 31,159 coins | - | - | - | - | `session-20261225-055051/148-3-12-oddities-shards.json` |
| 1100 | Tier Boost Core | `TIER_BOOST_CORE` | `minecraft:red_dye` | 134,465,062 coins | 124,117,845 coins | 5 in 3 offers | 50 in 17 orders | 60 insta-buys in 7d | 15 insta-sells in 7d | `session-20261225-055615/011-1-2-oddities-pet-upgrades.json` |
| 1101 | Tiger Shark Tooth | `TIGER_SHARK_TOOTH` | `minecraft:paper` | 61,556 coins | 39,598 coins | 16.2k in 17 offers | 152.4k in 32 orders | 13.8k insta-buys in 7d | 11.9k insta-sells in 7d | `session-20261225-055615/034-events-fishing-festival.json` |
| 1102 | Timestalk Clone Shard | `TIMESTALK_CLONE_SHARD` | `minecraft:player_head` | 120,292 coins | 98,170 coins | - | - | - | - | `session-20261225-055051/157-12-12-oddities-shards.json` |
| 1103 | Timil Shard | `TIMIL_SHARD` | `minecraft:player_head` | 6,617.5 coins | 3,180.1 coins | - | - | - | - | `session-20261225-055051/147-2-12-oddities-shards.json` |
| 1104 | Titanic Experience Bottle | `TITANIC_EXPERIENCE_BOTTLE` | `minecraft:experience_bottle` | 594,000 coins | 576,007 coins | - | - | - | - | `session-20261225-055051/145-oddities-exp-bottles.json` |
| 1105 | Titanium | `TITANIUM` | `minecraft:paper` | 151.5 coins | 105.8 coins | - | - | - | - | `session-20261225-055051/044-mining-dwarven-mines.json` |
| 1106 | Titanium Tesseract | `TITANIUM_TESSERACT` | `minecraft:paper` | 1,515,274 coins | 100,002 coins | 3k in 315 offers | 2.5k in 41 orders | 3.5k insta-buys in 7d | 340 insta-sells in 7d | `session-20261225-055615/003-2-4-oddities-reforge-stones.json` |
| 1107 | Titanoboa Shard | `TITANOBOA_SHARD` | `minecraft:player_head` | 89,339 coins | 66,680 coins | - | - | - | - | `session-20261225-055051/157-12-12-oddities-shards.json` |
| 1108 | Titanoboa Shed | `TITANOBOA_SHED` | `minecraft:paper` | 69,997,989 coins | 58,000,000 coins | - | - | - | - | `session-20261225-055051/125-woods-fishes-backwater-bayou.json` |
| 1109 | Toad Shard | `TOAD_SHARD` | `minecraft:player_head` | N/A | 20,356 coins | - | - | - | - | `session-20261225-055051/151-6-12-oddities-shards.json` |
| 1110 | Torn Cloth | `TORN_CLOTH` | `minecraft:paper` | 50,997 coins | 36,820 coins | - | - | - | - | `session-20261225-055051/125-woods-fishes-backwater-bayou.json` |
| 1111 | Torrid Shard | `TORRID_SHARD` | `minecraft:player_head` | 439,875 coins | 406,760 coins | - | - | - | - | `session-20261225-055051/153-8-12-oddities-shards.json` |
| 1112 | Tortoise Shard | `TORTOISE_SHARD` | `minecraft:player_head` | 112,149 coins | 50,584 coins | - | - | - | - | `session-20261225-055051/156-11-12-oddities-shards.json` |
| 1113 | Toucan Shard | `TOUCAN_SHARD` | `minecraft:player_head` | 134,994 coins | 50,002 coins | - | - | - | - | `session-20261225-055051/154-9-12-oddities-shards.json` |
| 1114 | Toxic Arrow Poison | `TOXIC_ARROW_POISON` | `minecraft:lime_dye` | 3,495.3 coins | 3,183.4 coins | - | - | - | - | `session-20261225-055051/067-slayers-tarantula-broodfather.json` |
| 1115 | Toxophilite 1 | `TOXOPHILITE_1` | `minecraft:enchanted_book` | 5,599,986 coins | 4,295,276 coins | - | - | - | - | `session-20261225-055051/143-4-4-enchantments-normal-enc.json` |
| 1116 | Transmission Tuner | `TRANSMISSION_TUNER` | `minecraft:player_head` | 18,081 coins | 5,666.8 coins | - | - | - | - | `session-20261225-055051/133-modifiers-item-upgrades.json` |
| 1117 | Trap | `TRAP` | `minecraft:heavy_weighted_pressure_plate` | 495.7 coins | 320.9 coins | 1.3k in 99 offers | 4.8M in 102 orders | 10.7k insta-buys in 7d | 404.1k insta-sells in 7d | `session-20261225-055051/079-catacombs-secret-drops.json` |
| 1118 | Treasure Bait | `TREASURE_BAIT` | `minecraft:paper` | 2,495.7 coins | 1,826 coins | - | - | - | - | `session-20261225-055051/117-1-2-woods-fishes-baits.json` |
| 1119 | Treasure Hoarder Shard | `TREASURE_HOARDER_SHARD` | `minecraft:player_head` | 8,858.1 coins | 5,101.6 coins | - | - | - | - | `session-20261225-055051/148-3-12-oddities-shards.json` |
| 1120 | Treasurite | `TREASURITE` | `minecraft:paper` | 54,998 coins | 52,434 coins | - | - | - | - | `session-20261225-055051/044-mining-dwarven-mines.json` |
| 1121 | Treefrog Shard | `TREEFROG_SHARD` | `minecraft:player_head` | 13,639 coins | 7,763.2 coins | - | - | - | - | `session-20261225-055051/149-4-12-oddities-shards.json` |
| 1122 | Triple-Strike 5 | `TRIPLE_STRIKE_5` | `minecraft:enchanted_book` | 80,996,142 coins | 63,005,008 coins | - | - | - | - | `session-20261225-055051/143-4-4-enchantments-normal-enc.json` |
| 1123 | Troglobyte Shard | `TROGLOBYTE_SHARD` | `minecraft:player_head` | 48,025 coins | 30,321 coins | - | - | - | - | `session-20261225-055051/148-3-12-oddities-shards.json` |
| 1124 | Troodon Shard | `TROODON_SHARD` | `minecraft:player_head` | 23,999 coins | 8,194.2 coins | - | - | - | - | `session-20261225-055051/153-8-12-oddities-shards.json` |
| 1125 | Tropical Fish | `TROPICAL_FISH` | `minecraft:tropical_fish` | Loading... | Loading... | - | - | - | - | `session-20261225-055051/105-fish-tropical-fish.json` |
| 1126 | True Protection 1 | `TRUE_PROTECTION_1` | `minecraft:enchanted_book` | 1,050,749 coins | 673,689 coins | - | - | - | - | `session-20261225-055051/143-4-4-enchantments-normal-enc.json` |
| 1127 | Trunk Polish | `TRUNK_POLISH` | `minecraft:player_head` | 27,719,998 coins | 20,243,691 coins | 21 in 6 offers | 208 in 44 orders | 91 insta-buys in 7d | 9 insta-sells in 7d | `session-20261225-055615/011-1-2-oddities-pet-upgrades.json` |
| 1128 | Tungsten | `TUNGSTEN` | `minecraft:paper` | 277.6 coins | 78.1 coins | - | - | - | - | `session-20261225-055051/048-mining-glacite-tunnels.json` |
| 1129 | Tungsten Key | `TUNGSTEN_KEY` | `minecraft:paper` | 3,221,928 coins | 3,102,393 coins | - | - | - | - | `session-20261225-055051/048-mining-glacite-tunnels.json` |
| 1130 | Tungsten Plate | `TUNGSTEN_PLATE` | `minecraft:paper` | 14,153,328 coins | 13,788,301 coins | - | - | - | - | `session-20261225-055051/048-mining-glacite-tunnels.json` |
| 1131 | Turbo Gourd | `TURBO_GOURD` | `minecraft:player_head` | 844,890 coins | 427,630 coins | - | - | - | - | `session-20261225-055051/133-modifiers-item-upgrades.json` |
| 1132 | Tusk Fossil | `TUSK_FOSSIL` | `minecraft:paper` | 122,361 coins | 30,116 coins | - | - | - | - | `session-20261225-055051/050-mining-fossils.json` |
| 1133 | Twilight Arrow Poison | `TWILIGHT_ARROW_POISON` | `minecraft:purple_dye` | 655.7 coins | 356.1 coins | - | - | - | - | `session-20261225-055051/069-slayers-voidgloom-seraph.json` |
| 1134 | Ugly Fossil | `UGLY_FOSSIL` | `minecraft:paper` | 76,241 coins | 40,001 coins | - | - | - | - | `session-20261225-055051/050-mining-fossils.json` |
| 1135 | Umber | `UMBER` | `minecraft:paper` | 98.0 coins | 89.4 coins | - | - | - | - | `session-20261225-055051/048-mining-glacite-tunnels.json` |
| 1136 | Umber Key | `UMBER_KEY` | `minecraft:dead_bush` | 3,373,303 coins | 3,217,174 coins | - | - | - | - | `session-20261225-055051/048-mining-glacite-tunnels.json` |
| 1137 | Umber Plate | `UMBER_PLATE` | `minecraft:paper` | 14,753,619 coins | 14,297,953 coins | - | - | - | - | `session-20261225-055051/048-mining-glacite-tunnels.json` |
| 1138 | Unalloyed Speed | `UNALLOYED_SPEED` | `minecraft:player_head` | 14,962,088 coins | 10,000,001 coins | 36 in 11 offers | 1.3k in 316 orders | 340 insta-buys in 7d | 45 insta-sells in 7d | `session-20261225-055615/011-1-2-oddities-pet-upgrades.json` |
| 1139 | Uncommon Bait | `UNCOMMON_BAIT` | `minecraft:paper` | 889.5 coins | 2.8 coins | - | - | - | - | `session-20261225-055051/117-1-2-woods-fishes-baits.json` |
| 1140 | Uncommon Fighting Booster Upgrade | `UNCOMMON_FIGHTING_BOOSTER_UPGRADE` | `minecraft:paper` | 1,999,996 coins | 500,011 coins | - | - | - | - | `session-20261225-055051/138-modifiers-foraging-boosters.json` |
| 1141 | Uncommon Foraging Fortune Booster Upgrade | `UNCOMMON_FORAGING_FORTUNE_BOOSTER_UPGRADE` | `minecraft:paper` | 1,885,160 coins | 1,400,003 coins | - | - | - | - | `session-20261225-055051/138-modifiers-foraging-boosters.json` |
| 1142 | Uncommon Foraging Wisdom Booster Upgrade | `UNCOMMON_FORAGING_WISDOM_BOOSTER_UPGRADE` | `minecraft:paper` | 1,857,695 coins | 1,472,491 coins | - | - | - | - | `session-20261225-055051/138-modifiers-foraging-boosters.json` |
| 1143 | Uncommon Hunting Wisdom Booster Upgrade | `UNCOMMON_HUNTING_WISDOM_BOOSTER_UPGRADE` | `minecraft:paper` | 2,085,270 coins | 1,292,057 coins | - | - | - | - | `session-20261225-055051/138-modifiers-foraging-boosters.json` |
| 1144 | Uncommon Sweep Booster Upgrade | `UNCOMMON_SWEEP_BOOSTER_UPGRADE` | `minecraft:paper` | 1,907,409 coins | 1,162,578 coins | - | - | - | - | `session-20261225-055051/138-modifiers-foraging-boosters.json` |
| 1145 | Undead Catalyst | `UNDEAD_CATALYST` | `minecraft:paper` | 2,998.1 coins | 1,001.7 coins | - | - | - | - | `session-20261225-055051/066-slayers-revenant-horror.json` |
| 1146 | Undead Essence | `UNDEAD_ESSENCE` | `minecraft:player_head` | 496.4 coins | 430.4 coins | 32.4M in 818 offers | 3.8M in 64 orders | 84M insta-buys in 7d | 85.7M insta-sells in 7d | `session-20261225-055615/023-oddities-essence.json` |
| 1147 | Unlucky Doubloon | `UNLUCKY_DOUBLOON` | `minecraft:paper` | 102,341 coins | 81,123 coins | - | - | - | - | `session-20261225-055051/128-woods-fishes-lotus-atoll.json` |
| 1148 | Unstable Dragon Fragment | `UNSTABLE_DRAGON_FRAGMENT` | `minecraft:paper` | 5,593.7 coins | 5,070.8 coins | - | - | - | - | `session-20261225-055051/074-the-end-dragon-fragments.json` |
| 1149 | Vampire Fang | `VAMPIRE_FANG` | `minecraft:ghast_tear` | 505,506 coins | 415,003 coins | 15 in 8 offers | 4.6k in 86 orders | 242 insta-buys in 7d | 651 insta-sells in 7d | `session-20261225-055615/011-1-2-oddities-pet-upgrades.json` |
| 1150 | Vampirism 6 | `VAMPIRISM_6` | `minecraft:enchanted_book` | 1,700,000 coins | 1,201,655 coins | - | - | - | - | `session-20261225-055051/143-4-4-enchantments-normal-enc.json` |
| 1151 | Veilshroom Bunch | `VEILSHROOM_BUNCH` | `minecraft:paper` | 1,615,231 coins | 1,409,205 coins | - | - | - | - | `session-20261225-055051/127-woods-fishes-torrhus-canyon.json` |
| 1152 | Verdant Shard | `VERDANT_SHARD` | `minecraft:player_head` | 2,586.8 coins | 129.9 coins | - | - | - | - | `session-20261225-055051/146-1-12-oddities-shards.json` |
| 1153 | Very Crude Gabagool | `VERY_CRUDE_GABAGOOL` | `minecraft:player_head` | 90,172 coins | 88,611 coins | 814.3k in 1.5k offers | 45.8k in 14 orders | 1M insta-buys in 7d | 1.2M insta-sells in 7d | `session-20261225-055615/021-minion-upgrades-inferno-minion.json` |
| 1154 | Vinesap | `VINESAP` | `minecraft:paper` | 1,200.5 coins | 869.3 coins | - | - | - | - | `session-20261225-055051/126-woods-fishes-moonglade-marsh.json` |
| 1155 | Viper Shard | `VIPER_SHARD` | `minecraft:player_head` | 111,331 coins | 100,985 coins | - | - | - | - | `session-20261225-055051/148-3-12-oddities-shards.json` |
| 1156 | Vitamin Death | `VITAMIN_DEATH` | `minecraft:paper` | 46,406 coins | 19,714 coins | 2.9k in 462 offers | 9.6k in 126 orders | 4.5k insta-buys in 7d | 5.8k insta-sells in 7d | `session-20261225-055615/007-oddities-power-stones.json` |
| 1157 | Voidgloom Fragment | `VOIDGLOOM_FRAGMENT` | `minecraft:paper` | 3,587,425 coins | 3,068,150 coins | 792 in 56 offers | 1.6k in 126 orders | 12.9k insta-buys in 7d | 7k insta-sells in 7d | `session-20261225-055615/044-oddities-upgrade-fragments.json` |
| 1158 | Volcanic Rock | `VOLCANIC_ROCK` | `minecraft:player_head` | 549,998 coins | 500,008 coins | 743 in 11 offers | 3.7k in 88 orders | 16.4k insta-buys in 7d | 15.8k insta-sells in 7d | `session-20261225-055615/028-events-winter.json` |
| 1159 | Voracious Spider Shard | `VORACIOUS_SPIDER_SHARD` | `minecraft:player_head` | 12,336 coins | 5,392.6 coins | - | - | - | - | `session-20261225-055051/146-1-12-oddities-shards.json` |
| 1160 | Vulture Shard | `VULTURE_SHARD` | `minecraft:player_head` | 523,124 coins | 440,771 coins | - | - | - | - | `session-20261225-055051/151-6-12-oddities-shards.json` |
| 1161 | Walker Scute | `WALKER_SCUTE` | `minecraft:paper` | 1,362 coins | 503.0 coins | - | - | - | - | `session-20261225-055051/119-woods-fishes-mob-drops.json` |
| 1162 | Walnut | `WALNUT` | `minecraft:player_head` | 13,538 coins | 9,398 coins | 79.1k in 170 offers | 23.6k in 8 orders | 48.9k insta-buys in 7d | 86.9k insta-sells in 7d | `session-20261225-055615/028-events-winter.json` |
| 1163 | Warped Stone | `WARPED_STONE` | `minecraft:paper` | 4,350,000 coins | 3,283,831 coins | 518 in 237 offers | 264 in 59 orders | 480 insta-buys in 7d | 406 insta-sells in 7d | `session-20261225-055615/003-2-4-oddities-reforge-stones.json` |
| 1164 | Wartybug Shard | `WARTYBUG_SHARD` | `minecraft:player_head` | 959,091 coins | 600,002 coins | - | - | - | - | `session-20261225-055051/156-11-12-oddities-shards.json` |
| 1165 | Water Hydra Shard | `WATER_HYDRA_SHARD` | `minecraft:player_head` | 28,732 coins | 10,002 coins | - | - | - | - | `session-20261225-055051/154-9-12-oddities-shards.json` |
| 1166 | Water Orb | `WATER_ORB` | `minecraft:paper` | 1,241,868 coins | 1,020,970 coins | - | - | - | - | `session-20261225-055051/122-woods-fishes-water-orbs.json` |
| 1167 | Water Snake Shard | `WATER_SNAKE_SHARD` | `minecraft:player_head` | 32,479 coins | 26,643 coins | - | - | - | - | `session-20261225-055051/149-4-12-oddities-shards.json` |
| 1168 | Weak Wolf Catalyst | `WEAK_WOLF_CATALYST` | `minecraft:paper` | 88,344 coins | 42,504 coins | - | - | - | - | `session-20261225-055051/068-slayers-sven-packmaster.json` |
| 1169 | Webbed Fossil | `WEBBED_FOSSIL` | `minecraft:paper` | 166,423 coins | 91,397 coins | - | - | - | - | `session-20261225-055051/050-mining-fossils.json` |
| 1170 | Werewolf Skin | `WEREWOLF_SKIN` | `minecraft:paper` | 6,996.1 coins | 3,300.8 coins | 99.1k in 121 offers | 991.1k in 69 orders | 61.9k insta-buys in 7d | 154k insta-sells in 7d | `session-20261225-055615/026-events-spooky.json` |
| 1171 | Wet Book | `WET_BOOK` | `minecraft:book` | 63,164 coins | 22,360 coins | - | - | - | - | `session-20261225-055051/137-modifiers-book-modifiers.json` |
| 1172 | Wet Water | `WET_WATER` | `minecraft:paper` | 17,356 coins | 10,010 coins | - | - | - | - | `session-20261225-055051/126-woods-fishes-moonglade-marsh.json` |
| 1173 | Wetwing Shard | `WETWING_SHARD` | `minecraft:player_head` | 29,268 coins | 7,649 coins | - | - | - | - | `session-20261225-055051/148-3-12-oddities-shards.json` |
| 1174 | Whale Bait | `WHALE_BAIT` | `minecraft:paper` | 8,499.4 coins | 6,973.9 coins | - | - | - | - | `session-20261225-055051/117-1-2-woods-fishes-baits.json` |
| 1175 | Wheat | `WHEAT` | `minecraft:wheat` | 3.0 coins | 0.4 coins | 3.8M in 114 offers | 7M in 100 orders | 3M insta-buys in 7d | 60.2M insta-sells in 7d | `session-20261225-055051/006-farming-wheat-seeds.json` |
| 1176 | Whipped Magma Cream | `WHIPPED_MAGMA_CREAM` | `minecraft:paper` | 210,701 coins | 196,083 coins | - | - | - | - | `session-20261225-055051/060-combat-magma-cream.json` |
| 1177 | White Gift | `WHITE_GIFT` | `minecraft:player_head` | 2,361.9 coins | 2,255.3 coins | 890.8k in 327 offers | 22.8M in 733 orders | 2.8M insta-buys in 7d | 13M insta-sells in 7d | `session-20261225-055615/028-events-winter.json` |
| 1178 | White Wool | `WHITE_WOOL` | `minecraft:white_wool` | 8.2 coins | 0.1 coins | - | - | - | - | `session-20261225-055051/021-farming-mutton-wool.json` |
| 1179 | Wiki Tiki Shard | `WIKI_TIKI_SHARD` | `minecraft:player_head` | 63,763 coins | 21,997 coins | - | - | - | - | `session-20261225-055051/152-7-12-oddities-shards.json` |
| 1180 | Wild Hog Shard | `WILD_HOG_SHARD` | `minecraft:player_head` | 419,989 coins | 325,270 coins | - | - | - | - | `session-20261225-055051/152-7-12-oddities-shards.json` |
| 1181 | Wild Rose | `WILD_ROSE` | `minecraft:rose_bush` | 49.6 coins | 1.0 coins | - | - | - | - | `session-20261225-055051/017-farming-wild-rose.json` |
| 1182 | Wilted Rose | `WILTED_ROSE` | `minecraft:poppy` | 14,849 coins | 10,001 coins | - | - | - | - | `session-20261225-055051/119-woods-fishes-mob-drops.json` |
| 1183 | Winter Fragment | `WINTER_FRAGMENT` | `minecraft:player_head` | 397,094 coins | 175,845 coins | 1.3k in 12 offers | 12.1k in 66 orders | 2.4k insta-buys in 7d | 464 insta-sells in 7d | `session-20261225-055615/044-oddities-upgrade-fragments.json` |
| 1184 | Winter Water Orb | `WINTER_WATER_ORB` | `minecraft:paper` | 13,599,900 coins | 6,832,153 coins | - | - | - | - | `session-20261225-055051/122-woods-fishes-water-orbs.json` |
| 1185 | Wise Dragon Fragment | `WISE_DRAGON_FRAGMENT` | `minecraft:paper` | 16,150 coins | 14,099 coins | - | - | - | - | `session-20261225-055051/074-the-end-dragon-fragments.json` |
| 1186 | Wishing Compass | `WISHING_COMPASS` | `minecraft:paper` | 19.9 coins | 0.4 coins | - | - | - | - | `session-20261225-055051/046-mining-crystal-hollows.json` |
| 1187 | Wither Blood | `WITHER_BLOOD` | `minecraft:paper` | 1,470,095 coins | 1,201,036 coins | 5.4k in 1.3k offers | 27.9k in 1k orders | 5.7k insta-buys in 7d | 5.4k insta-sells in 7d | `session-20261225-055615/004-3-4-oddities-reforge-stones.json` |
| 1188 | Wither Catalyst | `WITHER_CATALYST` | `minecraft:paper` | 1,985,079 coins | 1,963,580 coins | - | - | - | - | `session-20261225-055051/080-catacombs-catacombs-misc.json` |
| 1189 | Wither Essence | `WITHER_ESSENCE` | `minecraft:player_head` | 1,949.6 coins | 1,792.2 coins | 38.8M in 1.1k offers | 2.6M in 96 orders | 40.1M insta-buys in 7d | 47.2M insta-sells in 7d | `session-20261225-055615/023-oddities-essence.json` |
| 1190 | Wither Shard | `WITHER_SHARD` | `minecraft:wither_skeleton_skull` | 302,171 coins | 234,818 coins | - | - | - | - | `session-20261225-055051/152-7-12-oddities-shards.json` |
| 1191 | Wither Shield | `WITHER_SHIELD` | `minecraft:paper` | 174,207,140 coins | 170,382,315 coins | - | - | - | - | `session-20261225-055051/135-modifiers-ability-scrolls.json` |
| 1192 | Wither Soul | `WITHER_SOUL` | `minecraft:paper` | 3,454.5 coins | 873.8 coins | - | - | - | - | `session-20261225-055051/071-crimson-isle-mob-drops.json` |
| 1193 | Wither Spectre Shard | `WITHER_SPECTRE_SHARD` | `minecraft:player_head` | 24,607 coins | 10,504 coins | - | - | - | - | `session-20261225-055051/152-7-12-oddities-shards.json` |
| 1194 | Wolf Tooth | `WOLF_TOOTH` | `minecraft:ghast_tear` | 1,616 coins | 1,557.2 coins | - | - | - | - | `session-20261225-055051/068-slayers-sven-packmaster.json` |
| 1195 | Wolverine Shard | `WOLVERINE_SHARD` | `minecraft:player_head` | 1,035,166 coins | 905,644 coins | - | - | - | - | `session-20261225-055051/154-9-12-oddities-shards.json` |
| 1196 | Wood Singularity | `WOOD_SINGULARITY` | `minecraft:player_head` | 6,700,000 coins | 6,085,004 coins | - | - | - | - | `session-20261225-055051/133-modifiers-item-upgrades.json` |
| 1197 | Woodchucker Shard | `WOODCHUCKER_SHARD` | `minecraft:player_head` | 5,572.9 coins | 2,357.7 coins | - | - | - | - | `session-20261225-055051/150-5-12-oddities-shards.json` |
| 1198 | Wooden Bait | `WOODEN_BAIT` | `minecraft:paper` | 24,290 coins | 10,001 coins | - | - | - | - | `session-20261225-055051/117-1-2-woods-fishes-baits.json` |
| 1199 | Woodlouse Shard | `WOODLOUSE_SHARD` | `minecraft:player_head` | 56,035 coins | 6,372.3 coins | - | - | - | - | `session-20261225-055051/150-5-12-oddities-shards.json` |
| 1200 | Woodpecker Shard | `WOODPECKER_SHARD` | `minecraft:player_head` | 294,919 coins | 228,002 coins | - | - | - | - | `session-20261225-055051/150-5-12-oddities-shards.json` |
| 1201 | Woodsplitter 6 | `WOODSPLITTER_6` | `minecraft:enchanted_book` | 10,923 coins | 1.1 coins | - | - | - | - | `session-20261225-055051/143-4-4-enchantments-normal-enc.json` |
| 1202 | Worm Bait | `WORM_BAIT` | `minecraft:paper` | 3,042.7 coins | 2,001.2 coins | - | - | - | - | `session-20261225-055051/117-1-2-woods-fishes-baits.json` |
| 1203 | Worm Membrane | `WORM_MEMBRANE` | `minecraft:paper` | 41,982 coins | 38,780 coins | - | - | - | - | `session-20261225-055051/119-woods-fishes-mob-drops.json` |
| 1204 | Wumpa Shard | `WUMPA_SHARD` | `minecraft:player_head` | 40,374 coins | 26,507 coins | - | - | - | - | `session-20261225-055051/157-12-12-oddities-shards.json` |
| 1205 | Wyvern Shard | `WYVERN_SHARD` | `minecraft:player_head` | 923,613 coins | 600,004 coins | - | - | - | - | `session-20261225-055051/156-11-12-oddities-shards.json` |
| 1206 | X | `X` | `minecraft:paper` | 34,998 coins | 17,500 coins | - | - | - | - | `session-20261225-055051/073-crimson-isle-special.json` |
| 1207 | X-Large Storage | `X_LARGE_STORAGE` | `minecraft:chest` | 18,073,366 coins | 2,201,001 coins | 37 in 6 offers | 8.8k in 285 orders | 5.1k insta-buys in 7d | 4.7k insta-sells in 7d | `session-20261225-055615/019-minion-upgrades-upgrade-slot.json` |
| 1208 | XX-Large Storage | `XX_LARGE_STORAGE` | `minecraft:chest` | 5,499,993 coins | 4,140,038 coins | 229 in 16 offers | 21.8k in 814 orders | 1.3k insta-buys in 7d | 388 insta-sells in 7d | `session-20261225-055615/019-minion-upgrades-upgrade-slot.json` |
| 1209 | XYZ Shard | `XYZ_SHARD` | `minecraft:player_head` | 61,093 coins | 44,820 coins | - | - | - | - | `session-20261225-055051/155-10-12-oddities-shards.json` |
| 1210 | Y | `Y` | `minecraft:paper` | 214,433 coins | 70,001 coins | - | - | - | - | `session-20261225-055051/073-crimson-isle-special.json` |
| 1211 | Yellow Goblin Egg | `YELLOW_GOBLIN_EGG` | `minecraft:paper` | 12,578 coins | 9,551.7 coins | - | - | - | - | `session-20261225-055051/043-mining-goblin-eggs.json` |
| 1212 | Yog Shard | `YOG_SHARD` | `minecraft:player_head` | 29,810 coins | 20,601 coins | - | - | - | - | `session-20261225-055051/147-2-12-oddities-shards.json` |
| 1213 | Yoggie | `YOGGIE` | `minecraft:paper` | 179.9 coins | 45.9 coins | - | - | - | - | `session-20261225-055051/046-mining-crystal-hollows.json` |
| 1214 | Young Dragon Fragment | `YOUNG_DRAGON_FRAGMENT` | `minecraft:paper` | 5,558.3 coins | 5,119.1 coins | - | - | - | - | `session-20261225-055051/074-the-end-dragon-fragments.json` |
| 1215 | Z | `Z` | `minecraft:paper` | 283,749 coins | 150,000 coins | - | - | - | - | `session-20261225-055051/073-crimson-isle-special.json` |
| 1216 | Zealot Bruiser Shard | `ZEALOT_BRUISER_SHARD` | `minecraft:player_head` | 6,590.3 coins | 3,552.8 coins | - | - | - | - | `session-20261225-055051/149-4-12-oddities-shards.json` |
| 1217 | Zealot Shard | `ZEALOT_SHARD` | `minecraft:player_head` | 10,956 coins | 7,912.7 coins | - | - | - | - | `session-20261225-055051/146-1-12-oddities-shards.json` |
| 1218 | Zombie Soldier Shard | `ZOMBIE_SOLDIER_SHARD` | `minecraft:zombie_head` | 6,677.5 coins | 5,044.1 coins | - | - | - | - | `session-20261225-055051/148-3-12-oddities-shards.json` |
| 1219 | Zombuddy Shard | `ZOMBUDDY_SHARD` | `minecraft:player_head` | 93,486 coins | 29,383 coins | - | - | - | - | `session-20261225-055051/153-8-12-oddities-shards.json` |

### 5.2 Additional Items Seen Only in Advanced Mode `▶` Category Previews (70 Items)

| # | Display Name | Normalized `itemId` | Preview Sell | Preview Buy | Sample Capture |
|---:|---|---|---|---|---|
| 1 | Bee Saliva | `BEE_SALIVA` | 500k | 2.9M | `session-20261225-055615/001-bazaar-oddities.json` |
| 2 | Bouncy Beach Ball | `BOUNCY_BEACH_BALL` | 45.9k | 88.4k | `session-20261225-055615/025-oddities-events.json` |
| 3 | Bowl of Fresh Air | `BOWL_OF_FRESH_AIR` | 5M | 6M | `session-20261225-055615/001-bazaar-oddities.json` |
| 4 | Brain Food | `BRAIN_FOOD` | 1.1M | 1.2M | `session-20261225-055615/001-bazaar-oddities.json` |
| 5 | Celestial Mason Jar | `CELESTIAL_MASON_JAR` | 1.1M | 1.5M | `session-20261225-055615/001-bazaar-oddities.json` |
| 6 | Chyme | `CHYME` | 145k | 849.3k | `session-20261225-055615/011-1-2-oddities-pet-upgrades.json` |
| 7 | Divine Gift | `DIVINE_GIFT` | 20.1M | 21.2M | `session-20261225-055615/001-bazaar-oddities.json` |
| 8 | Dwarven O's Block Bran | `DWARVEN_OS_BLOCK_BRAN` | 0 | 7k | `session-20261225-055615/001-bazaar-oddities.json` |
| 9 | Dwarven O's Gemstone Grahams | `DWARVEN_OS_GEMSTONE_GRAHAMS` | 1k | 27.3k | `session-20261225-055615/001-bazaar-oddities.json` |
| 10 | Dwarven O's Metallic Minis | `DWARVEN_OS_METALLIC_MINIS` | 65.3k | 330.1k | `session-20261225-055615/001-bazaar-oddities.json` |
| 11 | Dwarven O's Ore Oats | `DWARVEN_OS_ORE_OATS` | 0 | 794 | `session-20261225-055615/001-bazaar-oddities.json` |
| 12 | Epic Griffin Upgrade Stone | `EPIC_GRIFFIN_UPGRADE_STONE` | 8.6M | 14.3M | `session-20261225-055615/011-1-2-oddities-pet-upgrades.json` |
| 13 | Feast Burger with a Side of Deepfries | `FEAST_BURGER_WITH_A_SIDE_OF_DEEPFRIES` | 3.9M | 4.9M | `session-20261225-055615/001-bazaar-oddities.json` |
| 14 | Festering Maggot | `FESTERING_MAGGOT` | 456k | 1.5M | `session-20261225-055615/001-bazaar-oddities.json` |
| 15 | Giant Bouncy Beach Ball | `GIANT_BOUNCY_BEACH_BALL` | 24.1k | 110.9k | `session-20261225-055615/025-oddities-events.json` |
| 16 | Giant Copper Engine | `GIANT_COPPER_ENGINE` | 2.1M | 2.5M | `session-20261225-055615/011-1-2-oddities-pet-upgrades.json` |
| 17 | Giant Frog Treat | `GIANT_FROG_TREAT` | 480k | 1M | `session-20261225-055615/011-1-2-oddities-pet-upgrades.json` |
| 18 | Giant Honey Dipper | `GIANT_HONEY_DIPPER` | 1 | 350k | `session-20261225-055615/011-1-2-oddities-pet-upgrades.json` |
| 19 | Giant Iron Engine | `GIANT_IRON_ENGINE` | 2M | 5.6M | `session-20261225-055615/011-1-2-oddities-pet-upgrades.json` |
| 20 | Giant Pig's Ear | `GIANT_PIGS_EAR` | 2.1M | 11.8M | `session-20261225-055615/011-1-2-oddities-pet-upgrades.json` |
| 21 | Giant Seal Plushie | `GIANT_SEAL_PLUSHIE` | 8.4M | 17.7M | `session-20261225-055615/011-1-2-oddities-pet-upgrades.json` |
| 22 | Giant Sloth Claw | `GIANT_SLOTH_CLAW` | 1M | 1.7M | `session-20261225-055615/011-1-2-oddities-pet-upgrades.json` |
| 23 | Giant Witch Cauldron | `GIANT_WITCH_CAULDRON` | 63.7M | 105M | `session-20261225-055615/011-1-2-oddities-pet-upgrades.json` |
| 24 | Great Carrot Candy | `GREAT_CARROT_CANDY` | 97.4k | 171.7k | `session-20261225-055615/011-1-2-oddities-pet-upgrades.json` |
| 25 | Isopod Husk | `ISOPOD_HUSK` | 4.4M | 10M | `session-20261225-055615/001-bazaar-oddities.json` |
| 26 | Large Copper Engine | `LARGE_COPPER_ENGINE` | 1M | 2.5M | `session-20261225-055615/011-1-2-oddities-pet-upgrades.json` |
| 27 | Large Frog Treat | `LARGE_FROG_TREAT` | 525k | 0 | `session-20261225-055615/011-1-2-oddities-pet-upgrades.json` |
| 28 | Large Honey Dipper | `LARGE_HONEY_DIPPER` | 2 | 40.5k | `session-20261225-055615/011-1-2-oddities-pet-upgrades.json` |
| 29 | Large Iron Engine | `LARGE_IRON_ENGINE` | 104.4k | 1.8M | `session-20261225-055615/011-1-2-oddities-pet-upgrades.json` |
| 30 | Large Pig's Ear | `LARGE_PIGS_EAR` | 1.4k | 2.7M | `session-20261225-055615/011-1-2-oddities-pet-upgrades.json` |
| 31 | Large Seal Plushie | `LARGE_SEAL_PLUSHIE` | 3.5M | 10M | `session-20261225-055615/011-1-2-oddities-pet-upgrades.json` |
| 32 | Large Sloth Claw | `LARGE_SLOTH_CLAW` | 117k | 1.6M | `session-20261225-055615/011-1-2-oddities-pet-upgrades.json` |
| 33 | Large Witch Cauldron | `LARGE_WITCH_CAULDRON` | 10M | 94.3M | `session-20261225-055615/011-1-2-oddities-pet-upgrades.json` |
| 34 | Legendary Griffin Upgrade Stone | `LEGENDARY_GRIFFIN_UPGRADE_STONE` | 28.7M | 39.3M | `session-20261225-055615/011-1-2-oddities-pet-upgrades.json` |
| 35 | Magical Mushroom Soup | `MAGICAL_MUSHROOM_SOUP` | 200 | 2.7k | `session-20261225-055615/001-bazaar-oddities.json` |
| 36 | Medium Copper Engine | `MEDIUM_COPPER_ENGINE` | 500k | 1.9M | `session-20261225-055615/011-1-2-oddities-pet-upgrades.json` |
| 37 | Medium Frog Treat | `MEDIUM_FROG_TREAT` | 270k | 1M | `session-20261225-055615/011-1-2-oddities-pet-upgrades.json` |
| 38 | Medium Honey Dipper | `MEDIUM_HONEY_DIPPER` | 0 | 18k | `session-20261225-055615/011-1-2-oddities-pet-upgrades.json` |
| 39 | Medium Iron Engine | `MEDIUM_IRON_ENGINE` | 145.1k | 3.5M | `session-20261225-055615/011-1-2-oddities-pet-upgrades.json` |
| 40 | Medium Pig's Ear | `MEDIUM_PIGS_EAR` | 1 | 500k | `session-20261225-055615/011-1-2-oddities-pet-upgrades.json` |
| 41 | Medium Seal Plushie | `MEDIUM_SEAL_PLUSHIE` | 1 | 7M | `session-20261225-055615/011-1-2-oddities-pet-upgrades.json` |
| 42 | Medium Sloth Claw | `MEDIUM_SLOTH_CLAW` | 96.5k | 1.2M | `session-20261225-055615/011-1-2-oddities-pet-upgrades.json` |
| 43 | Medium Witch Cauldron | `MEDIUM_WITCH_CAULDRON` | 17M | 249M | `session-20261225-055615/011-1-2-oddities-pet-upgrades.json` |
| 44 | Metaphysical Serum | `METAPHYSICAL_SERUM` | 44.9k | 161.3k | `session-20261225-055615/001-bazaar-oddities.json` |
| 45 | Moby-Duck: Collector's Edition | `MOBY_DUCK_COLLECTORS_EDITION` | 4.1M | 6.7M | `session-20261225-055615/001-bazaar-oddities.json` |
| 46 | Mound of Seagrass | `MOUND_OF_SEAGRASS` | 3.5M | 59M | `session-20261225-055615/001-bazaar-oddities.json` |
| 47 | Mystical Mushroom Soup | `MYSTICAL_MUSHROOM_SOUP` | 4k | 10k | `session-20261225-055615/001-bazaar-oddities.json` |
| 48 | Mythic Griffin Upgrade Stone | `MYTHIC_GRIFFIN_UPGRADE_STONE` | 61.4M | 76.5M | `session-20261225-055615/011-1-2-oddities-pet-upgrades.json` |
| 49 | Oil Barrel | `OIL_BARREL` | 815 | 1.2k | `session-20261225-055615/001-bazaar-oddities.json` |
| 50 | Pet Cake | `PET_CAKE` | 5.8k | 150k | `session-20261225-055615/011-1-2-oddities-pet-upgrades.json` |
| 51 | Power Crystal | `POWER_CRYSTAL` | 8.7k | 479k | `session-20261225-055615/001-bazaar-oddities.json` |
| 52 | Rare Griffin Upgrade Stone | `RARE_GRIFFIN_UPGRADE_STONE` | 3M | 7M | `session-20261225-055615/011-1-2-oddities-pet-upgrades.json` |
| 53 | Scorched Power Crystal | `SCORCHED_POWER_CRYSTAL` | 465.6k | 526.1k | `session-20261225-055615/001-bazaar-oddities.json` |
| 54 | Simple Carrot Candy | `SIMPLE_CARROT_CANDY` | 3.5k | 8.2k | `session-20261225-055615/011-1-2-oddities-pet-upgrades.json` |
| 55 | Small Copper Engine | `SMALL_COPPER_ENGINE` | 88.5k | 747k | `session-20261225-055615/011-1-2-oddities-pet-upgrades.json` |
| 56 | Small Frog Treat | `SMALL_FROG_TREAT` | 10k | 350k | `session-20261225-055615/011-1-2-oddities-pet-upgrades.json` |
| 57 | Small Honey Dipper | `SMALL_HONEY_DIPPER` | 0 | 17k | `session-20261225-055615/011-1-2-oddities-pet-upgrades.json` |
| 58 | Small Iron Engine | `SMALL_IRON_ENGINE` | 415 | 351.7k | `session-20261225-055615/011-1-2-oddities-pet-upgrades.json` |
| 59 | Small Pig's Ear | `SMALL_PIGS_EAR` | 1 | 270k | `session-20261225-055615/011-1-2-oddities-pet-upgrades.json` |
| 60 | Small Seal Plushie | `SMALL_SEAL_PLUSHIE` | 0 | 6.6M | `session-20261225-055615/011-1-2-oddities-pet-upgrades.json` |
| 61 | Small Sloth Claw | `SMALL_SLOTH_CLAW` | 30k | 0 | `session-20261225-055615/011-1-2-oddities-pet-upgrades.json` |
| 62 | Small Witch Cauldron | `SMALL_WITCH_CAULDRON` | 2.7M | 8.4M | `session-20261225-055615/011-1-2-oddities-pet-upgrades.json` |
| 63 | Spotlite | `SPOTLITE` | 27.6M | 30M | `session-20261225-055615/001-bazaar-oddities.json` |
| 64 | Sunflower Oil | `SUNFLOWER_OIL` | 2.9k | 6.5k | `session-20261225-055615/001-bazaar-oddities.json` |
| 65 | Superb Carrot Candy | `SUPERB_CARROT_CANDY` | 857k | 1.2M | `session-20261225-055615/011-1-2-oddities-pet-upgrades.json` |
| 66 | Ultimate Carrot Candy | `ULTIMATE_CARROT_CANDY` | 611.6k | 2M | `session-20261225-055615/011-1-2-oddities-pet-upgrades.json` |
| 67 | Uncommon Griffin Upgrade Stone | `UNCOMMON_GRIFFIN_UPGRADE_STONE` | 1.7M | 3M | `session-20261225-055615/011-1-2-oddities-pet-upgrades.json` |
| 68 | Very Moldy Bread | `VERY_MOLDY_BREAD` | 3.8M | 4.8M | `session-20261225-055615/001-bazaar-oddities.json` |
| 69 | Vial of Venom | `VIAL_OF_VENOM` | 821k | 1.4M | `session-20261225-055615/001-bazaar-oddities.json` |
| 70 | Volta | `VOLTA` | 907 | 1.2k | `session-20261225-055615/001-bazaar-oddities.json` |
