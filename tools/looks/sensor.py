# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
"""The glucose sensors, drawn with the sets' kit (kit.py).
Local units: 1 mm = U units inside a drawing; the frame's k sets how big it comes out. Bodies lie on their adhesive, seen like the sets."""
from kit import *
LOOKS={}
def look(id):
    def w(fn): LOOKS[id]=fn; return fn
    return w
def ring(fn,n=36): return smooth([fn(2*math.pi*i/n) for i in range(n)],t=.52)
def sup(rx,ry,e):      # superellipse: e=2 an oval, more = squarer
    return ring(lambda a:(math.copysign(abs(math.cos(a))**(2/e),math.cos(a))*rx,math.copysign(abs(math.sin(a))**(2/e),math.sin(a))*ry))
def flatside(r,c,n=16): # disc with one side flattened at distance c (to the right)
    def q(a):
        k=max(math.cos(a),1e-3)*r/c if math.cos(a)>0 else 0; m=r*(1+k**n)**(-1/n); return m*math.cos(a),m*math.sin(a)
    return ring(q,32)
def mix(a,b,t): return '#'+''.join('%02X'%round(int(a[i:i+2],16)*(1-t)+int(b[i:i+2],16)*t) for i in(1,3,5))
# ---- materials the sets don't have
FILM=['#F4F6F8D8','#E1E7ECD8','#CBD4DBD8']; FILM_S=['#BCC6CFD8','#9AA7B3D8']; FILM_E='#93A0ACD0'      # clear or white mesh film
SNOW=['#FFFFFF','#F6F8FA','#DFE5EB']; SNOW_S=['#D3DAE2','#98A5B3']; SNOW_E='#A3AFBC'
HOLE='#3E4B58'
def film(F,o,avoid=None,**k): tape(F,o,avoid,top=FILM,side=FILM_S,edge=FILM_E,dot='#FFFFFFD8',z=2,**k)
def body(F,o,z0,zs,z1,top=SNOW,side=SNOW_S,edge=SNOW_E,inset=.09,n=5,w=1.5,hi=3.2,eo=None):
    """straight wall z0..zs, then a shoulder rounding over to the flat top at z1 (shrinks by `inset`)"""
    F.slab(o,z0,zs,[mix(top[0],side[0],.2),mix(top[1],side[0],.62),mix(top[-1],side[1],.30)],side,edge,w)
    for i in range(1,n):
        t=i/n; a=math.pi/2*t
        F.top(o.scale(1-inset*(1-math.cos(a))),zs+(z1-zs)*math.sin(a),[mix(top[0],side[0],.2*(1-t)),mix(top[1],side[0],.62*(1-t)),mix(top[-1],side[1],.30*(1-t))])
    T=o.scale(1-inset); F.top(T,z1,top)
    if hi: F.line(T.scale(.985),z1,[(0,'#FFFFFFF0'),(.42,'#FFFFFF10'),(1,'#FFFFFF00')],hi); F.line(T,z1,[(0,edge+'00'),(.5,edge+'00'),(1,edge+'90')],1.4)
    return T
def well(F,x,y,r,z,ring=True,floor=('#AEBAC6','#DDE4EA')):
    """a round recess: dark at the near-light side, lit at the far one"""
    F.top(ell(x,y,r),z,list(floor)); F.line(ell(x,y,r),z,'#7F8E9C',1.7)

@look('libre-2')      # 35 x 5 mm: big disc, small hole right in the middle, the adhesive a thin rim
def _(p):
    F=Frame(p,160,163,-14,1.26)
    B=ell(0,0,94); tape(F,ell(0,0,106),[ell(0,0,97)])
    T=body(F,B,3,20,27,inset=.07)
    F.line(ell(0,0,80),27,[(0,'#A3AFBC66'),(.5,'#A3AFBC22'),(1,'#FFFFFFD0')],2)
    F.top(ell(0,0,14.5),27,['#B9C4CE','#EEF2F5']); F.line(ell(0,0,14.5),27,'#8795A3',1.8)
    F.top(ell(0,0,9),27,HOLE); F.dots([F.pt(q,27) for q in((-3.5,-3),(4,2.5))],'#C9D3DC',3) if 0 else F.p.dots([F.pt(q,27) for q in((-4,-2.5),(3.5,3.5))],'#B9C4CE',3.4)

