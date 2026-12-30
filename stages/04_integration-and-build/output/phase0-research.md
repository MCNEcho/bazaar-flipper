# Stage 04 Phase 0 Audit & Minecraft `26.3` / Fabric `0.170.0+26.3` Research

Read-only audit of `mod/` (`0.1.0-beta.1`) and JDK 25 `javap` verification of Loom's cached `minecraft-merged-7a85c54fc6-26.3.jar` and Fabric API `0.170.0+26.3` module jars.

---

## 1. Git History, Build Plugins & Existing Config Persistence

- **Git status:** Workspace root (`C:\Development\Bazaar Flipper`) is **not** a git repository (`git status` / `git log` -> `fatal: not a git repository`). No git history of removed options exists.
- **Build configuration (`mod/build.gradle.kts`, `mod/gradle.properties`, `mod/src/main/resources/fabric.mod.json`):**
  - Minecraft `26.3` (unobfuscated), Fabric Loader `0.20.1`, Fabric API `0.170.0+26.3`, Fabric Language Kotlin `1.14.4+kotlin.2.5.0` (Kotlin `2.5.0`), Loom `1.19.7`, JDK `25`, JUnit BOM `5.14.2` + `junit-platform-launcher`.
  - `build.gradle.kts` currently applies `kotlin("jvm")`, `id("net.fabricmc.fabric-loom")`, and `maven-publish` — it does **not** apply `kotlin("plugin.serialization")` yet.
  - FLK `1.14.4+kotlin.2.5.0` transitively bundles **`org.jetbrains.kotlinx:kotlinx-serialization-json-jvm:1.13.0`**, while Minecraft `26.3` bundles **`com.google.code.gson:gson:2.14.0`**.
  - `fabric.mod.json` declares only the `"client"` entrypoint (`com.bazaarflipper.BazaarFlipperClient`) — no `modmenu` entrypoint yet.
  - `mod/src/main/resources/` contains only `fabric.mod.json` and `bazaar_routes.json` (no `assets/bazaar_flipper/lang/en_us.json` i18n file yet).
- **Config persistence (`ConfigManager.kt`):**
  - Writes pretty-printed Gson JSON (`UTF-8`) to `<configDir>/bazaar_flipper/config.json`.
  - Merges incoming JSON object keys onto `ModConfig()` defaults and validates `bazaarFlipperUpgrade` case-insensitively.
  - **No `schemaVersion` field** or migration mechanism exists yet.

---

## 2. Exhaustive Existing Settings, Commands, Keybinds, UI & Hard-Coded Constants

### 2.1 `ModConfig.kt` Field Inventory (All 36 Fields)

*(Categories: **UI/Market** = read-only Bazaar/API/HUD behavior; **Auto** = controls automated clicks/commands/orders.)*

