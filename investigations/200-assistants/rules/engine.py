# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
"""What a person said -> log entries, or 'ask'. One engine; every word and phrase is in <lang>.json + common.json.

read("me he puesto 9 y 16 de lenta", "es") -> [["rapid", 9], ["long", 16]]
The rule behind everything: an entry only when EVERY word is explained. A word nobody listed, a number with no
role, two readings that fit equally well: 'ask', with the reason in understand()["why"].
"""
import itertools, json, os, re, unicodedata

HERE = os.path.dirname(os.path.abspath(__file__))
EAT = ("ate", "had")
TOOK = ("took", "take")
KINDS = {"rapid": "rapid", "long": "long", "carbs": "carbs", "grams": "carbs", "ration": "carbs",
         "insulin": "rapid", "correction": "rapid"}      # word class -> kind of entry
WEAK = {"insulin", "correction"}                         # they give way to a named kind beside them
LINKS = {"of", "the", "for", "filler", "roughly"}        # may stand between a number and its kind
ASIDE = {"filler", "aux", "when", "ago", "clock", "log", "the"} # says nothing about the amount after it
NUM = r"\d+(?:\.\d+)?"


class Ask(Exception):
    pass


class Language:
    def __init__(self, name):
        load = lambda f: json.load(open(os.path.join(HERE, f + ".json"), encoding="utf-8"))
        own, common = load(name), load("common")
        self.limits, self.num = common["limits"], own["numbers"]
        self.words = {w: c for part in (common, own) for c, ws in part["words"].items() for w in ws.split()}
        n = self.num
        self.small = {w: i for i, w in enumerate(n["small"].split())}
        self.small.update({**{w: 1 for w in n["one"]}, **n["more"]})
        self.rewrite = [(re.compile(r"(?<!\S)(?:%s)(?!\S)" % a), b.replace("$1", r"\1")) for a, b in own["rewrite"]]
        named = "|".join(w for w, c in self.words.items() if c in KINDS or c == "unit")
        of, the = ("|".join(w for w, c in self.words.items() if c == k) for k in ("of", "the"))
        macros = {"{n}": r"(#[\d.]+(?!\S)|@)", "{g}": r"#[\d.]+(?!\S)", "{h}": r"(?:#[\d.]+(?!\S)|@|\d+[:.]\d\d)", "{trend}": own["trend"],
                  "{free}": r"(?! (?:(?:%s) )?(?:(?:%s) )?(?:%s)(?!\S)(?! #))" % (of, the, named)}  # not an amount
        self.patterns = []
        one = re.compile(r"(?<!\w)(?:%s)(?!\w)" % "|".join(n["one"]))
        for cls, p, *rest in own["patterns"] + common["patterns"]:
            p = one.sub("@", p)
            for k, v in macros.items():
                p = p.replace(k, v)
            self.patterns.append((cls, re.compile(r"(?<!\S)(?:%s)(?!\S)" % p), rest))


LANGS = {}


def normal(text, L):
    """Lower case, no accents, one space between words, ',' the only mark. '?' asks."""
    s = unicodedata.normalize("NFD", text.lower().replace("’", "'").replace("·", "").replace("½", " 1/2"))
    s = "".join(c for c in s if not unicodedata.combining(c))
    if "?" in s:
        raise Ask("a question")
    s = re.sub(r"(\d)[.,](\d{3})(?!\d)", r"\1\2", s)                  # 1.000 is a thousand
    s = re.sub(r"(\d)[,'](\d)", r"\1.\2", s)
    s = re.sub(r"(\d+) +1/2(?!\d)", r"\1.5", s)
    s = s.replace("mg/dl", "mgdl").replace("mmol/l", "mmol")
    s = re.sub(r"([.,;:!¡]+)(?!\d)|(?<!\d)[.,;:!¡]+", " , ", s)
    s = re.sub(r"(\d)([a-z])", r"\1 \2", s).replace("-me", " me").replace("-ho", " ho").replace("-", " - ")
    s = " ".join(s.split())
    for a, b in L.rewrite:
        s = a.sub(b, s)
    s = re.sub(r"(?<!\S)([dl])'(?=[a-z])", lambda m: "de " if m[1] == "d" else "la ", s).replace("'", "")
    return re.sub(r"\s+", " ", s.replace(" - ", " ")).strip(" ,")


