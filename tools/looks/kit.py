# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
"""Drawing kit: local top-view shapes -> tilted view, flat paths + linear gradients only."""
import math
K, S = 0.84, 0.55           # tilt: y squash, height lift
def f(v):
    s=f"{v:.1f}".rstrip('0').rstrip('.'); return '0' if s in('-0','') else s
class Out:                  # outline = start + cubic segments (closed or open)
    def __init__(s,start,segs,closed=True): s.a=start; s.s=segs; s.c=closed
    def map(s,fn): return Out(fn(s.a),[tuple(fn(p) for p in g) for g in s.s],s.c)
    def scale(s,k,ky=None,c=None):
        ky=ky or k; cx,cy=c or s.center(); return s.map(lambda p:((p[0]-cx)*k+cx,(p[1]-cy)*ky+cy))
    def move(s,dx,dy): return s.map(lambda p:(p[0]+dx,p[1]+dy))
    def rot(s,deg,c=(0,0)):
        a=math.radians(deg); ca,sa=math.cos(a),math.sin(a)
        return s.map(lambda p:((p[0]-c[0])*ca-(p[1]-c[1])*sa+c[0],(p[0]-c[0])*sa+(p[1]-c[1])*ca+c[1]))
    def pts(s,n=10):
        r=[]; p=s.a
        for c1,c2,q in s.s:
            for i in range(n):
                t=i/n; u=1-t
                r.append(tuple(u**3*p[k]+3*u*u*t*c1[k]+3*u*t*t*c2[k]+t**3*q[k] for k in(0,1)))
            p=q
        r.append(p); return r
    def bbox(s):
        P=s.pts(); x=[p[0] for p in P]; y=[p[1] for p in P]; return min(x),min(y),max(x),max(y)
    def center(s): b=s.bbox(); return (b[0]+b[2])/2,(b[1]+b[3])/2
    def area(s): P=s.pts(); return sum(P[i][0]*P[(i+1)%len(P)][1]-P[(i+1)%len(P)][0]*P[i][1] for i in range(len(P)))/2
    def rev(s):
        ps=[s.a]+[g[2] for g in s.s]; n=len(s.s)
        return Out(ps[-1],[(s.s[i][1],s.s[i][0],ps[i]) for i in range(n-1,-1,-1)],s.c)
    def d(s):
        r='M'+f(s.a[0])+' '+f(s.a[1]); p=s.a
        for c1,c2,q in s.s:
            # straight segment?
            def off(c): return abs((q[0]-p[0])*(c[1]-p[1])-(q[1]-p[1])*(c[0]-p[0]))/(math.hypot(q[0]-p[0],q[1]-p[1])+1e-6)
            if off(c1)<.03 and off(c2)<.03: r+=f'L{f(q[0])} {f(q[1])}'
            else: r+='C'+' '.join(f'{f(c[0])} {f(c[1])}' for c in(c1,c2,q))
            p=q
        return r+('Z' if s.c else '')
def ell(cx,cy,rx,ry=None):
    ry=ry or rx; k=.5523
    return Out((cx+rx,cy),[((cx+rx,cy+k*ry),(cx+k*rx,cy+ry),(cx,cy+ry)),((cx-k*rx,cy+ry),(cx-rx,cy+k*ry),(cx-rx,cy)),
      ((cx-rx,cy-k*ry),(cx-k*rx,cy-ry),(cx,cy-ry)),((cx+k*rx,cy-ry),(cx+rx,cy-k*ry),(cx+rx,cy))])
def smooth(P,closed=True,t=.5):
    n=len(P); segs=[]
    for i in range(n if closed else n-1):
        p0=P[(i-1)%n] if closed or i>0 else P[0]; p1=P[i]; p2=P[(i+1)%n]; p3=P[(i+2)%n] if closed or i+2<n else P[-1]
        k=t/1.5
        segs.append(((p1[0]+(p2[0]-p0[0])*k/2*1.0,p1[1]+(p2[1]-p0[1])*k/2),(p2[0]-(p3[0]-p1[0])*k/2,p2[1]-(p3[1]-p1[1])*k/2),p2))
    return Out(P[0],segs,closed)