@look('libre-3')      # 21 x 2.9 mm: thin disc, round well near the edge with an upright slot
def _(p):
    F=Frame(p,160,160,22,1.10)
    B=ell(0,0,94); tape(F,ell(0,0,106),[ell(0,0,97)])
    body(F,B,3,15,21,inset=.06)
    x,y=0,-46
    well(F,x,y,24,21)
    F.slab(rrect(x,y,23,38,11.5),16,21,['#FFFFFF','#E3E9EE'],SNOW_S,'#8795A3',1.6); F.top(rrect(x,y,10.5,25,5.2),21,HOLE)
    F.top(ell(x+20,y+1,3),21,'#7F8E9C')

@look('dexcom-g7')    # 27.3 x 24 x 4.7 mm: warm grey egg, two holes, on a woven oval pad
def _(p):
    F=Frame(p,160,162,-10,1.20)
    tape(F,ell(0,0,114,102),[ell(0,0,84,74)],step=11,dot='#A0988AB8',dw=2.6)
    B=smooth([(-82,0),(-77,-35),(-52,-61),(-12,-71),(34,-64),(69,-40),(82,0),(69,40),(34,64),(-12,71),(-52,61),(-77,35)],t=.54)
    F.slab(B,3,12,['#EDE7DF','#DDD4C9','#B9AD9F'],['#C9BEB1','#877B6E'],'#85796C',1.5)
    P=B.scale(.86,.84); F.side(P,12,23,['#CFC5B9','#9A8E80']); 
    for i in range(1,5): F.top(B.scale(1-.14*i/5,1-.16*i/5),12+11*math.sin(math.pi/2*i/5),['#F1ECE5','#E0D8CD','#BFB3A5'])
    F.top(P,23,['#CFC6BB','#BDB2A5','#A4988A']); F.line(P,23,'#8D8173',1.4); F.line(P.scale(.96),23,[(0,'#FFFFFFB0'),(.4,'#FFFFFF10'),(1,'#FFFFFF00')],3)
    F.top(ell(-31,0,10),23,'#F0EAE2'); F.top(ell(-31,0,7.6),23,'#2E2B28'); F.top(rrect(-29,24,5,9,2.5),23,'#2E2B28')
    for s in(-1,1): F.line(curve((s*52,-26),((s*60,-12),(s*60,12),(s*52,26))),23,'#8D817399',3)

@look('dexcom-g6')    # 45.7 x 30.5 x 15.2 mm with its holder: long grey wedge, dished wide end, clear ribbed holder
def _(p):
    F=Frame(p,160,168,-32,1.14)
    T=poly([(-118,-58),(118,-68),(118,68),(-118,58)],[56,66,66,56]); tape(F,T,[rrect(0,0,176,84,40)],step=11,dw=2.5)
    H=poly([(-84,-29),(34,-46),(90,-30),(90,30),(34,46),(-84,29)],[12,34,40,40,34,12])
    F.slab(H,3,20,['#EFEAF6','#D3CAE3','#A99CC2'],['#B3A6CC','#7C6E99'],'#7C6E99',1.6)
    for s in(-1,1): F.line([line((x,s*(34+(x+84)*.10)),(x,s*(25+(x+84)*.10))) for x in(-52,-34,-16,2)],20,'#7C6E9999',2.6)
    B=poly([(-76,-22),(30,-37),(80,-24),(80,24),(30,37),(-76,22)],[7,30,33,33,30,7])
    body(F,B,14,34,42,['#E6EAED','#CBD2D7','#A3AEB6'],['#A9B3BA','#66737C'],'#6D7A83',inset=.05,n=4)
    F.top(ell(44,0,25),42,['#9AA6AF','#C6CED4','#E9EDF0']); F.line(ell(44,0,25),42,'#8997A1',1.2)

