# Investigation 366: the glucose in view with Android Auto

A throwaway prototype for [#366](https://github.com/mauriciabad/sukrara/issues/366): every way an app may put the
glucose value, its trend, the active insulin and a small chart on the car's screen, each behind its own switch so that
it can be judged alone. Nothing here is part of Sukrara, and nothing in `apps/` depends on it.

Two apps:

- **Auto lab** (`app/`, `dev.spike.auto`): the experiments. Its second flavour, **Plain lab** (`dev.spike.auto.plain`), is
  the same app without a word about cars in its manifest: only its media session and its notifications can reach the car.
- **Test player** (`player/`, `dev.spike.auto.player`): "another music player" with three silent tracks and covers, for
  the mirror. It takes the place of Spotify, which needs an account.

Beside them, for the owner's own rooted phone and never published: [the root module](root/README.md), and **the car app** (`carapp/`,
`dev.spike.auto.carapp`, a build of its own), two entries in Android Auto's app list:

- **Sukrara**, a weather app by its category: a free surface beside Google Maps (experiment 2).
- **Sukrara wheel**, a navigation app by its category, the only kind that gets Android Auto's display behind the wheel (`FEATURE_CLUSTER`,
  [#419](https://github.com/mauriciabad/sukrara/issues/419)): it takes the map's place there, and in the centre. Of the navigation apps the one opened
  last has both displays: once Google Maps is opened, the map is behind the wheel again, also when this app says that it guides (seen on the emulator,
  Android Auto 18.2, 26 December 2026).

It draws with Sukrara's own renderer (`apps/android/core/graph`, compiled from its sources) in four layouts, `CarPane.kt`: the whole card, a large number
with the last 3 hours, the same on the range's colour, only the number. Or it shows Sukrara's own widget, or letters with the time, for the first look in
a car. Its readings are made up ("demo" stands beside them) until *Use Sukrara's readings*, which reads Sukrara's xDrip+ server on this phone. The
reading's time is always there; at 5 minutes the number is struck and grey, at 20 it says *No reading since*. Choices: on its page on the phone, with the
round button in the car (it hides after about 10 seconds, a tap on the picture brings it back), or over adb (`CommandReceiver.kt`).

**An old number must not stay in the car.** Android Auto kept the last picture of the crashed app on both displays, and behind the wheel of the hanging one,
for as long as it was watched. A second process (`Wiper.kt`) wipes it: a second after a crash, about 18 seconds after the app hangs. It can only draw there
because the app lets go of the surface after each picture (`Surface.copy()` in `Pane.kt`): a canvas that stays connected blocks everybody else, even once its
app is dead. What stands there once the cable is pulled or hangs is the car's to decide.

**In a real car Android Auto lists such an app only if its install record says Google Play**; the head unit program on a computer skips that check
([read by others in 17.7](https://github.com/AndreyPavlenko/Fermata/issues/846), [in 17.9](https://github.com/mdc159/sierra-auto/issues/36),
[seen in a car with 18.0 and Android 17](https://github.com/zntrimi/autotube/issues/1)). `carapp/install.sh` installs it that way, through root.
Its page on the phone says whether the record is right.

```sh
apps/android/gradlew -p investigations/366-android-auto/carapp :testDebugUnitTest :assembleDebug     # -Dpictures=<folder>: every layout as a picture
car() { adb -s $S shell am broadcast -n dev.spike.auto.carapp/.CommandReceiver "$@"; }
car --es centre trace --es wheel number --ei v 68 --ef rate -1.4     # --ei age 6 --ez live false: the last reading grows old
desktop-head-unit -c dhu/centre-with-wheel.ini -c dhu/behind-the-wheel.ini     # SDL_AUDIODRIVER=dummy before it: no sound
# with two displays the head unit's "tap" and "screenshot" only half work: adb -s $S shell input -d <display> tap x y (dumpsys display), and a picture of its second window
```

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
| `car_dash` | The same car app in the undocumented category of the Google app's own dashboard service | Does the car take it from anybody else? |
| `media_own` | A media app of our own that plays nothing; cover, title and subtitle carry the glucose, the progress bar is the reading's age | Does it take the media card from the player in use? With `--ez bare true`, or from Plain lab: is its session enough, without a car media service? |
| `media_mirror` | The other player's cover, title and buttons, with the glucose on the cover | Which of the two sessions does the car show? |
| `note_plain`, `note_car`, `note_chat`, `note_live`, `note_nav` | Notifications: plain, extended for the car, a conversation, ongoing and promoted, ongoing as navigation | Which ones show, for how long, what stays |
| (widget) | "Auto lab glucose", added to the home screen by hand | Android Auto's announced widgets, if the bench's version has them |

`car_weather` with `--es look full` is the navigation template from a weather app: our own surface beside the map. Open
source apps do it, sideloaded; Google's docs keep that template for navigation apps.

The value is never in what the car *browses* (only in what plays): Android Auto copies browse titles to its suggestions
once and never refreshes them, and an old glucose would look current.

The icon is rounded to the nearest 5. `-PiconStep=1` builds the full set (361 values, 6 arrow states, a car and a media component
each). `-PappIcon=ic_120_flat` changes the app's own icon, to try "changed by an update" with `adb install -r`.

## Build and install

With the main app's Gradle wrapper; on an emulator (its serial in `$S`), never on the owner's phone unasked.

```sh
export ANDROID_HOME=~/Library/Android/sdk JAVA_HOME=$(brew --prefix openjdk@21)/libexec/openjdk.jdk/Contents/Home
apps/android/gradlew -p investigations/366-android-auto :app:assembleDebug :player:assembleDebug
adb -s $S install -r investigations/366-android-auto/app/build/outputs/apk/lab/debug/app-lab-debug.apk     # or plain/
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
lab --ez bare true                           # only its session, without the service that car media apps have
lab --ez templates true                      # builds every page of the car app at each API level; failures in logcat
lab --ez alert true                          # notifications pop up at every reading
lab --ez caronly false                       # the icon carries the value without a car too
lab --es source sukrara                      # real readings
lab --ez stop true                           # everything off
adb -s $S shell am start -n dev.spike.auto.player/.PlayerActivity                   # plays; --ez play false, --ez next true
adb -s $S logcat -s AutoLab                  # what the lab did, and which car component asked for it
```

For Plain lab, the service is `dev.spike.auto.plain/dev.spike.auto.LabService`.

## The bench

`./bench.sh` starts everything and takes the pictures (its head lists the commands). It uses:

- Google's Desktop Head Unit 2.1, from [Google's SDK repository](https://dl.google.com/android/repository/desktop-head-unit-darwin-aarch64_r02.1.zip),
  unpacked in `$ANDROID_HOME/extras/google/auto`. The screens are in `dhu/`: wide, small (800x480), ultra-wide, portrait, and a car's two displays.
- An emulator `auto_bench` on the image `system-images;android-36.1;google_apis_playstore;arm64-v8a` (2 GB of memory, a 3 GB
  data partition). It has to be a **Play** image: the plain `google_apis` one signs its stub with another key.
  Its definition is `auto_bench.config.ini`; `avdmanager` isn't needed:

  ```sh
  A=~/.android/avd; mkdir -p $A/auto_bench.avd; cp auto_bench.config.ini $A/auto_bench.avd/config.ini
  printf 'avd.ini.encoding=UTF-8\npath=%s\npath.rel=avd/auto_bench.avd\ntarget=android-36.1\n' $A/auto_bench.avd > $A/auto_bench.ini
  ```
- The real Android Auto. The image only has a stub (1.2.552680): nothing listens on port 5277, so there is no car. The
  real APK installs over it without a Google account ([tried by others on API 36](https://github.com/kaeawc/auto-mobile/issues/17838),
  [and here](https://helw.net/2026/03/07/running-android-auto-on-an-emulator/)); the bench doesn't download it.

On the first connection Android Auto shows its terms on the phone: accepting them is the owner's decision.

What to check, in this order (note Android Auto's version with every answer):

1. Plain lab's session (`media_own`, `play`), nothing else on, *Unknown sources* off, then on: does a card appear?
2. The test player playing at the same time: which card is in front, does either pause, who gets the play and next keys
   (`car keycode media_play_pause`), does the card go back after a new reading or the next track?
3. A new cover every minute (`--ei every 60`), then every 5 seconds: flicker, delay, an old cover kept; as an address and
   as a bitmap (`--ez artbitmap true`).
4. `media_mirror` with each `--es art`, on every screen, by day and by night.
5. `car_weather` with `look` map and full, beside the map; then IoT, POI, dash.
6. The icons, with the app opened once so that it is among the recent ones.
7. Each notification alone, with a map in front: shown, for how long, what stays.
