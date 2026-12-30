# Bazaar Flipper

A Minecraft `26.3` Fabric mod (written in Kotlin) for finding, tracking, and automating SkyBlock Bazaar flips.

## Quick Start

1. Drop `bazaar-flipper-0.3.0.jar` into your `.minecraft/mods/` folder alongside **Fabric API** and **Fabric Language Kotlin**.
2. Join SkyBlock and press **`B`** (or run `/bzflip settings`) to open **Quick Start**.
3. Pick your **Profit Preset** (with live Est./h comparison), **Bazaar Flipper Tax Tier**, **Flip Speed**, and optional **Auto-Scale Order Slots** / **Purse Floor Reserve**, then click **Start** or press **`G`**.

> Want full control over thresholds, data sources (including Coflnet), or pacing? Toggle **Developer Mode** inside Quick Start to unlock every advanced setting.

## Key Features

- **Plug-and-Play Presets & Simple Mode** — Start flipping immediately with 4 profit-tuned presets (`Max Profit`, `High-Ticket`, `Safe`, `High-Volume`), live preset Est./h comparison, one-click category exclusions (`Exclude Essence`, `Exclude Unstackables`, `Exclude Enchanted Books`), and an in-screen Quick Controls bar (`Start/Stop`, `Pause/Resume`, `Sell-Off`).
- **Smart Purse-Aware Profit Engine & Spike Defense** — Adapts to your purse tier, learns from realized per-item profits and live fill speeds, tracks live poll-delta volume flow, protects a configurable **Purse Floor Reserve**, prevents averaging down into underwater stock, and rejects overheated items spiking above their 7-day historical median.
- **Dynamic Slot Scaling, Partial BUY Harvesting & Smart Exits** — Optional **Auto-Scale Order Slots** utilizes Tier I/II order slots while reserving 3–4 slots for SELLs/claims; opt-in **Early Partial BUY Harvesting** turns stalled high-value partial fills into profit faster; stop-loss guards protect resting SELLs with an optional **Timed Stop-Loss Escape** capped by a hard `-15%` floor and per-session loss budget.
- **Anti-Bait, Churn & Quarantine Dashboard** — Rejects fake thin-level spreads on both sides, caps order sizes to real sell-side flow, penalizes dense top-of-book walls, uses escalating relist backoff (`1x -> 2x -> 4x -> 8x`), and auto-quarantines slot-hog items with an in-UI **Quarantined Items** panel (live timers + 1-click **Release** or **Blacklist**).
- **Unattended Ops, Discord Webhooks & Auto-Recovery** — Optional **Session Auto-Unwind** (timer, profit target, or daily limit %), private `secrets.json`-backed **Discord Webhook Alerts & Hourly Summaries**, opt-in **Hub-Kick / Limbo Auto-Recovery** (`/play sb` → `/warp home` → purse check), humanized Gaussian pacing, optional natural AFK breaks, mouse ungrab + background running, sound pause alerts, and a read-only startup GitHub update checker.
- **Multi-Day P&L Analytics, CSV Export & Sparkline HUD** — Persistent multi-day history (`Today` / `7d` / `All-Time`), per-item Winners/Losers & Profit-per-100M-Volume reports, 1-click CSV export, live slot-utilization HUD (`16/28 slots · 9B · 7S · 2 quar`), and a toggleable cumulative **Profit Sparkline** HUD.

## Controls & Commands

### Keybinds
- **`B`** — Open Settings & Live Flip Finder (`Quick Start` / `Developer Mode`)
- **`G`** — Start or stop automated flipping
- **`P`** — Pause or resume automated flipping (also cancels active auto-recovery safely)
- **`K`** — Emergency stop (works everywhere, including Bazaar menus and signs while running)
- **`H`** — Toggle the HUD overlay

### Commands
- `/bzflip settings` — Open the in-game settings & live flips UI
- `/bzflip auto start [minutes]` / `/bzflip auto stop` — Start (with optional auto-unwind timer) or stop automation
- `/bzflip selloff` / `/bzflip selloff force` — Unwind open buys & sell held items (`force` bypasses stop-loss)
- `/bzflip stats` — Print session scorecard (realized profit, fills, outbid/stale cancels, avg fill time)
- `/bzflip stats items` — Show Top Winners, Worst Losers, win rate, and Profit per 100M Volume
- `/bzflip stats history` — Show Today / 7d / All-Time totals and recent daily rollups
- `/bzflip stats export` — Export trades and daily history CSVs to `config/bazaar_flipper/exports/`
- `/bzflip quarantine` / `/bzflip unquarantine <item>` — View active quarantined items or release one immediately
- `/bzflip webhook status|paste|test|clear` — Manage your private Discord webhook in `secrets.json` (uses clipboard so tokens never enter chat history)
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

The built mod `.jar` is output to `mod/build/libs/bazaar-flipper-0.3.0.jar`.

## Project Layout

- `mod/` — The Fabric 26.3 Kotlin mod source code, unit tests, and Gradle build
- `stages/` — Design notes, specs, and verification reports from each build stage
- `runs/` — Captured Bazaar GUI snapshots and test-server run records
- `_shared/` — Stable architecture and toolchain notes
