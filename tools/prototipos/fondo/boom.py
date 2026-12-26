import numpy as np
from scipy.signal import butter,sosfilt,fftconvolve
from scipy.io import wavfile
sr=44100; N=int(3.9*sr); t=np.arange(N)/sr; rng=np.random.default_rng(12)
def bp(x,lo,hi,o=2): return sosfilt(butter(o,[lo,hi],'band',fs=sr,output='sos'),x)
def lp(x,f,o=2): return sosfilt(butter(o,f,fs=sr,output='sos'),x)
def hp(x,f,o=2): return sosfilt(butter(o,f,'high',fs=sr,output='sos'),x)
B=.90   # el estallido, 0,90 s después de empezar (0,62 + 0,90 = 1,52 de la animación)
L=np.zeros(N);R=np.zeros(N)
def add(x,at,g=1,pan=0):
    i=int(at*sr); n=min(len(x),N-i); L[i:i+n]+=x[:n]*g*np.sqrt((1-pan)/2)*1.41; R[i:i+n]+=x[:n]*g*np.sqrt((1+pan)/2)*1.41
# crujidos de cristal, cada vez más seguidos
for k in range(26):
    at=.86*(1-(1-k/26)**1.7)+rng.random()*.02; n=int(.09*sr); e=np.exp(-np.arange(n)/sr/(.006+.02*rng.random()))
    f=rng.uniform(1800,6500); x=(np.sin(2*np.pi*f*np.arange(n)/sr)*.5+np.sin(2*np.pi*f*1.53*np.arange(n)/sr)*.3+hp(rng.normal(0,1,n),2500)*.35)*e
    add(x,at,.05+.11*(k/26),rng.uniform(-.7,.7))
# aire que se aspira antes del estallido
n=int(B*sr); a=np.linspace(0,1,n); x=bp(rng.normal(0,1,n),300,1800)*a**4; add(x,0,.30); add(np.sin(2*np.pi*np.cumsum(90+260*a**3)/sr)*a**4,0,.10)
# estallido sónico: dos golpes muy juntos, un grave que cae y aire
def hit(g,at):
    n=int(2.6*sr); q=np.arange(n)/sr
    f=34+95*np.exp(-q/.07); sub=np.sin(2*np.pi*np.cumsum(f)/sr)*np.exp(-q/.62)
    body=bp(rng.normal(0,1,n),90,520)*np.exp(-q/.20)*1.5; crack=hp(rng.normal(0,1,n),900)*np.exp(-q/.018)*.8
    air=lp(rng.normal(0,1,n),1400)*np.exp(-q/.45)*.45
    return np.tanh((sub*1.9+body+crack+air)*1.5)*g
add(hit(.55,0),B-.045,1,-.25); h=hit(1.0,0); add(h,B); 
# eco que se aleja
for d,g,p in [(.21,.26,.5),(.39,.17,-.55),(.62,.10,.4)]: add(lp(h,900),B+d,g,p)
# polvo de luz
for k in range(34):
    n=int(.8*sr); q=np.arange(n)/sr; f=rng.choice([1174.7,1396.9,1760,2093,2349.3,2793.8,3520]); at=B+.12+rng.random()**1.3*1.5
    add(np.sin(2*np.pi*f*q)*np.exp(-q/.22)*np.minimum(1,q/.01),at,.018+.016*rng.random(),rng.uniform(-.9,.9))
# dos aleteos al despegar (3,36 a 4,10 de la animación)
for at in (2.80,3.12):
    n=int(.24*sr); q=np.linspace(0,1,n); add(bp(rng.normal(0,1,n),250,1300)*np.sin(np.pi*q)**2,at,.16)
def verb(x,s):
    n=int(1.9*sr); q=np.arange(n)/sr; ir=lp(np.random.default_rng(s).normal(0,1,n),3800)*np.exp(-q/.42); ir/=np.sqrt((ir**2).sum()); return fftconvolve(x,ir)[:N]
L,R=L+.20*verb(L,1),R+.20*verb(R,2)
o=np.vstack([L,R]).T; o=np.tanh(o*1.05); fade=np.clip((t[-1]-t)/.5,0,1)[:,None]; o=o*fade; o*=.93/np.abs(o).max()
wavfile.write('boom.wav',sr,(o*32767).astype(np.int16))
for x in np.arange(0,3.9,.3): 
    s=o[int(x*sr):int((x+.3)*sr)]; print(round(x,1),round(20*np.log10(np.sqrt((s**2).mean())+1e-9),1),end=' | ')
