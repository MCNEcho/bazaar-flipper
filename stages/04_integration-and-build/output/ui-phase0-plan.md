# Phase 0 Plan - Bazaar Flipper GUI, HUD, Settings & Graph System

**Target:** `bazaar_flipper` (`com.bazaarflipper`), MC `26.3` (from `mod/gradle.properties`), Fabric Loader `0.20.1`, Fabric API `0.170.0+26.3`, FLK `1.14.4+kotlin.2.5.0`, Java 25, client-side only.
**Audit proof:** [phase0-research.md](phase0-research.md), [verify-phase0-research.md](verify-phase0-research.md).

---

## 1. Existing Settings Inventory & Bazaar Feature Matrix

### 1.1 Git History & Legacy Files
- Workspace is **not** currently a git repository -> no git history of removed options exists.
- Legacy config file: `.minecraft/config/bazaar_flipper/config.json` (Gson JSON, no `schemaVersion`, 36 fields).
- Legacy settings UI: `BazaarSettingsScreen.kt` + `SettingsDraft.kt` (4-tab screen) — kept intact until Phase 3 covers 100% of active settings, then replaced cleanly so only one screen writes config.
- Legacy HUD: `FlipHudOverlay.kt` (static `hudX`/`hudY` box) — upgraded in Phase 5 with anchor+offset layout migration from `(hudX, hudY)` -> `TOP_LEFT + (hudX, hudY)`.

### 1.2 Old Settings Inventory (`ModConfig.kt` — All 36 Fields)