def numbers(s, L):
    """Number words and digits -> '#4.5'; a lone 'un / una / a' -> '@' (one, or just an article)."""
    n, t, out, i = L.num, s.split(), [], 0
    at = lambda k: t[k] if k < len(t) else ""
    hundreds = {k.replace("-", " "): v for k, v in n["hundreds"].items()}
    while i < len(t):
        w, v, j = t[i], None, i
        if re.fullmatch(NUM, w):
            two = re.fullmatch(r"\d+\.(\d\d)", w)
            v, j = (None if two and two[1] in ("00", "10", "15", "20", "30", "40", "45", "50") else float(w)), i + 1
        elif re.fullmatch(r"\d+:30", w) and n["clockIsHalf"]:
            v, j = float(w[:-3]) + 0.5, i + 1                         # "cuatro y media" is heard as 4:30
        else:
            pair = w + " " + at(i + 1)
            if pair in hundreds or w in hundreds:
                v, j = (hundreds[pair], i + 2) if pair in hundreds else (hundreds[w], i + 1)
                if at(j) in n["and"] and at(j + 1) in {**L.small, **n["tens"]} and L.small.get(at(j + 1), 0) != 1 and n.get("hundredAnd"):
                    j += 1
            elif at(i + 1) in hundreds and L.small.get(w, 0) in range(1, 5) and hundreds[at(i + 1)] == 100:
                v, j = 100.0 * L.small[w], i + 2
                if at(j) in n["and"] and at(j + 1) in {**L.small, **n["tens"]} and n.get("hundredAnd"):
                    j += 1
            low = None
            if at(j) in n["tens"]:
                low, j = n["tens"][at(j)], j + 1
                k = j if "" in n["tensJoin"] else j + 1 if at(j) in n["tensJoin"] else None
                if k is not None and 0 < L.small.get(at(k), 0) < 10:
                    low, j = low + L.small[at(k)], k + 1
            elif at(j) in L.small and (v is None or L.small[at(j)] > 1) and at(j) not in L.words:
                low, j = L.small[at(j)], j + 1
                if low == 20 and at(j) in n.get("twentyJoin", []) and 0 < L.small.get(at(j + 1), 0) < 10:
                    low, j = low + L.small[at(j + 1)], j + 2
            v = None if v is None and low is None else float((v or 0) + (low or 0))
        if v is None:
            out.append(w); i += 1; continue
        k = j + 1
        if at(j) in n["and"] and at(k) in n["one"] and at(k + 1) in n["half"]:
            k += 1
        after = L.words.get(at(k + 1))
        if at(j) in n["and"] and at(k) in n["half"] and v == int(v):
            v, j = v + 0.5, k + 1
        elif at(j) in n["point"] and v == int(v) and (at(j + 1).isdigit() or 0 <= L.small.get(at(j + 1), -1) < 10):
            v, j = float("%d.%s" % (v, L.small.get(at(j + 1), at(j + 1)))), j + 2
        elif at(j) in n["pointFive"] and at(j + 1) in ("5", n["small"].split()[5]) and (after or j + 2 == len(t)):
            v, j = v + 0.5, j + 2
        out.append("@" if v == 1 and w in n["one"] and j == i + 1 else "#%g" % v)
        i = j
    return " ".join(out)