def poly(P,r=8):
    n=len(P); R=r if isinstance(r,(list,tuple)) else [r]*n; seq=[]
    for i in range(n):
        a,b,c=P[i-1],P[i],P[(i+1)%n]
        la=math.hypot(a[0]-b[0],a[1]-b[1]); lc=math.hypot(c[0]-b[0],c[1]-b[1]); q=min(R[i],la/2.02,lc/2.02)
        A=(b[0]+(a[0]-b[0])*q/la,b[1]+(a[1]-b[1])*q/la); C=(b[0]+(c[0]-b[0])*q/lc,b[1]+(c[1]-b[1])*q/lc)
        m=.58; seq.append((A,(A[0]+(b[0]-A[0])*m,A[1]+(b[1]-A[1])*m),(C[0]+(b[0]-C[0])*m,C[1]+(b[1]-C[1])*m),C))
    segs=[]; st=seq[0][0]
    for i,(A,c1,c2,C) in enumerate(seq):
        segs.append((c1,c2,C)); N=seq[(i+1)%n][0]
        segs.append(((C[0]+(N[0]-C[0])/3,C[1]+(N[1]-C[1])/3),(C[0]+(N[0]-C[0])*2/3,C[1]+(N[1]-C[1])*2/3),N))
    return Out(st,segs)
def rrect(cx,cy,w,h,r): return poly([(cx-w/2,cy-h/2),(cx+w/2,cy-h/2),(cx+w/2,cy+h/2),(cx-w/2,cy+h/2)],r)
def line(*P): 
    segs=[]
    for a,b in zip(P,P[1:]): segs.append(((a[0]+(b[0]-a[0])/3,a[1]+(b[1]-a[1])/3),(a[0]+(b[0]-a[0])*2/3,a[1]+(b[1]-a[1])*2/3),b))
    return Out(P[0],segs,False)
def curve(a,*segs): return Out(a,[tuple(s) for s in segs],False)

class Pic:
    def __init__(s,id): s.id=id; s.defs=[]; s.body=[]; s.n=0
    def grad(s,p1,p2,stops):
        s.n+=1; g=f'g{s.n}'
        st=''.join(f'<stop offset="{f(o*100) if 0 else round(o,3)}" stop-color="{c[:7]}"'+(f' stop-opacity="{round(int(c[7:],16)/255,2)}"' if len(c)>7 else '')+'/>' for o,c in stops)
        s.defs.append(f'<linearGradient id="{g}" gradientUnits="userSpaceOnUse" x1="{f(p1[0])}" y1="{f(p1[1])}" x2="{f(p2[0])}" y2="{f(p2[1])}">{st}</linearGradient>'); return f'url(#{g})'
    def paint(s,c,o,ang=55):
        if isinstance(c,str): return c
        stops=c if isinstance(c[0],tuple) else [(i/(len(c)-1),x) for i,x in enumerate(c)]
        b=o.bbox(); cx,cy=(b[0]+b[2])/2,(b[1]+b[3])/2; a=math.radians(ang); L=abs((b[2]-b[0])/2*math.cos(a))+abs((b[3]-b[1])/2*math.sin(a))
        return s.grad((cx-L*math.cos(a),cy-L*math.sin(a)),(cx+L*math.cos(a),cy+L*math.sin(a)),stops)
    def _c(s,attr,p):
        if p.startswith('#') and len(p)==9: return f'{attr}="{p[:7]}" {attr}-opacity="{round(int(p[7:],16)/255,2)}"'
        return f'{attr}="{p}"'
    def fill(s,o,c,ang=55,eo=False):
        L=o if isinstance(o,list) else [o]
        s.body.append(f'<path d="{"".join(x.d() for x in L)}" {s._c("fill",s.paint(c,L[0],ang))}'+(' fill-rule="evenodd"' if eo else '')+'/>')
    def stroke(s,o,c,w,ang=55,cap='round'):
        L=o if isinstance(o,list) else [o]
        s.body.append(f'<path d="{"".join(x.d() for x in L)}" fill="none" {s._c("stroke",s.paint(c,L[0],ang))} stroke-width="{f(w)}" stroke-linecap="{cap}" stroke-linejoin="round"/>')
    def dots(s,P,c,w):
        s.body.append(f'<path d="{"".join(f"M{f(x)} {f(y)}h.1" for x,y in P)}" fill="none" {s._c("stroke",c)} stroke-width="{f(w)}" stroke-linecap="round"/>')
    def svg(s):
        return ('<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 320 320" width="320" height="320">'
          +f'<defs>{"".join(s.defs)}</defs>'+'\n'.join(['']+s.body)+'\n</svg>\n')

