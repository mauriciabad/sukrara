# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
"""Insulin pens, drawn with kit.py: ours, never a maker's picture (#338); contracts/pens/pens.json says which pen has which.

A pen lies across the picture with its cap on, the cap's end towards the person: the other way round, the display on the
button's end made it a torch. A real one is eleven times as long as it is thick: here about six, with the dose window larger
still, or at 40 dp it would be a line. No logo, no name, nothing in the dose window: a number could be taken for a dose."""
from kit import *
LOOKS={}
def look(id):
    def w(fn): LOOKS[id]=fn; return fn
    return w
BLACK=['#4A545F','#20262D','#12161A']; BLACK_E='#9AA6B2'        # as the pumps': the edge is still seen on a dark page
ROUND=[(0,'#4D5863'),(.22,'#808C99'),(.5,'#3C4651'),(1,'#1B2026')]
LID=.36                                                         # how much of an end's circle shows

class Pen:
    """u runs along the pen from its near end, down left, to the button's (length l); v across it: -1 the lit edge, 1 the one in
    the shade (r: half the thickness). Draw it from the button to the near end: each part covers the one behind."""
    def __init__(s,p,x=48,y=277,deg=47,r=28,l=322):
        a=math.radians(deg); s.p=p; s.o=(x,y); s.a=(math.cos(a),-math.sin(a)); s.b=(math.sin(a),math.cos(a)); s.r=r; s.l=l
    def pt(s,q): u,v=q[0],q[1]*s.r; return s.o[0]+u*s.a[0]+v*s.b[0], s.o[1]+u*s.a[1]+v*s.b[1]
    def at(s,o): return o.map(s.pt)
    def across(s,c,w=1): return s.p.grad(s.pt((0,-w)),s.pt((0,w)),c)
    def tube(s,u0,u1,w0=1,w1=None):
        """a round part, its half width going from w0 to w1; both its ends bulge away from the near one"""
        w1=w1 or w0; k=.5523
        def arc(u,w): e=LID*w*s.r; return [((u+e*k,-w),(u+e,-w*k),(u+e,0)),((u+e,w*k),(u+e*k,w),(u,w))]
        far=arc(u0,w0); near=Out((u1,-w1),arc(u1,w1),False).rev()
        return Out((u0,-w0),far+line((u0,w0),(u1,w1)).s+near.s+line((u1,-w1),(u0,-w0)).s)
    def round(s,u0,u1,c,edge,w0=1,w1=None,face=None,lw=1.5):
        """a round part in colour, and its near end when it shows (face)"""
        o=s.at(s.tube(u0,u1,w0,w1)); s.p.fill(o,s.across(c,max(w0,w1 or 0))); s.p.stroke(o,edge,lw)
        if face: E=s.at(ell(u0,0,LID*w0*s.r,w0)); s.p.fill(E,face); s.p.stroke(E,edge,lw)
    def patch(s,u0,u1,v0,v1,r=7):
        """a rounded rectangle on the pen, its corners round in the picture"""
        k=s.r; return s.at(poly([(u0,v0*k),(u1,v0*k),(u1,v1*k),(u0,v1*k)],r).map(lambda q:(q[0],q[1]/k)))
    def line(s,u0,u1,v,c,w,v1=None,cap='round'): s.p.stroke(s.at(line((u0,v),(u1,v if v1 is None else v1))),c,w,cap=cap)
    def shadow(s,*parts,n=5):
        O=[s.at(s.tube(*q)) for q in parts]
        for i in range(n,0,-1): t=i/n; s.p.fill([o.scale(1+.02*t).move(3*t,11*t) for o in O],'#20242E0B')
    def clip(s,u0,u1,v0,v1,c,edge,r=7):
        K=s.patch(u0,u1,v0,v1,r); s.p.fill(K.move(2,4.5),'#0B0E1250'); s.p.fill(K,c); s.p.stroke(K,edge,1.4)
    def window(s,u0,u1,c,edge,frame):
        """the dose window: a blank drum in its frame, and the pointer beside it"""
        d=u1-u0; m=(u0+u1)/2; k=s.r
        W=s.at(poly([(u0,-.60*k),(m,-.82*k),(u1,-.60*k),(u1+2,.02*k),(u1,.64*k),(m,.86*k),(u0,.64*k),(u0-2,.02*k)],[7,40]*4).map(lambda q:(q[0],q[1]/k)))
        s.p.fill(W,c); s.p.stroke(W,edge,1.4)
        D=s.patch(u0+d*.17,u0+d*.60,-.56,.60,5); s.p.fill(D,['#FFFFFF','#F1F4F7','#C7D0D9']); s.p.stroke(D,frame,1)
        s.line(u0+d*.70,u0+d*.95,.02,'#FFFFFF',3.4,cap='butt')
    def button(s,u0,u1,w=1.16):
        """the NovoPens': black, ribbed, a little wider at its end"""
        s.round(u0,u1,ROUND,BLACK_E,1.05,w,face=BLACK[:2])
        for v in(-.6,-.18,.26,.68): s.line(u0+15,u1+2,v*1.05,'#0D1013AA',2,v*w)