| # | JSON Key (`ModConfig.kt`) | Type | Default | Valid Range (`SettingsDraft.kt`) | Runtime Readers/Writers | Status / Class |
|---|---|---|---|---|---|---|
| 1 | `bazaarFlipperUpgrade` | `BazaarTaxTier` | `NONE` (`1.25%`) | `NONE`, `TIER_1`, `TIER_2` | `ConfigManager`, `FlipScorer`, `FlipHudOverlay`, `BazaarClientController`, `BazaarFlipperClient` | Active (**UI/Market**) |
| 2 | `minMarginCoins` | `Double` | `100.0` | `>= 0.0` | `FlipScorer` | Active (**UI/Market**) |
| 3 | `minMarginPercent` | `Double` | `2.0` | `>= 0.0` | `FlipScorer` | Active (**UI/Market**) |
| 4 | `minHourlyVolume` | `Double` | `100.0` | `>= 0.0` | `FlipScorer` | Active (**UI/Market**) |
| 5 | `preferKnownVolume` | `Boolean` | `true` | `true`/`false` | `FlipScorer` | Active (**UI/Market**) |
| 6 | `estimatedFillShare` | `Double` | `0.05` | `0.001..1.0` | `FlipScorer` | Active (**UI/Market**) |
| 7 | `minEstimatedProfitPerHour` | `Double` | `50_000.0` | `>= 0.0` | `FlipScorer` | Active (**UI/Market**) |
| 8 | `maxOrderBudgetCoins` | `Double` | `10_000_000.0` | `> 0.0` | `FlipScorer`, `BazaarClientController`, `BazaarAutomationEngine` | Active (**UI/Market + Auto**) |
| 9 | `maxSpreadRatio` | `Double` | `10.0` | `> 1.0` | `FlipScorer` | Active (**UI/Market**) |
| 10 | `minOrderCount` | `Int` | `1` | `0..100_000` | `FlipScorer` | Active (**UI/Market**) |
| 11 | `applyUndercut` | `Boolean` | `true` | `true`/`false` | `FlipScorer` | Active (**UI/Market**) |
| 12 | `maxResults` | `Int` | `20` | `1..200` | `FlipScorer` | Active (**UI/Market**) |
| 13 | `marketSourceMode` | `MarketSourceMode` | `COFLNET` | `COFLNET`, `HYBRID`, `API`, `GUI` | `BazaarFlipperClient`, `HybridMarketSource`, `BazaarClientController`, `FlipHudOverlay` | Active (**UI/Market**) |
| 14 | `bazaarNavigationMode` | `BazaarNavigationMode` | `SEARCH_SIGN` | `DIRECT_COMMAND`, `MENU_TRAVERSAL`, `SEARCH_SIGN` | `BazaarFlipperClient`, `BazaarClientController`, `BazaarAutomationEngine`, `FlipHudOverlay` | Active (**Auto**) |
| 15 | `coflnetApiBaseUrl` | `String` | `"https://sky.coflnet.com"` | valid `http(s)://` URL | `CoflnetBazaarSource` | Active (**UI/Market**) |
| 16 | `coflnetSessionToken` | `String` | `""` | any string (trimmed) | `BazaarFlipperClient`, `CoflnetBazaarSource`, `CoflnetWebSocketClient` | Active (**UI/Market**) |
| 17 | `coflnetPollIntervalSec` | `Int` | `60` | `10..3_600` | `CoflnetBazaarSource` | Active (**UI/Market**) |
| 18 | `coflnetBatchSize` | `Int` | `10` | `1..100` | `CoflnetBazaarSource` | Active (**UI/Market**) |
| 19 | `apiBaseUrl` | `String` | `"https://api.hypixel.net"` | valid `http(s)://` URL | `BazaarFlipperClient`, `HypixelBazaarApiSource`, `HypixelAuctionApiSource` | Active (**UI/Market**) |
| 20 | `apiKey` | `String` | `""` | any string (trimmed) | `HypixelBazaarApiSource`, `HypixelAuctionApiSource` | Active (**UI/Market**) |
| 21 | `bazaarApiPollIntervalSec` | `Int` | `30` | `5..3_600` | `HypixelBazaarApiSource` | Active (**UI/Market**) |
| 22 | `auctionApiEnabled` | `Boolean` | `true` | `true`/`false` | `BazaarFlipperClient`, `BazaarClientController`, `HypixelAuctionApiSource` | Active (**UI/Market**) |
| 23 | `auctionApiPollIntervalSec` | `Int` | `60` | `15..3_600` | `HypixelAuctionApiSource` | Active (**UI/Market**) |
| 24 | `auctionMaxPagesPerPoll` | `Int` | `50` | `1..200` | `HypixelAuctionApiSource` | Active (**UI/Market**) |
| 25 | `maxActiveOrders` | `Int` | `5` | `1..28` | `BazaarClientController`, `BazaarAutomationEngine` | Active (**Auto**) |
| 26 | `requireLivePurseForAutoBuy` | `Boolean` | `true` | `true`/`false` | `BazaarFlipperClient`, `BazaarClientController`, `BazaarAutomationEngine` | Active (**Auto**) |
| 27 | `confirmPriceTolerancePercent` | `Double` | `10.0` | `0.0..100.0` | `BazaarClientController`, `BazaarAutomationEngine` | Active (**Auto**) |
| 28 | `minOrderAgeBeforeCancelSec` | `Long` | `300L` | `0..86_400` | `BazaarClientController`, `BazaarAutomationEngine`, `BazaarOrderTracker` | Active (**Auto**) |
| 29 | `orderCancelMinutesPerMillion` | `Double` | `15.0` | `0.0..10_000.0` | `BazaarClientController`, `BazaarAutomationEngine`, `BazaarOrderTracker` | Active (**Auto**) |
| 30 | `cancelSuppressSec` | `Long` | `30L` | `0..3_600` | `BazaarClientController`, `BazaarAutomationEngine`, `BazaarOrderTracker` | Active (**Auto**) |
| 31 | `autoActionEnabled` | `Boolean` | `false` | `true`/`false` | **NONE** (only `ModConfig`, `SettingsDraft`, `BazaarSettingsScreen`) | **DEAD / UNUSED** (**Auto**) |
| 32 | `actionDelayMs` | `Long` | `350L` | `50..10_000` | `BazaarClientController`, `BazaarAutomationEngine` | Active (**Auto**) |
| 33 | `hudEnabled` | `Boolean` | `true` | `true`/`false` | `BazaarClientController`, `FlipHudOverlay` | Active (**UI/Market**) |
| 34 | `hudX` | `Int` | `8` | `0..4_000` | `FlipHudOverlay` | Active (**UI/Market**) |
| 35 | `hudY` | `Int` | `8` | `0..4_000` | `FlipHudOverlay` | Active (**UI/Market**) |
| 36 | `debugLogging` | `Boolean` | `true` | `true`/`false` | `BazaarFlipperClient` -> `ModTelemetry` | Active (**UI/Market**) |

