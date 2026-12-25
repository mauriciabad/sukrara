# Auto root lab: glucose on Android Auto's screen, from inside Android Auto

The root half of [investigation 366](../README.md) ([#366](https://github.com/mauriciabad/sukrara/issues/366)): an LSPosed
module for Android Auto and nothing else, for the owner's own rooted phone. Not part of Sukrara; nothing in `apps/`
depends on it, and it never touches Sukrara, System UI or Google Play services. **Never run in Android Auto yet:** compiled,
and its tests pass in a stand-in.

| Part | How | What it depends on |
|---|---|---|
| **One card for the music instead of two** (`one`), which one stays | Android's public `MediaSessionManager`: the list of players that Android Auto gets has one less. `player`: Sukrara's copy goes, and the *address* of its cover goes onto the music app's own card; the picture in the metadata stays the song's, which is what a car draws by itself. `copy`: the music app's player goes | Sukrara 0.28 or newer with *Glucose in the car* on. That Android Auto lists players only by that call and loads the cover by its address (both seen for Sukrara's own card) |
| Glucose on the cover of whatever plays | Android's public `MediaController`: what `getMetadata` returns and what a registered `Callback` hears gets a copy with the glucose drawn on it. The phone, the watch and the player keep the real cover | Android Auto drawing the picture it is given |
| Value, arrow and time in the taskbar (**the one to start with**) | No hook: every 5 s it looks at this process's windows (`WindowInspector`) for the one on the display called `GhFacetBar`, narrows its content and puts a view in the space | The display's name |
| Floating card | No hook: a small view inside the window on any car display (dragged there with a finger, or placed on the phone); a display without a window of this process gets a small `Presentation` | The display's name, chosen from the list the module reports |
| Android Auto's unreleased car widgets | The getters of Google's switches answer *on* for four names (`CieloFeature__cielo_status`, `cielo_focus_enabled`, `earth_enabled`, `earth_status`) | One class, found on the phone by the text *Invalid Phenotype flag value for flag* |

- Everything is off after installing. The main switch off = nothing is hooked at Android Auto's next start. On, the module
  loads whenever a process of Android Auto starts, also at boot and at a Bluetooth connection: off when nobody is testing.
- Cover, taskbar and card do nothing until a car display exists, and take everything back when the last one goes. The cover's
  hooks are in even with its switch off: then they change nothing, and Android Auto isn't told of new readings.
- **A grey, struck value can mean that the glucose is below 40 or above 400: look at the phone.** Sukrara sends no reading
  outside 40 to 400 mg/dL. So the car keeps the last number (41, say): as if it were current for up to 5 minutes, then grey
  and struck through, after 20 minutes none. That is also what a lost signal looks like.
- **Age**, as in Sukrara, except that the reading's time is on every picture, a fresh one too (a car may keep a picture).
  After 5 minutes, or from the future: grey, struck through, no arrow. After 20: no number. Each place draws itself again
  every 5 seconds, whatever else of ours fails.
- **Made-up values** have to be chosen, are violet (no real value is), say *demo* and leave the car after an hour. Choosing
  them ends the real ones and the other way round. mg/dL only. The drawing knows *LO* and *HI*, but no reading from
  Sukrara gets there.
- **The cover** keeps everything in its middle 54 % and upper two thirds: the dashboard's card cuts the rest away (the bench:
  "124" read as "24"). Its number is white, because the card leaves about 27 % of a cover's strength.
- **One card** draws nothing: look, metrics and ageing are Sukrara's. It acts only while Sukrara's copy and a player with the same title are both
  on the list, never puts one song's cover on another, and gives everything back when the copy goes. Android Auto refuses a picture whose
  address isn't of the player's own app (its text *Not loading image uri … supplied by …*), so the player's address stays with a mark on it,
  and opening that opens Sukrara's (`ContentResolver`, in Android Auto's process only). `copy` is there to compare: on the bench Android Auto
  kept a card for the last music app also when that had no player on the list, so it probably leaves an empty one.
- **The brake**: a failing hook gives Android Auto its own answer. After three crashes or hangs of Android Auto in two hours,
  in any of its processes, ours stays out and turns the main switch off. It reads Android's own list of how those processes
  ended (`getHistoricalProcessExitReasons`), so `am force-stop` doesn't count, and it works without this app. A process that
  ended itself with `exit` counts when its status isn't 0, or when Android had noted a crash before.
- **Readings only from Sukrara**: `SukraraReceiver` asks the sender for `app.mauri.sukrara.permission.SYSTEMUI_STATE`, which
  Sukrara declares and holds and Android gives to its signature only. `getSentFromPackage` can't do it: it is empty unless
  the sender shares its name, and Sukrara's broadcasts don't. A debug build of Sukrara has another name and isn't accepted.
- Left open: LSPosed's own provider in this APK lets any app ask for the lab's switches. They hold no glucose.
- The class for the widgets is searched in this app, on the phone, never inside Android Auto: no native code and no
  reading of its files there. After an update of Android Auto that part stays off until the app was opened once.
- The drawing is a small redraw. In Sukrara the one renderer (`:core:graph`) would do it.

## Build and test

```sh
export ANDROID_HOME=~/Library/Android/sdk JAVA_HOME=$(brew --prefix openjdk@21)/libexec/openjdk.jdk/Contents/Home
apps/android/gradlew -p investigations/366-android-auto/root testDebugUnitTest assembleDebug
```

The same command builds and tests [the car app](../carapp) (`:carapp`).

The tests run the whole drive in a stand-in Android Auto (`SessionTest`: Robolectric with Android 17's own framework,
displays with the car's names and a window on each), its start, brake and sender check (`CarModuleTest`), the switches on
classes of the shape other projects describe (`FlagsTest`) and the search on a made-up APK (`FinderTest`). They leave their pictures in `build/pictures`.

## Commands

```sh
lab() { adb -s $S shell am broadcast -n dev.spike.auto.root/.CommandReceiver "$@"; }
lab --ez bar true --es demo moving --ez on true     # parts: bar, card, cover, widgets, widgetsMore; the main switch
lab --es demo low                                   # made up, for an hour: moving, low, high, old
lab --ez real true                                  # Sukrara's readings instead
lab --ez barOther true                              # the bar's other end
lab --es cardDisplay TemplateCarFragment --ef cardX 0.9 --ef cardY 0.1 --ei cardDp 280 --ez cardWindow true
lab --es one player --ez on true                    # one card: player, copy, none. From Android Auto's next start; needs no readings here
lab --ez find true                                  # search Android Auto's class again
adb -s $S logcat -s AutoRoot                        # what it found and did; wait for "LSPosed has the settings"
adb -s $S shell setprop debug.sukrara.car_off 1     # off before anything is hooked, until the phone restarts
```

Android Auto reads the main switch, the part's hooks and the widgets' switches when it starts:
`adb -s $S shell am force-stop com.google.android.projection.gearhead`, then connect again. While it runs, the other
switches act at once.

## Read, not copied

[AA Next](https://github.com/rushiranpise/aa-next) (AGPL-3.0) and [AA Experiments](https://github.com/HighwindBR/AA-Experiments)
(GPL-3.0-or-later) for how Android Auto reads its switches, [EnableCielo](https://github.com/ThatStormMedia/EnableCielo) (no
licence) for which four switches the widgets need, [AACast](https://github.com/xuanthanhtn96/AACast-Doudou) for the taskbar's
window. Facts only; the code here is new. In the APK: libxposed service (Apache-2.0), smali's dexlib2 (BSD-3-Clause),
Guava (Apache-2.0), Google Sans Flex (OFL).
