# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
"""Temporary (assist-voice-android): from an alert's post to its first sound, with and without the form's microphone listening.

Every time is the emulator's own clock, from its log and its audio log: when Android took the post in (notification_enqueue), what it
decided about the sound (notification_alert, shouldNotificationSoundPlay), who asked for the audio focus, and the first player that starts.
"""
import os
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

ADB = [os.path.join(os.environ["ANDROID_HOME"], "platform-tools", "adb"), "-s", "emulator-5560"]
APP = "app.mauri.sukrara"
FORM = f"{APP}/{APP}.feature.treatments.QuickTreatmentActivity"
OUT = "measured"
os.makedirs(OUT, exist_ok=True)


def adb(*args, timeout=90):
    try:
        r = subprocess.run([*ADB, *args], capture_output=True, text=True, timeout=timeout, errors="replace")
        return (r.stdout + r.stderr).replace("\r", "")
    except subprocess.TimeoutExpired:
        return "TIMEOUT"


def sh(line, timeout=90):
    return adb("shell", line, timeout=timeout)


def say(*what):
    print(*what, flush=True)


def now():
    """The emulator's clock, epoch s."""
    return float(sh("date +%s.%N").strip()[:14])


def load():
    return open("/proc/loadavg").read().split()[0] + " / guest " + sh("cat /proc/loadavg").split()[0]


log = open(f"{OUT}/logcat.txt", "w")


def follow():
    return subprocess.Popen([*ADB, "logcat", "-b", "main,system,events,crash", "-v", "epoch", "-T", "1"], stdout=log, stderr=log)


def lines(since, until=None):
    log.flush()
    out = []
    for line in open(f"{OUT}/logcat.txt", errors="replace"):
        m = re.match(r"\s*(\d{10}\.\d{3})\s+(.*)", line)
        if m and float(m[1]) >= since and (until is None or float(m[1]) <= until):
            out.append((float(m[1]), m[2]))
    return out


def screen():
    for _ in range(4):
        out = adb("exec-out", "uiautomator", "dump", "/dev/tty", timeout=60)
        i, j = out.find("<?xml"), out.rfind("</hierarchy>")
        if i >= 0 and j > 0:
            return ET.fromstring(out[i:j + len("</hierarchy>")])
        time.sleep(1)
    return None