def tokens(s, L):
    """Phrases, then words -> [class, value]. The phrase that starts first wins, then the longest."""
    found = []

    def keep(cls, m, rest):
        val = None
        if cls == "ago":
            each, add = rest[0], rest[1] if len(rest) > 1 else 0
            ns = [1.0 if g == "@" else float(g[1:]) for g in m.groups() if g] or [1.0]
            val = round(sum(a * b for a, b in zip(ns, each)) + add)
        found.append([cls, val])
        return "<%d>" % (len(found) - 1)

    pos = 0
    while True:
        hits = [(m.start(), -m.end(), k, m) for k, (_, p, _) in enumerate(L.patterns) for m in [p.search(s, pos)] if m]
        if not hits:
            break
        _, _, k, m = min(hits, key=lambda h: h[:3])
        mark = keep(L.patterns[k][0], m, L.patterns[k][2])
        s, pos = s[:m.start()] + mark + s[m.end():], m.start() + len(mark)
    out = []
    for w in s.replace("<", " <").replace(">", "> ").split():
        if w[0] == "<":
            out.append(found[int(w[1:-1])])
        elif w[0] == "#":
            out.append(["n", float(w[1:])])
        elif w == "@" or w in L.num["half"]:
            out.append(["one" if w == "@" else "half", None])
        else:
            out.append(["and" if w == "," else L.words.get(w, "?"), w])
    return [t for t in out if t[0] != "skip"]


def tidy(t):
    """Articles that count, halves after the noun, units joined to their number, two names for one kind."""
    i = 0
    cls = lambda k: t[k][0] if 0 <= k < len(t) else ""
    word = lambda k: t[k][1] if 0 <= k < len(t) else None
    while i < len(t):
        c, nxt = cls(i), cls(i + 1)
        if c in ("one", "half"):
            k = i + 1
            while c == "half" and cls(k) in ("one", "of"):            # half a unit
                k += 1
            v = 1.0 if c == "one" else 0.5
            if cls(k) in ("unit", "ration") or nxt == "of" and cls(i + 2) in ("rapid", "long", "insulin"):
                t[i:k] = [["n", v]]
            elif c == "one" and cls(k) == "half" and cls(k + 1) == "unit":
                del t[i]; continue
        if cls(i) == "n" and nxt in ("unit", "ration", "grams") or cls(i) in ("unit", "ration") and cls(i - 1) != "n":
            noun = i + 1 if cls(i) == "n" else i                      # dos raciones y media; racion y media
            k = noun + 2 + (cls(noun + 2) == "one")
            if cls(noun + 1) == "and" and word(noun + 1) != "," and cls(k) == "half" and cls(k + 1) not in ("unit", "?", "food"):
                del t[noun + 1:k + 1]
                if noun == i:
                    t.insert(i, ["n", 1.0])
                t[i][1] += 0.5
        i += 1
    i = 0
    while i + 1 < len(t):
        k = i + 1 + (cls(i + 1) == "of")
        a, b = cls(i), cls(k)
        if a == "n" and cls(i + 1) == "unit":
            t[i] = ["n", t[i][1], "unit"]; del t[i + 1]
        elif a in KINDS and b in KINDS and (a in WEAK or b in WEAK or KINDS[a] == KINDS[b]):
            keep = a if b in WEAK or a == "ration" or a == b else b
            t[i] = [keep, None]; del t[i + 1:k + 1]
        else:
            i += 1


