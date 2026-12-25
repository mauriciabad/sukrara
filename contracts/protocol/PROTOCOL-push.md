# Push: waking a follower's iPhone — draft 1

A locked iPhone is only woken by Apple's push service (APNs), and Apple takes pushes for an app only from its developer.
So the wearer's phone gives a sealed message to a small relay ([`services/push`](../../services/push/README.md)), which
hands it to Apple. Push is a third way beside relays and Bluetooth: the same signed events of
[PROTOCOL-v2](PROTOCOL-v2.md), checked by the same rules. Why it is built so: docs/62.

**Status:** the relay speaks this. No app does yet; the parts marked *(apps)* may still change with the first one.
Held to the byte by [`push/vectors.json`](push/vectors.json): grant, sealed content, signature, and the payload the
iPhone gets.

All binary values are URL-safe base64 without padding, unless it says hex. Times are Unix seconds.

## Who holds what

| | Made by | Held by | For |
|---|---|---|---|
| Relay key | the relay's operator | relay (private), everybody (public: `GET`) | sealing grants |
| **Grant** `g` | the iPhone | the wearer's phone, which can't open it | names the iPhone and lets the wearer push to it |
| Grant's secret `s` | the iPhone | wearer's phone; inside the grant | signing each message |
| Content key `p` | the iPhone | iPhone and wearer's phone, never the relay | sealing the content |

One set per wearer and follower's iPhone.

## 1. The iPhone makes a grant

This JSON, sealed with HPKE (RFC 9180, base mode: X25519, HKDF-SHA256, **AES-128-GCM**; `info` =
`sukrara-push-grant-1`, no `aad`) to the relay's key. `g` = `enc | ciphertext | tag`.

```json
{"t":"<device token, hex>","e":"prod|dev","n":"<slot: 16 random bytes, hex>","s":"<secret: 32 random bytes>","x":<expiry>}
```

- `e`: `dev` for a build started from Xcode, else `prod`.
- `n` is chosen once per wearer and **kept when the grant is renewed**: limits, stops and the place of the notification
  on the iPhone go by it. After a stop, a new one.
- `x`: now + 30 days (the relay refuses more than 60). Renewed whenever the token changes, when the wearer asks
  (section 3), and once it is a week old: by the app when it opens **and by the extension when a push wakes it**, or a
  follower who never opens Sukrara would lose their alerts after 30 days.

On the iPhone: `HPKE.Ciphersuite(kem: .Curve25519_HKDF_SHA256, kdf: .HKDF_SHA256, aead: .AES_GCM_128)`.

**The relay's address** is a setting. `GET <address>` gives `key` and `app`. The key of our own relay is built into the
app. If `app` isn't this app's bundle id, that relay can't reach this iPhone: say so when the address is entered.

## 2. It gives it to the wearer *(apps)*

Rumor kind 30500 in a gift wrap to `I`, like the other messages of a follower; an older wearer ignores the type.

```json
{"v":5,"type":"push","gw":["https://push.sukrara.mauri.app/v1"],"g":"<grant>","s":"<secret>","p":"<content key>","x":<expiry>,"every":5}
```

- `gw`: at most 3 addresses, tried in order, all with the key `g` is sealed to. `https://` only, public hosts only (the
  host rules of PROTOCOL-v2 "Relay lists").
- `{"v":5,"type":"push","gw":[]}`: no more pushes. An iPhone that stops following also sends `c: "stop"` (below) with its
  newest grant, so that it doesn't depend on the wearer's phone.
- The wearer's phone keeps it with the follower and in the owner backup: a new phone goes on pushing.

## 3. The wearer's phone sends

`POST <address>`, JSON, at most 6 messages and 32 KB. More iPhones: more requests, at the same time.

```json
{"v":1,"m":[{"g":"<grant>","c":"ring|read|stop","i":"<new UUID, lower case>","at":<now>,"ttl":600,"d":"<sealed content>","h":"<signature>"}]}
```

- `h` = HMAC-SHA256 with `s` over `sukrara-push-1`, `c`, `i`, `at`, `ttl`, `d`, joined by line feeds.
- `d` = `nonce (12) | ciphertext | tag`: ChaCha20-Poly1305 with `p`, `aad` = `sukrara-push-1`, of a JSON array of signed
  events: the live event (21078) and, while an alert is up, its event (21079). At most 3,800 characters.
  **Every push carries both**: Apple keeps only the last push for an iPhone that is off, and a later reading must never
  swallow a *Very low*.
- `ttl`: how long Apple may keep trying, 0 to 3,600 s. `ring` 600, `read` 300.

| `c` | When | On the iPhone |
|---|---|---|
| `ring` | an alert sounds or repeats | sounds, Time Sensitive |
| `read` | every `every` minutes; at once on a new range or when an alert ends or is answered | no sound, screen stays off |
| `stop` | the follower no longer wants pushes from this wearer (`d` empty, `ttl` 0) | nothing |

