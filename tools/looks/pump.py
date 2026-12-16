# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
"""Insulin pumps, drawn with kit.py: ours, never a maker's picture (#315). Those worn on the skin are the infusion sets'
drawings (set.py: one thing, one picture); contracts/pump/pumps.json says which pump has which."""
from kit import *
LOOKS={}
def look(id):
    def w(fn): LOOKS[id]=fn; return fn
    return w
def mix(a,b,t): return '#'+''.join('%02X'%round(int(a[i:i+2],16)*(1-t)+int(b[i:i+2],16)*t) for i in(1,3,5))
# ---- materials
BLACK=['#5F6A76','#363F49','#20262D']; BLACK_S=['#5B6672','#2B323A']; BLACK_E='#909BA8'        # the sets' black, lighter at its edges: still seen on a dark page at 24 dp
SNOW=['#FFFFFF','#F6F8FA','#DFE5EB']; SNOW_S=['#D3DAE2','#98A5B3']; SNOW_E='#A3AFBC'            # as the sensors'
GREY=['#C9CFD6','#9AA3AD','#707A85']; GREY_S=['#7E8893','#454D57']; GREY_E='#4A535D'
GLASS=['#39424D','#1A1F26','#0E1115']; GLASS_E='#6B7683'
LCD=['#DCE5DF','#BCC9C0','#9AA9A0']; LCD_E='#6F7C76'
HI=[(0,'#FFFFFF88'),(.4,'#FFFFFF10'),(1,'#FFFFFF00')]; HIW=[(0,'#FFFFFFF0'),(.42,'#FFFFFF10'),(1,'#FFFFFF00')]
# ---- parts
def body(F,o,z0,zs,z1,top=SNOW,side=SNOW_S,edge=SNOW_E,inset=.09,n=5,w=1.5,hi=3.2,rim=HIW):
    """the sensors' body(): straight wall z0..zs, then a shoulder rounding over to the flat top at z1"""
    F.slab(o,z0,zs,[mix(top[0],side[0],.2),mix(top[1],side[0],.62),mix(top[-1],side[1],.30)],side,edge,w)
    for i in range(1,n):
        t=i/n; a=math.pi/2*t
        F.top(o.scale(1-inset*(1-math.cos(a))),zs+(z1-zs)*math.sin(a),[mix(top[0],side[0],.2*(1-t)),mix(top[1],side[0],.62*(1-t)),mix(top[-1],side[1],.30*(1-t))])
    T=o.scale(1-inset); F.top(T,z1,top)
    if hi: F.line(T.scale(.985),z1,rim,hi)
    return T
def glass(F,x,y,w,h,r,z,c=GLASS,e=GLASS_E,sheen=True,lw=1.5):
    """a plain screen: one diagonal sheen across its corner, nothing on it"""
    F.top(rrect(x,y,w,h,r),z,c)
    if sheen:
        a=x-w/2+2; b=y-h/2+2; s=min(w,h)
        F.top(poly([(a,b),(a+s*.62,b),(a,b+s*.62)],[max(r-2,1),1,1]),z,'#FFFFFF1C')
    F.line(rrect(x,y,w,h,r),z,e,lw)
def key(F,x,y,r,z,c,e,ry=None,w=1.3):
    F.slab(ell(x,y,r,ry or r),z,z+2.5,c,[c[-1],mix(c[-1],'#000000',.35)],e,w)
TUBE=('#7F93A5','#E4EDF4')
def lead(p,a,*segs,w=8.5,c=TUBE,k=.45):
    """the pump's own end of the tube, in the picture's units: from a through segs, fading out"""
    o=curve(a,*segs); q=o.pts(20); n=len(q)-1
    tube(p,o,w,c,fade=(q[int(n*k)],q[-1]))
def over(p,a,x=264,y=150,top=30):
    """up out of the pump, over, and down its right side"""
    lead(p,a,((a[0]-2,a[1]-22),(a[0]+20,top),(a[0]+(x-a[0])*.50,top)),((x-14,top),(x,top+34),(x,y)),k=.55)