def novopen(p,body,edge,shine='#FFFFFF8C'):
    """NovoPen 6 and NovoPen Echo Plus: one shell, told apart by its colours. Black ends, a clip that grows out of the cap's, a
    black ring where the cap comes off, a black frame round the dose window."""
    P=Pen(p); L=P.l; P.shadow((0,L-40,1.03),(L-44,L,1.05,1.16)); P.button(L-42,L)
    P.round(12,L-42,body,edge); P.line(44,L-46,-.52,shine,4.5)
    p.fill(P.at(P.tube(146,153,1.06)),P.across(ROUND,1.06))
    P.window(190,248,BLACK,BLACK_E,'#12161A')
    # the cap's black end narrows into the clip: one piece, so no line between them
    C=curve((22,-1.04),((38,-1.0),(36,-.42),(50,-.42)),*line((50,-.42),(108,-.42)).s,((113,-.42),(116,-.34),(116,-.22)),*line((116,-.22),(116,.30)).s,
      ((116,.42),(113,.50),(108,.50)),*line((108,.50),(50,.50)).s,((36,.50),(38,1.0),(22,1.04)))
    p.fill(P.patch(50,116,-.42,.50).move(2,4.5),'#0B0E1250'); P.round(0,24,ROUND,BLACK_E,1.04,face=['#4A545F','#262D35'])
    p.fill(P.at(C),P.across(ROUND,1.04)); p.stroke(P.at(C),BLACK_E,1.4)

SILVER=[(0,'#8E959C'),(.22,'#F4F6F7'),(.5,'#BCC2C7'),(.8,'#8B9299'),(1,'#646B72')]; SILVER_E='#5D656D'
ROYAL=[(0,'#2E4A98'),(.22,'#88A2E0'),(.5,'#3B5AB4'),(.8,'#263F88'),(1,'#192C64')]; ROYAL_E='#2A3F8C'
RED=[(0,'#B62A1E'),(.22,'#FF8B75'),(.5,'#DB3A2B'),(.8,'#A5231A'),(1,'#74140F')]; RED_E='#8F1D15'
TEAL=[(0,'#1489A8'),(.22,'#8ADDF0'),(.5,'#22A5C4'),(.8,'#10758D'),(1,'#085668')]; TEAL_E='#0F667C'
@look('novopen-6-silver')
def _(p): novopen(p,SILVER,SILVER_E,'#FFFFFFCC')
@look('novopen-6-blue')
def _(p): novopen(p,ROYAL,ROYAL_E)
@look('novopen-echo-plus-red')
def _(p): novopen(p,RED,RED_E)
@look('novopen-echo-plus-blue')      # the maker's word; it is a teal, nothing like the NovoPen 6's blue
def _(p): novopen(p,TEAL,TEAL_E)

PALE=[(0,'#8FA4B5'),(.22,'#FFFFFF'),(.5,'#D3DFE9'),(.8,'#A2B5C5'),(1,'#7D92A4')]
SLATE=[(0,'#748899'),(.22,'#D3DFE9'),(.5,'#9DB1C2'),(.8,'#768B9D'),(1,'#5F7486')]
FRAME=['#8FA4B5','#71879A','#5F7486']
@look('other')        # no maker's: plain grey-blue, a long cap with a slim clip, a blank dose window, a narrower button
def _(p):
    P=Pen(p); L=P.l; P.shadow((8,152),(150,L-34,.92),(L-36,L,.70))
    P.round(L-34,L,SLATE,CLEAR_E,.70)
    P.round(140,L-34,PALE,CLEAR_E,.92); P.line(172,L-40,-.48,'#FFFFFFCC',4.5); P.window(196,252,FRAME,FRAME[-1],FRAME[-1])
    P.round(6,152,SLATE,CLEAR_E,face=['#D3DFE9','#8FA4B5']); P.line(28,148,-.52,'#FFFFFF99',4.5)
    P.clip(26,122,-.18,.34,['#F4F9FD','#D3DFE9','#A9BBCB'],CLEAR_E,6)
