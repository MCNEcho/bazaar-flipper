# Stage 03 Status - 03_client-state-and-ui

- **Stage:** `03_client-state-and-ui`
- **State:** `approved` (Stage 03 + Polish Pass verified PASS)
- **Updated:** 2026-12-24

## Locked Polish Decisions
- **Coflnet:** Public REST API default (`COFLNET`, standard TLS, zero creds) + optional WS when `coflnetSessionToken` set; keep Hypixel v2 API + GUI as fallback (`COFLNET | HYBRID | API | GUI`).
- **Navigation modes:** `DIRECT_COMMAND` (`/bz <item>`), `MENU_TRAVERSAL` (`/bz` category walk, 1,217 routes), `SEARCH_SIGN` (`/bz` -> Search sign, **default**); toggleable via config & `/bzflip nav`.
- **Sign input:** Native `AbstractSignEditScreen` (`ServerboundSignUpdatePacket`, 0 Mixins) + `vanillaChatText` sanitization + MC 26.3 SDL line-0 clear.
- **Safety:** `requireLivePurseForAutoBuy=true`, `±10%` Confirm failsafe, unstackable qty cap (`<=36` free slots), 5m-protected cancel + partial-fill collect-then-cancel + 30s suppression.

## Tasks (Polish Pass)
1. `[done]` Researcher (`flash`): verified Coflnet REST/WS + MC 26.3 SDL/scoreboard/inventory signatures -> `output/api-stage03-polish.md`
2. `[done]` Verifier (`flash`): audited `output/api-stage03-polish.md` -> `output/verify-api-stage03-polish.md` (PASS)
3. `[done]` Supervisor + Builder (`pro`): updated `client-flow.md`; built all polish features + 1,217 routes + 50 tests (`output/builder-03-polish.log`)
4. `[done]` Verifier (`flash`): verified JDK 25 `clean test build`, 50/50 tests, `.jar`, purity, `links.py` -> `output/verify-03-polish.md` (PASS)

## Blockers
- None (awaiting owner Stage 03 approval before Stage 04 release packaging)