class Frame:
    """A thing lying on the skin at (cx,cy), turned by rot; draws itself tilted."""
    def __init__(s,pic,cx,cy,rot=0,k=1): s.p=pic; s.cx=cx; s.cy=cy; a=math.radians(rot); s.ca=math.cos(a); s.sa=math.sin(a); s.k=k
    def pt(s,p,z=0):
        x,y=p[0]*s.k,p[1]*s.k; return s.cx+x*s.ca-y*s.sa, s.cy+(x*s.sa+y*s.ca)*K-z*s.k*S
    def at(s,o,z=0): return o.map(lambda p:s.pt(p,z))
    def top(s,o,z,c,ang=55): s.p.fill(s.at(o,z),c,ang)
    def line(s,o,z,c,w,ang=55): s.p.stroke([s.at(x,z) for x in o] if isinstance(o,list) else s.at(o,z),c,w*s.k,ang)
    def side(s,o,z0,z1,c,steps=0):
        if steps:   # concave outline: stack copies instead of bridging the notch
            L=[s.at(o,z0+(z1-z0)*i/steps) for i in range(steps+1)]
            s.p.body.append(f'<path d="{"".join(x.d() for x in L)}" {s.p._c("fill",s.p.paint(c,L[0],0))}/>'); return
        a,b=s.at(o,z0),s.at(o,z1)
        if a.area()<0: a,b=a.rev(),b.rev()
        P=a.pts(16); Q=b.pts(16); i=min(range(len(P)),key=lambda i:P[i][0]); j=max(range(len(P)),key=lambda i:P[i][0])
        q=line(P[i],Q[i],Q[j],P[j]); q.c=True
        if q.area()<0: q=line(P[i],P[j],Q[j],Q[i]); q.c=True
        bb=Out(a.a,a.s); L=[a,b,q]
        s.p.body.append(f'<path d="{"".join(x.d() for x in L)}" {s.p._c("fill",s.p.paint(c,a,0))}/>')
    def slab(s,o,z0,z1,top,side,edge=None,w=1.5,ang=55,steps=0):
        s.side(o,z0,z1,side,steps); s.top(o,z1,top,ang)
        if edge: s.line(o,z1,edge,w,ang)
    def shadow(s,o,dx=3,dy=9,n=5,a=0x0B,z=0):
        for i in range(n,0,-1):
            t=i/n; s.p.fill(s.at(o.scale(1+.035*t),z).move(dx*t,dy*t),'#20242E%02X'%a)
def inside(P,x,y):
    r=False; n=len(P)
    for i in range(n):
        (x1,y1),(x2,y2)=P[i],P[i-1]
        if (y1>y)!=(y2>y) and x<(x2-x1)*(y-y1)/(y2-y1)+x1: r=not r
    return r
