# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
"""The infusion sets, pods and patches, drawn with kit.py: our own drawings, never a maker's picture."""
from kit import *
LOOKS={}
def look(id):
    def w(fn): LOOKS[id]=fn; return fn
    return w

# ---------- shared body parts
def arch(w,h,y0,top=.62):  # dome-topped housing, flat bottom at y0+h
    x=w/2; b=y0+h
    return Out((-x,b-8),[((-x,b-h*.45),(-x*.72,y0+h*.12),(-x*.30,y0+2)),((-x*.12,y0-2),(x*.12,y0-2),(x*.30,y0+2)),
      ((x*.72,y0+h*.12),(x,b-h*.45),(x,b-8)),((x,b-3),(x-3,b),(x-8,b)),((x/2,b+3),(-x/2,b+3),(-x+8,b)),((-x+3,b),(-x,b-3),(-x,b-8))])
def egg(w,h,cy=0,n=.78):   # adhesive: narrower at the top
    x,y=w/2,h/2
    return Out((0,cy-y),[((x*.62*n/.78,cy-y),(x,cy-y*.28),(x,cy+y*.26)),((x,cy+y*.76),(x*.62,cy+y),(0,cy+y)),
      ((-x*.62,cy+y),(-x,cy+y*.76),(-x,cy+y*.26)),((-x,cy-y*.28),(-x*.62*n/.78,cy-y),(0,cy-y))])
def set_tube(p,F,y,z=6,w=11,c1=70,c2=(70,296),e=(4,300),c=('#7F93A5','#E4EDF4'),k=.45):
    """tube from the housing (local x=0,y) sweeping to the lower left, fading out."""
    a=F.pt((0,y),z); b=F.pt((0,y+c1/F.k),0)
    o=curve(a,(b,c2,e)); q=o.pts(20)
    tube(p,o,w,c,fade=(q[int(20*k)],(e[0]+4,e[1])))

def sleeve(p,P0,P1,w0,w1,c=CLEAR,edge=CLEAR_E):
    """strain relief: the short tapered collar (screen space) a tube comes out of"""
    dx,dy=P1[0]-P0[0],P1[1]-P0[1]; L=math.hypot(dx,dy); n=(-dy/L,dx/L)
    if n[0]+n[1]>0: n=(-n[0],-n[1])          # n points to the light (upper left)
    q=lambda P,w:(P[0]+n[0]*w/2,P[1]+n[1]*w/2)
    o=poly([q(P0,w0),q(P1,w1),q(P1,-w1),q(P0,-w0)],[1,2.6,2.6,1])
    p.fill(o.move(1.6,4.5),'#20242E1C')
    p.body.append(f'<path d="{o.d()}" fill="{p.grad(q(P0,w0),q(P0,-w0),[(0,c[0]),(.5,c[1]),(1,c[2])])}"/>'); p.stroke(o,edge,1.4)
    p.stroke(line(*[(q(P,w*.5)[0]+(P1[0]-P0[0])*t,q(P,w*.5)[1]+(P1[1]-P0[1])*t) for P,w,t in((P0,w0,.22),(P1,w1,-.22))]),'#FFFFFFC0',w1*.16)
def exit_tube(p,F,y,z,L=12,w=11,c=CLEAR,edge=CLEAR_E,**k):
    """tube leaving the connector's near face at local (0,y), height z: collar on the face, tube over the pad. Draw after the connector."""
    set_tube(p,F,y+L-3,z,w,**k); sleeve(p,F.pt((0,y-1),z),F.pt((0,y+L),z-1),w*1.75,w*1.38,c,edge)

@look('round')
def _(p):
    F=Frame(p,184,138,38,1.30)
    T=ell(0,0,96); D=smooth([(58*math.cos(a)*(1 if abs(math.cos(a))<.80 else .80/abs(math.cos(a))),58*math.sin(a)) for a in [i*math.pi/12 for i in range(24)]],t=.75)
    tape(F,T,[D]); 
    F.slab(D,3,17,CLEAR,CLEAR_S,CLEAR_E,1.6)
    # grips
    for sx in(-1,1): F.line([line((sx*43,y),(sx*36,y)) for y in(-16,-8,0,8,16)],17,'#6E829499',2.6)
    F.line(line((0,24),(0,54)),17,'#FFFFFFB0',9); F.line(line((0,24),(0,54)),17,'#7F93A5',2)
    F.slab(ell(0,0,31),17,25,['#EAF2F8','#B9C9D6','#8FA4B5'],CLEAR_S,CLEAR_E,1.6)
    F.top(ell(0,0,22),25,['#C2D0DC','#E6EEF4']); F.line(ell(0,0,22),25,'#7F93A5',1.6)
    F.top(ell(0,0,8),25,['#FFFFFF','#C9D6E0']); F.line(ell(0,0,8),25,'#8FA1B1',1.4)
    F.line(D.scale(.89),17,[(0,'#FFFFFFD0'),(.45,'#FFFFFF00'),(1,'#FFFFFF00')],3)
    for a,r in((-128,74),(-100,74)):
        G=poly([(r+10,-8),(r+10,8),(r-5,0)],1.5).rot(a); F.top(G,3,'#2F6FC0')
    exit_tube(p,F,57,7)

def dome_set(p,F,tp,body,conn,connS,connE,kind):
    tape(F,tp,[body])
    return
@look('wings')
def _(p):
    F=Frame(p,184,136,32,1.34)
    T=egg(176,192,-6); B=arch(88,94,-62)
    tape(F,T,[B.scale(1.02)])
    F.slab(B,3,15,CLEAR,CLEAR_S,CLEAR_E,1.5)
    F.line(B.scale(.86),15,[(0,'#FFFFFFE0'),(.5,'#FFFFFF00'),(1,'#FFFFFF00')],3.5)
    # blue clip: two arms + bridge, open in the middle
    C=poly([(-50,-22),(-34,-30),(-20,-18),(-17,24),(17,24),(20,-18),(34,-30),(50,-22),(47,40),(34,53),(-34,53),(-47,40)],[8,8,7,6,6,7,8,8,12,14,14,12])
    F.slab(C,11,22,BLUE,BLUE_S,BLUE_E,1.5,steps=4)
    for s in(-1,1):
        F.line(curve((s*34,-18),((s*27,-8),(s*28,14),(s*31,30))),22,'#D6EAFCCC',6)
        F.line([line((s*49,y),(s*41.5,y)) for y in(-8,1,10,19)],22,'#1F4F93AA',2.4)
    F.line(line((-24,42),(24,42)),22,'#BFDDFA99',4)
    # septum
    F.slab(ell(0,-10,13),15,20,['#FFFFFF','#C7D5E0'],CLEAR_S,CLEAR_E,1.4); F.top(ell(0,-10,5),20,'#8FA1B1')
    exit_tube(p,F,53,13,c=['#B9DAFA','#6FAEEB','#3575C6'],edge=BLUE_E)
