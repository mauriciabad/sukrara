# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
# Days of a MiniMed pump through generate.py's rules (docs/51 "Clocks"): `python3 simulate.py [--full] [--old FILE]...`.
# A made-up pump writes a reading every 5 minutes and boluses on a clock of its own; MiniMed Mobile uploads with the
# delays it has; Sukrara reads the answers. What it holds must be what happened: nothing lost, nothing twice, the newest
# reading the pump's newest. --old runs another generate.py (an earlier version's) beside it, with its store's rule.
import ast
import functools
import multiprocessing
import random
import sys
import types

HERE = __file__.rsplit("/", 1)[0] if "/" in __file__ else "."
DAY0 = 1797120000  # 2026-12-13 00:00:00 UTC
H = 3600


def rules(path):
    """generate.py's functions and constants, without writing its fixtures."""
    m = types.ModuleType("rules")
    m.__file__ = path
    for n in ast.parse(open(path, encoding="utf-8").read()).body:
        keep = isinstance(n, (ast.FunctionDef, ast.ClassDef, ast.Import, ast.ImportFrom)) or (
            isinstance(n, ast.Assign) and all(isinstance(x, ast.Name) for x in n.targets))
        if keep:
            try:
                exec(compile(ast.Module([n], []), path, "exec"), m.__dict__)
            except Exception:  # a fixture's own value: not a rule
                pass
    m.naive, m.stamp = functools.lru_cache(None)(m.naive), functools.lru_cache(None)(m.stamp)
    return m


def at(clock, t):
    """A clock [(from, offset), ...] at real time t."""
    o = clock[0][1]
    for a, x in clock:
        if t >= a:
            o = x
    return o