def plug(F,x,y,z,w=17,h=22,ring=True):
    """the clear connector on the pump: local x, its top at y, pointing up"""
    F.slab(rrect(x,y+h/2,w,h,w*.28),z-8,z+7,CLEAR,CLEAR_S,CLEAR_E,1.4)
    if ring: F.line([line((x-w*.28+i*w*.28,y+4),(x-w*.28+i*w*.28,y+h-5)) for i in range(3)],z+7,'#6E829488',1.6)

# ---------- MiniMed
@look('minimed')      # 96.8 x 53.6 x 24.9 mm: collar and tube at the top left, sloping shoulder, screen over a four-way pad
def _(p):
    F=Frame(p,134,194,-7,1.22)
    B=poly([(-55,-78),(6,-78),(18,-66),(45,-66),(55,-54),(55,90),(44,98),(-44,98),(-55,90)],[10,8,12,14,12,14,10,10,14])
    F.shadow(B,4,11); x=-24
    over(p,F.pt((x,-112),22),270,150)
    F.slab(rrect(x,-102,27,34,13),14,30,CLEAR,CLEAR_S,CLEAR_E,1.4); F.slab(rrect(x,-103,8,26,3.5),24,32,['#FFFFFF','#C3D0DB'],CLEAR_S,CLEAR_E,1)
    F.slab(rrect(x,-82,54,20,5),8,36,BLACK,BLACK_S,BLACK_E,1.4); F.line([line((x-20+i*8,-88),(x-20+i*8,-79)) for i in range(6)],36,'#8A95A188',2)
    body(F,B,0,30,40,BLACK,BLACK_S,BLACK_E,inset=.06,n=4,hi=2.6,rim=HI)
    z=40
    F.top(rrect(0,49,88,78,8),z,['#4A535E','#343C46','#262C34'])
    glass(F,0,-25,88,68,5,z)
    F.slab(rrect(0,0,37,37,10).rot(45).move(0,49),z,z+2.5,['#2F363F','#161A1F'],BLACK_S,'#7C8894',1.6)
    key(F,0,49,10.5,z+2.5,['#FFFFFF','#CFD6DD'],'#7C8894')
    for s in(-1,1): key(F,s*35,27,6.5,z,['#2F363F','#161A1F'],'#7C8894',8)
@look('flex')         # 96.5 x 25.4 x 35.6 mm: slim white bar, grey panel with a long button, a round one and the speaker; no screen
def _(p):
    F=Frame(p,132,194,12,1.20)
    B=poly([(-27,-92),(27,-92),(31,-60),(31,96),(-31,96),(-31,-60)],[20,20,60,14,14,60])
    F.shadow(B,4,12)
    over(p,F.pt((0,-112),34),262,150,28)
    plug(F,0,-110,34,17,24)
    body(F,B,0,48,62,inset=.12,n=6)
    z=62
    F.line(line((-27,76),(27,76)),z-2,'#A3AFBC',1.8)
    P=rrect(0,-6,37,146,18); F.top(P,z,['#D3D8DD','#B5BDC5','#9AA4AE']); F.line(P,z,'#818C97',1.5)
    Q=rrect(0,-54,23,38,11.5); F.slab(Q,z,z+2,['#E3E7EA','#B9C1C9'],['#A5AEB8','#7E8893'],'#75808B',1.3); F.line(line((0,-64),(0,-45)),z+2,'#FFFFFF',4.5)
    key(F,0,15,10,z,['#E3E7EA','#B9C1C9'],'#75808B'); F.top(ell(0,15,2.4),z+2.5,'#4A535D')
    F.line(ell(0,50,9),z,'#818C9788',1.2); F.p.dots([F.pt((x*4.2,50+y*4.2),z) for x in(-1,0,1) for y in(-1,0,1)],'#75808B',2.4)

