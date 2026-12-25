# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
"""B. The owner's alarm choices (#377, #234): Close, a call, two alerts close together, a pen's Undo. python3 b.py new.apk [parts]"""
import json, sys, time
from lib import *

SETTINGS = {'v': 1, 'alerts': {'low': {'on': True, 'mgdl': 70, 'repeatMin': 5, 'alarm': True}, 'very_low': {'on': True, 'mgdl': 65, 'repeatMin': 5, 'alarm': True},
                               'falling_fast': {'on': True, 'rate': 2.0, 'repeatMin': 5, 'alarm': False}}}
STORE = data('de') + '/datastore/alerts.preferences_pb'
SOUND = r'RingtonePlayer.*play uri|RingtonePlayer.*\bplay\b|own ring \d+: started'
CLOSE = None


def varint(n):
    b = b''
    while True:
        c = n & 127; n >>= 7
        if n: b += bytes([c | 128])
        else: return b + bytes([c])


def field(tag, b): return bytes([tag << 3 | 2]) + varint(len(b)) + b


def settings(separate=False):
    pb = field(1, field(1, b'alerts') + field(2, field(5, json.dumps(SETTINGS).encode())))
    if separate: pb += field(1, field(1, b'separateAlerts') + field(2, bytes([1 << 3, 1])))
    with open(OUT + '/alerts.pb', 'wb') as f: f.write(pb)
    sh('am force-stop ' + APP); adb('push', OUT + '/alerts.pb', '/data/local/tmp/alerts.pb')
    # as the app itself: the file keeps its owner and label
    sh("chmod 644 /data/local/tmp/alerts.pb; run-as %s sh -c 'mkdir -p %s; cat /data/local/tmp/alerts.pb > %s'" % (APP, os.path.dirname(STORE), STORE))
    open_app(); time.sleep(5)
    say('   settings: %s' % bench('STATE', 'STATE end')[:1])


def fresh():
    """At 110, nothing remembered of earlier alerts, unlocked, on the launcher."""
    synthetic('--ei level 110 --ei hours 3'); time.sleep(4); unlock()
    sh('am force-stop %s; rm -f %s/files/state/alert_state.json*' % (APP, data('de'))); open_app(); time.sleep(7); sh('input keyevent HOME'); time.sleep(1); sync()


def dark(): sh('input keyevent 223'); time.sleep(3)
def low(cycle=135): t = clk(); synthetic('--ei cycle %d --ei hours 3' % cycle); return t
def page(): return 'AlarmActivity' in ''.join(re.findall(r'(?:topResumedActivity|ResumedActivity).*', sh('dumpsys activity activities')))
def up(): return [r for r in records() if re.search(r'[Ll]ow', r[1] + r[2])]


def learn():
    """Where Close is, and how the alert sounds when nobody touches it."""
    global CLOSE
    fresh(); dark(); t = low(); s = LOG.wait(SOUND, t, 40)
    for _ in range(6):
        ns = nodes(); n = find('Close', ns, exact=True)
        if n: CLOSE = n.mid; break
        time.sleep(1)
    picture('page'); time.sleep(12); p = power(flinger(), t)
    check('the alarm\'s page is up over the lock screen, with Close', CLOSE and s, '%s | %s' % (CLOSE, ' / '.join(texts(ns))[:200]))
    say('   untouched: sound asked %+.1f s; speaker %s' % (s[0] - t if s else -1, said(p, t)))
    if not CLOSE: raise SystemExit('no Close')
    return p


def close():
    sh('input tap %d %d' % CLOSE); return clk()


def ring_after(t, wait): return LOG.wait(SOUND, t, wait)


