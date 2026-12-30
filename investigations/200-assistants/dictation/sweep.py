# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
import subprocess,json,os,sys,wave,array,random,math
sys.path.insert(0,os.path.join(os.path.dirname(os.path.abspath(__file__)),'../rules'))
from engine import read as parse
N='uno dos tres cuatro cinco seis siete ocho nueve diez once doce trece catorce quince dieciséis diecisiete dieciocho diecinueve veinte veintiuno veintidós veintitrés veinticuatro veinticinco veintiséis veintisiete veintiocho veintinueve treinta'.split()
F={'uno':'una'}
items=[]
for i,w in enumerate(N,1):
    fem={'uno':'una','veintiuno':'veintiuna'}.get(w,w)
    items.append((f"Me he puesto {fem} {'unidad' if i==1 else 'unidades'} de rápida",[['rapid',i]]))
    items.append((f"{w} de lenta",[['long',i]]))
    items.append((f"{w}",[['rapid',i]]))
for i in range(1,11):
    items.append((f"Me he puesto {N[i-1] if i>1 else 'una'} y media de rápida",[['rapid',i+.5]]))
    items.append((f"{N[i-1]} coma cinco de rápida",[['rapid',i+.5]]))
random.seed(1); os.makedirs('wav',exist_ok=True)
def noise(src,dst,snr):
    w=wave.open(src); a=array.array('h',w.readframes(w.getnframes())); w.close()
    rms=math.sqrt(sum(x*x for x in a)/len(a)); b=[0]*3; o=array.array('h')
    # pink-ish noise (three leaky integrators)
    n=[]; 
    for _ in a:
        r=random.gauss(0,1); b[0]=.997*b[0]+.03*r; b[1]=.963*b[1]+.08*r; b[2]=.57*b[2]+.3*r; n.append(sum(b)+.05*r)
    nr=math.sqrt(sum(x*x for x in n)/len(n)); g=rms/nr/10**(snr/20)
    for x,y in zip(a,n): o.append(max(-32768,min(32767,int(x+y*g))))
    w=wave.open(dst,'wb'); w.setnchannels(1); w.setsampwidth(2); w.setframerate(16000); w.writeframes(o.tobytes()); w.close()
res={}
for v in ["Mónica","Eddy (Spanish (Spain))","Sandy (Spanish (Spain))"]:
    files=[]; meta={}
    for k,(t,e) in enumerate(items):
        p=f"wav/{v[:3]}_{k}.wav"; subprocess.run(['say','-v',v,'-o',p,'--data-format=LEI16@16000',t],check=True)
        q=f"wav/{v[:3]}_{k}_n.wav"; noise(p,q,5)
        meta[os.path.basename(p)]=(t,e,'clean'); meta[os.path.basename(q)]=(t,e,'5 dB noise'); files+= [p,q]
    for i in range(0,len(files),40):
        out=subprocess.run(['./dict','es-ES']+files[i:i+40],capture_output=True,text=True).stdout
        for l in out.splitlines():
            f,s,_=l.split('\t'); t,e,c=meta[f]; kind='sentence' if 'puesto' in t else 'bare number' if ' ' not in t else 'short'
            r=parse(s.replace('coma ','coma '),'es') if s else 'nothing'
            ok= r not in('ask','nothing') and r and float(r[0][1])==float(e[0][1])
            wrong= r not in('ask','nothing') and r and not ok
            d=res.setdefault((c,kind),[0,0,0,[]]); d[0]+=1; d[1]+=ok; d[2]+=wrong
            if not ok: d[3].append((v[:3],t,s,r))
for k,d in sorted(res.items()): print(k,'n',d[0],'right',d[1],'WRONG NUMBER',d[2],'asks/none',d[0]-d[1]-d[2])
json.dump({str(k):v for k,v in res.items()},open('results.json','w'),ensure_ascii=False,indent=0)
for k,d in sorted(res.items()):
    for x in d[3][:14]: print(k,x)
