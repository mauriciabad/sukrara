# Dexcom fake

A stand-in for the Dexcom G7, ONE+ and G6 apps on an emulator, so Sukrara's reading of their notification
([contracts/sources/dexcom-app](../../contracts/sources/dexcom-app/generate.py)) can be tried without a sensor. App
`app.mauri.sukrara.fake.dexcom`, label *Dexcom fake*. Test tool only: never on a real phone, never in a release.

It posts the glucose the way those apps do: a custom layout, collapsed and expanded, with **their view ids**, on the channel
`channel_alerts` that the alerts use too, without a title. Everything else is **synthetic**: our own arrangement, our own
words in English and Spanish under **their string names**, our own arrows under **their picture names**. So a reader that
takes everything from the installed app by name runs end to end on it.

What it keeps on purpose, because a reader can fall for it: hidden arrows that already hold a picture, a unit that says
mg/dL until it is set (G6), a banner with a limit in mg/dL, a count of setting conflicts, an alert with a limit as text,
and *Fake is on*, the app's other always-on notification.

What it can't show: when a real Dexcom app posts, how it looks, or what it does out of range.

## Build and install

```sh
export ANDROID_HOME=~/Library/Android/sdk JAVA_HOME=$(brew --prefix openjdk@21)/libexec/openjdk.jdk/Contents/Home
apps/android/gradlew -p tools/dexcom-fake :app:assembleDebug :app:assembleRenamed
E=emulator-5554                                              # your emulator's serial: always -s, never a phone
adb -s $E install -r -g tools/dexcom-fake/app/build/outputs/apk/debug/app-debug.apk        # -g: notifications allowed
```

`app-renamed.apk`, installed over it, is the app "updated" (version 2) with the glucose's view under another name in the
G7 layout: Sukrara's self-check must fail and nothing may be read.

## Commands

Every command is one whole post; what it leaves out takes the default. Only adb can send them.

```sh
F="adb -s $E shell am broadcast -n app.mauri.sukrara.fake.dexcom/.FakeReceiver"
```

| Extra | Values | Default |
|---|---|---|
| `--es app` | `g7` (also ONE+) `g6`: whose layout, words and arrows | `g7` |
| `--es post` | `glucose` `running` (*Fake is on*) `alert` (a limit as text) | `glucose` |
| `--es state` | `value` `high` `low` `empty` (no number) | `value` |
| `--ei mgdl` | the glucose in mg/dL, shown as it is given | `137` |
| `--es unit` | `mgdl` `mmol` `none` `left` (G6: the layout's own mg/dL stays) | `mgdl` |
| `--es text` | this text in the number's place, whatever it says | |
| `--ei trend` | `-3`…`3`, `9` = no arrow | `0` |
| `--es status` | `signalLoss` `sensorIssue` `sensorEnded` `sensorFailed` `warmingUp` `noReadings`, or any text | |
| `--ez urgent` | the urgent low soon banner, with 55 in it | `false` |
| `--ei conflicts` | the count of phone setting conflicts | `0` |
| `--ez silenced` | the silenced icon | `false` |
| `--ez ongoing` | `false` as newer versions post it | `true` |
| `--es lang` | `en` `es`; numbers in any language's form | the emulator's |
| `--ei old` | posts this glucose first and the new one 2 s later | |
| `--ez burst` | posts it three times at once, as a new reading comes | `false` |
| `--ez cancel` | takes everything down | |

```sh
$F --ei mgdl 137; $F --ei mgdl 142 --ei trend 1             # the first is held, the second is a reading
$F --ei mgdl 142 --ei trend 1                               # the same again: no reading
$F --ei mgdl 83 --ei trend -3 --ez urgent true              # 83, never 55
$F --es app g6 --es unit mmol --ei mgdl 124 --es lang es    # 6,9 mmol/l
$F --es app g6 --es text 7.6 --es unit left                 # 7.6 mg/dL: refused
$F --ei mgdl 142 --es status signalLoss                     # an old number beside a reason: no glucose
$F --ez cancel true; $F --es post running                   # Quick Glance is off
while sleep 30; do $F --ei mgdl 120; done                   # the same number, as the app posts it: every 30 s
while sleep 30; do $F --es state low; done                  # LOW that lasts: its alert goes on while this runs, and 12 min more
```

What it posted is in `adb -s $E logcat -s DXFAKE`. Two or more of its notifications are grouped by Android: cancel first
when you want to look at one.