def close_early(n):
    """Close within the first moment of the sound: silent, and it tries again within a minute."""
    fresh(); dark(); t = low(); s = LOG.wait(SOUND, t, 40)
    if not s: return check('early Close %d: it rang' % n, False)
    # as soon as the page has the touch: with a lock screen its shade keeps that for 2.6 s on this slow phone, so these go without one
    f = LOG.wait(r'input_focus.*Focus entering.*AlarmActivity', t, 6); time.sleep(max(0, s[0] + 0.8 - clk())); say('   the page has the touch %+.1f s after the sound was asked for' % (f[0] - s[0] if f else -9))
    c = close(); time.sleep(4); p = power(flinger(), t); a = [x for x in activity(t) if 'page: closed' in x[1]]
    early = a and 'tries again' in a[0][1]
    after = [x for x in p if x[0] + x[1] > c + 0.8]
    check('early Close %d: silent at once' % n, a and not after, 'Close %+.1f s after the sound was asked for; speaker %s | %s' % (c - s[0], said(p, s[0]), [x[1] for x in a]))
    sh('input keyevent 223')   # without a lock screen the page comes only from a dark one: on a lit, open phone Android shows a banner instead
    r = ring_after(c + 1.5, 75)
    if early:
        time.sleep(4); return check('early Close %d: rings again within a minute, page back' % n, r and r[0] - c < 70 and page(), 'after %s s' % (r and round(r[0] - c)))
    else: check('early Close %d: the tap came in the first moment' % n, False, 'it counted as heard; no ring in 75 s: %s' % (not r), soft=not r)


def close_late(what='Close at 3 s'):
    fresh(); dark(); t = low(); s = LOG.wait(SOUND, t, 40)
    if not s: return check(what + ': it rang', False)
    time.sleep(max(0, s[0] + 3.7 - clk())); b = page(); c = close(); time.sleep(4); p = power(flinger(), t)
    a = [x[1] for x in activity(t) if 'page: closed' in x[1]]
    check(what + ': silent at once', b and a and p and not [x for x in p if x[0] + x[1] > c + 0.8], 'Close %+.1f s after the sound was asked for; speaker %s | %s' % (c - s[0], said(p, s[0]), a))
    check(what + ': only the sound: the alert stays up, the page is gone', up() and not page() and a and 'tries again' not in a[0], (up(), 'page up' if page() else 'page gone'))
    picture(what)
    r = ring_after(c + 1.5, 90); check(what + ': nothing in the next 90 s', not r, r and r[1][-100:])
    r = ring_after(c + 1.5, 270); check(what + ': rings again at its 5 minutes', r and 270 <= r[0] - s[0] <= 370, r and '%.0f s after the first' % (r[0] - s[0]))


def back(p0):
    fresh(); dark(); t = low(); s = LOG.wait(SOUND, t, 40); time.sleep(3)
    b = page(); sh('input keyevent 4'); time.sleep(12); p = power(flinger(), t)
    whole = sum(x[1] for x in p0); got = sum(x[1] for x in p)
    check('Back leaves the page and the sound goes on to its end', b and not page() and got > whole - 1.0, 'speaker %s; untouched %.1f s' % (said(p, t), whole))


def tone(name):
    """Low's sound in Android's settings."""
    sh('input keyevent 224'); unlock()
    sh('am start -a android.settings.CHANNEL_NOTIFICATION_SETTINGS --es android.provider.extra.APP_PACKAGE %s --es android.provider.extra.CHANNEL_ID alert_alarm.low' % APP); time.sleep(4)
    if tap('SKIP', exact=True, wait=6):   # Google Play services' own page about the phone number, once
        time.sleep(3); sh('am start -a android.settings.CHANNEL_NOTIFICATION_SETTINGS --es android.provider.extra.APP_PACKAGE %s --es android.provider.extra.CHANNEL_ID alert_alarm.low' % APP); time.sleep(4)
    n = scroll_to('Sound', exact=True, tries=3)
    if not n: tap('Advanced', wait=2); n = scroll_to('Sound', exact=True, tries=4)
    if not n: check('Low on a looping tone (%s)' % name, False, texts()[:12]); return False
    sh('input tap %d %d' % n.mid); time.sleep(3)
    n, seen = None, []
    for _ in range(9):   # Google's picker has its sounds in collections
        for c in [x for x in texts() if x not in seen]:
            ns = nodes(); k = find(c, ns, exact=True); m = k and [y for y in ns if re.match(r'\d+ Sounds', y.text or '') and 0 < y.mid[1] - k.mid[1] < 120]
            seen.append(c)
            if not m: continue
            sh('input tap %d %d' % k.mid); time.sleep(3); n = scroll_to(name, exact=True, tries=5); say('   collection %s: %s' % (c, 'yes' if n else ', '.join(texts())[-160:]))
            if n: break
            sh('input keyevent 4'); time.sleep(2)
        if n: break
        sh('input swipe 540 1900 540 1300 400'); time.sleep(1.5)
    if not n: check('Low on a looping tone (%s)' % name, False, 'not tried: this picker has none; %s' % seen, soft=True); return False
    sh('input tap %d %d' % n.mid); time.sleep(1.5)
    any(tap(w, exact=True, wait=2) for w in ('Save', 'OK', 'Apply')) or sh('input keyevent 4'); time.sleep(1.5)
    m = re.search(r"mId='alert_alarm\.low'[^\n]*?mSound=(\S+?),", sh('dumpsys notification --noredact', t=70)); sh('input keyevent HOME')
    return check('Low on a looping tone (%s)' % name, m and ('media' in m[1] or 'settings' in m[1]), m and m[1])


