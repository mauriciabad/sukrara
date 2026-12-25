# The push relay

Wakes a follower's iPhone when the wearer's phone has an alert. A locked iPhone is only woken by Apple's push service
(APNs), and Apple takes pushes only with the app developer's key, so something with that key has to stand in between.
This is it, as small as it gets: no accounts, no list of people, no packages to install.

```
wearer's phone ──sealed──▶ relay ──sealed──▶ Apple ──▶ follower's iPhone, which opens it
```

It opens the envelope's address, checks that the sender may push to that iPhone and not too often, and hands the content
on unopened. If Apple refuses for a passing reason it tries up to four times within 10 seconds, then tells the sender the
truth. Every message and answer: [PROTOCOL-push.md](../../contracts/protocol/PROTOCOL-push.md).

| File | |
|---|---|
| `relay.ts` | Everything it does: open, check, limits, Apple |
| `hpke.ts` | The standard way (RFC 9180) an iPhone seals its address to the relay |
| `worker.ts` / `server.ts` | The two hosts: Cloudflare / any computer (Deno, one container) |
| `client.ts`, `try.ts` | The phones' side in short, and a check of a running relay |
| `watch.yml` | Watches it from outside and mails the owner |

## What it sees, and what it keeps

| | |
|---|---|
| **Never** | Glucose, alerts' kinds or texts, names, the content's keys |
| Sees while it works | The iPhone's push token, a random number per wearer and follower, the time, the size, and whether it rings or not |
| Keeps, for limits | Per random number: when it last pushed, how much of the limit is left, the ids of the last minutes' messages. Deleted at the first request (anybody's) after 4 minutes; see Cloudflare below |
| Keeps, for a stop | The random number of a wearer somebody no longer wants pushes from, until the day after that grant expires (at most 60 days) |
| Keeps, for Apple | Its own pass for Apple (renewed after 40 minutes); today's number of requests and of failures, the time of Apple's last refusal |
| Writes to a log | Nothing. The code has no logging and never looks at who is asking; a test checks both |

What others see, whatever this code does:

- **Cloudflare** sees the wearer's phone's internet address and the time of each request, as for any website, and
  technically everything the relay sees. Its request logs are off here; it still counts requests. Whoever holds the
  account could turn on a live view (`wrangler tail`). It also keeps [30 days of earlier states](https://developers.cloudflare.com/durable-objects/api/sqlite-storage-api/)
  of the gate's memory, which that person could bring back: random numbers and times, never a push token or content.
- **Apple** sees the iPhone, the time, the size, the random number, and *rings* or *doesn't*. Not the content.
- So relay and Cloudflare together could learn that *some phone at this address often sends alerts to that iPhone*.

## What it can't do

- **`sent` means Apple took it**, not that the iPhone rang. The iPhone's receipt tells that, and its own *No data* alert
  covers a relay that is down.
- **On the free plan somebody determined can use up the day**: Cloudflare counts junk too, and at 100,000 requests every
  iPhone follower gets nothing until midnight UTC. No code can prevent it. The $5 plan has no such cliff. All Workers of the
  account share the number; `used` counts only this one's.
- A wearer may ring an iPhone 10 times at once and then 6 times a minute, until the follower stops them. While the gate
  is down, or after a `server.ts` restarted, a stop doesn't hold, and only the iPhone's app keeps such pushes silent.
- If the relay key is lost or changed, all grants are void until each follower's iPhone makes a new one. Keep a copy.

**How far the free plan goes:** a push round every 5 minutes plus alerts is about 300 requests a day per wearer with up to 6 iPhone
followers: about 330 wearers, the warning at about 165.

## Setting it up, once

Needs Node and Deno (`brew install deno`) on the Mac. `mauri.app` is already at Cloudflare, so its account is there.

1. **Apple** → [Keys](https://developer.apple.com/account/resources/authkeys/add): name `Sukrara push`, tick *Apple Push Notifications service*,
   *Configure*: environment **Production**, **Topic Specific**, `app.mauri.sukrara` → Save, Register, **Download** (only once). Note the
   *Key ID*. The app id needs *Push Notifications* on, which voids the Mac's profiles: together with the Mac's next release.
2. **Cloudflare**, in this folder; the first command opens the browser for one *Allow*:
   ```sh
   npx wrangler@4.177.0 login
   npx wrangler@4.177.0 deploy
   npx wrangler@4.177.0 secret put APNS_KEY < ~/Downloads/AuthKey_XXXXXXXXXX.p8
   npx wrangler@4.177.0 secret put APNS_KEY_ID      # the Key ID
   npx wrangler@4.177.0 secret put TEAM_ID          # Apple → Membership
   openssl rand -base64 32 | tee /dev/tty | npx wrangler@4.177.0 secret put RELAY_KEY
   ```
3. **Password manager**: the `.p8` file and the relay key just printed. Then delete the file from Downloads. This key can
   ring every iPhone with Sukrara: it belongs in these two places only.
4. **Check**: `deno run --allow-net try.ts https://push.sukrara.mauri.app/v1` must end with *The relay works*. It
   proves that Cloudflare reaches Apple and that Apple takes the key; no iPhone needed.
5. **Watch**: copy `watch.yml` to `.github/workflows/push-relay-watch.yml`. GitHub mails when half of the day is used, when Apple
   refuses the key, when pushes fail or when nothing answers. It looks once an hour.

For builds from Xcode, a second key with environment **Sandbox**: secrets `APNS_DEV_KEY` and `APNS_DEV_KEY_ID`. Apple's topic
specific keys work for one environment only.

**If step 4 says Apple can't be reached:** Cloudflare doesn't promise that its Workers speak HTTP/2 to other servers, which
Apple requires. Many projects push this way, and one report of December 2026 says it failed
([workerd #4841](https://github.com/cloudflare/workerd/issues/4841)). Then the container below, with the same keys, on any host.

**To the $5 plan:** Cloudflare → Workers → Plans; then `DAILY_LIMIT` to `330000` in `wrangler.jsonc` and deploy again.

**After a change:** `npx wrangler@4.177.0 deploy`, then step 4.

## Your own relay

Apple decides what is possible: a push to an app needs the key of that app's developer.

| You use | Your own relay can | It can't |
|---|---|---|
| **Sukrara built by yourself**, with your Apple developer account and your own bundle id | Everything. Nothing of ours is involved | |
| **Sukrara from the App Store** | Stand in front of ours: the phones talk only to your server, and ours sees your server's address instead of the wearer's | Reach the iPhone without ours. If ours is down, so are your pushes. It can't open what passes, and neither can ours read the content |

For most people the second gains little: ours can't read the glucose either way. It is there for whoever wants their
phone's address kept from us and Cloudflare. If your server fails, the app may go straight to ours, if you list both addresses.

You need a computer that is always on, a name and `https` (Caddy, or a tunnel): the app takes no plain `http`. The relay itself
speaks `http` on port 8080, behind them. **Turn off your proxy's request log**, or it keeps what this code doesn't.

```sh
docker build -t sukrara-push .

# In front of ours, for the App Store's app
docker run -d --restart=always -p 127.0.0.1:8080:8080 -e UPSTREAM=https://push.sukrara.mauri.app/v1 sukrara-push

# On its own, for a Sukrara you built
docker run -d --restart=always -p 127.0.0.1:8080:8080 -e APP=your.bundle.id -e TEAM_ID=… -e RELAY_KEY="$(cat relay.key)" \
  -e APNS_KEY_ID=… -e APNS_KEY="$(cat AuthKey.p8)" sukrara-push
```

`relay.key`: `openssl rand -base64 32 > relay.key`, once. `APNS_DEV_KEY…` as above for builds from Xcode. Without
Docker: `deno run --allow-env --allow-net server.ts`. It prints nothing, ever; `curl http://127.0.0.1:8080/v1` shows that it
runs, `try.ts` with your address that Apple takes your key. Then enter `https://your.name/v1` in the app. On Cloudflare
instead: your own `APP` and `routes` in `wrangler.jsonc`, then the steps above.

A front keeps nothing. One on its own keeps the table above in memory only: a restart forgets it, stops included.

## Tests

`deno task test`: no network and no keys needed. A stand-in plays Apple: accepts, refuses for every reason that matters, is slow, hangs
up. The [vectors](../../contracts/protocol/push/vectors.json) are written by a second implementation (`generate.mjs`), so that neither checks
itself. With `WORKER_URL` the same goes through Cloudflare's own runtime (`wrangler dev --config test/wrangler.jsonc`).

## Learned from others

Nothing is copied; these were read. [Marmot's Transponder](https://github.com/marmot-protocol/transponder) (MIT): a push token sealed to the server; from its
issues, an expiry on every push (#415), little history per iPhone (#416), and a health check that partial failures can't hide from (#351).
[notepush](https://github.com/damus-io/notepush) (GPL-3.0): the same push twice when *check* and *remember* are two steps (#24); here they are one.
[lumen-push](https://github.com/lorislabapp/lumen-push) (MIT): APNs from a Worker. [LF Hub](https://github.com/loopandlearn/lfhub) (AGPL): push, extension, alarm.