def food(t):
    """Unknown words are fine only as the name of a food: after eating, an article, 'for', 'grams of'. And then only
    when what follows shows the name is over: "for dinner I skipped my 5 units" must not pass as a dish."""
    cls = lambda k: t[k][0] if k < len(t) else ""
    place, run, eating = "", 0, False                                 # place: "" | "name" | "after" a food word
    for i, x in enumerate(t):
        c, prev = x[0], t[i - 1][0] if i else ""
        eating = True if c in EAT + ("going",) else False if c in TOOK + ("log",) else eating
        near = eating or prev in ("for", "with") or not any(y[0] in TOOK for y in t[:i])
        if c == "n" and len(x) == 2 and x[1] == int(x[1]) and (
                cls(i + 1) in ("food", "meal") or cls(i + 1) == "?" and (eating or prev in ("for", "with"))):
            x[:] = ["count", x[1]]; place, run = "name", 0
        elif c in EAT + ("going", "for", "with") or c in ("one", "half", "more", "roughly") and near \
                or c == "of" and (place or prev in ("carbs", "grams", "ration")):
            place, run = "name", 0
        elif c in ("food", "meal"):
            place = "after"
        elif c == "?" and place and run < 3:
            j = next((k for k in range(i, len(t)) if cls(k) != "?"), len(t))
            m = next((k for k in range(j, len(t)) if cls(k) not in ("the", "roughly", "filler", "aux")), len(t))
            carbs = cls(m) == "n" and (cls(m + 1) in ("grams", "carbs", "ration") or cls(m + 1) == "of" and cls(m + 2) == "carbs")
            over = cls(j) in ("", "and", "of", "with", "for", "ago", "clock", "when", "is", "was", "food", "meal") or carbs
            if over or place == "name" and j == i + 1 and cls(m) not in ("take", "n"):
                x[:] = ["food", None]; run += 1; place = "after" if j == i + 1 else place
        elif not (place and c == "the" or c == "filler" and prev in EAT + ("going",)):
            place = ""


def amounts(t, L, fix):
    """Every number gets the kind beside it. All ways are tried; the closest wins; a tie that differs asks."""
    where = [i for i, x in enumerate(t) if x[0] == "n"]
    names = [i for i, x in enumerate(t) if x[0] in KINDS]
    if not where:
        raise Ask("no amount")
    if len(where) > 4:
        raise Ask("too many numbers")
    ways = []
    for i in where:
        w, unit = [], len(t[i]) > 2
        j = i + 1
        while j < len(t) and t[j][0] in LINKS:
            j += 1
        if j < len(t) and t[j][0] in KINDS:
            w.append((0 if t[i + 1][0] in ("of", "for") else 1, j))
        elif i + 1 < len(t) and t[i + 1][0] == "of":
            raise Ask("of what?")
        j, comma, verb = i - 1, False, False
        while j >= 0:
            c = t[j][0]
            comma, verb = comma or t[j][1] == "," and c == "and", verb or c in TOOK
            if not (c in LINKS or c in ("one", "aux", "is", "was", "to", "took", "take", "ago", "clock", "when") or t[j][1] == ","):
                break
            j -= 1
        if j >= 0 and t[j][0] in KINDS and not (comma and verb):
            w.append((3 if verb else 2 if comma else 1, j))
        k = i - 1
        while k >= 0 and (t[k][0] in ASIDE - {"the"} or t[k][0] in ("roughly", "to", "is", "was") and fix or t[k][1] == ","):
            k -= 1
        verb = next((x[0] for x in reversed(t[:i]) if x[0] in TOOK + EAT + ("going", "carbs", "grams", "ration")), "")
        if unit and verb not in EAT + ("going",) or fix or not unit and k >= 0 and t[k][0] in TOOK \
                and (i + 1 == len(t) or t[i + 1][0] not in ("food", "meal")):
            w.append((4, None))
        if not w:
            raise Ask("a number without a kind")
        ways.append(w)
    best = {}
    for way in itertools.product(*ways):
        used = [j for _, j in way]
        spare = [j for j in names if j not in used and t[j][0] not in WEAK and not any(
            KINDS[t[j][0]] == KINDS.get(t[u][0] if u is not None else "") and abs(j - i) <= 2 for i, u in zip(where, used))]
        if not spare and len(set(used) - {None}) == len([u for u in used if u is not None]):
            best.setdefault(sum(c for c, _ in way), set()).add(tuple(t[j][0] if j is not None else None for j in used))
    if not best:
        raise Ask("a kind without an amount, or two for one")
    first = best[min(best)]
    if len({tuple(KINDS.get(k, "rapid") for k in f) for f in first}) > 1:
        raise Ask("two readings")
    out = []
    for i, name in zip(where, sorted(first, key=str)[0]):
        kind, v = KINDS.get(name, "rapid"), t[i][1] * (10 if name == "ration" else 1)
        weighed = name == "grams" and [x[0] for x in t[i + 1:i + 5] if x[0] != "the"][1:3] == ["of", "food"]
        limit = "gramsOfFood" if weighed else "grams" if name == "grams" else "bare" if name is None and len(t[i]) == 2 else kind
        if len(t[i]) > 2 and kind == "carbs":
            raise Ask("units of carbs?")
        if not 0 < v <= L.limits[limit]:
            raise Ask("an unlikely amount")
        if t[i][0] == "n" and i and t[i - 1][0] == "roughly" and kind != "carbs":
            raise Ask("roughly")
        if kind != "carbs" and (v * 20) % 1 > 1e-6:
            raise Ask("an unlikely amount")
        out.append({"at": i, "kind": kind, "v": v, "named": name if name not in WEAK else None})
    if len({e["kind"] for e in out}) < len(out):
        raise Ask("two amounts of one kind")
    return out


