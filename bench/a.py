# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
"""A. The storage moves: an update over the last release keeps every file, and a phone that restarted and was not unlocked
reads on and rings. python3 a.py old.apk new.apk [update]   (update: only the first half)"""
import csv, difflib, hashlib, sys, time
import lib
from lib import *

OLD, NEW = sys.argv[1:3]
PASSWORD = 'made-up-password-29'
# Written again by itself with every reading, start or check; everything else has to be the same byte for byte.
LIVING = re.compile(r'files/(recent-readings\.json|locked-boot\.json|diag/|crash/exits\.txt|state/(alert_state|monitor-record|sensor_end|watches|update|home-banners|set_care|sensor-calendar)\.json)|^\w+ databases/|no_backup/|shared_prefs/|files/(profile|datastore/)|app_')
NOTICE = re.compile(r'damaged|storage is full|couldn.t be (read|saved)|not enough (space|storage)|started again|can.t save', re.I)
CACHE = re.compile(r'^\w+ (cache|code_cache)/|^ce databases/.*-(wal|shm|journal)$|\.lck$')
TREAT = 'select * from treatments order by id'


def kept(name, d): return {k: v for k, v in files(d).items() if not CACHE.search(k)}


def state(when):
    s = '\n'.join(bench('STATE', 'STATE end'))
    check(when + ': alert levels 82 and 58', 'low=82.0 very_low=58.0' in s, s[:400])
    check(when + ': the kept password opens', 'password=' + PASSWORD in s and 'sensor=' + PASSWORD in s, re.findall(r'password=.*|sensor=.*', s))
    check(when + ': the app itself knows of no damaged, replaced or failing store', 'damaged=[]' in s and 'replaced=false' in s and 'trouble=null' in s, re.findall(r'(?:damaged|replaced|trouble)=.*', s))


def home(when):
    open_app(); time.sleep(4); t = texts(); picture(when + '-home')
    check(when + ': home shows no storage notice', t and not [x for x in t if NOTICE.search(x)], ' / '.join(t)[:250])


def minutes(d, a, b): return rows(d, 'sukrara.db', "select t/60000, count(*), min(mgdl), min(source) from readings where t between %d and %d group by t/60000 order by 1" % (a * 1000, b * 1000))


