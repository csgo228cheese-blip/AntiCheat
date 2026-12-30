# Extensions

Every check and API added on top of the GrimAC 2.0 core. Each check keeps the standard configuration keys
(`<Check>.setbackvl`, `<Check>.decay`, `<Check>.displayname`, `<Check>.description`), rewards and
permission exemptions (`grim.exempt.<name>`, `grim.nosetback.<name>`, `grim.nomodifypacket.<name>`).

| Check | Stable key | Setback | Punishment group |
|---|---|---:|---|
| `WallHit` | `grim.combat.wall_hit` | 20 | `WallHit` |
| `EntityPierce` | `grim.combat.entity_pierce` | 30 | `EntityPierce` |
| `InventoryA` | `grim.inventory.attack_open` | 3 | `Inventory` |
| `InventoryD` | `grim.inventory.move_open` | 1 (decay 0.25) | `Inventory` |
| `Freecam` | `grim.client.freecam` | 0 | `Freecam` |
| `AutoRespawn` | `grim.badpackets.auto_respawn` | 0 | `AutoRespawn` |

---

## WallHit — attack through a block

**What it does.** When `Reach` already finds the target within reach, the same ray cast is reused: the ray
is traced from every possible look direction and eye height. If it meets a block before it meets the
target, `WallHit` is flagged with `Hit block=<type>` (plus `type=<entity>` for non-player targets).

**What it stops.** "Through-wall" reach cheats and ghost hits: attacks that land on a player or mob
behind a full block, through a wall corner, or through a closed trapdoor.

**How it stays honest.**

* Block shapes come from **movement collision** boxes (`CollisionData.getMovementCollisionBox`), not
  selection outlines. `short_grass`, `tall_grass` and other non-colliding plants are not walls.
* The target hitbox is snapshotted at attack time, so a teleport caused by damage cannot shrink or move
  the box before the next packet is evaluated.
* A block whose position changed this tick is skipped (`blocksChangedThisTick`), which covers opening
  doors, pistons and player-placed blocks in the same tick.
* Checks are skipped when a hard entity (shulker, piston-like mover) is within 4 blocks, and for
  boats, chest boats and shulkers as targets; only living entities and end crystals are considered.
* `Reach.ignore-non-player-targets: true` limits the ray check to players.

**False-positive risk.** Medium. Remaining sources: world desync between client and server (a block the
client does not see), moving contraptions outside the 4-block hard-entity radius, and packet order where
the attack arrives before the block change. Run alerts only for a few days and review verbose lines
(`Hit block=... type=...`) before adding a kick.

**Punishment group.** `WallHit`: alert/webhook/proxy/log at 10:5 (from `punishments/en.yml`).

---

## EntityPierce — attack through another entity

**What it does.** From the same ray cast: if the first obstruction is an entity other than the target,
`EntityPierce` is flagged with `Hit entity=<type>` (plus `type=<target>` when the target is not a player).

**What it stops.** Multi-target and "pierce" cheats that hit a player standing behind another player, a
mob or a farm animal in one swing.

**How it stays honest.** Other entities are shrunk by the reach threshold plus movement threshold and
the target is enlarged by the same amounts, so latency and interpolation between ticks do not count as a
pierced target. Boats, chest boats and shulkers are excluded; paintings cannot be hit.

**False-positive risk.** Medium/high. Interpolated hitboxes of moving entities, large mobs whose hitbox
is not fully modelled and lag spikes can produce a piercing ray. Bot benchmarks on a flat world produced
`EntityPierce` flags on bots that attacked through other bots; those are real geometry, but the margin is
the smallest of all combat checks. Keep `EntityPierce` on alert-only first.

**Punishment group.** `EntityPierce`: alert/webhook/proxy/log at 15:10.

---

## InventoryA — attack while a container is open

**What it does.** Flags an attack packet (`INTERACT_ENTITY` with `ATTACK`, and the dedicated `ATTACK`
packet of 26.1+) while the server-side state says a container is open. When `shouldModifyPackets()` is
true the attack packet is cancelled and, unless the player has `grim.nosetback`, the open container is
closed on both sides through a `CloseWindow` packet, an emulated server-side close and a transaction; clicks
received until that transaction is acknowledged are cancelled so the client cannot duplicate items from a
desynced window.

**What it stops.** Macros and cheats that attack (kill aura, auto-clicker kill mode) with an inventory or
chest open, which a vanilla client cannot do.

**State tracking.** `PacketPlayerWindow` (priority `LOWEST`, before the check dispatcher) follows
`OPEN_WINDOW`, `OPEN_HORSE_WINDOW`, `CLOSE_WINDOW`, `RESPAWN`, `CLIENT_STATUS(OPEN_INVENTORY_ACHIEVEMENT)`
on 1.7/1.8 and `CLICK_WINDOW` on 1.8 clients connected through Via. `UPDATE_HEALTH` with health ≤ 0
clears the flag. `InventoryD` shares the same state.

**False-positive risk.** Low for vanilla clients; medium when `hasInventoryOpen` desyncs (plugins that
send raw window packets, ViaVersion, 1.8 servers). The close transaction prevents item duplication, and
`grim.nomodifypacket` disables both the cancellation and the forced close.

**Punishment group.** `Inventory` covers `InventoryA` and `InventoryD`: alert/log at 10:10, webhook/proxy
at 20:20.

