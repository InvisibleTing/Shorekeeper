"""El sonido de la entrada: el capullo cruje en seco, el aire se aspira y estalla un boom sónico. Sin notas ni campanillas.
Empieza en el segundo 0,62 de la animación; el estallido cae a los 0,90 s (segundo 1,52, cuando se abre)."""
import numpy as np, sys
from scipy.signal import butter,sosfilt,fftconvolve
from scipy.io import wavfile
sr=44100; N=int(4.3*sr); rng=np.random.default_rng(21); B=.90
def f(x,kind,fr,o=2): return sosfilt(butter(o,fr,kind,fs=sr,output='sos'),x)
no=lambda n: rng.normal(0,1,n)
L=np.zeros(N);R=np.zeros(N)
def add(x,at,g=1.,pan=0.,other=None):
    i=int(at*sr); n=min(len(x),N-i); y=x if other is None else other
    L[i:i+n]+=x[:n]*g*np.sqrt((1-pan)/2)*1.41; R[i:i+n]+=y[:n]*g*np.sqrt((1+pan)/2)*1.41
# 1. crujidos secos (solo ruido, sin tono), cada vez más seguidos
for k in range(20):
    at=.84*(1-(1-k/20)**1.7)+rng.random()*.02; n=int(.07*sr); q=np.arange(n)/sr
    x=f(no(n),'band',[260,1500])*np.exp(-q/(.005+.012*rng.random())); add(x,at,.10+.24*k/20,rng.uniform(-.5,.5))
# 2. aire que se aspira y silencio de un instante antes del golpe
n=int((B-.05)*sr); a=np.linspace(0,1,n); add(f(no(n),'band',[120,900])*a**5,0,.55,0,f(no(n),'band',[120,900])*a**5)
# 3. el boom sónico: onda en N (dos golpes a 70 ms), grave que cae y presión que empuja
def boom(g,sub0,dec):
    n=int(3.2*sr); q=np.arange(n)/sr
    fr=31+sub0*np.exp(-q/.055)+38*np.exp(-q/.30); ph=2*np.pi*np.cumsum(fr)/sr
    sub=np.sin(ph)*np.exp(-q/dec)
    # los armónicos hacen que el grave se note también en la bocina del teléfono
    harm=(np.tanh(3.2*np.sin(ph))*.55+np.tanh(2.2*np.sin(2*ph))*.30)*np.exp(-q/(dec*.55))
    punch=f(no(n),'band',[70,420])*np.exp(-q/.11)*2.3
    crack=f(no(n),'band',[500,2600])*np.exp(-q/.012)*1.5
    return np.tanh((sub*1.7+harm*1.15+punch+crack)*1.35)*g*np.minimum(1,q/.0008)
add(boom(.72,90,.35),B,1,-.15); add(boom(1.,125,.80),B+.07,1.05,.10)
# 4. la onda que se aleja: retumbo ancho y ecos graves
n=int(3.2*sr); q=np.arange(n)/sr; env=np.exp(-q/.62)*np.minimum(1,q/.04)*(1+.45*np.sin(2*np.pi*(5.5*q-1.1*q*q))**2)
add(f(no(n),'band',[45,330])*env,B+.05,1.15,0,f(no(n),'band',[45,330])*env)
n2=int(1.1*sr); q=np.arange(n2)/sr; w=np.exp(-q/.24)*np.minimum(1,q/.015); add(f(no(n2),'band',[200,1100])*w,B+.02,.42,0,f(no(n2),'band',[200,1100])*w)
e=boom(1.,40,.45)
for d,g,p in((.33,.30,.55),(.62,.20,-.6),(.98,.12,.45)): add(f(e,'low',300),B+d,g,p)
# 5. dos aleteos suaves al despegar
for at in(2.80,3.12):
    n=int(.24*sr); q=np.linspace(0,1,n); add(f(no(n),'band',[180,800])*np.sin(np.pi*q)**2,at,.20)
def verb(x,s):
    n=int(2.2*sr); q=np.arange(n)/sr; ir=f(np.random.default_rng(s).normal(0,1,n),'low',900)*np.exp(-q/.50); ir/=np.sqrt((ir**2).sum()); return fftconvolve(x,ir)[:N]
L,R=L+.24*verb(L,1),R+.24*verb(R,2)
o=np.vstack([f(L,'high',28),f(R,'high',28)]).T; o=o+1.1*np.vstack([f(o[:,0],'band',[150,700]),f(o[:,1],'band',[150,700])]).T   # cuerpo que sí reproduce una bocina pequeña
o=np.tanh(o*.95); t=np.arange(N)/sr; o*=np.clip((t[-1]-t)/.8,0,1)[:,None]; o*=.96/np.abs(o).max()
wavfile.write(sys.argv[1],sr,(o*32767).astype(np.int16))
