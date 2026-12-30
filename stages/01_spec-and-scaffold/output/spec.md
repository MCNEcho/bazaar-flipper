# Stage 01 Spec - Bazaar Flipper (Minecraft 26.3 Fabric)

Locked specification for the deployable Minecraft `26.3` Fabric mod built in `mod/`.
Official version proofs live in [versions.md](versions.md).

## 1. Mod Identity & Packaging

| Field | Value |
|---|---|
| Mod ID | `bazaar_flipper` |
| Mod Name | `Bazaar Flipper` |
| Initial Version | `0.1.0-alpha.1` |
| Maven Group | `com.bazaarflipper` |
| Root Package | `com.bazaarflipper` |
| Environment | `client` (Fabric client-side mod) |
| Client Entrypoint | `com.bazaarflipper.BazaarFlipperClient` (`adapter: "kotlin"`) |

## 2. Locked Toolchain & Dependency Versions

| Component | Locked Version | Coordinate / Plugin ID |
|---|---|---|
| Minecraft | `26.3` (unobfuscated) | `com.mojang:minecraft:26.3` |
| Fabric Loader | `0.20.1` | `net.fabricmc:fabric-loader:0.20.1` |
| Fabric Loom | `1.19.7` | `net.fabricmc.fabric-loom` (unobfuscated, `implementation`, `jar`) |
| Fabric API | `0.170.0+26.3` | `net.fabricmc.fabric-api:fabric-api:0.170.0+26.3` |
| Fabric Language Kotlin | `1.14.4+kotlin.2.5.0` | `net.fabricmc:fabric-language-kotlin:1.14.4+kotlin.2.5.0` |
| Kotlin JVM Plugin | `2.5.0` | `org.jetbrains.kotlin.jvm` |
| Gradle Wrapper | `9.8.1` | `gradle-9.8.1-bin.zip` (in Kotlin `2.5.0` official matrix & `>= 9.6.0` for Fabric `26.3`) |
| Foojay Resolver | `1.0.0` | `org.gradle.toolchains.foojay-resolver-convention` |
| JDK (Daemon + Compile) | **JDK 25** | `gradle/gradle-daemon-jvm.properties` via `updateDaemonJvm --jvm-version=25` + Foojay |

*(System default Java on this machine remains untouched at OpenJDK `21.0.10`.)*

## 3. Locked Decisions

1. **Language:** Kotlin (`fabric-language-kotlin`), single source set (`src/main/kotlin`). Prefer Fabric API events/callbacks over Mixins so everything stays in one Kotlin source set.
2. **Market Data (`MarketSource`):** Define `com.bazaarflipper.market.MarketSource` interface in `market/`. Build the **in-game Bazaar GUI parser** implementation first (Stage 02/03). Because the clone server exposes the exact same APIs as Hypixel, an HTTP Bazaar API `MarketSource` implementation plugs into the same interface.
3. **JDK 25 Daemon:** Gradle itself runs on JDK 25 via Gradle daemon JVM criteria (`gradle/gradle-daemon-jvm.properties`) provisioned by Foojay, not just compile-time toolchain targeting.
4. **Read & Action Scope:** The mod reads Bazaar data, scores and displays top flips, and automatically clicks Bazaar GUI slots, places/manages orders, and sends server commands (e.g. `/bz`) on the Skyblock clone test server.

## 4. Module Boundaries (`mod/src/main/kotlin/com/bazaarflipper/`)

- `BazaarFlipperClient.kt` — `ClientModInitializer` object; wires lifecycle, commands, and subsystems.
- `config/ModConfig.kt` — JSON-persisted user settings (min margin, min volume, tax %, max order budget, action delay ms, HUD toggle, debug logging).
- `market/MarketSource.kt` — `MarketSource` interface + immutable `BazaarQuote` / `MarketSnapshot` models; Stage 02/03 adds `GuiBazaarMarketSource` first and `HypixelApiMarketSource` alongside it.
- `engine/` *(Stage 02)* — pure flip scoring (spread, post-tax net profit, ROI %, volume weighting, manipulation filters, ranked top-N list).
- `client/` *(Stage 03)* — client commands, keybinds, Bazaar screen/inventory parser, and automated click/order/command state machine.
- `ui/` *(Stage 03)* — lightweight HUD overlay reading immutable ranked snapshots and action status.
- `telemetry/` *(Stage 03)* — structured debug logger outputting timestamped events for `runs/` triage.

## 5. Stage 01 Skeleton Scope

- Gradle `9.8.1` wrapper + `settings.gradle.kts` (Foojay `1.0.0`, Fabric Maven) + `gradle/gradle-daemon-jvm.properties` (JDK 25 daemon criteria).
- `build.gradle.kts` (`net.fabricmc.fabric-loom` `1.19.7`, Kotlin `2.5.0`, JDK 25 toolchain, single `src/main/kotlin` source set).
- `src/main/resources/fabric.mod.json` with `kotlin` entrypoint adapter.
- Compiling Kotlin stubs: `BazaarFlipperClient.kt`, `config/ModConfig.kt`, `market/MarketSource.kt`.
- Verified `gradlew.bat build` passing on JDK 25 daemon and producing `mod/build/libs/bazaar-flipper-0.1.0-alpha.1.jar`.
