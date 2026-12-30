# Bazaar Flipper

A Minecraft `26.3` Fabric mod (written in Kotlin) for finding, tracking, and automating SkyBlock Bazaar flips.

## Quick Start

1. Drop `bazaar-flipper-0.2.0.jar` into your `.minecraft/mods/` folder alongside **Fabric API** and **Fabric Language Kotlin**.
2. Join SkyBlock and press **`B`** (or run `/bzflip settings`) to open **Quick Start**.
3. Pick your **Profit Preset** (with live Est./h comparison), **Bazaar Flipper Tax Tier**, and **Flip Speed**, then click **Start** or press **`G`**.

> Want full control over thresholds, data sources (including Coflnet), or pacing? Toggle **Developer Mode** inside Quick Start to unlock every advanced setting.

## Key Features

- **Plug-and-Play Presets & Simple Mode** — Start flipping immediately with 4 profit-tuned presets (`Max Profit`, `High-Ticket`, `Safe`, `High-Volume`), live preset Est./h comparison, one-click category exclusions (`Exclude Essence`, `Exclude Unstackables`, `Exclude Enchanted Books`), and an in-screen Quick Controls bar (`Start/Stop`, `Pause/Resume`, `Sell-Off`).
- **Smart Purse-Aware Profit Engine** — Automatically adapts to your purse tier, learns from realized per-item profits and live fill speeds, prioritizes fast-rebound flips, and sizes orders safely from your total portfolio capital without overspending cash.
- **Anti-Bait, Churn & Slot-Hog Protection** — Rejects fake thin-level spreads on both buy and sell sides, caps order sizes to real sell-side flow, penalizes dense top-of-book walls, uses escalating relist backoff (`1x -> 2x -> 4x -> 8x`) so orders stop burning daily limit in 0.1-coin penny wars, and auto-quarantines zero-fill/high-churn items for 25 minutes.
- **Safety, Alerts & Background Running** — Humanized Gaussian pacing, optional idle-only natural AFK breaks, automatic mouse ungrab + background running while flipping, sound alert chimes on pauses/limits/kicks, server hub-kick/reboot auto-pause, and exact `[Bazaar]` chat-verified profit tracking.
- **Customizable HUD & Live Flip Finder** — Draggable HUD cards for top flips, active orders, session profit, and data freshness, plus a searchable Flip Finder with pin/disable shortcuts.

## Controls & Commands

### Keybinds
- **`B`** — Open Settings & Live Flip Finder (`Quick Start` / `Developer Mode`)
- **`G`** — Start or stop automated flipping
- **`P`** — Pause or resume automated flipping (works inside Bazaar menus)
- **`K`** — Emergency stop (works everywhere, including Bazaar menus and signs while running)
- **`H`** — Toggle the HUD overlay

### Commands
- `/bzflip settings` — Open the in-game settings & live flips UI
- `/bzflip auto start` / `/bzflip auto stop` — Start or stop automation
- `/bzflip selloff` — Unwind open buy orders and sell held flip items (respects stop-loss)
- `/bzflip selloff force` — Force unwind & sell all held flip items (bypasses stop-loss)
- `/bzflip stats` — Print session scorecard (realized profit, fills, outbid/stale cancels, avg fill time)
- `/bzflip top 10` — Show the top 10 scored flips in chat
- `/bzflip status` — Check current mod, data source, and order status
- `/bzflip pin <item>` / `/bzflip unpin <item>` — Boost or unpin a preferred item
- `/bzflip disable <item>` / `/bzflip enable <item>` — Blacklist or re-enable an item
- `/bzflip limit clear` — Manually clear a daily Bazaar limit pause

## Building & Installing

### Requirements
- **Minecraft:** `26.3` (Java 25)
- **Fabric Loader:** `0.20.1+`
- **Fabric API:** `0.170.0+26.3`
- **Fabric Language Kotlin:** `1.14.4+kotlin.2.5.0`

### Build the `.jar`

```powershell
cd mod
.\gradlew.bat build
```

The built mod `.jar` is output to `mod/build/libs/bazaar-flipper-0.2.0.jar`.

## Project Layout

- `mod/` — The Fabric 26.3 Kotlin mod source code, unit tests, and Gradle build
- `stages/` — Design notes, specs, and verification reports from each build stage
- `runs/` — Captured Bazaar GUI snapshots and test-server run records
- `_shared/` — Stable architecture and toolchain notes
