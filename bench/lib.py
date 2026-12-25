# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
"""What a.py and b.py share. Only ever an emulator of GitHub's machine: refuses anything else."""
import datetime, html, os, re, sqlite3, subprocess, sys, tarfile, threading, time

APP = 'app.mauri.sukrara'
SER = 'emulator-5554'
OUT = os.environ.get('OUT', 'out')
PIN = '1234'
os.makedirs(OUT, exist_ok=True)
OFF = 0.0   # the emulator's clock against the machine's: every time here is the emulator's


def clk(): return time.time() + OFF


T0 = clk()
RESULTS = []


def say(s):
    line = '%s %s' % (time.strftime('%H:%M:%S'), s)
    print(line, flush=True)
    with open(OUT + '/say.txt', 'a') as f: f.write(line + '\n')


def adb(*a, t=60, raw=False):
    try: r = subprocess.run(['adb', '-s', SER, *map(str, a)], capture_output=True, timeout=t)
    except subprocess.TimeoutExpired: return b'' if raw else ''
    return r.stdout if raw else (r.stdout + r.stderr).decode(errors='replace').replace('\r', '')


def sh(c, t=60): return adb('shell', c, t=t)


def ts(s):
    m = re.match(r'(\d\d)-(\d\d) (\d\d):(\d\d):(\d\d)[.:](\d+)', s)
    if not m: return None
    return datetime.datetime(datetime.date.today().year, *map(int, m.groups()[:5]), tzinfo=datetime.timezone.utc).timestamp() + float('0.' + m[6])


# ---- the log, all of it, over restarts too
class Log(threading.Thread):
    def __init__(self):
        super().__init__(daemon=True); self.lines, self.cv, self.end = [], threading.Condition(), False

    def run(self):
        f = open(OUT + '/logcat.txt', 'a')
        while not self.end:
            p = subprocess.Popen(['adb', '-s', SER, 'logcat', '-v', 'time', '-b', 'main,system,events,crash'], stdout=subprocess.PIPE,
                                 stderr=subprocess.DEVNULL, text=True, errors='replace')
            last = self.lines[-1][0] if self.lines else 0
            for l in p.stdout:
                t = ts(l)
                if not t or t < last - 0.001: continue
                f.write(l)
                if not re.search(r'[Ss]ukrara|RingtonePlayer|notification_|wm_|FATAL|user_|viewroot_draw_event.*Alarm|input_focus|setMode', l): continue
                with self.cv: self.lines.append((t, l.rstrip())); self.cv.notify_all()
            f.flush(); time.sleep(1)

    def wait(self, pattern, since, timeout):
        end, seen = clk() + timeout, 0
        with self.cv:
            while True:
                for t, l in self.lines[seen:]:
                    if t >= since and re.search(pattern, l): return t, l
                seen = len(self.lines); left = end - clk()
                if left <= 0: return None
                self.cv.wait(left)

    def since(self, pattern, since, until=1e12):
        with self.cv: return [(t, l) for t, l in self.lines if since <= t <= until and re.search(pattern, l)]


LOG = Log()


def clock(t): return time.strftime('%H:%M:%S', time.gmtime(t)) + '.%d' % (t % 1 * 10)


# ---- results
def picture(name):
    p = '%s/%s.png' % (OUT, re.sub(r'[^\w-]+', '-', name)[:60])
    b = adb('exec-out', 'screencap', '-p', raw=True)
    if not b: return
    with open(p, 'wb') as f: f.write(b)
    try:
        from PIL import Image
        i = Image.open(p).convert('RGB'); i.thumbnail((360, 800)); i.save(p[:-4] + '.webp', quality=70); os.remove(p)
    except Exception: pass


def check(name, ok, why='', soft=False):
    RESULTS.append((name, bool(ok), str(why), soft))
    say('%s %s%s' % ('ok  ' if ok else 'look' if soft else 'FAIL', name, ' | ' + str(why) if why != '' else ''))
    if not ok and LOG:
        picture('fail-' + name)
        with LOG.cv: tail = [l for _, l in LOG.lines[-400:] if re.search(r'ukrara[.D]|RingtonePlayer|FATAL', l)][-25:]
        with open(OUT + '/fails.txt', 'a') as f: f.write('== %s | %s\n%s\n' % (name, why, '\n'.join(tail)))
    return bool(ok)