# ---------- Tandem
@look('tslim')        # 79.5 x 50.8 x 15.2 mm, worn wide: black glass in a silver rim, screen to the left, one button to the right
def _(p):
    F=Frame(p,146,158,-7,1.30)
    B=rrect(0,0,176,112,19); F.shadow(B,4,11)
    a=F.pt((86,30),10); lead(p,a,((a[0]+34,a[1]-6),(300,186),(294,220)),((290,246),(262,262),(228,268)),k=.55)
    F.slab(rrect(87,29,12,18,4),2,18,CLEAR,CLEAR_S,CLEAR_E,1.3)
    F.slab(B,0,26,['#F4F6F8','#AEB8C2','#7E8A96'],BLACK_S,BLACK_E,1.4)
    G=rrect(0,0,167,103,15); F.top(G,26,['#3A424C','#1B2026','#101317'])
    F.line(G.scale(.975),26,HI,2.4)
    glass(F,-22,0,104,78,3,26,['#56616D','#39424D','#2A3038'],'#75818D')
    F.top(rrect(58,-2,27,18,5),26,['#A9B3BD','#7C8792']); F.line(rrect(58,-2,27,18,5),26,'#C3CCD5',1.2)
@look('mobi')         # 51.3 x 37.3 x 14.2 mm: the sets' small black pump (sets/draw/looks.py mobi()), larger; no screen
def _(p):
    F=Frame(p,134,202,-7,1.28); w,h=122,166; z1=26
    B=rrect(0,0,w,h,13); F.shadow(B,4,11)
    cw,ch=w*.46,h*.42; cx,cy=w/2-cw/2-3,-h/2+ch/2+3
    over(p,F.pt((cx,-117),13),274,158,30)
    F.slab(rrect(cx,-104,21,26,4),5,20,CLEAR,CLEAR_S,CLEAR_E,1.4); F.line([line((cx-6+6*i,-112),(cx-6+6*i,-97)) for i in range(3)],20,'#6E829488',1.8)
    F.slab(poly([(cx-5,-92),(cx+5,-92),(cx+11,-80),(cx-11,-80)],2),6,18,CLEAR,CLEAR_S,CLEAR_E,1.3)
    F.slab(B,0,z1,BLACK,BLACK_S,BLACK_E,1.4); F.line(B.scale(.93),z1,HI,2.4)
    C=rrect(cx,cy,cw,ch,[4,11,4,5]); F.top(C,z1,['#EAF1F7','#B9C7D3','#8C9DAC']); F.line(C,z1,'#5F7486',1.3)
    F.top(rrect(cx,cy+ch*.28,cw*.82,ch*.2,2),z1,'#2A2F37'); F.line([line((cx-cw*.36,cy-ch*.28+i*ch*.15),(cx-cw*.02,cy-ch*.28+i*ch*.15)) for i in range(3)],z1,'#5F7486AA',1.8)
    F.line(line((cx-cw*.3,cy-ch*.4),(cx+cw*.28,cy-ch*.4)),z1,'#FFFFFFCC',2.4)
    F.top(rrect(cx-cw/2-9,cy+2,13,ch-6,2),z1,'#FFFFFF1C'); F.line(line((cx-cw/2-16,cy+ch/2+8),(w/2-2,cy+ch/2+8)),z1,'#6B768388',1.5)

# ---------- mylife
@look('ypsopump')     # 78 x 46 x 16 mm: black, clear cap at the top left whose blue tube leaves sideways, white window in the left edge
def _(p):
    F=Frame(p,130,190,-6,1.36)
    w,h=98,166; B=rrect(0,0,w,h,7); F.shadow(B,4,11)
    a=F.pt((10,-97),16); lead(p,a,((a[0]+70,a[1]+2),(276,70),(276,124)),((276,146),(272,164),(262,180)),c=('#4F6C98','#A5C0E2'),k=.55)
    F.slab(rrect(-20,-93,54,24,[6,6,3,3]),4,25,['#FFFFFF','#DDE5EC','#B5C2CE'],CLEAR_S,CLEAR_E,1.4); F.line(line((-41,-99),(1,-99)),25,'#FFFFFF',2.6); F.slab(rrect(8,-97,11,12,3),8,22,CLEAR,CLEAR_S,CLEAR_E,1.1)
    F.slab(B,0,28,BLACK,BLACK_S,BLACK_E,1.4); F.line(B.scale(.965),28,HI,2.4)
    F.line(line((-48,62),(48,62)),28,'#6B7683AA',1.5)
    # cartridge window: cut into the left edge
    W=rrect(-45,-38,11,56,[2,4,4,2]); p.fill(poly([F.pt((-49.5,-66),27),F.pt((-49.5,-10),27),F.pt((-49.5,-10),9),F.pt((-49.5,-66),9)],2),['#E6EDF3','#B9C7D3']); F.top(W,28,['#FFFFFF','#DCE4EB']); F.line(W,28,'#8FA1B1',1.2)
    P=rrect(6,-9,62,122,5); F.line(P,28,'#6B7683',1.4)
    glass(F,6,0,36,88,3,28,['#39424D','#12161A','#0B0D10'],'#8A95A1',lw=1.8)