| # | Old Key | Type | Default | Valid Range | Where Used | Status | New Menu Category |
|---|---|---|---|---|---|---|---|
| 1 | `bazaarFlipperUpgrade` | `BazaarTaxTier` | `NONE` (1.25%) | `NONE`, `TIER_1`, `TIER_2` | `FlipScorer`, `FlipHudOverlay`, `BazaarClientController` | Working | General / Flip Finder |
| 2 | `minMarginCoins` | `Double` | `100.0` | `>= 0.0` | `FlipScorer` | Working | Flip Finder |
| 3 | `minMarginPercent` | `Double` | `2.0` | `>= 0.0` | `FlipScorer` | Working | Flip Finder |
| 4 | `minHourlyVolume` | `Double` | `100.0` | `>= 0.0` | `FlipScorer` | Working | Flip Finder |
| 5 | `preferKnownVolume` | `Boolean` | `true` | `true`/`false` | `FlipScorer` | Working | Flip Finder |
| 6 | `estimatedFillShare` | `Double` | `0.05` | `0.001..1.0` | `FlipScorer` | Working | Flip Finder |
| 7 | `minEstimatedProfitPerHour` | `Double` | `50_000.0` | `>= 0.0` | `FlipScorer` | Working | Flip Finder |
| 8 | `maxOrderBudgetCoins` | `Double` | `10_000_000.0` | `> 0.0` | `FlipScorer`, `BazaarAutomationEngine` | Working | Flip Finder |
| 9 | `maxSpreadRatio` | `Double` | `10.0` | `> 1.0` | `FlipScorer` | Working | Flip Finder |
| 10 | `minOrderCount` | `Int` | `1` | `0..100_000` | `FlipScorer` | Working | Flip Finder |
| 11 | `applyUndercut` | `Boolean` | `true` | `true`/`false` | `FlipScorer` | Working | Flip Finder |
| 12 | `maxResults` | `Int` | `20` | `1..200` | `FlipScorer` | Working | Flip Finder |
| 13 | `marketSourceMode` | `MarketSourceMode` | `COFLNET` | `COFLNET`, `HYBRID`, `API`, `GUI` | `HybridMarketSource`, `BazaarClientController`, `FlipHudOverlay` | Working | Data |
| 14 | `bazaarNavigationMode` | `BazaarNavigationMode` | `SEARCH_SIGN` | `DIRECT_COMMAND`, `MENU_TRAVERSAL`, `SEARCH_SIGN` | `BazaarAutomationEngine`, `BazaarClientController` | Working | Orders & Profit (Automation group) |
| 15 | `coflnetApiBaseUrl` | `String` | `https://sky.coflnet.com` | `http(s)://` URL | `CoflnetBazaarSource` | Working | Data -> Advanced |
| 16 | `coflnetSessionToken` | `String` | `""` | trimmed string (masked) | `CoflnetWebSocketClient`, `CoflnetBazaarSource` | Working | Data -> Advanced |
| 17 | `coflnetPollIntervalSec` | `Int` | `60` | `10..3_600` | `CoflnetBazaarSource` | Working | Data |
| 18 | `coflnetBatchSize` | `Int` | `10` | `1..100` | `CoflnetBazaarSource` | Working | Data -> Advanced |
| 19 | `apiBaseUrl` | `String` | `https://api.hypixel.net` | `http(s)://` URL | `HypixelBazaarApiSource`, `HypixelAuctionApiSource` | Working | Data -> Advanced |
| 20 | `apiKey` | `String` | `""` | trimmed string (masked) | `HypixelBazaarApiSource`, `HypixelAuctionApiSource` | Working | Data -> Advanced |
| 21 | `bazaarApiPollIntervalSec` | `Int` | `30` | `5..3_600` | `HypixelBazaarApiSource` | Working | Data |
| 22 | `auctionApiEnabled` | `Boolean` | `true` | `true`/`false` | `HypixelAuctionApiSource`, `BazaarClientController` | Working | Data |
| 23 | `auctionApiPollIntervalSec` | `Int` | `60` | `15..3_600` | `HypixelAuctionApiSource` | Working | Data |
| 24 | `auctionMaxPagesPerPoll` | `Int` | `50` | `1..200` | `HypixelAuctionApiSource` | Working | Data -> Advanced |
| 25 | `maxActiveOrders` | `Int` | `5` | `1..28` | `BazaarAutomationEngine` | Working | Orders & Profit |
| 26 | `requireLivePurseForAutoBuy` | `Boolean` | `true` | `true`/`false` | `BazaarAutomationEngine` | Working | Orders & Profit |
| 27 | `confirmPriceTolerancePercent` | `Double` | `10.0` | `0.0..100.0` | `BazaarAutomationEngine` | Working | Orders & Profit |
| 28 | `minOrderAgeBeforeCancelSec` | `Long` | `300L` | `0..86_400` | `BazaarOrderTracker` | Working | Orders & Profit |
| 29 | `orderCancelMinutesPerMillion` | `Double` | `15.0` | `0.0..10_000.0` | `BazaarOrderTracker` | Working | Orders & Profit |
| 30 | `cancelSuppressSec` | `Long` | `30L` | `0..3_600` | `BazaarOrderTracker` | Working | Advanced |
| 31 | `autoActionEnabled` | `Boolean` | `false` | `true`/`false` | **NONE** (only `ModConfig`/`SettingsDraft`/`BazaarSettingsScreen`) | **DEAD / UNUSED** | **Decision needed** (wire as master gate or drop) |
| 32 | `actionDelayMs` | `Long` | `350L` | `50..10_000` | `BazaarAutomationEngine` | Working | Orders & Profit |
| 33 | `hudEnabled` | `Boolean` | `true` | `true`/`false` | `FlipHudOverlay`, `BazaarClientController` | Working | HUD |
| 34 | `hudX` | `Int` | `8` | `0..4_000` | `FlipHudOverlay` | Working | Migrated -> `TOP_LEFT` anchor `offsetX` |
| 35 | `hudY` | `Int` | `8` | `0..4_000` | `FlipHudOverlay` | Working | Migrated -> `TOP_LEFT` anchor `offsetY` |
| 36 | `debugLogging` | `Boolean` | `true` | `true`/`false` | `ModTelemetry` | Working | Advanced |

### 1.3 Existing Keybinds, Commands & Hard-Coded Constants
- **Keybinds (all preserved):** `H` (`key.bazaar_flipper.toggle_hud`), `K` (`key.bazaar_flipper.emergency_stop`), `B` (`key.bazaar_flipper.open_settings`). New optional unbound/default keybinds: open Flip Table, open HUD Editor, open Graphs.
- **Commands (all preserved):** `/bzflip status|top|hud|reload|settings|config|gui|api refresh|nav|source|auto start|auto stop|order buy|order sell|order manage|capture start|capture stop`. Adding: `/bzflip menu` (alias to new settings screen), `/bzflip hud edit`, `/bzflip hud reset`, `/bzflip flips`, `/bzflip graphs`.
- **Hard-coded constants worth surfacing (in Advanced / HUD / Graphs):** HUD row count (`5`), `staleDataThresholdSec` (currently missing!), `debug.log` max bytes (`2 MB`), `DEFAULT_STUCK_TIMEOUT_MS` (`15s`), `DEFAULT_COOLDOWN_BACKOFF_MS` (`3s`), `REQUEST_TIMEOUT_SECONDS` (`15s`).

