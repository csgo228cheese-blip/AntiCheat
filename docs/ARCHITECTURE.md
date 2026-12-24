# Architecture

AntiCheat is GrimAC 2.0 with a small set of additions. The upstream simulator, the platform layer and the
storage layer are unchanged; the fork adds checks, one public API and one startup step.

## Modules

| Module | Contents |
|---|---|
| `common` | Everything platform-independent: `GrimPlayer`, prediction engine, checks, managers, commands, configuration, history storage, external-check API |
| `bukkit` | Paper/Folia entry point (`GrimACBukkitLoaderPlugin`), scheduler adapters, PacketEvents bootstrap, BStats, PlaceholderAPI expansion, permission registration, legacy data-folder migration |
| `fabric` | Fabric entry points: `shared` (common Fabric glue), `intermediary` (1.16.1–1.21.11 mappings), `official` (26.1 and 26.4 Mojang mappings) |

The published artifact is the shaded Bukkit jar:
`bukkit/build/libs/AntiCheat-bukkit-<version>.jar`. PacketEvents and Adventure are supplied by the
installed PacketEvents server plugin, so they are not shaded or relocated; the jar excludes the
Adventure classes PacketEvents provides and relocates only AntiCheat's own dependencies (`org.incendo`,
`com.google.code.gson`, `com.zaxxer`, …). `GrimACBukkitLoaderPlugin` checks for the `packetevents`
plugin on load/enable and prints an actionable message if it is missing.

## Startup

```
JavaPlugin.onLoad (Bukkit)
  LegacyDataFolderMigration.migrateIfNeeded   plugins/GrimAC -> plugins/AntiCheat
  GrimAPI.load
    DataStoreLifecycle created (reads the data folder)
    InitManager.load
      PacketEventsInit                        PacketEvents API build + load
      GrimExternalAPI.load                    config.yml, messages.yml, punishments.yml, database.yml
      platform initables                      Bukkit tick-end event, BStats, LuckPerms

JavaPlugin.onEnable
  GrimAPI.start
    InitManager.start
      PacketManager, TickRunner, UpdateChecker, AlertManager, DiscordManager,
      DataStoreLifecycle.start (history database, migrations), commands, platform initables
```

`UpdateChecker` runs one asynchronous GitHub request for the latest release and never blocks the main
thread; a missing release (HTTP 404) is a normal state and stays quiet.

## The prediction core

For every player AntiCheat maintains a `GrimPlayer`: a compensated world, compensated entities and inventory,
a transaction/ latency history and a set of `Check` instances created by `CheckManager`.

```
PacketEvents (player netty thread)          main thread
  incoming packet
    -> PacketManager dispatchers            -> setbacks, teleports, world changes
    -> CheckManager listeners                  -> packet sending
    -> checks update compensated state
    -> checks flag / reward
  outgoing packet
    -> PacketSendEvent listeners

Check.flag  ->  violations, VL, PunishmentManager
            ->  alerts (console/chat/proxy), verbose subscribers
            ->  DataStoreLifecycle history write
```

AntiCheat's own listeners are registered at `PacketReceiveEvent.PRIORITY.LOWEST` (inventory window tracking)
and `CheckManagerListener` at `LOW`; outgoing packets go through `PacketSendListener`. Everything that
touches Bukkit state runs on the main thread through the platform scheduler; the per-player simulation
runs on that player's netty thread, exactly as upstream.

## Package map (`common`)

| Package | Responsibility |
|---|---|
| `ac.grim.grimac` | `GrimAPI` (composition root), `GrimExternalAPI` (public API + `ExternalCheckApi`) |
| `...api.external` | `ExternalCheckApi`, `ExternalCheckDefinition` — the fork's public contract |
| `...checks` | `Check` base class, `CheckManager` (registry + dispatch), `ExternalCheck` |
| `...checks.impl.*` | Checks grouped by domain: `combat`, `inventory`, `movement`, `prediction`, `misc`, … |
| `...manager` | Config, alerts, punishments, datastore, discord, spectate, `ExternalCheckManager` |
| `...manager.init.load/start/stop` | Ordered startup steps |
| `...player` | `GrimPlayer` and its compensated state |
| `...predictionengine` | Movement/velocity prediction |
| `...events.packets` | Packet listeners (`CheckManagerListener`, `PacketPlayerWindow`, …) |
| `...command` | Cloud command framework, `/grim` subcommands, history renderer |
| `...manager.datastore` | History storage lifecycle, backends and migrations |
| `...utils` | Configuration helpers, block/entity data, ray tracing, logging |

## Fork additions

| Area | Files |
|---|---|
| Combat | `checks/impl/combat/WallHit.java`, `EntityPierce.java`, ray-trace wiring in `Reach.java` and `utils/nmsutil/WorldRayTrace.java` |
| Inventory | `checks/impl/inventory/InventoryA.java`, `InventoryD.java`, `checks/type/InventoryCheck.java`, `events/packets/PacketPlayerWindow.java` |
| Freecam | `checks/impl/misc/Freecam.java` |
| External checks | `api/external/ExternalCheckApi.java`, `ExternalCheckDefinition.java`, `checks/ExternalCheck.java`, `manager/ExternalCheckManager.java` |
| Migration | `bukkit/.../migration/LegacyDataFolderMigration.java` |
| Branding | `messages/*.yml` prefix, plugin metadata in `bukkit/build.gradle.kts` |
| Visibility link | `events/packets/PacketEntityReplication.java` skips cancelled outgoing packets and tracks AntiCore/AntiESP rewritten and synthetic packets |

A check is a subclass of `Check` annotated with `@CheckData` (name, stable key, setback, description),
registered in `CheckManager`, and enabled by a matching group in `punishments.yml`. It receives flags
through `flag()` and reduces its violation level through `reward()`. The fork does not change that
contract; `ExternalCheck` reuses it with metadata from `ExternalCheckDefinition`.

## Data folder

`plugins/AntiCheat/`:

| Path | Contents |
|---|---|
| `config.yml` | Main configuration, `config-version`, inline comments |
| `messages.yml` | All player-facing strings and the `prefix` |
| `punishments.yml` | Groups of checks and the commands they run |
| `database.yml`, `databases/` | History backend selection and per-backend settings |
| `discord.yml` | Webhook settings |
| `data/history.v1.db` | SQLite history (default backend) |
| `data/storage-instance.uuid` | Instance identifier for the datastore |

Every component resolves the folder through `GrimPlugin.getDataFolder()`, so after the one-time
migration the whole tree lives under `plugins/AntiCheat/` and nothing reads `plugins/GrimAC/` again.

## Configuration lifecycle

`ConfigManagerFileImpl` loads `config.yml` with the bundled resource for the selected locale as defaults,
appends missing punishment groups (`WallHit`, `EntityPierce`, `Inventory`, `Freecam`) to an existing
`punishments.yml` without touching the rest of the file, and upgrades the config schema by
`config-flavor` (V2/V3). `/grim reload` re-reads the same files and notifies `ConfigReloadObserver`s.

## Threading rules

* Netty threads only update per-player compensated state and flag checks; they never call Bukkit.
* Setbacks, teleports, inventory closes and world reads are scheduled on the owning region/entity
  scheduler (`PlatformScheduler`), which makes the same code work on Folia.
* History writes and the update check run asynchronously; nothing blocks the main thread on I/O.
* `ExternalCheckManager.flag` is safe from any thread: it schedules the heavy path on the player's
  netty task queue with zero delay.