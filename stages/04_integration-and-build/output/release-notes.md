# Stage 04 Release Notes - Bazaar Flipper `0.1.0-beta.1` (MC `26.3` Fabric)

Deployable release artifact for live testing on the Skyblock clone server.

## 1. Release Artifact

- **Deployable `.jar`:** `mod/build/libs/bazaar-flipper-0.1.0-beta.1.jar`
- **Mod ID / Version:** `bazaar_flipper` `0.1.0-beta.1` (single Kotlin source set, 0 Mixins, 1,217 bundled Bazaar routes in `bazaar_routes.json`, 0 test fixtures bundled)

## 2. Client Requirements & Install Steps

1. **Minecraft:** `26.3` running on **JDK 25**
2. **Required Fabric stack in `.minecraft/mods/`:**
   - Fabric Loader `0.20.1+`
   - `fabric-api` `0.170.0+26.3`
   - `fabric-language-kotlin` `1.14.4+kotlin.2.5.0`
3. Remove any older `bazaar-flipper-0.1.0-alpha.1.jar` from `.minecraft/mods/` and copy in `mod/build/libs/bazaar-flipper-0.1.0-beta.1.jar`.
4. Launch Minecraft `26.3` and join the Skyblock clone server.

## 3. In-Game Settings Menu & Configuration (`config.json`)

Open the built-in 4-tab **Settings GUI** anytime in-game (zero extra mods required):
- Press **`B`** (configurable in Minecraft Controls under `Bazaar Flipper`), or run **`/bzflip settings`** (aliases `/bzflip config`, `/bzflip gui`).
- **4 Tabs:** `General & Sources`, `Filters & Scoring`, `Automation & Safety`, `HUD & Polling` — with hover tooltips, inline validation, `Save & Apply` (reconfigures pollers/WS/telemetry/HUD live without restarting), `Reset Defaults`, and `Cancel`.
- Also persisted at `.minecraft/config/bazaar_flipper/config.json`:
  - `bazaarFlipperUpgrade`: `"NONE"` (`1.25%` default) — switch to `"TIER_1"` (`1.125%`) or `"TIER_2"` (`1.000%`, observed on your test account) right in Tab 1.
  - `marketSourceMode`: `"COFLNET"` default (public REST, zero credentials, standard TLS; falls back to Hypixel v2 API + GUI). Add `"coflnetSessionToken"` only if you want Coflnet WebSocket flips enabled. Switch anytime in Tab 1 or `/bzflip source <coflnet|hybrid|api|gui>`.
  - `bazaarNavigationMode`: `"SEARCH_SIGN"` default. Switch anytime in Tab 1 or `/bzflip nav <direct|menu|search>` (`DIRECT_COMMAND`, `MENU_TRAVERSAL`, `SEARCH_SIGN`).
  - `apiBaseUrl`: `"https://api.hypixel.net"` (Hypixel v2 Bazaar & Auction House APIs).
  - Safety defaults: `requireLivePurseForAutoBuy = true`, `confirmPriceTolerancePercent = 10.0` (`±10%`), `minMarginCoins = 100.0`, `minMarginPercent = 2.0`, `minHourlyVolume = 100.0`, `preferKnownVolume = true`, `estimatedFillShare = 0.05`, `minEstimatedProfitPerHour = 50000.0`, `maxOrderBudgetCoins = 10000000.0`, `minOrderAgeBeforeCancelSec = 300`, `cancelSuppressSec = 30`.

## 4. Recommended Clone-Server Live Test Sequence

1. **Settings GUI & HUD sanity check:** Press **`B`** (or run `/bzflip settings`), switch Tax Upgrade Tier to `TIER_2 (1.000%)` if desired, click **Save & Apply**, confirm HUD renders (`H` toggle), and run `/bzflip status` & `/bzflip top 10`.
2. **Direct Mode -> Advanced Mode check:** Open `/bz`; if your account is in Direct Mode, verify the mod detects it and switches to Advanced Mode cleanly.
3. **Navigation mode test:** Test `/bzflip nav direct` -> `/bzflip order buy 10 Wheat` (verify whether `/bz <item>` works on the clone server), then test `/bzflip nav search` and `/bzflip nav menu`.
4. **Controlled order & failsafe test:** Run `/bzflip order buy 10 Wheat`, `/bzflip order manage` (verify claim/cancel), and `/bzflip order sell Wheat`. Press `K` (or `/bzflip auto stop`) to confirm instant emergency stop.
5. **Auto loop test:** Once single orders behave cleanly, run `/bzflip auto start` and observe `debug.log` + HUD; stop with `K` or `/bzflip auto stop`.

## 5. Log & Runtime File Capture Checklist (for Stage 05 Triage)

Drop the following files into `runs/run-002-live-test/` (already stamped from `_templates/test-run/`):
- `.minecraft/logs/latest.log`
- `.minecraft/config/bazaar_flipper/debug.log`
- `.minecraft/config/bazaar_flipper/config.json`
- Any new captures from `.minecraft/config/bazaar_flipper/captures/` (e.g., if any screen title/slot or AH screen needs inspection)

Then tell me what happened on the clone server and I will run **Stage 05 (`05_log-triage-and-iterate`)** against `runs/run-002-live-test/`.