### 1.4 Bazaar Features: Existing vs. Proposed

| Feature | Status Today | Phase |
|---|---|---|
| Core flip filters (`minMarginCoins`, `minMarginPercent`, `minHourlyVolume`, `maxOrderBudgetCoins`, `maxSpreadRatio`, `minOrderCount`, `applyUndercut`, `preferKnownVolume`, `estimatedFillShare`, `minEstimatedProfitPerHour`) | **Exists** | Carry over (Phase 1 & 3) |
| Tax tiers (`NONE` 1.25%, `TIER_1` 1.125%, `TIER_2` 1.000%) & verified buy/sell polarity | **Exists** | Carry over + explicit `instantBuyPrice`/`instantSellPrice` clarity tests (Phase 1) |
| Market sources (`Coflnet`, `Hypixel Bazaar`, `Hypixel AH`, `GUI`, `Hybrid`) | **Exists** | Add backoff/retry, stale-data age tracking, SkyBlock scoreboard detection (Phase 1 & 4) |
| Live order tracking (`BazaarOrderTracker`), purse reading, automation | **Exists** | Keep unchanged functionally; expose read-only metrics to HUD/Graphs/Orders UI |
| Additional filters: `maxPricePerItem`, `orderSizeLimit`, item categories, blacklist, favorites/watchlist, sort modes, editable presets (Safe/Balanced/High Margin/High Volume) | **Proposed** | Phase 4 |
| Virtualized Flip Table screen (reorder/resize columns, click-sort, search, pin rows, copy item name) & Item Detail modal (spread, tax, depth, price graph) | **Proposed** | Phase 4 & 6 |
| Realized profit ledger (session / day / all-time from player screens & chat; coins tied up; estimates labelled) | **Proposed** | Phase 4 |
| Price manipulation warning (deviation from rolling average + low volume sensitivity) | **Proposed** | Phase 4 |
| Alerts & Notifications engine (order filled, outbid/undercut, target price, margin threshold, price spike; per-event toast/chat/title/sound, volume, cooldown, test button; suppressed on stale data) | **Proposed** | Phase 7 |
| 8 Built-in themes + custom theme editor + 4.5:1 WCAG contrast checker & one-click fix + blur/opacity/corners/density/scale/animations | **Proposed** | Phase 2 & 3 |
| Movable anchor+offset HUD elements (Top Flips, Active Orders, Session Profit, Watchlist, Mini Graph, Data Age) + Drag-and-drop HUD Editor + F1/F3/SkyBlock/menu visibility + number/time formatting | **Proposed** | Phase 5 |
| Ring-buffer history store + Graphs (line/area/bar/step/sparkline, hover crosshair, legend toggle, pause, CSV export, player buy/sell markers, compact storage cap) | **Proposed** | Phase 6 |
| Profiles (auto-switch by server/world), Untrusted Import/Export (file/clipboard, secret redaction, diff confirm), First-Run Wizard (Minimal/Balanced/Detailed), About Page, Full `en_us.json` i18n, Keyboard/Narrator accessibility, Optional Mod Menu | **Proposed** | Phase 7 & 8 |
| **Unlisted Required Additions:** SkyBlock scoreboard detector (`SKYBLOCK` title check), secret masking/redaction (`coflnetSessionToken` & `apiKey` never exported or copied in About debug info), exponential HTTP backoff + stale-data guard, `git init` for per-phase commits, per-element HUD fail-safe circuit breaker (`try/catch` disable + log once), frame-time micro-profiler (`< 0.1 ms` avg HUD measurement) | **Required** | Phases 1, 5, 7, 8 |

---

## 2. File & Package Plan (`mod/src/main/kotlin/com/bazaarflipper/`)

Strict 6-layer separation + isolated MC `26.3` compat layer:

