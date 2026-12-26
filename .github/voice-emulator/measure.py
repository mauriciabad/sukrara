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
    return next((f for f in focus(since) if f[3] == "4"), None)


INTERESTING = re.compile(
    r"MediaFocusControl|shouldNotificationSoundPlay|notification_alert|Sukrara\.alerts|SukraraDebug|NotificationPlayer|"
    r"notification_enqueue.*sukrara|notification_cancel.*sukrara|RingtonePlayer|FATAL|AndroidRuntime|"
    r"wm_(finish_activity|on_destroy_called|on_stop_called|on_resume_called|on_create_called).*(QuickTreatment|AlarmActivity|RecognizerIntent|ecogni)"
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


def recorders(at, dump):
    """Who records then, by the audio log: each client that began and hasn't stopped."""
    on = {}
    for line in dump.splitlines():
        m = re.match(r"\s*(\d\d)-(\d\d) (\d\d):(\d\d):(\d\d):(\d{3}) rec (start|update|stop|release|death) riid:(\d+).*?(not silenced|silenced)? ?pack:(\S*)", line)
        if not m:
            continue
        t = calendar(time.gmtime(at).tm_year, *map(int, m.groups()[:5])) + int(m[6]) / 1000
        if t > at:
            break
        if m[7] in ("start", "update"):
            on[m[8]] = m[10] + (" (silenced)" if m[9] == "silenced" else "")
        else:
            on.pop(m[8], None)
    return " + ".join(on.values()) or "nobody"


def measure(name, since, seconds=12, proof=None, at=None):
    """What came of the first post that rings after [since]. [proof]: what else has to be true, asked at once. [at]: when it is to be true."""
    more = proof() if proof else ""
    time.sleep(seconds)
    end = now()
    seen = lines(since, end)
    post = next(iter(rung(since, end)), None)
    plays = [p for p in players(since, end) if p[1] in (uid_app, uid_ui)]
    dump = open(sorted((os.path.getmtime(f"{OUT}/{f}"), f"{OUT}/{f}") for f in os.listdir(OUT) if f.startswith("audio-"))[-1][1]).read()
    say(f"\n### {name}   load {load()}")
    zero = post[0] if post else since + 4
    for t, x in seen:
        if INTERESTING.search(x) and "channel=glucose.live" not in x and "|1|null|" not in x:
            say(f"  {t - zero:7.3f}  {x[:250]}")
    for line in dump.splitlines():
        m = re.match(r"\s*(\d\d)-(\d\d) (\d\d):(\d\d):(\d\d):(\d{3}) (rec .*)", line)
        if m:
            t = calendar(time.gmtime(since).tm_year, *map(int, m.groups()[:5])) + int(m[6]) / 1000
            if since <= t <= end:
                say(f"  {t - zero:7.3f}  {m[7][:150]}")
    for q in plays:
        say(f"  {q[0] - zero:7.3f}  PLAYER uid {q[1]} {q[2]} piid {q[3]}")
    if not post:
        rows.append(f"{name:52} | no post | load {load()}")
        return say("  => " + rows[-1])
    number = post[1].split(",")[3]
    decided = next((t for t, x in seen if "notification_alert" in x and f"sukrara|{number}|" in x and t >= post[0]), post[0] + 0.2)
    dropped = any("shouldNotificationSoundPlay false" in x for _, x in seen)
    before = (at or post[0]) - 0.3
    first = next((q for q in plays if q[0] >= post[0]), None)
    who = {uid_app: "Sukrara", uid_ui: "Android"}[first[1]] if first else ""
    sound = f"{first[0] - post[0]:.2f} s, by {who}" if first else "NONE"
    ours = next((t for t, x in seen if "PhoneEars" in x and "requestAudioFocus" in x and t <= post[0] + 1), None)
    took = f"{(ours - post[0]) * 1000:+.0f} ms" if ours else "-"
    channel = re.search(r"channel=(\S+)", post[1])[1]
    rows.append(
        f"{name:52} | {channel:20} | first sound: {sound:20} | 0.3 s before: focus {holder(before)}, records {recorders(before, dump)} | "
        f"as decided (+{decided - post[0]:.2f}): focus {holder(decided)}, log says dropped: {'yes' if dropped else 'no'} | "
        f"the form took it at {took} | {more} | load {load()}"
    )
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


def again(name, at, tap_before=3.2, proof=None, then=None, hold="form", opened=None):
    """The very low that is up rings again on the full minute [at], the form listening from [tap_before] s before."""
    until(at - max(tap_before + 4.5, 7))
    if opened:
        opened()
    else:
        open_form()
    since = now()
    until(at - tap_before)
    tap_mic(hold)
    if then:
        then(at)
    until(at - 0.2)
    measure(name, at - 4, 12, proof, at)
    picture(re.sub(r"\W+", "-", name))


def very_low(name, mic_on):
    """The first very low, on a full minute; from then on it stays, and rings again every 5 minutes."""
    at = case(name, 120, mic_on)
    until(at + 20)
    debug("SYNTHETIC --ez on true --ei level 45")
    return at


def locked():
    trust = re.search(r"deviceLocked=(\S+?)[,)\s]", sh("dumpsys trust"))
    shows = re.search(r"\bshowing=(\w+)", sh("dumpsys window policy"))
    return f"deviceLocked={trust[1] if trust else '?'} keyguard showing={shows[1] if shows else '?'}"


def lock():
    say(sh("locksettings set-pin 1234").strip())
    sh("input keyevent KEYCODE_HOME; input keyevent KEYCODE_POWER")
    time.sleep(3)
    sh("input keyevent KEYCODE_WAKEUP")
    time.sleep(2)


def unlock():
    sh("wm dismiss-keyguard; sleep 1; input text 1234; input keyevent KEYCODE_ENTER; sleep 2; locksettings clear --old 1234")
    say("unlocked again:", locked())


def setting(store, key):
    """Turns a setting of Sukrara's on: an entry more in its file, the app stopped meanwhile."""
    path = sh(f"find /data/user /data/user_de -name {store}.preferences_pb 2>/dev/null | head -1").strip()
    if not path:
        path = sh("find /data/user /data/user_de -name settings.preferences_pb 2>/dev/null | head -1").strip().replace("settings.pref", store + ".pref")
    entry = bytes([0x0A, len(key)]) + key.encode() + bytes([0x12, 2, 8, 1])
    line = bytes([0x0A, len(entry)]) + entry
    text = "".join(f"\\x{b:02x}" for b in line)
    sh(f"am force-stop {APP}")
    time.sleep(1)
    sh(f"printf '{text}' >> {path}; chown $(stat -c %u:%g $(dirname {path})) {path}; restorecon {path}")
    say("setting", key, "in", path, sh(f"grep -c {key} {path}").strip())


def part_repeats():
    """A: the same very low again and again, each time with something else going on."""
    if not choose("Google"):
        return
    quiet()
    settled()
    t0 = very_low("very low, the form listens", True)
    again("again: the microphone opened just before", t0 + 300, tap_before=0.45)
    again("again: the form closed just before", t0 + 600, then=lambda at: (until(at - 0.25), sh("input keyevent KEYCODE_BACK")))
    # locked with a PIN
    until(t0 + 900 - 50)
    lock()
    say("locked:", locked())
    open_form()
    picture("locked")
    mic("locked")
    until(t0 + 900 - 12)
    sh("input keyevent KEYCODE_BACK")
    again("again: the phone locked, over its lock screen", t0 + 900, proof=locked, hold="locked", then=lambda at: (until(at - 1.6), picture("locked-listens")))
    say("afterwards:", locked(), [t for t, *_ in nodes()][:14])
    if tap("Close"):
        time.sleep(2)
        picture("after-Close")
        say("after Close:", [t for t, *_ in nodes()][:14])
    unlock()
    # a watch's app that reads every notification: the last one is taken away right before the new one
    until(t0 + 1200 - 150)
    setting("alerts", "separateAlerts")
    bridge = "nodomain.freeyourgadget.gadgetbridge"
    listener = f"{bridge}/{bridge}.externalevents.NotificationListener"
    if len(sys.argv) > 3:
        say(adb("install", "-g", sys.argv[3], timeout=200).strip()[-80:])
    sh(f"cmd notification allow_listener {listener}")
    sh(f"monkey -p {APP} -c android.intent.category.LAUNCHER 1")
    time.sleep(8)
    debug("SYNTHETIC --ez on true --ei level 45")

    def access():
        on = bridge in sh("settings get secure enabled_notification_listeners")
        live = bridge in sh("dumpsys notification | grep -A8 'Live notification listeners'")
        return f"Gadgetbridge has access: {on}, bound: {live}"

    say(access())
    time.sleep(10)
    say("up:", sh("dumpsys notification --noredact | grep -oE 'pkg=app.mauri.sukrara .*id=[0-9]+' | sort -u").strip()[:300])
    mic("form")
    again("again: Gadgetbridge reads the notifications", t0 + 1200, proof=access)
    # a low at notification volume
    debug("SYNTHETIC --ez on true --ei level 62")
    until(t0 + 1500 - 8)
    open_form()
    until(t0 + 1500 - 3.2)
    keep_listening("a low at notification volume", t0 + 1500, 900)


def part_sensor():
    """B: *Sensor ended* is no alert, so Sukrara has no player of its own behind it. The form listens."""
    if not choose("Google"):
        return
    quiet()
    last = sensor_ends()
    until(last + 900 - 10)
    open_form()
    until(last + 900 - 3)
    keep_listening("Sensor ended, the form listens", last, 150, seconds=16)


def sensor_ends():
    t = now()
    debug("SYNTHETIC --ez on true --ei level 110 --ez frozen true --ei endsInMin 1")
    return int(t) // 60 * 60


OTHER = "other.listens/other.Other"


def part_other():
    """C: the form was never open; another app listens, by the phone's speech service (.github/voice-emulator/other), as voice typing does."""
    say(adb("install", "-g", sys.argv[4], timeout=100).strip()[-60:])

    def proof():
        front = re.search(r"(?:mResumedActivity|ResumedActivity|topResumedActivity)\S*[:=].*?(\S+/\S+)", sh("dumpsys activity activities"))
        return f"in front: {front[1] if front else '?'}"

    quiet()
    settled()
    last = sensor_ends()
    until(last + 900 - 12)
    # it listens on by itself, again and again: nothing here touches it any more
    t = now()
    sh(f"am start -n {OTHER}")
    got = wait_for(lambda s: rung(t), t, 170)
    if got:
        say(f"it rang after {got[0][0] - last:.1f} s")
        measure("Sensor ended, another app listens", got[0][0] - 4, 16, proof)
        picture("other-sensor")
    sh("am force-stop other.listens")


def part_phone():
    """D: Android's recogniser on the phone itself."""
    open_form()
    if not mic("form"):
        return
    tap_mic("form")
    time.sleep(4)
    seen = nodes()
    say("options:", [t[:50] for t, *_ in seen])
    tap("On this phone", seen)
    time.sleep(1)
    seen = nodes()
    if tap("Download", seen):
        time.sleep(6)
        picture("download")
        seen = nodes()
        say("Android asks:", [t for t, *_ in seen])
        for yes in ("Download", "DOWNLOAD", "OK", "Allow", "Continue"):
            if tap(yes, seen):
                break
        for i in range(40):
            time.sleep(8)
            seen = nodes()
            if any(t == "Speak" for t, *_ in seen):
                break
            if i % 8 == 0:
                say("still:", [t[:60] for t, *_ in seen])
    picture("phone-ready")
    since = now()
    say("Speak tapped:", tap("Speak", nodes()))
    time.sleep(10)
    say("focus:", [(round(f[0] - since, 2), *f[1:4]) for f in focus(since)])
    quiet()
    settled()
    t0 = very_low("very low, the phone itself listens", True)
    again("again: the phone itself listens", t0 + 300)


def play(name):
    subprocess.Popen(["paplay", "--device=voice", f"{name}.wav"])


def part_words():
    """E: with a voice: what stands in the form when an alert ends the listening in the middle of a sentence."""
    if not choose("Google"):
        return
    since = now()
    tap_mic("form")
    time.sleep(1)
    play("whole")
    time.sleep(7)
    picture("words-whole")
    say("a whole sentence:", [t for t, *_ in nodes()])
    sh("input keyevent KEYCODE_BACK")
    quiet()
    at = boundary(35)
    debug("SYNTHETIC --ez on true --ei cycle 120")
    time.sleep(3)
    open_form()
    until(at - 4.2)
    tap_mic("form")
    until(at - 3.4)
    play("long")
    until(at - 0.6)
    picture("words-before")
    until(at - 0.2)
    measure("very low in the middle of a sentence", at - 4, 3, at=at)
    picture("words-after")
    say("afterwards:", [t for t, *_ in nodes()])
    time.sleep(5)
    say("later:", [t for t, *_ in nodes()])


def part_locked():
    """F: the yardstick for the lock screen: the phone locked and nobody listening, with nothing open and with the form open."""
    open_form()
    quiet()
    lock()
    say("locked:", locked())
    at = boundary(15)
    debug("SYNTHETIC --ez on true --ei cycle 120")
    until(at - 0.2)
    measure("the phone locked, nothing open", at - 4, 12, locked, at)
    until(at + 20)
    debug("SYNTHETIC --ez on true --ei level 45")
    for i, name in ((1, "again: locked, the form open, no microphone"), (2, "again: locked, nothing open")):
        until(at + i * 300 - 40)
        tap("Close")
        sh("input keyevent KEYCODE_POWER; sleep 3; input keyevent KEYCODE_WAKEUP")
        until(at + i * 300 - 6)
        if i == 1:
            open_form()
            picture("locked-form")
        until(at + i * 300 - 0.2)
        measure(name, at + i * 300 - 4, 12, locked, at + i * 300)


PARTS = {"locked": part_locked, "repeats": part_repeats, "sensor": part_sensor, "other": part_other, "phone": part_phone, "words": part_words}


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
    settled(300)
    quiet()

    PARTS[sys.argv[2]]()
    say("\n\n==== TABLE")
    for r in rows:
        say(r)
    tail.terminate()


main()
