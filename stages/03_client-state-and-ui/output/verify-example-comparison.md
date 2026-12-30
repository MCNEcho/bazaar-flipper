pass

# Verification of `example-comparison.md` vs `Example Attempts/`

Spot-checked strictly read-only via Python `zipfile` on 2026-12-25.

| # | Criterion | Verdict | Evidence |
|---|---|---|---|
| 1 | `Example Attempts/` integrity | **PASS** | Contains strictly the 3 original archives (`auto-flipper-main.zip` 66,387 B, `flipperx-assist-main (1).zip` 257,738 B, `frikadellen-baf-121-main.zip` 793,327 B) with `0` extracted folders (`EXAMPLE_DIRS=[]`). `mod/` and `example-comparison.md` untouched. |
| 2 | Spot-checked archive paths & claims | **PASS** | Verified directly inside the zips: (1) `/bz` navigation in `frikadellen-baf-121-main/src/bot/client.rs:L5008-5046` (`"/bz {}"` with `bazaar_search_term`); (2) Scoreboard purse reader in `auto-flipper-main/src/BAF.ts:L191` (`Purse:` / `Piggy:`), `frikadellen-baf-121-main/src/bot/client.rs:L1554-1561` (`"Purse: "` / `"Piggy: "`), and `flipperx-assist-main/.../ScreenReader.java:L129-167` (`DisplaySlot.SIDEBAR` `sidebarLines()` + `"Cookie Buff"`, minor note: `flipperx` forwards `sidebar` lines generically rather than parsing `Purse:` client-side); (3) External WebSocket architecture across all 3 (`BAF.ts:L17,78` + `coflSessionManager.ts`, `AssistClient.java:L89,1577` `wss://bot.flipperx.digital/ws/assist` + `AssistSocket.java`, `src/websocket/client.rs:L35,92` Coflnet + `cofl_tls_connector`) with zero Hypixel v2 REST market endpoints (`hypixel_status.rs` only hits `status.hypixel.net/api/v2/summary.json`); (4) Stale/outbid order cancellation & failsafes (`MIN_ORDER_AGE_BEFORE_CANCEL_SECS = 300`, `CANCEL_SUPPRESS_SECS = 30`, `PRICE_FAILSAFE_BUY_THRESHOLD = 0.9`, `PRICE_FAILSAFE_SELL_THRESHOLD = 1.1`, `is_unstackable_item`, `vanilla_chat_text`, `Port264.java`/`LegacyPort.java`, `fastWindowClick.ts` `window_click` `blockId: 371`). |
| 3 | Workspace link check | **PASS** | `python -I _tools/links.py` exited `0` (`36 files, 50 links and inputs checked, 0 broken`). |