- **`config/model/`** *(pure Kotlin, `@Serializable`, 0 MC imports)*: `AppConfig.kt` (`schemaVersion = 2`), `FilterConfig.kt`, `HudLayoutConfig.kt` (anchors + offsets + element styles), `ThemeConfig.kt`, `GraphConfig.kt`, `AlertConfig.kt`, `ProfileConfig.kt`, `BazaarPresets.kt`.
- **`config/storage/`** *(pure Kotlin, 0 MC UI imports)*: `ConfigStore.kt` (atomic temp-file + move, `.bak` corrupt recovery, single-field reset & clamping, ignore unknown keys, debounced off-render-thread immutable snapshot save), `LegacyConfigMigrator.kt` (`v0/v1 Gson -> v2 kotlinx.serialization`, lossless migration of all 36 fields + `(hudX, hudY)` -> `TOP_LEFT` anchor, idempotent), `ProfileStore.kt`, `ImportExportCodec.kt` (size-limited untrusted validation + secret stripping + change diff).
- **`config/definitions/`**: `SettingSpec.kt` (typed descriptor: id, category, type, default, range, i18n keys, keywords, enabled/visible predicate), `SettingRegistry.kt` (single source of truth generating menu, search, dirty markers, undo/redo, reset).
- **`ui/compat/`** *(ONLY package touching version-sensitive MC `26.3` / Fabric GUI APIs)*: `McGuiCompat.kt` (`GuiGraphicsExtractor`, `Matrix3x2fStack` push/pop, scissor guard with `try/finally`, tooltips, item icons, `Hud.isHidden()`, `DebugScreenOverlay.showDebugScreen()`, `Hud.setTitle/setSubtitle`, `Gui.toastManager()`, `Blaze3D.openPath/openUri`, `SoundManager`, `GameNarrator`, `KeyboardHandler.clipboard`, `Window` scale), `McScreenAdapter.kt` (`extractRenderState`, `MouseButtonEvent`, `KeyEvent`, `CharacterEvent`), `ModMenuIntegration.kt` (optional).
- **`ui/theme/`**: `ThemeRoles.kt` (all 20+ ARGB color roles incl. series 1–6 & Bazaar buy/sell/profit/loss/stale), `BuiltInThemes.kt` (8 read-only themes: Dark, Light, Vanilla MC, Midnight/OLED, High Contrast, Colorblind-Safe, Gilded Coin, Trading Terminal), `ContrastChecker.kt` (WCAG 4.5:1 math + one-click fix).
- **`ui/widgets/`**: `UiWidget.kt`, `ToggleWidget.kt`, `SliderInputWidget.kt`, `DropdownWidget.kt`, `SegmentedWidget.kt`, `ValidatedTextWidget.kt`, `KeybindCaptureWidget.kt`, `ReorderableListWidget.kt`, `ActionButtonWidget.kt`, `ColorPickerWidget.kt` (SV square, hue, alpha, hex, recents, copy/paste, old-vs-new).
- **`ui/screens/`**: `BazaarSettingsScreen.kt` (replaces old screen in Phase 3: sidebar, search, undo/redo, reset, live preview, collapsible details panel), `ThemeEditorScreen.kt`, `FlipTableScreen.kt` (virtualized rows, draggable/resizable columns), `ItemDetailScreen.kt`, `GraphScreen.kt`, `HudEditorScreen.kt`, `FirstRunScreen.kt`, `ImportConfirmModal.kt`, `AboutPanel.kt`.
- **`ui/hud/`**: `HudAnchor.kt` (9 anchors + screen clamping), `HudElementRegistryWrapper.kt` (fail-safe disable-on-exception + frame-time rolling measurement), `TopFlipsElement.kt`, `ActiveOrdersElement.kt`, `SessionProfitElement.kt`, `WatchlistElement.kt`, `MiniGraphElement.kt`, `DataAgeElement.kt`.
- **`graphs/`** *(pure math + ring buffers)*: `PriceHistoryStore.kt` (fixed-size ring buffers, compact disk cap, CSV export), `GraphDownsampler.kt` (min/max per pixel column, gap preservation, honest smoothing, edge states), `GraphRenderer.kt` (line, area, bar from 0, step depth, sparkline, hover crosshair, non-color series markers).
- **`alerts/` & `profit/`**: `AlertEngine.kt` (5 event types, stale-data suppression, per-event cooldown), `RealizedProfitLedger.kt` (session/day/all-time from player screens & chat), `SkyBlockDetector.kt` (scoreboard title detection).
- **`resources/assets/bazaar_flipper/lang/en_us.json`**: 100% of visible UI strings.

