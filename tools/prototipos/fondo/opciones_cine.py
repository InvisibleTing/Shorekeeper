"""Variantes del «golpe de cine» (la 3 de opciones_boom.py). Uso: opciones_cine.py CARPETA"""
import sys, os, numpy as np
OUT=sys.argv[1]; sys.argv[1]='/tmp/op'; os.makedirs('/tmp/op',exist_ok=True)
sys.path.insert(0,os.path.dirname(os.path.abspath(__file__)))
from opciones_boom import *
D=OUT
def hit(s,at,g,fr=(120,900),d=.05):
    q=T(.6); s.add(f(s.no(.6),'band',list(fr))*env(q,.001,d),at,g)
# A. Más corto: el mismo golpe, seco, que se apaga pronto
s=S(31); inhale(s,1.1,[200,2400],3.2); s.add(drop(170,42,.08,.32),B,1.8); hit(s,B,1.6); s.verb(.18,.45,900); s.save(D+'/A.wav',1.5)
# B. Más profundo y largo: cae más lento y deja un grave que vibra
s=S(32); inhale(s,.9,[150,1500],3.6); s.add(drop(210,33,.24,1.25,3.3),B,1.7); hit(s,B,1.1,(90,600),.07); rumble(s,B+.05,.9,[60,300],.05,1.,.5); s.verb(.45,1.5,650); s.save(D+'/B.wav',1.4)
# C. Doble golpe: uno, y otro mayor justo cuando salen las alas
s=S(33); inhale(s,1.,[200,2400],3.2)
s.add(drop(150,50,.06,.20,1.2),B,1.2); hit(s,B,1.3); s.add(drop(180,38,.10,.8),B+.22,1.8); hit(s,B+.22,1.6); s.verb(.32,1.,900); s.save(D+'/C.wav',1.4)
# D. Con más fuerza: se oye bien en la bocina; más cuerpo medio y explosión de aire
s=S(34); inhale(s,1.4,[250,3200],3.); q=T(2.2); p=2*np.pi*np.cumsum(44+150*np.exp(-q/.09))/sr
s.add((np.tanh(2.6*np.sin(p))+.5*np.sin(2*p)+.35*np.sin(4*p)*np.exp(-q/.3))*np.minimum(1,q/.002)*np.exp(-q/.6),B,1.4)
hit(s,B,2.6,(200,2200),.07); rumble(s,B+.02,1.5,[150,900],.02,.45,.4); s.verb(.35,.9,1600); s.save(D+'/D.wav',1.6)
# E. Aire más largo y misterioso, golpe redondo y los dos aleteos al final
s=S(35); inhale(s,1.7,[300,3800],1.9); inhale(s,.8,[120,500],3); s.add(drop(130,40,.12,.75),B,1.6); hit(s,B,.7,(100,500),.08)
q=T(2.); s.add(f(s.no(2.),'band',[300,1800])*env(q,.05,.45),B,.35); wings(s,.42); s.verb(.42,1.2,1300); s.save(D+'/E.wav',1.2)
