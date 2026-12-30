# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
import json, sys
from engine import understand
eq = lambda a, b: a == b or "ask" not in (a, b) and [[x[0], float(x[1])] + x[2:] for x in a] == [[x[0], float(x[1])] + x[2:] for x in b]
quiet = "-q" in sys.argv
for f in [a for a in sys.argv[1:] if a[0] != "-"]:
    C = json.load(open(f))["cases"]; tot = {}
    for c in C:
        u = understand(c["t"], c["l"]); r = u["entries"] or "ask"; log = c["e"] != "ask"
        k = "right" if eq(r, c["e"]) else "asks" if r == "ask" else "WRONG" if log else "LOGGED"
        key = (c["l"], k if log or k == "LOGGED" else "ask ok"); tot[key] = tot.get(key, 0) + 1
        if k != "right" and (not quiet or k in ("WRONG", "LOGGED")):
            print(k, c["l"], c["t"], "->", u["why"] if r == "ask" else r, "| want", c["e"], [x[0] for x in u["seen"]] if "-v" in sys.argv else "")
    for l in ("es", "ca", "en", None):
        g = lambda k: sum(v for (a, b), v in tot.items() if b == k and l in (a, None))
        print(f.split("/")[-1], l or "all", "| to log", g("right") + g("asks") + g("WRONG"), "right", g("right"), "asks", g("asks"), "WRONG", g("WRONG"), "| not to log", g("ask ok") + g("LOGGED"), "LOGGED", g("LOGGED"))
