# Stage 03 Client Flow - Coflnet, Hypixel APIs, Automation, Safety & HUD

Design contract for `03_client-state-and-ui` (including Stage 03 polish upgrades), built on verified MC `26.3` / Fabric `0.170.0+26.3` signatures ([api-stage03.md](api-stage03.md), [api-stage03-polish.md](api-stage03-polish.md)) and the 309 captured Bazaar fixtures.

## 1. Market Sources (`market/`)

Selectable via `ModConfig.marketSourceMode` (`COFLNET` default | `HYBRID` | `API` | `GUI`, live command `/bzflip source <coflnet|hybrid|api|gui>`):

- **`CoflnetBazaarSource`** (`implements MarketSource`, pure JSON + standard-TLS `HttpClient`, zero credentials required):
  - Polls Coflnet public REST (`GET <coflnetApiBaseUrl>/api/items/bazaar/tags` + batched `GET /api/bazaar/{itemTag}/snapshot`, respecting Coflnet polarity: `buyPrice` -> `buyOrderPrice`, `sellPrice` -> `sellOfferPrice`, `buyMovingWeek / 168.0`, `sellMovingWeek / 168.0`).
  - Optional **`CoflnetWebSocketClient`** (`wss://sky.coflnet.com/modsocket`, **standard verified TLS — no TLS bypass**): activates **only** when `coflnetSessionToken` is non-blank in `config.json`; handles `ping`/`pong`, `loggedIn`, `bazaarFlip`/`bzRecommend`/`placeOrder`, and `cancelOrder` envelopes.
- **`HypixelBazaarApiSource`** (`/v2/skyblock/bazaar`) & **`HypixelAuctionApiSource`** (`/v2/skyblock/auctions`, `/v2/skyblock/auctions_ended`) with default `apiBaseUrl = "https://api.hypixel.net"`.
- **`HybridMarketSource`** (`implements MarketSource`):
  - `COFLNET` (default): prioritizes Coflnet REST/WS + live GUI overrides, falling back to Hypixel v2 Bazaar API for tags not yet polled in the current Coflnet REST batch so full market coverage is immediate.
  - `HYBRID` / `API` / `GUI`: Hypixel+GUI merge, Hypixel-only, or GUI-only fallbacks.

## 2. Bazaar Navigation Modes (`BazaarNavigationMode`)

Configurable in `config.json` (`bazaarNavigationMode`) and live via `/bzflip nav <direct|menu|search>`:

1. **`SEARCH_SIGN` *(default)*:** `/bz` -> click `Search` (`45`) -> type sanitized item name on `AbstractSignEditScreen` -> click matching tile.
2. **`DIRECT_COMMAND`:** sends `/bz <sanitizedItemName>` directly -> handles Item Detail or search-results grid.
3. **`MENU_TRAVERSAL`:** `/bz` -> clicks Category Tab (`Farming`/`Mining`/`Combat`/`Woods & Fishes`/`Oddities`) -> clicks subgroup tile(s) -> clicks item tile, backed by a compact `bazaar_routes.json` extracted from the 309 captures (automatic fallback to `SEARCH_SIGN` if an item has no mapped route).

## 3. Sign Input, Sanitization & Automation Safety (`client/`, `engine/`)

- **Chat & sign sanitization (`TextSanitizer.vanillaChatText`):** Strips `§` + formatting code char, control characters (`< 0x20`), and `DEL` (`0x7F`) before every `sendCommand`, `sendChat`, and sign input.
- **Native MC `26.3` sign submission (zero Mixins/reflection):** Clears line 0 via verified SDL `KeyEvent(KEY_A, KEYCODE_A, EDIT_SHORTCUT_KEY_MODIFIER)` + `KeyEvent(KEY_BACKSPACE, KEYCODE_BACKSPACE, 0)`, types sanitized chars via `charTyped(CharacterEvent(ch.code))`, and calls `onClose()` (which sends `ServerboundSignUpdatePacket` while preserving server lines 1–3).
- **Direct Mode -> Advanced Mode auto-switch:** Detects `"Direct Mode"` (`minecraft:iron_ore`) on product-list slots `34`/`43`/`52`, `Bazaar ➜ Settings` slot `15`, or main category Direct Mode tiles and switches to `"Advanced Mode"` (`minecraft:gold_ore`).
- **Live Scoreboard Purse (`ScoreboardPurseReader`):** Reads `ClientLevel.scoreboard` (`DisplaySlot.SIDEBAR`) for `Purse:` / `Piggy:`. Effective buy budget = `min(maxOrderBudgetCoins, livePurse)`. When `requireLivePurseForAutoBuy = true` (default) and purse is unreadable, auto-buy pauses safely instead of risking overspend.
- **`±10%` Confirm Price Failsafe:** Parses echoed `"Price per unit: <num> coins"` from slot `13` lore on `Confirm Buy Order` / `Confirm Sell Offer`; aborts and closes screen if missing or deviating by `> confirmPriceTolerancePercent` (`10.0%`) from expected price.
- **Unstackable Item Qty Cap (`UnstackableItems`):** Detects Enchanted Books / single-stack Bazaar items and caps buy-order quantity to live free main-inventory slots (`0..35`, `<= 36`; aborts if 0 free slots).
- **Stale/Outbid Order Lifecycle (`BazaarOrderTracker`):** Tracks order creation times & expected prices; protects orders younger than `minOrderAgeBeforeCancelSec` (`300s` = 5 min); scales stale timeout with order value (`orderCancelMinutesPerMillion = 15.0`); in `Order options`, clicks `Collect`/`Claim` before `Cancel Order` on partially filled orders; suppresses re-adding cancelled orders for `cancelSuppressSec` (`30s`).

## 4. Commands, Keybinds, HUD & Telemetry

- **Commands (`/bzflip`):** `status`, `top [count]`, `hud`, `reload`, `api refresh`, `source <coflnet|hybrid|api|gui>`, `nav <direct|menu|search>`, `auto start|stop`, `order buy <qty> <item>`, `order sell <item>`, `order manage`, `capture start|stop`.
- **Keybinds:** `H` toggle HUD, `K` immediate emergency stop.
- **HUD (`ui/FlipHudOverlay.kt`):** `HudElementRegistry.addLast` + `GuiGraphicsExtractor` showing state, active source/nav mode, live purse, tax tier, BZ/AH counts, Top 5 flips, Needs Volume count, and active orders.
- **Telemetry (`telemetry/ModTelemetry.kt`):** SLF4J + rotating `.minecraft/config/bazaar_flipper/debug.log`.
