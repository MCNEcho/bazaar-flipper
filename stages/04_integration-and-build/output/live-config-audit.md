# Live Config & Log Audit (`bazaar_flipper`)

Read-only audit of `C:\Users\gavin\AppData\Roaming\PrismLauncher\instances\26.3 Fabric\minecraft\config\bazaar_flipper` (executed with `BypassSandbox: true` after sandbox reported the external path absent). All secrets/identifiers are redacted (`apiKey` and `coflnetSessionToken` were empty `""`).

## 1. Files Present

| File | Size (bytes) | Last Modified (local) | Notes |
|---|---:|---|---|
| `config.json` | 6,162 | `2026-12-25T20:47:34` | Schema v3 active config |
| `config.json.v1.bak` | 1,075 | `2026-12-24T23:54:20` | v1->v2 migration backup |
| `config.json.v2.bak` | 5,823 | `2026-12-25T19:53:36` | v2->v3 migration backup |
| `debug.log` | 78,663 | `2026-12-25T20:54:58` | 783 lines across sessions up to `2026-12-26T04:54:58Z` |
| `profit_ledger.json` | 1,420 | `2026-12-25T20:54:58` | 1 open position, 3 realized trades |

## 2. Saved `config.json` Key Values

- **`filters.minMarginCoins`**: **`89,896,537,150.0` (~89.9B)** — **CONFIRMED** saved in `config.json` (caused by the prior `roundToInt` slider bug; `AppConfig.sanitized()` in the newly built jar resets `> 50_000_000.0` back to `100.0` on load).
- **`general`**: `fuckItWeBallMode = true`, `showAdvancedSettings = false`, `bazaarFlipperUpgrade = "TIER_2"` (`1.0%` tax rate), `compactNumbers = true`, `showItemIcons = true`, `activeProfileName = "Default"`.
- **`filters`**: `minMarginPercent = 10.0`, `minHourlyVolume = 100.0`, `preferKnownVolume = true`, `estimatedFillShare = 0.05`, `minEstimatedProfitPerHour = 2_000_000.0`, `maxOrderBudgetCoins = 80_000_000.0`, `budgetFractionOfPurse = 0.2`, `maxSpreadRatio = 10.0`, `minOrderCount = 1`, `applyUndercut = true`, `requireVerifiedBazaarCatalog = true`, `excludeGardenMutations = true`, `maxResults = 50`.
- **`orders`**: `bazaarNavigationMode = "SEARCH_SIGN"`, `maxActiveOrders = 28`, `requireLivePurseForAutoBuy = true`, `confirmPriceTolerancePercent = 10.0`, `minOrderAgeBeforeCancelSec = 300`, `outbidRelistCooldownSec = 20`, `useFlipOrderOnFullFill = true`, `dailyBazaarLimitCoins = 15_000_000_001.0` (~15B), `actionDelayMs = 350`.
- **`dataSource`**: `marketSourceMode = "COFLNET"`, `coflnetApiBaseUrl = "https://sky.coflnet.com"`, `coflnetSessionToken = "<REDACTED/empty>"`, `coflnetPollIntervalSec = 60`, `coflnetBatchSize = 10`, `apiBaseUrl = "https://api.hypixel.net"`, `apiKey = "<REDACTED/empty>"`, `bazaarApiPollIntervalSec = 30`, `auctionApiEnabled = true`, `auctionApiPollIntervalSec = 60`, `staleDataThresholdSec = 120`.
- **`appearance` / `hud` / `advanced`**: `themeId = "dark"`, `density = "COMPACT"`, `topFlips` + `dataAge` visible, `debugLogging = true`, `stuckTimeoutMs = 15000`, `cooldownBackoffMs = 3000`.

## 3. `profit_ledger.json` Summary

- Open position: `TARANTULA_SILK` (`108` units, cost basis `27,912,848.4` coins).
- Realized trades (`3`): `PRIMORDIAL_SHARD` (x1, `0.0`), `GOLD_INGOT` (x332, `0.0`), `TARANTULA_SILK` (x36, `+3,175,547.904` coins at `1%` tax).
- `allTimeRealizedProfit`: `3,175,547.904` coins; `dailyDateUtc`: `"2026-12-26"`; `dailyVolumeUsedCoins`: `100,052,241.1` coins (~`100.05M`).

## 4. `debug.log` Findings (783 lines, prior jar session ending `2026-12-26T04:54:58Z`)

- **No runtime errors, exceptions, HTTP 429s, cooldown chat warnings, or Purse-missing aborts** occurred in `debug.log`.
- **Legacy migration warnings (expected):** `L23` (`Dropped unused legacy key 'autoActionEnabled' during v1->v2 migration`) and `L201` (`Migrated config schema v2->v3 ...`).
- **Pre-fix stuck abort (`L77–108`, `2026-12-25T08:09Z`):** `Giant Fragment Laser` repeatedly clicked slot `45` and typed the search query `11` times before hitting `[WARN] [auto] Aborted: Stuck timeout in AUTO_FLIP/SEARCH_SIGN` (pre-livefixes; resolved in later builds).
- **Latest session (`L495–783`, `2026-12-26T04:42Z–04:54Z`):** Coflnet loaded `1917` tags (`cached=130/1917` at 10/60s), Hypixel Bazaar API synced `2262` products/30s, Auction API synced `~42k` listings/60s. Auto-flip placed diversified buy orders (`Glossy Gemstone`, `Kismet Feather`, `Voidgloom Fragment`, `Flawless Aquamarine Gemstone`), paused cleanly via `G` (`L669`, `L775`), and shut down cleanly (`L783`).
