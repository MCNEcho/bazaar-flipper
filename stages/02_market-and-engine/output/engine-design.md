# Stage 02 Design - Capture Session, Config, and Flip Engine (Steps 2a-2c)

Design contract for Steps 2a–2c of `02_market-and-engine`. `GuiBazaarMarketSource` parsing is deferred to Step 2d until real clone-server container dumps arrive in `runs/run-001-bazaar-captures/`.

Verified MC `26.3` & Fabric API `0.170.0+26.3` signatures live in [api-26.3.md](api-26.3.md).

## 1. Configuration & Tax Tiers (`config/`)

Persisted via Gson as pretty-printed JSON at `.minecraft/config/bazaar_flipper/config.json` (`ConfigManager`).

| `BazaarTaxTier` | Upgrade Level | Tax Percent | Multiplier (`taxRate`) |
|---|---|---|---|
| `NONE` *(default)* | No Upgrade | `1.25%` | `0.0125` |
| `TIER_1` | First Upgrade | `1.125%` | `0.01125` |
| `TIER_2` | Second Upgrade | `1.000%` | `0.0100` |

Defaults: `minMarginCoins=500.0`, `minMarginPercent=2.0`, `minHourlyVolume=100.0`, `maxOrderBudgetCoins=10_000_000.0`, `maxSpreadRatio=10.0`, `minOrderCount=1`, `applyUndercut=true`, `maxResults=20`, `autoActionEnabled=false`, `actionDelayMs=350`, `hudEnabled=true`, `debugLogging=true`.

## 2. Step 2a: Read-Only Capture Session (`client/`)

**Only live screen hook allowed in Stage 02** (all other live screen wiring waits for Stage 03):

- **Commands (`ClientCommands`):**
  - `/bzflip capture start` — starts a capture session (auto-expires after **5 minutes** = `300_000 ms`).
  - `/bzflip capture stop` — ends the active session and reports saved file count.
- **Session lifecycle (`ClientTickEvents.END_CLIENT_TICK` + pure `ScreenCaptureSession`):**
  1. Idle when no session is active; automatically stops and notifies in chat when 5 minutes elapse.
  2. While active and `client.gui.screen()` is an `AbstractContainerScreen<*>` (`menu !== player.inventoryMenu`), monitors the container slot content fingerprint every tick.
  3. **Settle detection:** waits until container slots contain at least one non-empty item and remain unchanged for `3` consecutive ticks (or `40`-tick timeout if legitimately empty).
  4. **In-place content updates:** after dumping a settled screen, keeps watching the same screen; if the server updates slot contents without opening a new screen, waits for the new contents to settle and dumps again.
  5. **Exact duplicate skip:** tracks canonical content fingerprints (`title` + `containerSlotCount` + container slot payloads) across the session; skips saving if an identical screen state was already dumped in this session.
  6. **Ordered title-based filenames:** saves to `.minecraft/config/bazaar_flipper/captures/session-<yyyyMMdd-HHmmss>/<NNN>-<sanitized-title>.json` (e.g., `001-bazaar-farming.json`, `002-enchanted-wheat.json`).
  7. **Chat feedback:** prints a short client-side chat message for every saved file (plus start, stop, and 5-minute timeout).

## 3. Step 2b: Flip-Scoring Engine (`engine/`)

Pure Kotlin with **zero Minecraft/Fabric imports**. Consumes `MarketSnapshot` / `BazaarQuote` from `market/MarketSource.kt`.

### Missing / Unknown Volume Handling

- `BazaarQuote.buyVolumePerHour: Double?` and `sellVolumePerHour: Double?` are **nullable** (`null` = unknown, NOT `0.0`).
- `effectiveHourlyVolume: Double? = if (buyVolumePerHour != null && sellVolumePerHour != null) min(buyVolumePerHour, sellVolumePerHour) else null`
- `FlipCandidate.volumeUnknown: Boolean = (effectiveHourlyVolume == null)`
- When `volumeUnknown == true`:
  - **Bypasses** `minHourlyVolume` filter (never silently hidden due to missing GUI volume data).
  - `recommendedQuantity = min(floor(maxOrderBudgetCoins / entryBuyPrice), 71_680)` (not crushed to 0).
  - `score = netProfitPerUnit` (known-volume items continue using `netProfitPerUnit * sqrt(effectiveHourlyVolume)`).
- When `effectiveHourlyVolume != null` (known volume): `minHourlyVolume` filter still rejects low-volume items (`effectiveHourlyVolume < minHourlyVolume`).

### Formulas & Filtering

1. `entryBuyPrice = if (applyUndercut) buyOrderPrice + 0.1 else buyOrderPrice`
2. `exitSellPrice = if (applyUndercut) sellOfferPrice - 0.1 else sellOfferPrice`
3. `taxRate = config.bazaarFlipperUpgrade.taxRate` (`0.0125`, `0.01125`, or `0.0100`)
4. `netProfitPerUnit = exitSellPrice * (1.0 - taxRate) - entryBuyPrice`
5. `netMarginPercent = (netProfitPerUnit / entryBuyPrice) * 100.0`
6. Reject if non-positive prices/net profit, `netProfitPerUnit < minMarginCoins`, `netMarginPercent < minMarginPercent`, known `effectiveHourlyVolume < minHourlyVolume`, `sellOfferPrice / buyOrderPrice > maxSpreadRatio`, `buyOrderCount < minOrderCount || sellOrderCount < minOrderCount`, or `recommendedQuantity <= 0`.
7. Sort by `score` DESC, `netProfitPerUnit` DESC, `itemId` ASC; take `maxResults`.

## 4. Step 2d Plan

Save owner's dumps from `runs/run-001-bazaar-captures/` as fixtures in `mod/src/test/resources/fixtures/`, build `GuiBazaarMarketSource`, and report which captured items each filter removes before tuning thresholds.