@look('grip')
def _(p):
    F=Frame(p,184,136,32,1.34)
    T=egg(176,192,-6); B=arch(90,108,-62)
    tape(F,T,[B.scale(1.02)])
    F.slab(B,3,17,CLEAR,CLEAR_S,CLEAR_E,1.5)
    # tinted window on one shoulder
    W=Out((2,-58),[((20,-56),(37,-30),(40,2)),((32,-2),(26,-8),(22,-18)),((18,-34),(10,-42),(2,-44)),((0,-48),(0,-54),(2,-58))]); F.top(W,17,['#9FCBF6CC','#5E9FE4AA'])
    F.line(B.scale(.86),17,[(0,'#FFFFFFE0'),(.5,'#FFFFFF00'),(1,'#FFFFFF00')],3.5)
    G=poly([(-47,6),(-15,6),(-10,12),(10,12),(15,6),(47,6),(48,38),(40,53),(-40,53),(-48,38)],[5,4,3,3,4,5,8,12,12,8])
    F.slab(G,5,23,BLUE,BLUE_S,BLUE_E,1.5,steps=5)
    for s in(-1,1): F.line([line((s*x,18),(s*x,44)) for x in(18,26,34,42)],23,'#D6EAFC88',3)
    F.line(line((-38,11),(-18,11)),23,'#FFFFFF88',2.5)
    F.slab(ell(0,-16,15),17,23,['#FFFFFF','#C7D5E0'],CLEAR_S,CLEAR_E,1.4); F.top(ell(0,-16,6.5),23,'#8FA1B1')
    exit_tube(p,F,53,13,c=['#B9DAFA','#6FAEEB','#3575C6'],edge=BLUE_E)
@look('angled')
def _(p):
    F=Frame(p,176,134,48,1.36)
    T=Out((0,-104),[((44,-104),(84,-62),(84,-8)),((84,44),(46,74),(0,74)),((-46,74),(-84,44),(-84,-8)),((-84,-62),(-44,-104),(0,-104))])
    B=poly([(0,-66),(24,-38),(43,0),(46,30),(30,52),(-30,52),(-46,30),(-43,0),(-24,-38)],[10,26,26,18,14,14,18,26,26])
    tape(F,T,[B.scale(1.02),ell(0,-76,17)])
    F.top(ell(0,-75,15),3,['#F8DDCB','#EBC4AC']); F.line(ell(0,-75,15),3,'#A8A299',1.6)
    F.line(line((0,-82),(0,-56)),4,'#5F7486',4); F.line(line((0,-82),(0,-62)),4,'#FFFFFF',1.7)
    F.slab(B,3,17,CLEAR,CLEAR_S,CLEAR_E,1.5)
    F.line(B.scale(.86),17,[(0,'#FFFFFFE0'),(.5,'#FFFFFF00'),(1,'#FFFFFF00')],3)
    # centre rail + side tabs cut out of the housing
    F.slab(poly([(-12,-30),(12,-30),(15,50),(-15,50)],[8,8,4,4]),17,22,['#F6FAFD','#C2D0DC'],CLEAR_S,CLEAR_E,1.3)
    for s in(-1,1):
        F.line(curve((s*22,44),((s*22,20),(s*22,6),(s*24,-4)),((s*25,-12),(s*31,-12),(s*33,-4))),17,'#6E8294',3)
        F.line([line((s*42,y),(s*35,y)) for y in(10,18,26)],17,'#6E829499',2.4)
    F.top(rrect(0,14,17,17,2.5),22,'#FFFFFF'); F.line(rrect(0,14,17,17,2.5),22,'#8FA1B1',1.2)
    exit_tube(p,F,52,7)
@look('angled-window')
def _(p):
    F=Frame(p,178,142,32,1.32)
    T=egg(176,204,-14,.86); B=arch(80,86,-46)
    tape(F,T,[B.scale(1.04),ell(0,-74,27)])
    F.top(ell(0,-74,23),3,['#F8DDCB','#EBC4AC']); F.line(ell(0,-74,23),3,'#A8A299',1.8)
    F.line(line((0,-84),(0,-48)),4,'#5F7486',4); F.line(line((0,-84),(0,-70)),4,'#FFFFFF',1.6)
    F.slab(B,3,18,['#FAFCFE','#DDE6EE','#B7C6D3'],CLEAR_S,CLEAR_E,1.5)
    F.line(B.scale(.86),18,[(0,'#FFFFFFE8'),(.5,'#FFFFFF00'),(1,'#FFFFFF00')],3.5)
    G=poly([(-47,8),(-18,4),(-16,30),(16,30),(18,4),(47,8),(46,38),(33,53),(-33,53),(-46,38)],[6,4,5,5,4,6,12,14,14,12])
    F.slab(G,5,22,['#B9C8D5','#8CA1B3','#6F8496'],['#6F8496','#4F6475'],'#52687A',1.5,steps=5)
    for s in(-1,1): F.line([line((s*45,y),(s*37,y)) for y in(14,22,30)],22,'#E4EDF499',2.4)
    F.top(rrect(0,-2,20,22,4),18,'#FFFFFF'); F.line(rrect(0,-2,20,22,4),18,'#9FB0BF',1.4)
    exit_tube(p,F,53,13,c=['#D5DFE8','#A3B5C5','#6F8496'],edge='#52687A')
