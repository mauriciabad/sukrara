# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
import re,sys,glob,os
O=sys.argv[1]; tot={}
for f in ("timelines","rest","some"):
    p=f"{O}/{f}.txt"
    if not os.path.exists(p): continue
    t=open(p,errors="replace").read(); L=t.split("\n")
    ok=len(re.findall(r"^. Test .* passed after",t,re.M)); bad=len(re.findall(r"^. Test (?!run).* failed after",t,re.M)); st=len(re.findall(r"^. Test (?!run|case).*started\.",t,re.M))
    print(f"{f}: started {st}, passed {ok}, failed {bad}; "+(next((x for x in L if "Test run with" in x and ("passed" in x or "failed" in x)),"NO END OF THE RUN"))[:160])
    for i,x in enumerate(L):
        if re.match(r"^.{0,3}Test .*recorded an issue|^.*[Ff]atal error|unexpected signal",x):
            print("  "+x[:300])
            for y in L[i+1:i+5]:
                if y.lstrip().startswith("↳"): print("      "+y.strip()[:220])
                else: break