# ---------- Dana: cap over the left half, window in the left edge, panel with four keys over a tall display
def dana(p,new):
    F=Frame(p,130,200,-6,1.26)
    w,h=98,160; bd,sd,ed=(GREY,GREY_S,GREY_E) if new else (['#FFFFFF','#E2E6EA','#B8C0C8'],['#C3CCD6','#8F9CAA'],'#97A3AF')
    B=poly([(-49,-70),(40,-70),(49,-62),(49,90),(-49,90)],[5,10,10,12,12]); F.shadow(B,4,11); x=-25
    over(p,F.pt((x,-110),20),262,150,30)
    if new:
        F.slab(rrect(x,-106,17,14,4),14,28,CLEAR,CLEAR_S,CLEAR_E,1.3)
        F.slab(poly([(-49,-98),(-8,-98),(0,-88),(0,-68),(-49,-68)],[6,8,8,3,3]),4,36,BLACK,BLACK_S,BLACK_E,1.4); F.line([line((q,-95),(q,-72)) for q in(-42,-34,-26,-18,-10)],36,'#8A95A177',2)
        F.slab(rrect(26,-74,30,10,3),10,30,['#E3E7EA','#9AA4AE'],GREY_S,GREY_E,1.2)
    else:
        F.slab(rrect(x,-104,27,22,5),8,32,['#FFFFFF','#DDE2E7','#AEB8C2'],sd,ed,1.3); F.line([line((q,-111),(q,-98)) for q in(x-7,x,x+7)],32,'#97A3AF',1.8)
        F.slab(poly([(-40,-95),(-10,-95),(-1,-82),(-1,-67),(-49,-67),(-49,-82)],[4,4,8,3,3,8]),4,36,['#FFFFFF','#E2E6EA','#B8C0C8'],sd,ed,1.4)
    body(F,B,0,28,38,bd,sd,ed,inset=.05,n=4,hi=2.8)
    z=38
    if new: W=rrect(-40.5,2,10,116,4); F.top(W,z,['#E6F1F7','#B5CCDA']); F.top(rrect(-40.5,40,7,26,2),z,['#8FC3F3','#4C92DF']); F.line(W,z,'#5F7486',1.2)
    else: W=rrect(-39,-34,12,48,4); F.top(W,z,['#F0F6FA','#BFD0DC']); F.line(W,z,'#7F93A5',1.3)
    P=rrect(9,10,70,146,[12,10,10,10]); F.top(P,z,['#5A636E','#434B55','#333A43'] if new else ['#434B55','#262C33','#171B20']); F.line(P,z,'#2B3139' if new else '#5B6570',1.5)
    for kx,ky,red in((-6,-44,0),(22,-44,1),(-6,-18,0),(22,-18,0)): key(F,kx,ky,9.5,z,(['#F3A7A7','#CC5252'] if red else ['#AEB7C1','#78828D']) if new else (['#F3A7A7','#CC5252'] if red else ['#FFFFFF','#C3CCD5']),'#20252B')
    glass(F,9,39,38,74,4,z,['#E9F1F2','#C9D6D8','#A9B9BC'] if new else ['#B5BBA4','#979E85','#7C836D'],'#20252B')
@look('dana-i')       # 97 x 47 x 22 mm with its cap: grey, black ribbed cap, the whole reservoir seen in the left edge
def _(p): dana(p,True)
@look('dana-rs')      # 91 x 45.5 x 20 mm: silver, tapered silver cap, black panel
def _(p): dana(p,False)