def finish():
    crash = LOG.since(r'FATAL EXCEPTION|Process: ' + APP, 0) if LOG else []
    check('no crash of the app', not [l for _, l in crash if APP in l], [l[-120:] for _, l in crash][:3])
    bad = [r for r in RESULTS if not r[1] and not r[3]]
    md = '\n'.join('| %s | %s | %s |' % ('ok' if o else 'look' if s else '**FAIL**', n, w.replace('|', '/')[:400]) for n, o, w, s in RESULTS)
    md = '**%s**, %d checks, %d min\n\n| | Check | Seen |\n|---|---|---|\n%s\n' % ('RED' if bad else 'GREEN', len(RESULTS), (clk() - T0) / 60, md)
    with open(OUT + '/result.md', 'w') as f: f.write(md)
    if os.environ.get('GITHUB_STEP_SUMMARY'):
        with open(os.environ['GITHUB_STEP_SUMMARY'], 'a') as f: f.write(md)
    say('RED: ' + ', '.join(r[0] for r in bad) if bad else 'GREEN')
    if LOG: LOG.end = True
    sys.exit(1 if bad else 0)


# ---- the phone
def booted(t=300):
    end = clk() + t
    adb('wait-for-device', t=t)
    while clk() < end:
        if sh('getprop sys.boot_completed', t=10).strip() == '1': break
        time.sleep(1)
    else: raise SystemExit('no boot')
    if sh('getprop ro.kernel.qemu').strip() != '1' and sh('getprop ro.boot.qemu').strip() != '1': raise SystemExit('not an emulator')
    root(); sync()


def root():
    for _ in range(20):
        if sh('id -u', t=10).strip() == '0': return
        adb('root', t=20); time.sleep(1.5)
    raise SystemExit('no root')


def sync():
    global OFF
    best = (9, 0)
    for _ in range(7):
        a = time.time(); o = sh('date +%s.%N').strip(); b = time.time()
        if re.match(r'\d+\.\d+$', o): best = min(best, (b - a, float(o) - (a + b) / 2))
    OFF = best[1]


def begin():
    booted()
    sh('cmd alarm set-timezone UTC; setprop persist.sys.timezone UTC; settings put global hide_error_dialogs 1; logcat -G 16M; svc power stayon true; '
       'settings put system sound_effects_enabled 0; settings put secure show_ime_with_hard_keyboard 0; settings put global stay_on_while_plugged_in 7')
    sync(); LOG.start()
    say('Android %s, crypto %s, clock %+.2f s' % (sh('getprop ro.build.version.release').strip(), sh('getprop ro.crypto.type').strip(), OFF))


def install(apk):
    o = adb('install', '-r', apk, t=300)
    if 'Success' not in o: raise SystemExit('install %s: %s' % (apk, o[-300:]))
    sh('pm grant %s android.permission.POST_NOTIFICATIONS; dumpsys deviceidle whitelist +%s' % (APP, APP))


def user_state(): return (re.search(r'State: (RUNNING_\w+)', sh('dumpsys user')) or [0, '?'])[1]


def unlock():
    for _ in range(4):
        sh('input keyevent 224; wm dismiss-keyguard'); time.sleep(1.5)
        if 'mDreamingLockscreen=true' not in sh('dumpsys window | grep mDreamingLockscreen') and user_state() == 'RUNNING_UNLOCKED': return True
        sh('input text %s; input keyevent 66' % PIN); time.sleep(2.5)
        if 'mDreamingLockscreen=true' not in sh('dumpsys window | grep mDreamingLockscreen') and user_state() == 'RUNNING_UNLOCKED': return True
    return False


# ---- the screen
class Node(dict):
    __getattr__ = dict.get

    @property
    def mid(self): a = self.box; return (a[0] + a[2]) // 2, (a[1] + a[3]) // 2


