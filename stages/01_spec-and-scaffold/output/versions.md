# Verified Toolchain & Dependency Versions (Minecraft 26.3 Fabric Kotlin)

Verified against official upstream sources (FabricMC, Modrinth, Gradle, JetBrains Kotlin) for Minecraft `26.3` running Gradle on a **JDK 25 daemon** via Foojay auto-provisioning.

## Verified Version Table

| Component | Exact Verified Version | Maven / Gradle Coordinate or ID | Notes | Official Source(s) |
|---|---|---|---|---|
| **Minecraft** | `26.3` | `com.mojang:minecraft:26.3` | Unobfuscated release ("Wilderness Bound"); requires **Java 25** | [Fabric Develop](https://fabricmc.net/develop/), [Fabric Porting 26.3](https://docs.fabricmc.net/develop/porting/26.3) |
| **Fabric Loader** | `0.20.1` *(latest stable)*<br>`0.19.5` *(26.3 launch baseline)* | `net.fabricmc:fabric-loader:0.20.1` | `0.20.1` (released 2026-10-19) is latest stable; `0.19.5` is the minimum cited in Fabric's 26.3 docs | [Fabric Maven (`fabric-loader`)](https://maven.fabricmc.net/net/fabricmc/fabric-loader/0.20.1/), [GitHub Releases](https://github.com/FabricMC/fabric-loader/releases) |
| **Fabric Loom** | `1.19.7` *(latest stable)*<br>`1.17.21` / `1.18.4` *(earlier 26.3-era branches)* | Plugin ID: `net.fabricmc.fabric-loom` | Unobfuscated plugin ID (not `fabric-loom` or `net.fabricmc.fabric-loom-remap`); `1.20.0-alpha.19` is alpha only | [Fabric Maven (`fabric-loom`)](https://maven.fabricmc.net/net/fabricmc/fabric-loom/), [Plugin Marker](https://maven.fabricmc.net/net/fabricmc/fabric-loom/net.fabricmc.fabric-loom.gradle.plugin/) |
| **Fabric API** | `0.170.0+26.3` | `net.fabricmc.fabric-api:fabric-api:0.170.0+26.3` | Latest `+26.3` release (published 2026-12-18) | [Modrinth Versions](https://modrinth.com/mod/fabric-api/versions), [Fabric Maven](https://maven.fabricmc.net/net/fabricmc/fabric-api/fabric-api/), [GitHub Releases](https://github.com/FabricMC/fabric-api/releases) |
| **Fabric Language Kotlin** | `1.14.4+kotlin.2.5.0` | `net.fabricmc:fabric-language-kotlin:1.14.4+kotlin.2.5.0` | Supports Minecraft `26.3`; bundles Kotlin `2.5.0` | [GitHub Releases](https://github.com/FabricMC/fabric-language-kotlin/releases), [Modrinth Versions](https://modrinth.com/mod/fabric-language-kotlin/versions), [Fabric Maven](https://maven.fabricmc.net/net/fabricmc/fabric-language-kotlin/) |
| **Kotlin Gradle Plugin** | `2.5.0` | `org.jetbrains.kotlin.jvm` (`kotlin("jvm") version "2.5.0"`) | Released 2026-12-02; targets JDK 25; compiler requires JDK 17+; officially supports Gradle `8.14`–`9.8.1` (`9.9+` may emit deprecation warnings) | [Kotlin Docs](https://kotlinlang.org/) |
| **Gradle** | `9.9.4` *(latest 9.x)*<br>`9.8.1` *(latest in Kotlin 2.5.0 matrix)* | Wrapper distribution `gradle-9.9.4-bin.zip` (or `9.8.1`) | `9.9.4` released 2026-12-10; Fabric 26.3 requires `9.6.0+`. Use `9.9.4` if deprecation-free on build, or `9.8.1` if strict Kotlin 2.5.0 compatibility is desired | [Gradle Releases](https://gradle.org/releases/), [Gradle Distributions](https://services.gradle.org/distributions/) |
| **Foojay Resolver Plugin** | `1.0.0` | `org.gradle.toolchains.foojay-resolver-convention` | Latest version; settings plugin; requires Gradle `7.6+` and Java `17+` | [Gradle Plugin Portal](https://plugins.gradle.org/plugin/org.gradle.toolchains.foojay-resolver-convention) |

---

## Unobfuscated 26.3 Loom & Kotlin Gradle Configuration

### 1. `settings.gradle.kts`

Requires `maven.fabricmc.net` in `pluginManagement.repositories` so `net.fabricmc.fabric-loom` resolves, and applies the Foojay convention plugin in `plugins`:

```kotlin
pluginManagement {
    repositories {
        gradlePluginPortal()
        maven("https://maven.fabricmc.net/") {
            name = "Fabric"
        }
    }
}

plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

rootProject.name = "bazaar-flipper"
```

### 2. `build.gradle.kts` (Unobfuscated 26.3 DSL)

Key differences from pre-26.1 obfuscated Fabric projects:
- **Plugin ID:** Use `net.fabricmc.fabric-loom` (not `fabric-loom` or `net.fabricmc.fabric-loom-remap`).
- **No `mappings` block:** Do **not** declare `mappings(...)` or `loom.officialMojangMappings()`; Minecraft `26.3` ships unobfuscated with Mojang names natively.
- **Standard configurations:** Use `implementation(...)` (and `api`, `compileOnly`, `localRuntime`) instead of `modImplementation(...)` / `modApi(...)`.
- **Standard `jar` task:** Output artifact is produced directly by the standard `jar` task (`./gradlew build` -> `build/libs/`), **not** `remapJar`.

```kotlin
plugins {
    kotlin("jvm") version "2.5.0"
    id("net.fabricmc.fabric-loom") version "1.19.7"
    `maven-publish`
}

repositories {
    mavenCentral()
    maven("https://maven.fabricmc.net/") {
        name = "Fabric"
    }
}

dependencies {
    minecraft("com.mojang:minecraft:26.3")

    implementation("net.fabricmc:fabric-loader:0.20.1")
    implementation("net.fabricmc.fabric-api:fabric-api:0.170.0+26.3")
    implementation("net.fabricmc:fabric-language-kotlin:1.14.4+kotlin.2.5.0")
}

java {
    toolchain {
        languageVersion.set(JavaLanguageVersion.of(25))
    }
    withSourcesJar()
}

kotlin {
    jvmToolchain(25)
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    options.release.set(25)
}
```

*(Note: If migrating a legacy `fabric-loom` project rather than using `net.fabricmc.fabric-loom`, `fabric.loom.disableObfuscation=true` in `gradle.properties` was the migration flag, which is not needed when applying `net.fabricmc.fabric-loom` directly.)*

### 3. `fabric.mod.json` (`kotlin` Entrypoint Adapter Syntax)

Requires `"schemaVersion": 1` (schema `0` cannot parse language adapters) and `"adapter": "kotlin"` in entrypoints:

```json
{
  "schemaVersion": 1,
  "id": "bazaar_flipper",
  "version": "${version}",
  "name": "Bazaar Flipper",
  "environment": "client",
  "entrypoints": {
    "client": [
      {
        "adapter": "kotlin",
        "value": "com.bazaarflipper.BazaarFlipperClient"
      }
    ]
  },
  "depends": {
    "fabricloader": ">=0.20.1",
    "minecraft": "~26.3",
    "java": ">=25",
    "fabric-api": ">=0.170.0+26.3",
    "fabric-language-kotlin": ">=1.14.4+kotlin.2.5.0"
  }
}
```

*(Valid `value` targets for the `kotlin` adapter: a Kotlin `object` implementing `ClientModInitializer`, a class with a no-arg constructor implementing `ClientModInitializer`, a function reference like `pkg.Obj::init`, or a companion object `pkg.Cls$Companion`.)*

---

## Gradle Daemon JVM Criteria & JDK 25 Auto-Provisioning

### How Auto-Provisioning Works When Host Default Java is JDK 21

**Important Gradle Daemon behavior ([Gradle Daemon JVM docs](https://docs.gradle.org/)):**
- Because the Gradle Daemon JVM must be chosen **before** `settings.gradle.kts` and plugins are evaluated, Daemon JVM auto-provisioning **cannot** dynamically call the Foojay plugin on startup.
- Instead, the Gradle launcher reads pre-resolved platform download URLs (`toolchainUrl.<OS>.<ARCH>`) directly from `gradle/gradle-daemon-jvm.properties`.
- **Consequence:** Manually creating `gradle/gradle-daemon-jvm.properties` with *only* `toolchainVersion=25` (and no `toolchainUrl.*` keys) will **only** match a locally installed JDK 25 and will **not** auto-download JDK 25 from Foojay.
- **Bootstrap sequence from JDK 21:**
  1. Ensure `gradle/gradle-daemon-jvm.properties` does not yet block startup (or leave it absent before step 2), with `org.gradle.toolchains.foojay-resolver-convention` `1.0.0` in `settings.gradle.kts`.
  2. Run the built-in `updateDaemonJvm` task once on the host JDK 21 (Gradle 9.x runs on JDK 17+):
     ```powershell
     .\gradlew.bat updateDaemonJvm --jvm-version=25
     ```
     This queries the Foojay Disco API via the Foojay plugin and generates `gradle/gradle-daemon-jvm.properties` with `toolchainVersion=25` and `toolchainUrl.<OS>.<ARCH>` entries.
  3. Run any subsequent task (e.g., `.\gradlew.bat build`). Gradle reads `gradle/gradle-daemon-jvm.properties`, auto-downloads JDK 25 into Gradle User Home (`%USERPROFILE%\.gradle\jdks\`), and launches the Gradle Daemon on JDK 25 without altering the workstation's system default OpenJDK `21.0.10`.

### Generated `gradle/gradle-daemon-jvm.properties` Format

```properties
#This file is generated by updateDaemonJvm
toolchainUrl.LINUX.AARCH64=https\://api.foojay.io/disco/v3.0/ids/<id>/redirect
toolchainUrl.LINUX.X86_64=https\://api.foojay.io/disco/v3.0/ids/<id>/redirect
toolchainUrl.MAC_OS.AARCH64=https\://api.foojay.io/disco/v3.0/ids/<id>/redirect
toolchainUrl.MAC_OS.X86_64=https\://api.foojay.io/disco/v3.0/ids/<id>/redirect
toolchainUrl.WINDOWS.X86_64=https\://api.foojay.io/disco/v3.0/ids/<id>/redirect
toolchainVersion=25
```

*(Note: `toolchainVendor` can optionally be pinned via `--jvm-vendor=<vendor>`, e.g., `adoptium`, or omitted to allow any Foojay-resolved JDK 25 vendor. Do not hand-invent Foojay IDs; let `.\gradlew.bat updateDaemonJvm --jvm-version=25` populate the exact URLs and commit the resulting `gradle/gradle-daemon-jvm.properties`.)*

---

## Verification Notes & Potential Gotchas

- **Kotlin 2.5.0 vs Gradle 9.9.4:** Kotlin `2.5.0`'s official compatibility table lists Gradle `8.14`–`9.8.1` as fully supported, noting Gradle `9.9+` may emit deprecation warnings. Both `9.9.4` (latest 9.x) and `9.8.1` exceed Fabric's `9.6.0+` requirement for 26.3.
- **Offline sandbox note:** Direct HTTP access to `meta.fabricmc.net` / `maven.fabricmc.net` from the local shell is blocked by the sandbox; all versions above were verified via web search against official FabricMC, Modrinth, Gradle, and Kotlin documentation/repositories as of 2026-12-25.
