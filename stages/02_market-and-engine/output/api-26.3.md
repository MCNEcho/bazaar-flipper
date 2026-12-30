# Verified Minecraft 26.3 & Fabric API `0.170.0+26.3` Signatures (Stage 02)

All class names, packages, and method signatures below were verified directly with JDK 25 `javap` (`C:\Program Files\Zulu\zulu-25\bin\javap.exe`) against Loom's cached unobfuscated Minecraft `26.3` jar and Fabric API `0.170.0+26.3` / Loader `0.20.1` / FLK `1.14.4+kotlin.2.5.0` jars in the local Gradle cache, plus Gradle 9 documentation (`docs.gradle.org`).

> [!IMPORTANT]
> **Critical 26.3 API differences vs older Minecraft/Fabric tutorials:**
> 1. **`ClientCommands` (NOT `ClientCommandManager`)**: `fabric-command-api-v2:3.1.6+12f409e25d` provides `net.fabricmc.fabric.api.client.command.v2.ClientCommands`. `ClientCommandManager` does not exist in `0.170.0+26.3`.
> 2. **`Minecraft.gui.screen()` (NOT `Minecraft.screen`)**: In MC `26.3`, `net.minecraft.client.Minecraft` has `public final net.minecraft.client.gui.Gui gui;`, and the current screen lives on `Gui` via `public Screen screen()` (and `setScreen(Screen)`). `Minecraft` has no `screen` field or `getScreen()` method.
> 3. **`net.minecraft.resources.Identifier` (NOT `ResourceLocation`)**: MC `26.3` uses `net.minecraft.resources.Identifier`; `ResourceLocation` does not exist.
> 4. **Screen events in `fabric-screen-api-v1:5.2.8+12f409e25d`**: `ScreenEvents` exposes `BEFORE_INIT`, `AFTER_INIT`, `remove(Screen)`, `beforeExtract(Screen)`, `afterBackground(Screen)`, `afterForeground(Screen)`, `afterExtract(Screen)`, `beforeTick(Screen)`, and `afterTick(Screen)` (there is no `afterRender`).

---

## 1. Fabric Client Command v2 (`fabric-api:0.170.0+26.3`)

Verified from `fabric-command-api-v2-3.1.6+12f409e25d.jar` and `com.mojang:brigadier:1.3.11`:

- **`net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback`** (functional interface)
  - `public static final Event<ClientCommandRegistrationCallback> EVENT;`
  - `public abstract void register(CommandDispatcher<FabricClientCommandSource> dispatcher, CommandBuildContext buildContext);`
- **`net.fabricmc.fabric.api.client.command.v2.ClientCommands`** (`public final class`)
  - `public static LiteralArgumentBuilder<FabricClientCommandSource> literal(String name);`
  - `public static <T> RequiredArgumentBuilder<FabricClientCommandSource, T> argument(String name, ArgumentType<T> type);`
  - `public static CommandDispatcher<FabricClientCommandSource> getActiveDispatcher();`
  - `public static void refreshCommandCompletions();`
- **`net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource`** (`extends SharedSuggestionProvider`)
  - `public abstract void sendFeedback(Component message);`
  - `public abstract void sendError(Component message);`
  - `public abstract Minecraft getClient();` *(Kotlin property: `source.client`)*
  - `public abstract LocalPlayer getPlayer();` *(Kotlin property: `source.player`)*
  - `public abstract ClientLevel getLevel();`
- **Brigadier (`com.mojang.brigadier`)**
  - `com.mojang.brigadier.CommandDispatcher<S>`: `public LiteralCommandNode<S> register(LiteralArgumentBuilder<S> command);`
  - `com.mojang.brigadier.context.CommandContext<S>`: `public S getSource();`, `public <V> V getArgument(String name, Class<V> clazz);`
  - `com.mojang.brigadier.arguments.StringArgumentType`:
    - `public static StringArgumentType word()`
    - `public static StringArgumentType string()`
    - `public static StringArgumentType greedyString()`
    - `public static String getString(CommandContext<?> context, String name)`
  - `com.mojang.brigadier.Command.SINGLE_SUCCESS` (`1`) for command return value.

---

## 2. Fabric Client Tick & Screen Events (`fabric-api:0.170.0+26.3`)

Verified from `fabric-lifecycle-events-v1-4.1.13+12f409e25d.jar` and `fabric-screen-api-v1-5.2.8+12f409e25d.jar`:

- **`net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents`**
  - `public static final Event<ClientTickEvents.StartTick> START_CLIENT_TICK;`
  - `public static final Event<ClientTickEvents.EndTick> END_CLIENT_TICK;`
  - `ClientTickEvents.EndTick`: `public abstract void onEndTick(Minecraft client);`
- **`net.fabricmc.fabric.api.client.screen.v1.ScreenEvents`**
  - `public static final Event<ScreenEvents.BeforeInit> BEFORE_INIT;`
  - `public static final Event<ScreenEvents.AfterInit> AFTER_INIT;`
  - `ScreenEvents.AfterInit`: `public abstract void afterInit(Minecraft client, Screen screen, int scaledWidth, int scaledHeight);`
  - Per-screen factories: `remove(Screen)`, `beforeTick(Screen)`, `afterTick(Screen)`, `beforeExtract(Screen)`, `afterBackground(Screen)`, `afterForeground(Screen)`, `afterExtract(Screen)`

---

## 3. Minecraft `26.3` Container Screen, Slot, Item & FabricLoader APIs

Verified from `minecraft-merged-7a85c54fc6-26.3.jar` and `fabric-loader-0.20.1.jar`:

- **`net.minecraft.client.Minecraft`**
  - `public static Minecraft getInstance();`
  - `public final Gui gui;`
  - `public LocalPlayer player;`
  - `public MultiPlayerGameMode gameMode;`
  - `public ClientLevel level;`
- **`net.minecraft.client.gui.Gui`**
  - `public Screen screen();` *(read current screen via `Minecraft.getInstance().gui.screen()`)*
  - `public void setScreen(Screen screen);`
- **`net.minecraft.client.gui.screens.Screen`**
  - `public Component getTitle();`
- **`net.minecraft.client.gui.screens.inventory.AbstractContainerScreen<T extends AbstractContainerMenu>`** (`extends Screen implements MenuAccess<T>`)
  - `public T getMenu();` *(Kotlin property: `screen.menu`)*
- **`net.minecraft.world.inventory.AbstractContainerMenu`**
  - `public final NonNullList<Slot> slots;` (`NonNullList<E> extends AbstractList<E>`)
  - `public final int containerId;`
  - `public Slot getSlot(int index);`
  - `public NonNullList<ItemStack> getItems();`
- **`net.minecraft.world.inventory.Slot`**
  - `public final Container container;` *(compare `slot.container !== player.inventory` to isolate container/chest slots from player inventory slots, where `net.minecraft.world.entity.player.Inventory implements Container`)*
  - `public int index;`
  - `public ItemStack getItem();`
  - `public boolean hasItem();`
  - `public int getContainerSlot();`
- **`net.minecraft.world.entity.player.Player` / `net.minecraft.client.player.LocalPlayer`**
  - `public AbstractContainerMenu containerMenu;`
  - `public final InventoryMenu inventoryMenu;`
  - `LocalPlayer.sendSystemMessage(Component)`
- **`net.minecraft.world.item.ItemStack`** (`implements DataComponentHolder` -> `DataComponentGetter`)
  - `public boolean isEmpty();`
  - `public int getCount();`
  - `public Item getItem();`
  - `public Component getHoverName();`
  - `public Component getItemName();`
  - `public <T> T get(DataComponentType<? extends T> type);` *(inherited from `DataComponentHolder`; returns `null` when absent)*
- **`net.minecraft.core.component.DataComponents`**
  - `public static final DataComponentType<ItemLore> LORE;`
  - `public static final DataComponentType<Component> CUSTOM_NAME;`
  - `public static final DataComponentType<Component> ITEM_NAME;`
  - `public static final DataComponentType<CustomData> CUSTOM_DATA;`
- **`net.minecraft.world.item.component.ItemLore`** (`record`)
  - `public List<Component> lines();`
  - `public List<Component> styledLines();`
- **`net.minecraft.core.registries.BuiltInRegistries` & `net.minecraft.core.DefaultedRegistry<Item>`**
  - `BuiltInRegistries.ITEM` (`DefaultedRegistry<Item>`)
  - `BuiltInRegistries.ITEM.getKey(Item)` -> `net.minecraft.resources.Identifier`
- **`net.minecraft.resources.Identifier`**
  - `public String getNamespace();`
  - `public String getPath();`
  - `public String toString();` *(returns `"namespace:path"`, e.g. `"minecraft:diamond"`)*
- **`net.minecraft.network.chat.Component`**
  - `public static MutableComponent literal(String text);`
  - `public default String getString();`
- **`net.fabricmc.loader.api.FabricLoader`**
  - `public static FabricLoader getInstance();`
  - `public Path getConfigDir();`

---

## 4. JSON Library Already on Classpath

Verified from `mojang_minecraft_info.json` and `fabric-language-kotlin:1.14.4+kotlin.2.5.0` POM:

- **`com.google.code.gson:gson:2.14.0`** is bundled directly with Minecraft `26.3`:
  - `com.google.gson.Gson` (`toJson(...)`, `fromJson(...)`)
  - `com.google.gson.GsonBuilder` (`setPrettyPrinting()`, `create()`)
  - Requires **zero** new dependencies or Gradle plugins in `mod/build.gradle.kts`.
- *(Note: `org.jetbrains.kotlinx:kotlinx-serialization-json-jvm:1.13.0` is also present transitively via FLK `1.14.4+kotlin.2.5.0`, but using `@Serializable` requires applying `kotlin("plugin.serialization")` in `mod/build.gradle.kts`. Prefer `Gson` in Stage 02 to keep `build.gradle.kts` minimal.)*

---

## 5. Gradle `9.8.1` + Kotlin `2.5.0` JUnit 5 Unit Test Setup

Starting in Gradle 9.0, Gradle no longer implicitly puts the JUnit Platform launcher on the test runtime classpath when `useJUnitPlatform()` is enabled (`docs.gradle.org/current/userguide/java_testing.html`); `testRuntimeOnly("org.junit.platform:junit-platform-launcher")` is **required** or `:test` fails with *"Failed to load JUnit Platform"*.

Note: `org.junit:junit-bom:5.14.2` is already present in the local Gradle cache (`%USERPROFILE%\.gradle\caches\modules-2\files-2.1\org.junit\junit-bom\5.14.2`).

```kotlin
dependencies {
    // existing minecraft/fabric dependencies...

    testImplementation(platform("org.junit:junit-bom:5.14.2"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.test {
    useJUnitPlatform()
}
```

*(Pure Kotlin logic in `config/`, `market/`, and `engine/` tested under `src/test/kotlin/` runs directly under `./gradlew.bat test` without starting Minecraft.)*
