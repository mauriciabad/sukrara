# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
import json,sys,itertools
from engine import read,understand
T='../sentences/'
C=[c for f in (T+'quick.json',T+'first.json',T+'mine-train.json') for c in json.load(open(f))['cases']]
f=lambda e: e if e=='ask' else [[x[0],float(x[1])]+x[2:] for x in e]
# 1. every number in words
W={}
from engine import Language
def say(n,l):
    s=dict((v,k) for k,v in reversed(list({w:i for i,w in enumerate(json.load(open(l+'.json'))['numbers']['small'].split())}.items())))
    s[1]={'es':'una','ca':'una','en':'one'}[l]
    if l=='ca': s[2]='dues'
    if l=='es': s[21]='veintiuna'
    if n in s: return s[n]
    t={v:k for k,v in json.load(open(l+'.json'))['numbers']['tens'].items()}
    if n in t: return t[n]
    a,b=n//10*10,n%10
    if l=='es': return t[a]+' y '+s[b]
    if l=='ca': return (('vint-i-' if a==20 else t[a]+'-')+s[b])
    return t[a]+' '+s[b]
bad=0;n=0
TP={'es':[('me he puesto {} de rápida','rapid',40),('{} unidades','rapid',40),('{} de lenta','long',99),('lenta {}','long',99),('he comido {} gramos de hidratos','carbs',99),('me he puesto {}','rapid',25),('me he puesto {} y {b} de lenta','x',20)],
'ca':[("m'he posat {} de ràpida",'rapid',40),('{} unitats','rapid',40),('{} de lenta','long',99),('lenta {}','long',99),("he menjat {} grams d'hidrats",'carbs',99),("m'he posat {}",'rapid',25)],
'en':[('I took {} of rapid','rapid',40),('{} units','rapid',40),('{} units of long acting','long',99),('basal {}','long',99),('I ate {} grams of carbs','carbs',99),('I took {}','rapid',25)]}
hl={'es':' y media','ca':' i mitja','en':' and a half'}
for l,ts in TP.items():
    for t,k,mx in ts:
        if k=='x': continue
        for v in range(1,100):
            for h in (0,.5):
                for w in (say(v,l)+(hl[l] if h else ''), ('%g'%(v+h)).replace('.',',' if l!='en' else '.')):
                    if h and k=='carbs': continue
                    r=f(read(t.format(w),l)); n+=1
                    if r=='ask' and v+h<=mx or r!='ask' and r!=[[k,v+h]]:
                        bad+=1; 
                        if bad<25: print('NUM',l,t.format(w),r)
print('numbers',n,'bad',bad)
# 2. one word lost / doubled neighbours
lost=chg=tot=0
for c in C:
    w=c['t'].split()
    for i in range(len(w)):
        s=' '.join(w[:i]+w[i+1:]); r=f(read(s,c['l'])); e=f(c['e']); tot+=1
        if e=='ask' and r!='ask': lost+=1; print('LOST->LOGGED',c['l'],'|',c['t'],'| minus',w[i],'|',r)
        elif e!='ask' and r!='ask' and r!=e:
            chg+=1
            if '-c' in sys.argv: print('CHANGED',c['l'],'|',c['t'],'| minus',w[i],'|',r)
print('one word lost',tot,'ask->logged',lost,'log->other',chg)
