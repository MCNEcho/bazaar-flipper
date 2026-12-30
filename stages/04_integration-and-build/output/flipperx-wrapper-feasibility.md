# FlipperX Wrapper Mod Feasibility Study (`bzassist` Companion `.jar`)

Static read-only inspection of `Example Attempts/flipperx-assist-main (1).zip` assessing technical and legal feasibility of building a separate standalone Fabric `26.3` companion wrapper mod (e.g. `flipperx-wrapper/`) that executes FlipperX Assist's live `Step` instructions without modifying `mod/` or `bzassist`.

---

## 1. License, Minecraft `26.3` Compatibility & Build Metadata

- **License (`LICENSE`, `fabric.mod.json`):** **`ARR` (All Rights Reserved)** — `Copyright (c) 2026 Miloldr`.
  - Users may download the compiled mod from `flipperx.digital` and run it in their own Minecraft client, and read the public source, **but may NOT copy, modify, build upon, or redistribute `bzassist` source or code** without written permission.
  - A separate companion `.jar` that contains **zero copied `bzassist` code** and merely calls `bzassist`'s public JVM APIs at runtime when both mods are installed in `.minecraft/mods/` avoids modifying or redistributing `bzassist`.
  - **Terms-of-Service / Anti-Automation Risk (`fabric.mod.json`):** Description explicitly states: *"For manual use only, automation is prohibited and punishable in flipperx.digital/terms."*
- **Mod Identity & Versions (`fabric.mod.json`, `gradle.properties`, `Ports.java`, `MixinPlugin.java`):**
  - Mod ID: **`bzassist`** (`version = 0.2.8`, `maven_group = com.flipperx`)
  - Declared MC range: **`>=26.1 <26.5`**, Loader: **`>=0.16.0`**, Java: **`>=25`**.
  - Built against MC `26.2` (`fabric-api: 0.158.0+26.2`) + `:v264` subproject (`26.4`). On MC **`26.3`**, `Ports.V264` (`SlotWidget.class` check in `Ports.java`) evaluates to `false`, so `bzassist` activates its `legacy` mixin set (`LegacyPort.java`), matching MC `26.3`'s `GuiGraphicsExtractor`, `AbstractContainerScreen`, and `AbstractSignEditScreen` (`line`/`signField`).

---

## 2. Public JVM API Surface for a Standalone Companion `.jar`

**Technical Feasibility Verdict: YES — 100% of required state & step APIs are `public` (no Mixins or reflection needed to read steps).**

### `com.flipperx.assist.AssistClient` (`public final class`)
- `public static AssistClient get()` — singleton client instance.
- `public static AssistState state()` — live state singleton.
- `public void start()`, `public void stop()`, `public void finish(String text, boolean fromButton)`, `public void passive(String choice)`, `public void warmUp()`
- `public boolean gotoOn()`, `public boolean misclickOn()`, `public boolean signHelperOn()`
- `public static boolean gotoClick(AbstractContainerScreen<?> menu, Slot slot, ContainerInput input)` — triggers `GotoButton` click handling.
- `public static void slotClicked(Slot slot)` — notifies `bzassist` that a slot was clicked (`STATE.targetClicked()` + `GotoButton.clicked(...)` + `Locks` tracking).