def nodes():
    x = adb('exec-out', 'uiautomator', 'dump', '/dev/tty', t=60); out = []
    for m in re.finditer(r'<node [^>]*>', x):
        g = lambda k: html.unescape((re.search(r'\b' + k + r'="([^"]*)"', m[0]) or [0, ''])[1])
        out.append(Node(text=g('text'), desc=g('content-desc'), cls=g('class'), pkg=g('package'), box=list(map(int, re.findall(r'-?\d+', g('bounds'))))[:4]))
    return [n for n in out if len(n.box) == 4]


def texts(ns=None): return [(n.text or n.desc).replace('\n', ' ') for n in (nodes() if ns is None else ns) if n.text or n.desc]


def find(w, ns=None, exact=False):
    f = (lambda s: s.lower() == w.lower()) if exact else (lambda s: w.lower() in s.lower())
    return next((n for n in (nodes() if ns is None else ns) if (n.text and f(n.text)) or (n.desc and f(n.desc))), None)


def tap(w, exact=False, wait=15):
    end = clk() + wait
    while True:
        n = find(w, exact=exact)
        if n: sh('input tap %d %d' % n.mid); return n
        if clk() > end: break
        time.sleep(1)
    say('   not on screen: %s | %s' % (w, ' / '.join(texts())[:300])); return None


def scroll_to(w, exact=False, tries=10, up=False):
    for _ in range(tries):
        n = find(w, exact=exact)
        if n and 250 < n.mid[1] < 2200: return n
        sh('input swipe 540 %s' % ('800 540 1700 300' if up else '1700 540 800 300')); time.sleep(1.2)
    return None


# ---- the app
def dbg(name, *x): return sh('am broadcast -n %s/.debug.DebugReceiver -a %s.debug.%s %s' % (APP, APP, name, ' '.join(map(str, x))))
def synthetic(*x): dbg('SYNTHETIC', '--ez on true', *x)
def open_app(): sh('am start -W -n %s/.MainActivity' % APP)
def data(area): return '/data/%s/%s' % ('data' if area == 'ce' else 'user_de/0', APP)


def bench(what, until):
    """The bench's own receiver (BenchReceiver.kt): its lines."""
    since = clk() - 0.5
    sh('am broadcast -n %s/.debug.BenchReceiver -a %s.bench.%s' % (APP, APP, what))
    LOG.wait(r'SukraraBench.*(%s|FAILED)' % until, since, 60)
    return [re.sub(r'^.*?SukraraBench\S*\s*\(\s*\d+\): ', '', l) for _, l in LOG.since('SukraraBench', since)]


def setup(level='--ei level 110'):
    """The first start by hand: Yours, pens."""
    open_app(); time.sleep(6)
    if not tap('Start', exact=True, wait=60): raise SystemExit('setup, step 1')
    time.sleep(3)
    if not tap('Yours', exact=True, wait=20): picture('setup-2'); raise SystemExit('setup, step 2')
    time.sleep(3)
    if not tap('You use pens', wait=20): picture('setup-3'); raise SystemExit('setup, step 3')
    time.sleep(3)
    synthetic(level); time.sleep(5)
    sh('am force-stop ' + APP); open_app(); time.sleep(8)


def pull(name):
    """Both areas of the app as they are at one moment (the app stands still meanwhile), unpacked."""
    pid = sh('pidof ' + APP).strip()
    if pid: sh('kill -STOP ' + pid)
    sh('cd / && tar -cf /data/local/tmp/s.tar data/data/%s data/user_de/0/%s 2>/dev/null' % (APP, APP), t=120)
    if pid: sh('kill -CONT ' + pid)
    d = '%s/%s' % (OUT, name); os.makedirs(d, exist_ok=True)
    adb('pull', '/data/local/tmp/s.tar', d + '.tar', t=120)
    with tarfile.open(d + '.tar') as t: t.extractall(d, filter=lambda m, p: m if m.isreg() or m.isdir() else None)
    os.remove(d + '.tar'); return d


def files(d):
    got = {}
    for area, base in (('ce', d + '/data/data/' + APP), ('de', d + '/data/user_de/0/' + APP)):
        for r, _, fs in os.walk(base):
            for f in fs:
                p = os.path.join(r, f); n = os.path.relpath(p, base)
                got['%s %s' % (area, n)] = p
    return got