### 2.2 Existing Keybinds, Commands, Screens & Hard-Coded Constants

- **Keybinds (`BazaarClientController.kt:L133-157`, all `InputConstants.Type.KEYBOARD`, `KeyMapping.Category.MISC`):**
  - `H` (`InputConstants.KEY_H`, `key.bazaar_flipper.toggle_hud`) — toggles `hudEnabled` and saves `config.json`.
  - `K` (`InputConstants.KEY_K`, `key.bazaar_flipper.emergency_stop`) — calls `automation.stop("Emergency stop (key K)")`.
  - `B` (`InputConstants.KEY_B`, `key.bazaar_flipper.open_settings`) — opens `BazaarSettingsScreen`.
- **Client Commands (`/bzflip ...` in `BazaarClientController.kt` + `ScreenCaptureController.kt`):**
  - Read-only / UI / Config: `status`, `top [count]`, `hud`, `reload`, `settings` / `config` / `gui`, `api refresh`, `nav <direct|menu|search>`, `source <coflnet|hybrid|api|gui>`, `capture start`, `capture stop`.
  - Gameplay automation: `auto start`, `auto stop`, `order buy <qty> <item>`, `order sell <item>`, `order manage`.
- **Existing Screens & HUD:**
  - `BazaarSettingsScreen.kt` (391 lines): 4-tab modal (`General & Sources`, `Filters & Scoring`, `Automation & Safety`, `HUD & Polling`) using `Button`, `CycleButton`, `EditBox`, `Tooltip`, backed by `SettingsDraft.kt` with `Save & Apply`, `Reset Defaults`, `Cancel`.
  - `FlipHudOverlay.kt` (95 lines): Fixed-width (`264px`) dark HUD box at `(hudX, hudY)` showing top 5 known-volume flips + purse + counts + `[B] Settings [H] HUD [K] Stop`. Does not check F1 `hud.isHidden()` or F3 debug screen yet.
- **Notable Hard-Coded Constants (Candidates for Config / Constants Audit):**
  - `FlipScorer.kt`: `UNDERCUT_STEP = 0.1`, `VOLUME_FILL_FRACTION = 0.25`, `MAX_ORDER_QUANTITY = 71_680`.
  - `FlipHudOverlay.kt`: `PANEL_WIDTH = 264`, `PADDING = 5`, top `5` rows, all ARGB colors.
  - `BazaarAutomationEngine.kt`: `DEFAULT_STUCK_TIMEOUT_MS = 15_000L`, `DEFAULT_COOLDOWN_BACKOFF_MS = 3_000L`, `MAX_ORDER_QTY = 71_680`.
  - `BazaarOrderTracker.kt`: `PRICE_EPSILON = 0.05`.
  - `BazaarClientController.kt`: `GUI_SETTLE_TICKS = 2`.
  - `ScreenCaptureSession.kt`: `DEFAULT_DURATION_MS = 300_000L`, `DEFAULT_STABLE_TICKS = 3`, `DEFAULT_TIMEOUT_TICKS = 40`.
  - `ModTelemetry.kt`: `MAX_LOG_BYTES = 2MB`, `LOG_FILE_NAME = "debug.log"`.
  - Network sources: `REQUEST_TIMEOUT_SECONDS = 15L`, `TAG_REFRESH_INTERVAL_MS = 3_600_000L`, `CoflnetWebSocketClient.DEFAULT_WS_URL = "wss://sky.coflnet.com/modsocket"`.