---

## 3. Verified Minecraft `26.3` & Fabric `0.170.0+26.3` APIs

Confirmed via JDK 25 `javap` on `minecraft-merged-7a85c54fc6-26.3.jar` & Fabric API `0.170.0+26.3`:
- **Rendering:** `GuiGraphicsExtractor` (`fill`, `fillGradient`, `outline`, `horizontalLine`, `verticalLine`, `text`, `centeredText`, `textWithWordWrap`, `item`, `enableScissor`/`disableScissor`, `setTooltipForNextFrame`, `setComponentTooltipForNextFrame`, `guiWidth`/`guiHeight`) + `pose(): org.joml.Matrix3x2fStack` (`pushMatrix`/`popMatrix`/`translate`/`scale`).
- **Screens & Input:** `Screen.extractRenderState(GuiGraphicsExtractor, int, int, float)`, `extractBackground`, `extractBlurredBackground(GuiGraphicsExtractor)`, `shouldCloseOnEsc`, `MouseButtonEvent(x, y, buttonInfo)`, `KeyEvent(key, keycode, modifiers)` (SDL constants + `InputQuirks.EDIT_SHORTCUT_KEY_MODIFIER`), `CharacterEvent(codepoint)`.
- **HUD & Visibility:** `HudElementRegistry.addLast/attachElementAfter`, `client.gui.hud.isHidden()` (F1), `client.debugOverlay.showDebugScreen()` (F3), `client.gui.screen()` / `setScreen(...)`, `client.window.guiScaledWidth`/`guiScaledHeight`/`guiScale`.
- **Feedback & OS:** `client.gui.toastManager()` + `SystemToast.add(...)`, `client.gui.hud.setTitle/setSubtitle/setOverlayMessage`, `client.soundManager.play(SimpleSoundInstance.forUI(...))`, `client.narrator.saySystemNow(...)`, `client.keyboardHandler.clipboard`, `Blaze3D.openPath(Path)` & `Blaze3D.openUri(URI)`.
- **Client GameTests & Screenshots:** `fabric-client-gametest-api-v1:6.0.17` (`FabricClientGameTest`, `ClientGameTestContext.setScreen`, `resizeWindow`, `takeScreenshot`).

---

## 4. Text Wireframes

### 4.1 Settings Menu (`BazaarSettingsScreen`)
```text
+---------------------------------------------------------------------------------------------------+
| Bazaar Flipper Settings  [Search settings...                 ] [Undo] [Redo] [Profile: Default v] |
+--------------------+---------------------------------------------+--------------------------------+
| CATEGORIES         | FLIP FINDER               [Reset Category]  | DETAILS / LIVE PREVIEW         |
| > General          |---------------------------------------------| (collapses when width < 680px) |
| * Flip Finder   *  | v Core Filters                              |                                |
|   Orders & Profit  |   Min Profit / Item  *  [===|-----] [100  ] | Min Profit / Item              |
|   Alerts           |   Min Margin %          [==|------] [2.0  ] | Minimum net coins earned per   |
|   HUD              |   Min Hourly Volume     [===|-----] [100  ] | item after Bazaar tax.         |
|   Graphs           |   Prefer Known Volume   [ ON ]              |                                |
|   Appearance       |   Est. Fill Share       [=|-------] [0.05 ] | Default: 100.0  Range: >= 0    |
|   Keybinds         |   Min Est. Profit/Hr    [===|-----] [50000] | [Reset Setting]                |
|   Data             | > Manipulation & Presets                    |                                |
|   Profiles         |   Preset: [Safe][Balanced][Margin][Volume]  | Live Preview:                  |
|   Advanced         |   (Greyed if off: reason shown inline)      | 47 of 298 known items pass     |
|   About            |                                             | Top: Pumpkin Guts (+105k/u)    |
+--------------------+---------------------------------------------+--------------------------------+
| * = modified from default   [Reset All...]                         [Cancel (Esc)]   [   Done   ]  |
+---------------------------------------------------------------------------------------------------+
```

