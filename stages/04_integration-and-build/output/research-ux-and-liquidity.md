# UX Slider Bug, Volume/Depth Semantics & MC 26.3 Screen/Inventory APIs

Verified research for Stage 04 UX fixes, liquidity/order-depth scoring, and container screen / inventory inspection on Minecraft `26.3` + Fabric API `0.170.0+26.3`.

---

## 1. Root Cause of `Min Profit / Item` Showing `89.9B`

- **Display name:** `bazaar_flipper.setting.filters.minMarginCoins.name = "Min Profit / Item"` ([en_us.json](file:///C:/Development/Bazaar%20Flipper/mod/src/main/resources/assets/bazaar_flipper/lang/en_us.json#L93)).
- **Setting definition:** [SettingRegistry.kt](file:///C:/Development/Bazaar%20Flipper/mod/src/main/kotlin/com/bazaarflipper/config/definitions/SettingRegistry.kt#L92-L100) defines:
  ```kotlin
  id = "filters.minMarginCoins",
  type = SettingType.DoubleRange(0.0, 1e12, 50.0), // min = 0.0, max = 1,000,000,000,000.0 (1T), step = 50.0
  ```
- **Slider widget math:** [ModernSettingsScreen.kt](file:///C:/Development/Bazaar%20Flipper/mod/src/main/kotlin/com/bazaarflipper/ui/screens/ModernSettingsScreen.kt#L677-L691) passes `min = 0.0`, `max = 1e12`, `step = 50.0` directly into [SliderInputWidget.kt](file:///C:/Development/Bazaar%20Flipper/mod/src/main/kotlin/com/bazaarflipper/ui/widgets/SliderInputWidget.kt#L40-L64):
  - `trackWidth() = (width - inputBoxWidth() - 10).coerceAtLeast(24)` (typically ~`100–130 px` wide).
  - `updateFromMouse(mouseX)` computes a **purely linear** fraction:
    ```kotlin
    val fraction = ((mouseX - trackStartX()) / trackWidth().toDouble()).coerceIn(0.0, 1.0)
    applyValue(min + (max - min) * fraction)
    ```
  - Clicking just `~9%` from the left edge of the track (`~9–12 px`) computes `1e12 * 0.0899 = 89,900,000,000`, which `formatDisplayValue` formats as **`89.9B`** (`SliderInputWidget.kt:207`). Even a **1-pixel** drag from `0` jumps by `~8B–10B`, and `step = 50.0` is completely swamped.
- **Secondary `clampAndStep` overflow bug** ([SliderInputWidget.kt](file:///C:/Development/Bazaar%20Flipper/mod/src/main/kotlin/com/bazaarflipper/ui/widgets/SliderInputWidget.kt#L197-L201)):
  `((clamped - min) / step).roundToInt()` overflows `Int.MAX_VALUE` (`2,147,483,647`) whenever `(max - min) / step > 2.14e9` (saturating `1e15 / 5000.0` at `10.737T`!). Use `kotlin.math.round(...)` in `Double` instead of `.roundToInt()`.
- **All 8 oversized linear sliders in `SettingRegistry.kt` (`max >= 1B`):**
  1. `filters.minMarginCoins` -> `DoubleRange(0.0, 1e12, 50.0)`
  2. `filters.minHourlyVolume` -> `DoubleRange(0.0, 1e12, 25.0)`
  3. `filters.minEstimatedProfitPerHour` -> `DoubleRange(0.0, 1e15, 5_000.0)`
  4. `filters.maxOrderBudgetCoins` -> `DoubleRange(1.0, 1e15, 100_000.0)`
  5. `filters.maxPricePerItem` -> `DoubleRange(0.0, 1e15, 10_000.0)`
  6. `filters.maxSpreadRatio` -> `DoubleRange(1.01, 1e9, 0.5)`
  7. `filters.manipulationMinVolume` -> `DoubleRange(0.0, 1e12, 10.0)`
  8. `orders.dailyBazaarLimitCoins` -> `DoubleRange(1.0, 1e15, 1_000_000_000.0)`
  *(Plus `filters.minMarginPercent` -> `DoubleRange(0.0, 100_000.0, 0.5)` where 1px ≈ 800% ROI.)*
  **Fix:** either use realistic slider caps (`max = 10_000_000.0` etc., while still letting typed input accept larger numbers if desired) and/or a logarithmic/power slider curve (or dedicated numeric `TextInput` without a linear 1T track) for coin/volume fields.

---

## 2. Current Volume, Order-Depth & Ranking Fields (`MarketSnapshot` / Sources / `FlipScorer`)

### 2.1 Field Names & Polarity Across Sources

In [MarketSource.kt](file:///C:/Development/Bazaar%20Flipper/mod/src/main/kotlin/com/bazaarflipper/market/MarketSource.kt#L3-L18), `BazaarQuote` exposes **6 liquidity/price fields** (and **no** order-book array):
`buyOrderPrice`, `sellOfferPrice`, `buyVolumePerHour: Double?`, `sellVolumePerHour: Double?`, `buyOrderCount: Int`, `sellOrderCount: Int`.

| Concept | [HypixelBazaarApiSource.kt](file:///C:/Development/Bazaar%20Flipper/mod/src/main/kotlin/com/bazaarflipper/market/HypixelBazaarApiSource.kt#L50-L78) | [GuiBazaarMarketSource.kt](file:///C:/Development/Bazaar%20Flipper/mod/src/main/kotlin/com/bazaarflipper/market/GuiBazaarMarketSource.kt#L298-L325) | [CoflnetBazaarSource.kt](file:///C:/Development/Bazaar%20Flipper/mod/src/main/kotlin/com/bazaarflipper/market/CoflnetBazaarSource.kt#L50-L82) | What It Actually Measures |
|---|---|---|---|---|
| **Fills SELL offers** (`sellVolumePerHour`) | `quick_status.buyMovingWeek / 168.0` | `INSTA_BUYS_7D_REGEX` (`<X> insta-buys in 7d`) `/ 168.0` | `sellMovingWeek / 168.0` *(Note: inverted field naming vs Hypixel!)* | 7-day player **insta-buys** buying off existing Sell Offers → hourly rate at which **your Sell Offer** fills |
| **Fills BUY orders** (`buyVolumePerHour`) | `quick_status.sellMovingWeek / 168.0` | `INSTA_SELLS_7D_REGEX` (`<X> insta-sells in 7d`) `/ 168.0` | `buyMovingWeek / 168.0` *(Note: inverted field naming vs Hypixel!)* | 7-day player **insta-sells** selling into existing Buy Orders → hourly rate at which **your Buy Order** fills |
| **Competing Buy Orders** (`buyOrderCount`) | `quick_status.sellOrders` | `ORDER_COUNT_REGEX` (`... in <N> orders`) | `buyOrdersCount` | Number of active Buy Orders (your competition when buying) |
| **Competing Sell Offers** (`sellOrderCount`) | `quick_status.buyOrders` | `OFFER_COUNT_REGEX` (`... in <N> offers`) | `sellOrdersCount` | Number of active Sell Offers (your competition when selling) |
| **Order-Book Depth (`buy_summary` / `sell_summary`)** | Only reads `[0].pricePerUnit`; **drops** `amount` & levels `1..N` | Only parses top price & total volume/order counts | Only reads `[0].pricePerUnit`; **drops** `amount` & levels `1..N` | **Not stored** on `BazaarQuote` or `MarketSnapshot` |

*(Verify Coflnet `buyMovingWeek`/`sellMovingWeek` polarity if keeping Coflnet enabled: Hypixel's `buyMovingWeek` is insta-buys while `sellMovingWeek` is insta-sells; `CoflnetBazaarSource` currently maps `buyMovingWeek -> buyVolumePerHour` whereas `HypixelBazaarApiSource` and `GuiBazaarMarketSource` both map `buyMovingWeek / insta-buys -> sellVolumePerHour`.)*

### 2.2 How `FlipScorer` Currently Filters & Ranks (`FlipScorer.kt:207-360`)

1. **Effective hourly volume:** `effectiveHourlyVolume = min(buyVolumePerHour, sellVolumePerHour)` (`FlipScorer.kt:211`) — both must be non-null if `preferKnownVolume = true`, and `>= config.minHourlyVolume`.
2. **Entry/exit prices:** `entryBuyPrice = buyOrderPrice + 0.1` and `exitSellPrice = sellOfferPrice - 0.1` (if `applyUndercut = true`). `netProfitPerUnit = exitSellPrice * (1.0 - taxRate) - entryBuyPrice`.
3. **Order quantity:**
   - `effectiveOrderBudget = min(maxOrderBudgetCoins, livePurse * budgetFractionOfPurse)` (falls back to `maxOrderBudgetCoins` if `livePurse == null`).
   - `budgetCap = floor(effectiveOrderBudget / entryBuyPrice)`
   - `volumeCap = max(1.0, floor(effectiveHourlyVolume * estimatedFillShare))`
   - `recommendedQuantity = min(min(budgetCap, volumeCap), 71_680).toInt()` (`FlipScorer.kt:329-334`)
4. **Estimated profit/hr & ranking score (`FlipScorer.kt:337-347`):**
   - `estimatedProfitPerHour = netProfitPerUnit * effectiveHourlyVolume * config.estimatedFillShare`
   - `capitalVelocity = max(0.0, estimatedProfitPerHour / capitalRequired)` (where `capitalRequired = entryBuyPrice * recommendedQuantity`)
   - `score = estimatedProfitPerHour * (0.5 + 0.5 * min(1.0, capitalVelocity))` (or `netProfitPerUnit` when volume is unknown).
   - Ranked descending by `score`, then `netProfitPerUnit`, then `itemId`.
5. **PurseOptimizer (`PurseOptimizer.kt`):** Only scales `ModConfig` thresholds (`minMarginCoins`, `minMarginPercent`, `minHourlyVolume`, `minEstimatedProfitPerHour`, `estimatedFillShare` `0.12..0.22`, `budgetFractionOfPurse`, `maxOrderBudgetCoins`, `maxActiveOrders` `8..21`) when `fuckItWeBallMode = true` — does not alter `FlipScorer`'s formula or inspect `buy_summary`/`sell_summary` depth.

---

## 3. Verified MC `26.3` + Fabric API `0.170.0+26.3` Signatures (`javap`)

Inspected against `minecraft-merged-7a85c54fc6-26.3.jar` and `fabric-screen-api-v1-5.2.8+12f409e25d.jar`.

### 3.1 Fabric Screen API v1 (`net.fabricmc.fabric.api.client.screen.v1`)

> **Critical 26.3 breaking change:** `ScreenEvents.AfterRender` / `afterRender(...)` **does not exist** in `fabric-screen-api-v1:5.2.8`. It was replaced by `afterExtract` (matching `Screen.extractRenderState(GuiGraphicsExtractor, ...)`). Mouse click and key press events take `MouseButtonEvent` and `KeyEvent` record parameters instead of raw `(double, double, int)` / `(int, int, int)`.

- **`ScreenEvents`:**
  - `public static final Event<ScreenEvents$BeforeInit> BEFORE_INIT;` → `void beforeInit(Minecraft client, Screen screen, int scaledWidth, int scaledHeight)`
  - `public static final Event<ScreenEvents$AfterInit> AFTER_INIT;` → `void afterInit(Minecraft client, Screen screen, int scaledWidth, int scaledHeight)`
  - `public static Event<ScreenEvents$BeforeExtract> beforeExtract(Screen screen)` → `void beforeExtract(Screen, GuiGraphicsExtractor, int mouseX, int mouseY, float tickDelta)`
  - `public static Event<ScreenEvents$AfterBackground> afterBackground(Screen screen)` → `void afterBackground(Screen, GuiGraphicsExtractor, int mouseX, int mouseY, float tickDelta)`
  - `public static Event<ScreenEvents$AfterForeground> afterForeground(Screen screen)` → `void afterForeground(Screen, GuiGraphicsExtractor, int mouseX, int mouseY, float tickDelta)`
  - `public static Event<ScreenEvents$AfterExtract> afterExtract(Screen screen)` → `void afterExtract(Screen, GuiGraphicsExtractor, int mouseX, int mouseY, float tickDelta)`
  - `public static Event<ScreenEvents$BeforeTick> beforeTick(Screen)` / `afterTick(Screen)` / `remove(Screen)`
- **`Screens`:**
  - `public static List<AbstractWidget> getWidgets(Screen)` (useful inside `AFTER_INIT` to add vanilla `Button` widgets to an existing container screen!)
  - `public static Font getFont(Screen)`
  - `public static Minecraft getMinecraft(Screen)`
- **`ScreenMouseEvents`:**
  - `allowMouseClick(Screen)` → `boolean allowMouseClick(Screen screen, MouseButtonEvent event)`
  - `beforeMouseClick(Screen)` → `void beforeMouseClick(Screen screen, MouseButtonEvent event)`
  - Also `afterMouseClick`, `allow/before/afterMouseRelease`, `allow/before/afterMouseDrag`, `allow/before/afterMouseScroll`.
- **`ScreenKeyboardEvents`:**
  - `allowKeyPress(Screen)` → `boolean allowKeyPress(Screen screen, KeyEvent event)`
  - `beforeKeyPress(Screen)` → `void beforeKeyPress(Screen screen, KeyEvent event)`
  - Also `afterKeyPress`, `allow/before/afterKeyRelease`, `allow/before/afterCharType`.
- **MC 26.3 input record types (`net.minecraft.client.input`):**
  - `MouseButtonEvent(double x, double y, MouseButtonInfo buttonInfo)`: `public double x()`, `public double y()`, `public int button()`, `public int input()`, `public int modifiers()`, `public MouseButtonInfo buttonInfo()`
  - `KeyEvent(int key, int scancode, int modifiers)`: `public int key()`, `public int keycode()`, `public int input()`, `public int shortcutKey()`, `public int modifiers()`

### 3.2 `AbstractContainerScreen`, `ContainerScreen` & `AbstractSignEditScreen`

- **`net.minecraft.client.gui.screens.inventory.AbstractContainerScreen<T extends AbstractContainerMenu>`:**
  - `public T getMenu()` (only public menu accessor)
  - `protected final int imageWidth;`
  - `protected final int imageHeight;`
  - `protected int leftPos;`
  - `protected int topPos;`
  - `protected net.minecraft.world.inventory.Slot hoveredSlot;`
  - **Note on visibility:** `leftPos`, `topPos`, `imageWidth`, `imageHeight`, and `hoveredSlot` are **`protected`**, NOT `public` (and there are no public `getGuiLeft()`/`getXSize()` getters in Mojang 26.3).
  - **Vanilla `ContainerScreen` (`ChestMenu`) exact layout** (verified from `ContainerScreen` bytecode):
    - `imageWidth = 176`
    - `imageHeight = 114 + menu.getRowCount() * 18` (e.g. `222` for 6-row chest)
    - `leftPos = (screen.width - imageWidth) / 2`
    - `topPos = (screen.height - imageHeight) / 2`
    *(Or use a tiny Mixin `@Accessor` on `AbstractContainerScreen` if non-chest container sizes vary.)*
- **`net.minecraft.world.inventory.ChestMenu`:**
  - `public int getRowCount()`
  - `public Container getContainer()`
- **`net.minecraft.client.gui.screens.inventory.AbstractSignEditScreen`:**
  - Check via `screen is AbstractSignEditScreen` (covers both standing/wall `SignEditScreen` and `HangingSignEditScreen`).
  - Public methods: `keyPressed(KeyEvent)`, `charTyped(CharacterEvent)`, `extractRenderState(GuiGraphicsExtractor, int, int, float)`, `onClose()`, `removed()`, `tick()`, `isPauseScreen()`, `isInGameUi()`.

### 3.3 `Inventory` & `ItemStack` (`net.minecraft.world.entity.player.Inventory` / `net.minecraft.world.item`)

- **`Inventory`:**
  - `public static final int INVENTORY_SIZE;` (`36`)
  - `private final NonNullList<ItemStack> items;` (**`private`**, not accessible directly!)
  - `public NonNullList<ItemStack> getNonEquipmentItems()` — public accessor for the 36 main inventory slots (`0..35`)!
  - `public int getContainerSize()`
  - `public ItemStack getItem(int index)` — valid across `0 until inventory.nonEquipmentItems.size` (or `0 until 36` / `getContainerSize()`)
  - `public int getFreeSlot()` — returns first empty main-slot index, or `-1` (`NOT_FOUND_INDEX`) if full
  - `public int getSlotWithRemainingSpace(ItemStack stack)`
- **`ItemStack` (implements `ItemInstance`):**
  - `public boolean isEmpty()`
  - `public int getCount()` (and `ItemInstance.count()`)
  - `public default int getMaxStackSize()` (defined on `net.minecraft.world.item.ItemInstance`, inherited by `ItemStack`)