---

## 3. Existing Gameplay-Automation Inventory

Every location in `mod/` that performs automated clicks, sign input, command sending, or order placement/claiming/cancelling:

1. **`BazaarAutomationEngine.kt`** (`client/`):
   - Pure state machine generating `AutomationAction` (`SendCommand`, `ClickSlot`, `TypeSignAndSubmit`, `CloseScreen`, `Completed`, `Aborted`).
   - Modes: `SWITCH_ADVANCED`, `BUY_ORDER`, `SELL_OFFER`, `MANAGE_ORDERS`, `AUTO_FLIP`.
   - Automates: `/bz` / `/bz <item>` commands, Direct->Advanced toggle clicks, `Search` sign & `Custom Amount` / `Custom Price` sign inputs, `Create Buy Order` / `Create Sell Offer` / `Confirm Buy Order` / `Confirm Sell Offer` / `Confirm` warning countdown clicks, `Manage Orders` claim/cancel (`BazaarOrderTracker.shouldCancel`), and continuous `AUTO_FLIP` loop.
2. **`BazaarClientController.kt`** (`client/`):
   - `onEndTick`: runs `automation.tick(classified, signOpen)` every tick when running, and calls `executeAction(...)`.
   - `executeAction` (`L563-615`):
     - `player.connection.sendCommand(clean)` (`SendCommand`)
     - `client.gameMode?.handleContainerInput(action.containerId, action.slotIndex, action.button, input, player)` (`ClickSlot`)
     - `screen.keyPressed(...)` + `screen.charTyped(...)` + `screen.onClose()` on `AbstractSignEditScreen` (`TypeSignAndSubmit`)
     - `player.closeContainer()` (`CloseScreen` / `Aborted(closeScreen=true)`)
   - `buildRootCommand()`: `/bzflip auto start`, `/bzflip auto stop`, `/bzflip order buy <qty> <item>`, `/bzflip order sell <item>`, `/bzflip order manage`, `/bzflip nav <...>`.
   - `emergencyStopKey` (`K`) + `onDisconnect()` / `shutdown()`: abort automation cleanly.
3. **`ModConfig.kt` fields tied to automation:** `bazaarNavigationMode`, `maxActiveOrders`, `requireLivePurseForAutoBuy`, `confirmPriceTolerancePercent`, `minOrderAgeBeforeCancelSec`, `orderCancelMinutesPerMillion`, `cancelSuppressSec`, `actionDelayMs`, `maxOrderBudgetCoins` (shared with `FlipScorer`), and unused `autoActionEnabled`.
4. **Telemetry/WS hooks:** `CoflnetWebSocketClient.kt` parses `PlaceOrder`/`CancelOrder` events and `BazaarFlipperClient.kt` logs them to `ModTelemetry` (does not auto-execute WS recommendations).

---

## 4. Existing vs Missing Bazaar Features Matrix

| Feature Area | Currently in `mod/` | Missing / Needed for Full Bazaar Suite |
|---|---|---|
| **Market Ingestion & Scoring** | `HypixelBazaarApiSource`, `HypixelAuctionApiSource`, `CoflnetBazaarSource`, `CoflnetWebSocketClient`, `GuiBazaarMarketSource`, `HybridMarketSource`, `FlipScorer` (spread/tax/ROI/volume/profit-hr/needsVolume) | Manipulation avg-price spike guard (comparing current spread vs 7d avg / Coflnet history), AH-to-BZ craft/flip cross-matching |
| **Flip Discovery UI** | Compact 5-row `FlipHudOverlay` + `/bzflip top` chat text | Full sortable/searchable Flip Table screen, customizable columns, pinned watchlist, Item Detail / Price Graph modal |
| **Settings & Profiles** | Basic 4-tab `BazaarSettingsScreen` + `config/bazaar_flipper/config.json` | Strategy presets (Conservative/Balanced/Aggressive/Sniper), multiple named profiles, JSON import/export (clipboard/file), `schemaVersion` migration, first-run wizard, About page, Mod Menu integration, `en_us.json` i18n |
| **Profit & History Tracking** | `BazaarOrderTracker` in-memory order timestamps & cancel suppression | Persistent realized profit ledger (like `frikadellen` `ProfitTracker` + `bazaar_buy_costs.json`), rolling price/volume history ring buffers, sparklines/charts |
| **Alerts & Feedback** | Chat feedback on commands + `ModTelemetry` `debug.log` | Configurable profit/spread/manipulation alerts (Toast / Sound / Actionbar / Chat), cooldown/order-fill notifications |
| **HUD Polish** | Static `(hudX, hudY)` box (`FlipHudOverlay`) | F1 `hud.isHidden()` & F3 `debugOverlay.showDebugScreen()` hiding, drag-to-reposition / snap anchor, scale/opacity/theme customization |