def run():
    begin()
    say('--- the last release'); install(OLD); setup('--ei cycle 10 --ei hours 0 --ei history 1'); 
    lib.check('first start finished on the old version', 'Start' not in texts(), texts()[:6])
    print(bench('SEED', 'SEED done')); dbg('PUMP', '--es state auto'); time.sleep(130)
    state('before'); home('before')
    before = pull('before'); f1 = kept('before', before)
    n1 = [rows(before, 'sukrara.db', 'select count(*) from ' + t)[0][0] for t in ('readings', 'treatments')]
    mute = open(f1['de files/state/alert_state.json']).read() if 'de files/state/alert_state.json' in f1 else ''
    until = re.search(r'"high":\{"until":\d+', mute)
    say('   before: %d files, %d readings, %d treatments; mute: %s' % (len(f1), *n1, until and until[0][:200]))
    lib.check('the old version really has it all', n1[0] > 1400 and n1[1] >= 30 and until and any('pump.db' in k for k in f1), (n1, mute[:300]))

    say('--- the update'); t0 = clk(); install(NEW)
    back = LOG.wait(r'Sukrara\.monitor.*start \(', t0, 90)
    say('   by itself: %s' % (back and '%.0f s, %s' % (back[0] - t0, back[1][-80:])))
    time.sleep(20); open_app(); time.sleep(150)
    state('after'); home('after')
    after = pull('after'); f2 = kept('after', after)
    with open(OUT + '/files.txt', 'w') as f: f.write('\n'.join(difflib.unified_diff(sorted(f1), sorted(f2), 'before', 'after', lineterm='', n=999)))
    gone, new = sorted(set(f1) - set(f2)), sorted(set(f2) - set(f1))
    lost = [k for k in gone if not re.search(r'no_backup|shared_prefs|app_webview|profileInstalled', k)]
    check('no file is gone', not lost, gone)
    check('no file is new or renamed', not new, new)
    both = sorted({k[3:] for k in f2 if k[:2] == 'ce'} & {k[3:] for k in f2 if k[:2] == 'de'})
    was = sorted({k[3:] for k in f1 if k[:2] == 'ce'} & {k[3:] for k in f1 if k[:2] == 'de'})
    check('no file in both areas that was not before', not set(both) - set(was), both)
    check('no .corrupt-* and no .tmp', not [k for k in files(after) if '.corrupt' in k or k.endswith('.tmp')], [k for k in files(after) if '.corrupt' in k or k.endswith('.tmp')])
    h = lambda p: hashlib.sha256(open(p, 'rb').read()).hexdigest()[:12]
    same = [k for k in f1 if k in f2 and h(f1[k]) == h(f2[k])]; other = [k for k in f1 if k in f2 and k not in same]
    wrong = [k for k in other if not LIVING.search(k)]
    check('what does not live is the same byte for byte', not wrong, '%d the same, %d living ones changed: %s%s' % (len(same), len(other) - len(wrong), [k for k in other if k not in wrong], ' | WRONG ' + ', '.join('%s %.150r -> %.150r' % (k, open(f1[k], 'rb').read(), open(f2[k], 'rb').read()) for k in wrong) if wrong else ''))
    a, b = (set(rows(d, 'sukrara.db', 'select * from readings')) for d in (before, after))
    check('every reading is there, unchanged, and new ones came', a <= b and len(b) >= len(a) + 2, '%d before, %d of them after, %d new' % (len(a), len(a & b), len(b - a)))
    m = minutes(after, t0 - 90000, clk() + 60)
    check('no minute twice', all(x[1] == 1 for x in m), [x for x in m if x[1] > 1][:5])
    now = [x[0] for x in m]; gaps = [(p, q - p) for p, q in zip(now, now[1:]) if q - p > 1 and q * 60 > t0 - 300]
    check('readings go on over the update', sum(q - 1 for _, q in gaps) <= 2, gaps)
    check('every treatment is the same', rows(before, 'sukrara.db', TREAT) == rows(after, 'sukrara.db', TREAT), len(rows(after, 'sukrara.db', TREAT)))
    for t in ('auto_dose', 'delivery', 'mode', 'pump_part', 'pump_alarm', 'pump_bolus', 'iob', 'pump_status'):
        q = 'select %s from %s' % ('source, model, algorithm' if t == 'pump_status' else '*', t); x, y = (set(rows(d, 'pump.db', q)) for d in (before, after))
        check('pump: %s kept' % t, x <= y, '%d before, %d of them after' % (len(x), len(x & y)))
    mute2 = open(f2['de files/state/alert_state.json']).read() if 'de files/state/alert_state.json' in f2 else ''
    check('the mute is kept', until and until[0] in mute2, (until and until[0][:120], mute2[:200]))
    if sys.argv[3:] == ['update']: return

    say('--- a restart, not unlocked')
    dbg('PUMP', '--ez on false'); sh('locksettings set-pin ' + PIN)
    synthetic('--ei cycle 99 --ei hours 0'); time.sleep(75)
    old = pull('before-restart'); have = set(rows(old, 'sukrara.db', 'select * from readings')); down = clk()
    adb('reboot'); time.sleep(8); booted(); up = clk()
    say('   up again after %.0f s, %s' % (up - down, user_state()))
    check('restarted and locked', user_state() == 'RUNNING_LOCKED', user_state())
    start = LOG.wait(r'Sukrara\.monitor.*start \(', down + 5, 120)
    check('monitoring starts before the unlock', start and 'LockedBoot' in start[1], start and start[1][-120:])
    s = '\n'.join(bench('LOCKED', 'LOCKED end')); check('before the unlock: the level 82 and the sensor\'s secret can be read', 'unlocked=false low=82.0' in s and 'sensor=' + PASSWORD in s, s)
    seen, ring, end, shots = {}, None, clk() + 900, 0
    while clk() < end:
        for c, ti, tx in records():
            v = re.search(r'\b(\d{2,3})\b', ti + ' ' + tx)
            if v and c.startswith(('glucose', 'status')) or v and 'alert' in c: seen.setdefault((c, ti[:60], tx[:60]), clk())
        r = LOG.since(r'RingtonePlayer.*play|own ring \d+: heard', down + 5)
        if r and not ring: ring = r[0]; say('   ring: ' + ring[1][-150:]); picture('ring-locked')
        if ring and clk() > ring[0] + 9: break
        if not ring and shots < 3 and clk() > start[0] + 70 * (shots + 1): shots += 1; sh('input keyevent 224'); time.sleep(1); picture('locked-%d' % shots)
        time.sleep(4)
    say('   notifications before the unlock: ' + ' | '.join('%s %s %s, %s' % (clock(t), *k) for k, t in seen.items()))
    af, now = flinger(), records()
    for n, c in (('notification', 'dumpsys notification --noredact'), ('audio', 'dumpsys audio')):
        with open('%s/locked-%s.txt' % (OUT, n), 'w') as f: f.write(sh(c, t=70))
    check('still locked at the ring', user_state() == 'RUNNING_LOCKED', user_state())
    csvrows = [l.split(',') for l in sh('cat %s/files/locked-readings.csv' % data('de')).splitlines() if re.match(r'\d+,', l)]
    vals = [(clock(int(r[0]) / 1000), r[1]) for r in csvrows]
    check('new values come before the unlock', len(vals) >= 4, vals)
    alert = [r for r in now if 'alert' in r[0]] or [r for r in now if 'ow' in r[1]]
    check('the alert is posted before the unlock', LOG.since(r'notification_enqueue.*%s.*alert\S*low' % APP, down) or alert, alert or now)
    p = power(af, up - 5) if ring else []
    check('it rings: the speaker has its sound', ring and p, '%s; speaker %s' % (ring and clock(ring[0]) + ' ' + ring[1][-90:], said(p, ring[0] if ring else 0)))
    at = [int(r[1]) for r in csvrows if ring and int(r[0]) / 1000 <= ring[0] + 1]
    check('it rang at the changed level (82, not 70)', at and 70 < at[-1] < 82 and all(v >= 82 for v in at[:-1]), at)

    say('--- the unlock'); time.sleep(20); t1 = clk(); locked_now = [l for l in sh('cat %s/files/locked-readings.csv' % data('de')).splitlines() if re.match(r'\d+,', l)]
    check('unlocked', unlock(), user_state()); time.sleep(150)
    end = pull('unlocked'); f3 = files(end); b = set(rows(end, 'sukrara.db', 'select * from readings'))
    check('nothing from before the restart is gone', have <= b, '%d, %d of them there' % (len(have), len(have & b)))
    got = {(t, v) for t, s_, v, r in b}
    check('every reading from before the unlock is in the history', all((int(l.split(',')[0]), int(l.split(',')[1])) in got for l in locked_now), '%d of them' % len(locked_now))
    m = minutes(end, up - 60, clk()); now = [x[0] for x in m]
    check('no gap and none twice since the restart', now and len(now) == now[-1] - now[0] + 1 and all(x[1] == 1 for x in m) and now[-1] * 60 > t1 + 60, '%d minutes, %s to %s' % (len(now), now and clock(now[0] * 60), now and clock(now[-1] * 60)))
    prior = [x[0] for x in minutes(end, down - 600, up)]
    say('   off for the restart: %s' % [(clock(p * 60), q - p - 1) for p, q in zip(prior + now[:1], prior[1:] + now[:1]) if q - p > 1])
    check('no .corrupt-*, the file of the locked time is gone', not [k for k in f3 if '.corrupt' in k or 'locked-readings' in k], [k for k in f3 if '.corrupt' in k or 'locked-readings' in k])
    known = kept('', end); lost = [k for k in f2 if k not in known and not re.search(r'no_backup|shared_prefs|app_webview|locked', k)]
    check('no file is gone after the restart', not lost, lost)
    state('unlocked'); home('unlocked')


try: run()
except SystemExit as e: check('the script came to its end', False, e)
except Exception as e:
    import traceback; traceback.print_exc(); check('the script came to its end', False, repr(e))
finish()
