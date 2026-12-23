# Investigation 366: the glucose in view with Android Auto

A throwaway prototype for [#366](https://github.com/mauriciabad/sukrara/issues/366): every way an app may put the
glucose value, its trend, the active insulin and a small chart on the car's screen, each behind its own switch so that
it can be judged alone. Nothing here is part of Sukrara, and nothing in `apps/` depends on it.

Two apps:

- **Auto lab** (`app/`, `dev.spike.auto`): the experiments.
- **Test player** (`player/`, `dev.spike.auto.player`): "another music player" with three silent tracks and covers, for
  the mirror. It takes the place of Spotify, which needs an account.

## The values

Made up by default: they move every 6 seconds, the phone's screen says **MADE-UP VALUES**, and the pictures carry a
small "demo". The icon has no room for it, so don't drive with made-up values. *Real readings from Sukrara* (or
`--es source sukrara`) switches to the installed app's own broadcasts (`glucodata.Minute`, `BgEstimate`:
[docs/22](../../docs/22-ecosystem-outputs.md)); allow "Auto lab" in Sukrara first. The two never mix: each has its own
history, and the real one is deleted when made-up values come back. The broadcasts carry no active insulin, so with
real readings it isn't shown. A reading older than 10 minutes is grey, struck through, without an arrow and with its time.

## The experiments

| Key | What it does | What to look for |
|---|---|---|
| `icon_car` | The car app's icon and name are the value. An app can't draw its icon, so there is one component per value (every 5 mg/dL) and arrow, and one is on at a time | Does the launcher and the row of recent apps follow, or keep the old icon? Is the app thrown out when it changes? |
| `icon_media` | The same for the media card's app; combine it with 3 or 4 | The playing app is always in the row of recent apps |
| `car_weather`, `car_iot`, `car_poi`, `car_nav` | The same car app in four categories | Does it stay beside the map? `car_nav` is for comparison: Google Play would refuse it |
| `media_own` | A media app of our own that plays nothing; cover, title and subtitle carry the glucose | Does it take the media card from the player in use? |
| `media_mirror` | The other player's cover, title and buttons, with the glucose on the cover | Which of the two sessions does the car show? |
| `note_plain`, `note_car`, `note_chat`, `note_live` | Notifications: plain, extended for the car, a conversation, ongoing and promoted | Which ones show, for how long, what stays |
| (widget) | "Auto lab glucose", added to the home screen by hand | Android Auto's announced widgets, if the bench's version has them |

The icon is rounded to the nearest 5. `-PiconStep=1` builds the full set (361 values, 6 arrow states, a car and a media component
each). `-PappIcon=ic_120_flat` changes the app's own icon, to try "changed by an update" with `adb install -r`.

## Build and install

With the main app's Gradle wrapper; on an emulator (its serial in `$S`), never on the owner's phone unasked.

```sh
export ANDROID_HOME=~/Library/Android/sdk JAVA_HOME=$(brew --prefix openjdk@21)/libexec/openjdk.jdk/Contents/Home
apps/android/gradlew -p investigations/366-android-auto :app:assembleDebug :player:assembleDebug
adb -s $S install -r investigations/366-android-auto/app/build/outputs/apk/debug/app-debug.apk
adb -s $S install -r investigations/366-android-auto/player/build/outputs/apk/debug/player-debug.apk
adb -s $S shell pm grant dev.spike.auto android.permission.POST_NOTIFICATIONS
adb -s $S shell cmd notification allow_listener dev.spike.auto/dev.spike.auto.Mirror     # the mirror reads the other player
```

Android Auto shows apps that aren't from Google Play only with *Unknown sources* on in its developer settings.

## Commands

Everything the phone's screen does, over adb (only the shell may: the service asks for `DUMP`):

```sh
lab() { adb -s $S shell am start-foreground-service -n dev.spike.auto/.LabService "$@"; }
lab --es on car_weather                      # one or more, comma separated; --es off all
lab --ei v 62 --es trend down --ef iob 1.2   # a fixed made-up value; trend: up, up45, flat, down45, down
lab --ei age 12                              # the same value, 12 minutes old
lab --ez move true --ei every 6              # the made-up series again, a reading every 6 seconds
lab --es look full                           # the car app: auto, full, map, pane, grid, message, sections (when it opens)
lab --es art corner --es text none           # the cover: full, band, corner; the mirror's text: none, title, subtitle
lab --ez artbitmap true                      # the cover as a bitmap instead of a content:// address
lab --es on media_own --ez play true --ez sound true      # our own card says it plays; with real, silent audio
lab --ez alert true                          # notifications pop up at every reading
lab --ez caronly false                       # the icon carries the value without a car too
lab --es source sukrara                      # real readings
lab --ez stop true                           # everything off
adb -s $S shell am start -n dev.spike.auto.player/.PlayerActivity                   # plays; --ez play false, --ez next true
adb -s $S logcat -s AutoLab                  # what the lab did, and which car component asked for it
```