# ---------- the US ones
@look('ilet')         # 91 x 50 x 15 mm: all screen, the tube out of the bottom left corner
def _(p):
    F=Frame(p,180,128,9,1.20)
    w,h=106,184; B=rrect(0,0,w,h,12); F.shadow(B,4,11)
    a=F.pt((-32,128),10); lead(p,a,((a[0]-5,a[1]+32),(118,302),(92,300)),((62,297),(48,268),(46,230)),k=.45)
    F.slab(B,0,24,['#6B6876','#47434F','#2C2A33'],['#625F6C','#2F2C36'],'#9793A3',1.6)
    F.slab(rrect(-32,101,24,22,4),3,20,CLEAR,CLEAR_S,CLEAR_E,1.4); F.line([line((-39+i*7,95),(-39+i*7,108)) for i in range(3)],20,'#6E829499',1.8); F.slab(poly([(-40,112),(-24,112),(-27,130),(-37,130)],2),5,17,CLEAR,CLEAR_S,CLEAR_E,1.3)
    G=rrect(0,-7,w-6,h-20,9); F.top(G,24,['#333B45','#171B20','#0E1115']); F.line(G,24,'#8893A0',1.4)
    glass(F,0,-9,82,140,3,24,['#4D5864','#2D343D','#20262D'],'#6B7683')
    F.line(line((-50,81),(50,81)),24,'#8D88A0',1.6)
@look('twiist')       # 59 x 55 x 17 mm: thick white ring around a plain disc, cassette bulging to the right, blue-green button; no screen
def _(p):
    F=Frame(p,142,150,-6,1.28)
    C=poly([(30,-66),(62,-60),(96,-30),(100,20),(92,50),(50,74)],[6,20,24,30,14,6]); D=ell(0,0,88); F.shadow(D,4,11)
    a=F.pt((86,44),9); lead(p,a,((a[0]+26,a[1]+16),(296,232),(282,258)),((272,276),(244,284),(208,284)),k=.55)
    F.slab(C,0,22,['#FFFFFF','#E3E8ED','#B9C3CD'],SNOW_S,SNOW_E,1.5)
    F.slab(rrect(84,40,20,20,6).rot(28,(84,40)),2,22,CLEAR,CLEAR_S,CLEAR_E,1.3)
    q=rrect(-80,-30,16,48,8).rot(20,(-80,-30)); F.side(q,6,20,['#2E8C99','#14606D']); F.top(q,20,['#59B5C0','#1F7886'])
    body(F,D,0,24,38,inset=.10,n=6,hi=3.4)
    F.top(ell(0,0,76),38,['#A79E94','#847B71']); F.top(ell(0,0,70),38,['#D3DAE2','#FFFFFF']); F.slab(ell(0,0,67),36,40,['#FFFFFF','#F1F3F6','#DCE2E8'],SNOW_S,'#A3AFBC',1.4)
    F.line(ell(0,0,61),40,HIW,2.6)

# ---------- Accu-Chek, no longer sold, still in AAPS
@look('combo')        # 82.5 x 56 x 21 mm: black in a silver line, two oval keys, small display over the cartridge, cap at the lower right
def _(p):
    F=Frame(p,146,158,-7,1.26)
    B=poly([(-84,-56),(74,-56),(84,-34),(84,22),(84,56),(-84,56)],[16,12,16,4,6,16]); F.shadow(B,4,11)
    a=F.pt((114,36),12); lead(p,a,((a[0]+22,a[1]-2),(306,196),(298,226)),((292,250),(262,266),(228,270)),w=8,k=.50)
    F.slab(rrect(106,37,14,14,4),5,20,CLEAR,CLEAR_S,CLEAR_E,1.2)
    F.slab(rrect(91,36,24,36,5),2,28,BLACK,BLACK_S,BLACK_E,1.4); F.line([line((84,y),(100,y)) for y in(24,32,40,48)],28,'#8A95A177',2)
    body(F,B,0,24,34,BLACK,BLACK_S,BLACK_E,inset=.05,n=4,hi=0)
    z=34
    R=poly([(-70,-44),(64,-44),(72,-28),(72,18),(-28,18),(-38,44),(-70,44)],[16,12,12,6,6,8,16]); F.top(R,z,['#3A424C','#262C33']); F.line(R,z,['#F4F6F8','#AEB8C2','#8A95A1'],4)
    for y in(-17,14): key(F,-48,y,14,z,['#59636E','#2B3139'],'#8A95A1',10.5)
    glass(F,20,-10,72,34,4,z,['#C3C9AC','#A3AA8B','#868D70'],'#E3E7EA',lw=2.6)
    C=rrect(22,38,94,26,4); F.top(C,z,['#F4F9FD','#C6D4DF','#9DB0C0']); F.line(C,z,'#5F7486',1.4); F.line([line((-12+i*13,28),(-12+i*13,36)) for i in range(6)],z,'#4F6475',1.8); F.top(rrect(60,40,12,20,2),z,'#4F6475')