@look('guardian')     # clamshell transmitter plugged into a clear sensor base, two oval tapes, the base's own strip over it
def _(p):
    F=Frame(p,158,164,-24,1.06)
    A=smooth([(0,-112),(62,-100),(104,-54),(100,0),(62,28),(0,34),(-62,28),(-100,0),(-104,-54),(-62,-100)],t=.54); C=A.map(lambda q:(q[0],-q[1]-6)); C=smooth([(0,106),(62,94),(104,48),(100,-6),(62,-34),(0,-40),(-62,-34),(-100,-6),(-104,48),(-62,94)],t=.54)
    shell=smooth([(0,74),(40,64),(68,32),(74,0),(62,-18),(42,-26),(28,-42),(0,-46),(-28,-42),(-42,-26),(-62,-18),(-74,0),(-68,32),(-40,64)],t=.54)
    tape(F,A,[rrect(0,-66,66,52,14)],step=12); tape(F,C,[shell.scale(1.03),rrect(0,-60,70,60,10)],step=12)
    # clear base: middle block with the two arms that click into the transmitter
    F.slab(poly([(-22,-92),(22,-92),(26,-40),(-26,-40)],[10,10,3,3]),3,17,CLEAR,CLEAR_S,CLEAR_E,1.5)
    for s in(-1,1): F.slab(poly([(s*12,-95),(s*36,-90),(s*43,-72),(s*40,-38),(s*29,-38),(s*31,-66),(s*22,-80),(s*12,-82)],[5,9,9,4,4,7,7,4]),3,19,CLEAR,CLEAR_S,CLEAR_E,1.5,steps=4)
    F.top(rrect(0,-66,24,30,5),17,['#8FA3B3','#C6D4DF']); F.line(rrect(0,-66,24,30,5),17,'#6E8294',1.3)
    body(F,shell,3,18,34,SNOW,SNOW_S,SNOW_E,inset=.16,n=7,hi=4)
    # strip: from the base over the shell down to the skin, following its curve
    X=24; zz=lambda y:34 if -30<y<40 else 34-(y-40)/34*31 if y>=40 else 34
    R=[F.pt((-X,y),zz(y)) for y in(-34,0,40,58,76,98)]; L=[F.pt((X,y),zz(y)) for y in(98,76,58,40,0,-34)]
    g=[F.pt((-X,-34),35),F.pt((-X,44),35),F.pt((-X,74),4),F.pt((-X,98),4),F.pt((X,98),4),F.pt((X,74),4),F.pt((X,44),35),F.pt((X,-34),35)]
    G=poly(g,[3,14,10,4,4,10,14,3]); p.fill(G.move(1.5,4),'#20242E18'); p.fill(G,['#FAF8F5F0','#EDE9E4F0','#D8D2CAF0'],80); p.stroke(G,'#ADA69CE0',1.4)
    p.dots([F.pt((x+(5.5 if r%2 else 0),y),35) for r,y in enumerate(range(-26,44,10)) for x in(-16,-5,6)],'#A0988AB0',2.3)

@look('simplera')     # 28.7 x 28.7 x 4.8 mm: soft square, smooth, a tiny mark in the middle, wide round pad
def _(p):
    F=Frame(p,160,162,24,1.16)
    tape(F,sup(113,113,2.35),[rrect(0,0,156,156,50)])
    Q=lambda r:sup(r,r,3.5)
    F.side(Q(70),3,9,['#A9B4C0','#7D8A98']); body(F,Q(76),8,15,24,inset=.15,n=7,hi=4)
    F.top(rrect(0,0,7.5,11.5,3),24,'#AEBAC6'); F.line(rrect(0,0,7.5,11.5,3),24,'#7F8E9C',1.3)

@look('smartguide')   # 33.3 x 5.9 mm: thick pale grey disc with one flattened side, hole in the middle
def _(p):
    F=Frame(p,160,164,-20,1.24)
    B=flatside(92,80).rot(28); tape(F,flatside(105,91).rot(28),[B.scale(1.03)])
    body(F,B,3,20,34,['#F3F5F7','#E1E6EA','#C9D1D8'],['#BCC6CE','#84919D'],'#8996A2',inset=.11,n=6,hi=3.6)
    F.top(ell(0,0,14),34,['#98A5B0','#CDD5DB']); F.line(ell(0,0,14),34,'#7E8B97',1.6); F.top(ell(0,0,6.5),34,'#4B5965')

@look('linx')         # 22 x 4.2 mm: white disc, round window to one side with a dark slot, clear film
def _(p):
    F=Frame(p,160,162,0,1.18)
    film(F,ell(0,0,110),[ell(0,0,92)],step=11)
    body(F,ell(0,0,88),2,23,33,inset=.07)
    x,y=-38,17
    F.top(ell(x,y,24),33,['#8E9CA9','#C3CDD6']); F.line(ell(x,y,24),33,'#6D7C8B',2)
    F.top(rrect(0,0,17,34,4).rot(62).move(x,y),33,['#F4F7F9','#CBD4DC']); F.top(rrect(0,0,9,27,3).rot(62).move(x,y),33,'#4A3B36')