### The answer

`{"v":1,"now":<the relay's time>,"r":["sent", …]}`, one per message, in order:

| `r` | Means | The sender |
|---|---|---|
| `sent` | Apple took it. **Not** that the iPhone got it: it may be off | done; a `ring` waits for its receipt (section 5) |
| `later` | Apple didn't take it in several tries over up to 10 s | sends again (below) |
| `limit` | too many for this iPhone (10 at once, then 6 `ring` or 4 `read` a minute) | sends again in 10 s |
| `clock` | `at` is more than 2 minutes off | takes the difference to `now` into account and sends again now |
| `used` | this `i` came already | nothing |
| `gone` | the app was deleted or its token is over | waits for a new grant (below) |
| `grant` | the grant is expired, stopped, for another relay, or the signature is wrong | waits for a new grant (below) |
| `broken` | Apple refuses the relay's key: the operator has to act | sends again in 1 minute |
| `bad` | not a valid message | nothing: a bug |
| `stopped` | the stop is in force | done |

- **A message sent again is a new message**: new `i`, new `at`. It may ring twice; the iPhone knows the event's id.
- **Sending again after `later`:** the next address in `gw` at once; when all have failed, after 2, 5 and 10 s, then every
  30 s, each up to a fifth longer or shorter by chance. Without internet, wait for the network instead.
- **No answer within 15 s, another status than 200, or something that isn't this JSON** (Cloudflare's own error page when
  the day's requests are used up) is `later`.
- **When it ends:** a `read` with any newer push that was `sent`. A `ring` only with its receipt, a newer `ring` that was `sent`,
  or the end of the alert, never with a `read`: that one makes no sound by itself.
- `gone` and `grant`: the wearer's phone asks for a new grant over PROTOCOL-v2, once per grant *(apps)*: rumor kind 30501
  to the follower, `{"v":5,"type":"push-renew"}`. Until it comes the pushes stay unsent, but one an hour still goes, in
  case the relay was wrong.
- A whole request refused: `{"v":1,"now":…,"error":"bad|version|size|path|method"}` with status 400, 413, 404 or 405.
- **"Not reached since 3:10"** *(apps)*: the time of the first push since the last good one that ended in anything but
  `sent`, or of a `ring` without a receipt after 60 s.

### `GET <address>`

`{"v":1,"now":…,"app":"app.mauri.sukrara","key":"<relay key>","used":31,"failed":0,"refused":false,"alone":false}`:
`used` = % of the host's requests for today (`null`: no limit), `failed` = pushes that ended `later` today, `refused` =
Apple refused the key in the last hour, `alone` = the shared memory for the limits doesn't answer.

## 4. What the iPhone gets

```json
{"aps":{"alert":{"title-loc-key":"push_ring_title","loc-key":"push_ring_body"},"sound":"push.caf","interruption-level":"time-sensitive","mutable-content":1},"d":"…"}
```

`read`: `push_read_title`, `push_read_body`, no sound, `"interruption-level":"passive"`. Headers: type `alert`, priority 10,
`apns-collapse-id` = `<n>.ring` or `<n>.read`: a push replaces the last one of its kind from the same wearer, and a reading never
replaces an alert.

The app must have, or the iPhone shows bare names: the four texts in its `Localizable.strings` in every language, and
`push.caf` in its bundle (under 30 s). They are what a person sees and hears **when the extension doesn't run**, so
`push_ring_*` must make sense alone (*Glucose alert · Open Sukrara*).

## 5. The iPhone's extension *(apps)*

- Opens `d` with each wearer's `p`, then the events go through PROTOCOL-v2's acceptance rules. What to ring is decided
  from the events, never from `aps`: the relay writes `aps`.
- If the keys can be read and none opens `d`: a wearer no longer followed. No sound, `passive`, and send `stop` again.
  If the keys can't be read (before the first unlock): leave the push as it came, so that it sounds.
- An alert this iPhone hasn't sounded yet sounds now, **also when it comes inside a `read`**: its `ring` may be the push
  that got lost.
- After sounding an alert, whichever push brought it: a receipt, rumor kind 30500 to `I`: `{"v":5,"type":"push-ok","id":"<id of the alert's event>"}`. Without
  one, the wearer's phone rings again after 20 s and 60 s.
- No push for *No data*'s minutes: the iPhone rings by itself, planned ahead. That covers what no answer can: relay,
  Apple or internet gone.

## Versions

`v` is the relay's own, 1, apart from PROTOCOL-v2's. Another version is refused with `"error":"version"` and the relay's
`v`. Frozen: `v`, `now`, `error`, and `GET`'s `key` and `app`.
