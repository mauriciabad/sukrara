<!-- Sukrara — https://github.com/mauriciabad/sukrara -->
<!-- Copyright (C) 2026 Maurici Abad -->
<!-- SPDX-License-Identifier: GPL-3.0-or-later -->
# CareLink fake

A fake of Medtronic's CareLink (the CareLink Connect / care partner cloud) for dev runs of Sukrara's MiniMed source
([docs/51](../../docs/51-minimed-source.md) "Debug-only fakes", [docs/49](../../docs/49-minimed.md) "CareLink").
Synthetic data only, never a real account. Python 3.9+ standard library, loopback only, every request logged.

```sh
python3 tools/carelink-probe/fake.py [--port 8767]
```

- **Mac**: run Sukrara for Mac with `SUKRARA_DEV_CARELINK=http://127.0.0.1:8767`.
- **Windows** (the logic of a test build): `--carelink http://127.0.0.1:8767`.
- **Android** (debug build, emulator): `adb -s emulator-5554 reverse tcp:8767 tcp:8767`, then
  `adb -s emulator-5554 shell am broadcast -n app.mauri.sukrara/.debug.DebugReceiver -a app.mauri.sukrara.debug.CARELINK --es server http://127.0.0.1:8767`.

## URLs

The paths are Medtronic's own. A client uses the fake by replacing **only the scheme, host and port** of every
`https://*.minimed.eu` / `*.minimed.com` URL with the fake's base; the discovery and SSO answers name the real-looking
Medtronic URLs (shapes: [`contracts/sources/carelink`](../../contracts/sources/carelink/generate.py)), so host checks
pass unchanged.

| Path | What |
|---|---|
| `GET /connect/carepartner/v13/discover/android/3.6` | discovery: EU and US regions |
| `GET /connect/carepartner/v13/sso/auth0_sso_config_v1.json` | the SSO config (knob `region`) |
| `GET /authorize?…` | an Auth0-like sign-in page; checks client id, S256 challenge, redirect, audience (else a 400 page) |
| `POST /u/login`, `GET /u/cancel` | 302 to `com.medtronic.carepartner:/sso?code=…&state=…` (any username; password `wrong` fails) or `?error=access_denied` |
| `POST /oauth/token` | code + PKCE (single-use codes, 60 s), refresh with rotation; a reused refresh token revokes the sign-in's family (403 `invalid_grant`) |
| `POST /oauth/revoke` | revokes the family |
| `GET /api/carepartner/v2/users/me` | the role (`PATIENT_OUS` / `CARE_PARTNER_OUS`, US ones for a US sign-in), the typed username |
| `GET /api/carepartner/v2/links/patients` | a care partner's patients (`wearer_a`, `wearer_e`) |
| `POST /connect/carepartner/v13/display/message` | 24 h of readings every 5 min (pump-local times, UTC + `tz`; `lastConduitDateTime` on the phone's clock, `medicalDeviceTime` on the pump's), markers (auto basal, auto corrections, boluses, an `UNDETERMINED` bolus every 6 h, a 20-min suspend before a low every 8 h), the pump's state; `appVersion` < 3.7 → 403 "Upgrade application" |
| `GET /patient/users/me` | the report API's patient id (`id`), docs/52 H2 |
| `GET /patient/reports/snapshotTimelinesRange` | `{start, end}`: the data starts `history` days back |
| `POST /patient/reports/generateReport` | `{uuid}` for `startDate`..`endDate` (400 without a patient id or `CSV`) |
| `GET /patient/reports/reportStatus?uuid=` | `NOT_READY`, then `READY` (knob `status`) |
| `GET /patient/reports/reportCsv?uuid=&dMInFileName=false` | the window's CSV, no BOM (`application/csv`): [`contracts/history`](../../contracts/history/generate.py)'s `synthetic_report` with the same curve, meals and boluses as display/message, on the pump's clock |

The glucose is a smooth curve (130 ± 70 mg/dL over 3 h); each reading is online ~85 s after its time, so a polling
client sees a new one every 5 min.

## Knobs

`curl 'http://127.0.0.1:8767/_fake?key=value&…'`; `/_fake` alone shows the state and every token family.

| Knob | Values |
|---|---|
| `offline` | `1` MiniMed Mobile can't upload: the blank payload (newer slots `sg: 0`, conduit frozen, `UNKNOWN`); `0` back, the gap backfilled |
| `rotate` | `on` (default), `off` (no new refresh token), `reuse` (the next refresh is refused as reused: family revoked) |
| `signedout` | `1` every token so far revoked (another device signed in) |
| `upgrade` | `1` display/message always 403 "Upgrade application" |
| `down` | `1` every CareLink path 503 |
| `ratelimit` | `1` data and token calls 429, `Retry-After: 600` |
| `role` | `patient` (default), `carepartner`: for sign-ins from now on |
| `region` | `eu` (default), `us`: the SSO config served |
| `patients` | `two` (default), `one`, `none`, `pending` |
| `sensor` | `ok`, `warmup` (an hour without readings, ~15 d left), `ended`, `<days left>` |
| `pump` | the pump now (docs/54 I2): `auto` (default, SmartGuard), `safe` (Safe Basal), `bg` (Safe Basal asking for a fingerstick), `temp` (Temp Target, 2 h left), `low` (suspended before a low), `suspend` (a manual suspend), `stopped` (`NO_DELIVERY`), `manual` (SmartGuard off) |
| `reservoir`, `battery` | the reservoir's units (default 142) and the pump battery's % (default 75) |
| `ttl` | access token lifetime in s (default 10800) |
| `tz` | the pump's clock set by hand to this offset in hours, from now on (what it wrote before keeps its stamps); `--tz` sets it from the start (default 1) |
| `phone` | the phone's offset in hours (`lastConduitDateTime`: travel before the pump is set), or `pump` (default) |
| `rewrite` | 1 = every stamp on the pump's clock now (CareLink rewriting them after a change); 0 = as written |
| `historyLag` | hours the report API's history lags behind now (MiniMed Mobile uploads history later than readings); the report carries each `tz` change as a `New Device Time` row |
| `lo` | `1` one reading below 40 and one above 400 in the last hour |
| `reports` | `ok` (default), `refused` (403), `gone` (404), `down` (500), `page` (a 200 maintenance page): the report API |
| `status` | `ready` (default: `NOT_READY` once, then `READY`), `slow` (4 times), `failed`, `never` |
| `history` | days of data CareLink has (default 40: Import history's 90 days start there) |
