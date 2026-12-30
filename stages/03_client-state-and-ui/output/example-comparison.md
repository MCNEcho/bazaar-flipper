# Reference Archive Comparison & Gap Analysis (Stage 03)

Static read-only inspection of all 3 archives in `Example Attempts/` compared against our Stage 02/03 mod ([engine-design.md](../../02_market-and-engine/output/engine-design.md), [client-flow.md](client-flow.md)). Every finding cites the exact archive and internal file path.

---

## 1. Archive Overview

| Archive | Language / Runtime | Target MC Version | Scope | Architecture |
|---|---|---|---|---|
| `auto-flipper-main.zip` | TypeScript / Node.js (`mineflayer` `^4.29.0`, `minecraft-protocol`) | Legacy 1.8.9 (`mineflayer`) | **Auction House only** | Headless bot connecting to **Coflnet WebSocket** (`src/coflSessionManager.ts`, `src/BAF.ts`). Zero local flip scoring or Hypixel REST API calls. |
| `flipperx-assist-main (1).zip` | Java 25 Fabric mod (+ `:v264` compat subproject) | MC `26.1–26.4` (`fabric.mod.json`) | **Bazaar + AH manual-assist HUD** *(no auto-clicking)* | Client Fabric mod streaming live container slots, inventory, scoreboard, and tablist (`ScreenReader.java`) over WebSocket (`AssistSocket.java`) to external **`flipperx.digital`** backend; renders slot highlights, ghost grids, and sign pre-fills. |
| `frikadellen-baf-121-main.zip` | Rust (`azalea-client` + `tokio` + Axum web server) | MC `1.21` protocol (`azalea-client`) | **Bazaar + Auction House** | Standalone headless protocol bot + local Axum web UI. Connects to **Coflnet WebSocket** (`wss://*.coflnet.com`) or private `baf-flip-finder` (`src/websocket/client.rs`) + optional `baf-backend` (`src/backend/mod.rs`). |

**Key structural contrast:** None of the 3 reference projects implement a standalone local Bazaar/AH market-scoring engine over Hypixel's public v2 REST endpoints (`api.hypixel.net/v2/skyblock/*`). All 3 outsource flip discovery and pricing formulas to external WebSockets (Coflnet or `flipperx.digital`), whereas our Stage 03 mod runs a fully self-contained, zero-third-party-backend engine (`FlipEngine` + `HypixelBazaarApiSource` + `HypixelAuctionApiSource` + `GuiBazaarMarketSource`).

---

## 2. Detailed Answers to Stage 03 Questions

### 2.1 Profit/hr, Fill Share, & Flip-Scoring Formulas
- **`auto-flipper-main.zip`:** Does **not** compute flip scores or profit/hr locally. `src/flipHandler.ts` consumes `{ id, startingBid, target, itemName, purchaseAt }` directly from Coflnet; `src/sellHandler.ts` lists items at the `price` sent by Coflnet's `createAuction` event (README notes Coflnet's median price minus an undercut).
- **`flipperx-assist-main (1).zip`:** Does **not** compute flip scores, fill share, or tax locally; `AssistClient.java` & `AssistState.java` render pre-computed `targets`, `profit`, `expected`, and `price` payloads pushed from `flipperx.digital` over `AssistSocket.java`. It only tracks local session realized profit (`Summary.java`, `ProfitPops.java`).
- **`frikadellen-baf-121-main.zip`:** Also delegates Bazaar/AH flip selection (`BazaarFlipRecommendation`, `Flip`) to Coflnet / `baf-flip-finder` (`src/websocket/client.rs`), **but** performs local safety/tracking calculations:
  - **Local Bazaar buy-cost & realized profit tracking (`src/bazaar_tracker.rs`):** Records weighted-average purchase `price_per_unit` per normalized item in `last_buy_costs` (persisted to `bazaar_buy_costs.json`) when buy orders are collected, then computes realized profit when the corresponding sell offer is collected (`src/profit.rs`, `ProfitTracker`).
  - **Unstackable item cap (`src/utils/string.rs` `is_unstackable_item`):** Detects `"enchanted book"` / `"ENCHANTMENT_*"` items (max stack = 1) and caps buy-order quantity to free player inventory slots so collected orders don't overflow.
  - **Price failsafes (`src/handlers/bazaar_flip_handler.rs:L36-39`):** Defines `PRICE_FAILSAFE_BUY_THRESHOLD = 0.9` and `PRICE_FAILSAFE_SELL_THRESHOLD = 1.1` to abort orders if quoted prices deviate >10% from the recommendation.

