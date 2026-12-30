# Stage 03 Polish Verified APIs, Coflnet Schemas & Order Options Maps

All MC `26.3` signatures below were verified directly with JDK 25 `javap` (`C:\Program Files\Zulu\zulu-25\bin\javap.exe`) against `minecraft-merged-7a85c54fc6-26.3.jar`. Coflnet REST endpoints were verified from `sky.coflnet.com/api` OpenAPI docs; Coflnet WebSocket envelopes were verified from `Example Attempts/frikadellen-baf-121-main.zip`; `Co-op Bazaar Orders` & `Order options` slot maps were verified from `runs/run-001-bazaar-captures/session-20261225-055812/`.

> [!IMPORTANT]
> **Critical MC `26.3` SDL Input Discovery (would fail silently if GLFW constants were used):**
> Minecraft `26.3` uses **SDL** (`SDLEventHandler`, `org.lwjgl.sdl.SDLKeyboard`), NOT GLFW, for keyboard events!
> - `KeyEvent(int key, int keycode, int modifiers)` takes **SDL scancode** (`KEY_A = 4`, `KEY_BACKSPACE = 42`), **SDL keycode** (`KEYCODE_A = 97`, `KEYCODE_BACKSPACE = 8`), and **SDL modifier mask** (`MOD_CONTROL = 192` / `InputQuirks.EDIT_SHORTCUT_KEY_MODIFIER`).
> - `TextFieldHelper.keyPressed(KeyEvent)` checks `shortcutKey()` (`keycode`) against `InputConstants.KEYCODE_BACKSPACE` (`8`) and `InputQuirks.EDIT_SHORTCUT_KEY_MODIFIER` + `InputConstants.KEYCODE_A` (`97`), NOT GLFW `2` or `65`!

---

## 1. Coflnet Public REST API (`sky.coflnet.com`)

Verified from `https://sky.coflnet.com/api` (OAS 3.0 spec at `/api/swagger/v1/swagger.json`):

- **No bulk all-items Bazaar snapshot endpoint exists in the public REST API** (`GET /api/bazaar/` is not a root list route; bulk snapshots come from Hypixel `/v2/skyblock/bazaar` or WebSocket).
- **Available Bazaar REST endpoints:**
  - `GET https://sky.coflnet.com/api/items/bazaar/tags` — returns list of tradeable Bazaar `itemTag` strings (updated hourly).
  - `GET https://sky.coflnet.com/api/items` — returns item catalog (tags, display names, Bazaar vs Auction House).
  - `GET https://sky.coflnet.com/api/bazaar/{itemTag}/snapshot` *(optional `?timestamp=...`)* — real-time/historical single-item snapshot.
  - `GET https://sky.coflnet.com/api/bazaar/{itemTag}/history/{hour|day|week}` and `/history`.
  - *(Gated/heavy endpoints accept `Authorization: Bearer <token>`.)*
- **`/api/bazaar/{itemTag}/snapshot` JSON schema:**
  ```json
  {
    "productId": "GOLD_BLOCK",
    "buyPrice": 10.5,
    "buyVolume": 150000,
    "buyMovingWeek": 2500000,
    "buyOrdersCount": 12,
    "sellPrice": 11.2,
    "sellVolume": 200000,
    "sellMovingWeek": 3000000,
    "sellOrdersCount": 8,
    "timeStamp": "2026-12-07T10:30:00Z",
    "buyOrders": [{ "amount": 500000, "pricePerUnit": 10.5, "orders": 3 }],
    "sellOrders": [{ "amount": 600000, "pricePerUnit": 11.2, "orders": 5 }]
  }
  ```
  - **Note on Coflnet snapshot field polarity:** In Coflnet's `/api/bazaar/{itemTag}/snapshot`, `buyPrice` (`10.5`, `buyOrders`) is the **top buy order** (`BazaarQuote.buyOrderPrice`) and `sellPrice` (`11.2`, `sellOrders`) is the **lowest sell offer** (`BazaarQuote.sellOfferPrice`) — the **opposite** of Hypixel `/v2/skyblock/bazaar` `quick_status`! Always check `buyPrice <= sellPrice` or use `buyOrders[0]` / `sellOrders[0]` accordingly.