# ---- materials
TAPE=['#FBFAF8','#EFECE8','#DDD8D1']; TAPE_S=['#CBC6BE','#A8A299']; TAPE_E='#ADA69CDD'
CLEAR=['#F4F9FD','#D3DFE9','#A9BBCB']; CLEAR_S=['#A5B7C6','#6F8496']; CLEAR_E='#6E8294'
BLUE=['#8CC2F5','#4C92DF','#2F6FC0']; BLUE_S=['#3A78C4','#1F4F93']; BLUE_E='#23569B'
WHITE=['#FFFFFF','#EEF1F5','#D3DAE2']; WHITE_S=['#C3CCD6','#8F9CAA']; WHITE_E='#A9B4C0'
def tape(F,o,avoid=None,top=TAPE,side=TAPE_S,edge=TAPE_E,z=3,step=13,dot='#A0988AA0',shadow=True,dw=2.1):
    if shadow: F.shadow(o)
    F.slab(o,0,z,top,side,edge,1.4)
    P=o.scale(.9).pts(8); A=[a.scale(1.1).pts(8) for a in (avoid or [])]; b=o.bbox(); D=[]; r=0; y=b[1]
    while y<b[3]:
        x=b[0]+(step/2 if r%2 else 0)
        while x<b[2]:
            if inside(P,x,y) and not any(inside(q,x,y) for q in A): D.append(F.pt((x,y),z))
            x+=step
        y+=step*.75; r+=1
    if dot and D: F.p.dots(D,dot,dw*F.k)
def tube(p,o,w=11,c=('#7F93A5','#E4EDF4'),fade=None,shadow=True,hi='#FFFFFFCC'):
    """o: screen-space open path. fade=(p1,p2): where it fades out."""
    def q(col,al='FF'): return p.grad(fade[0],fade[1],[(0,col),(1,col[:7]+'00')]) if fade else col
    def st(x,col,wd): p.body.append(f'<path d="{x.d()}" fill="none" {p._c("stroke",q(col) if fade else col)} stroke-width="{f(wd)}" stroke-linecap="round" stroke-linejoin="round"/>')
    if shadow:
        for dx,dy,k,al in((2.4,8,1.35,'0C'),(2,6.5,1.15,'0E'),(1.5,5,.95,'12')):
            col=p.grad(fade[0],fade[1],[(0,'#20242E'+al),(1,'#20242E00')]) if fade else '#20242E'+al
            p.body.append(f'<path d="{o.move(dx,dy).d()}" fill="none" {p._c("stroke",col)} stroke-width="{f(w*k)}" stroke-linecap="round"/>')
    st(o,c[0],w); st(o,c[1],w*.62)
    if hi: 
        if fade: p.body.append(f'<path d="{o.move(-w*.06,-w*.1).d()}" fill="none" stroke="{p.grad(fade[0],fade[1],[(0,hi),(1,hi[:7]+"00")])}" stroke-width="{f(w*.2)}" stroke-linecap="round"/>')
        else: p.stroke(o.move(-w*.06,-w*.1),hi,w*.2)

# ---- what the sensors and the patches share: a body whose edge rounds over
def mix(a,b,t): return '#'+''.join('%02X'%round(int(a[i:i+2],16)*(1-t)+int(b[i:i+2],16)*t) for i in(1,3,5))
SNOW=['#FFFFFF','#F6F8FA','#DFE5EB']; SNOW_S=['#D3DAE2','#98A5B3']; SNOW_E='#A3AFBC'
def body(F,o,z0,zs,z1,top=SNOW,side=SNOW_S,edge=SNOW_E,inset=.09,n=5,w=1.5,hi=3.2,lip=True):
    """straight wall z0..zs, then a shoulder rounding over to the flat top at z1 (shrinks by `inset`);
    lip: a thin darker line around its lower half"""
    F.slab(o,z0,zs,[mix(top[0],side[0],.2),mix(top[1],side[0],.62),mix(top[-1],side[1],.30)],side,edge,w)
    for i in range(1,n):
        t=i/n; a=math.pi/2*t
        F.top(o.scale(1-inset*(1-math.cos(a))),zs+(z1-zs)*math.sin(a),[mix(top[0],side[0],.2*(1-t)),mix(top[1],side[0],.62*(1-t)),mix(top[-1],side[1],.30*(1-t))])
    T=o.scale(1-inset); F.top(T,z1,top)
    if hi: F.line(T.scale(.985),z1,[(0,'#FFFFFFF0'),(.42,'#FFFFFF10'),(1,'#FFFFFF00')],hi)
    if lip and hi: F.line(T,z1,[(0,edge+'00'),(.5,edge+'00'),(1,edge+'90')],1.4)
    return T
