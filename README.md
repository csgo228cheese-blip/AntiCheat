# AntiCheat

Server-side anticheat for Paper/Folia/Fabric — a fork of GrimAC 2.0 (GPLv3).

AntiCheat keeps the upstream prediction engine and adds the detection work of the ServerDev stack:
combat checks that catch hits through walls and entities, inventory checks, a translation-key freecam
probe and a public contract that lets other plugins report their own violations through the same
alerts, violation levels, history and punishment commands.

| Module | Responsibility |
|---|---|
| [AntiCore](https://github.com/csgo228cheese-blip/AntiCore) | Terrain cache, voxel ray tracing and visibility core shared by the visibility modules |
| [AntiFreecam](https://github.com/csgo228cheese-blip/AntiFreecam) | Terrain and block visibility for freecam users |
| [AntiESP](https://github.com/csgo228cheese-blip/AntiESP) | Entity visibility: packet-level hiding with ray-traced line of sight |
| [AntiXray](https://github.com/csgo228cheese-blip/AntiXray) | Ray-traced ore hiding: unseen ores are replaced with surrounding rock |
| [AntiBaritone](https://github.com/csgo228cheese-blip/AntiBaritone) | Baritone and pathfinding-automation detection, reports through the external-check API |
| [AntiScope](https://github.com/csgo228cheese-blip/AntiScope) | Client mod detection, device ids and persistent player statistics, reports through the external-check API |
| **AntiCheat** (this repository) | Simulation anticheat: movement, combat, packet and inventory checks |

## Features

Everything GrimAC 2.0 does — a fully simulated player, 1.8–26.3 protocol support, setback and
punishment handling, a SQLite/MySQL/PostgreSQL/MongoDB/Redis history store, PlaceholderAPI and
LuckPerms integration — plus the following ServerDev extensions:

| Extension | What it adds |
|---|---|
| **WallHit** | Flags an attack when the line of sight from the eyes reaches a block before the target |
| **EntityPierce** | Flags an attack when the line of sight reaches another entity before the target |
| **InventoryA** | Flags attacks sent while a container is open; the container is closed and the packet cancelled |
| **InventoryD** | Flags jumping or vehicle movement while a container is open |
| **ExternalCheckApi** | Public `GrimAbstractAPI` extension: register checks, report flags, reuse alerts/VL/history/punishments |
| **Freecam** | Translation-key probes that detect Freecam and Meteor Client (three Meteor keys) without touching the world |
| **AutoRespawn** | Flags `PERFORM_RESPAWN` before the vanilla death screen enables its buttons (<19 client ticks after death; `doImmediateRespawn` excluded) |

Combat rays use block **collision** shapes, not selection outlines, so grass and other non-colliding
plants are not treated as walls. A snapshot of the target hitbox is taken at attack time, so teleporting
entities do not turn into false positives on the next movement packet.

## Requirements

* Java 17 or newer to run the plugin (Paper 1.20.5+ runs on Java 21, 26.1+ on Java 25)
* Java 25 to build from source
* Paper, Folia or a compatible fork, Minecraft 1.8–26.3; the `fabric` modules target Fabric on the same
  Minecraft range
* PacketEvents 2.15.x installed as a server plugin (`packetevents-spigot-2.15.x.jar` in `plugins/`);
  it is not bundled into AntiCheat. The jar is compiled against official 2.15.1 and also works with
  newer 2.15.2 snapshots/patched builds (raw flying-flag access is looked up at runtime)
* Optional: PlaceholderAPI, LuckPerms, ViaVersion/ViaBackwards/ViaRewind, Geyser/Floodgate

## Build

```bash
./gradlew :bukkit:shadowJar
```

The plugin is written to `bukkit/build/libs/AntiCheat-bukkit-<version>.jar`. Version strings follow the
upstream `2.3.75-<branch>-<commit>` scheme, so existing version checks keep working.

```bash
./gradlew :common:test :bukkit:test
```

`BlobRetentionMigrationTest` fails on Windows (upstream baseline: it compares rewritten config text
joined with `\n`, while Windows keeps `\r\n`; unrelated to this fork).

## Install

1. Put `packetevents-spigot-2.15.x.jar` and `AntiCheat-bukkit-<version>.jar` in `plugins/`.
   AntiCheat uses the installed PacketEvents plugin and does not bundle its own copy; if PacketEvents
   is missing, AntiCheat logs a readable `AntiCheat requires the PacketEvents plugin` message with the
   install/download hint and disables itself instead of loading a second copy.
2. Restart the server. Config, messages, punishments and the history database are created in
   `plugins/AntiCheat/`.
3. Give staff `grim.alerts` (and `grim.verbose` for unbuffered output). The console receives alerts
   by default (`alerts.print-to-console`).

**Upgrading from a GrimAC 2.0 install:** drop the new jar in and delete the old jar, and make sure
`packetevents-spigot-2.15.x.jar` is installed in `plugins/`. If an older AntiCheat jar was present,
remove it so only one AntiCheat jar remains. On the first start
AntiCheat moves `plugins/GrimAC` to `plugins/AntiCheat` — config, messages, punishments, `database.yml`,
`databases/`, `dbs/` and `data/history.v1.db` are kept. The move is a single directory rename; if the filesystem
cannot rename, the folder is copied through a staging directory and only then removed. Nothing is
deleted until the new folder is complete. A failed migration leaves `plugins/GrimAC` untouched and logs
one error; the plugin then continues with the legacy folder unused, so fix the filesystem problem and
restart.

## Configuration

`plugins/AntiCheat/config.yml` is generated with inline comments and a `config-version`. The keys an
administrator usually touches:

| Key | Default | Meaning |
|---|---|---|
| `check-for-updates` | `true` | One GitHub release check at startup; set `false` to disable |
| `prefix` | `&bAntiCheat &8»` | Prefix for chat messages (in `messages.yml`) |
| `alerts.print-to-console` | `true` | Also send alerts to the console |
| `alerts.proxy.send` / `receive` | `false` | Share alerts between proxy servers |
| `max-transaction-time` | `60` | Upper bound for transaction round trips, clamped to 1–180 |
| `Reach.threshold` | `0.0005` | Reach tolerance in blocks |
| `Reach.ignore-non-player-targets` | `false` | Run the ray-trace checks only against players |
| `Freecam.enabled` | `true` | Master switch for the freecam probe |
| `Freecam.probes` | Freecam + 3 Meteor keys | Translation keys, scores and thresholds |
| `AutoRespawn.enabled` | `true` | Master switch for the early-respawn check |
| `AutoRespawn.min-ticks` | `19` | Client ticks after the death screen before a respawn request stops being flagged (range 1-20) |
| `<Check>.setbackvl` | per check | Violations before a setback is issued |
| `<Check>.decay` | per check | Violation level removed per reward |

`punishments.yml` maps check names to commands (`[alert]`, `[log]`, `[webhook]`, `[proxy]`, `kick`,
`ban`). Groups for the fork's checks (`WallHit`, `EntityPierce`, `Inventory`, `Freecam`, `AutoRespawn`)
are appended to an existing file on first load; nothing else in the file is rewritten. `AutoRespawn`
starts alert-only (`1:0 [alert]`, `1:0 [log]`, webhook/proxy at 3).

`messages.yml` holds every player-facing string (`%prefix%` placeholder). The bundled default is
`&bAntiCheat &8»`; an existing file keeps its own prefix until you edit it.

`database.yml` selects the history backend (`sqlite` by default, `data/history.v1.db`) and
`databases/` contains one file per backend (`databases/sqlite.yml`, `databases/mysql.yml`, …).

## Commands

The command stays `/grim` (alias `/grimac`) so existing permissions and scripts keep working.

| Command | Permission | Description |
|---|---|---|
| `/grim help` | `grim.help` | Help text from `messages.yml` |
| `/grim alerts` | `grim.alerts` | Toggle alerts |
| `/grim verbose` | `grim.verbose` | Toggle unbuffered verbose output |
| `/grim brands` | `grim.brand` | Toggle client-brand messages on join |
| `/grim profile <player>` | `grim.profile` | Ping, version, client brand and check state |
| `/grim debug <player>` | `grim.alerts` | Prediction debug output |
| `/grim perf` | `grim.performance` | Timings per prediction |
| `/grim reload` | `grim.alerts` | Reload config, messages and punishments |
| `/grim spectate <player>` | `grim.alerts` | Spectate a player |
| `/grim log [0-255]` | `grim.alerts` | Upload a debug log |
| `/grim history <player> [page N]` | `grim.alerts` | Session history from the datastore |
| `/grim history <player> session <N\|latest>` | `grim.alerts` | Session details with violations |
| `/grim version` | `grim.version` | Show the build and check the latest release |

Declared permissions: `grim.alerts`, `grim.alerts.enable-on-join`, `grim.verbose`,
`grim.verbose.enable-on-join`, `grim.performance`, `grim.profile`, `grim.brand`,
`grim.brand.enable-on-join`, `grim.sendalert`, `grim.list`, `grim.nosetback`, `grim.nomodifypacket`,
`grim.disabled`, `grim.exempt`.

## Integration

`ExternalCheckApi` is implemented by `GrimExternalAPI`, so any plugin that already talks to
`GrimAPIProvider.getAPI()` can report violations:

```java
GrimAbstractAPI api = GrimAPIProvider.getAPI();
if (!(api instanceof ExternalCheckApi checks)) return;

checks.register(ExternalCheckDefinition
        .builder("antibaritone", "AntiBaritone", "Baritone/automation movement")
        .setback(10)
        .build());
checks.flag(player.getUniqueId(), "antibaritone", "score=0.87 path=walk");
```

Flags take the same path as built-in checks: alerts, verbose, violation level, history and the commands
of the matching `punishments.yml` group. The contract is described in
[`docs/EXTERNAL-API.md`](docs/EXTERNAL-API.md); [AntiBaritone](https://github.com/csgo228cheese-blip/AntiBaritone)
uses it and is detected automatically when installed.

## Performance

The prediction engine is the upstream one: per-player simulation runs on the player's netty thread and the
main thread only applies setbacks and sends packets. The fork adds one ray cast per melee attack that
is already within reach, packet-only inventory tracking, and one short probe per joining player
(`Freecam.delay-ticks`, default 20). No new per-tick task is added.

Internal benchmark on Paper 1.21.11, i5-11400H (6 cores/12 threads), 6 moving bots: 0.33 ms average CPU
per sample for this build versus 0.27 ms for stock GrimAC — 0.5% of the whole machine — with TPS 20.0
and MSPT 1.76 versus 1.67. Numbers and method are in the project worklog.

## Known limitations

* The freecam probe was validated live on 1.21.11 only; the 1.13–1.19.4 sign NBT path is covered by
  unit tests. Bedrock clients and resource packs that rename the keys answer with the fallback text.
* `InventoryD` catches jumping and vehicle movement while a container is open; walking detection
  depends on input data that the current prediction engine does not expose.
* WallHit/EntityPierce are tolerant by design (threshold + movement threshold) and still deserve a
  trial period with alerts only before punishments are enabled.
* A stock GrimAPI jar does not contain `ExternalCheckApi`; compile integrations against this build and
  keep the `instanceof` guard.
* A few storage log lines (SQLite dialect, retention notice, v2 bootstrap) still carry the upstream
  `[grim-datastore]` tag: they come from the prebuilt GrimAPI 1.7.0.0 storage artifact, not from this
  repository. The plugin's own logger tag is `[AntiCheat-datastore]`, and database/table names are
  unchanged on purpose.

## License

GPLv3 — see [`LICENSE`](LICENSE). Upstream copyright headers are kept as they are.