# Verified Minecraft `26.3` Settings GUI Signatures (Stage 04)

All signatures below were verified directly with JDK 25 `javap` (`C:\Program Files\Zulu\zulu-25\bin\javap.exe`) against Loom's cached unobfuscated Minecraft `26.3` jar (`minecraft-merged-7a85c54fc6-26.3.jar`).

> [!IMPORTANT]
> **Critical MC `26.3` `Screen` & Widget Changes (would fail to compile if older MC signatures were used):**
> 1. **`Screen.extractRenderState(...)` (NOT `render(...)`):** `Screen.render` does not exist in MC `26.3`. Override `public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta)` and `public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta)`.
> 2. **Opening a screen:** `client.gui.setScreen(screen)` via `net.minecraft.client.gui.Gui.setScreen(Screen)` (`Minecraft.setScreen` does not exist).
> 3. **Drawing text:** `GuiGraphicsExtractor.text(...)` and `centeredText(...)` (NOT `drawString` / `drawCenteredString`).
> 4. **`InputConstants.KEY_B` = `5`** (SDL scancode, NOT GLFW `66`).

---

## 1. `net.minecraft.client.gui.screens.Screen`

- **Constructors:**
  - `protected Screen(Component title)`
  - `protected Screen(Minecraft minecraft, Font font, Component title)`
- **Protected/Public Fields:**
  - `protected final Component title;`
  - `protected final Minecraft minecraft;`
  - `public int width;`
  - `public int height;`
  - `protected final Font font;`
- **Lifecycle & Widget Methods:**
  - `protected void init()` *(called on open and resize)*
  - `protected void rebuildWidgets()`
  - `protected void clearWidgets()`
  - `protected <T extends GuiEventListener & Renderable & NarratableEntry> T addRenderableWidget(T widget)`
  - `protected <T extends Renderable> T addRenderableOnly(T widget)`
  - `protected <T extends GuiEventListener & NarratableEntry> T addWidget(T widget)`
  - `protected void removeWidget(GuiEventListener widget)`
  - `public void onClose()`
  - `public boolean shouldCloseOnEsc()`
  - `public boolean isPauseScreen()`
  - `public void tick()`
  - `public void removed()`
- **Rendering Overrides (MC `26.3`):**
  - `public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta)`
    *(Verified via `javap -c`: `super.extractRenderState(...)` iterates `renderables` and draws all added widgets. `extractRenderStateWithTooltipAndSubtitles` calls `extractBackground(...)` first, then `extractRenderState(...)`, then tooltips.)*
  - `public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta)`
  - `public void extractTransparentBackground(GuiGraphicsExtractor graphics)`

---

## 2. `net.minecraft.client.gui.components.Button` & `AbstractWidget`

- **`Button`:**
  - `public static Button.Builder builder(Component message, Button.OnPress onPress)`
- **`Button.Builder`:**
  - `public Button.Builder pos(int x, int y)`
  - `public Button.Builder width(int width)`
  - `public Button.Builder size(int width, int height)`
  - `public Button.Builder bounds(int x, int y, int width, int height)`
  - `public Button.Builder tooltip(Tooltip tooltip)`
  - `public Button build()`
- **`Button.OnPress`** (functional interface):
  - `public abstract void onPress(Button button)`
- **`AbstractWidget` (superclass of `Button`, `CycleButton`, `EditBox`):**
  - `public boolean active;` *(also `isActive()`)*
  - `public boolean visible;`
  - `public void setMessage(Component message)`
  - `public void setTooltip(Tooltip tooltip)`
  - `public int getX()`, `getY()`, `getWidth()`, `getHeight()`

---

## 3. `net.minecraft.client.gui.components.CycleButton<T>`

- **Builders:**
  - `public static <T> CycleButton.Builder<T> builder(Function<T, Component> valueStringifier, Supplier<T> defaultValue)`
  - `public static <T> CycleButton.Builder<T> builder(Function<T, Component> valueStringifier, T defaultValue)`
  - `public static CycleButton.Builder<Boolean> booleanBuilder(Component trueText, Component falseText, boolean initialValue)`
  - `public static CycleButton.Builder<Boolean> onOffBuilder(boolean initialValue)`
- **`CycleButton.Builder<T>`:**
  - `public CycleButton.Builder<T> withValues(Collection<T> values)` / `withValues(T... values)`
  - `public CycleButton.Builder<T> withTooltip(OptionInstance.TooltipSupplier<T> tooltip)`
  - `public CycleButton.Builder<T> displayOnlyValue()`
  - `public CycleButton<T> create(int x, int y, int width, int height, Component name, CycleButton.OnValueChange<T> onValueChange)`
  - `public CycleButton<T> create(int x, int y, int width, int height, Component name)`
- **`CycleButton.OnValueChange<T>`** (functional interface):
  - `public abstract void onValueChange(CycleButton<T> button, T value)`

---

## 4. `net.minecraft.client.gui.components.EditBox`

- **Constructors:**
  - `public EditBox(Font font, Component message)`
  - `public EditBox(Font font, int width, int height, Component message)`
  - `public EditBox(Font font, int x, int y, int width, int height, Component message)`
- **Methods:**
  - `public void setMaxLength(int maxLength)`
  - `public void setValue(String text)`
  - `public String getValue()`
  - `public void setResponder(Consumer<String> responder)`
  - `public void setHint(Component hint)`
  - `public void setSuggestion(String suggestion)`
  - `public void setTextColor(int color)`
  - `public void setTextColorUneditable(int color)`
  - `public void setBordered(boolean bordered)`
  - `public void setEditable(boolean editable)`
  - `public void setFocused(boolean focused)`
  - `public void setVisible(boolean visible)` / `isVisible()`
  - `public void setX(int x)` / `setY(int y)`
  - `public void moveCursorToStart(boolean select)` / `moveCursorToEnd(boolean select)`

---

## 5. `net.minecraft.client.gui.components.Tooltip`

- `public static Tooltip create(Component message)`
- `public static Tooltip create(Component message, Component narration)`

---

## 6. `net.minecraft.client.gui.GuiGraphicsExtractor`, `Gui.setScreen` & `InputConstants.KEY_B`

- **`net.minecraft.client.gui.GuiGraphicsExtractor`:**
  - `public int guiWidth()` / `public int guiHeight()`
  - `public void fill(int x1, int y1, int x2, int y2, int color)`
  - `public void outline(int x, int y, int width, int height, int color)`
  - `public void text(Font font, String text, int x, int y, int color)`
  - `public void text(Font font, String text, int x, int y, int color, boolean shadow)`
  - `public void text(Font font, Component text, int x, int y, int color)`
  - `public void text(Font font, Component text, int x, int y, int color, boolean shadow)`
  - `public void centeredText(Font font, String text, int x, int y, int color)`
  - `public void centeredText(Font font, Component text, int x, int y, int color)`
- **`net.minecraft.client.gui.Gui`:**
  - `public void setScreen(Screen screen)` *(open custom screen from command/keybind via `client.gui.setScreen(SettingsScreen(parent))`)*
- **`com.mojang.blaze3d.platform.InputConstants`:**
  - `public static final int KEY_B = 5;` *(use `InputConstants.KEY_B`, never hardcoded GLFW constants)*