@look('steel')
def _(p):
    A=Frame(p,112,190,20,1.0); N=Frame(p,232,104,0,1.0)
    tape(A,ell(0,0,68),[ell(0,0,44)]); tape(N,ell(0,0,64),[ell(0,0,36)])
    N.slab(ell(0,0,36),3,8,['#F7FBFE','#CBD8E3','#AEBECC'],CLEAR_S,CLEAR_E,1.4)
    # short tube: far side of the connector -> needle hub, over both pads and the hub's disc
    a=A.pt((0,-48),9); b=N.pt((0,-42),12)
    tube(p,curve(a,((a[0]+25,a[1]-58),(128,20),(184,20)),((220,20),(b[0],b[1]-30),b)),8.5)
    sleeve(p,A.pt((0,-36),9),A.pt((0,-51),9),16,12); sleeve(p,N.pt((0,-30),12),N.pt((0,-45),12),14,11.5)
    B=poly([(-40,-20),(-22,-40),(22,-40),(40,-20),(40,24),(24,44),(-24,44),(-40,24)],[14,12,12,14,14,12,12,14])
    A.slab(B,3,16,CLEAR,CLEAR_S,CLEAR_E,1.5); A.line(B.scale(.85),16,[(0,'#FFFFFFE0'),(.5,'#FFFFFF00'),(1,'#FFFFFF00')],3)
    A.slab(poly([(-12,-38),(12,-38),(12,42),(-12,42)],4),16,21,['#F6FAFD','#C2D0DC'],CLEAR_S,CLEAR_E,1.2)
    for s in(-1,1): A.line([line((s*39,y),(s*30,y)) for y in(-10,0,10)],16,'#6E829499',2.4); A.line(line((s*21,-24),(s*21,28)),16,'#6E8294AA',2.6)
    A.top(rrect(0,4,15,15,2),21,'#FFFFFF'); A.line(rrect(0,4,15,15,2),21,'#8FA1B1',1.1)
    exit_tube(p,A,44,8,w=8.5,c1=34,c2=(56,292),e=(6,292))
    # needle hub: lies across the disc, the needle goes down at its inner end
    N.slab(rrect(0,-7,18,56,8),8,16,['#FFFFFF','#B9C9D6'],CLEAR_S,CLEAR_E,1.4)
    N.line(line((0,-27),(0,11)),16,'#5F7486',4.4); N.line(line((-1,-26),(-1,9)),16,'#F4F8FB',1.5)

# ---------- inserter sets: the inserter stands behind, the set in front
def bell(p,cx,by,h,body,bodyS,edge,cap,capS,capE,tint=None,clip=None,k=1):
    """bell inserter, base centre (cx,by), drawn standing"""
    P=lambda x,y:(cx+x*k,by-y*k)
    base=ell(cx,by-6*k,60*k,22*k)
    for i in range(5,0,-1): p.fill(base.scale(1+.034*i).move(i,1.8*i),'#20242E0B')
    # wall: straight shoulders, flared foot
    r=47
    W=Out(P(-60,8),[(P(-59,34),P(-r-1,52),P(-r,78)),(P(-r+1,96),P(-r,h-14),P(-r-1,h)),(P(-r+2,h+15),P(r-2,h+15),P(r+1,h)),(P(r,h-14),P(r-1,96),P(r,78)),(P(r+1,52),P(59,34),P(60,8)),(P(58,-20),P(-58,-20),P(-60,8))])
    p.fill(W,body,0)
    if tint:
        H=h-tint; T=Out(P(-r,H),[(P(-r,H+9),P(-r,h-9),P(-r-1,h)),(P(-r+2,h+15),P(r-2,h+15),P(r+1,h)),(P(r,h-9),P(r,H+9),P(r,H)),(P(r-5,H-15),P(-r+5,H-15),P(-r,H))]); p.fill(T,bodyS,0)
    p.stroke(W,edge,1.6*k)
    p.stroke(curve(P(-37,h-18),(P(-37,120),P(-36,100),P(-37,82)),(P(-39,58),P(-49,40),P(-50,18))),'#FFFFFFC4',7*k)
    for x in(): p.stroke(curve(P(x,h-20),(P(x,110),P(x,96),P(x,80)),(P(x*1.05,56),P(x*1.25,36),P(x*1.3,8-x*.3))),edge+'55',2.2*k)
    # cap
    R=ell(cx,by-h*k,(r+1)*k,15*k); p.fill(R,['#FFFFFF66','#5F748655'],90); p.stroke(R,edge,1.4*k)
    q=38
    C=Out(P(-q,h),[(P(-q,h+8),P(-q+1,h+12),P(-q+1,h+20)),(P(-q+3,h+37),P(q-3,h+37),P(q-1,h+20)),(P(q-1,h+12),P(q,h+8),P(q,h)),(P(q-1,h-15),P(-q+1,h-15),P(-q,h))])
    p.fill(C,capS,0); p.stroke(C,capE,1.4*k)
    E=ell(cx,by-(h+21)*k,(q-1)*k,12.5*k); p.fill(E,cap,60); p.stroke(E,capE,1.3*k)
    p.fill(ell(cx,by-(h+20)*k,(q-11)*k,7.5*k),[(0,capE+'40'),(1,capE+'08')],90)
    if clip:   # the disconnect cover: the same part as the set's connector, clipped to the neck's near side
        G=Low(p,cx,by-h*k,-38,.80*k)
        G.slab(CONN.move(0,26),-4,15,clip[0],clip[1],clip[2],1.8,steps=6)
        for s in(-1,1): G.p.stroke([line(G.pt((s*49,y+26),13),G.pt((s*49,y+26),0)) for y in(6,14,22)],clip[2]+'B0',1.7*k)
        G.p.stroke([line(G.pt((x,74),12),G.pt((x,74),0)) for x in(-24,-12,12,24)],clip[2]+'70',1.5*k)
        G.line(line((-22,42),(22,42)),15,'#FFFFFFB0',5)
    # raised arrows down the side
    for i in range(4):
        y=h-38-i*17; x=20+(0 if y>76 else (76-y)*.10); p.fill(poly([P(x,y+5),P(x+9,y),P(x,y-5)],1.2),edge+'66')

class Low(Frame):
    """the same part seen almost from the side, like the standing inserter"""
    def pt(s,p,z=0):
        x,y=p[0]*s.k,p[1]*s.k; return s.cx+x*s.ca-y*s.sa, s.cy+(x*s.sa+y*s.ca)*.36-z*s.k*.85
CONN=poly([(-50,0),(-30,-4),(-14,6),(14,6),(30,-4),(50,0),(50,30),(34,48),(-34,48),(-50,30)],[7,7,7,7,7,7,14,14,14,14])

def turtle(p,F,T,shell,shellS,shellE,conn,connS,connE,two=False):
    """low all-in-one set: smooth pointed shell, toothed connector at its wide end"""
    tape(F,T,[ell(0,0,46,54)])
    B=Out((0,-54),[((22,-54),(44,-22),(46,8)),((47,34),(30,46),(0,46)),((-30,46),(-47,34),(-46,8)),((-44,-22),(-22,-54),(0,-54))])
    F.slab(B,3,20,shell,shellS,shellE,1.6)
    F.top(Out((0,-46),[((16,-46),(34,-18),(35,6)),((20,-4),(-20,-4),(-35,6)),((-34,-18),(-16,-46),(0,-46))]),20,['#FFFFFFD0','#FFFFFF20'])
    F.slab(CONN,4,23,conn,connS,connE,1.6,steps=5)
    for s in(-1,1): F.line([line((s*49,y),(s*38,y)) for y in(7,16,25)],23,connS[1]+'AA',2.6)
    F.line(line((-22,16),(22,16)),23,'#FFFFFF99',4)
    F.line(line((0,24),(0,46)),23,connS[1],5); F.line(line((0,24),(0,46)),23,'#FFFFFFCC',2)
