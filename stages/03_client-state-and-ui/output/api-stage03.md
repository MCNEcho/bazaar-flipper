# Stage 03 Verified APIs, Automation Slot Maps & Hypixel v2 Schemas (`26.3` / `0.170.0+26.3`)

All Java/Minecraft/Fabric signatures below were verified directly with JDK 25 `javap` (`C:\Program Files\Zulu\zulu-25\bin\javap.exe`) against Loom's cached unobfuscated Minecraft `26.3` jar (`minecraft-merged-7a85c54fc6-26.3.jar`) and Fabric API `0.170.0+26.3` module jars. All Bazaar slot maps were verified directly from `runs/run-001-bazaar-captures/`.

> [!IMPORTANT]
> **Critical 26.3 API changes vs older MC/Fabric versions (every one would fail to compile if guessed):**
> 1. **Slot clicks:** `MultiPlayerGameMode.handleContainerInput(int, int, int, ContainerInput, Player)` (NOT `handleInventoryMouseClick`) and `net.minecraft.world.inventory.ContainerInput` (NOT `ClickType`).
> 2. **HUD rendering:** `HudElementRegistry.addLast(Identifier, HudElement)` (NOT `HudRenderCallback`) with `HudElement.extractRenderState(GuiGraphicsExtractor, DeltaTracker)`.
> 3. **Drawing text/rects:** `GuiGraphicsExtractor.text(Font, String, int, int, int)` / `fill(int, int, int, int, int)` / `outline(...)` (NOT `GuiGraphics.drawString`).
> 4. **Keybindings:** `KeyMappingHelper.registerKeyMapping(KeyMapping)` (NOT `KeyBindingHelper.registerKeyBinding`), `InputConstants.Type.KEYBOARD` (NOT `KEYSYM`), and `KeyMapping` takes `KeyMapping.Category` (NOT `String`).
> 5. **Sign update packet:** `ServerboundSignUpdatePacket(BlockPos, List<String>, SignTextSlot)` (NOT `(BlockPos, boolean, String, String, String, String)`). Typing into `AbstractSignEditScreen` via `charTyped(CharacterEvent(ch.code))` + `onClose()` triggers `removed()` to send the packet automatically with zero Mixins or reflection.

---

## 1. Automated Container Clicking & Closing (MC `26.3`)

- **`net.minecraft.client.multiplayer.MultiPlayerGameMode`**
  - `public void handleContainerInput(int containerId, int slotIndex, int button, ContainerInput input, Player player);`
  - Left-click: `button = 0`, `input = ContainerInput.PICKUP`
  - Right-click: `button = 1`, `input = ContainerInput.PICKUP`
  - Shift-left-click: `button = 0`, `input = ContainerInput.QUICK_MOVE`
- **`net.minecraft.world.inventory.ContainerInput`** (`enum`)
  - Constants: `PICKUP`, `QUICK_MOVE`, `SWAP`, `CLONE`, `THROW`, `QUICK_CRAFT`, `PICKUP_ALL`
- **`net.minecraft.client.player.LocalPlayer`**
  - `public void closeContainer();` *(sends close packet & closes screen cleanly)*
  - `public void clientSideCloseContainer();`
  - `public AbstractContainerMenu containerMenu;` *(inherited from `Player`)*
- **`net.minecraft.client.gui.screens.inventory.AbstractContainerScreen<T>`**
  - `public T getMenu();` -> `menu.containerId` (`int`), `menu.slots` (`NonNullList<Slot>`)

---

## 2. Client Chat / Command Sending & Receiving (`26.3` + `fabric-message-api-v1`)

- **Sending commands & chat (`net.minecraft.client.player.LocalPlayer` -> `ClientPacketListener`):**
  - `LocalPlayer.connection` (`public final ClientPacketListener connection;`)
  - `ClientPacketListener.sendCommand(String command)` *(pass `"bz"` without leading `/`)*
  - `ClientPacketListener.sendChat(String message)`
  - `ClientPacketListener.send(Packet<?> packet)` *(inherited from `ClientCommonPacketListenerImpl`)*
- **Receiving server/game chat (`fabric-message-api-v1-7.1.4+12f409e25d.jar`):**
  - `net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents`
    - `public static final Event<ClientReceiveMessageEvents.Game> GAME;`
    - `ClientReceiveMessageEvents.Game`: `void onReceiveGameMessage(Component message, boolean overlay)` *(server system messages such as Bazaar order fills, cooldowns, claims; skip when `overlay == true` if actionbar)*
    - `public static final Event<ClientReceiveMessageEvents.Chat> CHAT;`
    - `ClientReceiveMessageEvents.Chat`: `void onReceiveChatMessage(Component message, PlayerChatMessage signedMessage, GameProfile sender, ChatType.Bound params, Instant receptionTimestamp)`

