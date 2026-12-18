# External check API

`ExternalCheckApi` lets another plugin register checks and report violations through AntiCheat's normal
pipeline: alerts, verbose subscribers, violation level, history and the `punishments.yml` commands. A
flag from an external plugin is indistinguishable from a built-in one except for its source.

The interface lives in `ac.grim.grimac.api.external` inside the main jar, and is implemented by
`GrimExternalAPI`, so a plugin that already resolves `GrimAbstractAPI` gets it with an `instanceof` check.
The upstream `GrimAPI` artifact does not contain it; compile against the AntiCheat jar with `provided`
scope and keep the guard.

```java
GrimAbstractAPI api = GrimAPIProvider.getAPI();
if (!(api instanceof ExternalCheckApi checks)) {
    getLogger().warning("External check API is not available in this AntiCheat build");
    return;
}
```

## Contract

```java
public interface ExternalCheckApi {
    int MAX_VERBOSE_LENGTH = 512;

    void register(ExternalCheckDefinition definition);
    boolean unregister(String checkId);
    boolean flag(UUID playerId, String checkId, String verbose);
    Collection<ExternalCheckDefinition> getRegisteredChecks();
}
```

### `ExternalCheckDefinition`

```java
ExternalCheckDefinition definition = ExternalCheckDefinition
        .builder("antibaritone", "AntiBaritone", "Baritone/automation movement")
        .configName("AntiBaritone")      // optional, defaults to name
        .alternativeName("AntiBaritone") // optional
        .setback(10)                     // VL at which a setback is issued
        .decay(0.05)                     // VL removed per reward
        .experimental(false)
        .build();
```

Validation (`IllegalArgumentException` on failure):

| Field | Rule |
|---|---|
| `id` | `[a-z0-9_.-]{1,64}`, unique; also the check's `stableKey` |
| `name` | non-empty, ≤64 characters, no control characters |
| `description` | ≤256 characters; `null` becomes an empty string |
| `configName` | `[A-Za-z0-9_.-]+`; empty falls back to `name` |
| `alternativeName` | ≤64 characters |
| `setback`, `decay` | finite, `0..1000` |

Registering an **equal** definition again is idempotent; a different definition under an existing `id`
throws `IllegalStateException`.

### `register` / `unregister`

* Definitions are global. Every online player gets an instance of the check immediately; players who
  join later get it during `CheckManager` setup.
* `unregister` removes the check from every online player and rebuilds punishment groups. Call it in
  `onDisable` so no dangling checks survive a `/reload`.

### `flag`

```java
boolean accepted = checks.flag(player.getUniqueId(), "antibaritone",
        "score=0.87 path=walk sprint=false");
```

* `verbose` is the text shown to alert/verbose subscribers and stored in history, ≤512 characters.
* Unknown `id` → `IllegalArgumentException` (programming error).
* Player offline or check not attached yet → `false` (normal race on quit).
* Processing runs on the player's netty task queue (`runNettyTaskInMs(..., 0)`), so `flag` is safe from
  any thread.
* Exceptions inside processing are logged and never break the packet loop.

## Configuration

The definition's `configName` is used for the standard keys in `plugins/AntiCheat/config.yml`:
`<configName>.decay`, `<configName>.setbackvl`, `<configName>.displayname`, `<configName>.description`.
Alerts and history work as soon as `register` returns; punishments need a group whose `checks` matches
`name` or `alternativeName`:

```yaml
Punishments:
  AntiBaritone:
    remove-violations-after: 300
    checks:
      - "AntiBaritone"
    commands:
      - "10:5 [alert]"
      - "1:1 [log]"
      - "20:10 [webhook]"
```

## Example plugin

```java
public final class GrimHook {
    private static final String CHECK_ID = "antibaritone";
    private final ExternalCheckApi api;

    public GrimHook() {
        GrimAbstractAPI grim = GrimAPIProvider.getAPI();
        this.api = grim instanceof ExternalCheckApi external ? external : null;
        if (api == null) return;
        api.register(ExternalCheckDefinition.builder(
                        CHECK_ID, "AntiBaritone", "Automated pathfinding/baritone movement")
                .setback(10)
                .build());
    }

    public void report(Player player, String details) {
        if (api != null) api.flag(player.getUniqueId(), CHECK_ID, details);
    }

    public void close() {
        if (api != null) api.unregister(CHECK_ID);
    }
}
```

## Limits

* The API exists only in AntiCheat (and other builds that implement it); always guard with `instanceof`.
* Use only the interface. `ExternalCheck` and `ExternalCheckManager` are internals and may change.
* Alerts for an external check obey the same `grim.alerts`/`grim.verbose` permission checks and the same
  punish command placeholders as built-in checks.