def times(t, entries, L):
    """'20 minutes ago' belongs to what follows it at the start, to what precedes it at the end; else 'and' decides."""
    verb = lambda a, b: any(x[0] in TOOK + EAT for x in t[a:b])
    for p, (c, v) in ((i, x[:2]) for i, x in enumerate(t) if x[0] == "ago"):
        if v > L.limits["minutes"]:
            raise Ask("long ago")
        later = next((i for i in range(p + 1, len(t)) if t[i][0] == "ago"), len(t))
        before, after = [e for e in entries if e["at"] < p], [e for e in entries if p < e["at"] < later]
        if not before:
            mine = after
        elif not after:
            mine = [before[-1]]
            for e in reversed(before[:-1]):
                if "ago" in e:
                    break
                if verb(e["at"], before[-1]["at"]):
                    raise Ask("whose time?")
                mine.append(e)
        elif t[p + 1][0] == "and" and verb(p, after[0]["at"]):
            mine = [before[-1]]
        elif t[p - 1][0] == "and" or t[p - 1][0] == "filler" and t[p - 2][0] == "and" or verb(before[-1]["at"], p):
            mine = after
        else:
            raise Ask("whose time?")
        for e in mine:
            if "ago" in e:
                raise Ask("two times for one")
            e["ago"] = v