@look('ottai')        # 24 x 3.5 mm: warm white disc, small rounded window to one side, wide mesh pad
def _(p):
    F=Frame(p,160,162,-10,1.16)
    film(F,ell(0,0,116),[ell(0,0,86)],step=9.5,dw=2.4)
    body(F,ell(0,0,82),2,17,25,['#FCF8F4','#F3ECE6','#DBD0C8'],['#CFC4BC','#93877F'],'#A09389',inset=.08)
    F.slab(rrect(40,0,36,29,13),21,25,['#CDBDB4','#EFE5DF'],SNOW_S,'#85756D',1.8); F.top(rrect(40,0,22,17,6),25,'#FFFFFF'); F.line(rrect(40,0,22,17,6),25,'#85756D',1.4); F.line(line((40,-4),(40,5)),25,HOLE,3.6)

@look('syai')         # 20 x 19.4 x 3.6 mm: small domed button with a lilac eye, wide textured pad
def _(p):
    F=Frame(p,160,160,14,1.10)
    tape(F,ell(0,0,113,108),[ell(0,0,78)],step=10.5,dw=2.5)
    body(F,ell(0,0,76,74),3,16,36,inset=.24,n=8,hi=4)
    F.top(ell(26,4,20),36,['#8F93DE','#C3C6F5']); F.line(ell(26,4,20),36,'#7074C4',1.6); F.top(ell(26,4,8),36,'#2F3160')
    F.top(poly([(-6,74),(0,58),(6,74)],2),14,'#6D7C8B')

@look('ican')         # 32 x 5.7 mm: large white disc, keyhole plate from middle to edge, two slits near the rim
def _(p):
    F=Frame(p,160,163,24,1.26)
    tape(F,ell(0,0,104),[ell(0,0,97)])
    F.slab(ell(0,0,94),3,14,['#FFFFFF','#E6EBF0','#B9C4CE'],SNOW_S,SNOW_E,1.5)
    body(F,ell(0,0,90),15,25,34,inset=.09,n=6)
    K=Out((0,-69),[((15,-69),(25,-59),(25,-45)),((25,-28),(13,-10),(11,3)),((10,16),(-10,16),(-11,3)),((-13,-10),(-25,-28),(-25,-45)),((-25,-59),(-15,-69),(0,-69))])
    F.top(K,34,['#E4E9EE','#FFFFFF']); F.line(K,34,'#66737F',2.6)
    F.top(rrect(0,-48,16,17,2),34,HOLE); F.p.dots([F.pt(q,34) for q in((-5.5,-13),(5.5,-13),(0,-3))],HOLE,6.5)
    for a in(-28,152): 
        r=76; F.line(smooth([(r*math.cos(math.radians(a+d)),r*math.sin(math.radians(a+d))) for d in(-11,0,11)],False),33,'#8795A3',4)

def stadium(w,h,r=None): return rrect(0,0,w,h,r or w/2)
@look('gs1')          # 33.5 x 20 x 5.3 mm: long thick capsule, round hole near one end, clear film
def _(p):
    F=Frame(p,160,168,24,1.26)
    film(F,stadium(132,204),[stadium(112,184)],step=11)
    F.slab(stadium(106,176),2,12,['#E6EBF0','#B9C4CE'],['#B4BFCA','#7D8A98'],'#8795A3',1.4)
    body(F,stadium(110,180),13,25,35,inset=.09,n=6)
    F.top(ell(0,-42,17),35,['#2F3A45','#6D7C8B']); F.line(ell(0,-42,17),35,'#7F8E9C',1.8); F.top(poly([(-9,-44),(0,-52),(11,-46),(9,-34),(-3,-32)],3),33,['#FFFFFF','#CBD4DC'])
@look('gs3')          # 24.8 x 17.8 x 2.9 mm: short thin oval, dark base line, hole with a metal ring, wide mesh pad
def _(p):
    F=Frame(p,160,160,-22,1.10)
    tape(F,stadium(176,222,84),[stadium(128,172,60)],step=9.5,dot='#A0988A90',dw=2.2)
    O=stadium(124,168,58)
    F.slab(O.scale(.985),3,8,'#39434D',['#4D5863','#1F262D'],'#1F262D',1.4); body(F,O,8,14,20,inset=.06,n=4)
    F.top(ell(0,-40,18),20,['#8E9CA9','#E3E9EE','#A9B5C0']); F.line(ell(0,-40,18),20,'#55636F',2); F.top(ell(0,-40,10),20,HOLE); F.line(line((-9,-40),(5,-40)),20,'#DDE4EA',3)

