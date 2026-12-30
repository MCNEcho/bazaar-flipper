# Diagnosis: Custom Price Sign vs `Top Order +0.1` / `Best Offer -0.1`

Verified against [BazaarAutomationEngine.kt](file:///C:/Development/Bazaar%20Flipper/mod/src/main/kotlin/com/bazaarflipper/client/BazaarAutomationEngine.kt) and live `debug.log` (through `2026-12-26T05:39:38Z`, schema=4).

---

## 1. Exact Decision Lines in `BazaarAutomationEngine.kt`

Both price-selection menus branch directly on whether `targetCustomPrice != null`:

1. **Buy Order (`BazaarScreenKind.BUY_ORDER_PRICE` = `"How much do you want to pay?"`) — [BazaarAutomationEngine.kt:860-868](file:///C:/Development/Bazaar%20Flipper/mod/src/main/kotlin/com/bazaarflipper/client/BazaarAutomationEngine.kt#L860-L868):**
   ```kotlin
   BazaarScreenKind.BUY_ORDER_PRICE -> {
       if (targetCustomPrice != null) {
           step = Step.BUY_PRICE_SIGN
           recordAction(now, AutomationAction.ClickSlot(screen.containerId, 16, reason = "Custom Price"))
       } else {
           step = Step.BUY_CONFIRM
           recordAction(now, AutomationAction.ClickSlot(screen.containerId, 12, reason = "Top Order +0.1"))
       }
   }
   ```
   *(Confirmed against `006-how-much-do-you-want-to-pay.json`: slot `12` = `Top Order +0.1` (`minecraft:gold_nugget`), slot `16` = `Custom Price` (`minecraft:oak_sign`).)*

2. **Sell Offer (`BazaarScreenKind.SELL_OFFER_PRICE` = `"At what price are you selling?"`) — [BazaarAutomationEngine.kt:1036-1044](file:///C:/Development/Bazaar%20Flipper/mod/src/main/kotlin/com/bazaarflipper/client/BazaarAutomationEngine.kt#L1036-L1044):**
   ```kotlin
   BazaarScreenKind.SELL_OFFER_PRICE -> {
       if (targetCustomPrice != null) {
           step = Step.SELL_PRICE_SIGN
           recordAction(now, AutomationAction.ClickSlot(screen.containerId, 16, reason = "Custom Price"))
       } else {
           step = Step.SELL_CONFIRM
           recordAction(now, AutomationAction.ClickSlot(screen.containerId, 12, reason = "Best Offer -0.1"))
       }
   }
   ```
   *(Confirmed against `059-at-what-price-are-you-selling.json`: slot `12` = `Best Offer -0.1` (`minecraft:gold_nugget`), slot `16` = `Custom Price` (`minecraft:oak_sign`).)*

### Why It Takes the `Custom Price` Sign Path Right Now
- In **`completeSubFlow`** Step 4 (placing a new `AUTO_FLIP` buy order) at [BazaarAutomationEngine.kt:1765-1767](file:///C:/Development/Bazaar%20Flipper/mod/src/main/kotlin/com/bazaarflipper/client/BazaarAutomationEngine.kt#L1765-L1767):
  ```kotlin
  targetItemName = TextSanitizer.vanillaChatText(next.displayName)
  targetQuantity = cappedQty.coerceIn(1, MAX_ORDER_QTY)
  targetCustomPrice = next.entryBuyPrice
  ```
  Because `targetCustomPrice` is set to `next.entryBuyPrice` (non-null) for **every new `AUTO_FLIP` buy order**, `L861` always takes the `Custom Price` (`slot 16`) + `Sign` branch instead of clicking `Top Order +0.1` (`slot 12`).
- Every other `AUTO_FLIP` flow sets `targetCustomPrice = null` (so they DO click `slot 12`):
  - Outbid BUY relist (`L1718`: `targetCustomPrice = null`) → clicks `slot 12` (`Top Order +0.1`).
  - Pending / inventory-first SELL (`L1630`, `L1679`: `targetCustomPrice = null`) → clicks `slot 12` (`Best Offer -0.1`).
  - Standalone `/bzflip order buy` / `sell` (`cmdOrderBuy`/`cmdOrderSell` pass `customUnitPrice = null`) → clicks `slot 12`.
  - *(Note: `verifyConfirmPrice(screen)` at `L790-802` uses `val expected = targetCustomPrice ?: return null`, so if `AUTO_FLIP` switches new buy orders to `targetCustomPrice = null` / `slot 12`, keep a separate `expectedReferencePrice` so `verifyConfirmPrice` still guards against sudden price spikes on `Confirm Buy Order`!)*

---

## 2. Confirmation from Latest Live `debug.log` (`2026-12-26T05:35:40Z` – `05:39:38Z`, schema=4)

All 4 new `AUTO_FLIP` buy orders in the latest run clicked `slot=16 (Custom Price)` on `"How much do you want to pay?"` and typed `next.entryBuyPrice` into the sign:
1. **`Booster Cookie`** (`05:38:07`–`05:38:10`, item screen `Oddities ➜ Booster Cookie`):
   `slot=15` (`Create Buy Order`) → `slot=16` (`Custom Amount`) → `Sign: '1'` → **`Click slot=16 (Custom Price)` → `Sign: '13129583.1'`** → `slot=13` (`Confirm Buy Order`).
2. **`Tarantula Silk`** (`05:38:12`–`05:38:16`, `Tarantula Broodfather ➜ Tarantu`):
   `slot=15` → `slot=16` → `Sign: '64'` → **`Click slot=16 (Custom Price)` → `Sign: '268289.7'`** → `slot=13`.
3. **`Kismet Feather`** (`05:38:18`–`05:38:21`, `Catacombs Misc. ➜ Kismet Feather`):
   `slot=15` → `slot=16` → `Sign: '12'` → **`Click slot=16 (Custom Price)` → `Sign: '1410558.6'`** → `slot=13`.
4. **`Mithril Plate`** (`05:38:23`–`05:38:27`, `Forge ➜ Mithril Plate`):
   `slot=15` → `slot=16` → `Sign: '1'` → **`Click slot=16 (Custom Price)` → `Sign: '9561494.7'`** → `slot=13`.

By contrast, earlier when `targetCustomPrice` WAS `null` (outbid BUY relist for `53x Tarantula Silk` at `05:19:16.952`), the engine clicked **`Click slot=12 btn=0 shift=false (Top Order +0.1)`** with no price sign.
*(Also observed at `05:38:42.701`: `[WARN] [auto] Aborted: Stuck timeout in AUTO_FLIP/OPEN_MANAGE` right after `05:38:27.654 Command: /bz`.)*