### 2.2 API Connections (Hypixel Bazaar & Auction House)
- **Hypixel v2 REST APIs:** **None** of the 3 archives poll `api.hypixel.net/v2/skyblock/bazaar`, `/auctions`, or `/auctions_ended`!
  - `frikadellen-baf-121-main.zip` only polls `https://status.hypixel.net/api/v2/summary.json` (`src/hypixel_status.rs`) during maintenance to decide when to reconnect.
- **External WebSockets used instead:**
  - `auto-flipper-main.zip`: Coflnet WebSocket (`src/coflSessionManager.ts`, `src/BAF.ts`).
  - `flipperx-assist-main (1).zip`: `flipperx.digital` WebSocket (`src/client/java/.../AssistSocket.java`, `AssistClient.java:L1577`).
  - `frikadellen-baf-121-main.zip`: Coflnet (`wss://sky.coflnet.com` / regional hosts with custom TLS connector, `src/websocket/client.rs:L33-92`) or private `baf-flip-finder` WebSocket.
- **Item / Name Normalization (`frikadellen-baf-121-main.zip`):** `src/utils/string.rs` (`remove_minecraft_colors`, `to_title_case`, `bazaar_search_term`, `vanilla_chat_text`) and `src/bot/client.rs:L11021` (`normalize_relist_match_name`) strip `§` color codes and normalize names for matching. Note: `flipperx-assist-main` `ScreenReader.java` + `GameUtil.describe()` sends item IDs, lore, and counts to the backend each tick.

### 2.3 Sign & Chat Input Handling
- **`auto-flipper-main.zip` (`src/sellHandler.ts:L122-125, L208-209`):** Listens for raw `open_sign_entity` protocol packet and immediately writes raw `update_sign` packet (`text1` = price/duration).
- **`flipperx-assist-main (1).zip` (`Port264.java` & `LegacyPort.java`):**
  - On MC `<26.4` (`LegacyPort.java`), uses **Mixin accessors** (`SignFieldAccessor` for `line` and `signField`) to call `field.selectAll(); field.insertText(text);`.
  - On MC `26.4` (`Port264.java`), iterates `sign.children()` for focused `EditBox` and calls `box.insertText(text)`.
  - Uses `HeldMenu.java` to visually cover the brief flash when a sign closes and transitions back to a menu (`SIGN_MS = 1500`).
  - Never auto-submits signs (`"manual use only"`).
- **`frikadellen-baf-121-main.zip` (`src/bot/sign_text.rs`, `src/bot/client.rs`):** Sends a raw vanilla-formatted `ServerboundSignUpdatePacket` in response to `BlockUpdate` + `OpenSignEditor` packets; includes explicit `vanilla_chat_text()` sanitization (`src/utils/string.rs`) dropping `§`, control chars, and `DEL` so Hypixel never kicks with `"Illegal characters in chat"`.

### 2.4 Order Lifecycle, Relisting, Outbid/Undercut Detection & Error Recovery
- **`auto-flipper-main.zip`:**
  - Tracks **Purse** directly from scoreboard sidebar (`src/BAF.ts:L191`: searches for `Purse:` or `Piggy:`).
  - Uses a **1-hour idle watchdog** (`src/ingameMessageHandler.ts:L235`: `setNothingBoughtFor1HourTimeout`) and chat triggers (`bought`, `sold`, claim via `/ah` -> `Your Bids` / `Manage Auctions` cauldron claim-all).
  - Pre-clicks `BED` auctions (`src/flipHandler.ts:L23-56`) by waiting until `flip.purchaseAt` minus `BED_MULTIPLE_CLICKS_DELAY`.