def looping():
    if not tone('Default (Cesium)'): return
    fresh(); dark(); t = clk(); synthetic('--ei level 68 --ei hours 3'); LOG.wait(SOUND, t, 40); time.sleep(16)
    say('   untouched: speaker %s | %s' % (said(power(flinger(), t), t), [l[-70:] for _, l in LOG.since(r'own ring|RingtonePlayer.*(player\.start|stop|onComp)', t)][:8]))
    fresh(); dark(); t = clk(); synthetic('--ei level 68 --ei hours 3'); s = LOG.wait(SOUND, t, 40)
    if not s: return check('looping tone: it rang', False)
    time.sleep(max(0, s[0] + 3.7 - clk())); b = page(); c = close(); time.sleep(5); p = power(flinger(), t)
    check('looping tone: Close stops it', b and p and not [x for x in p if x[0] + x[1] > c + 0.8], 'Close %+.1f s; speaker %s | %s' % (c - s[0], said(p, s[0]), [l[-60:] for _, l in LOG.since('RingtonePlayer.*(stop|STOP)', c - 0.5)][:2]))
    r = ring_after(c + 1.5, 70); p = power(flinger(), c + 1.5); check('looping tone: nothing a minute later', not r and not p, (r and r[1][-100:], said(p, c)))


def loudest(p): return max((x[2] for x in p), default=-99)