---

## 3. Sign Input Screen (`Custom Amount` / `Custom Price` in MC `26.3`)

Verified from `AbstractSignEditScreen` (`javap -c -p`), `SignEditScreen`, `ServerboundSignUpdatePacket`, `SignTextSlot`, `CharacterEvent`:

- **`net.minecraft.client.gui.screens.inventory.AbstractSignEditScreen`** (`extends Screen`)
  - `SignEditScreen` and `HangingSignEditScreen` extend `AbstractSignEditScreen`.
  - When opened by the server, `private int line` defaults to `0`.
  - `public boolean charTyped(CharacterEvent event);` — forwards directly to `signField.charTyped(event)` (writes into `messages[0]`, respecting `sign.getMaxTextLineWidth()`).
  - `public void onClose();` — calls `onDone()` -> `minecraft.gui.setScreen(null)` -> triggers `removed()`.
  - `public void removed();` — automatically sends `ServerboundSignUpdatePacket(sign.getBlockPos(), List.of(messages), slot)` via `minecraft.getConnection().send(...)` and calls `minecraft.textInputManager().stopTextInput(this)`.
- **No-Mixin, no-reflection sign input pattern:**
  ```kotlin
  // When client.gui.screen() is AbstractSignEditScreen:
  for (ch in valueText) {
      signScreen.charTyped(CharacterEvent(ch.code))
  }
  signScreen.onClose()
  ```
- **Supporting types (verified):**
  - `net.minecraft.client.input.CharacterEvent(int codepoint)` (`record`)
  - `net.minecraft.client.input.KeyEvent(int key, int scancode, int modifiers)` (`record`)
  - `net.minecraft.network.protocol.game.ServerboundSignUpdatePacket(BlockPos pos, List<String> lines, SignTextSlot slot)` (`record`)
  - `net.minecraft.world.level.block.entity.SignTextSlot` (`enum`: `FRONT`, `BACK`)

---

## 4. HUD Overlay & KeyBindings (`fabric-rendering-v1` & `fabric-key-mapping-api-v1`)

### HUD Overlay (`fabric-rendering-v1-27.3.5+12f409e25d.jar`)
- **`net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry`**
  - `public static void addLast(Identifier id, HudElement element);`
  - `public static void attachElementAfter(Identifier afterId, Identifier id, HudElement element);` *(anchors in `VanillaHudElements`, e.g., `VanillaHudElements.CHAT` or `VanillaHudElements.HOTBAR`)*
- **`net.fabricmc.fabric.api.client.rendering.v1.hud.HudElement`** (functional interface)
  - `public abstract void extractRenderState(GuiGraphicsExtractor context, DeltaTracker tickCounter);`
- **`net.minecraft.client.gui.GuiGraphicsExtractor`**
  - `public int guiWidth();` / `public int guiHeight();`
  - `public void fill(int x1, int y1, int x2, int y2, int color);`
  - `public void outline(int x, int y, int width, int height, int color);`
  - `public void text(Font font, String text, int x, int y, int color);`
  - `public void text(Font font, String text, int x, int y, int color, boolean shadow);`
  - `public void text(Font font, Component text, int x, int y, int color);`
- **`net.minecraft.client.gui.Font`** (`Minecraft.getInstance().font`)
  - `public final int lineHeight;`
  - `public int width(String text);`

### KeyBindings (`fabric-key-mapping-api-v1-2.1.3+eef706a05d.jar`)
- **`net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper`**
  - `public static KeyMapping registerKeyMapping(KeyMapping mapping);`
  - `public static KeyMapping registerKeyMapping(KeyMapping mapping, KeyMappingContext context);`
  - `public static boolean isActiveAndMatches(KeyMapping mapping, KeyEvent event);`
- **`net.minecraft.client.KeyMapping`**
  - `public KeyMapping(String translationKey, InputConstants.Type type, int code, KeyMapping.Category category);`
  - `public boolean consumeClick();`
  - `public boolean isDown();`
- **`net.minecraft.client.KeyMapping.Category`** (`record`)
  - `public static KeyMapping.Category register(Identifier id);` (or built-in `KeyMapping.Category.MISC`)
- **`com.mojang.blaze3d.platform.InputConstants`**
  - `InputConstants.Type.KEYBOARD`, `InputConstants.Type.MOUSE`
  - Key constants: `InputConstants.KEY_B`, `InputConstants.KEY_H`, `InputConstants.KEY_P`, etc.