---

## 2. Coflnet WebSocket Protocol (`wss://sky.coflnet.com/modsocket`)

Verified from `Example Attempts/frikadellen-baf-121-main.zip` (`src/websocket/client.rs`, `src/types.rs`) using **standard verified TLS** (NO custom trust-all TLS bypass):

- **Connection URL:**
  `wss://sky.coflnet.com/modsocket?player=<ign>&version=<modVersion>&SId=<sessionId>`
- **Incoming JSON Envelope:**
  ```json
  { "type": "<msg_type>", "data": "<JSON-encoded string>" }
  ```
- **Relevant `type` values:**
  - `"ping"` -> reply `{"type":"pong","data":<data>}`
  - `"loggedIn"` -> `data` JSON has `"verified": true`
  - `"bazaarFlip"` / `"bzRecommend"` / `"placeOrder"` -> `data` JSON parses to:
    - `itemName` (aliases `item`, `name`), `itemTag` (optional), `amount`, `pricePerUnit` (aliases `price`, `unitPrice`; may be comma-formatted string), `totalPrice` (optional), `isBuyOrder` (alias `isBuy`), `isSell` (optional; `isBuyOrder = !isSell` if present)
  - `"cancelOrder"` -> `BazaarFlipRecommendation` of an open order to cancel
  - `"flip"` -> AH flip JSON
  - `"writeToChat"` -> chat prompt / auth URL (`https://sky.coflnet.com/authmod?...`)

---

## 3. MC `26.3` Scoreboard Sidebar API (Purse Reading)

Verified from `minecraft-merged-7a85c54fc6-26.3.jar`:

- `net.minecraft.client.multiplayer.ClientLevel`:
  - `public Scoreboard getScoreboard();`
- `net.minecraft.world.scores.DisplaySlot` (`enum`):
  - `DisplaySlot.SIDEBAR`
- `net.minecraft.world.scores.Scoreboard`:
  - `public Objective getDisplayObjective(DisplaySlot slot);`
  - `public Collection<PlayerScoreEntry> listPlayerScores(Objective objective);`
  - `public PlayerTeam getPlayersTeam(String owner);`
- `net.minecraft.world.scores.PlayerScoreEntry` (`record`):
  - `public String owner();`
  - `public int value();`
  - `public Component display();`
  - `public Component ownerName();`
  - `public boolean isHidden();`
- `net.minecraft.world.scores.PlayerTeam` (`extends Team`):
  - `public static MutableComponent formatNameForTeam(Team team, Component name);`
  - `public Component getPlayerPrefix();`
  - `public Component getPlayerSuffix();`
- **Purse extraction pattern (MC `26.3`):**
  ```kotlin
  val sb = client.level?.scoreboard ?: return null
  val obj = sb.getDisplayObjective(DisplaySlot.SIDEBAR) ?: return null
  for (entry in sb.listPlayerScores(obj)) {
      val team = sb.getPlayersTeam(entry.owner())
      val line = PlayerTeam.formatNameForTeam(team, Component.literal(entry.owner())).string
      // Check "Purse: " or "Piggy: ", strip commas, parse Double
  }
  ```

---

## 4. MC `26.3` Player Inventory Free Slot Count

Verified from `net.minecraft.world.entity.player.Inventory`:

- `public static final int INVENTORY_SIZE;` *(36 main inventory slots: 0..8 hotbar + 9..35 storage)*
- `public NonNullList<ItemStack> getNonEquipmentItems();` *(36 main inventory `ItemStack`s)*
- `public ItemStack getItem(int slot);`
- `public int getContainerSize();`
- **Free main-inventory slot count:**
  ```kotlin
  val inv = player.inventory
  val freeSlots = (0 until Inventory.INVENTORY_SIZE).count { inv.getItem(it).isEmpty }
  ```

---

## 5. MC `26.3` Defensive Sign Line-0 Clear

Verified from `AbstractSignEditScreen.keyPressed`, `TextFieldHelper.keyPressed`, `InputWithModifiers`, `InputQuirks`, and `InputConstants`:

