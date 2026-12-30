# Architecture - Bazaar Flipper mod boundaries

Stable code structure and diagnostic conventions for `mod/`.

## Scope (Locked)

- **Read and action:** reads market data, scores and displays flips, and clicks, places orders, and sends commands to the Skyblock clone test server automatically.
- **Clone-server parity:** the clone server exposes the exact same APIs Hypixel uses (exact clone for testing).

## Module layout

Keep concerns cleanly separated under the mod's root package (locked in Stage 01 `spec.md`):

- `config/` — typed user settings (min margin, min volume, tax rate, action safety limits, HUD toggle, debug log verbosity) persisted as JSON in `.minecraft/config/`.
- `market/` — defines a `MarketSource` interface for normalized immutable market snapshots. Build the **in-game Bazaar GUI parser** implementation first; Hypixel-compatible HTTP API implementation plugs into `MarketSource` cleanly.
- `engine/` — pure flip-scoring logic (spread, net margin after tax, volume/fill-rate weighting, ranking, filtering) with zero Minecraft client UI dependencies.
- `client/` — Fabric client lifecycle hooks, keybinds, client commands, Bazaar screen/inventory state inspection, and automated click/order/command execution.
- `ui/` — lightweight in-game HUD overlay showing top ranked opportunities, active order state, and status/errors.
- `telemetry/` — structured runtime diagnostics writing concise, timestamped events to both the Minecraft log and an optional mod debug log file for `runs/` triage.

## Clone-server design rules

1. **Keep tunables configurable.** Endpoint URLs, tax rates, GUI title/slot matchers, and action delays live in `config/` or a dedicated constants file.
2. **Fail visibly in logs.** Whenever a network call fails, a GUI title does not match, or a slot/lore line cannot be parsed, emit a structured warning with raw observed text so Stage 05 can fix it in one pass from `runs/` logs.
3. **Keep client tick work non-blocking.** Heavy ranking or HTTP calls run off the render/client tick thread; UI and action handlers read atomic immutable snapshots.
