pass

# Audit of `api-settings-gui.md`

Verified independently via JDK 25 `javap` (`C:\Program Files\Zulu\zulu-25\bin\javap.exe`) against `minecraft-merged-7a85c54fc6-26.3.jar` on 2026-12-25.

| # | Criterion | Verdict | Evidence |
|---|---|---|---|
| 1 | `Screen`, `Button`, `EditBox`, `Tooltip`, `GuiGraphicsExtractor`, `Gui`, `InputConstants` | **PASS** | Exact matches in `minecraft-merged-7a85c54fc6-26.3.jar`: `Screen.extractRenderState(GuiGraphicsExtractor, int, int, float)` & `Screen.extractBackground(GuiGraphicsExtractor, int, int, float)` (no `Screen.render(...)`); `Button.builder(Component, Button.OnPress)`; `EditBox(Font, int, int, int, int, Component)`; `Tooltip.create(Component)` & `Tooltip.create(Component, Component)`; `GuiGraphicsExtractor.centeredText(Font, String/Component, int, int, int)`; `Gui.setScreen(Screen)`; `InputConstants.KEY_B = 5`. |