def bell_scene(p,blue):
    if blue: bell(p,204,190,124,['#EDEBDD','#E3E2D6','#BCC1BF'],['#93B6DF','#A9C4E2','#6A92C4'],'#8797A3',['#6FB0F5','#2F78D8'],['#2F78D8','#1C56AE'],'#184A96',tint=46,clip=(['#C4E0FB','#7DB5EE','#4C8FDC'],['#5C9BE2','#2F6FC0'],'#2A66B4'))
    else: bell(p,204,190,124,['#E6EBF0','#CBD4DD','#97A6B4'],None,'#7C8D9C',['#FFFFFF','#EDE9DF'],['#F6F3EC','#CFCABF'],'#A9A395',clip=(['#FFFFFF','#DCE6EE','#B7C6D3'],['#C3D0DB','#8FA3B3'],'#7F93A5'))
    F=Frame(p,120,226,-68,.86)
    T=egg(168 if blue else 152,188 if blue else 166,2,.9)
    if blue: turtle(p,F,T,CLEAR,CLEAR_S,CLEAR_E,['#A9D2F8','#5A9DE6','#3575C6'],['#3A78C4','#1F4F93'],'#23569B')
    else: turtle(p,F,T,['#FFFFFF','#E3EBF2','#BECBD7'],CLEAR_S,CLEAR_E,['#E4ECF2','#A9BAC8','#7F93A5'],['#7F93A5','#566B7D'],'#5F7486')
    # the tube starts at the connector's middle and runs over the pad
    a=F.pt((0,57),12); tube(p,curve(a,((a[0]+42,a[1]+15),(258,262),(313,222))),8,fade=((252,252),(313,222)))
    sleeve(p,F.pt((0,47),13),F.pt((0,60),12),15,11.5,*((['#B9DAFA','#6FAEEB','#3575C6'],BLUE_E) if blue else (['#F4F9FD','#B7C6D3','#8FA3B3'],'#5F7486')))
@look('bell-clear')
def _(p): bell_scene(p,False)
@look('bell-blue')
def _(p): bell_scene(p,True)
@look('tower')
def _(p):
    V=['#B9A4EE','#8D72D6','#6B4FB8']; E='#543C9A'
    def cyl(cx,y0,y1,r0,r1,ry,c):   # y0 bottom
        o=Out((cx-r0,y0),[((cx-r0,y0+ry*1.3),(cx+r0,y0+ry*1.3),(cx+r0,y0)),((cx+r0,y0),(cx+r1,y1),(cx+r1,y1)),((cx+r1,y1-ry*1.2),(cx-r1,y1-ry*1.2),(cx-r1,y1)),((cx-r1,y1),(cx-r0,y0),(cx-r0,y0))]); p.fill(o,c,0); p.stroke(o,E,1.5)
        t=ell(cx,y1,r1,ry*.95); return t
    cx=210
    for i in range(5,0,-1): p.fill(ell(cx,186,48*(1+.034*i),17).move(i*.8,1.7*i),'#20242E0B')
    t=cyl(cx,180,140,46,46,15,['#C9B8F3','#9C84DE','#7458C0']); p.fill(t,['#D8CBF8','#A793E2']); p.stroke(t,E,1.3)
    t=cyl(cx,140,128,56,56,18,['#B9A4EE','#8468CE','#5F44AC']); p.fill(t,['#CDBDF5','#9C84DE']); p.stroke(t,E,1.3)
    t=cyl(cx,126,78,46,38,13,V); p.fill(t,['#CDBDF5','#9C84DE']); p.stroke(t,E,1.3)
    t=cyl(cx,78,28,33,29,10,['#A78FE6','#7A5DCB','#573DA4']); p.fill(t,['#C9B8F3','#8D72D6']); p.stroke(t,E,1.3)
    p.stroke([line((cx-22,70),(cx-19,36)),line((cx-33,120),(cx-28,90)),line((cx-36,176),(cx-36,154))],'#FFFFFF88',5)
    p.stroke([curve((cx-31+i*.6,70-i*9),((cx-18,76-i*9),(cx+18,76-i*9),(cx+31-i*.6,70-i*9))) for i in range(4)],'#4B348C55',2)
    F=Frame(p,104,226,-64,1.12)
    tape(F,ell(0,0,71),[ell(0,0,53)],step=10)
    LS=['#A79BD6','#6F5FB0']; LE='#6F5FB0'
    # round shell, ribbed where the fingers pinch its two arms
    C=smooth([((54+(1.8 if j%2 else -.8)*(1 if abs(math.sin(math.radians(j*7.5-12)))<.42 else 0))*math.cos(math.radians(j*7.5)),(54+(1.8 if j%2 else -.8)*(1 if abs(math.sin(math.radians(j*7.5-12)))<.42 else 0))*math.sin(math.radians(j*7.5))) for j in range(48)],t=.6)
    F.slab(C,3,15,['#E9E3FA','#C9BFEC','#A99DD8'],LS,LE,1.5)
    F.slab(ell(0,0,46),15,21,['#F8F5FF','#D9D1F2','#B3A7DE'],['#B9AEE0','#8475C4'],'#8677C6',1.2)
    F.line(ell(0,0,40),21,[(0,'#FFFFFFF0'),(.45,'#FFFFFF00'),(1,'#FFFFFF00')],3.5)
    # the arms: a slot down each side, open at the rim
    for s in(-1,1):
        F.line(curve((s*45,-14),((s*40,-17),(s*32,-18),(s*28,-16)),((s*25,-14),(s*25,-6),(s*25,2)),((s*25,12),(s*25,18),(s*24,24))),21,'#7565B6',3)
        F.line([line((s*47,y),(s*37,y-1)) for y in(-3,6,15)],20,'#7565B6B0',2.4)
    # eight-sided window: the base's post shows through
    O=poly([(19*math.cos(math.radians(22.5+45*j)),-5+19*math.sin(math.radians(22.5+45*j))) for j in range(8)],2)
    F.top(O,21,['#7F70BE','#A698D8','#CFC6EE']); F.line(O,21,LE,1.6)
    F.slab(ell(0,-4,9.5),14,20,['#FFFFFF','#DDD6F4'],['#B3A7DE','#8475C4'],LE,1.2)
    # tube from the collar on the connector's edge, over the rim of the pad
    a=F.pt((0,65),9); tube(p,curve(a,((a[0]+40,a[1]+16),(250,262),(313,224))),9,fade=((248,250),(313,224)))
    sleeve(p,F.pt((0,52),10),F.pt((0,67),9),18,13,['#F3EFFD','#CFC6EE','#A79BD6'],LE)