def call():
    """Android rings nothing while the phone rings with a call: Sukrara's own sound does. The call's own ringtone is at the lowest volume, to hear the alert beside it."""
    say('   ' + sh('cmd media_session volume --stream 2 --set 1; cmd media_session volume --stream 2 --get').strip()[-90:])
    fresh(); dark(); t = low(); s = LOG.wait(SOUND, t, 40); time.sleep(8); base = loudest(power(flinger(), t))
    fresh(); dark(); adb('emu', 'gsm', 'call', '5551234'); time.sleep(4)
    ringing = 'mCallState=1' in sh('dumpsys telephony.registry'); c0 = clk(); before = power(flinger(), c0 - 3)
    t = low(); own = LOG.wait(r'own ring \d+: heard|RingtonePlayer.*player\.start', t, 40); time.sleep(6); p = power(flinger(), t); picture('call-rings')
    check('a call only rings: the alert is as loud as ever', ringing and own and abs(loudest(p) - base) <= 3, 'alone %.0f dB, in the call\'s ringing %s; the ringing itself %s; %s' % (base, said(p, t), said(before, c0), [l[-60:] for _, l in LOG.since(r'own ring|notification_alert.*\|100\d\||player\.start', t)][:7]))
    adb('emu', 'gsm', 'cancel', '5551234'); time.sleep(3)
    # somebody picks up a second into it: Android's own sound (look only: Android plays it), then Sukrara's own, which takes over
    # where Android drops a second sound within 1.1 s
    for whose in ('Android', 'Sukrara'):
        fresh(); dark(); adb('emu', 'gsm', 'call', '5551234'); time.sleep(4); t = clk()
        if whose == 'Android': low()
        else: dbg('ALERTS', '--es kinds falling_fast,very_low --el gapMs 300')
        own = LOG.wait(r'own ring \d+: moved forward' if whose == 'Sukrara' else r'RingtonePlayer.*player\.start', t, 25); time.sleep(0.8); adb('emu', 'gsm', 'accept', '5551234'); x = clk()
        up_ = LOG.wait('somebody picked up', t, 5); time.sleep(4); af = flinger(); g = gains(af, t, None if whose == 'Sukrara' else 'com.android.systemui')
        why = 'picked up %s s after accept; the player\'s gain %s; %s' % (up_ and round(up_[0] - x, 1), g, [l[-60:] for _, l in LOG.since(r'own ring|RingtonePlayer.*(player\.start|stop|onComp)', t)][:12])
        if whose == 'Sukrara': check('somebody picks up: Sukrara\'s sound goes down at once', own and up_ and up_[0] - x < 1.5 and g and g[-1][2] <= -17, why)
        else: say('   somebody picks up during Android\'s own sound: ' + why)
        if whose == 'Android': adb('emu', 'gsm', 'cancel', '5551234'); time.sleep(3)
    # an alert that begins during the call
    # the call stays: a new app process with nothing remembered
    synthetic('--ei level 110 --ei hours 3'); time.sleep(4); sh('am force-stop %s; rm -f %s/files/state/alert_state.json*' % (APP, data('de')))
    synthetic('--ei level 110 --ei hours 3'); time.sleep(8); offhook = 'mCallState=2' in sh('dumpsys telephony.registry')
    t = low(); s = LOG.wait(SOUND + r'|own ring \d+', t, 40); time.sleep(12); p = power(flinger(), t); picture('in-call')
    g = gains(open(OUT + '/' + sorted(f for f in os.listdir(OUT) if f.startswith('flinger'))[-1]).read(), t)
    check('during a call: not loud at the ear, but there', offhook and s and g and max(x[2] for x in g) <= -17 and up(), 'its player\'s gain %s; %s' % (g, [l[-70:] for _, l in LOG.since('own ring', t)][:8]))
    adb('emu', 'gsm', 'cancel', '5551234'); time.sleep(3)


def close_two():
    """Very low rings, Close, and a milder one within 10 s: it must ring by itself, not share the stopped sound."""
    fresh(); dark(); t = low(); s = LOG.wait(SOUND, t, 40); time.sleep(max(0, s[0] + 3.7 - clk()) if s else 0); c = close(); time.sleep(1.2)
    d = clk(); dbg('ALERTS', '--es kinds falling_fast'); time.sleep(12); p = [x for x in power(flinger(), c + 0.8)]; how = [l.split('ALERTS: ')[-1] for _, l in LOG.since('ALERTS: ', d)]
    check('a milder alert right after a closed louder one rings by itself', s and p, 'Close, then %.1f s later: speaker %s | %s' % (d - c, said(p, d), how))
    # nobody touches anything: the louder first, the milder 3 s after; then the other way round
    for kinds in ('very_low,falling_fast', 'falling_fast,very_low'):
        fresh(); dark(); d = clk(); dbg('ALERTS', '--es kinds %s --el gapMs 3000' % kinds); time.sleep(18); p = power(flinger(), d)
        how = [l.split('ALERTS: ')[-1] for _, l in LOG.since('ALERTS: ', d)]
        check('two alerts 3 s apart (%s): both are heard or seen' % kinds, p and len(how) == 2 and not [h for h in how if re.search(r'not posted|nobody|no sound', h)], 'speaker %s | %s' % (said(p, d), how))
    fresh(); dark(); t = low(111); s = LOG.wait(SOUND, t, 100); time.sleep(12)
    check('two alerts from one reading, by the rules', s, '%s | %s | %s' % (said(power(flinger(), t), t), [x[1][:70] for x in activity(t) if 'alerts' in x[1]][:6], records()))