---

## InventoryD — jump or move in a vehicle while a container is open

**What it does.** At prediction completion, while a container is open:

* flags `jumping` when the player jumps (`predictedVelocity.isJump()`);
* flags `moving` when the predicted velocity contains a `MoveVectorData` with non-zero forward or strafe
  input;
* in a vehicle, flags `inVehicle` for non-zero vehicle forward/strafe input and for queued horse jumps
  (the first jump after opening is skipped via `horseJumpVerbose`).

A single `flag(...)` records the movement details and sends the alert. The container closes as for
`InventoryA`. The emulated close updates inventory state without triggering packet-order or movement checks. Teleports, blocked offsets, item use slowdown and block placement in
the last 50 ms are ignored.

**What it stops.** Movement keys held down while a chest or inventory is open — auto-walk, auto-jump and
horse-jump macros.

**False-positive risk.** Medium for the vehicle and jump parts (client input timing, boats, horses);
the walking part is narrow because input data is only present when the prediction engine produced a
`MoveVectorData`. Disable the whole check by removing the `Inventory` group if a server has unusual
mount plugins.

---

## Freecam — translation-key probe

A packet-only probe that briefly shows a fake sign containing a translation key and scores the client's
answer. It never changes the real world. Full algorithm, configuration and limitations:
[`FREECAM.md`](FREECAM.md).

| Probe | Key | Score / threshold | Group |
|---|---|---:|---|
| Freecam | `key.freecam.toggle` | 100 / 100 | `Freecam` |
| Meteor GUI | `key.meteor-client.open-gui` | 20 / 60 | `Meteor` |
| Meteor Commands | `key.meteor-client.open-commands` | 20 / 60 | `Meteor` |
| Meteor Category | `key.category.meteor-client.meteor-client` | 20 / 60 | `Meteor` |

**False-positive risk.** Low when only non-fallback answers are accepted: a vanilla client answers with
the fallback text `fullb`, which scores nothing. A mod that defines the key is the only way to obtain a
resolved answer. Server resource packs and Bedrock clients only reduce detections. Freecam flags once per
group with the localized text as evidence; `auto-punish: false` turns the threshold into an alert only.

**Punishment groups.** All four probes flag the single `Freecam` check; the `Meteor` name is only the
internal scoring group. `Freecam`: alert/log at 1:0, webhook/proxy at 3:3 (`punishments/en.yml`).

---

## RotationBreak — breaking a block while looking away (anti-freecam)

Grim and AntiCheat both enable this check by default as of 2.3.76. A single implementation handles
the extra current-yaw and previous-tick-pitch combination used by the fork.

**What it does.** On every digging packet (`START_DIGGING` / `FINISHED_DIGGING`) the check ray-traces from
all possible eye heights and all plausible look vectors (current and previous yaw/pitch, including the
cross combinations). The first miss is flagged on the post-flying evaluation, which uses the rotation of
the flying packet that follows the digging packet; after a confirmed miss the next digging packet is
cancelled (`shouldModifyPackets`), so repeated attempts do not break the block at all.

**What it stops.** Freecam and "rotation" cheats that break blocks outside the crosshair — the same
advantage `RotationPlace` removes for block placement.

**Parity with RotationPlace.** Same buffer and post-flying decision order, same eye-height handling, same
`pre-flying` / `post-flying` verbose tags; the digging action is added to the verbose payload as
`action={digging}`.

**False-positive risk.** Low on a vanilla client: the block being mined is under the crosshair at the
moment the digging packet is sent, and both the current and the previous rotation are accepted. Clients
with very aggressive mouse smoothing or a rotation-changing macro are the remaining edge, so keep the
`Misc` group (which contains `Break`) on alert/log first. Removing the `Break` entry from
`punishments.yml` disables the check again.

**Punishment group.** The `Misc` group matches it through its `Break` entry
(`checks: [..., "Break", ...]`), so it inherits the existing alert/log/webhook thresholds.

---

## AutoRespawn — early death-screen request

The check counts client ticks from the death screen until the first respawn request.
`AutoRespawn.min-ticks` defaults to 19. Immediate respawn, revival and server respawn clear or skip
the timer. `BadPacketsM` separately checks requests while alive.

---

## ExternalCheckApi — public contract for external checks

A plugin can register its own checks and report violations through the same pipeline as built-in
checks. The contract, validation rules and an AntiBaritone example are in
[`EXTERNAL-API.md`](EXTERNAL-API.md).

**What it stops.** Nothing by itself; it lets detection plugins outside the anticheat (AntiBaritone and
future modules) produce consistent alerts, violation levels, history entries and punish commands.

**False-positive risk.** Inherited entirely from the registering plugin: AntiCheat applies the same
thresholds, decay, permissions and `punishments.yml` commands as for a built-in check. The verbose text is
truncated to 512 characters and stripped of control characters by the definition validation.

**How to enable.** Add a group to `punishments.yml` whose `checks` matches the registered `name` or
`alternativeName`, for example:

```yaml
Punishments:
  AntiBaritone:
    remove-violations-after: 3600
    checks:
      - "AntiBaritone"
    commands:
      - "3:1 kick %player% [AntiBaritone] Automation detected"
      - "1:1 [alert]"
      - "1:1 [log]"
```

Without a group the flags still count, alert and appear in history; only the command actions are absent.
