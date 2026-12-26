<!-- Sukrara — https://github.com/mauriciabad/sukrara -->
<!-- Copyright (C) 2026 Maurici Abad -->
<!-- SPDX-License-Identifier: GPL-3.0-or-later -->
# Protocol sync fixtures

Owner → follower event sequences for Nostr protocol v2 ([PROTOCOL-v2.md](../PROTOCOL-v2.md)), with the verdict each
event must get and the follower state the sequence must leave. Every app replays them: Android
`apps/android/core/protocol` `SyncFixturesTest` / `IdentityConflictTest`, Mac `SyncFixtureTests`. Keys are throwaway
test keys (the OGS draft-1 vector keys plus `D2` = sha256("sukrara/sync/D2")); all glucose data is synthetic.

| file | what it pins |
|---|---|
| `join-readings.json` | key delivery → roster with the wearer's profile → hour chunk → live (reading + sensor), a 1-minute jump from 80 to 300 accepted unchanged (followers make no plausibility check) → reading-less sensor update → outsider rejected → a roster without a profile (the wearer's is kept) |
| `sensor-life.json` | the wearer's sensor without readings: ended early, removed (`{"v":3}`), a new one warming up (reading-less live events), its first reading, a late backlog copy of an old reading that can't bring the old sensor back, a live event from a clock more than 5 min ahead rejected whole (its `ss` / `se` / `sw` don't change the sensor) |
| `first-hours.json` | somebody is let in: the order and the `created_at` of the hours the wearer's phone sends again (`sent`), and what a follower without a source before rings by the hour that comes first (`runs`): newest first nothing, the oldest first (as relays handed out a day of one `created_at`, 25 Dec 2026) *No data* until the newest comes, a phone silent for hours *No data*. Android `FirstHoursTest` (both sides), Mac `FirstHoursTests` |
| `treatments-writer.json` | writer scope: wearer entry, writer's own entry and edit, writer hijack rejected, wearer tombstone, older `(u,o)` ignored |
| `settings-mirror.json` | mirrored settings: newest `u` wins, only from a roster device; the payload holds every mirrored setting (graph + alerts) |
| `rotation.json` | phone change / revoke: epoch 2 with a new device, old device and old epoch rejected, late epoch-1 roster ignored. Also the identity-restore case (same wire sequence: new device key, new epoch delivered to every follower, roster with only the new device); Mac `ProtocolCompatTests` replays it through the runtime |
| `revoke-reapprove.json` | the wearer removes the follower, then re-approves the same follower key; across app restarts the relays replay the old revoked notice and both key deliveries: the older notice is ignored, a newer one removes it again. Also: no rekey for an old backfill under an unknown epoch, a rekey with `have` = newest held gk (throttled), a writer's entry rejected before the roster lists it and accepted after |
| `owner-conflict.json` | A3, owner side: the wearer's own echoes, its own rotation and late old events are `fine`; a newer roster or backup from another app publishing as the same identity is a `conflict`; the epoch the wearer's retry rotates to (above the other app's) |
| `conflict-rotation.json` | the follower side of that retry: the old phone rotates to epoch 3 naming itself (the new phone's readings rejected), the new phone's retry rotates to epoch 4 (accepted again), the old phone's epoch-3 events rejected / ignored |
| `leave.json` | a follower's `leave` (PROTOCOL-v2 "Leave"): its `body` and `ttl`, real wraps every app opens (`wraps`: who sealed each, to whom, when; a request from the key that left, a stranger's, one to another identity), the wearer's side (`wearer`, Android `LeaveWearerTest`: an approved follower left → rotation with keys to the rest, a waiting request withdrawn, everything else changes nothing, the time kept between approval and now) and the follower's outbox rule (`outbox`: told / done / still to send after the relays' NIP-01 `OK` answers, each from the URL its connection was opened with: `true` with or without `duplicate:`, `false` with `duplicate:`, refusals, another event, another port or path, the same relay spelled another way, a relay not listed, invalid relays; PROTOCOL-v2 "Relay answers"; Android `LeaveFixtureTest`, Mac `LeaveFixtureTests`) |
| `other-version.json` | THE VERSION RULE: the wearer's events of the next version (newer: this app updates) and the previous one (older: the wearer's) are `rejected:version`, each step's `update` names the app to update, a readable event clears it. What the phone sent last decides (#408): a treatment and a key delivery of before its update say nothing, first or late, before and after a restart; a readable event that comes late clears nothing; a gift wrap counts by its rumor's time; a writer's entry never counts |
| `source-status.json` | the wearer's source status (PROTOCOL-v2 "Source status", #265): LibreLinkUp working then quiet with a heartbeat, an older backlog copy ignored, a roster stranger's rejected, one from a clock more than 5 min ahead rejected, LibreView maintenance with its end and a 15-min `every`, MiniMed's pump out of range (a `src` / `st` added without a version change, #216), the phone reading the sensor itself (its family) |
| `pump.json` | the wearer's pump (PROTOCOL-v2 "Pump", sharing 4): a 780G through CareLink (dose-only, her usual and peak, the parts), last hour's chunk with readings and every kind of pump row, an hour's chunk with pump rows and no reading, an older backlog copy ignored, a roster stranger's and one from a clock ahead rejected, a chunk with a pump row from the future rejected whole, the pump gone (`{"v":5,"type":"pump"}`), then a loop through Nightscout (a live rate, a net active insulin with a minus, an automatic bolus, a mode) |
| `replace-identity.json` | the wearer replaces its identity (PROTOCOL-v2 "Replace the identity"). `steps`: a replace cancelled (the revoked notice, then the same key one second newer: following again), then a real one (the notice: removed; the old phone's late reading ignored); after a restart the relays replay it all and the follower stays removed. `replace` (the wearer's side, Android `ReplaceIdentityTest`): who is told and when the identity is replaced for each way the relays answer |

## Format (`v` 1)

The fixtures carry the real signed, encrypted events (not decrypted payloads), so every acceptance rule — signature,
roster membership, epoch, decryption, tags — runs on every platform exactly as it does on relays and Bluetooth.

Follower sequences: `keys` (`{name: {sec, pub}}`), `sid`, `follower` (key name), `identity` (I's pub), `now` (unix s,
the clock for every step), `events` (`{step: nostr event}`), `steps` (`[{event, expect, rekey?}]`, `expect` =
`accepted|rejected|ignored:<what>`, the reference follower's codes; `rekey` = the `have` gk of the rekey request that
step must send, none when absent; `update` = the app to update after that step, `this` / `wearer` / `null`, checked
when present; a step `{"restart": true}` relaunches the follower: persisted state kept, seen event
ids and rekey throttles forgotten), `expected`:

- `status` (`new|requested|active|declined|inviteused|revoked`), `epochs` (sorted), `devices`, `writers`;
- `wearer`: the wearer's profile `{name, avatar}` from the newest accepted roster that carries one (a roster without a
  profile keeps the last one), `null` when none did;
- `readings`: `[t, sgv, rate|null]` sorted by `t`, first reading per `t` kept;
- `sensor`: `{ss, se, sw}` from the newest live event (`null` when none or cleared);
- `treatments`: `[{id, k, a, u, o, del}]` sorted by `id`, merged by `(u, o)` (a wearer entry overrides a forged writer copy);
- `settings`: `{u, graph, alerts}` of the newest accepted settings (`settings-mirror.json` carries every `"mirror": true`
  setting of contracts/settings, checked by Android `SyncFixturesTest`), or `null`; `alerts`: count accepted;
- `update`: the app to update (THE VERSION RULE: `this`, `wearer`), `null` when the wearer's newest event was readable.
- `sourceStatus`: the newest accepted status `{src, st, sensor, until, every, at}` (`every` clamped 60–3600, `at` = its
  `created_at`), `null` when none.
- `pump` (only in sequences that carry the pump): the newest accepted pump event `{at, src, model, algo, t, iob, uh,
  usual, peak, dose, ivl, mode, part}` (`src` = its source's id, `null` for "no pump"; `iob` = active insulin's `u`,
  `uh` = the reported basal rate; the last four count its rows); `pumpHours`: `[[hour, iob, dose, ivl, mode, part,
  alarm], …]`, the row counts of each hour's newest accepted chunk that carries `p`, by hour.

`owner-conflict.json`: `marks` (what the wearer's phone persists: its identity, its device key, the epochs it holds,
`lastRosterAt` / `lastBackupAt` = `created_at` of the last roster / backup it published), `events`, `checks`
(`[{event, expect}]`, `expect` = `fine` | `conflict:<RosterFromOtherDevice|RosterUnknownEpoch|BackupFromElsewhere>`),
`retries` (`[{found, unknownEpoch, rotateTo}]`: the events the relays return to the retry's fetch, whether a roster under
an unknown epoch was seen, and the epoch the retry rotates to, `null` = republish roster + backup only).

`first-hours.json`: `keys`, `sid`, `follower`, `identity`, `now`, `events` as above; `sent` (`[[hours ago, created_at −
now], …]` in sending order, for a phone that sent them in this second already), `runs` (`[{name, order, rings}]`: the
events in the order they come, one by one, and the alert kinds that ring with this device's own rules at their defaults).

`replace-identity.json` `replace`: `followers` (`[{f, removed?}]`, key names: the wearer's followers before the
replace, a removed one gets nothing), `timeoutS` (how long the wearer waits for the relays), `runs`
(`[{name, internet, acks, cancelAt, replacedAt, resent, keyAgain}]`): `internet` = internet sharing on; `acks` =
`{follower: s}`, when after the notices went out a relay accepted that follower's (`OK true`); `cancelAt` = when the
wearer cancels (s, `null` = never); `replacedAt` = when the new identity's first event goes out (s after the notices,
`null` = kept); `resent` = followers whose notice goes out again with the new identity (no relay took it); `keyAgain`
= followers that get the key again, newer than their notice (cancelled).

## Changing them

Generated by the Android tests with `-Psukrara.regen=true` (events are re-encrypted with fresh NIP-44 nonces; the
`steps` and `expected` must not change unless the spec changed — then the Mac lands in the same change). Every follower
sequence is cross-checked against the independent Python reference (`poc/spec/reference`, its own secp256k1 / NIP-44
code) by `python3 tools/protocol/sync_crosscheck.py`, in CI: the same verdict at every step, the same rekey `have` and
the same final state. The reference is frozen with the PoC (OGS draft 1), so the PROTOCOL-v2 rules it predates are
added in the tool, one method each: a newer epoch's key outranks every older-epoch roster (`rotation`), rekey `have` =
the newest held gk and only for events newer than the latest key, revoked notice vs key delivery ordered by the
rumor's `created_at` and a restart (`revoke-reapprove`), an author not yet in the roster judged again, the settings
rule (`settings-mirror`), readings in the future (a live event rejected whole), a roster without a profile keeping the
last one (`join-readings`), a payload of another version (`other-version`), the source status (`source-status`), the
pump (`pump`). The
reference's payload `v` is set to the sharing format's version (formats.json).