# ---------- the rest of the tubed ones
@look('spin')
def _(p):
    F=Frame(p,182,134,36,1.36)
    tape(F,ell(0,0,94),[ell(0,0,58)],top=['#F0D9BC','#E2C29C','#CDA77C'],side=['#BF986C','#96734C'],edge='#9A7850CC',dot='#9A785066')
    TC=('#2F4B6B','#6E93BD'); E='#56747A'
    # cap: smooth front and back, finger ribs on its two sides
    r=lambda i:56+(2 if i%2 else -.6)*(1 if abs(math.sin(i*math.pi/24))<.62 else .12)
    F.slab(smooth([(r(i)*math.cos(i*math.pi/24),r(i)*math.sin(i*math.pi/24)) for i in range(48)]),3,15,['#DDEAE8','#B4CBCB','#8AA6A9'],['#8AA6A9','#5C7A80'],E,1.5)
    F.slab(ell(0,0,45),15,25,['#EDF5F4','#BFD3D3','#95B0B3'],['#9BB5B8','#66858B'],'#668488',1.4)
    F.line(ell(0,0,38),25,[(0,'#FFFFFFE8'),(.5,'#FFFFFF00'),(1,'#FFFFFF00')],4)
    # channel from the hub to the rim: the tube lies in it and turns with the cap
    g=[F.pt(q,z) for q,z in(((-8,6),25),((8,6),25),((8,45),25),((8,46),15),((8,57),15),((8,57),5),((-8,57),5),((-8,57),15),((-8,46),15),((-8,45),25))]
    G=poly(g,1.2); p.fill(G,['#6C8A90','#89A6AA','#5C7A80'],120); p.stroke(G,E,1.3)
    a=F.pt((0,14),19); m=F.pt((0,58),9); d=(m[0]-a[0],m[1]-a[1])
    o=curve(a,((a[0]+d[0]/3,a[1]+d[1]/3),(a[0]+d[0]*2/3,a[1]+d[1]*2/3),m),((m[0]+d[0]*.62,m[1]+d[1]*.62),(78,296),(4,300)))
    tube(p,o,11,TC,fade=((80,280),(8,300)))
    # clear sleeve that holds the tube at the hub
    sleeve(p,F.pt((0,8),24),F.pt((0,32),21),19,16,['#FFFFFFD8','#DCE9E8B8','#9BB5B8C8'],E)
    F.slab(ell(0,-2,17),25,30,['#F4F9F8','#A9C2C4'],['#8AA6A9','#5C7A80'],E,1.4); F.top(ell(0,-2,8),30,['#5C7A80','#8AA6A9'])
def tabbed(r,w,y,q=9):
    """round pad with a pull tab at the bottom: half width w, down to y"""
    a0=math.asin((w+q)/r)+math.pi/2; a1=2*math.pi+math.pi/2-math.asin((w+q)/r); n=4; h=(a1-a0)/n; k=4/3*math.tan(h/4)
    P=lambda a:(r*math.cos(a),r*math.sin(a)); s=P(a0); g=[]
    for i in range(n):
        a,b=a0+h*i,a0+h*(i+1); (ax,ay),(bx,by)=P(a),P(b); g.append(((ax-k*ay,ay+k*ax),(bx+k*by,by-k*bx),(bx,by)))
    e=s[1]; c=lambda p,m,z:((p[0]+(m[0]-p[0])*.6,p[1]+(m[1]-p[1])*.6),(z[0]+(m[0]-z[0])*.6,z[1]+(m[1]-z[1])*.6),z)
    l=lambda p,z:((p[0]+(z[0]-p[0])/3,p[1]+(z[1]-p[1])/3),(p[0]+(z[0]-p[0])*2/3,p[1]+(z[1]-p[1])*2/3),z)
    g+=[c((w+q,e),(w,e+4),(w,e+q+3)),l((w,e+q+3),(w,y-11)),c((w,y-11),(w,y),(w-11,y)),l((w-11,y),(-w+11,y)),c((-w+11,y),(-w,y),(-w,y-11)),l((-w,y-11),(-w,e+q+3)),c((-w,e+q+3),(-w,e+4),s)]
    return Out(s,g)
@look('steel-tail')
def _(p):
    N=Frame(p,206,108,0,1.12)
    tape(N,tabbed(76,24,95),[ell(0,0,38),rrect(0,46,22,60,4)],step=12)
    N.slab(ell(0,0,37),3,9,['#F7FBFE','#CBD8E3','#AEBECC'],CLEAR_S,CLEAR_E,1.4)
    # the needle's pipe: from the disc's middle, over the disc and the pad, to the tail
    H=rrect(0,22,18,76,8); N.side(H,3,9,['#8FA1B166','#6F849666']); N.slab(H,9,17,['#FFFFFF','#B9C9D6'],CLEAR_S,CLEAR_E,1.4)
    N.line(line((0,-9),(0,50)),17,'#5F7486',4.6); N.line(line((-1,-8),(-1,48)),17,'#F4F8FB',1.6)
    # tail to a click connector, then the long tube
    C=Frame(p,128,246,20,1.0); R=C.pt((51,0),11); L=C.pt((-52,0),11)
    a=N.pt((0,68),11)
    tube(p,curve(a,((a[0]+3,a[1]+42),(R[0]+34,R[1]+12),R)),8.5)
    tube(p,curve(L,((L[0]-32,L[1]-11),(52,296),(5,296))),8.5,fade=((52,276),(9,296)))
    sleeve(p,N.pt((0,59),13),N.pt((0,71),11),15,11.5)
    C.shadow(rrect(0,0,84,40,10),2,6)
    sleeve(p,C.pt((-33,0),11),C.pt((-54,0),11),17,11.5); sleeve(p,C.pt((33,0),11),C.pt((53,0),11),17,11.5,['#FFFFFF','#CFDBE5','#AEBECC'])
    C.slab(rrect(20,0,34,34,7),4,17,['#FFFFFF','#E2EAF1','#BECBD7'],CLEAR_S,CLEAR_E,1.4)
    # the half with the needle: its two arms click over the other half
    J=poly([(-34,-14),(-26,-20),(20,-21),(26,-17),(22,-12),(2,-11),(2,11),(22,12),(26,17),(20,21),(-26,20),(-34,14)],[6,6,4,3,4,4,4,4,3,4,6,6])
    C.slab(J,4,20,CLEAR,CLEAR_S,CLEAR_E,1.5,steps=5)
    C.line([line((x,s*20),(x,s*14.5)) for x in(-18,-9,0,9) for s in(-1,1)],20,'#6E829499',2.2); C.line(line((-26,0),(-4,0)),20,'#6E8294',4); C.line(line((-26,0),(-4,0)),20,'#FFFFFFD0',1.6)
