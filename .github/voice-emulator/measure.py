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


def open_form(listen):
    """The form as the icon's *Say treatment* opens it. It isn't exported, so as the app itself."""
    return sh(f"run-as {APP} am start --user 0 -n {FORM} --ez {APP}.extra.LISTEN {'true' if listen else 'false'} 2>&1").strip()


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
        s = re.search(r"player piid:(\d+) .*?(?:event|state):started", what)
        if s and since <= t <= until:
            uid, usage = made.get(s[1], ("?", "?"))
            out.append((t, uid, usage, s[1]))
    return sorted(set(out))


def calendar(year, month, day, h, m, s):
    import calendar as c

    return c.timegm((year, month, day, h, m, s))


def uid_of(package):
    m = re.search(r"uid:(\d+)", sh(f"pm list packages -U {package}"))
    return m[1] if m else "?"


rows = []


def measure(name, since, seconds=11, channel=r"\S+", raw=True):
    """What came of the first post that rings after [since]."""
    time.sleep(seconds)
    until = now()
    seen = lines(since, until)
    alert = next(((t, x) for t, x in seen if "notification_alert" in x and APP in x), None)
    posts = [(t, x) for t, x in seen if "notification_enqueue" in x and APP in x and re.search(r"channel=(alarm|alert|status|sensor)", x)]
    post = next(((t, x) for t, x in posts if re.search(rf"channel={channel}", x)), None)
    dropped = next((t for t, x in seen if "shouldNotificationSoundPlay false" in x), None)
    plays = [p for p in players(since, until) if re.search("ALARM|NOTIFICATION", p[2])]
    say(f"\n### {name}   load {load()}")
    if raw:
        for t, x in seen:
            if INTERESTING.search(x):
                say(f"  {t - since:7.3f}  {x[:300]}")
        for p in plays:
            say(f"  {p[0] - since:7.3f}  PLAYER uid {p[1]} {p[2]} piid {p[3]}")
    first = next((p for p in plays if post and p[0] >= post[0]), None)
    who = {uid_app: "Sukrara", uid_ui: "Android"}.get(first[1], first[1]) if first else "nobody"
    on = re.search(r"channel=(\S+)", post[1])[1] if post else "no post"
    sound = f"{first[0] - post[0]:.2f} s after the post, by {who}" if first else "none"
    held = holder(post[0]) if post else "?"
    rows.append(f"{name:40} | {on:26} | focus: {held:60} | dropped: {'yes' if dropped else 'no '} | sound: {sound:36} | load {load()}")
    say("  => " + rows[-1])


def quiet():
    """Back in range, the form closed, nothing up."""
    sh("input keyevent KEYCODE_BACK; input keyevent KEYCODE_HOME")
    debug("SYNTHETIC --ez on true --ei level 110")
    time.sleep(14)


def listening(seconds=12):
    """Opens the form listening and waits until a recogniser has the phone's sound: when, or None."""
    since = now()
    say("form:", open_form(True).replace("\n", " ")[:200])
    got = wait_for(exclusive, since, seconds)
    say("exclusive focus:", f"{got[3]} {got[0] - since:.2f} s after the form was asked for" if got else "none; " + str(focus(since)))
    return got


def main():
    global uid_app, uid_ui
    tail = follow()
    sh("svc wifi enable; settings put global window_animation_scale 0; settings put global transition_animation_scale 0; "
       "settings put global animator_duration_scale 0; settings put secure immersive_mode_confirmations confirmed; svc power stayon true; wm dismiss-keyguard")
    say("abis", sh("getprop ro.product.cpu.abilist").strip(), "| sdk", sh("getprop ro.build.version.sdk").strip(), "| zone", sh("date +%Z").strip())
    say(sh("cmd package query-services -a android.speech.RecognitionService | grep -E 'packageName|name=' | sort -u"))
    say("chosen:", sh("settings get secure voice_recognition_service").strip())
    say("volumes:", sh("dumpsys audio | grep -A6 -E 'STREAM_(ALARM|NOTIFICATION):' | grep -E 'STREAM|Current|streamVolume'"))
    say(adb("install", "-g", "-r", sys.argv[1], timeout=300).strip()[-200:])
    for p in ("POST_NOTIFICATIONS", "RECORD_AUDIO", "BLUETOOTH_CONNECT", "BLUETOOTH_SCAN"):
        sh(f"pm grant {APP} android.permission.{p}")
    sh(f"appops set {APP} USE_FULL_SCREEN_INTENT allow; dumpsys deviceidle whitelist +{APP}")
    uid_app, uid_ui = uid_of(APP), uid_of("com.android.systemui")
    say("uids: app", uid_app, "system ui", uid_ui)
    sh(f"monkey -p {APP} -c android.intent.category.LAUNCHER 1")
    time.sleep(12)
    picture("start")
    say(debug("SYNTHETIC --ez on true --ei level 110").strip()[-120:])
    time.sleep(15)
    picture("home")

    # the yardstick: no microphone open
    quiet()
    since = now()
    debug("SYNTHETIC --ez on true --ei level 45")
    measure("1 very low, no microphone", since)
    picture("yardstick")
    quiet()

    # the first time: the options, who hears, Speak
    say("form:", open_form(True)[:300])
    time.sleep(6)
    picture("options")
    seen = nodes()
    say("options:", [(t, e) for t, _, _, e in seen])
    hears = []
    for who in ("Google", "On this phone"):
        if any(t == who for t, *_ in seen):
            hears.append(who)
    say("who can hear:", hears)
    for who in hears:
        quiet()
        open_form(True)
        time.sleep(4)
        seen = nodes()
        if not any(t == who for t, *_ in seen):
            tap("Change the language or who hears you", seen)
            time.sleep(2)
            seen = nodes()
        say(who, "tapped:", tap(who, seen))
        time.sleep(2)
        seen = nodes()
        if any(t == "Download" for t, *_ in seen):
            tap("Download", seen)
            time.sleep(5)
            picture("download")
            say("download:", [t for t, *_ in nodes()])
            tap("Download")
            for _ in range(24):
                time.sleep(10)
                seen = nodes()
                if any(t == "Speak" for t, *_ in seen):
                    break
        since = now()
        say("Speak tapped:", tap("Speak", seen))
        time.sleep(9)
        picture("speak-" + who.replace(" ", ""))
        say("focus as it listened:", [(round(f[0] - since, 2), *f[1:]) for f in focus(since)])
        for t, x in lines(since):
            if re.search("SpeechRecogni|RecognitionService|AudioRecord|startInput|AS.RecordActivity", x):
                say(f"  {t - since:6.2f} {x[:220]}")
        for level, what in ((45, "very low"), (62, "low")):
            quiet()
            if not listening():
                say("nobody takes the exclusive focus here")
            since = now()
            debug(f"SYNTHETIC --ez on true --ei level {level}")
            measure(f"2 {what}, {who} listens", since)
            picture(f"alert-{level}-{who.replace(' ', '')}")
    quiet()
    since = now()
    debug("SYNTHETIC --ez on true --ei level 62")
    measure("1 low, no microphone", since)
    say("\n\n==== TABLE")
    for r in rows:
        say(r)
    tail.terminate()


main()
