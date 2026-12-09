# Repository Guidelines

## Project Structure & Module Organization

SAODG is a standalone Minecraft 1.20.1 NeoForge mod using Java 17 on this migration branch, inspired by Hypixel SkyBlock dungeons. Integrate with existing SAO and KubeJS; exclude the archived SAO rewrite. NeoForge 1.20.1 retains `net.minecraftforge.*`, `META-INF/mods.toml`, and the `forge` runtime mod ID; do not apply modern NeoForge package or metadata renames.

- `docs/`: complete design, integration contracts, acceptance plan, and upstream reference guide.
- `references/`: independent DungeonZ, DimDungeons, and GatewaysToEternity checkouts on their `1.20` branches. These are ignored reference repositories; keep them unmodified.
- `logs/`: ignored local runtime output.
- `tools/`: categorized repository tools (`structures`, `compat`, `verification`, `release`, `ci`, `audio`, `layout`, `legacy`, `launch`, and the existing `structura-render` orchestration). The former `tool/` directory is retired. Run shared tests with `python -m unittest discover -s tools -t . -p 'test_*.py' -v`; see `tools/README.md` and `docs/development/CI_CD.md`.

The project includes dungeon generation, encounters, rewards, persistence, and compatibility adapters. Use `src/main/java` for code, `src/main/resources` for assets/datapacks/structure templates, `src/test/java` for JUnit, and `src/gameTest` for isolated Forge runtime fixtures. Isolate client code and SAO/KubeJS adapters from dungeon rules. Preserve admission, asset, and instance-isolation checks; development runs do not establish production acceptance.

## Build, Test, and Development Commands

Use `mise run check` for the CI-equivalent build and JUnit suite, and `mise run game-test` for local NeoForge GameTest. Tasks use the repository's Gradle 8.8 wrapper with JDK 17 and the pinned NeoForge 47.1.106 / ForgeGradle 6.0.54 baseline. Historical Forge 47.4.10 results do not establish NeoForge compatibility; see `docs/validation/releases/NEOFORGE_MIGRATION_2026-10-31.md`. No formatter is configured. Upstream builds do not build SAODG.

Verified task names (see `docs/development/DEVELOPMENT.md` for dependencies and actual validation):

```powershell
mise install
mise run check                       # Compile, verify, and package.
mise run test                        # Run unit tests.
mise run game-test                   # Run the isolated runtime suite and exit.
mise exec -- .\gradlew.bat runClient  # Launch a development client on Windows.
mise exec -- .\gradlew.bat runServer  # Launch a development server on Windows.
```

Verify generated tasks before documenting them as available.

## Coding Style & Naming Conventions

Use UTF-8, four-space Java indentation, `PascalCase` classes, `camelCase` methods, and `UPPER_SNAKE_CASE` constants. Resource IDs use lowercase `namespace:snake_case`. Keep player-facing text in Simplified Chinese localization files.

Keep gameplay authoritative on the server. Separate room-graph generation from structure placement; confine SAO internal class references to compatibility adapters. Preserve existing SAO progression and wallet ownership.

## Testing Guidelines

JUnit 5 and a separate Forge GameTest source set are configured; no coverage threshold exists. `build` runs JUnit and compiles GameTest fixtures; run `runGameTestServer` explicitly for runtime checks. Name fixtures `<Feature>Test` and `<Feature>GameTest`.

Prioritize room reachability, key ordering, concurrent-instance isolation, confirmed deaths versus downed states, reconnect/restart recovery, and duplicate reward prevention. Report unverified multiplayer behavior explicitly.

Validation is version-specific. The 0.41.63-dev build used `build -x test` plus separately recorded focused JUnit/GameTest runs; existing wallet-isolation test failures are documented. Do not report the default full suite as green or reuse older test counts as current results. See `docs/validation/authoring/BOSS_SHRINE_RUNE_0.41.63_2026-10-30.md`.

The 0.5beta snapshot passed an unfiltered build (176 JUnit cases: 174 passed, two optional native-binary cases skipped), 72 default core GameTests, 18 feature GameTests, and 34 Python tool tests. These are this snapshot's results, not evidence of production or real-client acceptance; see `docs/validation/releases/RELEASE_0.5beta_2026-10-31.md`.

0.41.64-dev retires only the 15 simple `ruins/combat_*` prototypes. Keep refined/latest/selected rooms and functional rooms. Historical generators export to `build/legacy_room_fixtures`, not production resources. Latest scoped validation is in `docs/validation/authoring/SIMPLE_COMBAT_RETIREMENT_0.41.64_2026-10-30.md`; never run a whole-project `clean` against authoring assets under `build/` without accounting for them.

Cleanup removes only proven obsolete fixtures, exact duplicate copies with a retained original, and old logs. Preserve unique unselected authoring models as well as selected/refined models. As of 0.5beta, production content audit must retain the 80 active rooms (including the math challenge) and the five inactive functional definitions; `python tools/verification/content_audit.py --check` checks all 340 referenced production templates. CI uses the full unfiltered Gradle build; local scoped runs and optional-component skips must still be reported accurately.

## Commit & Pull Request Guidelines

Use `dev` as the base for task branches when it exists. Create `dev` from `main` when needed. Integrate verified task branches into `dev` with approval. When the user authorizes release, squash `dev` into `main` and merge the resulting `main` back into `dev` to preserve the shared history.

Use Conventional Commits, such as `feat(dungeon): add room graph validation`. Keep each change focused. Tag verified version snapshots with an annotated `v<mod_version>` tag, preserving development suffixes. Check the remote and existing tags before pushing; do not rewrite published history or tags without explicit authorization.

PRs should explain behavior, link relevant issues, list actual validation results, and identify save/config compatibility changes. Include screenshots for HUD or menu changes.

## Reference Code & Configuration

Record upstream files, commits, modifications, and required notices when reusing MIT code. DimDungeons has conflicting license metadata; use it for design reference without copying code or assets until clarified. Do not commit reference checkouts, mod JARs, credentials, worlds, player data, or generated output.