---

## 5. Verified Clone-Server Slot Maps (Direct->Advanced Switch & Order Flows)

Verified directly from `runs/run-001-bazaar-captures/`:

### 5.1 Direct Mode -> Advanced Mode Toggle
1. **In `Bazaar ➜ Settings`** (`session-20261225-055051/162-bazaar-settings.json`, `36` slots):
   - From any `main/category` screen (`Bazaar ➜ *`, `54` slots): **Slot `52`** is `Bazaar Settings` (`minecraft:redstone_torch`, lore `["View and edit your Bazaar settings.", "", "Click to view!"]`).
   - Inside `Bazaar ➜ Settings`: **Slot `15`** is the view mode toggle:
     - When currently Direct Mode: `[minecraft:iron_ore] name="Direct Mode"`, `lore=["Bazaar View", "", "View buy and sell prices of each", "product.", "", "Click to toggle view!"]`.
     - Click slot `15` -> switches to **Advanced Mode** (`[minecraft:gold_ore] name="Advanced Mode"`, `lore=["Bazaar View", "", "View prices, orders volume, recent", "transactions and graphs for each", "product.", "", "Front page data accounts for", "enchanted recipes.", "", "Click to toggle view!"]`).
   - Slot `30`: `Go Back` (`To Bazaar`).
2. **Directly inside any `product-list` / `product-group` screen:**
   - Bottom-right toggle slot: **Slot `34`** (`36`-slot container), **Slot `43`** (`45`-slot container), or **Slot `52`** (`54`-slot container, e.g., Shards/Upgrade Slot).
   - Detect current mode by inspecting that slot's `displayName`: `"Direct Mode"` (`iron_ore`) vs `"Advanced Mode"` (`gold_ore`); click it once to enable `"Advanced Mode"`!

### 5.2 Complete Order & Management Slot Maps
- **Main Category (`Bazaar ➜ *`, `54` slots):**
  - Tabs: `0` Farming, `9` Mining, `18` Combat, `27` Woods & Fishes, `36` Oddities (`lore[0] == "Category"`, `lore[2] == "Currently viewing!"` or `"Click to view!"`).
  - Controls: `45` Search (`oak_sign`), `47` Sell Inventory Now, `48` Sell Sacks Now, `49` Close, `50` Manage Orders (`book`), `51` Bazaar History, `52` Bazaar Settings (`redstone_torch`).
- **Product Item Detail (`<Group> ➜ <Item>`, `36` slots):**
  - `10` `Buy Instantly` (`golden_horse_armor`), `11` `Sell Instantly` (`hopper`), `13` item icon, `15` `Create Buy Order` (`filled_map`), `16` `Create Sell Offer` (`map`), `30` `Go Back` (`To <Group>`), `31` `Go Back` (`To Bazaar`, `player_head`), `32` `Manage Orders`, `33` `View Graphs`, `34` `Instasell Ignore`.
- **Buy Order Flow:**
  1. Click `15` (`Create Buy Order`) -> opens **`How many do you want?`** (`36` slots):
     - `10` `Buy a stack!` (`64x`), `12` `Buy a big stack!` (`160x`), `14` `Buy a thousand!` (`1,024x`), `16` **`Custom Amount`** (`oak_sign`, up to `71,680x` -> opens `SignEditScreen`), `30` `Go Back`, `31` `Close`.
  2. Opens **`How much do you want to pay?`** (`36` slots):
     - `10` `Same as Top Order`, `12` `Top Order +0.1`, `14` `5% of Spread`, `16` **`Custom Price`** (`oak_sign` -> opens `SignEditScreen`), `30` `Go Back`, `31` `Cancel Buy Order`.
  3. Opens **`Confirm Buy Order`** (`36` slots):
     - `13` `Buy Order` (click to submit; check last lore line `"Placing orders is on cooldown!"` before/after clicking), `30` `Go Back`, `31` `Cancel Buy Order`.
- **Sell Offer Flow:**
  1. From Item Detail with items in inventory: click `16` (`Create Sell Offer`) -> opens **`At what price are you selling?`** (`36` slots):
     - `10` `Same as Best Offer`, `12` `Best Offer -0.1`, `14` `10% of Spread`, `16` **`Custom Price`** (`oak_sign`), `30` `Go Back`, `31` `Cancel Sell Offer`.
  2. Opens **`Confirm Sell Offer`** (`36` slots):
     - `13` `Sell Offer` (click to submit; note `"Current tax: 1%"` and `"Placing orders is on cooldown!"`).
