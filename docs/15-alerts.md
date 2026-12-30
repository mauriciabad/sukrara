# 15 — Glucose alerts, sound packs and haptics

*2026-10-17 · investigation report · Pixel 10 Pro (Android 17), Android 16 emulators, Sukrara for Mac (macOS 27)*

## Goal

Alerts when glucose leaves your range, in **every Sukrara app** (Android wearer, Android follower, Mac), with:

- your own thresholds for very low, low, high, very high, falling fast, rising fast and no data;
- two ways to keep highs quiet: **after rapid insulin** (give it time to work) and **when glucose is already falling
  back into range**;
- **followers alert when the wearer's app alerts** (default), or use their own settings;
- the native per-app sound settings, plus **sound packs** inspired by video games, mixable per alert, with a
  **random variant** each time;
- on Android, a **vibration per alert** so you can tell them apart in your pocket.

## Result

**It works on Android and on the Mac.** One rule set ([`poc/spikes/alerts/SPEC.md`](../poc/spikes/alerts/SPEC.md)) is
implemented twice (Kotlin and Swift) and tested the same way. The wearer sends a new encrypted `alert` event to its
followers over relays and Bluetooth.

**Listen to the packs: [sukrara.mauri.app/sounds](https://sukrara.mauri.app/sounds/)** (4 packs × 8 alerts × 3
variants, plus each alert's vibration pattern drawn to scale).

| What | How it was checked | Result |
|---|---|---|
| Rules (thresholds, severity, episodes, treatment mutes and repeats, headlines, rate alerts, no data, stale readings, master switch, settings JSON) | the 31 shared timelines in [`poc/spikes/alerts/scenarios`](../poc/spikes/alerts/scenarios/) on both engines; Android [`AlertEngineTest`](../poc/spikes/showcase-android/app/src/test/kotlin/app/mauri/sukrara/alerts/AlertEngineTest.kt) + `AlertStatusTest` + `AlertScenarioTest`; Mac `swift run GlucoseBar -alerts-selftest` | Android **61/61** (26 + 4 + 31), Mac **49/49** (31 scenarios + 18 checks), 2026-10-18 |
| Sound packs through the native channel | emulator: SystemUI's `RingtonePlayer` plays `content://app.mauri.sukrara.poc.alertsound/<kind>`; our provider logs every open | `sound high → arcade_high_2 for com.android.systemui`, `sound very_high → arcade_very_high_1`, `sound no_data → arcade_no_data_1`, `sound urgent_low → arcade_urgent_low_3` |
| Channel keeps our sound and vibration | `dumpsys notification` | `mSound=content://…alertsound/urgent_low`, `mVibrationEffect=Composed{…QUICK_FALL…}` (not reset to the default sound) |
| Insulin mute, live | emulator wearer: reading 214 → high fires; `cmd treat k=rapid`; next reading | `High · 214 mg/dL` → `High cleared`, state `muted: "insulin 0 min ago"` |
| Mac: notifications with pack sounds | test notifications from the bundled app | usernoted: `Playing notification sound { nam: arcade_urgent_low_1.caf } for app.mauri.sukrara.poc` — **not proof**: the same line appears when the default sound plays instead (2026-10-21); check systemsoundserverd for a non-built-in action and NotificationCenter's `Playing sound … for …` |
| Mac: accepts the wearer's `alert` events | `-v2selftest` | accepted once over relay + BLE; non-roster author rejected; `at` > 10 min ignored; wrong `type` rejected |
| Wearer → follower mirroring, end to end | two emulators over public relays (no Bluetooth in the emulator) | fire mirrored in ≈ 2 s, clear in < 1 s, "own settings" ignores the wearer: see [Mirroring](#mirroring-wearer--follower) |
| Real sensor | release build on the user's phone (direct Libre 3 source) | first real alert at 00:48:46: `High · 185 mg/dL`, SystemUI played `arcade_high_3` from the provider (so R8's resource shrinking keeps the sounds) |

Screenshots (emulator, debug build):

| | | |
|---|---|---|
| ![alerts](../poc/spikes/alerts/evidence/a1-alerts-top.png) | ![dialog](../poc/spikes/alerts/evidence/a4-high-dialog.png) | ![shade](../poc/spikes/alerts/evidence/a5-shade-urgent-low.png) |
| Settings → Alerts: what's active now, the master switch, one row per alert | One alert: threshold, reminders, sound (pack or any pack just for this alert, ▶ to listen), Test, *Vibration & more* opens the system channel | Urgent low in red with the alarm icon (alarm stream); high-side alerts in orange |
| ![mid](../poc/spikes/alerts/evidence/a2-alerts-mid.png) | ![bottom](../poc/spikes/alerts/evidence/a3-alerts-bottom.png) | ![mac](../poc/spikes/menubar/evidence/alerts-window.png) |
| Quiet highs: after rapid insulin, when falling back into range | Sounds: pack, "a different sound each time", system notification settings | Sukrara for Mac → **Alerts…** (here mirroring the wearer: the rules are greyed out, sounds stay editable) |

## The rules

| Alert | Default | Re-alert | Sound mood |
|---|---|---|---|
| Very low (`very_low`, "urgent low" until 2026-10-18) | < 55 mg/dL | 5 min, alarm volume | *game over*: longer (3–4.5 s), unmistakable, not harsh |
| Low | < 70 | 5 min | *lost a life*: short, falling |
| High | ≥ 180 | 15 min | *final lap*: a riff, then the same riff faster and higher (≈ 1 s, it's the frequent one) |
| Very high | ≥ 250 | 10 min | *boss incoming* |
| Extremely high | ≥ 300 | 5 min, alarm volume | *final boss* |
| Falling / rising fast | 2 mg/dL/min | 30 min, **off** | quick sweeps |
| No data | 20 min | 60 min | *connection lost* |

The defaults are the user's own settings since 2026-10-18 (before: low 65, high 185, repeats 15/30/30/15, Arcade).
Lows were **strictly below** the threshold from 2026-10-18 (low 70 alerted at 69, not at 70: 70 was in range, as in
LibreView's ranges); highs are at or above it. Very low 55 and very high 250 followed the consensus Time-in-Range levels
(Nightscout's `BG_LOW` is also 55). Since 2026-11-12 low stays **strictly below** its threshold (default 70) and very
low is **at or below** its own (default 55), the card's ranges too (the owner: "the 70 is the threshold, but 70 itself
is excluded from the interval -> (70, 55) is low [55,-Infinity) is very low"), so the alerts ring where the card names
the range: very low ≤ 55, low 56–69, in range 70–179. (Sukrara 0.14.3 briefly made low inclusive with a default of 69;
the next version went back to 70, the number people know.)

- Level alerts: one at a time, the most severe wins; moving to a worse one fires at once (high → very high).
- Episodes, treatment-anchored repeats and the headlines: see [the 2026-10-18 round](#episodes-and-treatment-anchored-repeats-2026-10-18).
- Readings older than 15 minutes never alert (backfill, late chunks).

Notification text: the headline as the title (`Low glucose · eat more`), the value and arrow as the body (`69 mg/dL ↘`;
fast changes add the rate, `120 mg/dL ↓ · falling 2.4 mg/dL/min`). Until the evening of 2026-10-18 the body also had the
threshold (`· ≥ 180 mg/dL`) and, on the Mac, `· from the wearer's phone`: too much text (user). Until 2026-10-18 the title was `High · 185 mg/dL ↑` with
`≥ 185 mg/dL · reminder 2` below.

**Quiet highs** (both on by default):

- **After rapid insulin** (60 min; 30/45/60/90/120/180, 20 until 0.11.11): high, very high and rising fast wait N
  minutes after a rapid dose. A high that already fired is cleared when you log the dose. If it's still high when the
  window ends, it alerts then. 20 minutes was too short: rapid insulin barely acts by then (it peaks after 1–2 h), so
  glucose is usually still at or above the threshold and the alert fired 23 min after an 8 U dose on the user's phone.
- **When falling back into range** (20 min): no high alert while `sgv + rate × N < high` (the current fall brings it under
  180 within N minutes). Re-checked on every reading. It only postpones: when the trend flattens, an alert that came
  due meanwhile fires at once, otherwise the repeat keeps its time.

**Extremely high** (0.11.11, `extremely_high`, on, ≥ 300 mg/dL, every 5 min, *final boss* sounds and vibration):
the high side's safety net. **No rule mutes it**: not the insulin window, not the falling projection.
The user asked for it so the insulin mute can stay long (60 min) without hiding a real spike: with insulin logged,
251 stays quiet as very high, 300 alerts at once.

**Quiet lows** (0.11.11, on by default): **After carbs** (15 min; 10/15/20/30/45 on Android, 5–45 on the Mac): very
low, low and falling fast wait N minutes after a carbs entry, the same way as the insulin rule (cleared when you log
it, alerts when the window ends if it's still low). 15 min follows the "15-15 rule" for treating a low (15 g,
re-check after 15 min). Very low was never muted until 2026-10-18; the user asked for it to wait for the carbs too.

Prior art agrees: Nightscout's `treatmentnotify` snoozes alarms after a treatment (`TREATMENTNOTIFY_SNOOZE_MINS`,
default 10), and xDrip+'s *Smart Alerting* ("Don't alert if glucose is heading in the right direction") is on by
default. Neither combines both, and neither has a projection: xDrip+ only checks that the last readings dropped.

## Episodes and treatment-anchored repeats (2026-10-18)

The user's report: after a mute window ended while still low, the alert seemed to come only on a multiple of the
repeat interval counted from the start of the low, and a reading back at 70 for a minute started everything over.
They wrote down what should happen (repeat 5 min, carbs mute 5 min):

| min | | alert |
|---|---|---|
| 0 | glucose 69 | **Low glucose** (first of the episode) |
| 3 | logs 5 g carbs | (the alert goes away) |
| 5 | | nothing: would have been the repeat, the count starts at the carbs now |
| 8 | | **Low glucose · eat more** |
| 13 | | **Low glucose · eat more** |
| 14 | logs 5 g more | |
| 15–16 | 70 (in range), then 69 | nothing |
| 19 | | **Low glucose · eat more again** |
| 20–21 | 70, then 69 | nothing |
| 24 | | **Low glucose · eat more again** |

**Rules** (both platforms, [SPEC §1–§2](../poc/spikes/alerts/SPEC.md)):

- **Episodes.** One per group and side (lows, highs, falling fast, rising fast, no data). It ends once nothing of that
  side has matched for the **hold time**, the kind's repeat interval (at least 5 min). A brief exit clears the
  notification, but doesn't start a new episode: no new "first" alert, the repeat count and the logged treatments
  carry on. Getting better within the side (very low → low) doesn't alert either.
- **A treatment restarts the count.** Carbs (for very low, low, falling fast) and rapid insulin (high, very high,
  rising fast) clear the alert and mute it for their window; when the window ends and it still matches, it alerts
  **at once**, and the next repeats count from there. Extremely high is never muted.
- **Headlines acknowledge treatments** logged in the episode: `Low glucose · eat more` / `· eat more again`. On the high
  side they never advise more insulin (stacking rapid doses risks a hypo): `High glucose · still high after insulin` /
  `· still high after more insulin`. The wearer sends the count (`tr`) in the `alert` event, so followers and the Mac
  show the same words.
- **Timer.** Android schedules the next check with an exact alarm (`setExactAndAllowWhileIdle`, `USE_EXACT_ALARM`,
  granted at install) instead of the inexact `setAndAllowWhileIdle`; the Mac adds a one-shot timer at the engine's
  next check to its 60 s tick.

**Why the old alert looked repeat-aligned.** Replaying the user's timeline on the old Android engine (per-minute
readings) gives alerts at 0, 8, 13, 19 and 24, the right times, so the Android carbs path itself wasn't it. What the
old code did get wrong:

- Every firing after a treatment was a new "first" alert (`n = 1`, same text), and a reading at 70 counted as low
  (`≤`), so nothing told the user the alert knew about the carbs.
- **The Mac** kept the episode's last alert through a treatment mute and only re-alerted at `last alert + repeat`:
  with a mute shorter than the repeat (e.g. low every 15 min, carbs mute 5–10) the alert after the carbs came on the
  episode's repeat grid, exactly the reported pattern.
- **Android, falling-high mute:** when it ended, the alert waited for `last alert + repeat`.
- **Android timer:** the check at the mute end was an inexact alarm; `AlarmManager` may deliver it well after the
  requested time (the window grows with the delay, more in Doze). With a reading every minute that doesn't matter (the
  next reading re-checks), but with readings every 5 min or a gap, the alert at the mute end waited for the next
  reading, i.e. on the 5-minute grid.

**Scenarios as the regression guard.** The rules are now timelines in
[`poc/spikes/alerts/scenarios/`](../poc/spikes/alerts/scenarios/) (the user's table verbatim first, then one per rule), run by
both platforms: Android `AlertScenarioTest` and the Mac `-alerts-selftest`. Every change to the rules adds or updates
one ([SPEC §7](../poc/spikes/alerts/SPEC.md#7-scenarios-the-regression-guard)).

## Mirroring (wearer → follower)

The wearer publishes every firing and clearing as an **`alert` event**: kind **21079**, the same envelope as live
readings (signed by the device key, NIP-44 to the read key, `gk` tag, 1 h expiration). Content:
`{"v":2,"type":"alert","id","k","state":"fire"|"clear","at","t","sgv","r","th","n"}`. It goes out at once on relays
(LIVE lane, also when the upload interval batches readings) and over Bluetooth, where it keeps its own backlog slot so
a follower that connects a minute later still gets it.

Followers accept it with the live-reading checks (roster device, known epoch, decrypts, `v == 2`), dedupe by id
(it arrives over BLE and several relays) and ignore anything older than 10 minutes. Then:

- **Same as the wearer's app** (default): the follower posts the same alert with *its own* sound choice and removes
  it when the wearer clears it. The wearer's quiet rules apply automatically (a muted alert is never sent).
  **No data stays local**: it's about this phone's link to the wearer, which the wearer can't report.
- **This phone's own settings**: the same rules run on the follower's readings and the treatments it received.

Sukrara for Mac does the same, chosen by General › *Settings from* (round f28: *Wearer* mirrors, *Default* and
*Custom* run the rules on the Mac with the defaults or its own values). It can only mirror while it follows over Sukrara
sharing (v2). Otherwise the rules run on the Mac, and the window says so.

**Measured** (2026-10-17 01:31–01:33, two emulators running the debug build, relays only):

| Step | Wearer (medium_phone) | Follower (small_phone) |
|---|---|---|
| Test alert, shared | `alertTest very_high` | `Very high (from the wearer) · 262 mg/dL`; SystemUI played `arcade_very_high_1`; notification "Very high · 262 mg/dL →", sub-text *Following* |
| Real rules | reading 214 → `High · 214 mg/dL` at 01:32:03.9 | `High (from the wearer) · 214 mg/dL` at 01:32:06.0 (2.1 s, emulator clocks) |
| Rapid insulin logged | next reading → `High cleared` at 01:32:13.9 | `High cleared (by the wearer)` at 01:32:14.7; the notification is gone |
| Follower set to its own settings | `alertTest low` | event received (`alert low fire via nostr.mom`), nothing posted |

Bluetooth uses the same `publish` path as live readings (each alert has its own backlog key) and the Mac's
`-v2selftest` covers its BLE acceptance. A run on two real phones over Bluetooth only is still open.

## Sounds

**Native first.** Android lets the user change each notification channel's sound and vibration, and the app can't
change them afterwards ("you can't change the notification channel's visual and auditory behaviors programmatically",
[channels](https://developer.android.com/develop/ui/views/notifications/channels)). So every alert is **its own
channel**, and you can set its sound, vibration and Do Not Disturb behaviour in the system settings (*Vibration &
more*). macOS has no per-app sound picker, only "Play sound for notification" on/off
([Mac help](https://support.apple.com/guide/mac-help/mh40583)), so the Mac's Alerts window is the only place to pick.

**Packs inside a native channel.** A channel's sound is fixed when the channel is created, which seemed to rule out
packs and random variants. AOSP shows a way through. NotificationAttentionHelper calls SystemUI's
`RingtonePlayer.playAsync`, and SystemUI's `NotificationPlayer` builds a **new MediaPlayer for every alert** with
`setDataSource(context, uri)`. For a non-Settings `content://` URI that means a fresh
`ContentResolver.openAssetFileDescriptor`. So each channel's sound is `content://app.mauri.sukrara.poc.alertsound/<kind>`,
and our provider decides at play time: the chosen pack (or one pack just for this alert), a random variant (never the
same one twice in a row), the system default sound, or silence. The emulator log proves it: SystemUI opens the
provider on every alert, and a different file plays each time.

Conditions found in AOSP:

- `NotificationRecord.calculateGrantableUris()` checks that the app may grant read access to the sound URI. If not, it
  silently replaces it with the default sound (`Replacing … `). The provider is therefore **exported without a
  permission**. It serves only the bundled sounds.
- `canonicalize()` returns the URI itself, because backup/restore canonicalises channel sounds and the default (null)
  would reset them.
- The provider keeps one pick per kind for 5 s, because a notification can open the URI more than once.
- If the user picks another sound in the channel settings, that wins, as with any app (the Alerts screen then says
  "sound set in system settings").

**The packs** ([`gen.py`](../poc/spikes/alerts/sounds/gen.py)): everything is synthesised with numpy (polyBLEP pulse/saw,
stepped triangle, additive brass, FM bells, Karplus-Strong harp, marimba, noise drums, echo/reverb). The melodies are
original, and loudness is normalised per kind. 84 files: OGG Vorbis for Android (1.5 MB in `res/raw`), IMA4 CAF for
the Mac (in the app bundle; files must be < 30 s), AAC for the web page. **Mac fix (2026-10-21):** naming the bundled
file played Apple's default sound on the user's Mac: Notification Center logged `Playing notification sound { nam:
quest_high_2.caf }`, then systemsoundserverd played built-in action 22 (the default AIFF, ~1 s) and never logged
`Playing sound … for …`, which a working bundled sound (WhatsApp's) does. The app's bundle is found through the system's
records, and many copies with this bundle id were registered (worktree builds, a dmg, deleted test copies). Now each
notification first copies its sound to `~/Library/Sounds/Sukrara <pack> <kind> <n>.caf` (the documented "app
container's Library/Sounds" of a non-sandboxed app, found by name) and names that copy (`NotificationSounds.swift`;
`-alerts-selftest` fails if any kind's notification names anything else).

| Pack | Character |
|---|---|
| **Arcade** (the default until 2026-10-18) | 8-bit: pulse leads at 12.5/25/50 % duty, stepped-triangle bass, NES-style noise. Very low includes a "wah wah wah wahhh" variant |
| **Kart** | racing: supersaw riffs, brass stabs, snare rolls, an engine rev for very high, a turbo whoosh for rising fast |
| **Quest** (default) | adventure: harp arpeggios, flute runs, bells, timpani; very low is a slow "you have fallen" |
| **Soft** | calm, not a game: marimba and glass, no drums |

## Haptics

You asked for vibrations that match the sounds, or at least one pattern per alert. Two mechanisms were checked:

1. **Haptics inside the sound file** (an OGG with an extra haptic channel, `ANDROID_HAPTIC=1`; the Pixel 10 Pro's
   audio HAL has a `haptic-playback` profile). **Not possible for notifications**:
   - AudioAttributes mute haptic channels by default.
   - A channel's attributes are saved without that flag.
   - On the phone, every SystemUI notification player shows `flags=0x800(FLAG_MUTE_HAPTIC)` (`dumpsys audio`). Only
     ringtones play audio-coupled haptics.
2. **A vibration effect per channel** (`NotificationChannel.setVibrationEffect`, API 36; the flag
   `notification_channel_vibration_effect_api` is enabled on the phone). **Used.** Each alert has a pattern built from
   the haptic primitives, shaped like its sounds:

| Alert | Pattern |
|---|---|
| Very low | three falls getting weaker, then two heavy thuds (≈ 2.2 s) |
| Low | two falls and a thud |
| High | clicks speeding up, then a rise (the "final lap") |
| Very high | thud-click, thud-click, spin |
| Falling / rising fast | a fall + low tick / a slow rise + tick |
| No data | three ticks fading out |

- The system plays it together with the sound (delayed to line up with it), and **alone in vibrate mode**. It plays
  nothing in silent mode (`!ringerModeSilent`).
- Built from primitives only: a channel persists "a composition created exclusively via addPrimitive" and nothing
  mixed. Delays are ≥ 50 ms and strengths 0.5 / 0.7 / 1.0, as the
  [haptics principles](https://developer.android.com/develop/ui/views/haptics/haptics-principles) recommend.
- The Pixel 10 Pro supports all 8 primitives (CLICK 29 ms, THUD 300 ms, SPIN 133 ms, QUICK_RISE 150 ms, SLOW_RISE
  500 ms, QUICK_FALL 100 ms, TICK 5 ms, LOW_TICK 12 ms). Its resonance is 129.5 Hz.
- Phones without the primitives get an on/off waveform with the same rhythm, chosen when the channel is created.
- The patterns are per alert, not per variant: a channel has one vibration. Variants of one alert share their mood
  and length, so the pattern fits all three.
- The Mac has no notification haptics.

## Volume: alarm or notification (0.11.4)

Every alert has a **Volume** choice (the user's request after 0.11.1): **Alarm** rings like an alarm clock, at the
alarm volume, and comes through Do Not Disturb when alarms are allowed. **Notification** uses the notification volume
and comes through Do Not Disturb only if reminders are allowed. Very low and extremely high default to Alarm, everything else to Notification (the user's settings; lows were Alarm
until 2026-10-18).
It's a per-device choice, also on a follower that mirrors the wearer.

Android doesn't let an app change a channel's audio attributes once it exists, so each alert has **two channels**:
`alert_n_<kind>` and `alert_a_<kind>`. In Android's settings they appear in two groups, "Glucose alerts" and "Glucose
alerts at alarm volume", and the setting picks which one Sukrara posts to. The 0.11.1 channels (`alert_<kind>`) are
deleted. Checked on an emulator: by default a low went to `alert_a_low` (category `alarm`, `USAGE_ALARM` →
`STREAM_ALARM`) and a high to `alert_n_high` (category `reminder`). With the two swapped, the high went to
`alert_a_high` and the low to `alert_n_low` (played as `USAGE_NOTIFICATION_EVENT`). All four played.

On the Mac there is no alarm volume. The same switch ("Like an alarm") means **Time Sensitive**, which only works in a
build signed with that entitlement (a provisioning profile: `Bundle/bundle.sh`); a build without one shows it as a
normal notification and says a Focus can hold it back.

## Notification behaviour learned on the way

- **Notification cooldown muted the first test alerts.** On the emulator, three high alerts in a row played no sound,
  while the urgent low did; SystemUI then posted "Notification cooldown is now on". In NotificationAttentionHelper the
  cross-app *avalanche* strategy (after unlocking / many notifications) mutes everything except `CATEGORY_ALARM`,
  `CATEGORY_REMINDER`, `CATEGORY_EVENT`, calls and important conversations. The fix:
  - **Lows** (by default; any alert set to *Alarm* volume since 0.11.4): `CATEGORY_ALARM` + `USAGE_ALARM`. They follow the alarm volume, ring in "Alarms only" Do Not Disturb
    (`ZenModeFiltering.isAlarm`), and are exempt from every cooldown.
  - **Everything else** (*Notification* volume): `CATEGORY_REMINDER`. Exempt from the avalanche, and let through Do Not Disturb only if you
    allow reminders, so highs don't wake you through DND unless you want them to (since 2026-10-28 they post `CATEGORY_ALARM` whenever that changes nothing in DND: see the per-app cooldown below).
  - After that, high, very high and no data played.
- **Per-app cooldown softened the second alert of a reading** (2026-10-28, from the AOSP source, main). Android 15+
  *Notification cooldown* (one switch since the March 2025 Pixel drop; `notification_cooldown_enabled` /
  `notification_cooldown_all` default 1 in the source) runs `StrategyPerApp` keyed on the package (per channel only
  if the person changed that channel's sound): any notification of the app that sounded in the last 60 s makes the
  next one play at 30 % volume and vibration, a third within 10 s is muted (`MUTE_REASON_COOLDOWN`); a tap on one of
  them resets it. Only `CATEGORY_ALARM`, `CATEGORY_CAR_EMERGENCY` / `CATEGORY_CAR_WARNING` are exempt; the channel's
  usage doesn't count, and exempt posts still start the window. Low (alarm) and Falling fast (notification) fire in
  the same reading, so Falling fast played at 30 %. The fix (`AlertCategory`): every alert posts `CATEGORY_ALARM`,
  except a notification-volume alert while Do Not Disturb would treat an alarm and a reminder differently
  (`ZenModeFiltering`: Alarms only lets every alarm through; Priority checks `allowAlarms` / `allowReminders`), where
  it stays `CATEGORY_REMINDER` and DND decides as before. The channels keep their usage, sound and the person's
  overrides; full screen stays alarm-only.
  Checked on an Android 17 emulator (cooldown on, `logcat -b events -s notification_alert`, fields buzz, beep, blink,
  politeness, mute reason; debug `ALERTS --es kinds … --el gapMs … [--ez reminder true]`): three alerts 2 s apart as
  `CATEGORY_REMINDER` went politeness 1, then 2 + mute 32768 (`MUTE_REASON_COOLDOWN`) twice; the same three as
  `CATEGORY_ALARM` right after all rang at politeness 0. In Priority DND (Android's default policy) Falling fast
  posted as `reminder` and stayed intercepted (mute 512), the alarm-level very low rang.
  Limits: the exemption is behind the `polite_notifications_attn_update` flag (on in that build; a build without it
  quietens every category); Android 17's policy also has hidden per-category sound / vibration allowances, so a Priority
  mode that lets reminders through silently but alarms with sound would ring a notification-volume alert (louder, not
  quieter); "Vibrate only when unlocked" (`notification_cooldown_vibrate_unlocked`, see #129 below) drops every notification sound
  while the phone is unlocked, alarms included.
- **One sound per app per second** (`NotificationUsageStats` / `AlertRateLimiter`, years old, any category): a second
  sounding notification within 1 s is muted (`MUTE_REASON_RATE_LIMIT`, 4096 on the emulator) and still shows; a newer
  sound would cut the first one off anyway. When one reading fires several alerts, the runtime posts the one that
  must be heard first (`ringOrder`: alarm level, most severe, then level → rate → no data; `AlertRingOrderTest`); the
  others show quietly. Only ringing alerts of different groups that follow each other move: a restart's silent re-post,
  a Clear or a second alert of the same group keeps the engine's order, so nothing replaces or outlives what the engine
  decided. The limit counts every notification of the app, so a sensor or status notice posted in the same second as
  an alert (the sensor lost, then *No data*) muted the alert (#130). Since 2026-11-10 every info notification that
  would sound (its channel at default importance or above, with a sound or a vibration) goes through `SoundGap`: it
  waits 1.1 s, so an alert decided at the same moment rings first, and posts only 1.1 s after the last alert sound; a
  newer post of the same id replaces the waiting one, a cancel drops it (`SoundGapTest`). The *Monitoring stopped*
  notice still posts at once (Android is stopping the service, a waiting post could die with it), through
  `SoundGap.postNow`. Since the follow-up the other direction is covered too: an alert that comes less than 1.1 s
  *after* any info sound (a waiting one that landed, or that notice) waits the rest of the gap before it posts (at
  most 1.1 s, `AlertPresenter.beforeRing`; `AlertRingTurnTest`): a short delay instead of an alert muted by the
  limit. Alerts among themselves still never wait (the ring order decides).
- **"Vibrate only when unlocked" (#129, 2026-11-10, from the AOSP source, main).** NotificationAttentionHelper:
  `vibrateOnly = hasValidVibrate && mNotificationCooldownVibrateUnlocked && mUserPresent`, then the sound plays only
  `if (hasValidSound && !vibrateOnly)`; `mUserPresent` is set on ACTION_USER_PRESENT and cleared on SCREEN_OFF. No
  category is exempt, so every alert only vibrates while the person uses the phone; a channel without vibration still
  sounds. The value (`Settings.System.notification_cooldown_vibrate_unlocked`) is `@hide` without `@Readable`, so an
  app targeting S+ gets a SecurityException reading it, and the cooldown page has no public action (Settings declares
  `android.settings.MANAGE_ADAPTIVE_NOTIFICATIONS` for `PoliteNotificationsPreferenceFragment`). In Sukrara: the
  checklist item *Sound while the phone is unlocked* (`NotificationCooldown` tries the read; null → the person answers
  from a test alert, see #183 below, schema `alerts.unlockedSound`, Android-only); with *It only vibrated* (or Android
  saying it's on) Sukrara plays the channel's own sound itself while the user is present (screen on, past the keyguard;
  since #372 through `RingProof`, below, which also notices it without the answer: the answer only says that Android has
  already vibrated). So the switch no longer means *only*: without the answer the phone buzzes, and about 3 s later it rings aloud
  and buzzes again, at every alert while it is in use. Kept on purpose: an alert that only buzzes can be missed, the switch is
  Android's for every app, and *No sound* on the alert keeps one that should only buzz. Left out: playing the sound at once
  when nobody answered (it would ring twice for everyone with the setting off, the 2026-10-18 double-sound bug); following later changes to the setting
  (Android sends nothing an app may read; the answer stays changeable in Settings › Alert reliability). Not checked on
  a device yet (QA Q8: setting on, phone unlocked, *Test the sound*).
- **Has it rung? (#361, #367, #372; 2026-12-24, from the Android 16 and 17 source and a bench with a real Android Auto).**
  Android can drop a notification's sound without telling the app that posted it
  ([`NotificationAttentionHelper.shouldMuteNotificationLocked`](https://android.googlesource.com/platform/frameworks/base/+/refs/tags/android-17.0.0_r1/services/core/java/com/android/server/notification/NotificationAttentionHelper.java)):
  a listener that asks for quiet (`HINT_HOST_DISABLE_NOTIFICATION_EFFECTS`: Android Auto while connected, a Pebble watch's
  app if set so), a phone call (`callState`; in an internet call it plays its own soft beep instead), one sound per app and
  second, the cooldown, an app that records. The same request blocks an app's own sounds and vibrations of a notification's
  usage (`ZenModeHelper.applyRestrictions`); `USAGE_ALARM` gets through, and plays on the phone's speaker.
  - **`RingProof` is the one answer.** Every alert's sound is served by Sukrara (`AlertSoundProvider`), so System UI asking for
    it is the sign that Android plays it (0.2 to 0.6 s after the post; up to 2.5 s on a busy phone), and the only one (#431, below). For a
    sound the person chose in Android's settings the sign is a new playback like it that outlasts a beep. No sign in 3 s (4 s for a chosen
    one, and what has begun by then is listened to; 1 s in a call, a known car, or where the person said that Android only vibrates): Sukrara plays
    the channel's sound and vibration itself, once, by the choices it read right before the post (channel, Do Not Disturb,
    silent mode, volume, Sukrara's notifications). Android's sound after all: Sukrara's stops; and Android gets none for 10 s
    after Sukrara's was heard to its end.
  - **Another app's beep is no alert (#431, 26 December 2026).** While an app listens through Google's recogniser Android withholds every
    notification's sound, and the recogniser beeps as it starts and as it ends: an `AudioTrack` of `USAGE_NOTIFICATION_EVENT`, the usage of
    an alert at notification volume, 0.3 to 0.7 s long, at any moment around the post (Android 14 and 16, Android's audio log). Until then
    a new playback of the usage was proof for Sukrara's own sounds too, until System UI had asked once since the app's start, so that a
    phone whose System UI never asks wouldn't ring twice. So the first alert after a start could stay silent, and with a sound chosen in
    Android's settings any alert.
    - *Sukrara's own sound:* only the asking counts, from the first ring on. Nothing is remembered: a phone where System UI asks needs no
      memory for it, and one where it doesn't isn't known (AOSP 13 to 17 has one player,
      [`NotificationPlayer`](https://android.googlesource.com/platform/frameworks/base/+/refs/tags/android-16.0.0_r1/packages/SystemUI/src/com/android/systemui/media/NotificationPlayer.java),
      which opens the sound anew each time). There every alert would sound twice, some 2 s apart, which is heard and can be reported. Left out: to
      remember that System UI asks (it changes nothing where an unknown phone is treated the same), and to learn that a phone never does
      (what would teach it is a sound that nobody asked for, which is just what a beep beside a withheld alert is).
    - *A sound chosen in Android's settings:* Android tells an app neither whose a playback is nor when a notification sounded. It tells
      usage and content type, which are the channel's for Android's player (the recogniser's content type is music, the channel's
      sonification); which playback is the same one as before (`AudioPlaybackConfiguration.equals`; on Android 13, where that also
      compares the device, by its number in `toString`), and so how long it goes on. One counts
      once it has gone on as long as the chosen sound lasts, or 1.4 s of a longer one; 0.9 s where Sukrara can't read the file. Sukrara goes
      on listening while it asks Android Auto about a car, which takes up to 0.5 s just as Android's sound begins: not listened to, a sound
      shorter than 1.9 s could ring twice. Guessed: that every app's beep is over by then; known are Google's. What still passes, and leaves
      the alert silent: another app's sound with the same usage and content type that lasts as long, such as a clock's alarm beside a *Very
      low*, or, where the chosen sound lasts only 0.3 to 0.7 s, a beep as long that says it is a notification's (Google's says music). What it
      costs: a file of the person's own that is shorter than 0.9 s and that Sukrara can't read rings twice, by Android and 3 s later by
      Sukrara; so can a short one on a phone so busy that Sukrara looks only about every 0.1 s, and any whose first 1.4 s the
      person ends by opening the shade. The runtime waits up to 1.4 s longer for such a sound, and an answer in that time counts as given
      before it sounded: another alert of the same moment then rings by itself within a minute.
    - *Sukrara's own sound for an earlier alert*, which a slow phone lets out only now, is a new alarm sound as well and no sign either (#377). On
      such a phone a chosen alarm sound that Android does play in that moment may not be seen, and then rings twice.
    - *Measured* (emulators on GitHub, each alert read from Android's audio log; another app that listens and beeps as Google's recogniser
      does, and that one itself; a sound of Sukrara's, *System sound*, and chosen ones): beside a beep Android withheld the alert, and without
      this 21 of 21 stayed silent and counted as rung on Android 14, 19 of 21 on 16 and on 17 (at the other two the beep came too late to
      count). With it none did: Sukrara's own sound came 3 to 4 s after the post. With nobody listening each is heard once, also a chosen one of
      0.3 s while a stand-in for Android Auto takes 0.4 s to answer (Android 13, 14 and 16).
    - *Not measured:* before the first unlock and *Vibrate only when unlocked* (tests alone; the emulators sound in spite of that setting),
      how long a real Android Auto takes, other makers' phones, and the beeps of other recognisers.
  - **The asking counts only with the sound in hand (#433, 26 December 2026).** For *System sound* `AlertSoundProvider` opened
    `content://settings/system/notification_sound`, which Android opens for no app
    ([`SettingsProvider.openFile`](https://android.googlesource.com/platform/frameworks/base/+/refs/tags/android-16.0.0_r1/packages/SettingsProvider/src/com/android/providers/settings/SettingsProvider.java)),
    and had told `RingProof` before that System UI asked. So since 0.12.0 every such alert that Android played only vibrated, and since 0.27.0 it counted as rung
    too: 32 of 32 on emulators with Android 14 to 17, while *Play sound* in the settings played it (`MediaPlayer` knows that address). Now the
    copy that Android keeps is opened (`openPhonesOwnSound`: there before the first unlock too), else (none, or an empty one) the sound itself, and where the phone's
    notification sound is *None* Sukrara's own plays: an alert with no sound at all has its own choice, *No sound*. *Play sound* does the same.
  - **How it sounds then:** always `USAGE_ALARM` (Android 17 also asks for a foreground service and `USE_EXACT_ALARM`:
    [background audio](https://developer.android.com/about/versions/17/changes/bg-audio)), as quiet as the notification
    volume for an alert set to that. An alarm asks the music to stop for its seconds, any other alert to go down. In a call:
    an eighth of the volume, as Android's Clock, 2.5 s at most, with the vibration. While the phone only rings with a call it is as loud and as
    long as ever, since nobody has it at the ear; each 0.1 s it looks whether somebody has picked up (`AudioManager.mode`), and then goes
    down at once, or ends when 2.5 s of it are out. It never goes up again as they hang up. That is so on every phone, not only in the car:
    Android plays no alert from the first ring of a call on (`callState`), only one that began before the call goes on, for its 4 s at most.
    `MODE_RINGTONE` says nothing of an internet call beside it: the phone's own mode comes first
    ([`AudioService`](https://android.googlesource.com/platform/frameworks/base/+/refs/tags/android-16.0.0_r1/services/core/java/com/android/server/audio/AudioService.java)).
    So a call's sound or microphone (`VOICE_COMMUNICATION`) of any app makes it quiet and short there too. And a call that Android
    screened rings on in `MODE_CALL_SCREENING`
    ([`CallAudioModeStateMachine`](https://android.googlesource.com/platform/packages/services/Telecomm/+/refs/tags/android-16.0.0_r1/src/com/android/server/telecom/CallAudioModeStateMachine.java)):
    a ringing call as any.
  - **Started isn't heard, and late isn't failed:** Android calls a player *started* seconds before anything sounds. On the bench, an
    emulator on a Mac at a load of 43 to 61, players needed 0.4 to 4 s to start and then 0.8 s to more than 2.5 s to sound, and the mixer
    took 3 s for 1.2 s of sound. With a limit of 2 s to start and 3 s to sound, two alerts were stopped while Android made their decoders,
    so they were silent, and one sounded twice, cut off both times (24 December 2026). So nothing goes by time any more: each ring has a thread of its own, and its
    player says how far it is (`OwnRing`). It counts as heard once 1.5 s of it came out (`MediaPlayer.currentPosition`, which stands at 0
    until Android's mixer has taken some; all of a shorter sound). Only an error, or 12 s without any step, makes a player fail; then the
    phone's own sound is tried. Right before a player is given up it is looked at once more: in the car test one needed 13 s to move, and
    while the 12 s were being logged, which alone took 4.5 s there, its sound came out and was cut off after 1.75 s of its 4.3 s
    (24 December 2026).
  - **Waiting isn't deciding:** the runtime waits 5 s for its own sound, since the next alert waits too. A sound still on its way goes on, the
    ring counts as unheard until it comes out (`RingProof.later`, `AlertRuntime.heardLate`), and a try in between waits for it instead of
    starting anew. One that didn't start within 55 s never does: the next try is due by then, and nothing rings late after a phone slept.
    One that has begun to come out is waited for once more, however late that was.
  - **One sound for the alerts of one moment, that of the one that must be heard first** (`RingRank`, the one order for posting, for the
    glucose notification's front and for the sound: like an alarm, then severity, then level → rate → no data). New alerts and those tried
    again are posted in that order, and only the first one's sound counts for the others: a *Very low* never counts as rung because a
    *Falling fast* sounded. A milder alert that comes while a more urgent one's sound is on its way waits for that sound; when it comes out, it was
    heard for all that wait for it. So does one that is as urgent and has the same sound, such as two pump alarms. An escalated *Very low*
    is an alarm and doesn't wait for the plain one's sound. A test alert waits for a real one, and no alert for a test. A sound that another
    one ends before anybody heard it is still due; only the person's own answer, or the alert's end, says otherwise.
  - **An answer is its own alert's only.** *Mute* on a *Low* stops its sound, also when a pump alarm waits for that sound: the pump alarm was
    heard by nobody, so it rings within a minute, by itself. *Mute all* and opening the app answer every alert.
    *Close* on an alarm's page answers none: it stops the sound, Sukrara's own and Android's, and what nobody had heard yet rings within a
    minute: with the next reading, at the soonest 10 s after it rang, else after 60 s (`RingProof.close`, `AlertRuntime.closed`). It stops only the ring that the
    page was for: another alert, or a new try of the same one, may begin as the touch is on its way. `RingProof` alone says which ring that is
    (`rangAfterClose`), by a clock that never jumps: a ring begins for it right before its post, and *Close* comes before that or after. Android's sound counts as rung when System UI asks for it, and there *heard* takes longer:
    it plays an alarm only 0.7 s after asking (0.5 s any other alert), so that music can go down first, also when there is none (the bench's
    log: *notification will be delayed by 700ms*;
    [`NotificationPlayer`](https://android.googlesource.com/platform/frameworks/base/+/refs/tags/android-16.0.0_r1/packages/SystemUI/src/com/android/systemui/media/NotificationPlayer.java)). So one closed less than 1.5 s into its sound, 2.25 s after it was asked for, is due again;
    a tone picked in Android's settings never asks, and goes by when it was seen to start. Not known: when a very slow phone's sound begins.
    *Close* before those 0.7 s are over can't take the sound back: Android starts it and stops it at once.
    A tone that starts over by itself goes on until something stops it (left: with *Separate alert notifications*, for *Sensor ended* like an
    alarm, and when Android ends the app, nothing of Sukrara's does after 10 s): *Close* does, whoever plays it (the car test, 24 December: 7.3 s more
    of Argon after *Close*, as the page only closed then).
  - **Whether an alert was heard is said of that ring, never of its group or by the clock alone.** What is on the shade is no sign: the
    presenter shows a milder alert as a line under the one that rang less than 10 s ago, and `RingProof` says whether that one's sound did
    for it. It did only if it goes first by `RingRank`, somebody heard it and nobody stopped it since (a vibration is none for an alert that has a sound); else the line rings by Sukrara's own player, or waits for the
    sound that is still on its way. The end of a full-screen ring's 10 s belongs to that ring (a try has its firing's id), a post without
    sound leaves it its time, and a swipe that is told late leaves the sound of the alert that rings by then.
  - **Only the runtime stops a sound, and before it asks Android for anything.** Taking a notification away may run seconds late, on a thread
    that was given up, when the next alert of the same place sounds already: a *Low* that became a *Very low* could silence it (found in
    the car test's log, never seen). So the presenter's calls change notifications only.
  - **Completed is said by the clock:** Android's player reports its end when the rest of the sound should be over, while up to 0.5 s of it is still
    in the mixer (AOSP
    [`NuPlayerRenderer`](https://android.googlesource.com/platform/frameworks/av/+/refs/heads/main/media/libmediaplayerservice/nuplayer/NuPlayerRenderer.cpp),
    `postEOSDelayUs`); half of Sukrara's sounds are shorter than 1.5 s. So the player is let go 3 s after its end. One that ends before its
    position moved at all may never have sounded, and nothing can tell any more (a stopped track has no position,
    [`AudioTrack::getTimestamp`](https://android.googlesource.com/platform/frameworks/av/+/refs/heads/main/media/libaudioclient/AudioTrack.cpp)):
    after those 3 s the phone's own sound is tried. On a very slow phone that can be a second sound; none would be worse.
  - **How long it sounds** is what came out, added up (10 s; 2.5 s in a call), and by the clock twice that at most once it was heard. The
    position alone doesn't say it: most of Android's alarm tones start over by themselves (`ANDROID_LOOP`) and never report an end.
  - **The phone as it is when the sound starts:** whether somebody is on the phone, the volume and Do Not Disturb are asked again then, since up to a
    minute may have passed.
  - **One vibration per app:** Android's `cancel` ends whatever Sukrara vibrates, a newer ring's too. So a ring that goes leaves the vibration
    to the one that comes if that one vibrates, and an answer ends it without waiting for the player.
  - **Do Not Disturb, as Android decides it for the notification** (the bench, 24 December 2026, and the source of Android 13 to 17).
    While a mode is on `AudioManager.getRingerMode()` says *silent* to every app, whatever the phone is set to
    ([`ZenModeHelper.RingerModeDelegate`](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/android16-release/services/core/java/com/android/server/notification/ZenModeHelper.java)),
    and Sukrara took that for the person's own switch: every alert at notification volume was silent in the car, and those like an alarm
    didn't vibrate. Android's notifications go by the switch itself, which it keeps in `Settings.Global.MODE_RINGER`, so Sukrara reads that
    while a mode is on (`PhoneSound.ringer`). *Alarms only* turns it to silent, so an alarm rings without vibrating there, as Android's do.
    A mode that takes no overrides (Android 15) says so only in the text of its policy (`AlertCategory.Dnd`).
  - **A mode that lets reminders through, or an override, but no alarms:** Android drops an app's own `USAGE_ALARM` sound and vibration then
    (`applyRestrictions`), and its notification sounds always. The vibration goes as a call's (`USAGE_COMMUNICATION_REQUEST`), which gets
    through; Sukrara's own player can't sound. The other kinds that could (a call's tones, accessibility's) have a volume of their own, may
    play in the car, and Android 17 blocks them from the background. Android Auto spares notifications on a channel of the ringtone's kind, so
    one of those might sound there: not measured (#377).
  - **Where only the vibration comes out** (that mode, or alarm volume 0; `OwnRing.VIBRATES`) an alert is tried three times in all, a minute
    apart, and then its own repeat is next: a high can last for hours, and each try would vibrate again. When the car disconnects or the
    alarm volume goes up after that, it rings at that repeat and not within a minute. *Recent activity* says *only vibrated*. A Garmin watch
    buzzes at each of the three and at the repeat, which nobody could hear before either (`AlertUiState.wristAgain`). A pump
    alarm and *Sensor ended* have no repeat, so they go on as below.
  - **Nobody has rung** either where Android lets no alarm be heard (alarm volume 0, Do Not Disturb without alarms) while the alert itself is
    set to notification volume; or, from Android 17, without a foreground service or a screen of Sukrara in front: that sound is stopped,
    so that nothing sounds on that no answer reaches. Where no sound could start the vibration is all there is, and it goes on until it
    ends or is answered.
  - **Compared for the slow phone:** longer limits (the same fault on a slower phone, and every other alert waits as long); a player kept
    ready beforehand (saves only the first of the two waits: Android makes the decoder after the start); Sukrara's own `AudioTrack`, which would
    tell every frame (its own decoding of any sound the person may choose, a second path that must be as safe as this one).
  - **A ring is saved as rung only after that.** The followers are told first; the alarm stays a minute away until then. A ring
    nobody could sound is saved as still due (`AlertRecord.unheard`) and rings again a minute later, also in a new process, until it is
    heard, the person answers it (opens the app, swipes it away, *Mute*, *Remind less*) or it is over. What the person does never
    makes one ring, not even another alert's: that one waits for its minute.
  - **How long it stays due.** A glucose alert, unless it only vibrates (above): until the newest reading is 15 min old. The rules end it then, but the wearer's alerts on a
    follower's phone end only by the wearer's word, which never comes while that phone is offline: there it only stops ringing, 15 min
    after the reading it rang for, and newer readings don't bring it back (the wearer's repeat does, and rings by itself). *No data*
    goes on, being still true. A follower's pump alarm: as long as fresh pump data has it (`PumpAlarmsNow.fresh`), at once as
    that data arrives, and for 15 min from its first ring also when the data turns old: a wearer who goes out of reach with a blocked
    pump is when a follower needs it. A phone that comes back hours later waits until it hears that the alarm is still open. *Sensor
    ended*: 15 min from its ring, since it has no data that ages, and longer would ring for a sensor that may be replaced; after that the
    notice stays up without sound.
  - **Known gaps:** a new process on a follower's phone doesn't try the wearer's alerts again, their next repeat rings (5 min later for a
    *Very low*); and an unheard *Very low* that becomes a *Low* rings as one also where another app is set to ring the lows.
  - **An answer comes first:** a tap, a swipe, a button, *Mute all* or opening the app is told to `RingProof` before the runtime takes it in
    (which waits for its turn), so nothing sounds after it, neither Android's sound nor Sukrara's, and Sukrara's stops if it plays:
    it hangs on no notification that a tap takes away. "Opening the app" is never read from Android's `onResume`: without a
    screen lock Android resumes Sukrara as the alarm itself wakes the screen, sometimes before it asks for the sound, and the alarm
    would silence itself. An intent of the person's or the first touch counts (`OpenedByPersonActivity`; TalkBack's swipes
    between items don't, they look like the focus it sets by itself). In a car only the touch, or an intent with Sukrara's own mark: Android
    Auto opens Sukrara with the very intent of the phone's icon (docs/58 *A tap on the card and an alert*). Highs and lows share a slot, and an answer about one leaves the other's sound. Each notification has its own
    ring: as *Sensor ended* or one pump alarm goes, another that rings in the same moment isn't answered.
  - **Android that hangs:** a post and the alarm have a time limit (`TimedCalls`: 3 and 1 s). When a post's is over Sukrara rings at once; a
    post that lands late is made silent. Sukrara's own sound needs none: nothing waits inside its calls, and it waits neither for the
    music to stop (1.8 s on the bench) nor for the vibration.
  - **While a speech recogniser listens (#200; measured 2026-12-26 on emulators with Android 14 and 16, Google's real recogniser):** Android plays no
    notification's sound, an alarm's neither, while an app has the phone's sound to itself (`AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE`), from Android 15 on
    only if that app records too
    ([`NotificationAttentionHelper.playSound`](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/android16-release/services/core/java/com/android/server/notification/NotificationAttentionHelper.java),
    [`AudioService.shouldNotificationSoundPlay`](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/android16-release/services/core/java/com/android/server/audio/AudioService.java)).
    Google's recogniser (`com.google.android.tts`) takes it so for as long as it listens; Android's own on the phone (`com.google.android.as`) takes none.
    The alert vibrates at once, and its sound is Sukrara's own, 3.0 to 3.4 s after the post instead of 0.8 to 1.0 s. A notice that isn't an alert has no
    player behind it: *Sensor ended* made no sound at all.
    - **`AboutToSound`** says that a sound is about to be asked of Android, so that Sukrara's own microphone (the treatment form's) can give way: first of
      all in a ring (`AlertNotifier.awake`: before the phone is kept awake, the alarm, the turn, the drawing, the removal of the last one for a watch and
      the post; a test alert too), and right before a notice that sounds (`SoundGap`). Never for a post that is meant without sound: the value now is
      posted at every reading.
    - It is a number put down. Who reads it does so on another thread: no ring waits for it or fails with it, and with nobody listening nothing
      changes (`AlertWhileItListensTest`).
    - **Said though nothing sounds:** for a ring that Do Not Disturb, its channel, *No sound* or *Vibrate only when unlocked* keeps quiet, for a second
      alert that shows as a line, for a notice on a channel that only vibrates, and for *Sensor ended* where no data is off. What will sound is only
      known later. The alert is the same; the microphone stops for nothing.
    - **Not said, and without need:** *No data* before the first unlock (the form can't be open), *Sukrara isn't monitoring* (the app is ending, the form
      with it), the sound picker's preview and Sukrara's own player (no focus keeps an app's own player quiet).
    - **With it:** 0.8 to 1.1 s, played by Android itself, 1.05 and 1.24 s with the microphone opened right before; *Sensor ended* 0.8 to 0.9 s. On a phone
      locked with a PIN 1.20 s (Android 14) and 1.45 s (16); with nobody listening it takes 1.0 to 1.25 s there. **Slower with it** in one case: the form
      closed just before the alert, 1.20 instead of 0.92 s (Android 14) and 0.99 instead of 0.92 s (16). Each number is one ring, on an emulator
      without a speaker, up to the player's start.
    - **Told to stop, Google's recogniser beeps** (0.5 to 0.7 s, `USAGE_NOTIFICATION_EVENT`, as an alert at notification volume), from 0.7 s before the
      post to 0.5 s after it. The beep passes for no alert (*Another app's beep is no alert*, above; `AnotherAppsBeepTest` has beeps at these times):
      Sukrara's own sounds count only by System UI asking for them, and beside a sound picked in Android's settings the beep is music where the channel's
      is sonification. Before #431 one low at notification volume made no sound at all that way (by the code and the times: Android 14, Sukrara just
      started again, its own form listening, without `AboutToSound`).
    - **Another app that listens** through Google's recogniser can't be told, and there it is as it was (#432; an app made for this, Sukrara's form
      never open): a very low came 3.1 to 3.2 s after its post, and *Sensor ended* made no sound.
  - **Not known:** whether the phone's speaker is heard in a car. The bench had Android Auto on an emulator, with a lab app; no real car.
  - **Compared:** always Sukrara's own player (needs channels without sound: everybody's choices lost, and no sound at all when
    the app dies after the post); only where a car is known (`CarConnection` says so 7 s late, and it misses calls, watches and
    a hang).
  - **Not seen:** whether Android vibrated. A ring that only vibrates is vibrated again only in a call or a known car. The
    wearer's own sensor notices, the set's reminders, the checklist and the alarm before the first unlock aren't proven.
- **Ask from a test alert, not from Android's settings (#183, 2026-11-11, the owner on the phone).** The first version
  (*Open the setting*, then *It's off* / *Keep it on*) was misread: *Open the setting* lands on Android's *Use
  notification cooldown*, not on the switch the text names; the two answers weren't a pair (one describes Android's
  setting, the other an action) and didn't cover what the person sees (cooldown off, the switch greyed out or missing);
  nothing said which to pick. A wrong answer is a safety problem: *It's off* while the switch is on mutes every alert
  sound while the phone is unlocked; *Keep it on* while it's off rings each alert twice (the 2026-10-18 double-sound
  bug). Now the item asks what the person hears: *Test the sound* posts the real test alert (`AlertNotifier.showTest`
  with `ownUnlockedSound = false`: Sukrara's own unlocked sound stays off, so the test shows Android's behaviour alone)
  on the first alert that is on whose channel sounds and vibrates, alarm level first (`NotificationCooldown.testKind`:
  Android drops the sound only where there is a vibration, so a test on a channel without one would sound either way);
  then *What did the test alert do?* *I heard it* / *It only vibrated*, both what the person observed. The answers show
  only once a test went out (or an answer exists, to change it). The test waits, saying why, while it couldn't show
  Android's behaviour (`SoundTest`): no alert on; a Do Not Disturb mode on (its silence isn't the setting's); the phone
  on vibrate or silent, or the test alert's stream at 0 (`AudioManager`; a ringer-mode change re-reads it). *Open
  Android's setting* shows after *It only vibrated*, as the way to turn the switch off (then test again). The stored
  values changed to `heard` / `vibrated` (no backwards compatibility: an earlier `off` / `app` reads as not answered, so
  a phone that answered the old question is asked again, on purpose). The button is *Test the sound*, not *Send a test
  alert*, so it isn't confused with the reliability page's test of what gets through. Left out: a recommended answer
  (there is none: the answer is what the phone did); reading the switch (Android forbids it).
- **The alarm channels' Do Not Disturb override needs access (#15, 2026-11-10, from the AOSP source, main).**
  `PreferencesHelper.createNotificationChannel` keeps an app's `setBypassDnd(true)` only when the app holds Do Not
  Disturb access as the channel is created or updated (`if (existing.getUserLockedFields() == 0 && hasDndAccess)`), so
  `alert_alarm.*` channels created before the person granted access never overrode a mode that silences alarms. The
  app now declares `ACCESS_NOTIFICATION_POLICY` (to be listed under Do Not Disturb access), the checklist has *Alarms
  in Do Not Disturb* (while a kind rings like an alarm; Fix opens `ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS`), and
  every checklist read creates the channels again once access is granted and an alarm channel doesn't override yet:
  the existing ids take the bypass, and a channel the person edited keeps their choice (Fix then opens its page; no
  versioned ids needed). `ACTION_NOTIFICATION_POLICY_ACCESS_GRANTED_CHANGED` is registered-only, so the resume refresh
  is what catches the grant. Not checked on an emulator yet (DND on, very low after granting). Superseded by #184 below:
  the override is no longer a checklist requirement and no longer the default.
- **Do Not Disturb and Focus are respected by default (#184, 2026-11-11, the owner's decision).** #15 left a question
  open: a mode that doesn't allow alarms mutes Android's alarm volume, so even an alarm channel that overrides Do Not
  Disturb shows and vibrates without sound; should Sukrara find a sound path around it? The owner: *"By default respect
  the user decision to mute notifications, including focus and do not disturb. But also allow them to get
  notifications from Sukrara anyway. Ideally I expect the OS should handle these exceptions."* And the checklist item
  stays, as a plain statement of where things stand with one easy button, never a fault or a nag. So:
  - **Default:** no override and no sound path of Sukrara's own around a mode. A new alarm channel is created without
    `setBypassDnd` (`AlertChannels.configure(…, bypassDnd)`), and creating the channels again keeps each one's override
    as it is (`Channels.create` passes the existing value), so a choice made in Android's own settings stays. The
    alerts that ring like an alarm still ring where the mode allows alarms (Android's default policy does; `USAGE_ALARM`
    / `CATEGORY_ALARM` are alarms to `ZenModeFiltering`): the mode's own exception, set by the person.
  - **The status:** `AlertRequirement.AlarmsInDnd` became `DoNotDisturb`, never missing (no banner, no *Missing*, no
    red, a moon instead of a tick in setup): *Sukrara doesn't alert in Do Not Disturb* / *Sukrara alerts in Do Not
    Disturb* (`DndStatus.through` = every alarm channel of the alerts that are on overrides, `DndHold.through`: what
    Android holds, not a stored setting) with *Let Sukrara through* / *Don't let Sukrara through*
    (`AlertReadinessSource.letThroughDnd`). On: without Do Not Disturb access, Android's access list (the grant seen on
    the way back applies it, only when the button sent the person there); with it, `AlertChannels.setDndBypass(true)`
    at once (#15's move for edited channels, unchanged). Off: `setDndBypass(false)`, which needs no access (an edited
    channel moves to a new id without the override). A channel whose sound Sukrara can't read opens its own page either
    way. Where the choice is stored: in Android's channels, not in Sukrara's settings (so no schema entry on Android);
    the Mac stores its choice (`alerts.throughFocus`) because macOS has no per-app override an app can set.
  - **A mode on now** is shown, never flagged: `AlertChannel` no longer counts Do Not Disturb (it is only a blocked or
    lowered channel now, *Alert sound*). `DndHold.held` says whether the alerts in use make a sound under the current
    policy (total silence: none; Alarms only: the alarm-level ones; Priority: alarm-level ones where alarms are allowed,
    override or not, as the alarm volume is muted otherwise; notification-volume ones where reminders are allowed or
    their channel overrides). Some / all held → the item adds *Do Not Disturb is on now: [some of] Sukrara's alerts make
    no sound until it ends.*, home shows *Do Not Disturb is on: [some] alerts make no sound* under the card with
    *Change* (Settings › Alert reliability), in the neutral colours, like the night-alerts line.
  - **Mac (Focus), the same:** alarms (and escalated alerts) post `.timeSensitive` only when the person lets Sukrara
    through (`alerts.throughFocus`, off by default) and macOS allows it (`TimeSensitive`); `FocusStatus` /
    `FocusChoice` in setup's notification step and Settings › Alerts with the same words (*Sukrara doesn't alert during
    a Focus* / *Sukrara alerts during a Focus*, *Let Sukrara Through* / *Don't Let Sukrara Through*; *Open Notification
    Settings* while Time Sensitive is off for Sukrara, *Open Focus Settings* on a build without the entitlement). The
    panel's Focus warning went (it was a nag on every build without a profile). Left out: saying on the Mac when a Focus
    is on now (macOS tells an app only through the Focus Status capability, `INFocusStatusCenter`, and its own
    permission prompt; not worth a new prompt for a status line).
  - Left out: a sound of Sukrara's own while a mode mutes the alarm volume (the owner's decision); overriding the
    notification-volume channels too (they follow the mode's reminders, as since 0.11.4; the person picks *Alarm* for
    an alert that must come through); a stored "let through" on Android (Android's override is the truth, and a choice
    made in Android's settings must show as it is). Alert rules and `contracts/alerts/scenarios` don't change: this is
    delivery.
- **Two sounds at once after an app update (2026-10-18, user report).** Measured on the Pixel (`dumpsys audio`,
  `notification_alert` events): every Sukrara update made SystemUI start two players within 0.5 s, the system
  default sound (`USAGE_NOTIFICATION`, LSPosed's "Module update complete" notification, channel
  `lsposed_module_updated` of package `android`, posted because Sukrara is an LSPosed module) and the alert sound
  (`USAGE_NOTIFICATION_EVENT`, `alert_n_high`). The update kills the process and removes its notifications; the new
  process started with an empty engine and took the ongoing high for a new one, so it rang again at once. Not the
  cause: every alert channel already had its own `content://…alertsound/<kind>` sound, alert notifications set no
  sound/defaults/group of their own, the app plays nothing itself outside the settings preview, and a normal repeat
  (12:34) started one player only. Fix: `AlertEngine.snapshot()` is saved after every evaluation and
  `restore()`d on the first attach of a process; the alerts that were up come back silently (a group member with
  `GROUP_ALERT_SUMMARY`, what `NotificationCompat.setSilent` does) and the repeats keep their times. After the fix a
  reinstall started only LSPosed's player and logged "resumed High (no sound)". LSPosed's own sound stays (another
  app's channel; the user can silence it in Settings → Apps → Android System → Notifications). Guards:
  `AlertEngineTest.restartResumesWithoutRingingAgain`, `AlertNotifierTest` (every channel has its own sound, no
  sound/group on the alert, the re-shown alert is silent; Robolectric, runs with `GALLERY_JAVA_HOME`). The Mac had the
  same restart gap (relaunch or update of Sukrara.app rang an ongoing alert again): it now saves the snapshot in
  UserDefaults `alertEpisodes` after every evaluation and restores it at launch (seeded with the last stored reading),
  re-posting the alerts that were up with the same identifier and no sound; same tests in `-alerts-selftest`, and the
  shared timeline event `restart` (SPEC §7, `episodes.txt`) runs on both engines.
- **Mac Time Sensitive** needs `com.apple.developer.usernotifications.time-sensitive`, which only a provisioning
  profile grants (`Bundle/bundle.sh` signs with `app-profile.entitlements.in` when it finds one, #19). The app reads
  its own entitlement and the person's setting (`TimeSensitive`): alarms are `.timeSensitive` when both allow it,
  `.active` otherwise, and the panel / setup / Settings › Alerts say which.

## Alert UX round f30 (2026-10-22)

The user's feedback on 0.11.38: two kinds of buttons on the notification, mutes that never end, a high's mute that
could hide the low after insulin, no global mute, very low / extremely high exceptions, "60 min" texts.

**Added to Sukrara** (Android + Mac, SPEC §2, scenarios `actions.txt` / `devices.txt`):
- Exactly two notification actions, *Mute…* (one direct reply / text input with the lengths as choices) and *Relax*
  (was *Slow down*; the interval in the secondary text), per Android's guidance (up to three actions, none
  duplicating the tap; RemoteInput choices).
- Mute / Relax per side, covering very low and extremely high, ending at their time or back in range by a margin
  (10 mg/dL for 10 min, settings `backMgdl` / `backMin`), not with the episode.
- *Mute all* (30 min … 8 h, Never, custom) on the Android home card and the Mac dropdown, a *Muted* pill on every
  card surface, the Mac menu bar's bell.slash.
- One duration formatter per platform (`Durations`, fixture `poc/spikes/durations/durations.json`) and a `durations`
  check: on the code before this round it reported 98 hand-written minute texts.

**Discarded**: an *Until tomorrow morning* length (8 h covers a night without clock rules); ending a mute when merely
back in range (the user: glucose oscillates at the edge); the one-tap *Mute 30 min* button beside *Mute for…* (the
mixed chip styles the user found confusing); the very-low / extremely-high exception (the user's decision).

## Code

| Where | What |
|---|---|
| [`poc/spikes/alerts/SPEC.md`](../poc/spikes/alerts/SPEC.md) | the shared contract: kinds, mutes, settings JSON, `alert` event, platform notes |
| `poc/spikes/alerts/sounds/` | `gen.py` (packs), `preview.py` (the sound test page, inline or for the site) |
| `showcase-android/…/alerts/` | `AlertEngine` (pure rules), `AlertSettings`, `Alerts` (roles, timer, mirroring), `AlertNotifier` (channels), `AlertSounds` (provider + preview), `AlertHaptics` |
| `showcase-android/…/ui/AlertsScreen.kt` | settings screen; Settings → Alerts (wearer), home → Alerts (follower) |
| `menubar/Sources/GlucoseBar/Alerts*.swift` | the Mac engine, window and self-test |

Debug (`DebugReceiver`, adb only): `--es alertTest high` fires one alert (and sends it to followers) and
`--es alertFeed '204,-0.5'` runs a made-up reading through the rules, both **debug builds only** (the release
app never shows an alert that isn't real; test them on the emulator), `--es alertSettings '<json>'`; the reply has
`alerts` (settings, state, last events). Mac: `-alert-test`, `-alert-feed`, `-alertsSnapshot`.

## Open

- **Not a medical device.** Alerts depend on the phone being on, the app not being killed, and Do Not Disturb. The
  very low can't be set to bypass DND unless the user allows alarms.
- macOS Time Sensitive needs a provisioned build (Developer ID profile, docs/20-publishing.md): breaking through a
  Focus is checked by hand (QA.md Q8).
- The follower's local "no data" uses its own threshold even when mirroring.
- Mirroring over Bluetooth only (no internet) between two real phones wasn't run; the emulators have no Bluetooth.