---

## 5. Verified Minecraft `26.3` & Fabric API `0.170.0+26.3` Signatures

All signatures verified directly with JDK 25 `javap` against `minecraft-merged-7a85c54fc6-26.3.jar`, `joml`, and `fabric-api:0.170.0+26.3`:

### 5.1 `net.minecraft.client.gui.GuiGraphicsExtractor` & `org.joml.Matrix3x2fStack`
- **Bounds & Transform:**
  - `public int guiWidth()`, `public int guiHeight()`
  - `public org.joml.Matrix3x2fStack pose()`
  - `Matrix3x2fStack` (`extends org.joml.Matrix3x2f`):
    - `public Matrix3x2fStack pushMatrix()`
    - `public Matrix3x2fStack popMatrix()`
    - `public Matrix3x2f translate(float x, float y)`
    - `public Matrix3x2f scale(float x, float y)` / `scale(float xy)`
- **Scissor:**
  - `public void enableScissor(int x1, int y1, int x2, int y2)`
  - `public void disableScissor()`
  - `public boolean containsPointInScissor(int x, int y)`
- **Shapes & Text:**
  - `public void fill(int x1, int y1, int x2, int y2, int color)`
  - `public void fillGradient(int x1, int y1, int x2, int y2, int colorFrom, int colorTo)`
  - `public void outline(int x, int y, int width, int height, int color)`
  - `public void horizontalLine(int minX, int maxX, int y, int color)`, `verticalLine(int x, int minY, int maxY, int color)`
  - `public void text(Font font, String text, int x, int y, int color)` *(+ `boolean shadow` overload; `Component` & `FormattedCharSequence` overloads)*
  - `public void centeredText(Font font, String text, int x, int y, int color)` *(+ `Component` & `FormattedCharSequence` overloads)*
  - `public int textWithWordWrap(Font font, FormattedText text, int x, int y, int lineWidth, int color)`
  - `public void item(ItemStack stack, int x, int y)`
- **Tooltips (26.3 deferred tooltip API — no `renderTooltip`!):**
  - `public void setTooltipForNextFrame(Font font, Component text, int x, int y)`
  - `public void setComponentTooltipForNextFrame(Font font, List<Component> lines, int x, int y)`
  - `public void setTooltipForNextFrame(Font font, List<Component> lines, Optional<TooltipComponent> visual, int x, int y)`
  - `public void setTooltipForNextFrame(Font font, ItemStack stack, int x, int y)`

### 5.2 `net.minecraft.client.gui.screens.Screen` (`extends AbstractContainerEventHandler implements Renderable`)
- **Rendering & Lifecycle:**
  - `protected void init()`
  - `public void resize(int width, int height)`
  - `public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta)`
  - `public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta)`
  - `public void onClose()`
  - `public boolean isPauseScreen()`
- **Input Events (26.3 event record signatures!):**
  - `public boolean keyPressed(KeyEvent event)` (`net.minecraft.client.input.KeyEvent(int key, int keycode, int modifiers)`)
  - `public boolean keyReleased(KeyEvent event)` *(from `ContainerEventHandler`)*
  - `public boolean charTyped(CharacterEvent event)` (`net.minecraft.client.input.CharacterEvent(int codepoint)`)
  - `public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick)` (`net.minecraft.client.input.MouseButtonEvent(double x, double y, MouseButtonInfo buttonInfo)` -> `event.x()`, `event.y()`, `event.button()`, `event.modifiers()`)
  - `public boolean mouseReleased(MouseButtonEvent event)`
  - `public boolean mouseDragged(MouseButtonEvent event, double deltaX, double deltaY)`
  - `public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY)`
