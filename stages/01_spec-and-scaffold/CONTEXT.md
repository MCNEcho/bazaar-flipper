# 01_spec-and-scaffold - lock spec and compiling Fabric skeleton

One job: lock the mod specification, exact Minecraft 26.3 Fabric dependency versions, and a compiling Gradle skeleton in `mod/`.

## Inputs
- Reference (every run): `../../_shared/toolchain.md`
- Reference (every run): `../../_shared/architecture.md`

Do NOT load: `Example Attempts/` zips, `runs/`, or downstream stages' contracts.

## Process
1. Confirm any open spec questions with the owner (language choice Java 25 vs. Kotlin, mod ID/name, clone-server Bazaar data source: HTTP API URL vs. in-game menu data, and whether JDK 25 is installed or auto-provisioned).
2. Resolve exact current versions for Minecraft `26.3`, `net.fabricmc.fabric-loom`, `fabric-loader`, `fabric-api` (`+26.3`), and Gradle Wrapper (`9.2+`).
3. Write the locked spec and version table to `output/spec.md`.
4. Scaffold the runnable Fabric 26.3 project skeleton in `../../mod/` (`gradle.properties`, `settings.gradle`, `build.gradle`, Gradle Wrapper, `fabric.mod.json`, client entrypoint, and `config/` stub).
5. Run a minimal compile check from `mod/` (`gradlew.bat build`) to confirm a valid `.jar` is produced.

## Outputs
- `spec.md` -> `output/` (locked mod ID, language, dependency versions, clone-server assumptions, and scope per stage)
- Compiling Fabric `26.3` mod skeleton -> `../../mod/`

## Check
The owner reviews `output/spec.md` (language choice, 26.3 versions, clone-server data source) and confirms the skeleton compiles cleanly before Stage 02 starts. Edit `output/spec.md` in place; Stage 02 reads whatever is here.