@look('clip')
def _(p):
    F=Frame(p,178,134,52,1.38)
    tape(F,ell(0,-4,74,94),[rrect(0,0,46,92,16)])
    # bridge housing
    B=poly([(-17,-50),(17,-50),(25,-8),(25,32),(-25,32),(-25,-8)],[14,14,12,8,8,12])
    F.slab(B,3,17,CLEAR,CLEAR_S,CLEAR_E,1.5); F.line(B.scale(.8),17,[(0,'#FFFFFFE0'),(.5,'#FFFFFF00'),(1,'#FFFFFF00')],3)
    F.slab(ell(0,-24,11),17,22,['#FFFFFF','#C2D0DC'],CLEAR_S,CLEAR_E,1.3); F.top(ell(0,-24,4.5),22,'#8FA1B1')
    C=poly([(-20,4),(-30,14),(-31,62),(-18,84),(18,84),(31,62),(30,14),(20,4),(14,24),(-14,24)],[6,9,14,16,16,14,9,6,6,6])
    F.slab(C,5,21,['#FFFFFF','#DCE6EE','#B4C4D1'],CLEAR_S,CLEAR_E,1.5,steps=5)
    for s in(-1,1): F.line([line((s*30,y),(s*21,y)) for y in(30,40,50,60)],21,'#6E829499',2.4)
    F.line(line((0,42),(0,80)),21,'#8FA1B1',5); F.line(line((0,42),(0,80)),21,'#FFFFFFD0',2)
    exit_tube(p,F,84,10,c=['#FFFFFF','#DCE6EE','#B4C4D1'],c1=44,c2=(50,296),e=(4,300))

def mobi(F,x,y,w,h,z0,z1,tubeless=False):
    """small black pump, clear cartridge top right"""
    B=rrect(x,y,w,h,13)
    F.slab(B,z0,z1,['#4D5560','#2B3139','#171B20'],['#454D57','#262B32'],'#5B6570',1.4)
    F.line(B.scale(.93),z1,[(0,'#FFFFFF77'),(.4,'#FFFFFF10'),(1,'#FFFFFF00')],2)
    cw,ch=w*.46,h*.42; cx,cy=x+w/2-cw/2-3,y-h/2+ch/2+3
    C=rrect(cx,cy,cw,ch,[4,11,4,5]); F.top(C,z1,['#EAF1F7','#B9C7D3','#8C9DAC']); F.line(C,z1,'#5F7486',1.3)
    F.top(rrect(cx,cy+ch*.28,cw*.82,ch*.2,2),z1,'#2A2F37'); F.line([line((cx-cw*.36,cy-ch*.28+i*ch*.15),(cx-cw*.02,cy-ch*.28+i*ch*.15)) for i in range(3)],z1,'#5F7486AA',1.8)
    F.line(line((cx-cw*.3,cy-ch*.4),(cx+cw*.28,cy-ch*.4)),z1,'#FFFFFFCC',2.4)
    return cx,y-h/2
@look('short-tube')
def _(p):
    W=118; H_=158
    M=Frame(p,240,216,0,1.0); M.shadow(rrect(0,0,W,H_,14),4,11)
    cx,ty=mobi(M,0,0,W,H_,0,22)
    F=Frame(p,78,82,-16,.66)
    T=egg(176,192,-6); B=arch(90,108,-62); tape(F,T,[B.scale(1.02)])
    # the set's tube ends in a twist connector on the cartridge's own short stub
    z=12; n=M.pt((cx,ty-52),z); a=F.pt((0,66),8); d=(math.sin(math.radians(16)),math.cos(math.radians(16))*K)
    tube(p,curve(a,((a[0]+d[0]*62,a[1]+d[1]*62),(98,218),(121,218)),((150,218),(n[0]-82,42),(n[0]-33,42)),((n[0]-8,42),(n[0],n[1]-26),n)),7.5)
    tube(p,line(M.pt((cx,ty-20),z),M.pt((cx,ty-4),z)),7.5)
    sleeve(p,M.pt((cx,ty-40),z),M.pt((cx,ty-55),z),14,10.5)
    M.slab(rrect(cx,ty-30,21,24,4),5,18,CLEAR,CLEAR_S,CLEAR_E,1.4); M.line([line((cx-6+6*i,ty-37),(cx-6+6*i,ty-23)) for i in range(3)],18,'#6E829488',1.8)
    sleeve(p,M.pt((cx,ty+2),z),M.pt((cx,ty-11),z),19,11)
    mobi(M,0,0,W,H_,0,22)
    F.slab(B,3,17,CLEAR,CLEAR_S,CLEAR_E,1.9); F.line(B.scale(.86),17,[(0,'#FFFFFFE0'),(.5,'#FFFFFF00'),(1,'#FFFFFF00')],3.5)
    G=poly([(-47,6),(-15,6),(-10,12),(10,12),(15,6),(47,6),(48,38),(40,53),(-40,53),(-48,38)],[5,4,3,3,4,5,8,12,12,8])
    F.slab(G,5,23,['#C3CFDA','#93A6B7','#71879A'],['#6F8496','#4F6475'],'#52687A',1.9,steps=5)
    for s in(-1,1): F.line([line((s*x,18),(s*x,44)) for x in(18,26,34,42)],23,'#EDF3F788',3)
    F.slab(ell(0,-16,15),17,23,['#FFFFFF','#C7D5E0'],CLEAR_S,CLEAR_E,1.5); F.top(ell(0,-16,6.5),23,'#8FA1B1')
    sleeve(p,F.pt((0,52),13),F.pt((0,70),10),13.5,10.5,['#D5DFE8','#A3B5C5','#6F8496'],'#52687A')