def nodes():
    root = screen()
    found = []
    for n in root.iter("node") if root is not None else []:
        label = n.get("text") or n.get("content-desc")
        if label:
            x1, y1, x2, y2 = map(int, re.findall(r"-?\d+", n.get("bounds")))
            found.append((label, (x1 + x2) // 2, (y1 + y2) // 2, n.get("enabled")))
    return found


def tap(label, seen=None):
    for text, x, y, _ in seen if seen is not None else nodes():
        if text == label or (label.endswith("*") and text.startswith(label[:-1])):
            sh(f"input tap {x} {y}")
            return True
    return False


def picture(name):
    with open(f"{OUT}/{name}.png", "wb") as f:
        f.write(subprocess.run([*ADB, "exec-out", "screencap", "-p"], capture_output=True).stdout)


def debug(what):
    return sh(f"am broadcast -n {APP}/.debug.DebugReceiver -a {APP}.debug.{what}")


MIC = {}


ROOT = False
ICON = {}


def open_form():
    """The treatment form. It isn't exported: as root, or by the icon's *Say treatment*, which listens at once (and then hears nothing)."""
    if ROOT:
        sh(f"am start --user 0 -n {FORM}")
        time.sleep(2.5)
        return
    sh("input keyevent KEYCODE_HOME")
    time.sleep(1.5)
    if "icon" not in ICON:
        ICON["icon"] = next(((x, y - 60) for t, x, y, _ in nodes() if t == "Sukrara"), None)
    if not ICON["icon"]:
        return say("no icon")
    x, y = ICON["icon"]
    sh(f"input swipe {x} {y} {x} {y} 900")
    time.sleep(1.5)
    if "say" not in ICON:
        ICON["say"] = next(((x, y) for t, x, y, _ in nodes() if t == "Say treatment"), None)
    if not ICON["say"]:
        return say("no Say treatment")
    x, y = ICON["say"]
    sh(f"input tap {x} {y}")
    # it has listened and heard nothing by then
    time.sleep(12)


def mic(where):
    """Where the microphone is, asked once: a screen that moves can't be read."""
    if where not in MIC:
        for _ in range(3):
            seen = nodes()
            at = next(((x, y) for t, x, y, _ in seen if t == "Say treatment"), None)
            if at:
                MIC[where] = at
                break
            say("no microphone yet:", [t for t, *_ in seen][:14])
            open_form()
            time.sleep(4)
    return MIC.get(where)


def tap_mic(where):
    at = MIC.get(where)
    if at:
        sh(f"input tap {at[0]} {at[1]}")
    return at


def focus(since, until=None):
    """(when, request or abandon, who, how: 1 gain, 2 transient, 3 may duck, 4 exclusive, its id)."""
    out = []
    for t, line in lines(since, until):
        m = re.search(r"(request|abandon)AudioFocus\(\) from uid/pid (\d+)", line)
        if m:
            pack = re.search(r"callingPack=(\S+)", line)
            req = re.search(r"req=(\d)", line)
            client = re.search(r"clientId=(\S+)", line)
            out.append((t, m[1], pack[1] if pack else m[2], req[1] if req else "", client[1] if client else ""))
    return out


def holder(at):
    """Who has the focus then: whoever asked last and hasn't given it back."""
    stack = {}
    for _, what, who, how, client in focus(at - 60, at):
        stack.pop(client, None)
        if what == "request":
            stack[client] = f"{who} ({how})"
    return list(stack.values())[-1] if stack else "nobody"


def wait_for(what, since, seconds):
    end = time.time() + seconds
    while time.time() < end:
        got = what(since)
        if got:
            return got
        time.sleep(0.1)
    return None


def exclusive(since):
    """Somebody asked for the focus as GAIN_TRANSIENT_EXCLUSIVE (4)."""
    return next((f for f in focus(since) if f[4] == "4"), None)


INTERESTING = re.compile(
    r"MediaFocusControl|shouldNotificationSoundPlay|notification_alert|Sukrara\.alerts|SukraraDebug|NotificationPlayer|"
    r"notification_enqueue.*sukrara|RingtonePlayer|FATAL|AndroidRuntime"
)


def players(since, until):
    """What plays, from the audio log: (time, uid, usage, piid) of each start. The day's time there is the emulator's (UTC)."""
    dump = sh("dumpsys audio", timeout=60)
    open(f"{OUT}/audio-{int(since)}.txt", "w").write(dump)
    made, out = {}, []
    year = time.gmtime(since).tm_year
    for line in dump.splitlines():
        m = re.match(r"\s*(\d\d)-(\d\d) (\d\d):(\d\d):(\d\d):(\d{3}) (.*)", line)
        if not m:
            continue
        t = calendar(year, *map(int, m.groups()[:5])) + int(m[6]) / 1000
        what = m[7]
        n = re.search(r"new player piid:(\d+) uid/pid:(\d+)/\d+ .*?usage=(\w+)", what)
        if n:
            made[n[1]] = (n[2], n[3])
        n = re.search(r"player piid:(\d+) new AudioAttributes:.*?usage=(\w+)", what)
        if n:
            made[n[1]] = (made.get(n[1], ("?",))[0], n[2])
        s = re.search(r"player piid:(\d+) .*?(?:event|state):started", what)
        if s and since <= t <= until:
            uid, usage = made.get(s[1], ("?", "?"))
            out.append((t, uid, usage, s[1]))
    return sorted(set(out))


def calendar(year, month, day, h, m, s):
    import calendar as c

    return c.timegm((year, month, day, h, m, s))


def uid_of(package):
    m = re.search(rf"package:{re.escape(package)} uid:(\d+)", sh("pm list packages -U"))
    return m[1] if m else "?"


rows = []


RINGS = re.compile(r"notification_enqueue.*sukrara.*channel=(alarm|alert|status|sensor)(?!\S*countdown)", re.I)


def rung(since, end=None):
    return [(t, x) for t, x in lines(since, end) if RINGS.search(x) and "GROUP_SUMMARY" not in x]


def measure(name, since, seconds=12, channel=r"\S+", raw=True):
    """What came of the first post that rings after [since]."""
    time.sleep(seconds)
    end = now()
    seen = lines(since, end)
    posts = rung(since, end)
    post = next(((t, x) for t, x in posts if re.search(rf"channel={channel}", x)), None)
    dropped = next((t for t, x in seen if "shouldNotificationSoundPlay false" in x), None)
    plays = [p for p in players(since, end) if re.search("ALARM|NOTIFICATION", p[2])]
    say(f"\n### {name}   load {load()}")
    if raw:
        for t, x in seen:
            if INTERESTING.search(x):
                say(f"  {t - since - 4:7.3f}  {x[:260]}")
        for p in plays:
            say(f"  {p[0] - since - 4:7.3f}  PLAYER uid {p[1]} {p[2]} piid {p[3]}")
    first = next((p for p in plays if post and p[0] >= post[0]), None)
    who = {uid_app: "Sukrara", uid_ui: "Android"}.get(first[1], first[1]) if first else "nobody"
    on = re.search(r"channel=(\S+)", post[1])[1] if post else "no post"
    sound = f"{first[0] - post[0]:.2f} s after the post, by {who}" if first else "none"
    held = holder(post[0]) if post else "?"
    rows.append(f"{name:40} | {on:26} | focus: {held:60} | dropped: {'yes' if dropped else 'no '} | sound: {sound:36} | load {load()}")
    say("  => " + rows[-1])


def settled(limit=90):
    """Until the phone has nothing else to do: on a busy one everything is late."""
    end = time.time() + limit
    while time.time() < end and float(sh("cat /proc/loadavg").split()[0]) > 4.0:
        time.sleep(5)
    say("load", load())


def quiet():
    """Back in range, the form closed, nothing up."""
    sh("input keyevent KEYCODE_BACK; input keyevent KEYCODE_BACK; input keyevent KEYCODE_HOME")
    debug("SYNTHETIC --ez on true --ei level 110")
    time.sleep(8)
    settled()


def boundary(room=22):
    """The next full minute, at least [room] s away."""
    t = now()
    at = (int(t) // 60 + 1) * 60
    if at - t < room:
        time.sleep(at - t + 1)
        at += 60
    return at


def until(t):
    time.sleep(max(0, t - now()))


def listen(at, where="form", before=3.2):
    """The microphone is tapped [before] s before [at]: by then a recogniser has the phone's sound."""
    until(at - before)
    since = now()
    tap_mic(where)
    got = wait_for(exclusive, since, before - 0.4)
    say(f"tapped {since - at:.2f}; exclusive focus: {f'{got[2]} at {got[0] - at:.2f}' if got else 'none, ' + str(focus(since))}")


def keep_listening(name, since, limit, where="form", seconds=12):
    """Listens again and again until Sukrara posts something that rings, and says what came of that."""
    begun = now()
    while now() - begun < limit:
        t = now()
        tap_mic(where)
        if not wait_for(exclusive, t, 4):
            say("no exclusive focus:", focus(t))
        got = wait_for(lambda s: rung(t) or (holder(now()) == "nobody" and [(0, "")]), t, 12)
        if got and got[0][0]:
            say(f"it rang after {got[0][0] - since:.1f} s")
            return measure(name, got[0][0] - 4, seconds)
        time.sleep(0.8)
    say(name, "never came in", limit, "s")


def case(name, cycle, mic_on, where="form"):
    """The curve that crosses a limit with its next reading, on the full minute; [mic_on]: the form listens then."""
    at = boundary(35 if mic_on else 15)
    debug(f"SYNTHETIC --ez on true --ei cycle {cycle}")
    if mic_on:
        time.sleep(3)
        open_form()
        mic(where)
        listen(at)
    until(at - 0.3)
    measure(name, at - 4)
    picture(re.sub(r"\W+", "-", name))
    return at


def choose(who):
    """Says yes to [who] in the form's options; true once it has listened."""
    open_form()
    if not mic("form"):
        picture("no-microphone")
        return False
    tap_mic("form")
    time.sleep(4)
    seen = nodes()
    if not any(t == who for t, *_ in seen):
        time.sleep(10)
        tap("Change the language or who hears you")
        time.sleep(3)
        seen = nodes()
    say(who, "in the options:", [(t[:40], e) for t, _, _, e in seen])
    picture("options-" + who.replace(" ", ""))
    if not tap(who, seen):
        return False
    time.sleep(2)
    seen = nodes()
    if any(t == "Download" for t, *_ in seen):
        tap("Download", seen)
        time.sleep(6)
        picture("download")
        seen = nodes()
        say("download:", [t for t, *_ in seen])
        tap("Download", seen)
        for _ in range(30):
            time.sleep(8)
            seen = nodes()
            if any(t == "Speak" for t, *_ in seen):
                break
    since = now()
    spoke = tap("Speak", seen)
    time.sleep(2)
    picture("listens-" + who.replace(" ", ""))
    time.sleep(10)
    say("Speak tapped:", spoke, "| focus:", [(round(f[0] - since, 2), *f[1:]) for f in focus(since)])
    for line in sh("dumpsys audio | grep -E 'rec (start|stop|update)|rec start'").splitlines()[-4:]:
        say("  ", line[:200])
    return spoke


def main():
    global uid_app, uid_ui, ROOT
    if "google_apis;" in os.environ["IMAGE"]:
        say(adb("root").strip())
        adb("wait-for-device")
        time.sleep(3)
        ROOT = sh("id -u").strip() == "0"
    say("root:", ROOT)
    tail = follow()
    sh("svc wifi enable; settings put global window_animation_scale 0; settings put global transition_animation_scale 0; "
       "settings put global animator_duration_scale 0; settings put secure immersive_mode_confirmations confirmed; svc power stayon true; wm dismiss-keyguard")
    say("sdk", sh("getprop ro.build.version.sdk").strip(), "| zone", sh("date +%Z").strip())
    say("chosen:", sh("settings get secure voice_recognition_service").strip())
    say(adb("install", "-g", "-r", sys.argv[1], timeout=300).strip()[-200:])
    for p in ("POST_NOTIFICATIONS", "RECORD_AUDIO", "BLUETOOTH_CONNECT", "BLUETOOTH_SCAN"):
        sh(f"pm grant {APP} android.permission.{p}")
    sh(f"appops set {APP} USE_FULL_SCREEN_INTENT allow; dumpsys deviceidle whitelist +{APP}")
    uid_app, uid_ui = uid_of(APP), uid_of("com.android.systemui")
    say("uids: app", uid_app, "system ui", uid_ui)
    sh(f"monkey -p {APP} -c android.intent.category.LAUNCHER 1")
    time.sleep(12)
    quiet()
    settled(420)

    # the yardstick: no microphone open. A low at notification volume, a very low like an alarm
    case("low, no microphone", 112, False)
    quiet()
    case("very low, no microphone", 120, False)
    quiet()
    for who in ("Google", "On this phone"):
        if not choose(who):
            say(who, "can't be chosen here")
            continue
        quiet()
        case(f"low, {who} listens", 112, True)
        quiet()
        at = case(f"very low, {who} listens", 120, True)
        if who == "Google":
            # its repeat, 5 min after it rang, with the alert still up
            until(at + 5 * 60 - (30 if not ROOT else 12))
            sh("input keyevent KEYCODE_BACK; input keyevent KEYCODE_HOME")
            open_form()
            until(at + 5 * 60 - 4)
            keep_listening(f"very low again, 5 min later, {who} listens", at, 100)
            quiet()
        if ROOT:
            # over the lock screen, where the alarm's page comes over the form
            sh("input keyevent KEYCODE_SLEEP")
            time.sleep(3)
            sh("input keyevent KEYCODE_WAKEUP")
            time.sleep(2)
            open_form()
            picture("locked")
            mic("locked")
            t = boundary(30)
            debug("SYNTHETIC --ez on true --ei cycle 120")
            until(t - 8)
            open_form()
            listen(t, "locked")
            say("locked:", sh("dumpsys window | grep -m1 -E 'isKeyguardShowing|mDreamingLockscreen|KeyguardShowing'").strip()[:120])
            measure(f"very low over the lock screen, {who} listens", t - 4)
            picture("over-the-lock-screen")
            sh("wm dismiss-keyguard")
        quiet()
    # a notice that isn't an alert: *Sensor ended*, 15 min after the last reading. Nobody plays it when Android doesn't
    t = now()
    debug("SYNTHETIC --ez on true --ei level 110 --ez frozen true --ei endsInMin 1")
    last = int(t) // 60 * 60
    if MIC.get("form"):
        until(last + 900 - 40)
        open_form()
        until(last + 900 - 3)
        keep_listening("Sensor ended, it listens", last, 100)
    else:
        until(last + 960)
        got = rung(last + 890)
        if got:
            measure("Sensor ended, no microphone", got[0][0] - 4, 2)
    say("\n\n==== TABLE")
    for r in rows:
        say(r)
    tail.terminate()


main()
