"""Cinco sonidos para la entrada. El estallido cae a los 0,90 s. Uso: opciones_boom.py CARPETA"""
import numpy as np, sys
from scipy.signal import butter,sosfilt,fftconvolve
from scipy.io import wavfile
sr=44100; N=int(4.3*sr); B=.90
class S:
    def __init__(s,seed): s.r=np.random.default_rng(seed); s.o=np.zeros((N,2))
    def no(s,d): return s.r.normal(0,1,(int(d*sr),2))
    def add(s,x,at,g=1.,pan=0.):
        if x.ndim==1: x=np.stack([x,x],1)
        i=int(at*sr); n=min(len(x),N-i); s.o[i:i+n]+=x[:n]*g*np.array([min(1,1-pan),min(1,1+pan)])
    def verb(s,wet,dec,lp):
        q=T(2.6)[:,None]; ir=f(s.no(2.6),'low',lp)*np.exp(-q/dec)*np.minimum(1,q/.012); ir/=np.sqrt((ir**2).sum(0)); d=s.o.copy()
        for c in(0,1): s.o[:,c]=d[:,c]+wet*fftconvolve(d[:,c],ir[:,c])[:N]
    def save(s,p,drive=1.):
        o=f(s.o,'high',30); o/=np.abs(o).max(); o=np.tanh(o*drive)/np.tanh(drive)   # solo redondea los picos
        t=np.arange(N)/sr; o*=np.clip((t[-1]-t)/.9,0,1)[:,None]; o*=.95/np.abs(o).max(); wavfile.write(p,sr,(o*32767).astype(np.int16))
def T(d): return np.arange(int(d*sr))/sr
def f(x,k,fr,o=2): return sosfilt(butter(o,fr,k,fs=sr,output='sos'),x,axis=0)
def env(q,a,d): return (np.minimum(1,q/a)*np.exp(-q/d))[:,None]
def drop(hi,lo,fall,dec,d=2.6):
    """golpe grave limpio que cae de hi a lo Hz, con un poco de armónicos"""
    q=T(d); p=2*np.pi*np.cumsum(lo+(hi-lo)*np.exp(-q/fall))/sr
    return (np.sin(p)+.35*np.sin(2*p)*np.exp(-q/.25)+.18*np.sin(3*p)*np.exp(-q/.15))*np.minimum(1,q/.003)*np.exp(-q/dec)
def inhale(s,g,fr,pw=4):
    d=B-.06; a=(np.linspace(0,1,int(d*sr))**pw)[:,None]; s.add(f(s.no(d),'band',fr)[:len(a)]*a,0,g)
def wings(s,g):
    for at in(2.80,3.12):
        q=np.linspace(0,1,int(.26*sr))[:,None]; s.add(f(s.no(.26),'band',[250,1100])[:len(q)]*np.sin(np.pi*q)**2,at,g)
def rumble(s,at,g,fr,a,dec,wob=.5,d=3.2):
    q=T(d); w=f(s.r.normal(0,1,len(q)),'low',5,1); w=1+wob*w/np.abs(w).max()*2; s.add(f(s.no(d),'band',fr)*env(q,a,dec)*np.maximum(w,.1)[:,None],at,g)
D=sys.argv[1]
# 1. Boom de avión: dos golpes secos de aire y el eco abierto que se aleja
s=S(1)
for at,g in((B,.8),(B+.13,1.)):
    q=T(.5); s.add(f(s.no(.5),'band',[90,1600])*env(q,.0006,.028),at,2.6*g); s.add(drop(115,48,.05,.13,.8),at,1.5*g)
rumble(s,B+.10,2.2,[60,420],.03,.75,.6); s.verb(.45,.75,1500); s.save(D+'/1.wav',1.5)
# 2. Trueno lejano: sin golpe duro, un retumbo que crece, rueda y se va
s=S(2); inhale(s,.25,[150,600]); s.add(drop(80,42,.12,.45),B,.9)
for at,g,d in((0,1.,.35),(.26,.75,.4),(.62,.9,.5),(1.15,.55,.7)): rumble(s,B+at,2.6*g,[50,520],.05,d,.9,2.4)
s.verb(.6,1.,700); s.save(D+'/2.wav',1.3)
# 3. Golpe de cine: aire que se aspira, un silencio y un grave profundo y limpio
s=S(3); inhale(s,1.1,[200,2400],3.2); s.add(drop(170,38,.10,.85),B,1.7)
q=T(.4); s.add(f(s.no(.4),'band',[120,900])*env(q,.001,.05),B,1.4); rumble(s,B+.02,.5,[80,500],.02,.5,.2); s.verb(.35,1.1,900); s.save(D+'/3.wav',1.4)
# 4. Onda de aire: casi sin grave, una ráfaga ancha que se abre y pasa de largo
s=S(4); inhale(s,.5,[200,1200],3); s.add(drop(120,60,.06,.18,1.),B,.7); d=2.4; q=T(d); x=s.no(d); y=np.zeros_like(x)
for lo,hi,dc in((150,400,.75),(400,1000,.45),(1000,2600,.24),(2600,6000,.12)): y+=f(x,'band',[lo,hi])*env(q,.018,dc)
s.add(y,B,1.1); wings(s,.35); s.verb(.4,.8,2500); s.save(D+'/4.wav',1.2)
# 5. Suave: el capullo se abre con un soplo y un golpe sordo, como un latido
s=S(5); inhale(s,.22,[180,900],2.5)
for at,g in((B,1.),(B+.24,.55)): s.add(f(drop(95,55,.05,.16,1.),'low',420),at,1.2*g)
q=T(1.6); s.add(f(s.no(1.6),'band',[250,1500])*env(q,.09,.33),B,.55); wings(s,.4); s.verb(.35,.6,1400); s.save(D+'/5.wav',1.)