# ---------- worn on the skin, no tube
@look('pod')          # 52 x 39 x 14.5 mm: the end is a shield's, with the small window in it; the pad narrows the same way
def _(p):
    F=Frame(p,160,160,14,1.22)
    T=poly([(-80,-104),(80,-104),(88,-30),(56,104),(-56,104),(-88,-30)],[50,50,90,56,56,90]); tape(F,T,[rrect(0,0,122,160,[16,16,52,52])],step=12)
    P=Out((-40,-76),[((-13,-79),(13,-79),(40,-76)),((52,-75),(58,-69),(58,-56)),((59,-20),(59,10),(58,34)),((57,60),(36,78),(0,78)),((-36,78),(-57,60),(-58,34)),((-59,10),(-59,-20),(-58,-56)),((-58,-69),(-52,-75),(-40,-76))])
    body(F,P,3,24,38,inset=.12,n=7,hi=3.6,lip=False)
    for s in(-1,1): F.p.dots([F.pt((s*71,-4),3)],'#8F877C',5)
    F.top(Out((-19,71),[((-9,62),(9,62),(19,71)),((9,76),(-9,76),(-19,71))]),27,['#6D7C8B','#B9C7D3']); F.line(curve((-20,71),((-9,61),(9,61),(20,71))),28,'#8795A3',2)
@look('patch-small')  # 40.5 x 31.5 x 11.5 mm: grey-blue body, white cap across a third, straight seam, the cap's hook over it
def _(p):
    F=Frame(p,160,164,-14,1.28)
    T=rrect(0,0,158,192,52); tape(F,T,[rrect(0,0,114,146,26)],step=12)
    F.slab(Out((-20,-66),[((-16,-84),(16,-84),(20,-66)),((7,-66),(-7,-66),(-20,-66))]),4,12,['#CDBFF2','#9F8CD6'],['#9C8CCB','#7462AE'],'#7F6DB8',1.2)
    B=rrect(0,0,112,144,[26,26,30,30]); G=(['#DDE3E8','#BCC6CE','#98A5B0'],['#AAB5BF','#6D7A87'],'#75828F')
    body(F,B,3,20,34,*G,inset=.10,n=6,lip=False)
    z=34; s=.9
    H=Out((-50.4,-22),[((-50.4,-30),(-50.4,-36),(-50.4,-41)),((-50.4,-56),(-40,-64.8),(-27,-64.8)),((-9,-64.8),(9,-64.8),(27,-64.8)),((40,-64.8),(50.4,-56),(50.4,-41)),((50.4,-36),(50.4,-30),(50.4,-22)),((17,-22),(-17,-22),(-50.4,-22))])
    F.top(H,z,['#FFFFFF','#F6F8FA','#E3E8EE']); F.line(line((-50,-22),(50,-22)),z,'#75828F',1.8); F.line(curve((-46,-40),((-44,-54),(-36,-60),(-24,-60.5)),((-8,-60.5),(0,-60.5),(8,-60.5))),z,'#FFFFFF',3)
    p.fill(poly([F.pt((-55,-28),24),F.pt((-55,-46),24),F.pt((-55,-46),9),F.pt((-55,-28),9)],2),'#FFFFFF55')
    F.top(rrect(0,-4,31,42,4),z,['#9AA7B2','#B5C0C9']); F.line(rrect(0,-4,31,42,4),z,'#75828F',1.2)
    F.slab(rrect(0,-27,40,18,6),z,z+3,['#FFFFFF','#E3E8EE'],SNOW_S,'#8795A3',1.3); F.slab(rrect(0,-8,21,26,[3,3,7,7]),z,z+3,['#DDE3E8','#AEB9C3'],G[1],'#75828F',1.3); F.top(rrect(0,-28,14,5,2.5),z+3,'#4A5661')
@look('patch-smooth') # CareLevo, Accu-Chek Solo, MEDISAFE WITH, Pivot: a plain white brick with one small round mark
def _(p):
    F=Frame(p,160,166,-16,1.22)
    tape(F,rrect(0,0,158,212,46),[rrect(0,0,112,166,28)],step=12)
    B=rrect(0,0,108,162,28); F.slab(B.scale(.985),3,11,['#8795A3','#5F6C77'],['#75828F','#4A5661'],'#4A5661',1.2); body(F,B,12,26,38,inset=.12,n=7,hi=3.8,lip=False)
    F.line(ell(0,-26,14),38,'#A3AFBC',2); F.top(ell(0,-26,6.5),38,['#75828F','#C3CCD5']); F.line(ell(0,-26,6.5),38,'#75828F',1.2)
@look('patch-ribs')   # Beta Bionics Mint: sand-coloured, ribs in the middle, a clear strip near one end
def _(p):
    F=Frame(p,160,166,16,1.20)
    tape(F,poly([(-80,-104),(80,-104),(80,98),(24,104),(18,118),(-18,118),(-24,104),(-80,98)],[44,44,44,6,8,8,6,44]),[rrect(0,-3,120,164,28)],step=12)
    B=rrect(0,-3,116,160,30); body(F,B,3,24,40,['#F1EADF','#DCD2C4','#BBAF9E'],['#C9BDAC','#8A7D6B'],'#8E8170',inset=.12,n=7,hi=3.4,lip=False)
    z=40; W=rrect(0,-50,96,15,5); F.top(W,z,['#E9EEF2','#9DABB7']); F.line(W,z,'#6F7F8C',1.4); F.top(rrect(-20,-50,40,9,2),z,'#5F6C77AA')
    F.line(line((-50,22),(50,22)),z,'#A89B89',1.8)
    F.line([curve((x,-22),((x-3,-12),(x-3,-4),(x,6))) for x in range(-20,21,8)],z,'#8E8170',2.6)
@look('patch-button')
def _(p):
    F=Frame(p,160,172,10,1.2)
    T=rrect(0,0,170,218,58); tape(F,T,[rrect(0,0,122,162,30)],step=11)
    F.slab(poly([(8,-100),(50,-100),(50,-70),(8,-70)],[7,7,4,4]),6,22,BLUE,BLUE_S,BLUE_E,1.4); F.line([line((20,-97),(20,-82)),line((38,-97),(38,-82))],22,'#BFDDFACC',3)
    B=rrect(0,4,120,160,[26,40,26,30])
    F.slab(B,3,32,['#D8DCE8','#B9BFD0','#989FB5'],['#9AA1B6','#646C83'],'#6C748B',1.5)
    F.line(B.scale(.93),32,[(0,'#FFFFFFD0'),(.35,'#FFFFFF10'),(1,'#FFFFFF00')],3.5)
    F.line(curve((60,-14),((40,-14),(28,-14),(18,-14)),((6,-14),(4,-8),(4,4)),((4,40),(8,66),(22,84))),32,'#6C748B',2.4)
    F.line(curve((60,-11),((40,-11),(28,-11),(20,-11)),((9,-11),(7,-6),(7,5)),((7,38),(11,64),(25,82))),32,'#FFFFFF66',1.6)
    F.slab(ell(34,-46,24),32,36,['#CDD2E0','#ABB2C6'],['#8A92A8','#6C748B'],'#6C748B',1.4); F.line(ell(34,-46,18),36,[(0,'#FFFFFFBB'),(.5,'#FFFFFF00'),(1,'#FFFFFF00')],2.4)
    F.top(ell(-22,6,3),32,'#6C748B')