class World:
    """One pump for `days`: its clock and the phone's, its readings and boluses, and MiniMed Mobile's uploads."""

    def __init__(self, seed, lead=0, changes=(), phone=((0, H),), days=2.0, stamps="kept", missed=0.0, offline=(),
                 gaps=(), late=0.0, flat=False, minute=False, jitter=(1, 25), status=(0, 40), zone=H, every=300,
                 first=0, away=(), still=False, late_doses=0.0):
        r = random.Random(seed)
        self.r, self.stamps, self.minute, self.phone = r, stamps, minute, list(phone)
        self.pump = [(0, zone + lead)] + [(t, zone + o) for t, o in changes]
        n = int(days * 288)
        self.readings = [(DAY0 + 300 * i + r.randint(0, 1), 100 if flat else 45 + (i * 37) % 350)
                         for i in range(-288, n) if not any(a <= DAY0 + 300 * i < b for a, b in gaps)]
        self.slots = [DAY0 + 300 * i for i in range(-288, n)]
        self.boluses, t, k = [], DAY0 - 20 * H, 0
        while t < DAY0 + 300 * n:
            self.boluses.append((t, round(1 + 0.1 * k, 1)))
            if k % 7 == 3:  # the same dose again, 3 minutes later: two doses
                self.boluses.append((t + 180, round(1 + 0.1 * k, 1)))
            k += 1
            t += r.randint(40 * 60, 160 * 60)
        # when CareLink first lists each dose: some only one or more answers later
        q = random.Random(seed + 7)
        self.listed = {b: b[0] + (q.choice((1, 1, 2, 3, 6, 12, 24)) * 300 if q.random() < late_doses else 0) for b in self.boluses}
        # the pump out of the phone's reach: the phone uploads on, with what the pump told it last; that status's server
        # time stands still with it, or is the upload's
        self.away, self.still = away, still
        self.polls = []
        for i in range(0, n):
            now = DAY0 + 300 * i + 80 + r.randint(0, 15)
            if every > 300 and i % (every // 300) or r.random() < missed:
                continue
            slow = r.randint(60, 600) if r.random() < late else 0
            self.polls.append((now, r.randint(*jitter), r.randint(*status) + slow, any(a <= now < b for a, b in offline)))
        self.offline = offline
        self.polls = [p for p in self.polls if p[0] >= DAY0 + first]  # Sukrara signed in then

    def upload(self, poll):
        """The upload a poll is answered with: the last one before the phone went offline, and the last time the pump was
        in its reach."""
        up = min([a for a, b in self.offline if a <= poll[0] < b]) if poll[3] else poll[0]
        return up, min([up] + [a for a, b in self.away if a <= up < b])

    def holds(self, poll):
        """The readings and the boluses in a poll's answer."""
        up, told = self.upload(poll)
        return ([x for x in self.readings if up - 86400 < x[0] <= told - 60],
                [x for x in self.boluses if up - 86400 < x[0] and self.listed[x] <= told - 20])

    def status(self, poll):
        """days.json's poll: [upload, server delay, age of the pump's status then, offline, the last time the pump was in
        reach, the server time of its status]."""
        up, told = self.upload(poll)
        _, delay, age, off = poll
        return [up - DAY0, delay, age if told == up else 10, off, told - DAY0,
                (told + 5 if self.still and told < up else up + delay) - DAY0]

    def answer(self, g, poll):
        """display/message at a poll, and the newest reading's real time in it."""
        off = poll[3]
        up, told = self.upload(poll)
        _, delay, status, _, _, heard = self.status(poll)
        clock = at(self.pump, told)

        def st(t):
            x = t + (clock if self.stamps == "rewritten" else at(self.pump, t))
            return g.stamp(x // 60 * 60 if self.minute else x)
        have, doses = self.holds(poll)
        filled = {x[0] // 300 for x in have}
        sgs = [(t, {"sg": v, "timestamp": st(t)}) for t, v in have]
        sgs += [(t, {"sg": 0, "timestamp": st(t)}) for t in self.slots if up - 86400 < t <= told - 60 and t // 300 not in filled]
        sgs.sort(key=lambda x: x[1]["timestamp"] if self.stamps == "sorted" else x[0])
        marks = [{"type": "INSULIN", "timestamp": st(t), "data": {"dataValues": {
            "activationType": "MANUAL", "programmedFastAmount": str(u), "deliveredFastAmount": str(u), "completed": True}}}
            for t, u in doses]
        if self.stamps == "sorted":
            marks.sort(key=lambda m: m["timestamp"])
        marks += [{"type": "AUTO_BASAL_DELIVERY", "timestamp": st(t + 20), "data": {"dataValues": {"bolusAmount": "0.1"}}}
                  for t, _ in have[::3]]
        fresh = bool(have) and up - have[-1][0] < 1200 and not off
        server = up + delay
        return {"patientData": {
            "lastConduitUpdateServerDateTime": server * 1000, "lastConduitDateTime": g.stamp(up + at(self.phone, up)),
            "medicalDeviceTime": (told - status + clock) * 1000,
            "lastMedicalDeviceDataUpdateServerTime": (DAY0 + heard) * 1000,
            "sgs": [s for _, s in sgs],
            "lastSG": {"sg": have[-1][1], "timestamp": st(have[-1][0])} if fresh else {"sg": 0},
            "lastSGTrend": "NONE", "markers": marks}}, (have[-1] if fresh else None), up


def agree(a, b):
    return abs(a - b) <= 1


def store(held, batch, rule):
    """A phone that reads CareLink alone: what it holds after a batch (dedup.json's rule for one source)."""
    for t, v, *_ in batch:
        if t in held or rule == "all":
            held[t] = v
            continue
        near = [x for x in held if abs(x - t) <= 150]
        if not near or (rule == "values" and not any(agree(held[x], v) for x in near)):
            held[t] = v


def run(w, g, rule, switch=None, offsets=None):
    """-> {lost, twice, late (polls whose newest isn't the pump's), off (s, the furthest a reading is placed off), and
    the same of the boluses}; `switch` = (after n polls, other rules, its rule): an update on the way."""
    clocks, held, kept, sensor = None, {}, {}, None
    seen, doses, stale = set(), set(), 0
    for i, poll in enumerate(w.polls):
        if switch and i == switch[0]:
            g, rule = switch[1], switch[2]
            seen, doses, stale = set(), set(), 0  # what CareLink still lists then, and what comes after
        body, newest, up = w.answer(g, poll)
        d = g.parse(body, sensor, clocks)
        clocks, sensor = d["clocks"], d["sensor"] or sensor
        if offsets is not None:
            offsets.append(d["offset_s"])
        store(held, d["readings"], rule)
        kept, _, _ = g.reconcile(kept, d, 0)
        there = w.holds(poll)
        seen.update(there[0])
        doses.update(there[1])
        if newest:
            t = max(held) if held else 0
            stale += not (held and held[t] == newest[1] and abs(t - newest[0]) < 1200)

    def match(real, got, reach, listed):
        """Each real one with its nearest of that value -> (those listed that are lost, left over, the furthest off,
        how many more than 5 minutes off)."""
        free, off, far = sorted(got), 0, 0
        pairs = sorted((abs(t - x), i, j) for i, (t, v) in enumerate(sorted(real)) for j, (x, y) in enumerate(free)
                       if v == y and abs(t - x) <= reach)
        used_i, used_j = set(), set()
        for d, i, j in pairs:
            if i not in used_i and j not in used_j:
                used_i.add(i)
                used_j.add(j)
                off = max(off, d)
                far += d > 300
        lost = [x for i, x in enumerate(sorted(real)) if i not in used_i and x in listed]
        return lost, [x for j, x in enumerate(free) if j not in used_j], off, far
    return {"readings": match(w.readings, held.items(), 2 * H, seen), "newest": stale, "polls": len(w.polls),
            "boluses": match(w.boluses, [(k["t"], k["units"]) for k in kept.values()], 12 * H, doses), "held": held, "kept": kept}


def worlds(full):
    leads = range(-900, 901, 10 if full else 60)
    for lead in leads:
        for seed in range(4 if full else 1):
            yield f"lead {lead}", dict(seed=seed, lead=lead)
    for lead in range(-900, 901, 30 if full else 180):
        yield f"lead {lead}, missed polls", dict(seed=1, lead=lead, missed=0.4)
        yield f"lead {lead}, late statuses", dict(seed=2, lead=lead, late=0.1)
        yield f"lead {lead}, offline 2 h, then everything at once", dict(
            seed=3, lead=lead, offline=((DAY0 + 10 * H, DAY0 + 12 * H),))
        yield f"lead {lead}, no sensor 2.5 h", dict(seed=4, lead=lead, gaps=((DAY0 + 10 * H, DAY0 + 12.5 * H),))
        yield f"lead {lead}, stamps without seconds", dict(seed=5, lead=lead, minute=True)
        yield f"lead {lead}, read once an hour", dict(seed=6, lead=lead, every=3600)
    noon = DAY0 + 12 * H + 137
    steps = [-3600, -3601, -900, -600, -420, -300, -240, -180, -120, -60, 60, 120, 180, 240, 300, 420, 600, 900, 3600, 3601]
    for stamps in ("kept", "rewritten", "sorted"):
        for x in steps if full else steps[::3]:
            for lead in (0, 220, -400) if full else (0,):
                for missed in (0.0, 0.4):
                    yield f"clock {x:+} at noon from {lead}, {stamps}, missed {missed}", dict(
                        seed=7, lead=lead, changes=((noon, lead + x),), stamps=stamps, missed=missed)
        yield f"set right at noon, 7 min ahead, offline over it, {stamps}", dict(
            seed=8, lead=420, changes=((noon, 0),), stamps=stamps, offline=((noon - H, noon + H),))
        yield f"summer time: the phone at 01:00, the pump by hand at 09:10, {stamps}", dict(
            seed=9, lead=30, changes=((DAY0 + 33 * H + 600, H - 20),), phone=((0, H), (DAY0 + 25 * H, 2 * H)), stamps=stamps)
        yield f"winter time: the phone at 01:00, the pump by hand at 09:10, {stamps}", dict(
            seed=9, lead=30, changes=((DAY0 + 33 * H + 600, -H - 20),), phone=((0, H), (DAY0 + 25 * H, 0)), stamps=stamps)
        for x in (-9 * H, -6 * H, -3 * H, -H, -420, 420, 900, H, 3 * H, 6 * H, 9 * H) if full else (-6 * H, H):
            yield f"clock {x:+} while there is no sensor, {stamps}", dict(
                seed=11, changes=((noon, x),), phone=((0, H), (noon - H, H + (x if abs(x) >= H else 0))), stamps=stamps,
                gaps=((noon - 4000, noon + 7000),))
        for x in steps if full else steps[::5]:
            yield f"clock {x:+} at noon, signed in 3 h later, {stamps}", dict(
                seed=10, changes=((noon, x),), stamps=stamps, first=15 * H)
    for seed in range(400 if full else 24):
        yield f"mixed {seed}", mixed(seed)


def mixed(seed):
    """A pump and a phone with everything at once, drawn by `seed`."""
    r = random.Random(1000 + seed)
    lead = r.randint(-900, 900)
    changes, t = [], DAY0
    for _ in range(r.choice((0, 0, 1, 1, 2))):
        t += r.randint(6 * H, 20 * H)
        lead2 = r.choice((0, r.randint(-60, 60), lead + r.choice((-3600, 3600)), r.randint(-900, 900)))
        changes.append((t, lead2))
        lead = lead2
    gaps = tuple((a, a + r.randint(600, 4 * H)) for a in sorted(r.randint(DAY0, DAY0 + 48 * H) for _ in range(r.choice((0, 1, 3)))))
    offline = tuple((a, a + r.randint(600, 5 * H)) for a in (r.randint(DAY0, DAY0 + 40 * H) for _ in range(r.choice((0, 0, 1)))))
    zone = r.choice((H, -5 * H, 19800, 0))
    phone = zone if r.random() < 0.7 else H  # else she travels, the pump still on the time of home
    return dict(seed=seed, phone=((0, phone),), lead=r.randint(-900, 900), changes=tuple(changes), stamps=r.choice(("kept", "kept", "rewritten", "sorted")),
                missed=r.choice((0, 0.1, 0.5)), late=r.choice((0, 0, 0.05)), gaps=gaps, offline=offline,
                minute=r.random() < 0.2, flat=r.random() < 0.15, zone=zone,
                every=r.choice((300, 300, 300, 900)))


def wide(seed, steady):
    """A day with the pump out of the phone's reach for 20 minutes to 8 hours, doses listed late, no sensor for a while;
    `steady`: the pump's clock never changes."""
    r = random.Random(5000 + seed)

    def spans(n, short, long):
        return tuple((a, a + r.randint(short, long)) for a in (r.randint(DAY0 + H, DAY0 + 20 * H) for _ in range(n)))
    lead = r.choice((0, 0, r.randint(-900, 900)))
    changes, t, o = [], DAY0, lead
    for _ in range(0 if steady else r.choice((1, 1, 2))):
        t += r.randint(3 * H, 12 * H)
        o = r.choice((0, o + r.choice((-H, H)), o + r.choice((-9, -6, -3, 3, 6, 9)) * H, r.randint(-900, 900)))
        changes.append((t, o))
    return dict(seed=seed, days=1.0, lead=lead, changes=tuple(changes), stamps="kept" if steady else r.choice(("kept", "rewritten", "sorted")),
                away=spans(r.choice((0, 1, 1, 2)), 1200, 8 * H), still=r.random() < 0.5, late_doses=r.choice((0, 0.1, 0.3)),
                gaps=spans(r.choice((0, 1, 1, 2)), 1200, 6 * H), late=r.choice((0, 0, 0.05)), missed=r.choice((0, 0, 0.3)),
                offline=spans(r.choice((0, 0, 0, 1)), 600, 5 * H), every=r.choice((300, 300, 300, 900)))


def sides():
    old = [sys.argv[i + 1] for i, a in enumerate(sys.argv) if a == "--old"]
    out = [("now", rules(HERE + "/generate.py"), "values", None)]
    for f in old:
        path, _, rule = f.partition(":")
        out.append((path.rsplit("/", 1)[-1], rules(path), rule or "all", None))
    if "--from" in sys.argv:  # an earlier version's first day, then today's rules on what it left
        path, _, rule = sys.argv[sys.argv.index("--from") + 1].partition(":")
        out = [("now", rules(path), rule or "all", out[0][1:3])]
    return out


def one(world):
    """A world's line per side: its name, and [lost, extra, newest wrong, boluses lost, extra, off, boluses off]."""
    global SIDES
    SIDES = globals().get("SIDES") or sides()
    out = []
    for who, g, rule, then in SIDES:
        w = World(**world[1])
        x = run(w, g, rule, then and (len(w.polls) // 2, *then))
        (lost, more, off, _), (blost, bmore, boff, _) = x["readings"], x["boluses"]
        out.append((who, world[0], [len(lost), len(more), x["newest"], len(blost), len(bmore), off, boff]))
    return out


def main():
    only = [sys.argv[i + 1] for i, a in enumerate(sys.argv) if a == "--only"]
    todo = [w for w in worlds("--full" in sys.argv) if not only or any(o in w[0] for o in only)]
    total = {}
    with multiprocessing.Pool(2) as pool:
        for lines in pool.imap(one, todo):
            for who, name, n in lines:
                t = total.setdefault(who, [0] * 7)
                t[:] = [a + b for a, b in zip(t[:5], n[:5])] + [max(a, b) for a, b in zip(t[5:], n[5:])]
                if who == "now" and any(n[:5]) or "-v" in sys.argv:
                    print(f"{who}: {name}: " + words(n), flush=True)
    for who, t in total.items():
        print(f"{who}, {len(todo)} worlds: " + words(t))


SHORT = dict(days=0.25)
CONTRACT = [  # what both apps must agree on, poll by poll
    ("the pump 3 min 40 s ahead, as MiniMed Mobile uploads", dict(SHORT, seed=1, lead=220)),
    ("the pump 3 min 5 s ahead, polls missed", dict(SHORT, seed=2, lead=185, missed=0.4)),
    ("the pump 100 s ahead, statuses late now and then", dict(SHORT, seed=3, lead=100, late=0.15)),
    ("the pump 7 min behind, offline an hour, then everything at once", dict(
        SHORT, seed=4, lead=-420, offline=((DAY0 + 3 * H, DAY0 + 4 * H),))),
    ("the pump 14 min ahead, no sensor for 2 h", dict(SHORT, seed=5, lead=840, gaps=((DAY0 + 3 * H, DAY0 + 5 * H),))),
    ("the pump 12 min behind, stamps without seconds", dict(SHORT, seed=6, lead=-720, minute=True)),
    ("a flat line, the pump 4 min ahead, then set right", dict(
        SHORT, seed=7, lead=240, flat=True, changes=((DAY0 + 4 * H, 0),))),
    ("set an hour back, polls missed over it", dict(SHORT, seed=8, changes=((DAY0 + 4 * H + 130, -H - 1),), missed=0.5)),
    ("set an hour forward, polls missed over it", dict(SHORT, seed=9, changes=((DAY0 + 4 * H + 130, H + 1),), missed=0.5)),
    ("4 min ahead, set right, CareLink writes every stamp again", dict(
        SHORT, seed=10, lead=240, changes=((DAY0 + 4 * H, 5),), stamps="rewritten")),
    ("set an hour back, CareLink lists the stamps in their order", dict(
        SHORT, seed=11, changes=((DAY0 + 4 * H + 130, -H),), stamps="sorted", missed=0.3)),
    ("summer time: the phone at 02:00, the pump by hand at 05:00", dict(
        SHORT, seed=12, lead=45, changes=((DAY0 + 5 * H, H - 20),), phone=((0, H), (DAY0 + 2 * H, 2 * H)))),
    ("signed in 2 h after the pump was set an hour back", dict(
        SHORT, seed=13, changes=((DAY0 + 2 * H, -H),), first=4 * H)),
    ("set an hour forward while there is no sensor, CareLink writes every stamp again", dict(
        SHORT, seed=14, changes=((DAY0 + 10000, H),), stamps="rewritten", gaps=((DAY0 + 2 * H, DAY0 + 4 * H),))),
    ("a flight west: the phone, then the pump by hand, 6 h back while there is no sensor, CareLink lists the stamps in "
     "their order", dict(SHORT, seed=15, changes=((DAY0 + 10000, -6 * H),), phone=((0, H), (DAY0 + 4000, -5 * H)),
                         stamps="sorted", gaps=((DAY0 + 2 * H, DAY0 + 4 * H),))),
    ("the pump away from the phone for 3 h 30, which uploads on: its last status again, at the server's time of now", dict(
        SHORT, seed=18, away=((DAY0 + 3000, DAY0 + 16000),))),
    ("no sensor, boluses listed one or more answers late", dict(
        SHORT, seed=16, gaps=((DAY0 + H, DAY0 + 6 * H),), late_doses=0.7)),
    ("everything at once", dict(mixed(4), **SHORT)),
]


def days(g):
    """days.json (generate.py writes it): the CONTRACT worlds, what each answer holds, what the rules `g` keep."""
    cases = []
    for name, kw in CONTRACT:
        w = World(**kw)
        offsets = []
        x = run(w, g, "values", offsets=offsets)
        cases.append({
            "name": name, "stamps": w.stamps, "minute": w.minute, "pump": [[max(t - DAY0, -10 * 86400), o] for t, o in w.pump],
            "phone": [[max(t - DAY0, -10 * 86400), o] for t, o in w.phone], "slots": [w.slots[0] - DAY0, len(w.slots)],
            "readings": [[t - DAY0, v] for t, v in w.readings],
            "boluses": [[t - DAY0, u, w.listed[(t, u)] - DAY0] for t, u in w.boluses],
            "polls": [w.status(p) for p in w.polls],
            "expect": {"offsets": offsets, "readings": sorted([t - DAY0, v] for t, v in x["held"].items()),
                       "boluses": sorted([k["t"] - DAY0, k["units"]] for k in x["kept"].values()),
                       "lost": [len(x["readings"][0]), len(x["boluses"][0])], "extra": [len(x["readings"][1]), len(x["boluses"][1])],
                       "stale": x["newest"]}})
        e = cases[-1]["expect"]
        assert e["lost"] == e["extra"] == [0, 0] and not e["stale"] and not x["boluses"][3], (name, e["lost"], e["extra"], e["stale"])
    return {"_about": ABOUT, "day0": DAY0, "cases": cases}


ABOUT = [
    "Hours of a made-up pump through display.json's rules (simulate.py runs days of many more).",
    "Times are seconds from 'day0' (real ones), 'pump' and 'phone' each clock's [from, seconds ahead of UTC]. An answer at",
    "a poll [upload, server delay, age of the pump's status, offline, told = the last time the pump was in the phone's reach,",
    "heard]: lastConduitUpdateServerDateTime = upload + delay, lastMedicalDeviceDataUpdateServerTime = heard,",
    "medicalDeviceTime = the pump's clock at (told - status), lastConduitDateTime = the phone's at the upload; 'sgs' = the",
    "readings with upload - 86400 < t <= told - 60, and an sg 0 for",
    "each 5-minute slot ('slots' = the first, how many) there without one; lastSG = the newest, {sg: 0} when offline or",
    "older than 1200 s; 'markers' = the boluses [t, units, listed from] listed up to told - 20 (MANUAL, delivered as programmed), then an",
    "AUTO_BASAL_DELIVERY of 0.1 at t + 20 of every third reading. A stamp is the pump's clock when it was written ('kept'),",
    "the pump's clock now ('rewritten'), or 'kept' with each list in the stamps' order ('sorted'); 'minute': its seconds",
    "dropped. 'expect': each answer's offset_s, then what a phone that reads CareLink alone holds at the end (dedup.json's",
    "rule, reconcile): every reading and bolus once. Each app also runs the first case's pump from 15 min behind to 15 min",
    "ahead.",
]


def words(n):
    return (f"readings lost {n[0]}, extra {n[1]}, newest wrong {n[2]}, boluses lost {n[3]}, extra {n[4]}; "
            f"off at most {n[5]} s, boluses {n[6]} s")


if __name__ == "__main__":
    main()