@look('insight')      # 84 x 52 x 19 mm: black, very round, a light line around the face, cartridge window over the screen, adapter at the right
def _(p):
    F=Frame(p,148,154,-7,1.26)
    B=rrect(0,0,174,110,34); F.shadow(B,4,11)
    a=F.pt((87,34),8); lead(p,a,((a[0]+24,a[1]+2),(302,198),(294,228)),((288,250),(262,266),(228,270)),w=7.5,k=.50)
    body(F,B,0,24,36,BLACK,BLACK_S,BLACK_E,inset=.09,n=6,hi=2.4,rim=HI)
    z=36; F.line(curve((57,-49),((59,-20),(59,20),(57,49))),z,'#0E1115',3); F.line(curve((60,-48),((62,-20),(62,20),(60,48))),z,'#6B7683AA',1.4)
    P=rrect(-13,0,128,86,18); F.top(P,z,['#303841','#14181D']); F.line(P,z,'#C3CCD5',2)
    C=rrect(10,-25,60,16,4); F.top(C,z,['#F4F9FD','#B9C7D3']); F.line(C,z,'#7C8894',1.2); F.top(rrect(-8,-25,12,13,2),z,['#E8A287','#C0603E'])
    glass(F,-32,12,74,38,3,z,['#7C8792','#59636E','#464F59'],'#8A95A1')
    F.slab(rrect(30,14,30,42,9),z,z+2,['#434B55','#1B2026'],BLACK_S,'#8A95A1',1.5); key(F,30,14,7,z+2,['#E3E7EA','#9AA4AE'],'#20252B')

# ---------- old Medtronic, for Loop, Trio and AAPS
@look('paradigm')     # 83 to 94 x 51 x 20 mm: clear grey, slate face with a wavy lower edge, three round keys, two arrows, reservoir at the lower left
def _(p):
    F=Frame(p,172,146,7,1.22)
    B=poly([(-78,-54),(86,-54),(86,54),(-78,54)],[14,16,16,6]); F.shadow(B,4,11)
    a=F.pt((-104,34),14); lead(p,a,((a[0]-26,a[1]+2),(18,208),(22,236)),((26,258),(52,272),(92,276)),k=.50)
    F.slab(rrect(-100,33,14,17,4),6,22,CLEAR,CLEAR_S,CLEAR_E,1.2)
    SM=['#E3E8EC','#B5BFC8','#86929D']; SMS=['#8C98A3','#4F5A65']
    F.slab(rrect(-84,32,24,42,6),2,32,SM,SMS,'#5F6C77',1.5); F.line(line((-84,16),(-84,48)),32,'#FFFFFFAA',2.4)
    body(F,B,0,26,38,SM,SMS,'#5F6C77',inset=.07,n=5,hi=3)
    z=38; F.top(rrect(-34,41,74,14,4),z,['#FFFFFF66','#5F6C7744'])
    P=poly([(-70,-42),(74,-42),(78,28),(58,36),(40,30),(22,38),(2,31),(-16,38),(-36,31),(-56,37),(-70,28)],[12,12,14,12,8,14,8,14,8,14,12]); F.top(P,z,['#56616D','#3E4751','#2F363F']); F.line(P,z,'#C3CCD5',1.8)
    glass(F,-18,-17,86,38,4,z,LCD,'#171B20',lw=2)
    for x,c in((-50,0),(-18,0),(14,1)): key(F,x,19,11,z,['#8CC2F5','#2F6FC0'] if c else ['#FFFFFF','#C3CCD5'],'#20252B')
    for s in(-1,1): F.slab(poly([(40,-6+s*9),(68,-6+s*9),(54,-6+s*32)],[5,5,5]),z,z+2.5,['#FFFFFF','#C3CCD5'],['#A9B3BD','#5F6C77'],'#20252B',1.3)

