# Integration

AntiCheat is the detection layer of the ServerDev stack. The visibility modules and AntiBaritone are
independent plugins; the only shared runtime is PacketEvents.

| Plugin | Relationship to AntiCheat |
|---|---|
| **AntiBaritone** | Reports accepted automation alerts through `ExternalCheckApi`; optional, detected at runtime |
| **AntiCore** | Terrain cache, ray tracing and visibility resends, plus the player-information hiding/decoy service. AntiCheat does not depend on it, but reads its rewritten/synthetic outgoing packets through PacketEvents |
| **AntiESP / AntiFreecam / AntiOre** | They hide entities, terrain and ores from the client. AntiCheat does not touch outgoing chunk packets, but its outgoing entity replication tracks AntiESP's final entity packet state |
| **PlaceholderAPI / LuckPerms** | Optional integrations of the upstream core (`%grim_*` placeholders, cached permissions) |

## AntiBaritone

[AntiBaritone](https://github.com/csgo228cheese-blip/AntiBaritone) is the automation module. It keeps its
own evidence policy (seven independent families, score threshold, cooldown) and registers one aggregate
check:

| Stable id | Display name | AntiCheat config name |
|---|---|---|
| `antibaritone` | `AntiBaritone` | `AntiBaritone` |

The definition is `setback=25`, `decay=0.05`, `experimental=false`. When an alert passes AntiBaritone's
gate, it records **one** violation; the verbose text names every contributing family with its evidence,
score and family count. AntiCheat then owns alerts, violation level, history and punishments.

AntiBaritone finds the plugin by name (`AntiCheat` first, then the legacy `GrimAC`) and talks to it
through a reflection bridge, so it has no compile-time dependency on this jar. A stock GrimAC build does
not expose the API; AntiBaritone detects that and logs one informational line, and its native alerts keep
working.

To let AntiCheat punish, add a group to `plugins/AntiCheat/punishments.yml`:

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

Set `integrations.grim.suppress-native-alerts: true` in AntiBaritone's `config.yml` only after the group
is in place; until then its own alerts stay visible.

## AntiCore and the visibility modules

AntiCore is a Paper plugin that caches terrain, ray traces per player and resends chunk sections so that
AntiESP, AntiFreecam and AntiOre can hide what a player cannot see. It also owns the player-information
hiding and decoy service used by AntiESP: stripped targets lose equipment/effects/attributes/status, and
even visible players receive deterministic decoys (stack counts, enchantments, health, max-health/armor
attributes) that preserve the vanilla item type and glint.

AntiCheat does not hide entities and does not depend on AntiCore at compile time, but it is partially
linked through PacketEvents: AntiESP's gate runs at LOWEST priority, and AntiCore's synthetic packets are
sent through the observed send path. AntiCheat's outgoing entity replication therefore sees the final
client packet stream, and it ignores packets cancelled on earlier listeners so hidden/stripped entities
do not desync its compensated state. Both sides remain usable standalone; they only share the PacketEvents
runtime.

Name collision to be aware of: the **AntiFreecam** plugin hides terrain from free-camera users, while the
**Freecam** check inside AntiCheat detects that the mod is installed. They complement each other; neither
depends on the other.

## Compatibility notes

* **Command and permissions** are unchanged by the rename: `/grim` (alias `/grimac`) and `grim.*` work
  exactly as before. Plugins that grant or check these nodes need no change.
* **Plugin lookup by name.** Integrations that search for a plugin called `GrimAC` should look for
  `AntiCheat` (AntiBaritone and other modules already fall back to the old name). The Java package and
  `main` class stay `ac.grim.grimac…`, so class-level hooks keep working.
* **Data folder.** After the first start everything lives in `plugins/AntiCheat/`. Plugins that read
  `plugins/GrimAC/config.yml` directly must be pointed at the new path; the legacy folder is moved, not
  copied.
* **API services.** `GrimAbstractAPI` is still registered in Bukkit's `ServicesManager`, so
  `getServer().getServicesManager().load(GrimAbstractAPI.class)` and `GrimAPIProvider.getAPI()` both work.