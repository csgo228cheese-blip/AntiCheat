# Upstream sync

AntiCheat tracks [GrimAnticheat/Grim](https://github.com/GrimAnticheat/Grim) branch `2.0`. The fork
keeps upstream code untouched where possible; everything we add lives in separate files or in a few
clearly marked lines.

## Add the remote (once)

```bash
git remote add upstream https://github.com/GrimAnticheat/Grim.git
git fetch upstream 2.0
```

## Sync

```bash
git checkout <anti-cheat branch>
git fetch upstream 2.0
git merge upstream/2.0          # or: git rebase upstream/2.0
```

A merge is preferred: our history keeps the upstream commits and the fork delta stays reviewable with
`git diff upstream/2.0..HEAD`. Resolve conflicts in favour of upstream's logic and re-apply the small
branding/API hunks listed below.

## What must not be overwritten

**Branding**

| Where | Value |
|---|---|
| `settings.gradle.kts` | `rootProject.name = "AntiCheat"` |
| `bukkit/build.gradle.kts` `bukkit { … }` | `name = "AntiCheat"`, `authors = listOf("ServerDev")`, `website`, `description`; `main`, `apiVersion`, `foliaSupported` and `grim.*` permissions unchanged |
| `common/src/main/resources/messages/*.yml` | `prefix: "&bAntiCheat &8\u00BB"` and the `AntiCheat:` label in `grim-history-detail-meta1` |
| `MessageUtil`, `BaseConfigManager` | `&bAntiCheat &8»` fallback prefix |
| `GrimVersion` | GitHub releases API of `csgo228cheese-blip/AntiCheat`, `AntiCheat/<version>` user agent, AntiCheat messages, 404 = no release yet |
| `SuperDebug`, `GrimLog`, `HistoryComponentRenderer` | `AntiCheat Version:`, `AntiCheat/` user agent, default `AntiCheat:` label |

**Migration**

| Where | Value |
|---|---|
| `bukkit/.../migration/LegacyDataFolderMigration.java` | folder move logic |
| `GrimACBukkitLoaderPlugin.onLoad` | `LegacyDataFolderMigration.migrateIfNeeded(getDataFolder(), getLogger())` before `GrimAPI.INSTANCE.load(...)` |
| `bukkit/build.gradle.kts` | JUnit test dependencies and `tasks.test { useJUnitPlatform() }` |

**Fork extensions**

| Where | Value |
|---|---|
| `checks/impl/combat/WallHit.java`, `EntityPierce.java` | new checks |
| `checks/impl/combat/Reach.java`, `utils/nmsutil/WorldRayTrace.java` | ray-trace result types and the collision-shape / target-box fixes |
| `checks/impl/inventory/InventoryA.java`, `InventoryD.java`, `checks/type/InventoryCheck.java`, `events/packets/PacketPlayerWindow.java` | inventory checks and open-window tracking |
| `checks/impl/misc/Freecam.java`, `config/en.yml` `Freecam:` section | freecam probe |
| `api/external/ExternalCheckApi.java`, `ExternalCheckDefinition.java`, `checks/ExternalCheck.java`, `manager/ExternalCheckManager.java` | external check API |
| `GrimAPI`, `GrimExternalAPI`, `Check`, `CheckManager` | wiring for the files above |
| `manager/config/ConfigManagerFileImpl.java` | `PUNISHMENT_GROUPS` entries for `WallHit`, `EntityPierce`, `Inventory`, `Freecam` |
| `common/src/main/resources/punishments/*.yml` | groups for the checks above |

**Tests, docs, CI**

`RebrandDefaultsTest`, `LegacyDataFolderMigrationTest`, `FreecamTest`, `ExternalCheckDefinitionTest`,
`ExternalCheckManagerTest`, `ConfigManagerFileImplTest`; `README.md`, `docs/`, `CHANGELOG.md`; only
`.github/workflows/build.yml` (all GrimAC publishing workflows were removed).

## Conflict hot spots

`CheckManager`, `ConfigManagerFileImpl`, `GrimExternalAPI`, `bukkit/build.gradle.kts` and the
`punishments/*.yml` files change most often upstream. When merging:

1. Take upstream's version of the file.
2. Re-apply the rows from the tables above (`git diff upstream/2.0..HEAD -- <file>` shows what we had).
3. Run `./gradlew :common:test :bukkit:test :bukkit:shadowJar` — the known Windows baseline failure is
   `BlobRetentionMigrationTest.upgradingKeepsExplicitOptOutAndDoesNotActivateAnOldBlobRule`.
4. Check the built `plugin.yml`: `name: AntiCheat`, `main` unchanged, permissions `grim.*` intact.
5. Start Paper once with a copy of a `plugins/GrimAC` folder and confirm it is moved to
   `plugins/AntiCheat`.

## Version string

`baseVersion` in the root `build.gradle.kts` follows upstream (`2.3.75`). The jar is
`AntiCheat-bukkit-<baseVersion>-<branch>-<commit>.jar`, so version parsers that expect the upstream
scheme keep working. When upstream bumps `baseVersion`, take the bump; do not renumber the fork
independently.