# ---------- Asia and Latin America
@look('diaconn')      # 95 x 54 x 24 mm: white, rounded, neck and tube at the top left, black panel with two keys above and two below the display
def _(p):
    F=Frame(p,132,198,-6,1.21)
    B=poly([(-56,-98),(-12,-98),(2,-72),(56,-64),(56,94),(-56,94)],[16,14,22,24,28,28]); F.shadow(B,4,11); x=-33
    over(p,F.pt((x,-120),22),266,154,28); plug(F,x,-118,22,19,26)
    body(F,B,0,30,46,inset=.10,n=7,hi=3.6)
    z=46; P=rrect(2,12,68,122,11); F.top(P,z,['#434B55','#20252B','#14181D']); F.line(P,z,'#7C8894',1.5)
    for kx,ky in((-15,-33),(19,-33),(-15,57),(19,57)): key(F,kx,ky,9,z,['#6B7683','#39424D'],'#8A95A1')
    glass(F,2,12,46,58,3,z,['#2F5E73','#17313E','#0E2029'],'#5F8496')
@look('trucare')      # black and wide: screen on the left, four orange-edged keys past the seam, clear cap at the top right
def _(p):
    F=Frame(p,146,160,-7,1.26)
    B=rrect(0,0,172,100,12); F.shadow(B,4,11)
    a=F.pt((112,-26),14); lead(p,a,((a[0]+24,a[1]-4),(308,136),(300,178)),((294,214),(272,244),(236,262)),k=.50)
    F.slab(rrect(105,-25,12,16,4),6,22,CLEAR,CLEAR_S,CLEAR_E,1.2); F.slab(rrect(91,-25,20,42,5),2,28,['#F0F3F6','#B9C3CD','#8795A3'],CLEAR_S,'#5F6C77',1.4); F.line([line((85,y),(99,y)) for y in(-37,-29,-21,-13)],28,'#5F6C77AA',1.8)
    body(F,B,0,26,36,BLACK,BLACK_S,BLACK_E,inset=.06,n=4,hi=2.4,rim=HI)
    z=36; F.line(line((32,-46),(32,46)),z,'#0E1115',2.6); F.line(line((34,-46),(34,46)),z,'#6B768399',1.2)
    glass(F,-26,0,90,72,6,z)
    for x in(47,68):
        for y in(-14,12): Q=rrect(x,y,16,17,4); F.top(Q,z,['#39424D','#171B20']); F.line(Q,z,'#F0A04B',2.2)
@look('other')        # no maker's: plain grey-blue pump, blank screen, two keys
def _(p):
    F=Frame(p,132,198,-7,1.26)
    B=rrect(0,6,102,168,20); F.shadow(B,4,11); x=-22
    over(p,F.pt((x,-112),20),266,152,30); plug(F,x,-110,20,18,24,False)
    F.slab(rrect(x,-82,44,18,6),5,30,['#D3DFE9','#A9BBCB','#7F95A8'],CLEAR_S,CLEAR_E,1.4)
    body(F,B,0,26,38,CLEAR,CLEAR_S,CLEAR_E,inset=.08,n=5)
    z=38; glass(F,0,-22,70,66,9,z,['#8FA4B5','#71879A','#5F7486'],'#5F7486')
    for s in(-1,1): key(F,s*18,48,12,z,['#F4F9FD','#B9C9D6'],CLEAR_E)
