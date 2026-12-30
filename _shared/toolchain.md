# Toolchain - Minecraft 26.3 Fabric build rules

Stable build constraints for every stage that touches `mod/`.

## Target platform

- **Minecraft:** `26.3` (unobfuscated release using official Mojang names natively).
- **Mod loader:** Fabric Loader (exact `26.3`-confirmed version locked in Stage 01 `output/versions.md`).
- **Gradle plugin:** `net.fabricmc.fabric-loom` (unobfuscated Loom; use `implementation` instead of `modImplementation`, and `jar` instead of `remapJar`).
- **Gradle:** `9.2+` via Gradle Wrapper (`mod/gradlew.bat`) so no global Gradle install is required.
- **JDK 25 (Daemon + Compile):** **Gradle itself must run on JDK 25**, not just compile with it.
  - Configure Gradle daemon JVM criteria (`gradle/gradle-daemon-jvm.properties`) and the Foojay toolchain resolver in `settings.gradle.kts` to auto-provision JDK 25.
  - Never change the workstation's system default Java (currently OpenJDK `21.0.10`). If Foojay daemon auto-provisioning fails, stop and ask the owner before installing a JDK.

## Language choice (Locked)

- **Kotlin (`fabric-language-kotlin`), single source set (`src/main/kotlin`).**
- Use `org.jetbrains.kotlin.jvm` + `net.fabricmc:fabric-language-kotlin` with the `kotlin` entrypoint adapter in `fabric.mod.json`.
- Prefer Fabric API events/callbacks over Mixins so the mod stays a single Kotlin source set.

## Build and test policy

- Local verification stays minimal: compile cleanly (`gradlew.bat build` on JDK 25 daemon) and confirm the produced `.jar` in `mod/build/libs/` contains expected classes and `fabric.mod.json`.
- Real runtime validation happens on the clone server; logs and runtime files return into `runs/` for Stage 05 triage.
