# Bazaar Flipper

A Minecraft `26.3` Fabric mod (written in Kotlin) for finding, tracking, and automating SkyBlock Bazaar flips on a SkyBlock clone test server.

## Why it was made

Manually Bazaar flipping involves repeating the same loop over and over: checking margins and volume across hundreds of items, navigating menus, placing buy orders, checking if you were outbid, claiming filled orders, and creating sell offers.

This project was built to:
- **Find better flips automatically** instead of guessing or checking items one by one.
- **Automate the repetitive Bazaar UI loop** while keeping safety limits and an instant stop keybind.
- **Serve as a clean, testable sandbox** on a SkyBlock clone server where market parsing, flip scoring, and GUI automation can be tested, logged, and improved iteratively.

## How it works

The mod runs in four simple stages:

1. **Collects market data**  
   Pulls Bazaar prices, order book depth, and volume from public market APIs (Coflnet / Hypixel v2 API) and/or by reading the in-game Bazaar screens directly.

2. **Scores and ranks flips**  
   Filters items using your settings (minimum profit, margin %, hourly volume, tax tier, manipulation checks, and your live scoreboard purse) and ranks the best opportunities.

3. **Tracks and manages orders**  
   Navigates the Bazaar menus (via search, direct command, or category clicks) to place buy orders, claim fills, list sell offers, and detect when an order gets outbid so it can be canceled and relisted. Built-in safeguards check price tolerance, order caps, and escrow pacing.

4. **Displays live info in-game**  
   Shows top flips, active orders, and profit stats on a customizable HUD, with a full in-game Settings & Live Flips screen so you can tweak presets, filters, or disabled items without restarting Minecraft.

## Basic Controls

- **`B`** or `/bzflip settings` — Open the in-game settings & live flips UI
- **`H`** — Toggle the HUD overlay
- **`K`** or `/bzflip auto stop` — Emergency stop for automation
- `/bzflip auto start` — Start the automated flipping loop
- `/bzflip top 10` — Show the top 10 scored flips in chat
- `/bzflip status` — Check current mod and order status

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

The built mod `.jar` is output to `mod/build/libs/`. Drop it into your `.minecraft/mods/` folder alongside Fabric API and Fabric Language Kotlin.

## Project Layout

- `mod/` — The Fabric 26.3 Kotlin mod source code, tests, and Gradle build
- `stages/` — Design notes, specs, and verification reports from each build stage
- `runs/` — Captured Bazaar GUI snapshots and test-server run records
- `_shared/` — Stable architecture and toolchain notes
