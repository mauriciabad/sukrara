# MiniMed fake

A stand-in for MiniMed Mobile on an emulator, so Sukrara's MiniMed notification channel can be tested without a pump
([docs/51](../../docs/51-minimed-source.md) "Debug-only fakes", [docs/49](../../docs/49-minimed.md) "The notification").
App `app.mauri.sukrara.fake.minimed`, label *MiniMed fake*. Test tool only: never on a real phone, never in a release.

It posts MiniMed's status notification as docs/49 measured it: id 7777, channel `STATUS_CHANNEL_ID_FAKE`, an ongoing
foreground service, a custom big view `layout/system_status_notification` with **MiniMed's view ids**, the title
`"<arrows> <value> <unit>"` (`" <value> <unit>"` when steady), the text `"<active insulin label> <amount>"`, the
shield as the large icon (117 × 126). Everything else is **synthetic**: our own layout, our own words in English,
Spanish and German under the **resource names MiniMed uses** (`BC_UNITS_MG_PER_DL`, `BC_STATUS_ABOVE_400_MG_DL` and
its `_NU` / `_NO_LINE_BREAK` forms, `BC_STATUS_UPDATING`…, plus `BC_STATUS_WARM_UP` for the warm-up message, a
name of ours), our own arrows `sg_rate_{1_arrow,2_arrows,3_arrows}_{up,down}_{black,white}` and our own shield
`pump_auto_mode_shield`. So a reader that takes everything from the app by name (createPackageContext → vocabulary →
`RemoteViews.apply` → parser → self-check) runs end to end on the fake's resources.

## Build and install

```sh
export ANDROID_HOME=~/Library/Android/sdk JAVA_HOME=$(brew --prefix openjdk@21)/libexec/openjdk.jdk/Contents/Home
apps/android/gradlew -p tools/minimed-fake :app:assembleDebug :app:assembleRenamed
E=emulator-5554                                              # your emulator's serial: always -s, never a phone
adb -s $E install -r -d -g tools/minimed-fake/app/build/outputs/apk/debug/app-debug.apk   # -g: notifications allowed
adb -s $E shell dumpsys deviceidle whitelist +app.mauri.sukrara.fake.minimed               # broadcasts may start it
```

The app has one page (*MiniMed fake*), for Sukrara's *Open MiniMed Mobile*. Both entry points of the commands need `android.permission.DUMP`, which adb's shell has and apps don't: only adb drives the fake.

## Commands

Every command describes a whole post; what it leaves out takes the default. Send it as a broadcast:

```sh
F="adb -s $E shell am broadcast -n app.mauri.sukrara.fake.minimed/.FakeReceiver"
```

or, the same extras, as `adb -s $E shell am start-foreground-service -n app.mauri.sukrara.fake.minimed/.FakeService …`
(works without the `deviceidle` line).

