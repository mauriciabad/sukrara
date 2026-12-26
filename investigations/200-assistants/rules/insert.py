# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
import json,sys,random,collections
from engine import read,Language
T='../sentences/'
C=[c for f in (T+'quick.json',T+'first.json',T+'mine-train.json',T+'mine2-train.json') for c in json.load(open(f))['cases']]
f=lambda e: e if e=='ask' else [[x[0],float(x[1])]+x[2:] for x in e]
random.seed(int(sys.argv[1]) if len(sys.argv)>1 else 1)
by=collections.defaultdict(list)
for l in('es','ca','en'):
    L=Language(l)
    for w,c in L.words.items(): by[l,c].append(w)
n=0; seen=collections.Counter(); ex={}
for c in C:
    w=c['t'].split(); e=f(c['e'])
    for (l,k),ws in by.items():
        if l!=c['l']: continue
        for i in range(len(w)+1):
            x=random.choice(ws); r=f(read(' '.join(w[:i]+[x]+w[i:]),l)); n+=1
            if r!='ask' and r!=e:
                key=(l,k,'LOGGED' if e=='ask' else 'CHANGED'); seen[key]+=1; ex.setdefault(key,[]).append(' '.join(w[:i]+['['+x+']']+w[i:])+'  '+str(r))
print(n)
for k,v in sorted(seen.items(),key=lambda a:(a[0][2],-a[1])): print(k,v); [print('     ',z) for z in random.sample(ex[k],min(3 if k[2]=='CHANGED' else 6,len(ex[k])))]