def understand(text, lang):
    """{"entries": [...] or None, "why": reason, "seen": the tokens} - the app fills its form from "seen"."""
    L = LANGS.get(lang) or LANGS.setdefault(lang, Language(lang))
    t = []
    try:
        t = tokens(numbers(normal(text, L), L), L)
        tidy(t)
        food(t)
        has = lambda *cs: any(x[0] in cs for x in t)
        first = lambda *cs: next((i for i, x in enumerate(t) if x[0] in cs), len(t))
        if has("stop"):
            raise Ask("a plan, a question or a doubt")
        if has("?"):
            raise Ask("unknown word: " + ", ".join(x[1] for x in t if x[0] == "?"))
        # corrections: "no, eran 9", "eran 20 no 12", "no 16 sino 18" is left to ask
        fix, sorry, tail = has("fix"), has("sorry"), False
        cores = [i for i, x in enumerate(t) if x[0] == "n"]
        if len(cores) > 1 and (fix or sorry or has("was")) and t[cores[-1] - 1][0] == "no" and not any(x[0] in KINDS for x in t[cores[-1]:]) \
                and all(x[0] in ("filler", "and") for x in t[cores[-1] + 1:]):
            del t[cores[-1] - 1:]; fix = tail = True
        n = first("n")
        subject = next((x[0] for x in reversed(t[:first("was")]) if x[0] in ("food", "meal", "count")), None)
        if has("was"):
            if subject in ("food", "count") or subject == "meal" and t[first("was") - 1][0] in KINDS:
                raise Ask("a correction, or what the food had?")
            if subject is None and not fix and has(*TOOK, *EAT):
                raise Ask("a correction, or what it was before?")
            fix = fix or subject is None
        if has("no"):
            if first("no") > n or has(*TOOK, *EAT, "log") or not (fix or first("no") == 0 or sorry):
                raise Ask("a no")
            fix = True
        if sorry and not fix:
            if has(*TOOK, *EAT, "log"):
                raise Ask("new, or a correction?")
            fix = True
        if fix and (has("ago", "clock", "going", "when") or not tail and first("fix", "was", "no", "sorry") > n
                    or any(x[0] == "and" and x[1] != "," and i > n for i, x in enumerate(t)) and len(cores) == 1):
            raise Ask("a correction that isn't clear")
        if not fix and has("to"):
            raise Ask("to what?")
        if has("take") and has("clock", "when") or has("clock") and not has("took", *EAT):
            raise Ask("done, or planned?")
        if any(x[0] == "count" and [y[0] for y in t[i + 1:i + 6] if y[0] != "food"][:2] in (["of", "n"], ["for", "n"], ["with", "n"])
               for i, x in enumerate(t)):
            raise Ask("each, or all of them?")
        for i, x in enumerate(t):
            rest = [y[0] for y in t[i + 1:] if y[0] not in ("filler", "the", "aux")] + [""]
            if x[0] == "unit" or x[0] == "aux" and rest[0] not in TOOK + EAT or x[0] == "half" and rest[0] != "food" \
                    or x[0] == "n" and x[1] == 0.5 and i > 1 and t[i - 1][0] == "and" and t[i - 1][1] != "," \
                    and not (t[i - 2][0] in KINDS or len(t[i - 2]) > 2) \
                    or x[0] == "the" and i + 1 < len(t) and t[i + 1][0] in TOOK + EAT \
                    or x[0] == "one" and (i + 1 == len(t) or t[i + 1][0] in ("and", "of")) \
                    or x[0] == "of" and rest[0] not in KINDS and (not i or t[i - 1][0] not in ("food", "meal", "count", *KINDS)):
                raise Ask("not a whole sentence")
        entries = amounts(t, L, fix)
        for e in entries:                                             # what stands right before the number
            i, insulin = e["at"], e["kind"] != "carbs"
            prev = next((x[0] for x in reversed(t[:i]) if x[0] not in ("filler", "the", "of", "roughly", "ago", "clock")), "")
            if insulin and prev == "is" and not fix or insulin and prev == "ate":
                raise Ask("insulin?")
            if prev == "for" and not insulin and (has(*TOOK) and len(entries) == 1 or not has(*TOOK, *EAT, "log")):
                raise Ask("done, or a question?")
        for i, x in enumerate(t):                                     # "y me he puesto ..." and no amount was heard
            if x[0] in TOOK and not any(e["kind"] != "carbs" and (e["at"] < i or not any(
                    y[0] in TOOK + EAT for y in t[i + 1:e["at"]])) for e in entries) and not any(
                    e["at"] > i and not any(y[0] in TOOK + EAT for y in t[i + 1:e["at"]]) for e in entries):
                raise Ask("an insulin without its amount")
        if fix and len(entries) > 2:
            raise Ask("a correction that isn't clear")
        if any(x[0] == "going" and any(e["kind"] == "carbs" and e["at"] > i for e in entries) for i, x in enumerate(t)):
            raise Ask("not eaten yet")
        times(t, entries, L)
    except Ask as a:
        return {"entries": None, "why": str(a), "seen": t}
    out = []
    for e in entries:
        kind = e["kind"] if not fix else "fix-" + e["kind"] if e["named"] else "fix"
        if kind == "fix" and len(entries) > 1:
            return {"entries": None, "why": "a correction that isn't clear", "seen": t}
        v = round(e["v"], 2)
        out.append([kind, int(v) if v == int(v) else v] + ([-e["ago"]] if e.get("ago") else []))
    return {"entries": out, "why": None, "seen": t}


def read(text, lang):
    return understand(text, lang)["entries"] or "ask"