- **Low/High Price Deviation Warning (`Confirm`, `36` slots):**
  - Slot `13` starts as `[minecraft:barrier] name="WARNING"` with `"Can sell in 5s"` countdown; waits until slot `13` changes in-place to `[minecraft:lime_terracotta] name="Confirm"` (`"Click to confirm"`), then click `13`.
- **Manage Orders (`Co-op Bazaar Orders`, `36` slots -> `Order options`, `36` slots):**
  - Order rows occupy `10..16`, `19..25` (`"BUY <Item>"` / `"SELL <Item>"`).
  - Filled BUY order: `Left-click` claims into inventory, `Shift Left-click` claims into Sacks, `Right-click` opens `Order options`.
  - Unfilled order: click opens **`Order options`** (`36` slots):
    - Unfilled BUY order: `11` `Cancel Order` (`green_terracotta`), `15` `Flip Order` (`name_tag`, disabled until filled).
    - Unfilled SELL offer: `13` `Cancel Order` (`green_terracotta`).
  - Bottom controls on `Co-op Bazaar Orders`: `30` `Go Back`, `31` `Close`, `32` `Claim All Coins` (`hopper`).

---

## 6. Hypixel Skyblock v2 Public API Schemas (`api.hypixel.net`)

Verified against official `api.hypixel.net` v2 API documentation:

### 6.1 `GET https://api.hypixel.net/v2/skyblock/bazaar`
- Root: `{ "success": Boolean, "lastUpdated": Long, "products": Map<String, Product> }`
- Each `Product`:
  - `product_id: String` (e.g. `"ENCHANTED_GOLD"`, `"INK_SACK:3"`)
  - `buy_summary: List<SummaryEntry>` — active **Sell Offers** (what instant-buyers buy from), sorted ascending by `pricePerUnit` (`amount: Long`, `pricePerUnit: Double`, `orders: Int`)
  - `sell_summary: List<SummaryEntry>` — active **Buy Orders** (what instant-sellers sell to), sorted descending by `pricePerUnit` (`amount: Long`, `pricePerUnit: Double`, `orders: Int`)
  - `quick_status`:
    - `productId: String`
    - `buyPrice: Double` *(weighted top-2% instant-buy / sell-offer price -> `BazaarQuote.sellOfferPrice`)*
    - `sellPrice: Double` *(weighted top-2% instant-sell / buy-order price -> `BazaarQuote.buyOrderPrice`)*
    - `buyVolume: Long` *(total items sitting in sell offers)*
    - `sellVolume: Long` *(total items sitting in buy orders)*
    - `buyMovingWeek: Long` *(7d instant-buy volume -> `sellVolumePerHour = buyMovingWeek / 168.0`)*
    - `sellMovingWeek: Long` *(7d instant-sell volume -> `buyVolumePerHour = sellMovingWeek / 168.0`)*
    - `buyOrders: Int` *(active sell-offer count -> `sellOrderCount`)*
    - `sellOrders: Int` *(active buy-order count -> `buyOrderCount`)*
  - **Best practice:** prefer `sell_summary[0].pricePerUnit` for `buyOrderPrice` and `buy_summary[0].pricePerUnit` for `sellOfferPrice` (exact top-of-book rather than top-2% weighted average), falling back to `quick_status.sellPrice` / `quick_status.buyPrice` when needed.

### 6.2 `GET https://api.hypixel.net/v2/skyblock/auctions?page=N`
- Root: `{ "success": Boolean, "page": Int, "totalPages": Int, "totalAuctions": Int, "lastUpdated": Long, "auctions": List<Auction> }`
- Each `Auction`:
  - `uuid: String`, `item_name: String`, `tier: String` (e.g. `"COMMON"`, `"RARE"`, `"LEGENDARY"`), `category: String`, `start: Long`, `end: Long`, `claimed: Boolean`, `bin: Boolean` (`true` for BIN listings), `starting_bid: Long` (BIN price when `bin == true`), `highest_bid_amount: Long`, `item_lore: String`, `extra: String`, `item_bytes: String` (or `{ "type": Int, "data": String }` depending on endpoint version — Base64 gzipped NBT).

### 6.3 `GET https://api.hypixel.net/v2/skyblock/auctions_ended`
- Root: `{ "success": Boolean, "lastUpdated": Long, "auctions": List<EndedAuction> }` *(auctions ended in the last ~60s)*
- Each `EndedAuction`:
  - `auction_id: String`, `seller: String`, `seller_profile: String`, `buyer: String`, `buyer_profile: String`, `timestamp: Long`, `price: Long`, `bin: Boolean`, `item_bytes: String` (Base64-encoded gzipped NBT).
