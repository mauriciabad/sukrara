# CGM-over-Nostr protocol — draft v2 (investigation 06)

Changes vs. [v1](PROTOCOL.md): an **identity key** separate from the publishing **device key**, a **stream id** for
tags, **epoch-versioned read keys** delivered privately per follower (no secret ever in a QR/link), **invite →
request → approve** sharing, **revocation by rotation**, and an **owner backup** so a new phone restores everything
from one password-manager entry. Design notes and sources: [docs/06](../../../docs/06-sharing-and-keys.md).
Modelled on the open NIP-DA proposal (nostr-protocol/nips#2411, scoped data grants).

**Payload `v` 5** (sharing format 5, `contracts/apps/formats.json`, #315): the settings the wearer's phone mirrors changed
([Settings](#settings--v2-addition-2026-10-21-round-18)); 4 added the insulin pump ([Pump](#pump--v4-addition-2026-12-14-docs54-p1)); 3 added the source status (#265). Every payload, rumor
and Bluetooth `HELLO` / `INFO` below carries `"v":5`; until 1.0.0 an app reads only its own version (THE VERSION RULE).

## Keys

| Key | Held by | Purpose |
|---|---|---|
| **Identity `I`** | owner app (Keystore-encrypted) + **password manager** backup | the stream's identity followers trust; signs the roster, key deliveries, owner backup. Rarely used. |
| **Device `D`** | one phone (Keystore-encrypted), never backed up | signs live events + chunks. Replaced on phone change. |
| **Read key `G_n`** (epoch `n` ≥ 1) | owner + approved followers | NIP-44 v2 target of all data: `nip44(D.sec → G_n.pub)`. New epoch on every revocation / phone change. |
| **Stream id `sid`** | owner + approved followers | 32 random bytes, never rotates; only used to derive opaque tags |
| **Follower `F`** | each follower app | identifies a follower; receives key deliveries |

`gk_n = hex(sha256(G_n.pub))[:8]` names an epoch in tags (reveals *that* a rotation happened, nothing else).
All tags/ids below: `H(x) = hex(sha256(x))[:32]`.

## Events

All content is JSON, NIP-44 v2 encrypted. Every event has a NIP-40 `expiration`.

A reading's `r` (live) and `rate100` (hour chunk, mg/dL/min × 100) are **the sensor's own rate** as the sensor sent
it (null / absent without one), never the trend the wearer's phone shows: every device works THE trend out from the
readings it has, with the mirrored *Trend arrow* setting ([contracts/trend](../trend/README.md), #204). An alert
event's `r` is the trend's rate the wearer's alert showed ([Alerts](#alerts--v2-addition-2026-10-17-investigation-15)).

No reading says it was **imported** (Import history), and a follower's *No data* must not take one for the source speaking: the
wearer's phone sends an imported reading newer than its source's own last one only with the source's next reading, or once it is
5 h old ([SPEC §1 "Imported readings"](../alerts/SPEC.md)).

| Event | kind | signed by | tags | content (decrypted) |
|---|---|---|---|---|
| **live** | 21078 | `D` | `["gk", gk_n]`, exp now+1 h | `{"v":5,"t":unix_s,"sgv":mgdl,"r":rate|null,"dev":src,"ss"?,"se"?,"sw"?}` → `G_n`; or reading-less `{"v":5,"ss","se","sw"}` ([sensor life](#sensor-life)) |
| **hour chunk** | 30078 | `D` | `["d", H("cgm2:h:"+sid+":"+hourStart)]`, `["c", H("cgm2:glucose:"+sid)]`, `["gk", gk_n]`, exp hour+7 d | `{"v":5,"h":hourStart,"dev":src,"r":[[dt,sgv,rate100],…],"p"?:{…}}` → `G_n` (`p`: the hour's [pump rows](#pump--v4-addition-2026-12-14-docs54-p1)) |
| **settings** | 30078 | `D` | `["d", H("cgm2:settings:"+sid)]`, `["gk", gk_n]`, exp now+30 d | `{"v":5,"type":"settings","u","graph":{…},"alerts":{…}}` → `G_n` ([Settings](#settings--v2-addition-2026-10-21-round-f28)) |
| **status** | 30078 | `D` | `["d", H("cgm2:status:"+sid)]`, `["gk", gk_n]`, exp now+7 d | `{"v":5,"type":"status","src","st","sensor"?,"until"?,"every"}` → `G_n` ([Source status](#source-status--v3-addition-2026-12-02-265)) |
| **pump** | 30078 | `D` | `["d", H("cgm2:pump:"+sid)]`, `["gk", gk_n]`, exp now+7 d | `{"v":5,"type":"pump","src":{…},"t",…}` → `G_n` ([Pump](#pump--v4-addition-2026-12-14-docs54-p1)) |
| **roster** | 30078 | `I` | `["d", H("cgm2:roster:"+sid)]`, `["gk", gk_n]`, exp now+30 d (refreshed weekly) | `{"v":5,"epoch":n,"devices":[hex D…],"writers":[hex W…],"relays":[…],"profile":{…}}` → `G_n` (`profile`: the wearer's, see [Profiles](#profiles)) |
| **owner backup** | 30078 | `I` | `["d", H("cgm2:backup:"+I.pub_hex)]`, exp now+90 d (refreshed weekly) | `{"v":5,"sid","epochs":[{"n","g":nsec}],"followers":[{"f":hex,"name","avatar","since","revoked"?,"left"?}],"invites":[{"t","x"}],"relays":[…],"profile":{…}}` → **`I` itself** |
| **invite** | rumor kind 30502 in gift wrap to `invite_key(secret)` | seal by `I` | wrap exp = invite expiry | `{"v":3,"type":"invite","x":expiry,"r":[relays],"profile":{…}}` ([PROTOCOL-identity](PROTOCOL-identity.md#short-invites-v3)) |
| **access request** | rumor kind 30500 in NIP-59 gift wrap (1059) to `I` | seal by `F` | — | `{"v":5,"type":"request","token":t,"profile":{"name":"Mom","avatar":{…}}}`; a [nearby](#nearby-pairing) request adds `"n":na` |
| **profile update** | rumor kind 30500 in gift wrap to `I` | seal by `F` | — | `{"v":5,"type":"profile","profile":{…}}` (applied only for an approved, non-revoked `F`, and only when its rumor `created_at` is not older than the last one applied) |
| **key delivery** | rumor kind 30501 in gift wrap to `F` | seal by `I` | — | `{"v":5,"type":"key","sid","epoch":n,"g":nsec(G_n),"devices":[…],"relays":[…]}` |
| **rekey request** | rumor kind 30500 in gift wrap to `I` | seal by `F` | — | `{"v":5,"type":"rekey","have":gk}` (follower saw an unknown `gk`; `have` = the `gk` of the newest epoch it holds, never the unknown one; owners only log it) |
| **history request** | rumor kind 30500 in gift wrap to `I` | seal by `F` | — | `{"v":5,"type":"history","since":hourStart}` (follower's backfill found hours missing) |
| **leave** | rumor kind 30500 in gift wrap to `I` | seal by `F` | wrap exp now + 365 d | `{"v":5,"type":"leave"}`: the follower stopped following, or cancelled its request ([Leave](#leave--v2-addition-2026-11-18-213)) |
| **revoked notice** | rumor kind 30501 in gift wrap to `F` | seal by `I` | — | `{"v":5,"type":"revoked"}` (courtesy; security comes from rotation) |
| **invite used** | rumor kind 30501 in gift wrap to `F` | seal by `I` | exp +7 d | `{"v":5,"type":"invite-used"}`: another follower's request had already claimed this invite |
| **declined** | rumor kind 30501 in gift wrap to `F` | seal by `I` | exp +7 d | `{"v":5,"type":"declined"}`: the owner denied the request (no key follows) |
| **pairing nonce** | rumor kind 30501 in gift wrap to `F` | seal by `I` | exp +7 d | `{"v":5,"type":"pair","n":nb}`: opens the [nearby pairing](#nearby-pairing) commitment to the follower whose request claimed it |

Gift wraps (kind 1059) are signed by a random one-time key and `p`-tag the recipient; the **seal's signer** is the
authenticated sender. Their NIP-40 `expiration` is **absolute** (now + TTL): NIP-59 backdates the wrap's `created_at`
by up to 2 days, so an expiration computed from it makes anything shorter than 2 days (a 24 h invite, a 1 d history
request) arrive already expired ("invalid: event expired", found 2026-10-17). Followers accept a key delivery **only if the seal is signed by `I`**; the owner accepts a
request only with a valid, unexpired invite token (and the owner still confirms it in the UI).

TTLs (Android and Mac, both from now): access request, profile update, rekey request, invite used and declined **7 d**;
history request **1 d**; key delivery and revoked **30 d**; leave **365 d**; version notice **7 d**; the invite wrap
until the invite expires. A key delivery
whose `sid` differs from the one the follower already has is rejected: a stream's `sid` never changes.

### Relay rules (learned while testing, 2026-10-16)

- **NIP-42 AUTH**: some relays only serve kind 1059 `#p` subscriptions to the recipient. Answer
  `["AUTH", challenge]` with a kind 22242 event signed by the key the wraps are addressed to (owner → `I`,
  follower → `F`, invite lookup → the invite key) and re-issue the REQs.
- **Default relays** (Sukrara 0.11): nos.lol, relay.primal.net, nostr.mom, relay.snort.social. Each must take events
  from brand-new keys (every gift wrap is signed by one) and serve wraps back to their recipient
  ([relay_probe.py](identity/relay_probe.py), [relay_burst.py](identity/relay_burst.py),
  [results](results/relay-probe-2026-10-17.txt)). Not usable: relay.damus.io and relay.nostr.net (accept wraps,
  serve them to nobody: AUTH "needs serviceUrl"); offchain.pub and nostr.bitcoiner.social (refuse a new key after
  8–10 events, "not in our web of trust"); nostr.oxtr.dev (rate-limits a 25-chunk start); nostr-pub.wellorder.net
  ("spam" after ~47 events).
- **Addressable events need strictly increasing `created_at`** per (author, kind, `d`) — two versions in the same
  second are rejected ("replaced: have newer event"), which can leave a stale owner backup.
- **Several hours sent at once: the newest first, and each older one a second earlier** (`created_at` = now − how many
  hours ago it is). With one time for the whole day a follower let in got the oldest hour first, and since *No data*
  counts from the first glucose of a new source ([alerts SPEC](../alerts/SPEC.md) "The source's start") it rang until the
  newest hour came (25 Dec 2026). The order is the sender's to keep: a follower takes the hours as they come
  ([sync/first-hours.json](sync/first-hours.json)). An hour that went out while the phone's clock was ahead keeps its
  late `created_at` until the time gets there or the app starts again (strfry refuses anything over 15 minutes ahead); no
  other hour is stamped after it.
- **In which order a relay hands out what it stores is its own choice.**
  [NIP-01](https://github.com/nostr-protocol/nips/blob/master/01.md) has the latest `created_at` first, one second's events
  by id, only for a filter with a `limit`, and the followers' filter for the hours has none. The default relays give the
  latest first all the same (their code, read 25 Dec 2026):
  [strfry](https://github.com/hoytech/strfry/blob/master/src/DBQuery.h) (nos.lol, relay.primal.net, nostr.mom), of one
  second the last that came first; [memlay](https://github.com/v0l/memlay/blob/HEAD/src/store/index.rs)
  (relay.snort.social), of one second by id. Without a `limit`
  [nostr-rs-relay](https://github.com/scsibug/nostr-rs-relay/blob/master/src/repo/sqlite.rs) and
  [nostream](https://github.com/cameri/nostream/blob/main/src/repositories/event-repository.ts) give the **oldest** first:
  there a follower let in would hear a false *No data*. So before a relay becomes a default one, ask it for stored events
  without a `limit` and see that the latest comes first (`relay_probe.py` doesn't look at that).
- Gift wraps' outer `created_at` is randomised up to 2 days into the past (NIP-59): subscribe with `since` ≥ 3 days.
- The owner's inbox (wraps to `I`) is subscribed **without `since`**, so a phone that was off still gets every request
  the relays keep; the relays send them all again at each connect. The owner handles each wrap once: it remembers the
  ids it handled for 14 days (longer than any wrap to `I` lives, 7 d), verifies a wrap before it counts, and remembers
  it only once its handling is saved, so a wrap whose handling failed is handled when it comes again.
- **What a relay sends is not trusted**: an `EVENT` for a subscription that isn't open, or that doesn't match that
  subscription's filter, is dropped before its signature is checked. A relay that sends more than 2000 events at once
  or more than 20 per second after that (a token bucket per connection) loses its socket and reconnects with a growing
  backoff. Event ids remembered as seen are capped at 5000 per follower (the least recently seen dropped first).
- **Relay lists** received in a roster, key delivery, owner backup, invite or nearby pairing are validated: at most 8
  (the first 8 valid ones, duplicates removed), each a `wss://` URL of at most 200 printable ASCII characters with no
  user info, query or fragment, an optional port 1–65535 and a public host name: at least two labels of `a-z 0-9 -`,
  not `localhost`, `.local`, `.lan`, `.home`, `.internal`, `.localdomain` or `.home.arpa`, no IPv6 literal and no
  private, loopback, link-local, shared (100.64/10), multicast or reserved IPv4 address. Invalid entries are skipped
  ([relays/relay-lists.json](relays/relay-lists.json)). A debug build's local test relay is configured on the device, never
  taken from a relay list.

### Relay answers (2026-11-19, #213)

What a relay's answer to an `EVENT` means, wherever an app waits for one (the leave outbox counts relays; treatments,
the owner's control events and a replace's notices wait for one relay). Pinned by
[relays/relay-answers.json](relays/relay-answers.json) (Android `RelayAnswersTest`, Mac `RelayAnswersTests`).
- **The answer** is NIP-01's `["OK", <event id>, <true|false>, <message>, …]`
  ([NIP-01](https://github.com/nostr-protocol/nips/blob/master/01.md), "From relay to client"; it absorbed
  [NIP-20](https://github.com/nostr-protocol/nips/blob/ab6308c29a/20.md)). It is matched by the event id and by the
  connection it came on: it counts for the relay whose URL that connection was opened with, never for a relay the
  event wasn't sent to (nostr-tools does the same: one pending publish per connection,
  [`abstract-relay.ts`](https://github.com/nbd-wtf/nostr-tools/blob/master/abstract-relay.ts)).
- **The relay keeps the event** when the third element is the JSON `true`, whatever the message: empty,
  `duplicate:` (it already had it: the usual answer to an outbox's resend after a lost answer or a reconnect),
  `pow:` or anything else, and also when the message or a fifth element is missing or present. Also `false` with a
  message that starts with `duplicate:`: NIP-20 says a relay that already has the event MUST answer `true`, yet some
  answer `false` (grain before [0.8.2](https://freedom.tech/posts/2026-11-14-grain-0-8-2/), relays built from
  go-nostr examples), and the exact id is on that relay either way (strfry and nostr-rs-relay answer `true`). Nothing
  else counts: any other `false`, a `"true"` string, a missing verdict, an answer for another id, silence.
- **`false` with `auth-required:`** ([NIP-42](https://github.com/nostr-protocol/nips/blob/master/42.md), "in response
  to an `EVENT` message"): AUTH as for a REQ above (once per connection), then the event goes again on that
  connection. Every other `false` waits for the next attempt (`rate-limited:`, `error:`); a relay that refuses
  (`blocked:`, `restricted:`, `invalid:`, `pow:`) keeps getting it at later attempts and never counts.
- **Which relay**: two URLs name the same relay when they are equal after scheme and host in lower case, the
  scheme's default port (443 for `wss`, 80 for `ws`), a fragment, repeated slashes and a trailing `/` are dropped; the
  path keeps its case ([RFC 3986 §6.2.2–6.2.3](https://www.rfc-editor.org/rfc/rfc3986#section-6.2.2), as
  nostr-tools' `normalizeURL`). `wss://Nos.lol:443/` is `wss://nos.lol`; `wss://relay.example.org:4848` and
  `wss://relay.example.org/inbox` are other relays than `wss://relay.example.org`. Never the host alone: a port or a
  path makes another relay, and a debug build's test relay is another URL than the relays it stands in for.
- `OK true` is the relay's receipt, not a promise to serve the event later (in a November 2026 measurement one relay
  answered `true` and never served it: [nips#2539](https://github.com/nostr-protocol/nips/issues/2539)). Hence the
  leave's two relays.

## Treatments (insulin / carbs / notes) — v2 addition, 2026-10-16

Event format = [libreview SPEC §5](../libreview/SPEC.md); this section fixes who publishes what and how followers
and writers use it. Same bytes over relays and over BLE (`["EVENT", ev]`, [docs/07](../../../docs/07-bluetooth-followers.md)).

| Event | kind | signed by | tags | content (decrypted) |
|---|---|---|---|---|
| **treatment** | 30078 | `D` (owner's merged log) or a writer `W` (its own entries) | `["d", H("cgm2:tr:"+sid+":"+id)]`, `["c", H("cgm2:treatments:"+sid)]`, `["gk", gk_n]`, exp `created_at`+30 d | `{"v":3,"id","k","a","t","n","u","del","o"}` + `"pr","pen","pd"` on pen entries, `"st","sd"` on site entries (SPEC §1 without `lv`) → `G_n`, NIP-44 from the signer |

- Pen entries (investigation 29) carry `pr` (primed units), `pen` (serial) and `pd` (the doses) as in SPEC §1; `a` is
  the injected units and the only amount any receiver draws, mutes with or exports. Every publisher and receiver keeps
  the three keys as received (merge, storage, edits, the owner's echo and republish); a writer's edit of its own entry
  never adds them. Pen entries are always the wearer's (`o` = `phone`): when a pen injection matches a writer's entry
  (`o` = `follower`), the owner tombstones that entry and publishes a new pen entry with its `n` (SPEC §1), so a
  writer never holds a pen entry it could edit. Public spec: [ogs-data D§6](../../spec/ogs-data.md#d6-treatments).
- `created_at` = publish time, **strictly increasing per (author, `d`)** (relays drop a same-second replacement).
  `u` (ms, inside the content) is the merge version; `created_at` is not.
- `o` is kept as created: `phone`, `mac` (legacy-link entries) or `follower` (writer entries; **every writer sends
  `follower`**, the Mac included). Deletes are the same event with `"del":true` (tombstone, never dropped from the log).
- **Writer scope** (investigation 24, P4): a writer may create entries and change or delete **only the entries it
  created**; the wearer may change any entry. Every receiver remembers the *creator* of each `id`: the key that signed
  the first version it accepted (any roster device counts as the wearer).

**Owner** (the wearer's phone) publishes its **whole merged log** signed by its device key `D` (the key in
`roster.devices`, the one that signs live/chunks): its own entries, the Mac's (legacy link), accepted writer
entries, deletes.
- On every change of the log: that entry, at once (CONTROL lane, paced ≥ 2 s per relay, replaced by `d` in the queue).
- **Republish** every entry with `t` ≥ now − 30 d (tombstones too), paced: on an **epoch rotation** (encrypted to the
  new `G`), when a **new follower is approved**, and at least **weekly** (keeps the 30-day expiry rolling).
- BLE identity (2026-10-21, spec/ogs-ble.md B§5/B§6): a follower that knows `sid` signs every `HELLO` with its
  follower key (`id` = BIP-340 signature of a kind-21080 event with content `H("cgm2:ble-id:"+sid+":"+nonce+":"+dev)`,
  `dev` = `phone` | `mac`, created_at 0, never sent); the wearer's phone finds which roster follower and device type
  signed it and names the link (Settings → Share with people → Nearby devices). Unnamed links aren't listed. No old
  `HELLO` without `id` is supported.
- BLE: every treatment event is pushed to subscribed centrals like any publish; the `HELLO` backlog also carries the
  treatment events of the last 30 days (newest 200), before the glucose ("The backlog" in
  [Bluetooth link](#bluetooth-link)).
- Sukrara for Mac follows over v2 like any follower; while it is a writer, its entries go over v2 only (not the
  legacy Mac link), so "Can add treatments" governs the Mac too. The legacy link (SPEC §2) refuses entries unless the
  wearer explicitly allows that unauthenticated path on the phone.
- The owner accepts a writer event only if the author ∈ roster `writers` ∧ active follower (docs/07) **and** the `id`
  is new or that writer created it (the owner keeps the first writer per `id`; an `id` in its log with no writer is the
  wearer's own), merges it (§1) into the log, and so re-publishes it signed by `D` (**the echo**; a BLE writer event is
  also forwarded as-is to the other BLE centrals).

**Followers** (Android + Mac) receive treatments:
- `REQ {"kinds":[30078], "#c":[H("cgm2:treatments:"+sid)], "authors": roster.devices ∪ roster.writers,
  "since": now − 30 d}`; re-issued when the roster's devices or writers change. Over BLE they arrive unasked.
- They come apart from the glucose. Whether all are here since this connection (`EOSE`, or the backlog's order over BLE):
  [assistants/answers.json](../assistants/answers.json) `stored`; until then no answer says that there are none.
- Accept iff: valid signature; author ∈ current `roster.devices ∪ roster.writers`; `gk` names a known epoch
  (unknown `gk` from a device ⇒ rekey request, as for chunks); NIP-44 decrypt with `(G_n.sec, author.pub)`;
  `d` == `H("cgm2:tr:"+sid+":"+id)`; `k` ∈ `rapid|long|carbs|note|site`; **writer scope**: a writer's version only for a
  new `id` or one that writer created. When the wearer's copy of a writer's entry (`o` = `follower`) came first, the
  writer's own copy is ignored (the echo already holds it), not counted as a rejection. A wearer's own entry (`o` ≠
  `follower`) signed by a device replaces a version a writer created first for that `id`, whatever its `u` (a writer
  that forged the id before the real entry reached this follower).
- Merge with SPEC §1 (newest `(u, o)` wins), persist in the follower's own DB, draw them, serve them from the
  follower's Nightscout API (`/api/v1/treatments`, SPEC §5 mapping).

**Writers** (followers in roster `writers`):
- Show *Add treatment* only while the follower's own key `F` is in the newest roster's `writers` (live: a roster without
  it hides the form at once; otherwise "*<wearer> hasn't allowed you to add treatments*").
- Per entry the writer sent: *sending* → *sent* (a relay `OK true` or the BLE write response) → **accepted** when an
  event for the same `id` signed by a **roster device key** arrives with `u ≥` the sent `u` (the echo). No echo after
  ~2 min ⇒ shown as *not accepted yet* (keeps listening; the owner may be offline). There is no explicit NACK:
  a rejected entry simply never echoes.

Verified on Android (two emulators, 2026-10-16, `spikes/showcase-android/evidence/n1-*`): wearer entries and deletes
reach the follower over relays and over BLE with the follower offline; writer entry accepted (echo) in < 5 s over
relays, ≈ 0.1 s over BLE, and after 3 min when the wearer's relays were off (*not accepted yet* → *accepted*).

## Bluetooth link

The rules every app follows on the Bluetooth link (they refine the OGS BLE draft's B§4.1 and B§6; the messages,
framing header and limits are in [docs/07](../../docs/07-bluetooth-followers.md)). Pinned by
[ble/link-rules.json](ble/link-rules.json) (Android `BleLinkRulesTest` + `NearbyLinkRulesTest`, Mac
`BleLinkRulesTests`) and [ble/default-mtu.json](ble/default-mtu.json) (a Mac follower ↔ Android wearer at ATT MTU 23,
plain and long write).

- **Frames**: every frame fits one ATT Write Request or notification: at most `min(ATT_MTU − 3, 512)` bytes, the
  6-byte header included. CoreBluetooth's ATT MTU is its `.withoutResponse` write length + 3, never the
  `.withResponse` length (always 512, which makes the stack send a long write).
- **Long writes**: the wearer still accepts a long (Prepare / Execute) write on RX from any central: parts in offset
  order, at most 512 bytes in all, each echoed in the Prepare Write Response, then judged as one frame on Execute Write
  (same limits as a plain write; out of order or over 512 bytes = refused and the central dropped). Each central has
  at most one such queue (≤ 512 bytes); it is dropped by an Execute Write that cancels, by the central disconnecting,
  and **30 s after its last part** without an Execute Write, like a reassembly buffer.
- **The backlog** (after each `HELLO`), in this order: the roster; the settings, the source status, the pump and the last
  alert; the treatments; the newest live event; the hours, the latest `created_at` first; the gift wraps. What an alert
  depends on comes before the glucose, so a follower with its own rules knows of the carbs when it hears of the low, and
  the glucose of now before older glucose, also when the live event has no reading ("Sensor life"), as over the relays
  (*Relay rules*).
- **A wearer's iPhone** can't end a link (Core Bluetooth has no call for it) and hears that a device is gone only of one that
  listened. Where these rules drop a central it refuses all of that central's writes and sends it nothing more, until it is
  gone; one that wrote and never listened is forgotten after 60 s, so that it doesn't count among the 8.
- **What waits**: a follower's request, and entries nobody took yet, are written to its wearer's phone once that proved itself,
  so that asking and adding work without internet. Sent again they change nothing there.
- **Which owner**: a follower writes nothing but `HELLO` until the phone's `INFO` proves it is its wearer's. Once the
  follower knows `sid`, `m` is checked first: only `m` over one of its **last 4** `HELLO` nonces makes the phone its
  wearer's (a recorded `INFO` answers an older nonce; a pairing `i` is public, so a copied `i` never proves anything),
  and an `i` naming another identity still makes it another wearer's. Before `sid` (request pending), `i` = the
  stream's `I` is its wearer's, another `i` is another wearer's, and no `i` is unknown: receive, but don't write.
- **Leaving a phone**: a phone proved to be another wearer's is left and avoided for **10 minutes**, and the scan goes
  on (that phone only, by its connection id: never the one connected since). While joining, a phone with nothing to
  pair with is left for **5 s** (it may open *Pair nearby* in a moment).

## Alerts — v2 addition, 2026-10-17 (investigation 15)

The wearer's app sends every glucose alert it fires or clears, so followers can alert at the same moment. Rules and
settings: [`spikes/alerts/SPEC.md`](../alerts/SPEC.md); report: [docs/15](../../../docs/15-alerts.md).

| Event | kind | signed by | tags | content (decrypted) |
|---|---|---|---|---|
| **alert** | 21079 (ephemeral) | `D` | `["gk", gk_n]`, exp now+1 h | `{"v":5,"type":"alert","id","k","state":"fire"\|"show"\|"clear"\|"answered","at","t","sgv","r","th","n","tr","esc"}` → `G_n` |

- `k` ∈ `very_low|low|high|very_high|extremely_high|falling_fast|rising_fast|no_data`; `id` is random per firing and a `clear`
  repeats it; `n` counts the episode's alerts; `tr` = treatments the headline acknowledges (0, 1, 2 = two or more:
  "Low glucose · eat more again"). A treatment-muted alert (after rapid insulin or carbs, falling back into range) is
  never sent. The wearer's alert notification actions (Mute / Relax, and Mute all) are per device and never sent: the events are
  what the rules decide without them, so followers keep alerting while the wearer has muted its phone (SPEC §2,
  2026-10-21).
- Sent at once on relays (LIVE lane, also when the upload interval batches readings) and over BLE (backlog key
  `alert`, before the treatments and `live`).
- Followers subscribe with `kinds: [21078, 21079]` in the live REQ, apply the live acceptance rules, dedupe by event
  id, drop `type ≠ "alert"` and anything with `at` older than 10 min.
- **`show`** (#195, [alerts SPEC §1 "Showing an alert"](../alerts/SPEC.md)): the episode's alert is on screen again
  without sound between its alerts: after a reading back in range for a moment it is out of range again, or the kind
  changed to a milder one of its side (very low → low). Same fields as `fire`, a new `id` (a later `clear` repeats it);
  followers show it silently unless their own Mute or Mute all quiets the side (Remind less doesn't space it: it isn't a
  ring). It never starts or carries an escalation.
- **No answer to a very low** (#39, [alerts SPEC §4](../alerts/SPEC.md)): a `fire` of `very_low` carries `esc` (minutes)
  once nobody answered it on the wearer's phone for `escalation.min` minutes (default 5): the repeat due then, or the
  newest firing sent again with the same `id` and a new `at`. Followers that take escalations show it through their own
  quiet states once; a copy with `esc` of a firing they already had is news, not a duplicate (Mac dedupe key
  `id|state|n|esc`). `answered` (`id` = the escalated firing, `k` = `very_low`) says it was answered there after all:
  followers show it again without the escalation and without sound.

## Sensor life — v2 addition, 2026-10-18 (round sensor-life)

The live event carries the owner's current sensor (unix s): `ss` = its start, `se` = its end (start + wear length;
the Libre 3 Plus says 15 days in its patch info; earlier when the sensor reported that it ended), `sw` = its warm-up's
end (start + the patch info's warm-up, 60 min). All three are left out when the owner knows no sensor. Juggluco as the
owner's source gives the start only (`sgv.json?sensor=Y`): end = start + 15 days, warm-up 60 min.

- Every reading's live event carries them. The newest reading corrected under its time (`t` again, another `sgv`) is sent
  live again; of two events about one `t` the newer `created_at` holds, whichever way and order they come. A new sensor has no readings for its warm-up, so the owner also publishes
  a **reading-less live event** `{"v":5,"ss","se","sw"}` (same kind, envelope and expiry, relays and Bluetooth)
  whenever its sensor info changes (the first sensor it knows after starting, a new sensor, one that ended early; a
  sensor removed is `{"v":5}`) and every chunk tick (5 min) while the sensor warms up: from `ss` until the first
  reading at or after `ss`, at most until 15 min past `sw`. Live events are ephemeral (relays don't keep them), so the tick is
  what a follower connecting during the warm-up gets. Android `PublishReadings` (`PublishReadingsTest`).
- Followers and the Mac take the sensor from the live event with the newest `created_at` (an older one from a backlog
  doesn't overwrite it); a live event without `se` clears what they knew. A reading-less event adds no reading.
  Pinned by [sync/sensor-life.json](sync/sensor-life.json) (ended early, removed, a new one warming up, its first
  reading, a late backlog copy of an old reading).
- They draw the value card's sensor badge, warm-up and countdown ring from it (docs/FEATURES.md, "Sensor life") and
  keep `no_data` quiet while the sensor has ended or warms up (spikes/alerts/SPEC.md §2).
- No serial on the wire (the start identifies the sensor). Chunks don't carry it; the BLE companion path relays the
  same live events.

## Settings — v2 addition, 2026-10-21 (round f28)

A follower (Android follower app, Mac) chooses where the settings it can mirror come from (*Settings from*: Default /
**Wearer** (default) / Custom; schema `follower.settingsFrom`). For *Wearer* the wearer's phone publishes its own
settings. Which ones: the rows of [`spikes/settings/settings.json`](../settings/settings.json) with `"mirror": true`,
under their `"wire"` key; everything else (sounds, like an alarm, the notification's Mute / Relax, Mute all, no data,
per-place windows and sensor time, the alerts main switch) is per device and never sent.

| Event | kind | signed by | tags | content (decrypted) |
|---|---|---|---|---|
| **settings** | 30078 (parameterized replaceable) | `D` | `["d", H("cgm2:settings:"+sid)]`, `["gk", gk_n]`, exp now+30 d | `{"v":5,"type":"settings","u":unix_s,"graph":{…},"alerts":{…}}` → `G_n`, NIP-44 from `D` |

- `u` = when the wearer last changed one of the mirrored settings (unix s; strictly increasing). `created_at` strictly
  increases per publish (replaceable events, see Relay rules).
- `graph`: Android's `GraphConfig` JSON keys and value forms — `veryLow`, `low`, `tight`, `high`, `veryHigh`,
  `extremelyHigh` (mg/dL ints), `defaultHours` (h), `slots` (the main, second and third metric, always
  three, `"KIND:windowS:dimmed,…"`, e.g. `"IOB:0:0,TIR:604800:0,TIR:2592000:1"`, `IOB` = the pump's active insulin, once at
  most; `""` = not chosen: by the pump, so a follower takes the wearer's pump as it arrives), `metricsCount` (`"0"` to `"3"`),
  `metricsSide` (`right` / `left`), `temporaryPlace` (`after` / `before`), `pumpStatus` (the statuses shown beside the glucose,
  comma-separated; insulin stopped always shows and is never in it), `ringRange` (`IN_RANGE` / `TIGHT`), `ringOrder` (the six bands
  comma-separated, `TIGHT,TARGET,HIGH,VERY_HIGH,VERY_LOW,LOW`), `ringMarks`, `side`, `columnCrown` (bools), `lines`
  (`"100,120"`), `gridHours` (h, 0 = off), `last` (bool: the last treatment beside the glucose), `lastRapidHours` and
  `lastCarbsHours` (h, by halves), plus `countdownHours` (the sensor countdown, h) and the *Trend arrow* page's
  three (#204, #295, #315, [contracts/trend](../trend/README.md)): `trendSame` (`auto` / `on` / `off`: the pump's or the
  sensor's app's own arrow and look; `auto` = on with a pump that sends its arrow), and under it the person's own `trend`
  (`quick` / `balanced` / `smooth` / `sensor`) and `arrowStyle` (`turning` / `stepped` / `stacked`). Each device works the
  trend out from the readings it has with them (the wire's `r` / `rate100` stay the sensor's own rate; whether the
  readings are a pump's a follower tells from the source status's `src`, #289). Settings › Pump's mirrored
  rows (docs/50 "Settings"): `pumpCorrections` (bool), `pumpWindow` (min: 15 / 30 / 60), `pumpModeNames` (a JSON object
  as text, `{"less":"Gym"}`), `iob` and `pumpLine` (bools: the active insulin graph and the pump status line under the
  graph), `pumpLineKinds` and `pumpBands` (the line's statuses and those that also shade the graph: state ids
  comma-separated; insulin stopped always does both and isn't sent), `reservoirFormat` and `batteryFormat` (`both` /
  `timeFirst` / `units` / `time`), `pumpScaleAuto` (bool) with `colourTimes`, `colourDays`, `colourExtra`, `tipTimes`,
  `tipDays`, `tipExtra` (numbers, the shape's scale: contracts/pump "The scale").
  The shape, the pump chosen (`source.pump`) and active insulin in the menu bar are each device's own.
- `alerts`: the [alerts SPEC §3](../alerts/SPEC.md) shape with only `alerts.<kind>.{on, mgdl|rate, repeatMin}` for the 7
  kinds other than `no_data`, `muteAfterInsulin`, `muteFallingHigh`, `muteRisingLow` (#193), `muteAfterCarbs`
  (`{on, min}`), `persistence` (`{lowMin, highMin, marginMgdl}`, #37) and `night` (`{on, from, to, alerts.<kind>.{on,
  mgdl|rate, repeatMin}}` for the same 7 kinds, #38).
- Values follow the schema's number formats (`numbers`); a receiver coerces anything out of spec to a valid value
  and takes a missing key as the default.
- **Published** by the wearer's phone on a change (debounced 3 s; only when the mirrored content changed), on a new
  epoch (rotation), at every start and weekly; also over BLE (backlog key `settings`, sent to a central that says
  HELLO) — so a follower in range without internet gets it too.
- **Followers**: `REQ {"kinds":[30078], "#d":[H("cgm2:settings:"+sid)], "authors": roster.devices}`. Accept iff the
  signature is valid, author ∈ `roster.devices`, `gk` is a known epoch, it decrypts, `d` matches, `v == 4` and
  `type == "settings"`; the **newest `u` wins** (an older or equal one is ignored). A follower that stops following
  forgets it (the next wearer's `u` may be older). Android `WearerSettings.received`, Mac `WearerSettings.received`.
- Privacy: followers already see the readings; the settings are encrypted to the group key like every other event.

## Source status — v3 addition, 2026-12-02 (#265)

**What a follower knew before** (sharing format 2): the readings (live events, hour chunks) and the sensor's life. Its
"last heard" was the newest reading's time, so a wearer's phone that was on and online while its source brought
nothing (LibreLinkUp empty, the sensor out of range, Bluetooth off) looked exactly like a phone that was off, offline
or out of battery, and the follower said *Their phone may be off, offline or out of battery* for both. A parent
following a child at night needs the difference: a dead phone means calling or going there; a quiet source on a
working phone means the child's phone shows the problem too (and often its fix), or a wait (LibreView maintenance).

**What the wearer's phone sends** (one small encrypted event, the wearer's phone only):

| Event | kind | signed by | tags | content (decrypted) |
|---|---|---|---|---|
| **status** | 30078 (parameterized replaceable) | `D` | `["d", H("cgm2:status:"+sid)]`, `["gk", gk_n]`, exp now+7 d | `{"v":5,"type":"status","src":kind,"st":state,"sensor"?:family,"until"?:unix_s,"every":s}` → `G_n`, NIP-44 from `D` |

- `src`: where the wearer's phone gets the glucose, a [sources.json](../sources/sources.json) id a wearer shares from:
  `sensor` (Sukrara reads it), `phoneApp` (Juggluco on the phone), `nightscout`, `libreLinkUp`, `miniMed` (MiniMed
  Mobile's notification and / or CareLink, docs/51), `dexcomApp` (the Dexcom app's notification), `dexcomShare`
  (docs/56).
- `st`: how that source is doing, one of [sources/status.json](../sources/status.json) `states`: the online sources'
  [health](../sources/health.json) states (`live`, `late`, `connecting`, `noNewReadings`, `offline`, `unreachable`,
  `signedOut`, `rateLimited`, `actionNeeded`, `notShared`, `stopped`, `warmingUp`, `maintenance`) and the phone's own
  no-data reasons (`noReadings`, `bluetoothOff`, `twoApps`, `scanNeeded`, `pairAgain`, `needsThem`, `ended`,
  `noSensor`, `monitoringStopped`, `clockBehind`, `appMissing`, `appUnreachable`, `appRefused`; MiniMed's
  `notificationAccess`, `pumpOutOfRange`, `pumpAppQuiet`, `pumpAppChanged`; the Dexcom app's `dexcomAccess`,
  `dexcomMissing`, `dexcomQuiet`, `dexcomChanged`). Which wearer state
  gives which: status.json `wearer` (Android `WearerStatus`, `WearerStatusTest`).
- `sensor`: the sensor family when the phone reads the sensor itself (`src` `sensor`: `libre3`, `dexcom-g7`,
  `dexcom-g6`, `accu-chek-smartguide`, `aidex-x`, the reading ids of sources.json). Left out when the source doesn't
  say it (LibreLinkUp, Nightscout, Juggluco, the Dexcom app, Dexcom Share). Never a serial: the family is all a follower shows.
- `until`: LibreView's maintenance end, with `st` `maintenance`, when Abbott's status page gives one.
- `every`: the most seconds until the phone's next sign of life (its next status or reading): 300, or the
  *Upload interval* when longer (60–3600; a receiver clamps it, missing = 300).

**When**: at every start and on a new epoch (rotation), at once (debounced 3 s) when `src`, `st`, `sensor` or `until`
change, and as a **heartbeat** at the 5-minute chunk tick whenever neither a status nor a reading newer than `every`
went out (a working source's readings already prove the phone is alive, so a heartbeat costs nothing while readings
flow: one ~0.4 kB event per 5 min only while they don't). `created_at` strictly increases per publish (replaceable
event). Relays keep only the newest, so a follower that connects (a Mac waking at night) gets it at once. Over
Bluetooth it is pushed like any event and rides in the backlog (its `d` slot); with *Over the internet* off it goes
over Bluetooth only. Not sent: battery, the phone's model, the source's account or address, the sensor's serial.
Followers already see the glucose; this only says where it stopped.

**Followers** (Android `StreamFollower` / `FollowerEngine`, Mac `FollowerSession` / `FollowerRuntime`):
- `REQ {"kinds":[30078], "#d":[H("cgm2:settings:"+sid), H("cgm2:status:"+sid)], "authors": roster.devices}` (the
  settings subscription). Accept iff the signature is valid, author ∈ `roster.devices`, `gk` is a known epoch, it
  decrypts, `d` matches, `v == 4`, `type == "status"`; `created_at` later than now + 300 s is `rejected:status-in-future`
  (a clock ahead would keep a dead phone "connected"); the newest `created_at` wins (`ignored:status-older`). Unknown
  `src`, `st` or `sensor` values are kept and shown as unknown (so MiniMed's, #216, and Dexcom's, docs/56, came with no version change).
  Pinned by [sync/source-status.json](sync/source-status.json).
- **Heard** = the newest of the newest reading's `t` and the newest status's `created_at` (never later than now),
  persisted. **Connected** = heard within `2 × every + 120` s (12 min at 300): status.json `connected`.
- The follower's no-data reason (once the card hides the value at 20 min, or before a first reading), its no-data
  alert's headline and Settings' following rows say which side it is: status.json `words` (en + es, every app's
  tests read them). Not connected: *No readings from their phone* (*Last heard 9:50. Their phone may be off, offline or
  out of battery.*); connected with a source problem: *No readings from LibreLinkUp* (*It answers, but has nothing new.
  Their phone is connected: last heard 10:12.*); connected and the source fine: *Readings aren't arriving*.

## Pump — v4 addition, 2026-12-14 (docs/54 P1)

**Why**: followers are the gap every pump vendor leaves (CareLink Connect logs out at night, Omnipod 5 has no
follower), and a parent wants the same pump card the wearer sees ([docs/50](../../docs/50-pump-users.md#followers-and-the-protocol-in-the-first-implementation)).
The wearer's phone shares what its pump hub reads ([contracts/pump](../pump/README.md) "The hub": the chosen
source's status and series), so a follower runs the same hub, the same rules and the same renderer on the same data.
Only the first Sukrara to get the data shares it (a follower never republishes). Not sent: serials, the pump's
settings, the source's account. Shapes follow the OGS proposal ([docs/53](../../docs/53-more-pumps.md) §5.3) with
the hub's own rows: an interval keeps its rate (the floor line) where a 5-minute state row would lose it.

| Event | kind | signed by | tags | content (decrypted) |
|---|---|---|---|---|
| **pump** | 30078 (parameterized replaceable) | `D` | `["d", H("cgm2:pump:"+sid)]`, `["gk", gk_n]`, exp now+7 d | below → `G_n`, NIP-44 from `D` |

```json
{"v":5,"type":"pump",
 "src":{"id":"minimed","rank":"online","every":300,"delay":90,"caps":["iob","max","bolus"]},
 "model":"minimed_780g","algo":"pump","t":1792086400,
 "auto":{"st":"automatic","name":"SmartGuard","since":1792000000,"t":1792086400},
 "dlv":{"k":"automated","uh":null,"t":1792086400},
 "iob":{"u":1.35,"counts":"bolus","t":1792086400},
 "ins":{"u":112,"t":1792086100},"bat":{"pct":80,"chg":false,"t":1792086100},"ctl":{"pct":46,"t":1792086400},
 "bolus":{"ph":"delivering","u":2.1,"of":6,"est":true,"t":1792086380},
 "max":3,"usual":0.8,"peak":4.2,
 "rows":{"dose":[[1792082100,0.05,0],[1792082400,0.1,0]],"mode":[…],"part":[…]}}
```

- `src`: the wearer's source as its hub knows it ([model.json](../pump/model.json) `PumpSourceInfo`): `id` (a
  contracts/sources id, `synthetic` in debug builds), `rank` (`rank` ids), `every` / `delay` (its cadence and how late
  it arrives, s), `bw` (the automatic boluses' own window, min: Control-IQ's 60), `caps` (what it can say: `rate` live
  basal rate, `split` tells automatic boluses from auto basal, `iob`, `minus`, `max`, `bolus` a live bolus). A follower
  strikes the pump by this cadence from `t`, apart from glucose: the same moment the wearer's card does.
- The status ([model.json](../pump/model.json) `PumpStatus`, each part with its own `t`): `model` (the family, never
  a serial), `algo` (where the algorithm runs), `t` (the source's last contact), `auto` {`st`, `name` (the vendor's
  word), `since`, `t`}, `dlv` (what the basal does now) {`k`, `why`, **`uh` = the reported basal rate, u/h** (null for
  a source that sends only doses), `until`, `t`}, `iob` (**active insulin**) {`u`, `counts` (`bolus` / `net` /
  `delivered`), `t`}, `ins` {`u`, `min` (a floor: Omnipod's "> 50u"), `t`}, `bat` / `ctl` {`pct`, `chg`, `t`},
  `bolus` {`ph`, `u` delivered, `of` programmed, `xu` / `xm` the extended part, `est`, `end`, `ended`, `meal`, `t`},
  `unc` (true: the pump may not have delivered), `alarm` {`k`, `code`, `t`, `clr`}.
- `max` (the pump's maximum basal, u/h, where the source sends it), **`usual`** (her usual, u/h, as the wearer's
  Sukrara works it out from 7 days; absent under a day of data) and `peak` (her typical peak, u): a follower who joined
  today lacks the week behind them, so it takes them as sent and draws the same shape.
- `rows`: what the card needs now, in the chunk rows' shapes (below): `dose` and `ivl` of the last 75 min (the rate's
  longest window and holding's 15 min), `mode` the modes running then (or ended in those 75 min), `part` each kind's
  newest session, `alarm` every alarm open now and those that ended in those 75 min (the newest event is the whole
  truth of now: an alarm it doesn't list as open is over; a follower's pump alarms, [alerts SPEC](../alerts/SPEC.md)
  §8). With them a
  follower works out the rate, holding and the slots with its own (mirrored) settings, before any chunk arrives.
- `{"v":5,"type":"pump"}` (no `src`): the wearer has no pump source any more; followers drop the pump card (its rows
  stay in their history).
- Every enum id is [model.json](../pump/model.json)'s. A receiver reads an id it doesn't know as `unknown` where the
  enum has one (`algo`, `auto.st`, `dlv.k`) and drops the row otherwise (a mode, part or alarm of a kind it doesn't
  know); unknown keys are ignored. Numbers: units and rates ≥ 0 (active insulin may be negative where `caps` has
  `minus`), every time an integer unix s.

**Pump rows in the hour chunk**: `"p":{"iob":[[t,u],…],"dose":[[t,u,b],…],"ivl":[…],"mode":[…],"part":[…],"alarm":[…]}`,
the hub's rows of that hour (absolute unix s; an empty list is left out):
- `iob`: the active-insulin series `[t, u]`; `dose`: automatic doses `[t, u, b]` (`b` 1 = an automatic bolus, 0 auto
  basal); a row belongs to the hour of its `t`.
- `ivl`: basal intervals `{"k","start","end"?,"exp"?,"uh"?,"pct"?,"u"?,"why"?}`; `mode`: `{"id","k","name"?,
  "target"?,"pct"?,"start","exp"?,"end"?,"by"}`; `part`: sessions `{"k","look"?,"type"?,"life"?,"start","by"}`; each
  belongs to the hour of its `start` (an interval or mode that ends later puts that hour's chunk out again);
  `alarm`: `{"k","code"?,"t","clr"?}` by `t`. A row timed after now (a mode set ahead on Nightscout) waits for its
  time: a chunk with a row in the follower's future is refused whole (*Acceptance rules*), its readings too.
- `p` is there whenever the wearer had a pump source when the chunk went out, so a chunk is the whole truth of its
  hour: a follower replaces the hour's rows it held (parts are never removed). An hour with pump rows and no reading is
  still a chunk (`"r":[]`). So history requests, the backfill and the Bluetooth backlog carry the pump with no new
  mechanism.

**When**: the pump event at once (debounced 3 s) when its content changes (a new status, a slot, a mode), at every
start and on a new epoch (rotation); `created_at` strictly increases per publish. Relays keep only the newest; over
Bluetooth it is pushed like any event and rides in the backlog (its `d` slot). Chunks as for readings (the current
hour at most every *Upload interval*).

**Followers** (Android `StreamFollower` / `FollowerEngine` / `FollowerPump`, Mac `FollowerSession` /
`FollowerRuntime`):
- Subscribe with the settings and status (`#d` adds `H("cgm2:pump:"+sid)`). Accept iff the signature is valid, author
  ∈ `roster.devices`, `gk` is a known epoch, it decrypts, `d` matches, `v == 4`, `type == "pump"`; `created_at` later
  than now + 300 s is `rejected:pump-in-future`; the newest `created_at` wins (`ignored:pump-older`). Pinned by
  [sync/pump.json](sync/pump.json).
- The follower's pump hub gets one source, `sukrara` (rank `sukrara`), with the wearer's `src` (model, algorithm,
  caps, cadence); each pump event is one update (the status replaced, its `rows` upserted) and each chunk's `p` one
  update covering its hour. It stores them like any source ([contracts/pump](../pump/README.md) "The stores") and
  keeps the newest event across restarts; a change of whose glucose forgets them.
- A pump whose `src.id` can't be known to be the wearer's (`medtrum`, an account that follows someone:
  [sources.json](../sources/sources.json) `relayed`) is taken as `{"v":5,"type":"pump"}`: a wearer on an older version
  may send one. The wearer's phone never sends it, and says *no pump* at its start when it has such a source.
- The card is the wearer's: the same renderer, struck by the pump's own age; the mirrored *Settings › Pump* rows
  ([Settings](#settings--v2-addition-2026-10-21-round-f28)) apply with *Settings from: Wearer*.
- **Pump alarms** (docs/54 P2, [alerts SPEC](../alerts/SPEC.md) §8): the follower reads them from the newest pump
  event (its open `alarm` rows and the status's `alarm`, judged old by `src` from `t`), never from the `alert` event:
  the pump event is replaceable (a follower that connects later still learns of an alarm that is going on; an `alert`
  event is ephemeral and ignored after 10 min) and carries the pump's own time, so old pump data is judged as the card
  strikes it. The wearer's phone sends them and never rings them; each follower's own settings decide what sounds.

## Version notice — frozen, 2026-11-23 (#262)

Sharing is one-way: a wearer whose Sukrara is older than a follower's would never learn it (its followers rarely
write, and it can't read their newer messages), so the older side tells nobody to update. The newer side tells it, in
one message whose shape **never changes in any version** (THE VERSION RULE,
[docs/48](../../docs/48-release-versioning.md#when-versions-differ)): every version reads its `v`.

| Event | kind | signed by | tags | content (decrypted) |
|---|---|---|---|---|
| **version** | rumor kind 30500 in NIP-59 gift wrap (1059) to `I` | seal by `F` (or a one-time key, below) | `["p", I]`, `["expiration", now + 7 d]` | `{"v":5,"type":"version"}`: the sender's version, nothing else |

- **A follower** whose wearer's app is the one to update (Acceptance rules, *Another version*) sends it once a run as
  soon as it knows, then at most daily while it lasts (Android `FollowerEngine.tellVersion`, Mac `FollowerRuntime.tellVersion`).
- **Someone opening an invite** of an older invite `v` (from the link's own identity) sends it from a one-time key:
  nothing of theirs exists before *Follow* (Android `FollowerEngine.lookUp`, Mac `lookUpInvite`). The same for a
  *Pair nearby* offer whose INFO `v` is older, once a search, to its `i` over its `relays` (Android
  `FollowerEngine.tellNearby`, Mac `FollowerRuntime.tellNearby`).
- **The wearer** reads it like any gift wrap to `I`: of its own `v` it only ends an earlier mismatch of that sender; of
  another `v` it is a message of another version (Another version, above): a follower's row and, when the sender's is
  newer, the update notice on Settings › Sharing and home's banner; from someone not following, the notice while an
  invite is open. A wrap of another version is **not marked as handled**, so it is read again at every start while
  the relays keep it and the notice survives a restart; the follower's daily resend covers a longer one.
- Quiet: no notification, no alert; it ends by itself at that sender's first readable message.

## Leave — v2 addition, 2026-11-18 (#213)

A follower that stops following tells the wearer, so the wearer's list, its escalation note and its notification say
who still follows. The message must survive a follower that leaves offline or uninstalls soon after, a wearer's phone
that is off for days and relays that drop events. Pinned by [sync/leave.json](sync/leave.json) (Android
`LeaveFixtureTest` + `LeaveWearerTest`, Mac `LeaveFixtureTests`); design and sources: [docs/44 Appendix G](../../docs/44-external-sources.md#appendix-g-switching-sources-with-a-sukrara-link-journey-review-2026-11-18).

| Event | kind | signed by | tags | content (decrypted) |
|---|---|---|---|---|
| **leave** | rumor kind 30500 in NIP-59 gift wrap (1059) to `I` | seal by `F` | `["p", I]`, `["expiration", now + 365 d]` | `{"v":5,"type":"leave"}` |

**Follower** (Android and Mac):
- *Stop following* sends `leave` while the follower is approved or its request waits (status `requested` or `active`);
  *Cancel* on a waiting request is the same. Nothing is sent for a follow that already ended (declined, invite used,
  expired, removed), for *Different code* in a nearby pairing (the phone that answered isn't the wearer's), or when
  the follower key can't be read.
- The wrap is made **before** `F` and the stream are deleted: sealed by `F`, rumor `created_at` = now, absolute
  expiration now + 365 d. Then `F`, the read keys and the wearer's data are deleted as before.
- **Leave outbox**: the signed wrap (never `F`), the stream's relays and the wearer's name are saved on the device
  (Android: a plain store; Mac: `leave-outbox.json` in Application Support; nothing secret: the wrap is encrypted and
  signed by a one-time key). It is sent at once to every relay of the stream and, when the wearer's phone is connected
  over Bluetooth and proved it's the wearer's ([Bluetooth link](#bluetooth-link)), over Bluetooth. It is sent again
  to every relay of the stream that doesn't keep it yet at each start, whenever the network comes back, and
  (Android) from a WorkManager job that waits for a network, until **2 relays** of the stream keep it (every one when
  the stream lists fewer), or it expired. Then it is dropped. A relay keeps it when its answer on the connection the
  leave went out on says so ([Relay answers](#relay-answers-2026-11-19-213): `OK true` with or without a message such
  as `duplicate:`, or `OK false` with `duplicate:`), counted once per relay (`wss://nos.lol/` and `wss://nos.lol` are
  one; `wss://nos.lol:4848` another). The stream's relays are its valid ones
  ([Relay rules](#relay-rules-learned-while-testing-2026-10-16)); a debug build pointed at a local test relay sends
  there instead, and that relay stands in for all of them. A relay asking for NIP-42 AUTH gets a throwaway key's,
  then the leave again.
- **Told**: once one relay of the stream keeps it or the wearer's phone took it over Bluetooth (the write response).
  Until then the follower says *<wearer> hasn't been told yet* and that it happens once the device is online
  (Android: a silent notification; Mac: Settings › Following and Source).
- A leave is final for that follower key: every join makes a new `F`, so coming back takes a new invite or *Pair
  nearby* and the wearer's Allow, as the first time.

**Wearer** (Android): the inbox handles a `leave` like any wrap to `I` (verified, once, marked handled only once its
handling is saved; the relays send it again at each start for as long as they keep it). The sender is the seal's
signer `F`:
- **An active follower**: it is marked **left** at `min(now, max(since, rumor created_at))` (when it left, not when the
  wearer heard: a phone off for days still shows the day), taken out of the writers and Nearby devices, its pending
  control events dropped, then a **rotation** as for Remove, without a `revoked` notice (nobody reads it): new epoch,
  keys to the other followers, roster, backup (its entry gets `"left": true`), the last 24 h, the treatment log and the
  settings again. The wearer gets the notification *<name> stopped following you*, and the followers list shows it
  under *Past followers* with *Left <date>*.
- **A waiting request** from `F`: withdrawn. The request and its notification go; its invite stays used.
- **Anyone else** (an unknown key, a follower removed or already left): nothing. A request from a key that left is
  ignored too: a leave is final, so a leave the relays still keep (a year; the wearer forgets handled wraps after
  14 days) can never undo a later approval, and no rule compares two phones' clocks.
- The escalation note (*Alerts lately*) says *your followers were told* only while sharing runs with at least one
  active follower; otherwise *no follower to tell*.

**Security**: only `F` can seal its leave (NIP-59: the seal's signer is the sender), and only `I` can read it (NIP-44
v2 to `I`). A copy replayed later changes nothing (a left key stays left). A relay can drop or delay it but not forge,
alter or redirect it: hence two relays, Bluetooth and the retries. A stranger's leave is from another key and is
ignored.

**Not covered**: a follower that uninstalls while offline before any relay or the wearer's phone took the leave. Only
silence can tell then: a per-follower *last seen* (later).

## Invite link / QR
## Invite link / QR

Since Sukrara 0.11 the invite is the **v3 short link** of [PROTOCOL-identity](PROTOCOL-identity.md#short-invites-v3):
`https://sukrara.mauri.app/join#<base64url(I.pub[0:8] ‖ secret[16])>`, 63 characters, QR version 5. The secret's
base64url is the request token `t`. Expiry, relays and the wearer's profile are in the invite gift wrap, so the
follower sees who is inviting before asking.

**Single use, no code (0.11.4).** The link is a bearer token: whoever holds it can ask. So:
- The **first** valid request the owner's phone receives **claims** the invite ("first" = first received;
  `created_at` can be backdated, so it isn't used). Later requests on it are not queued: each gets an
  `invite-used` notice, and the claimed request counts them (`others`), so the owner's dialog warns "another phone
  also tried this invite".
- The owner still taps **Allow** (no code): the follower's name and picture are self-asserted, and approving sends the
  last 24 h at once, which "Remove" can't take back. The owner's own label for the invite ("who is it for?", stored
  only on the owner's phone and in the owner backup) is shown next to the requester's name.
- **Deny** sends `declined`. Approving or denying marks the invite done; it stays until it expires (24 h) so late
  requesters still get `invite-used`.
- **Unanswered until it expires**: the owner never allows a request on an expired invite (or nearby offer), and
  nothing is sent to say so. The follower keeps the invite's expiry `x` from when it joined and stops waiting at it,
  with a local status (*expired*) and a way to join with a new invite; it never sends the request again (#181).
- A leak before the intended follower uses the link lets someone ask in their place with any name and picture.
  Protection: the single claim, the `invite-used` notice to the real follower (who then tells the owner), and the
  owner's Allow. When others tried the invite (`others` > 0) the owner types the follower's **match code** =
  `int(sha256(F.pub_hex + token)) mod 10000`, zero-padded to 4 digits, shown on the follower's screen (phone or Mac,
  a secondary line: "If Ana asks for a code: 4821"), before Allow. With `others` = 0 the owner sees no code at all.

## Nearby pairing

*Pair nearby* (BLE INFO `pair`, 10 minutes) reaches every phone in range, and anyone can advertise an offer with any
name and picture. So both phones check each other with a **numeric comparison** (as Bluetooth LE Secure Connections
pairing and Quick Share do): each side commits to a random nonce before it sees the other's, both derive the same
6-digit **pairing code**, and each person confirms on their own phone that the two screens show the same code. A
phone in the middle (posing as the wearer to the follower and as the follower to the wearer) has to fix its nonce on
each side before it learns the other side's, so the two codes it causes match with probability 10⁻⁶ per attempt.

- **Offer** (wearer): opening *Pair nearby* makes a single-use invite token `t` and a fresh 32-byte nonce `nb`
  (lowercase hex), kept only in memory and in the claimed request. While open, `INFO` carries `"i":I, "relays":[…],
  "pair":{"t":t, "x":expiry, "profile":{…}, "c":C(nb)}` with `C(nb)` = lowercase hex SHA-256 of
  `"cgm2:pair-c:" + nb` (64 hex). Every follower sees the same `c`; `nb` is revealed only to the request that claims the
  invite.
- **Listing** (follower): an offer is listed only with a valid `t`, a 64-hex `c`, and `now < x ≤ now + 600 + 120` (the
  10 minutes plus clock skew: an offer that claims to last longer is ignored, so a fake one can't stay listed).
- **Request** (follower): joining makes `F` and a fresh 32-byte nonce `na` *after* reading the offer, keeps `(t, c,
  na)` and sends the access request with `"n":na` (over Bluetooth and the relays, as any request).
- **Claim** (wearer): the first request with `t` and a 64-hex `n` claims the invite (single claim as for links; a
  nearby request without `n` claims nothing). The wearer computes the code and sends the **pairing nonce** `pair`
  `{"n":nb}` to that `F` at once (gift wrap, relays and Bluetooth). Later requests get `invite-used`; a repeated
  request from the claiming `F` changes nothing.
- **Code** = `int(SHA-256("cgm2:pair-code:" + I + ":" + F + ":" + t + ":" + na + ":" + nb)) mod 1000000`, zero-padded
  to 6 digits (`I`, `F` = x-only public keys, lowercase hex), shown as `482 913` and read digit by digit by TalkBack /
  VoiceOver.
- **Follower** on `pair` (sealed by `I`, while `requested` and joined nearby, no code yet): `C(nb)` must equal the
  offer's `c` (else `rejected:pair-commit`: not the phone that made the offer); then `accepted:pair` and the code is
  shown with *Same code on <wearer>'s phone?* A key delivery that arrives **before the person confirmed** is held, not
  used (`ignored:unconfirmed`): nothing from the stream is read until the person confirms. Confirming applies the held
  key (`accepted:key`) or lets the next one in; *Different code* ends the follow (the key `F` is discarded, nothing is
  sent). `declined` and `invite-used` apply as for links.
- **Wearer** shows the same code in the request (*Allow only if <name>'s phone shows this code*) and Allow sends the key
  as for a link; nearby requests are never allowed from the notification (the code must be compared).
- **Another version** ([docs/48](../../docs/48-release-versioning.md#when-versions-differ)): INFO's `v`, `i` and `pair`
  never move (formats.json `info`). A follower lists an offer whose `v` isn't its own by who offers (`i`, and the
  profile when it still reads it) and says which side updates; it never joins it, and when the INFO's `v` is older it
  sends the [version notice](#version-notice--frozen-2026-11-23-262).
- Vectors: [ble/nearby-pairing.json](ble/nearby-pairing.json) (commitment, code, offer expiry, the messages, and a
  follower sequence of real signed events), read by Android `NearbyPairingVectorsTest` and Mac
  `NearbyPairingVectorsTests`.
- A code derived only from the offer (`t`, `I`) wouldn't do: anyone in range sees the offer and can grind its own
  `(I', t')` to show the same few digits. The match code of [Invite link / QR](#invite-link--qr) stays for leaked
  links: there the token is secret and the request encrypted, so nobody can grind a key against it.

## Profiles

A name and a generated picture per person, so lists show faces instead of keys. **Never published**: they travel
only inside encrypted messages (invite wrap, access request, profile update, roster, owner backup). Self-asserted:
they help people recognise each other, they authenticate nothing (that's the pairing code's and match code's job).

```
profile = {"name": "Alex", "avatar": {"v": 1, "c": 0, "s": "cube", "a": 45, "n": 1497950029}}
```

- `name`: up to 40 characters.
- `avatar`: the numbers that draw the picture, never an image. **`v` is the renderer version.** Every app keeps the
  renderer of every version it ever shipped, so a picture made by an older build looks the same forever. An app that
  meets a newer `v` keeps and forwards the object unchanged and draws the fallback (grey `#78909C` square with the
  name's initial) until it is updated. Receivers ignore avatar objects over 512 bytes of JSON.
- **v1** (2026-10-17, Android `core/Avatar.kt`, Mac `Avatar.swift`; drawn in unit coordinates, y down, clipped to a
  circle by the UI):
  - `c` 0–7: linear gradient from colour A to B, `a` degrees (multiple of 15) from `0.5 − (cos a, sin a)/2` to
    `0.5 + (cos a, sin a)/2`. Pairs (ARGB): `1BB5C9→0B2E5E`, `C6F432→2E7D32`, `FF8A65→BF360C`, `BA68C8→4A148C`,
    `FFD54F→E65100`, `4FC3F7→01579B`, `F06292→880E4F`, `90A4AE→263238`.
  - `s` shape in white: `cube` (three faces, w = 0.22, alpha 235/170/110), `drop` (circle r = 0.2 at (0.5, 0.62) +
    triangle to (0.5, 0.2), alpha 220), `dots` (five circles from `sha256("sukrara/avatar/v1/dots:" + n)`: bytes
    4k…4k+3 → r = 0.08 + 0.12·b/255, x = 0.25 + 0.5·b/255, y = 0.25 + 0.5·b/255, alpha = 90 + ⌊110·b/255⌋;
    vectors in [identity/avatar-v1.json](identity/avatar-v1.json)), `rings` (4 concentric strokes, r = 0.09·i,
    width 0.03, alpha 60 + 40·i), `letter` (the name's first character, uppercased, bold system font at 0.5, alpha
    240, glyph box centred).
  - `n` seed 0 … 2³¹−1 (only `dots` uses it).
- **Wearer → followers**: the invite wrap and every roster carry `profile`; a change republishes the roster at once.
  A roster without a valid `profile` (missing, `null` or not an object) **keeps the last one**: profiles are replaced,
  never removed, so a name and picture a parent recognises don't vanish because one roster lacks them (an identity
  restored from a backup without a profile, an older build). They authenticate nothing, so keeping one is safe.
  Pinned by [sync/join-readings.json](sync/join-readings.json) (`roster-no-profile`, `expected.wearer`).
- **Follower → wearer**: the access request carries `profile`; a later change (Android *How you appear*, Mac
  Settings › Following › Edit…) is a `profile` rumor: kind 30500 `{"v":5,"type":"profile","profile":{name, avatar}}`
  sealed by `F`, wrapped to `I` (7 d), sent to the relays and over Bluetooth. A blank name keeps the previous one;
  the wearer applies it only from an approved follower.
- **Editing rules** (name trimmed and cut to 40, v1 numbers normalised: `c` mod 8, unknown shape → `cube`, `a` mod 360
  down to a multiple of 15, `n` & 0x7fffffff; "Turn the colours" = `a` + 45, `n` + 1) and the update body are pinned by
  [identity/profile-v1.json](identity/profile-v1.json), run by Android `ProfileFixtureTest` and Mac `-identityselftest`.

## Flows

**Share (follower joins)**
1. Owner taps *Share* → app makes a token, shows QR + share-sheet link.
2. Follower app (role "I follow someone") scans/opens it and fetches the invite wrap (reading only), then shows who is
   inviting (the wrap's `profile`) with *Follow* / *Cancel*; an opened link never asks by itself (another app can open
   a `sukrara:` link it made up). *Follow* generates `F`, sends an *access request* to `I` on the invite's relays,
   shows the match code as a secondary line (the owner asks for it only when `others` > 0), waits. The answer (key
   delivery, `declined`, `invite-used`) arrives on the open inbox subscription and moves it on at once, no reconnect.
   Android `FollowerEngine.lookUp` / `join`, Mac `FollowerRuntime.lookUp` / `join(invite:)`.
3. Owner app sees the request at once (its inbox subscription is open while sharing runs), shows "Mom's phone wants
   to see your glucose — Allow / Deny" with the owner's label for the invite and no code; the follower's match code is
   typed only when `others` > 0 (see [Invite link / QR](#invite-link--qr)).
4. Allow → owner sends the newest hour's chunk again and then a *key delivery* for the current epoch, records `F` in the
   follower list and the owner backup, and republishes the last 24 h of chunks (newest hour first, in time too: *Relay
   rules*) so the new follower gets a complete, fresh copy. The hour goes before the key because a follower asks for the
   hours the moment it has the key, and what the relays keep of this hour is as old as the wearer's *Upload interval*. To a
   follower without the key it is one more event it can't open yet: ignored, not remembered, no rekey request.
5. Follower decrypts the delivery, then: fetch roster → backfill chunks (`#c` + `authors = roster.devices`) → follow live.

**Missing history** (Sukrara, 2026-10-16): after a full backfill the follower checks the last 12 h. Hours without a
reading while the stream is live ⇒ backfill again after 90 s (the owner may still be pacing chunks out — a key
delivery jumps ahead of queued chunks), then a *history request* (≤ 1 per 30 min). The owner answers only for an
approved, non-revoked `F` and a rumor younger than 1 h, at most once per 10 min overall, by republishing its chunks for
hours ≥ `since` (capped at 24 h) under the current epoch on the relays (and BLE). Nothing is sent back privately: the
follower's open `#c` subscription picks the chunks up. Older followers/owners ignore the unknown `type`.

**Leave** (a follower stops following): see [Leave](#leave--v2-addition-2026-11-18-213).

**Revoke** (owner removes a follower)
1. New `G_{n+1}`; *key delivery* to every remaining follower; *revoked notice* to the removed one.
2. Publish roster with `epoch n+1`; update owner backup; switch publishing to `G_{n+1}`.
3. Republish the last 24 h of chunks under `n+1` (paced) so freshly delivered keys see recent history.
4. Followers keep older epochs' keys → their local history stays readable. A revoked follower keeps what it already
   has (no forward secrecy) but gets nothing new.

**Replace the identity** (the wearer's phone replaces `I` with a restored identity or a new one: Backup › Replace
this identity, confirmed first; followers must be invited again)
1. A restore first finds and reads the other identity's backup; nothing changes and nobody is told while that fails.
2. A *revoked notice* sealed by `I` to every active follower (30 d, as for Revoke), to the relays and over Bluetooth.
   It isn't kept for re-sending while `I` stays; the phone saves only who was told (so step 5 runs at the next start
   if the app closed before step 4).
3. Wait until a relay accepted (`OK true`) every notice, at most **15 s** (no wait with internet sharing off). The
   wearer can cancel meanwhile.
4. Replace: the new identity's events go out (a fresh one's roster and backup; a restored one's rotation, as in *Phone
   change*), and with them, first, the notices no relay accepted yet, again until one does. A follower approved
   during the wait is told then, without waiting. `I` publishes nothing more.
5. Cancelled, or cut short: `I` stays, and every follower told gets the current epoch's *key delivery* again with a
   rumor `created_at` after the notice's, which re-approves it (see Acceptance rules).
6. During an identity conflict nobody is told: the other app still shares as `I`, and its followers keep following it.

Followers take the notice like any revoked notice: they stop, say the wearer stopped sharing (exit: follow again with
a new invite) and arm no `no_data` alarm for the stream that won't come back. Pinned by
[sync/replace-identity.json](sync/replace-identity.json): the follower's side in `steps`, the wearer's (who is told,
when the identity is replaced, what goes out again) in `replace`.

**Phone change / reinstall** (seamless for followers)
1. New phone: *Restore* → Credential Manager returns the identity `nsec` from Proton Pass / Bitwarden / Google.
2. App fetches the *owner backup* → gets `sid`, all epochs, followers, relays.
3. Generates a new `D'`; rotates to `G_{n+1}` (the old phone knew `G_n`); key deliveries to all followers; roster
   with `devices:[D']`.
4. Followers see the new roster + key and continue; events from the old `D` are no longer accepted.

**Missed rotation**: a follower that sees an unknown `gk` sends a *rekey request*; the owner app answers with the
current key if `F` is still approved.

**Two apps as one identity** (e.g. the old phone still running after a restore): the owner app watches the rosters and
backups signed by `I` that come back from the relays. A newer roster naming other devices or under an epoch it doesn't
hold, or a newer backup listing epochs it doesn't hold (or missing its newest), is another app: it stops publishing
roster, backup, rotations and follower changes (readings and alerts go on) until the wearer retries
([sync/owner-conflict.json](sync/owner-conflict.json) `checks`). The retry first fetches the newest roster and backup
signed by `I` and decrypts the backup (it is encrypted to `I`): followers rank rosters and keys by epoch number, so
when the other app holds an epoch this app doesn't, the retry rotates to `max(own newest, every epoch in that backup)
+ 1`; when it holds one no readable backup names (its backup isn't on the relays, or no relay answered), to that
`+ 100` (a number it can't have reached). Otherwise roster and backup are republished. Either way their `created_at`
is past every event of the other app (`retries`; follower side: [sync/conflict-rotation.json](sync/conflict-rotation.json)).

**Lost identity key** (no backup): unrecoverable by design — followers must be re-invited. (Key-migration NIPs are
all unmerged as of 2026-10.)

## Acceptance rules (followers)

- Roster: author == `I`, under the `gk` of its own `epoch` (a roster whose `epoch` isn't its `gk`'s is rejected:
  `roster-epoch-mismatch`); the highest `(epoch, created_at)` wins, not the newest `created_at` alone. A key delivery
  for epoch n+1 outranks every roster of epoch ≤ n (its `devices` apply until roster n+1 arrives), so a late or
  refreshed roster from a replaced phone can't bring the old device back ([sync/rotation.json](sync/rotation.json)).
  An accepted roster without a valid `profile` keeps the wearer's last one ([Profiles](#profiles)).
- Data (live/chunk): author ∈ current `roster.devices`, `gk` matches a known epoch, decrypts, `v == 4`. A chunk's `c`
  must be `H("cgm2:glucose:"+sid)` and its `d` must be `H("cgm2:h:"+sid+":"+h)` for the payload's own hour `h`. A
  live reading, a chunk's hour, any reading in it or any pump row's `t` / `start` later than now + 300 s is rejected (`reading-in-future`; *now* is the time put right by what is heard, alerts/SPEC.md §1 "The clock behind"): the
  whole event, a live event's sensor fields (`ss`, `se`, `sw`) too, so a wearer clock that runs ahead can't end or
  replace the sensor ([sync/sensor-life.json](sync/sensor-life.json) `live-future-sensor`). Nothing is lost: the
  sensor state also rides on reading-less live events, which carry no `t`.
- Readings are shown as sent. The wire checks (the rules above and `sgv` 1–1000, else `invalid`) are the only checks
  a follower makes: no plausibility check, no jump check, no badge or rejection of its own. **The wearer is the source
  of truth**: plausibility is judged once, on the wearer's phone, where the sensor's own flags are (valid ranges, LO /
  HI, quality errors that give no value), and a follower must never show something different from the wearer's card.
  The usual "absurd jump" is a fast real low or a compression low, which can't be told apart live (investigation 33),
  so a follower-only mark would land on real lows. If a mark is ever wanted it belongs on the wearer (driver or
  renderer), so every surface shows it. Pinned by [sync/join-readings.json](sync/join-readings.json): a 1-minute jump
  from 80 to 300 is accepted unchanged.
- Unknown `gk`: a rekey request only when the event is signed by `I` or a roster device (≤ 1 per `gk` per 5 min), so a
  stranger can't make followers send them, and only when its `created_at` is newer than the newest key delivery's
  rumor (an older event is a backfill of hours from before the follower's latest key, not a missed rotation). Its
  `have` is the `gk` of the newest epoch the follower holds (the OGS vectors' `rekey-request`). The event isn't
  remembered as seen: it is read once the key arrives.
- Author not (yet) in the roster: rejected but not remembered as seen — the roster that adds it (a new phone, a new
  writer) may arrive later, and the event is judged again when a relay or Bluetooth delivers it again.
- Revoked notice vs key delivery: both live 30 d on relays and come back in any order after a restart, so they are
  ordered by their rumor `created_at`, not by arrival. A revoked notice older than the newest key delivery is ignored;
  a key delivery newer than the revoked notice re-approves the follower (the wearer invited the same `F` again), even
  when it carries a key the follower already holds. A follower must persist both times
  ([sync/revoke-reapprove.json](sync/revoke-reapprove.json)).
- Another version (THE VERSION RULE, [docs/48](../../docs/48-release-versioning.md#when-versions-differ)): a payload
  whose `v` is a whole number other than the one this app reads, found once the event passed its signature, epoch,
  author and decryption (so a stranger can't cause it), is rejected as `version`, and the follower keeps which app to
  update: this one when the `v` is newer, else the wearer's. **The message the wearer's phone sent last decides**, not
  the one that arrived last: by its `created_at` (a gift wrap's rumor's; never later than now), and after a restart
  against the newest live event or status read before it. One of an older `v` counts only when sent in the last 2 h
  (twice the longest *Upload interval*), so what the relays bring back from before the wearer's update says nothing, and
  neither does a writer's entry (#408). It isn't persisted. The app shows it as the no-data reason, over the last value
  too ([sync/other-version.json](sync/other-version.json)). The wearer the same for a follower's messages: a gift wrap to
  the identity (request, profile, rekey, history, leave), a writer's entry, or a Bluetooth HELLO whose proof names an
  active follower, of another `v`, changes nothing and marks that follower's row (newer: this phone updates); the
  follower's next readable message clears it.
- Key delivery: sealed by `I`, and its `sid` equal to the one already known (if any).
- Settings: author ∈ `roster.devices`, known `gk`, decrypts, `d == H("cgm2:settings:"+sid)`, `type == "settings"`,
  newest `u` wins ([Settings](#settings--v2-addition-2026-10-21-round-f28)).
- Status: author ∈ `roster.devices`, known `gk`, decrypts, `d == H("cgm2:status:"+sid)`, `type == "status"`, not
  more than 300 s in the future, newest `created_at` wins ([Source status](#source-status--v3-addition-2026-12-02-265)).
- Pump: author ∈ `roster.devices`, known `gk`, decrypts, `d == H("cgm2:pump:"+sid)`, `type == "pump"`, not more than
  300 s in the future, newest `created_at` wins ([Pump](#pump--v4-addition-2026-12-14-docs54-p1)).
- Treatments: see [Treatments](#treatments-insulin--carbs--notes--v2-addition-2026-10-16) (writer scope).
- Never trust a reading because of *where* it came from inside the app — each stored reading records `via`
  (`relay:<host>`), and the follower DB is separate from the owner role's DB.
- Cross-checked: every follower sequence in [sync/](sync) and the [OGS vectors](ogs/ogs-draft1.json) (byte for byte,
  and their scenario) run through the independent Python reference follower (`poc/spec/reference`, OGS draft 1, frozen)
  with the rules above that it predates added in `tools/protocol/sync_crosscheck.py` (CI, `rules` job): the same
  verdict at every step, the same rekey `have` and the same final state as Android and the Mac.

## Backup to a password manager

Credential Manager **password** item (works with Proton Pass, Bitwarden, Google Password Manager, KeePassDX; no domain
needed; portable between managers by export/import):
`CreatePasswordRequest(id = "CGM Share · <npub I, short>", password = nsec(I))`. Restore = `GetPasswordOption`.
Optional for people who want it: NIP-49 `ncryptsec` (log_n 18, key_security 0x01) on a printable recovery sheet.
Passkeys (PRF) are **not** used: need a domain, Bitwarden Android doesn't return PRF, and passkeys can't yet move
from Proton Pass to Bitwarden (lock-in).
