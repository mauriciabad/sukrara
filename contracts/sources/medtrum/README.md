<!-- Sukrara — https://github.com/mauriciabad/sukrara -->
<!-- Copyright (C) 2026 Maurici Abad -->
<!-- SPDX-License-Identifier: GPL-3.0-or-later -->
# Medtrum EasyView as a pump source

A Medtrum TouchCare Nano patch pump read through EasyView's follower service (docs/54 I5, docs/53 §3.9): the
pump card's data, never glucose (the glucose source stays what it is). Every file is written by `generate.py`
(`python3 -I generate.py`; change a rule or a case there, never the JSON). Android (`EasyViewContractTest`,
`:core:data`) and the Mac (`EasyViewTests`, `SukraraCore`) pass every case.

| File | What |
|---|---|
| `calls.json` | the two calls, what they send, what each answer means |
| `monitor.json` | the status call's answer → whose pump |
| `pump.json` | a `pump_status` → the hub's `PumpUpdate`, and every status code alone |
| `poll.json` | when the source asks again |

## Where this comes from

Medtrum publishes no API. Everything here is what open clients show, pinned to the commit read:

| What | Source |
|---|---|
| The follower login (`/mobile/ajax/login`, form fields `apptype=Follow`, `user_type=M`, `platform`, `user_name`, `password`), the session cookie from `Set-Cookie`, the `AppTag` header, the status call `/mobile/ajax/monitor?flag=monitor_list`, `res` = `OK` | GlucoDataHandler [MedtrumSourceTask.kt#L46-L124](https://github.com/pachi81/GlucoDataHandler/blob/c1753629f7d24dfcb673215fb7cd9ed4d8c33892/common/src/main/java/de/michelinside/glucodatahandler/common/tasks/MedtrumSourceTask.kt#L46-L124), [#L153-L202](https://github.com/pachi81/GlucoDataHandler/blob/c1753629f7d24dfcb673215fb7cd9ed4d8c33892/common/src/main/java/de/michelinside/glucodatahandler/common/tasks/MedtrumSourceTask.kt#L153-L202); the same in a minimal [gist](https://gist.github.com/bruderjakob12/b492e5c0b32e421d6fc9ee6f86d5f2dd) |
| A real follower answer with a full `pump_status` (every field name, `monitorlist`, `uid`, `real_name`, `username`, `res`) | GlucoDataHandler's traces [2_login.txt](https://github.com/pachi81/GlucoDataHandler/blob/c1753629f7d24dfcb673215fb7cd9ed4d8c33892/Trace/Medtrum/2_login.txt), [4_monitor.txt](https://github.com/pachi81/GlucoDataHandler/blob/c1753629f7d24dfcb673215fb7cd9ed4d8c33892/Trace/Medtrum/4_monitor.txt) |
| The hosts: `easyview.medtrum.eu` (global, Europe) and `easyview.medtrum.fr` (France) | Home Assistant integration [const.py#L20-L24](https://github.com/sapk/medtrum-easyview/blob/f1a118507647e7dc02f4cab3d9c0307879c0671c/custom_components/medtrum_easyview/const.py#L20-L24); GlucoDataHandler [arrays.xml#L138-L145](https://github.com/pachi81/GlucoDataHandler/blob/c1753629f7d24dfcb673215fb7cd9ed4d8c33892/common/src/main/res/values/arrays.xml#L138-L145) |
| The status codes (32/33 delivering basal; 64 low suspend, 65 predictive low suspend, 66 auto off, 67 / 68 max hourly / daily delivery exceeded, 69 suspend; 96 occlusion, 97 patch expired, 98 empty reservoir, 99 / 100 patch error, 101 pump base error, 102 patch battery depleted, 103 magnetic sensor not calibrated; 1–6 to be filled, filled, priming, primed, inserting the needle, patch activated; 128 delivery stopped) | Home Assistant integration [const.py#L53-L87](https://github.com/sapk/medtrum-easyview/blob/f1a118507647e7dc02f4cab3d9c0307879c0671c/custom_components/medtrum_easyview/const.py#L53-L87) |
| The fields' meaning: `status`, `remainingTime` (minutes, the patch's time left), `remainingDose` (U), `updateTime` (epoch s), `iob` (U), `basalRate` (U/h), `bolusDeliveried` / `bolusDeliveriedTime`, `bGTarget`, `autobasalstatus` | Home Assistant integration [sensor.py#L63-L185](https://github.com/sapk/medtrum-easyview/blob/f1a118507647e7dc02f4cab3d9c0307879c0671c/custom_components/medtrum_easyview/sensor.py#L63-L185), [binary_sensor.py#L41-L63](https://github.com/sapk/medtrum-easyview/blob/f1a118507647e7dc02f4cab3d9c0307879c0671c/custom_components/medtrum_easyview/binary_sensor.py#L41-L63) |
| The ~2 min cadence | GlucoDataHandler `minInterval = 2` ([#L30](https://github.com/pachi81/GlucoDataHandler/blob/c1753629f7d24dfcb673215fb7cd9ed4d8c33892/common/src/main/java/de/michelinside/glucodatahandler/common/tasks/MedtrumSourceTask.kt#L30)), docs/44 (Medtrum's FAQ) |

Other clients use EasyView's patient API instead (`/v3/api/v2.0/login` with JSON and `user_type: "P"`, then
`/api/v2.1/monitor/{uid}/status`: the Home Assistant integration's
[api.py](https://github.com/sapk/medtrum-easyview/blob/f1a118507647e7dc02f4cab3d9c0307879c0671c/custom_components/medtrum_easyview/api.py),
xDrip4iOS's
[MedtrumEasyViewFollowManager.swift](https://github.com/JohanDegraeve/xdripswift/blob/72aa309a3bb73e23560b384dff52396c5e158e6f/xDrip/Managers/MedtrumEasyView/MedtrumEasyViewFollowManager.swift)).
Sukrara uses the follower API: the only one with a published real answer carrying a whole `pump_status` for a
followed person.

## The calls (`calls.json`)

Sign in once (the form, `AppTag`); keep the cookie (the secure store) and send it with each status call; a
status call refused (`res` not `OK`, 401 / 403) signs in once more with the saved password. A refused login
forgets the password and never retries by itself. Redirects are never followed; https only, to the two hosts.
Not sent: GlucoDataHandler's `DevInfo` (the phone's model) and its `User-Agent: okhttp/3.5.0`; whether EasyView
needs them is unverified (Sukrara sends its own User-Agent).

## Whose pump (`monitor.json`)

The account may follow several people. The one saved while the list has them; else the only person with a
`pump_status`; else the person picks (several) or the page says nobody shares a pump (none).

Whether that person is the one whose glucose shows, EasyView can't say: its pump isn't shown, asked for or stored until
Sukrara asks whose it is (`../sources.json` `pumps`: `account`; docs/44 "Whose pump").

## The mapping (`pump.json`)

| EasyView | Pump hub |
|---|---|
| `updateTime` | `status.t` (the pump's last contact) |
| `status` 32, 33, 6 | delivering (kind unknown: EasyView doesn't say scheduled, temp or automated) |
| 64, 65 | suspended for a low (holding), an interval while it lasts |
| 69; 1–5 (a new patch being filled, primed, inserted) | suspended by her, a *pause* |
| 66, 67, 68, 96–103, 128 | stopped by the pump (*Delivery stopped*), with its alarm: occlusion (96), patch expired (97), empty (98), battery (102), else delivery stopped; the code kept |
| another code | nothing said about delivery |
| `iob` | active insulin (said to count boluses) and its series |
| `remainingDose` | insulin left |
| `remainingTime` (> 0, a patch on) | the patch badge: a 3-day patch started `remainingTime` before its end (`sets.json` `patch`) |

**Left out, and why.** `basalRate`: the one real answer says 0 U/h while the code says delivering basal and
`autobasalstatus` is 2, so its meaning under Medtrum's automated mode is unknown (no live rate; the card shows the
neutral shape). Automation (`autobasalstatus`, `AutoModeEnabledNew`, `AutoModeSGTarget`, `bGTarget`): no source
explains the values, so it stays unknown and a high shows no *Take insulin* while insulin flows (the pump may be
correcting it by itself, #339); a pause brings it back. Boluses (`bolusDeliveried`, `lastBolusType`):
no source says which are automatic, so none becomes a treatment or a dose (docs/54 Risks: *Automatic corrections*
hidden, `separatesAutoBoluses` false). Battery level: none sent (only code 102). `runningMins`,
`suspendRemainingTime`, `exercise*`, `basalType`: in the trace, unexplained. `sensor_status`: glucose is the glucose
source's.

## Polling (`poll.json`)

Every 120 s; failures back off 120 → 300 → 600 → 900 s; 429 waits at least 600 s (Retry-After when longer);
nobody with a pump: 900 s; refused: nothing until she signs in. A sleeping Android phone is woken for it every 300 s, after
failures as the backoff says, every 900 s once nothing answered for an hour (docs/44 "On a sleeping phone").

## What a real account must still confirm

The follower login without `DevInfo`; the session cookie's life; `res` and `msg` on a wrong password; the codes as
the follower API sends them (the trace shows only 32); `remainingTime` against a patch's real end; what `iob`
counts; whether a bolus or `autobasalstatus` marks Medtrum's automatic insulin.
