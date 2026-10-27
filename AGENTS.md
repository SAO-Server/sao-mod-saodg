# Repository Guidelines

## Project Structure & Module Organization

SAODG is a planned standalone Minecraft 1.20.1 Forge mod using Java 17, inspired by Hypixel SkyBlock dungeons. Integrate with existing SAO and KubeJS; exclude the archived SAO rewrite.

- `docs/`: complete design, integration contracts, acceptance plan, and upstream reference guide.
- `references/`: independent DungeonZ, DimDungeons, and GatewaysToEternity checkouts on their `1.20` branches. These are ignored reference repositories; keep them unmodified.
- `logs/`: ignored local runtime output.

The M0 Forge scaffold now exists. Use `src/main/java` for code, `src/main/resources` for assets/datapacks/structure templates, `src/test/java` for JUnit, and `src/gameTest` for isolated Forge runtime fixtures. Isolate client code and SAO/KubeJS adapters from dungeon rules. Dungeon admission remains disabled until instance safety is implemented and verified.

## Build, Test, and Development Commands

Use the root Gradle 8.8 wrapper with JDK 17 and the pinned Forge 47.4.10 / ForgeGradle 6.0.54 baseline. No formatter is configured. Upstream builds do not build SAODG.

Verified task names (see `docs/DEVELOPMENT.md` for dependencies and actual validation):

```powershell
$env:JAVA_HOME = 'D:\Java\jdk-17' # Adjust for your installation.
.\gradlew.bat build             # Compile, verify, and package.
.\gradlew.bat test              # Run unit tests.
.\gradlew.bat runGameTestServer # Run the isolated runtime suite and exit.
.\gradlew.bat runClient         # Launch a development client.
.\gradlew.bat runServer         # Launch a development server.
```

Verify generated tasks before documenting them as available.

## Coding Style & Naming Conventions

Use UTF-8, four-space Java indentation, `PascalCase` classes, `camelCase` methods, and `UPPER_SNAKE_CASE` constants. Resource IDs use lowercase `namespace:snake_case`. Keep player-facing text in Simplified Chinese localization files.

Keep gameplay authoritative on the server. Separate room-graph generation from structure placement; confine SAO internal class references to compatibility adapters. Preserve existing SAO progression and wallet ownership.

## Testing Guidelines

JUnit 5 and a separate Forge GameTest source set are configured; no coverage threshold exists. `build` runs JUnit and compiles GameTest fixtures; run `runGameTestServer` explicitly for runtime checks. Name fixtures `<Feature>Test` and `<Feature>GameTest`.

Prioritize room reachability, key ordering, concurrent-instance isolation, confirmed deaths versus downed states, reconnect/restart recovery, and duplicate reward prevention. Report unverified multiplayer behavior explicitly.

## Commit & Pull Request Guidelines

The project root has no Git history yet. Adopt Conventional Commits, such as `feat(dungeon): add room graph validation`. Keep each change focused.

PRs should explain behavior, link relevant issues, list actual validation results, and identify save/config compatibility changes. Include screenshots for HUD or menu changes.

## Reference Code & Configuration

Record upstream files, commits, modifications, and required notices when reusing MIT code. DimDungeons has conflicting license metadata; use it for design reference without copying code or assets until clarified. Do not commit reference checkouts, mod JARs, credentials, worlds, player data, or generated output.