- **`flipperx-assist-main (1).zip`:**
  - **Scoreboard & Tablist (`ScreenReader.java`):** Reads sidebar lines (`Purse:` / `Piggy:`), `Cookie Buff` active/time-left from tablist header/footer, and `Forges` slots from tablist.
  - **Misclick & Lock guards (`Misclick.java`, `Locks.java`, `SlotClickMixin.java`):** Intercepts clicks in Mixins to block accidental misclicks off the target slot when assist mode is active.
  - **Lag telemetry (`net/Lag.java`):** Records packet gaps (`PACKET_GAP_MS`) to detect server lag spikes.
- **`frikadellen-baf-121-main.zip`:**
  - **Purse reading (`src/bot/client.rs:L1557`, `L2328`):** Parses `Purse:` / `Piggy:` from scoreboard sidebar teams (`prefix + suffix`) with comma stripping.
  - **ManageOrders lifecycle (`src/bot/client.rs:L5153-5220`, `L7502-8038`, `L10674-10711`):**
    - Retries `/bz` once if no window opens within `5s` (`L5215`).
    - Internal `manage_orders_deadline` (`L10674`) aborts and resets to `Idle` if stuck.
    - Unexpected window title recovery (`L8031`: closes window and re-runs `/bz`).
    - **Age-based stale/outbid order cancellation (`L7591-7606`, `L7810-7950`):** Protects orders younger than `MIN_ORDER_AGE_BEFORE_CANCEL_SECS` (~5 min), then cancels orders exceeding `bazaar_order_cancel_minutes_per_million` (patiently scales wait time with order coin value!).
    - **Partial-fill collect-then-cancel (`L7860-7945`):** In `Order options`, clicks `Collect` first on partially filled orders, then clicks `Cancel` on the remainder.
    - **Cancel flicker suppression (`src/bazaar_tracker.rs:L26`, `CANCEL_SUPPRESS_SECS = 30`):** Suppresses re-adding an order from a pre-cancel `Co-op Bazaar Orders` snapshot.
    - **Cookie / Booster check + buy (`L8133-8156`):** Checks purse before `/bz Booster Cookie`.
    - **AH Relist-after-cancel (`L11001-11195`):** Cancels stale/undercut AH listings, waits up to `8s` for item to reappear in cached inventory, then re-lists at updated price.

### 2.5 Direct Mode vs Advanced Mode & Bazaar Navigation
- **None of the 3 examples mention `Direct Mode` vs `Advanced Mode`** (because none parse Bazaar prices from product-list lore — they either get prices from Coflnet/FlipperX or go straight to an item!).
- **Bazaar Navigation (`frikadellen-baf-121-main.zip` `src/bot/client.rs:L5008-5046`, `L8156`, `src/utils/string.rs:L95`):**
  - Uses **`/bz <bazaar_search_term>`** directly from chat! When passing the **item tag** (e.g., `/bz ENCHANTED_WHEAT`), Hypixel opens the item's detail screen directly (skipping both `Search` sign input and search results grid); when passing the **title-cased display name** (e.g., `/bz Booster Cookie`), it opens the Bazaar search results directly (still skipping `/bz` -> click `Search` `45` -> sign input!).
  - Note `vanilla_chat_text` strips `§` codes first because `/bz §cRed Gift` kicked an account on Hypixel (`src/utils/string.rs:L113`).

---

## 3. Gap Analysis vs Our Current Stage 03 Code