def rows(d, db, sql):
    c = sqlite3.connect('%s/data/data/%s/databases/%s' % (d, APP, db))
    try: return c.execute(sql).fetchall()
    finally: c.close()


# ---- what the speaker gave, by Android's own mixer (as on the bench of #372, b8.py)
def flinger():
    af = sh('dumpsys -t 50 media.audio_flinger', t=70)
    with open('%s/flinger-%s.txt' % (OUT, time.strftime('%H%M%S', time.gmtime(clk()))), 'w') as f: f.write(af)
    return af


def power(af, since, until=1e12, loud=-60.0, gap=0.7):
    """[(start, seconds, loudest dBFS)] at the speaker."""
    seg, need = [], int(gap / 0.05)
    for part in re.split(r'\nOutput thread ', af)[1:]:
        part = re.split(r'\nInput thread ', part)[0]   # the emulator's microphone beeps once a second
        if 'SPEAKER' not in part.split('Signal power')[0]: continue
        fine = part.split('resolution: 50.0 ms')[-1] if 'resolution: 50.0 ms' in part else ''
        ls = [(ts(m[1]), m[2]) for m in re.finditer(r'(\d\d-\d\d \d\d:\d\d:\d\d\.\d+):([^\n]*)', fine.split('\n\n')[0])]
        cur, quiet = None, 0
        for i, (t, l) in enumerate(ls):
            vals = re.findall(r'-?\d+\.\d|-inf', l.split('sum')[0])
            if '[' in l: cur, quiet = None, 0
            step = 0.05
            if ']' not in l and i + 1 < len(ls) and '[' not in ls[i + 1][1] and vals: step = max(0.05, (ls[i + 1][0] - t) / len(vals))
            for k, v in enumerate(vals):
                at = t + k * step
                if at < since or at > until: continue
                if v == '-inf' or float(v) <= loud:
                    quiet += 1
                    if quiet >= need: cur = None
                    continue
                if cur is None: cur = [at, 0, -99.0]; seg.append(cur)
                cur[1] += 1; cur[2] = max(cur[2], float(v)); quiet = 0
    return sorted((round(a, 2), round(n * 0.05, 2), v) for a, n, v in seg if n >= 4)


def gains(af, since, pkg=None):
    """[(when, add or remove, dB)]: how loud the player of the app (or of Android's own sounds) was set, not what else sounds beside it."""
    uid = re.search(r'%s uid:(\d+)' % (pkg or APP), sh('pm list packages -U'))[1]; out = []
    for m in re.finditer(r'(\d\d-\d\d \S+) AT::(\w+)\s+\(\S+\)\s+(?:[A-Z]\s+)?\d+\s+\w+\s+\d+/\s*(\d+) [^\n]*? 0x\S+ \S+ \S+\s+\d+\s+\w+\s+\w+\s+\w+\s+(\S+)\s+(\S+)\s', af):
        if m[3] == uid and ts(m[1]) >= since: out.append((round(ts(m[1]) - since, 1), m[2], float(m[5])))
    return out


def said(p, t0): return ', '.join('%+.1f s: %.1f s at %.0f dB' % (a - t0, n, v) for a, n, v in p) or 'nothing'


def activity(since):
    """Recent activity's own file."""
    out = []
    for l in sh('tail -c 60000 %s/files/diag/activity.log' % data('ce')).splitlines():
        m = re.match(r'(\d{4}-\d\d-\d\dT\d\d:\d\d:\d\d)(\.\d+)?Z (.*)', l)
        if m:
            t = datetime.datetime.fromisoformat(m[1] + '+00:00').timestamp() + float(m[2] or 0)
            if t >= since: out.append((t, m[3]))
    return out


def records():
    """The app's notifications: [(channel, title, text)]."""
    d = sh('dumpsys notification --noredact', t=70).split('mArchive')[0]; out = []
    for r in re.split(r'\n\s+NotificationRecord\(', d)[1:]:
        if 'pkg=' + APP not in r[:300]: continue
        g = lambda k: (re.search(k + r'=\w+ \((.*?)\)\n', r) or [0, ''])[1]
        out.append(((re.search(r'channel=(\S+)', r) or [0, '?'])[1], g('android.title'), g('android.text')))
    return out
