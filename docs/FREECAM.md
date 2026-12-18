# Freecam probe

`Freecam` detects freecam mods without looking at camera packets: a mod that defines its own key bindings
must translate its translation keys locally. The check shows the client a fake sign whose first line is
`{"translate":"<key>","fallback":"fullb"}` and scores the answer. A vanilla client answers with the
fallback text; a client that knows the key answers with the mod's localized string.

The probe is packet-only. The real world is never modified, and the packets are sent silently so AntiCheat's
own outgoing listeners do not see them and cannot corrupt `compensatedWorld`.

## When it runs

The probe queue starts on the first tick packet (or `PLAYER_LOADED`) when all of the following hold:

* `Freecam.enabled` is `true`;
* the check is enabled by a `Freecam` group in `punishments.yml` (standard AntiCheat check semantics);
* the player is not exempt (`grim.exempt`, `grim.disabled`, `disableGrim`);
* `shouldModifyPackets()` is true (`grim.nomodifypacket` disables the check);
* the client version is at least `min-client-version` (default `1.13`).

The first probe is sent `delay-ticks` (default 20) after that trigger. A player is probed once per
session.

## What is sent

1. A hidden probe position is chosen: `probe-distance` (default 16, clamped to 8..64) blocks away
   horizontally from the player, at `minHeight + 2` (the bottom of the world). The direction is tried in
   order (`+X, -X, +Z, -Z, diagonals`) until a loaded chunk is found; worlds shorter than 8 blocks or
   an open container skip the probe. The probe is packet-only: no block is ever changed on the server
   and no barrier or other real block is placed, so the player can never see the sign or be hurt by it.
2. `BLOCK_CHANGE` (oak sign), `BLOCK_ENTITY_DATA` (sign NBT with the translation component) and
   `OPEN_SIGN_EDITOR` are sent to that client only. Because the spot is one chunk or more away and at
   the bottom of the world, it stays outside the player's field of view while remaining inside the
   chunks the client keeps loaded.
3. After `close-gui-ticks` (default 10): `CLOSE_WINDOW(0)` and a `BLOCK_CHANGE` that restores the real
   state from `compensatedWorld`.
4. The client's `UPDATE_SIGN` at the pending position is consumed and cancelled (it must not reach the
   server as a real sign edit).

NBT format: for 1.20+ `front_text.messages` with four `NBTString` lines; for 1.13–1.19.4 `Text1..Text4`.
Only line 0 carries the component; the rest are empty strings. The JSON is escaped before it becomes an
NBT string.

## Answer handling

The first line of `UPDATE_SIGN` is read as plain text or as a JSON text component (`"text"`, an array, or
an object with `extra`) and normalized (section-sign codes removed, trimmed, lower-cased with
`Locale.ROOT`). An object that still contains a raw `translate` is kept as raw evidence.

| Answer | Effect |
|---|---|
| Empty, or missing within `close-gui-ticks + timeout-ticks` | Ignored (timeout retries the probe once after `repeat-delay-ticks`) |
| Equal (or within `noise-tolerance` Levenshtein distance) to `fallback-text` | Noise: ignored, one retry |
| Raw key / unresolved `translate` | Unconfirmed score: `max(1, round(score * 0.4))` |
| Resolved text in `non-fallback` mode | Confident score |
| Resolved text matching `expected` (Levenshtein ≤ 1) | Confident score in `expected` mode |

Scores accumulate per group. Reaching `notify-threshold` calls `alert(evidence)`; reaching `threshold`
with at least one confident answer calls `flag(evidence)` once per group and clears the group's score. A
threshold reached with unconfirmed answers only alerts. `auto-punish: false` makes the threshold an alert
without a flag. The check never kicks.

## Configuration

`plugins/AntiCheat/config.yml`:

| Key | Default | Meaning |
|---|---|---|
| `Freecam.enabled` | `false` | Master switch (off by default) |
| `Freecam.delay-ticks` | `20` | Delay after the trigger before the first probe |
| `Freecam.close-gui-ticks` | `10` | How long the fake editor stays open |
| `Freecam.repeat-delay-ticks` | `40` | Delay before a retry after noise or a timeout |
| `Freecam.timeout-ticks` | `30` | Ticks to wait for `UPDATE_SIGN` after closing the editor |
| `Freecam.fallback-text` | `fullb` | Text a client without the key returns |
| `Freecam.noise-tolerance` | `2` | Maximum Levenshtein distance treated as noise |
| `Freecam.probe-distance` | `16` | Horizontal distance (blocks) to the hidden probe; keep within the client's loaded chunks |
| `Freecam.min-client-version` | `"1.13"` | Older clients are not probed |
| `Freecam.probes` | Freecam + 3 Meteor keys | Probe list (see below) |

A probe entry:

```yaml
- name: "Freecam"
  key: "key.freecam.toggle"
  group: "Freecam"
  mode: "non-fallback"          # or "expected"
  score: 100
  threshold: 100
  notify-threshold: 100
  auto-punish: true
  enabled: true
  expected: ["Toggle Freecam", "Toggle Free Cam", "Freecam", "Free Cam"]
```

Built-in defaults (used when the list is absent): `Freecam` (`key.freecam.toggle`, 100/100) and three
Meteor probes (`key.meteor-client.open-gui`, `key.meteor-client.open-commands`,
`key.category.meteor-client.meteor-client`, 20 points each, threshold 60). Quote versions with a
two-digit minor (`"1.20"`); unquoted YAML reads `1.20` as the number `1.2`.

Punishment group (`punishments/en.yml`): alerts and log entries at `1:0`, webhook/proxy at `3:3`.

## Limitations

* **Live validation only on 1.21.11.** The legacy `Text1..Text4` NBT path and old `ClientVersion` handling
  are covered by unit tests, but no 1.13–1.19.4 client was run live.
* **Bedrock clients** (Geyser/Floodgate) have no freecam translation key and answer with the fallback, so
  they are never flagged — but also never cleared by a dedicated bypass.
* **Resource packs and locales** can rename or override the keys; the check then produces no resolved
  answer (a false negative). A false positive requires a client to return a non-fallback answer for one
  of the configured keys without the mod being installed.
* **Open containers.** A probe is skipped while a container is open and the queue continues with the next
  probe, so a player who keeps a chest open delays detection.
* **Probe distance and client render distance.** The fake sign must sit in a chunk the client has
  loaded for the sign data to reach the editor. The default of 16 blocks (one chunk) works with any
  render distance of 2 chunks or more; raising `probe-distance` beyond 32 can make the probe miss on
  clients with a very low render distance.
* **`sendPacketSilently`.** Other plugins that watch outgoing `BLOCK_CHANGE`/`OPEN_SIGN_EDITOR` do not see
  the probe packets, and AntiCheat's own `compensatedWorld` stays consistent by design.
* **Alert before the first flag.** `notify-threshold` calls `alert(...)`, which the punishment manager
  routes through the group's `[alert]` command; before the first `flag` in a group the message is visible
  to verbose subscribers rather than to every group subscriber. For `Freecam` the notify and flag
  thresholds are both 100, so the flag and alert arrive together; for `Meteor` the notify at 20 is only
  visible to verbose/`[alert]` receivers once the group has an active violation.
* Removing the `Freecam` group from `punishments.yml` disables the check (`isEnabled == false`), which is
  the standard way to turn it off per server.