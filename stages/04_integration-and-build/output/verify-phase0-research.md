pass

# Verification of `phase0-research.md`

Audited against `mod/` source files, Loom's cached `minecraft-merged-7a85c54fc6-26.3.jar`, and `fabric-client-gametest-api-v1-6.0.17+131f8d475d.jar` via JDK 25 `javap` on 2026-12-25.

| # | Criterion | Verdict | Evidence |
|---|---|---|---|
| 1 | `mod/` `.kt` inventory, `ModConfig` 36 fields & unused flag | **PASS** | `mod/src/main/kotlin/` contains `27` `.kt` files, including `ui/BazaarSettingsScreen.kt` and `ui/SettingsDraft.kt`. `BazaarClientController.kt:L157` registers `InputConstants.KEY_B` (`open_settings`). Python AST/regex parse of `ModConfig.kt` confirms **36** constructor fields matching `phase0-research.md` Section 2.1 1-for-1 (exact names, types, and defaults). `Select-String` across `mod/src/` confirms `autoActionEnabled` is referenced only in `ModConfig.kt`, `SettingsDraft.kt`, `BazaarSettingsScreen.kt`, and tests (unused at runtime). |
| 2 | JDK 25 `javap` MC `26.3` & Fabric GameTest signatures | **PASS** | Verified in `minecraft-merged-7a85c54fc6-26.3.jar`: `Gui.hud` (`public final Hud`) + `Hud.isHidden()`, `DebugScreenOverlay.showDebugScreen()`, `Blaze3D.openPath(Path)` & `Blaze3D.openUri(URI)`, `Gui.toastManager()`, `Screen.shouldCloseOnEsc()` (`public boolean`) & `Screen.extractBlurredBackground(GuiGraphicsExtractor)` (`protected void`), `Window.getGuiScaledWidth()` / `getGuiScaledHeight()` / `getGuiScale()`. Clarification note: `setTitle(Component)`, `setSubtitle(Component)`, and `setOverlayMessage(Component, boolean)` live on `net.minecraft.client.gui.Hud` (`client.gui.hud.setOverlayMessage(...)`), not directly on `Gui`. `fabric-client-gametest-api-v1-6.0.17+131f8d475d.jar` exposes `FabricClientGameTest.runTest(ClientGameTestContext)`. |
| 3 | Read-only integrity & link check | **PASS** | `mod/` and `phase0-research.md` were not modified. `python -I _tools/links.py` exited `0` (`48 files, 52 links and inputs checked, 0 broken`). |