### 4.2 HUD Layout Editor (`HudEditorScreen`)
```text
+---------------------------------------------------------------------------------------------------+
| HUD Editor  [Snap: ON (Hold Alt to disable)]  [Grid: OFF]  [Reset All]  [Cancel]  [Done]          |
|---------------------------------------------------------------------------------------------------|
|  +---------------------------+        : (center snap guide)        +--------------------+         |
|  | [Top Flips]  (SELECTED)   |        :                            | [Data Age]         |         |
|  | #1 Pumpkin Guts  +105k    |        :                            | BZ: 12s ago (LIVE) |         |
|  | #2 Fuel Gabagool +23k     |        :                            | Purse: 14.2M       |         |
|  +---------------------------+        :                            +--------------------+         |
|                                       :                                                           |
|  +---------------------------+        :                            +--------------------+         |
|  | [Mini Graph: E. Wheat]    |        :                            | [Session Profit]   |         |
|  |  /\  /\_  681c / 435c     |        :                            | +1.42M (est)       |         |
|  +---------------------------+        :                            +--------------------+         |
|---------------------------------------------------------------------------------------------------|
| Selected: Top Flips | Anchor: TOP_LEFT | Offset: (+8, +8) | Scale: 1.0x | Opacity: 85%            |
| Arrows = Nudge 1px (Shift = 10px) | [Toggle Visible] [Style...] [Reset Element]                   |
+---------------------------------------------------------------------------------------------------+
```

---

## 5. Risks & Questions Requiring Owner Approval

### Risks
1. **Unobfuscated MC `26.3` GUI & Client GameTest stability:** `26.3` changed `Gui`/`Hud`/`Blaze3D`/SDL input significantly; isolating every MC call in `ui/compat/` prevents churn. Headless/Windows `runClientGameTest` screenshots depend on GPU/OpenGL context in the sandbox (will run unsandboxed for client test if needed, and verify screenshots visually).
2. **`kotlinx.serialization` plugin addition:** FLK already bundles `kotlinx-serialization-json:1.13.0`, but enabling `@Serializable` requires applying `kotlin("plugin.serialization") version "2.5.0"` in `mod/build.gradle.kts`.
3. **Old `BazaarSettingsScreen` parity:** We will NOT delete the existing `BazaarSettingsScreen` until Phase 3 covers every active field in Section 1.2 + passes migration tests.
4. **No git repository yet:** Section 11 asks for a local git commit after each phase, so we should initialize local git (`git init` + `.gitignore`) once approved.

### Questions Only You Can Answer
1. **Gradle plugin & optional Mod Menu dependency:** May I add `kotlin("plugin.serialization") version "2.5.0"` to `mod/build.gradle.kts` (needed for `kotlinx.serialization` config storage; zero new runtime jars since FLK already bundles `kotlinx-serialization-json:1.13.0`), and optionally `compileOnly("com.terraformersmc:modmenu:...")` once exact `26.3` coordinate is confirmed? **Recommended:** Yes to `kotlin("plugin.serialization") version "2.5.0"`; add Mod Menu as optional `compileOnly` in Phase 3 only if `26.3` artifact resolves cleanly (mod runs without it regardless).
2. **Dead/unused setting `autoActionEnabled`:** It currently exists in `ModConfig` (default `false`) but has zero runtime effect. Should Phase 1 wire it as a master safety switch (required to be `true` before `/bzflip auto start` runs) or drop it during `v1 -> v2` migration? **Recommended:** Wire it as the master safety switch for automated actions (keeping its default `false` and showing it under `Orders & Profit`).
3. **Proposed new Bazaar features (Section 1.4):** Approve building all proposed additions across Phases 1–8 (Flip Table, Item Detail, Manipulation Warning, Realized Profit Ledger, Alerts, History Ring Buffers & Graphs, 8 Themes + Custom Editor, Drag-and-Drop HUD Editor, Profiles, Import/Export, First-Run Setup, SkyBlock-only HUD detection, Secret Masking/Redaction)? **Recommended:** Yes — approve the full Phase 1–8 roadmap.
4. **Local git repo for per-phase commits:** Workspace has no `.git` yet. May I run `git init` locally (no remote/push) with a clean `.gitignore` so each completed phase gets a local commit? **Recommended:** Yes.
5. **Flip Table scope in Phase 4:** Keep Phase 4 Flip Table & Item Detail strictly Bazaar-focused (preserving existing AH API polling in Data/HUD), or also add an Auction House BIN tab? **Recommended:** Keep Phase 4 Bazaar-focused so every screen stays cohesive and crisp, with AH BIN tab deferred unless you want it now.