- **Focus:**
  - `public void setFocused(GuiEventListener listener)` / `public GuiEventListener getFocused()`
  - `public ComponentPath nextFocusPath(FocusNavigationEvent event)`

### 5.3 `Minecraft`, `Gui`, `Hud`, `KeyboardHandler`, `Sound`, `Toast`, `GameNarrator`, `Blaze3D`
- **Current Screen:** `client.gui.screen()` (`Screen?`), `client.gui.setScreen(Screen?)`.
- **F1 HUD Hidden Check (CRITICAL 26.3 difference — `options.hideGui` does NOT exist!):**
  - `client.gui.hud.isHidden(): Boolean` (`net.minecraft.client.gui.Hud.isHidden()`).
- **F3 Debug Overlay Visibility Check:**
  - `client.debugOverlay.showDebugScreen(): Boolean` (`Minecraft.getDebugOverlay()` -> `DebugScreenOverlay.showDebugScreen()`).
- **Clipboard (`KeyboardHandler`):**
  - `client.keyboardHandler.getClipboard(): String` / `client.keyboardHandler.setClipboard(String)` (Kotlin property `client.keyboardHandler.clipboard`).
- **UI Sound (`SoundManager` + `SimpleSoundInstance` + `SoundEvents`):**
  - `client.soundManager.play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0f))` (`getSoundManager()` returns `SoundManager`; `SimpleSoundInstance.forUI(Holder<SoundEvent>, float pitch)`).
- **Toasts (`Gui.toastManager()` + `SystemToast`):**
  - `client.gui.toastManager().addToast(SystemToast(...))` or `SystemToast.add(client.gui.toastManager(), SystemToast.SystemToastId.PERIODIC_NOTIFICATION, titleComponent, bodyComponent)` *(Note: `Minecraft.getToastManager()` does NOT exist — it is on `client.gui.toastManager()`!)*.
- **Narrator (`Minecraft.getNarrator()` -> `GameNarrator`):**
  - `client.narrator.isActive(): Boolean`
  - `client.narrator.saySystemNow(Component)` / `saySystemNow(String)` / `saySystemChatQueued(Component)`.
- **Open Path / URI (`Blaze3D` — CRITICAL 26.3 difference!):**
  - `Util.getPlatform().openPath(...)` / `openUri(...)` do **NOT** exist in `26.3`! Use:
  - `com.mojang.blaze3d.Blaze3D.openPath(Path)`
  - `com.mojang.blaze3d.Blaze3D.openUri(URI)`

### 5.4 Fabric HUD & Client GameTest (`fabric-api:0.170.0+26.3`)
- **`HudElementRegistry` (`net.fabricmc.fabric.api.client.rendering.v1.hud`):**
  - `addFirst(Identifier, HudElement)`, `addLast(Identifier, HudElement)`, `attachElementBefore(Identifier, Identifier, HudElement)`, `attachElementAfter(Identifier, Identifier, HudElement)`, `removeElement(Identifier)`, `replaceElement(Identifier, Function<HudElement, HudElement>)`.
  - Anchor IDs in `VanillaHudElements`: `MISC_OVERLAYS`, `CROSSHAIR`, `HOTBAR`, `SCOREBOARD`, `CHAT`, `PLAYER_LIST`, `SUBTITLES`, etc.
- **`fabric-client-gametest-api-v1` (`6.0.17+131f8d475d`):**
  - Entrypoint interface: `net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest` -> `void runTest(ClientGameTestContext context)`.
  - `ClientGameTestContext`: `waitTick()`, `waitTicks(int)`, `waitFor(Predicate<Minecraft>)`, `waitForScreen(Class<? extends Screen>)`, `setScreen(Supplier<Screen>)`, `clickScreenButton(String)`, `tryClickScreenButton(String)`, `takeScreenshot(String)` (`Path`), `takeScreenshot(TestScreenshotOptions)`, `assertScreenshotEquals(...)`, `getInput(): TestInput`, `runOnClient(...)`, `computeOnClient(...)`.
  - `TestInput`: `pressKey(...)`, `typeChars(String)`, `setCursorPos(double, double)`, `pressMouse(int)`, `scroll(double)`, `resizeWindow(int, int)`.