def pen():
    fresh(); sh('settings put global window_animation_scale 1')
    def amounts():
        d = pull('pen'); return [(k, a) for k, a, x in rows(d, 'sukrara.db', 'select kind, amount, deleted from treatments') if not x]
    def read(first):
        open_app(); time.sleep(3); dbg('PEN_READ', '--es doses "-2:6" --ez first true --es serial CD765432%d' % first); time.sleep(4)
        ns = nodes()
        for w in ('Turn on',):
            if find(w, ns): say('   pen asks: %s; %s' % (' / '.join(texts(ns))[:200], w)); tap(w); time.sleep(3); return None
        u = find('Undo', ns, exact=True); f = next((n for n in ns if n.cls and 'EditText' in n.cls and re.search('arb', (n.text or '') + (n.desc or ''))), None)
        if not f:
            c = find('Carbs', ns); f = c and next((n for n in ns if 'EditText' in (n.cls or '') and n.box[0] <= c.mid[0] <= n.box[2] and n.box[1] - 90 <= c.mid[1] <= n.box[3] + 90), c)
        if not u or not f: picture('pen-screen'); say('   pen: ' + ' / '.join(texts(ns))[:300]); return None
        sh('input tap %d %d' % f.mid); time.sleep(1); sh('input text 45'); time.sleep(1.2)
        ns = nodes(); return find('Undo', ns, exact=True) or u, texts(ns)
    read(9)   # turns the reading on
    sh('input keyevent 4; input keyevent HOME'); time.sleep(3); bad, done, shown = [], 0, []
    for i in range(6):
        r = read(i)
        if not r: continue
        u, tx = r; shown = [x for x in tx if '45' in x] or shown
        if i == 0: picture('pen-typed')
        sh('input tap %d %d; input keyevent 4' % u.mid if i % 2 == 0 else 'input tap %d %d & input keyevent 4; wait' % u.mid); time.sleep(3)
        got = amounts(); done += 1
        if got: bad.append((i, got))
        sh('input keyevent 4; input keyevent HOME'); time.sleep(6)
    check('a pen: Undo and Back at once, with 45 g typed: neither dose nor carbs are logged', done >= 5 and shown and not bad, '%d times; typed: %s; left behind: %s' % (done, shown, bad))
    r = read(7)
    if r:
        sh('input tap %d %d' % r[0].mid); time.sleep(2.5); picture('pen-undone'); s = find('Save 45'); n = [x for x in texts() if 'Save' in x or 'ndone' in x]
        if s: sh('input tap %d %d' % s.mid); time.sleep(3)
        got = amounts(); check('a pen: Undo, then Save 45 g: the carbs alone', s and len(got) == 1 and got[0][1] == 45, (n, got))
    else: check('a pen: Undo, then Save 45 g: the carbs alone', False, 'no pen screen')


def run():
    begin(); install(sys.argv[1]); setup(); sh('locksettings set-pin ' + PIN); settings()
    parts = (sys.argv[2] if sys.argv[2:] else 'early,close,call,two,pen,loop').split(',')
    def part(name, f):
        if name in parts:
            say('--- ' + name)
            try: f()
            except Exception as e: import traceback; traceback.print_exc(); check(name + ' came to its end', False, repr(e))
    p0 = learn()
    def closes():
        close_late(); back(p0)
        settings(separate=True); close_late('Close with separate notifications'); settings()
    def early():
        sh('locksettings clear --old %s; locksettings set-disabled true' % PIN)
        got = [close_early(n) for n in (1, 2, 3, 4)]
        check('two early ones at least came in the first moment', got.count(True) >= 2, got)
        sh('locksettings set-disabled false; locksettings set-pin ' + PIN)
    part('early', early); part('close', closes); part('call', call); part('two', close_two); part('pen', pen); part('loop', looping)


try: run()
except SystemExit as e: check('the script came to its end', False, e)
except Exception as e:
    import traceback; traceback.print_exc(); check('the script came to its end', False, repr(e))
finish()