- `net.minecraft.client.input.KeyEvent(int key, int keycode, int modifiers)` (`record`)
- `net.minecraft.client.input.InputQuirks.EDIT_SHORTCUT_KEY_MODIFIER` (`public static final int`)
- `com.mojang.blaze3d.platform.InputConstants`:
  - `KEY_A = 4`, `KEYCODE_A = 97`
  - `KEY_BACKSPACE = 42`, `KEYCODE_BACKSPACE = 8`
  - `MOD_CONTROL = 192`
- **Safe line-0 clear + type + submit pattern (no Mixins, no reflection):**
  ```kotlin
  signScreen.keyPressed(KeyEvent(InputConstants.KEY_A, InputConstants.KEYCODE_A, InputQuirks.EDIT_SHORTCUT_KEY_MODIFIER))
  signScreen.keyPressed(KeyEvent(InputConstants.KEY_BACKSPACE, InputConstants.KEYCODE_BACKSPACE, 0))
  for (ch in text) {
      signScreen.charTyped(CharacterEvent(ch.code))
  }
  signScreen.onClose()
  ```

---

## 6. Exact `Co-op Bazaar Orders` & `Order options` Slot Maps (From Captures)

Verified from `runs/run-001-bazaar-captures/session-20261225-055812/` (`011`, `012`, `021`, `022`, `026`, `027`, `028`, `050`, `051`, `052`):

- **`Co-op Bazaar Orders` (`36` slots):**
  - Order rows sit in interior slots `10..16`, `19..25`.
  - **Filled BUY order** (`021-co-op-bazaar-orders.json` slot `19`):
    - `displayName`: `"BUY Enchanted Wheat"`
    - `lore`: `"Worth 4.4k coins"`, `"Order amount: 10x"`, `"Filled: 10/10 100%!"`, `"Price per unit: 435.3 coins"`, `"You have 10 items to claim!"`, `"Right-click for options!"`, `"Left-click to claim into inventory!"`, `"Shift Left-click to claim into Sacks!"`.
  - **Unfilled BUY order** (`011` slot `19` / `021` slot `20`):
    - `displayName`: `"BUY Wheat"`
    - `lore`: `"Worth 448 coins"`, `"Order amount: 640x"`, `"Price per unit: 0.7 coins"`, `"By: ..."`, `"Click to view options!"`.
  - **Unfilled SELL offer** (`026` slot `10`):
    - `displayName`: `"SELL Enchanted Wheat"`
    - `lore`: `"Worth 6.7k coins"`, `"Offer amount: 10x"`, `"Price per unit: 681.2 coins"`, `"By: ..."`, `"Click to view options!"`.
  - Bottom controls: `30` `Go Back` (`To Bazaar`), `31` `Close`, `32` `Claim All Coins` (`minecraft:hopper`).
- **`Order options` (`36` slots):**
  - **Unfilled BUY order** (`012-order-options.json`, `027-order-options.json`):
    - Slot `11`: `[minecraft:green_terracotta]` `displayName = "Cancel Order"`, `lore = ["You will be refunded 448.0 coins", "from 640x missing items."]`
    - Slot `15`: `[minecraft:name_tag]` `displayName = "Flip Order"`, `lore = ["Directly create a new sell offer for", "640x products.", "", "Current unit price: 0.7 coins", "", "Top Offers:", "- 2.9 coins each | ...", ..., "This order can't be flipped until it is filled!"]`
  - **Unfilled SELL offer** (`050-order-options.json`):
    - Slot `13`: `[minecraft:green_terracotta]` `displayName = "Cancel Order"`, `lore = ["You will be refunded 10x items."]`
  - **Partially filled order handling (from `frikadellen` + dynamic slot scan):** Scan interior slots by `displayName` / `lore` rather than hardcoding slot indices — if a `"Collect"` / `"Claim"` button is present alongside `"Cancel Order"`, click collect first, wait for update, then click `"Cancel Order"`.
  - Bottom controls: `30` `Go Back` (`To Co-op Bazaar Orders`), `31` `Close`.