| Extra | Values | Default |
|---|---|---|
| `--es state` | `value` `high` `low` `novalue` `updating` `reconnecting` `message` `warmup` | `value` |
| `--ei mgdl` | the glucose in mg/dL (1–999; outside 40–400 the post shows it anyway, for testing refusals). For `low`: `50` = the 50 limit, anything else 40 | `137` |
| `--es unit` | `mgdl` `mmol` (mmol/L = mgdl / 18.0182, one decimal, the language's separator) | `mgdl` |
| `--ei arrows` | `-3`…`3`: the trend arrows (`sg_trend` + the title's `↑` / `↓`); 0 hides `sg_trend` | `0` |
| `--es iob` | active insulin, `1.250` style; shown with the language's separator, `---` while reconnecting | `1.250` |
| `--ez shield` | `auto_mode_shield` shown and the large icon set | `true` |
| `--es mark` | `none` `square` `dot`: a mark of ours over the shield, in the layout and the large icon: another picture, as MiniMed shows when the pump's state changes (which picture means what isn't known) | `none` |
| `--es message` | the text of `state message` | `BC_STATUS_NO_SENSOR_SIGNAL` |
| `--es form` | the high / low phrase's form: `plain` (with a line break), `nu` (no unit), `nolinebreak` (unit apart) | `plain` |
| `--es lang` | `en` `es` `de` (any language tag; others fall back to English): every word and number in that language | the emulator's |
| `--ez double` | docs/49's double post: the previous post's glucose with this post's active insulin, then 1 s later this post | `false` |
| `--es layout` | `renamed`: posts `system_status_notification_renamed`, where `sg_value` is `sg_reading` | `status` |
| `--ez cancel` | takes the notification down and stops the service | `false` |

```sh
$F --ei mgdl 137                                            # " 137 mg/dL", Insulin on board 1.250 U
$F --ei mgdl 168 --ei arrows 1 --es iob 2.350               # "↑ 168 mg/dL"
$F --ei mgdl 92 --ei arrows -3 --es unit mmol --es lang es  # "↓↓↓ 5,1 mmol/L", Insulina a bordo 1,250 U
$F --ei mgdl 137 --es lang de --es iob 0.500                # Insulin an Bord 0,500 IE
$F --es state high                                          # "Over 400 mg/dL"
$F --es state high --es unit mmol --es form nu --es lang de # "Mehr als 22,2"
$F --es state low                                           # "Under 40 mg/dL"
$F --es state low --ei mgdl 50 --es unit mmol --es form nolinebreak   # "Under 2.8 mmol/L"
$F --es state novalue                                       # "--- mg/dL"
$F --es state updating --es lang es                         # "Obteniendo datos…"
$F --es state reconnecting                                  # "Looking for the pump…", active insulin "--- U"
$F --es state message                                       # "Sensor out of touch"
$F --es state message --es message "'Calibrate soon'"       # any text (quoted twice: adb's shell, then the device's)
$F --es state warmup --es lang de                           # "Sensor wird vorbereitet"
$F --ei mgdl 137 --ez shield false                          # automatic mode off: no shield
$F --ei mgdl 137 --es mark square                           # the same glucose, another picture: Sukrara asks CareLink
$F --ei mgdl 150 --ei arrows 1 --es iob 2.000 --ez double true   # 137 with 2.000 U, then 1 s later ↑ 150
$F --ei mgdl 137 --es layout renamed                        # the layout without sg_value: a reader falls back or refuses
$F --ez cancel true                                         # gone
adb -s $E logcat -s MMFAKE                                  # what it posted, and any refused command
```

### Pump alerts (#288)

`--es alert "<header>"` posts a pump alert instead: an alerting post (not ongoing) on the high-importance channel
`PUMP_NOTIFICATIONS_FAKE`, layout `alarm_alert_notification_big` with MiniMed's view ids (`notification_header`,
`notification_detail`, `notification_time`, `notification_sg_value`, `notification_sg_units`, `notification_icon`).
The header is the text given. Sukrara loads the alert titles from the fake by MiniMed's resource names, and the fake
carries three of them in our own words (`BC_SID_INSULIN_FLOW_BLOCKED` *Flow stuck*, `BC_SID_LOW_RESERVOIR_TEXT` *Little
insulin left*, `BC_TITLE_LOW_SG` *Sensor low %s*; es / de too): post one to see it read as its kind (a blocked flow, low
insulin, a glucose alert that is no pump alarm), anything else to see the generic alarm and its diagnostic line. No
service involved.

| Extra | Values | Default |
|---|---|---|
| `--es alert` | the header's text | — |
| `--es alertDetail` / `--es alertSg` | the detail line / a glucose beside it (`mg/dL`) | empty |
| `--ei alertId` | the post's id: several alerts at once | `1001` |
| `--ez alertCancel` | takes the post `alertId` down (the alarm clears) | `false` |

```sh
$F --es alert "'Flow stuck'"                               # quoted twice: adb's shell, then the device's
$F --es alert "'Something new'" --ei alertId 2              # a generic pump alarm; Sukrara's log gets its line
$F --ez alertCancel true --ei alertId 2
```

### The fake "updated"

`assembleRenamed` builds version 2 of the same app, whose `system_status_notification` has `sg_value` renamed to
`sg_reading`: the id no longer exists at all, as after a MiniMed update that renamed a view. Installing it over the
debug build is what Sukrara's self-check must catch (a new version code → check → *not recognised*):

```sh
adb -s $E install -r -g tools/minimed-fake/app/build/outputs/apk/renamed/app-renamed.apk     # "update" (v2)
adb -s $E install -r -d -g tools/minimed-fake/app/build/outputs/apk/debug/app-debug.apk      # back to v1
```

## With Sukrara

Sukrara's debug build reads it after `MINIMED --es package app.mauri.sukrara.fake.minimed` (docs/51; `<queries>` in
its `src/debug` manifest). The manual walk is docs/QA.md's MiniMed section.

## Self-check

[`check.py`](check.py) runs the fake against the spike's parser ([investigations/216-minimed/notif-reader](../../investigations/216-minimed/notif-reader)):
the spike's self-test over the fake's resources, then every language × unit × arrow and every state posted live and
read back from the spike's listener, then the renamed build (its self-test must fail). It undoes its setup and
uninstalls both apps (`--keep` leaves them).

```sh
apps/android/gradlew -p investigations/216-minimed/notif-reader :app:assembleDebug   # plus the fake's two APKs above
emulator -avd <an AVD> -read-only -no-window -no-audio -port 5580 &   # any emulator; -read-only keeps nothing
python3 -I tools/minimed-fake/check.py emulator-5580
```
