# Investigation 216: MiniMed 780G data in Sukrara

Spikes for [docs/49](../../docs/49-minimed.md) (#216). Nothing here is part of Sukrara. They ran on a friend's phone
(MiniMed 780G + MiniMed Mobile 3.4.0 EU + Instinct sensor) and her CareLink account; their output holds her data and
stays out of the repo.

| Spike | What it does |
|---|---|
| [`notif-reader/`](notif-reader) | `dev.spike.minimed`: a notification listener that logs every Medtronic notification as JSON: fields, extras, each view of its custom layout by id name (text, visibility, the app drawable an image shows, matched by alpha mask), the large icon and a render of the layout as PNGs, and the reading `MiniMedParser` makes of it. `SelfTestActivity` runs the parser over MiniMed's real layout and strings in every installed language, unit and state. Read-only |
| [`carelink/cl216.py`](carelink/cl216.py) | CareLink EU: discovery, browser sign-in (Auth0 + PKCE), token refresh, `users/me`, `display/message`; `watch` logs each new reading with its upload delay. Python stdlib |

## notif-reader

```sh
export ANDROID_HOME=~/Library/Android/sdk JAVA_HOME=$(brew --prefix openjdk@21)/libexec/openjdk.jdk/Contents/Home
apps/android/gradlew -p investigations/216-minimed/notif-reader :app:assembleDebug
adb install -r investigations/216-minimed/notif-reader/app/build/outputs/apk/debug/app-debug.apk
adb shell cmd notification allow_listener dev.spike.minimed/dev.spike.minimed.MiniMedListener
adb logcat -s MMSPIKE:I                                                 # one JSON line per post
adb exec-out run-as dev.spike.minimed tar c files | tar x               # files/log.jsonl, files/img/*.png
adb shell am start -n dev.spike.minimed/.SelfTestActivity && adb logcat -s MMTEST:I    # the parser's self-test
adb shell cmd notification disallow_listener dev.spike.minimed/dev.spike.minimed.MiniMedListener
adb uninstall dev.spike.minimed
```

On an emulator with [`tools/minimed-fake`](../../tools/minimed-fake) instead of MiniMed (its `check.py` does all of it):

```sh
adb -s emulator-5554 shell am broadcast -n dev.spike.minimed/.AlsoAccept --es package app.mauri.sukrara.fake.minimed  # "off" undoes
adb -s emulator-5554 shell am start -n dev.spike.minimed/.SelfTestActivity --es package app.mauri.sukrara.fake.minimed
```

Never start, stop or open MiniMed Mobile while testing with Developer Options on: it has a Developer Options blocker,
most likely checked at launch (docs/49).

## carelink

```sh
export CL216_STATE=<a folder outside the repo>      # tokens and raw data: the person's health data
python3 investigations/216-minimed/carelink/cl216.py start   # prints the sign-in URL
```

The person signs in on that page. The redirect goes to `com.medtronic.carepartner:/sso?code=…`, which a desktop browser
drops. The spike caught it with a throwaway applet that claims the scheme and writes the URL to `$CL216_STATE`:

```sh
osacompile -o ~/Applications/CL216Catcher.app -e "on open location u
do shell script \"printf '%s' \" & quoted form of u & \" > $CL216_STATE/redirect.txt\"
end open location"
P=~/Applications/CL216Catcher.app/Contents/Info.plist
/usr/libexec/PlistBuddy -c "Add :CFBundleURLTypes array" -c "Add :CFBundleURLTypes:0 dict" \
  -c "Add :CFBundleURLTypes:0:CFBundleURLSchemes array" \
  -c "Add :CFBundleURLTypes:0:CFBundleURLSchemes:0 string com.medtronic.carepartner" $P
codesign --force --sign - ~/Applications/CL216Catcher.app
/System/Library/Frameworks/CoreServices.framework/Frameworks/LaunchServices.framework/Support/lsregister -f ~/Applications/CL216Catcher.app
```

(LaunchServices ignores an app under `/private/tmp`.) Then:

```sh
CL216_RESPONSE_MODE=query python3 investigations/216-minimed/carelink/cl216.py start   # open it, sign in, allow the applet
python3 investigations/216-minimed/carelink/cl216.py finish "$(cat $CL216_STATE/redirect.txt)"
python3 investigations/216-minimed/carelink/cl216.py data          # summary + data-*.json
python3 investigations/216-minimed/carelink/cl216.py watch 45      # one line per new reading for 45 min
```

Only one copy of the state may refresh: refresh tokens rotate and a reused one revokes the session. Afterwards: remove
the applet (`lsregister -u`, then delete it), `cl216.py revoke`, and delete `$CL216_STATE`.