@look('patch-cartridge')
def _(p):
    F=Frame(p,160,174,-10,1.18)
    T=rrect(0,0,174,218,50); tape(F,T,[rrect(0,0,132,178,22)],step=11.5)
    # clear carrier: taller than the pump, its release bar on top
    R=poly([(-44,-92),(44,-92),(62,-70),(62,84),(-62,84),(-62,-70)],[16,16,14,16,16,14])
    F.slab(R,3,24,['#FFFFFF','#D9E4EC','#AFC0CE'],CLEAR_S,CLEAR_E,1.5); F.line(R.scale(.95),24,[(0,'#FFFFFFEE'),(.35,'#FFFFFF10'),(1,'#FFFFFF00')],3)
    F.slab(rrect(0,-77,70,18,6),24,31,['#4D5560','#22272E'],['#2B3139','#14181D'],'#14181D',1.2)
    F.line([smooth([(x-2.5,-82),(x+2.5,-77),(x-2.5,-72)],False,.1) for x in(-24,-12,0,12,24)],31,'#8A95A1',2)
    B=rrect(0,10,112,140,[5,5,15,15])
    F.slab(B,16,36,['#4D5560','#2B3139','#171B20'],['#343B44','#1B2026'],'#14181D',1.4)
    F.line(B.scale(.94),36,[(0,'#FFFFFF77'),(.4,'#FFFFFF10'),(1,'#FFFFFF00')],2)
    C=rrect(19,-21,70,72,[3,5,3,3]); F.top(C,36,['#F0F5F9','#C3D0DB','#95A6B5']); F.line(C,36,'#5F7486',1.3)
    Q=rrect(31,-21,38,60,6); F.top(Q,36,['#FFFFFFCC','#D7E2EBCC']); F.line(Q,36,'#6F8496AA',1.4)
    F.top(rrect(31,-2,32,20,3),36,['#8FC3F3','#4C92DF']); F.top(rrect(31,10,34,6,2),36,'#2B3139')
    F.line([line((14,-46+i*8),(14+(13 if i%2==0 else 8),-46+i*8)) for i in range(5)],36,'#4F6475',1.8)
    F.line(line((-8,-50),(-8,8)),36,'#FFFFFFAA',3)
@look('patch-tube')
def _(p):
    O=['#FFB07A','#EE6C2B','#C04A12']
    P=Frame(p,230,158,9,1.22); B=poly([(-50,-72),(50,-72),(50,72),(-50,72)],[30,18,16,16])
    F=Frame(p,76,206,195,1.02)
    P.shadow(B,4,11)
    tape(F,ell(0,0,62),[rrect(0,0,70,72,14)],step=11)
    # tube: out of the connector, over the pad, into the groove in the pump's side near its top corner
    a=F.pt((0,24),8); n=P.pt((-30,-47),4)
    tube(p,curve(a,((a[0]+14,a[1]-44),(n[0]-92,n[1]-12),n)),7.5)
    # white back plate, then the metal cover
    P.slab(B,0,7,['#FFFFFF','#E3E8EE'],['#E9EDF2','#A9B5C2'],'#9AA7B5',1.2); P.line(B,0,'#8FA1B1',1.2)
    P.side(B,1,7,['#F1F4F7','#B4C0CC'])
    P.slab(B,7,29,O,['#C9561C','#8A3208'],'#8F360B',1.5)
    P.line(B.scale(.91),29,[(0,'#FFFFFFB0'),(.4,'#FFFFFF10'),(1,'#FFFFFF00')],3.5)
    for x in range(-36,38,9): P.line(line((x,-58),(x,58)),29,'#FFFFFF0E',4)
    # connector pressed into the cap: grooves at the tube's end, a tongue at the other
    C=poly([(-32,-27),(-12,-28),(-10,-39),(10,-39),(12,-28),(32,-27),(34,0),(29,13),(31,31),(-31,31),(-29,13),(-34,0)],[8,4,4,4,4,8,8,8,6,6,8,8])
    F.slab(C,3,18,CLEAR,CLEAR_S,CLEAR_E,1.6,steps=5); F.line(C.scale(.84),18,[(0,'#FFFFFFE0'),(.5,'#FFFFFF00'),(1,'#FFFFFF00')],2.6)
    F.slab(poly([(-9,-37),(9,-37),(6,29),(-6,29)],3),18,21,['#FFFFFF','#E3ECF3','#B9C9D6'],CLEAR_S,CLEAR_E,1.2)
    F.line([line((s*x,6),(s*x,27)) for s in(-1,1) for x in(13,22)],18,'#6E8294A0',2.6); F.line([line((s*32,-5),(s*11,-5)) for s in(-1,1)],18,'#6E829488',1.6)
@look('patch-window')
def _(p):
    F=Frame(p,160,172,16,1.18)
    T=rrect(0,0,166,212,44); tape(F,T,[rrect(0,0,116,160,24)],step=11.5)
    B=rrect(0,0,116,160,24)
    F.slab(B,3,32,['#FFFFFF','#F1F4F7','#D6DDE5'],['#D8DFE7','#9AA7B5'],'#A0ACB9',1.5)
    F.line(line((-58,18),(58,18)),32,'#A9B4C0',2); F.line(line((-57,20.5),(57,20.5)),32,'#FFFFFF',1.6)
    R=rrect(27,-28,40,76,7); F.top(R,32,['#E4EEF6','#B4C6D5']); F.line(R,32,'#6F8496',1.6)
    F.top(rrect(27,-4,32,24,4),32,['#8FC3F3','#4C92DF']); F.top(rrect(27,9,34,6,2),32,'#3A4653')
    F.line([line((12,-58+i*9),(12+(14 if i%2==0 else 8),-58+i*9)) for i in range(6)],32,'#4F6475',2)
    F.top(rrect(-26,-28,44,76,8),32,['#EAEEF2','#D3DAE2']); F.line(rrect(-26,-28,44,76,8),32,'#BAC4CF',1.3)
    F.line([line((-14,40),(14,40)),line((-9,48),(9,48)),line((-4,56),(4,56))],32,'#B4BFCA',3)
