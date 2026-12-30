# Changelog

## Unreleased

* Merged Grim 2.0 through `6fa07eafb` (2.3.76). See the [check comparison](docs/UPSTREAM.md).
  Preserved settings, permissions and punishment selectors for 18 renamed checks.
  Default rules count VehicleTimer in Simulation only, including upgrades with the old selector lists.
* InventoryD records movement details in a single flag. Forced inventory closes no longer feed
  the packet-order and movement checks. External checks now reload their per-player settings.

* **PacketEvents is no longer bundled.** AntiCheat always uses the installed
  `packetevents` server plugin (`packetevents-spigot-2.15.x.jar`); the shaded PacketEvents copy
  (2.15.2+fd38b82-SNAPSHOT) is gone, which also removes duplicate decoders and one of the sources of
  the `[packetevents] Disconnected null due to an invalid packet!` flood. The `-PshadePE` flag and
  lite/default build split were removed, Adventure classes provided by PacketEvents are still
  excluded, and the jar is smaller (no PacketEvents under `shaded/`). If PacketEvents is missing,
  `GrimACBukkitLoaderPlugin` logs a readable message with install/download instructions and disables
  itself instead of throwing an unresolved-dependency/NoClassDefFoundError. AntiCheat now compiles
  against official PacketEvents 2.15.1; `BadPacketsW` reads/writes the raw flying flags through a
  runtime `MethodHandle` lookup, so the same jar works with 2.15.1 (where those accessors do not
  exist yet) and with newer 2.15.2 snapshots/patched builds that expose them.
* **New `AutoRespawn` check:** flags `PERFORM_RESPAWN` before the vanilla death screen enables its
  buttons (19 client ticks after death by default; `DeathScreen.tick` unlocks them at tick 20).
  Time is counted in client ticks: `CLIENT_TICK_END` on 1.21.2+ clients and movement packets on
  older ones, so latency/jitter does not shift the threshold. `doImmediateRespawn` sets
  `showsDeathScreen = false` and is excluded; the timer resets on alive/respawn. Stable check
  (`AutoRespawn.enabled`, `AutoRespawn.min-ticks` 1-20), alert-only punishment group (`[alert]`/`[log]`
  at 1, `[webhook]`/`[proxy]` at 3) appended to existing `punishments.yml` files. Unit tests cover
  boundaries, immediate respawn, resets, disabled check and older clients; live on Paper 1.21.11 with
  a mineflayer bot: respawn after 0.3 s flagged with `ticks=6`, respawn after 1.4 s not flagged.
* The Freecam probe no longer places its fake sign next to the player: it now targets a hidden spot
  `probe-distance` (default 16) blocks away horizontally at the bottom of the world (`minHeight + 2`).
  The probe remains packet-only — no real block, sign or barrier is ever written to the world.
* New `Freecam.probe-distance` setting (clamped to 8..64).
* `RotationBreak` is now a stable check instead of `experimental`, so breaking a block outside the
  crosshair (freecam / rotation cheats) is flagged with the default `experimental-checks: false`, exactly
  like `RotationPlace` already handles block placement. The ray-trace now also accepts the
  current-yaw/previous-pitch combination, and a unit test covers in-front (no flag), behind-the-back
  (flag) and the buffered cancellation of the next digging packet. Live check on Paper 1.21.11 with a
  mineflayer bot: digging behind the back produced two `RotationBreak` violations, digging the block in
  front produced none.

## 0.1.0

First release as **AntiCheat**, built on GrimAC 2.0 (base version 2.3.75). The jar keeps the upstream
`2.3.75-<branch>-<commit>` version scheme.

**Rename and migration**

* Plugin name `AntiCheat`, author `ServerDev`, data folder `plugins/AntiCheat`. Command `/grim` and all
  `grim.*` permissions are unchanged.
* On the first start the data folder of the previous install (`plugins/GrimAC`) is moved to
  `plugins/AntiCheat`: config, messages, punishments, `database.yml`, `databases/` and
  `data/history.v1.db` are preserved. The move is a single atomic rename; where that is impossible the
  tree is copied through a staging folder and the old folder is deleted only after a complete copy. A
  failed migration leaves the old folder intact and logs one error.
* Default message prefix is `&bAntiCheat &8»` in all bundled locales; existing `messages.yml` files keep
  their own prefix.
* All bundled defaults use the new brand: `config.yml` comments, `messages/*.yml`, `punishments/*.yml`,
  `discord/*.yml` embed titles, `database*` headers, and the plugin's console tags
  (`[AntiCheat-datastore]`, `[AntiCheat-config-updater]`, `[AntiCheat-history]`, thread names).
  Identifiers are unchanged: packages, `Grim*` classes, `grim.*` permissions, `/grim`, config keys,
  database and table names, proxy channel markers.
* Update check now reads `csgo228cheese-blip/AntiCheat` releases from the GitHub API with the
  `AntiCheat/<version>` user agent. No published release (HTTP 404) is treated as "development build"
  without an error; `/grim version` prints `AntiCheat Version: …`.
* README, `docs/`, `CHANGELOG.md` and a single GitHub Actions build workflow.

**Detection (on top of the GrimAC 2.0 core)**

* `WallHit` — attack through a block, using collision shapes rather than selection outlines and a target
  hitbox snapshot taken at attack time.
* `EntityPierce` — attack through another entity.
* `InventoryA` — attack while a container is open; cancels the packet and closes the container through a
  transaction.
* `InventoryD` — jump, walking input or vehicle movement while a container is open.
* `Freecam` — packet-only translation-key probe for Freecam and Meteor Client (one Freecam key and three
  Meteor keys), with scoring, noise tolerance and alert-only mode.
* `ExternalCheckApi` — public contract on `GrimAbstractAPI` for third-party checks, wired into alerts,
  violation levels, history and punishment commands (used by AntiBaritone).
* Punishment groups `WallHit`, `EntityPierce`, `Inventory`, `Freecam` are appended to an existing
  `punishments.yml` on load without touching the rest of the file.

**Tests**

* `:common:test` — 217 tests including `RebrandDefaultsTest` (prefix and fallback defaults) and the
  existing `FreecamTest`, `ExternalCheckDefinitionTest`, `ExternalCheckManagerTest`,
  `ConfigManagerFileImplTest`.
* `:bukkit:test` — `LegacyDataFolderMigrationTest` covers a plain migration, an empty legacy folder, an
  existing target folder, an absent legacy folder, idempotency across restarts, stale staging cleanup,
  copy fallback and rollback after a failed copy.

**Known issues**

* `BlobRetentionMigrationTest.upgradingKeepsExplicitOptOutAndDoesNotActivateAnOldBlobRule` fails on
  Windows; it is an upstream baseline (the test compares text joined with `\n`, Windows keeps `\r\n`)
  unrelated to this fork.
* The freecam probe was validated live on Paper 1.21.11 only; the 1.13–1.19.4 sign NBT path is covered by
  unit tests.