### `com.flipperx.assist.AssistState` (`public final class`)
- `public boolean running()` — `true` while FlipperX assist session is active.
- `public boolean linked()` — `true` after backend authentication succeeds.
- `public boolean showTarget()` — `current && !awaitingStep` (use this before executing a step so stale/pending steps aren't double-clicked!).
- `public Step step()` — current `AssistState.Step` (`Step.NONE` when idle).
- `public void targetClicked()` — marks current `click` step as acted upon (`awaitingStep = true`) while waiting for backend's next step.
- `public double profit()`, `public Double profitPerHour()`, `public Limit limit()`, `public String status()`

### `com.flipperx.assist.AssistState.Step` (`public record`)
- `kind(): String`
- `text(): String` *(command text without `/` for `"command"`, or text to enter for `"sign"`)*
- `slot(): int` *(container slot index for `"click"`, `-1` otherwise)*
- `click(): String` *(`"left"` or `"right"`)*
- `label(): String`, `hint(): String`
- `itemId(): String?`, `itemName(): String?`
- `signOf(): SignOf` *(`opensFrom(menuTitle)` guard matching `"sign_of"`)*
- `keepMs(): long`, `depositSlots(): Map<Integer, String>`
- `coolStart(): long`, `coolEnd(): long`, `cooling(long now): boolean` *(must wait until `!step.cooling(System.currentTimeMillis())` before clicking!)*
- `guard(): Guard` *(`block`, `button`, `swap`, `clicks`)*
- `fill(): boolean`
- Helpers: `isCommand()`, `isClick()`, `isSign()`, `isNpc()`, `isPlayers()`

---

## 3. Complete `Step` Instruction Schema & Execution Rules

Verified across `AssistState.java`, `AssistHud.java`, `AssistClient.java`, `SlotHighlight.java`, `GotoButton.java`, and `Misclick.java`:

| `step.kind()` | Meaning | Wrapper Action (`MC 26.3` APIs) |
|---|---|---|
| `"command"` | Run slash command (`step.text()`, e.g. `bz` or `bz Wheat`) | Call `player.connection.sendCommand(step.text())` (no leading `/`) |
| `"click"` | Click slot `step.slot()` in current `AbstractContainerScreen` | Wait until `!step.cooling(now)` and `state.showTarget()`. Use `button = if (step.click() == "right") 1 else 0` with `ContainerInput.PICKUP` via `MultiPlayerGameMode.handleContainerInput(...)`. **Crucial:** also call `AssistClient.slotClicked(menu.getSlot(step.slot()))` (or `state.targetClicked()`) because `handleContainerInput` bypasses `AbstractContainerScreen.slotClicked` where `SlotClickMixin` normally hooks! |
| `"sign"` | Enter `step.text()` on `AbstractSignEditScreen` and submit | Wait until `client.gui.screen() is AbstractSignEditScreen` (and `step.signOf().opensFrom(lastMenuTitle)` if present). Clear line 0 via SDL `KeyEvent` (`KEY_A`/`KEYCODE_A`/`EDIT_SHORTCUT_KEY_MODIFIER` + `KEY_BACKSPACE`/`KEYCODE_BACKSPACE`), type `step.text()` via `CharacterEvent(ch.code)`, call `sign.onClose()`. |
| `"close"` | Close current open menu | Call `player.closeContainer()`. |
| `"npc"` | Interact with Bazaar NPC in Hub (`step.label()`) | Requires player standing near Hub Bazaar NPC (cannot safely execute blindly; either prompt user or use Commands mode in FlipperX settings). |
| `"wait"` | Backend is computing next step / waiting on server | Do nothing; idle. |
| `"done"` | Nothing left to do | Do nothing (or stop wrapper loop). |
| `"unreachable"` / `"gated"` | Missing prerequisite (e.g., no Cookie / wrong island) | Stop/pause wrapper and notify player in chat (`step.label()`). |

- **Bonus `GotoButton` hook:** When `GotoButton.shown(screen, AssistClient.get().gotoOn())` returns non-null `Shown(slot, name, icon)` after cancelling an order, clicking that virtual slot (or `AssistClient.gotoClick(menu, shown.slot(), ContainerInput.PICKUP)`) triggers FlipperX's `/bz <item>` shortcut.
- **`Misclick` interaction:** `Misclick.press(...)` hooks `ContainerScreenMouseMixin` (screen mouse clicks), NOT `MultiPlayerGameMode.handleContainerInput(...)`, so programmatic `handleContainerInput` calls are not blocked by `Misclick`, while still needing `AssistClient.slotClicked(slot)` so `AssistState` advances `awaitingStep`.

---

## 4. Auth, Backend & Anti-Automation Telemetry Checks

1. **Account Auth (`AssistClient.java:L1602-1650`):** `AssistSocket` connects to `flipperx.digital` and requires the player to run `/flipperx login` and link their Minecraft account on `flipperx.digital` (storing per-UUID token in `config/bzassist.json`).
2. **Backend Anti-Automation Telemetry (`AssistClient.java:L1608-1639`, `Lag.java`, `Tpm.java`):**
   - `AssistClient` tracks packet/answer timing (`Lag.java`) and responds to server `tpm_challenge` integrity checks (`Tpm.java`).
   - `auth_err` can return `"banned"` (`AssistClient.java:L1648`), locking out the FlipperX account.
   - Because FlipperX's ToS explicitly bans automation (`fabric.mod.json`), even a clean external wrapper executing steps with human-like pacing (`300–500 ms` + jitter) risks **FlipperX backend account suspension** if FlipperX's server-side timing/TPM checks flag sub-human reaction consistency.

---

## 5. Recommended Separate Project Layout (If Owner Proceeds)

Keep `mod/` and `Example Attempts/` **100% untouched** by placing any wrapper in a sibling Gradle project at workspace root:

```text
C:\Development\Bazaar Flipper\
├── mod\                  # Existing standalone Bazaar Flipper mod (untouched)
├── Example Attempts\     # Read-only reference archives (untouched)
└── flipperx-wrapper\     # New separate Fabric 26.3 companion mod
    ├── build.gradle.kts  # compileOnly(files("libs/bzassist-0.2.8.jar"))
    ├── fabric.mod.json   # id: "flipperx_wrapper", depends: { "bzassist": ">=0.2.8" }
    └── src\main\kotlin\com\flipperxwrapper\
        ├── FlipperXWrapperClient.kt   # /fxwrap start|stop + K emergency stop keybind
        └── StepExecutor.kt            # Paced tick driver reading AssistClient.state()
```

- **Build linkage:** Drop the user's downloaded `bzassist-0.2.8.jar` into `flipperx-wrapper/libs/` as `compileOnly` (never bundled inside the output jar, zero `bzassist` source copied).