@look('caresens-air') # 35.2 x 19.2 x 5 mm: grey capsule, round ribbed button at one end, white pad
def _(p):
    F=Frame(p,160,168,48,1.22)
    tape(F,poly([(-62,-98),(62,-98),(62,98),(-62,98)],[46,46,46,46]),[stadium(104,180)],step=11)
    G=(['#D9DEE3','#B4BDC5','#88949F'],['#909CA7','#525E69'],'#5F6C77')
    F.slab(stadium(104,180),3,10,['#F4F9FD','#B7C4CF'],CLEAR_S,CLEAR_E,1.4)
    body(F,stadium(98,174),10,25,36,*G,inset=.10,n=6)
    y=-40; F.slab(ell(0,y,34),34,37,['#C6CED5','#98A4AE'],G[1],G[2],1.6)
    for x in range(-28,29,7): q=math.sqrt(32**2-x*x); F.line(line((x,y-q),(x,y+q)),37,'#6D7A8599',2)
    F.slab(ell(0,y,16),37,40,['#DDE2E7','#A9B4BD'],G[1],G[2],1.3)
    F.top(ell(-9,14,4.5),36,'#4A5661')

@look('nano-cgm')     # 28.3 x 17.8 x 5.2 mm: white brick snapped into a blue-clear tray, narrow white pad
def _(p):
    F=Frame(p,160,166,-30,1.24)
    tape(F,rrect(0,0,148,210,46),[rrect(0,0,112,170,22)],step=11.5)
    B=rrect(0,0,106,164,25)
    F.slab(B.scale(1.05,1.03),3,15,['#C9DDF8','#9DBCEB','#6E93CF'],['#8FB0E6','#4A6DAE'],'#4F73B4',1.5)
    body(F,B,13,28,38,inset=.10,n=6,hi=3.6)
    # the two hooks on the long side that hold the transmitter in the tray
    for y in(-38,40):
        g=poly([F.pt((-53.5,y-11),24),F.pt((-53.5,y+11),24),F.pt((-55.5,y+9),8),F.pt((-55.5,y-9),8)],2); p.fill(g,['#FFFFFF','#CFD7DF']); p.stroke(g,'#8795A3',1.2)

@look('eversense')    # 48 x 37.7 x 9.2 mm transmitter, black, worn over the implanted sensor on a wide clear patch
def _(p):
    F=Frame(p,160,166,14,1.22)
    film(F,Out((-126,0),[((-126,-44),(-100,-70),(-60,-70)),((-20,-70),(20,-70),(60,-70)),((100,-70),(126,-44),(126,0)),((126,44),(100,70),(60,70)),((20,70),(-20,70),(-60,70)),((-100,70),(-126,44),(-126,0))]),[ell(0,0,72,84)],step=9.5,dw=2.4)
    B=sup(68,85,2.7)
    body(F,B,3,20,42,['#6F7B89','#424D5A','#2C343E'],['#3E4854','#20262D'],'#56616D',inset=.16,n=8,hi=0)
    F.line(B.scale(.80),42,[(0,'#FFFFFF88'),(.4,'#FFFFFF10'),(1,'#FFFFFF00')],4)
    F.top(rrect(0,-42,15,7,3),42,'#12161B'); F.top(ell(0,14,20),42,['#252C35','#4B5663']); F.line(ell(0,14,20),42,'#1A1F25',1.3)

@look('other')        # no maker's: plain neutral disc with a raised centre
def _(p):
    F=Frame(p,160,163,-12,1.18)
    tape(F,ell(0,0,108),[ell(0,0,84)])
    body(F,ell(0,0,80),3,18,27,CLEAR,CLEAR_S,CLEAR_E,inset=.09,n=6)
    F.slab(ell(0,0,36),27,33,['#EAF2F8','#B9C9D6','#8FA4B5'],CLEAR_S,CLEAR_E,1.5); F.line(ell(0,0,30),33,[(0,'#FFFFFFE0'),(.45,'#FFFFFF00'),(1,'#FFFFFF00')],3)