### 3.1 High-Value Ideas to Adopt Before / During Stage 04
1. **`/bz <item>` direct navigation fast-path:** Instead of `/bz` -> wait -> click `Search` (`45`) -> type on `AbstractSignEditScreen` -> wait -> click search result, try `sendCommand("bz $itemId")` or `sendCommand("bz $displayName")` first (with fallback to `Search` sign if the clone server doesn't support `/bz <arg>`). Saves 3–4 screen transitions (~1.5s) per order! *(Verify `/bz <arg>` on clone server in Stage 04 first run.)*
2. **Scoreboard Purse reading (`Purse:` / `Piggy:`):** Read `Minecraft.level.scoreboard` (`DisplaySlot.SIDEBAR`) in `BazaarClientController` (just like `ScreenReader.java` and `client.rs:L1557`) so `maxOrderBudgetCoins` and buy-order sizing (`qty = floor(min(maxOrderBudgetCoins, purse) / price)`) never try to place an order exceeding actual purse coins!
3. **Unstackable item qty cap (`isUnstackableItem`):** Cap buy-order quantity for Enchanted Books (`enchanted_book` / `"Enchanted Book"` / single-stack items) to available free player inventory slots (`<= 36`) so claiming doesn't overflow inventory (learned from `frikadellen` `src/utils/string.rs`).
4. **Age-based stale/outbid order cancellation + partial-fill collect-then-cancel:** In `BazaarAutomationEngine` `ManageOrders` / `auto` loop, track placed order timestamps + prices; if an open order goes unfilled past a configurable age threshold (`staleOrderMinutes`) or gets undercut/outbid in `Order options` (`Top Offers` / `Top Orders`), collect any partial fill first, then cancel and optionally re-place at top of book!
5. **Bazaar `product_id <-> displayName` normalization & sign-price deviation failsafe:** Normalize Hypixel API `product_id` (`ENCHANTED_WHEAT`, `INK_SACK:3` -> `"Cocoa Beans"`) with `displayName` aliases, and verify the live `Top Order +0.1` / `Best Offer -0.1` price on the price-picker screen against `FlipEngine`'s expected price (`±10%` failsafe) before clicking `Confirm Buy Order` / `Confirm Sell Offer`.
6. **Sanitized chat/sign text helper (`isAllowedChatCharacter`):** Ensure any string sent via `sendCommand` or `AbstractSignEditScreen` strips `§`, control chars, and `DEL` so malformed item names can never trigger a server kick.

### 3.2 Things Our Stage 03 Mod Already Handles Better
1. **True Minecraft `26.3` unobfuscated APIs with zero Mixins:** `flipperx-assist-main` relies on Mixin accessors (`SignFieldAccessor`, `SlotClickMixin`, `HoveredSlotAccessor`) and a separate `:v264` compatibility shim; our mod uses pure verified MC `26.3` / Fabric `0.170.0+26.3` public APIs (`ClientCommands`, `Gui.screen()`, `MultiPlayerGameMode.handleContainerInput`, `HudElementRegistry`, `AbstractSignEditScreen.charTyped` + `onClose()`).
2. **Self-contained local flip engine & official Hypixel v2 REST connectors:** Zero dependency on Coflnet auth/rate-limits or paid third-party WebSockets (`flipperx.digital` / `baf-backend`).
3. **Real clone-server 309-capture fixture verification:** We explicitly handle `Direct Mode` vs `Advanced Mode` auto-switching (`slot 34/43/52` & `Bazaar ➜ Settings` `slot 15`), `Loading...` placeholder frames, `Sell Instantly` omitting `Price per unit:` when items are held, and the `Confirm` `WARNING` `5s` barrier countdown (`162-bazaar-settings.json`, `060-confirm.json` -> `065-confirm.json`).
4. **Nullable volume semantics (`Double?`):** Unlike blind `0.0` defaults, unknown-volume items from Direct Mode or Item Detail bypass `minHourlyVolume` cleanly without disappearing while `API` / `HYBRID` mode supplies full 7-day volumes.

### 3.3 Red Flags & Anti-Patterns to Explicitly AVOID
1. **Raw packet forgery / `window_click` NBT spoofing (`auto-flipper-main/src/fastWindowClick.ts`):** Forging `window_click` with hardcoded 1.8.9 NBT (`blockId: 371`, `§` strings) and pre-clicking beds breaks on MC `26.3`, violates server expectations, and causes instant desync kicks. Always use `MultiPlayerGameMode.handleContainerInput` on verified live menu slots.
2. **Self-signed TLS bypass (`frikadellen/src/websocket/client.rs:L86` `cofl_tls_connector`) & external closed backends:** Never disable TLS certificate verification or stream player inventory/scoreboard data to third-party servers (`flipperx.digital` / `baf-backend`).
3. **Stealth / evasion hacks (`frikadellen/src/stealth.rs` session-time spoofing) & `SlotClickMixin` overrides:** Unnecessary complexity and brittle across MC versions.
4. **Hardcoded legacy 1.8.9 / 1.21 slot assumptions without title/lore verification:** Always verify slot `displayName` / `lore` before clicking (e.g., checking `"Buy Order"` / `"Confirm"` / `"Cancel Order"` rather than blindly clicking slot `13` or `11`).
