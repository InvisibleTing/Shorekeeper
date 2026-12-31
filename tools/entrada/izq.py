# Parte izquierda de la escena: x del mundo 0..1080 (la poza empieza en x = 1000)
import os,sys; os.chdir('/tmp/w'); sys.path.insert(0,'/tmp/w')
src=open('prep.py').read(); i=src.index("cv2.imwrite('full.png'"); exec(src[:i].replace("if __name__=='__main__':","if False:"))
FULL=cv2.imread('full.png').astype(np.float32); CWs=1230
I0=cv2.imread('/mnt/user-data/uploads/6f782e5f-image.jpg') if os.path.exists('/mnt/user-data/uploads/6f782e5f-image.jpg') else cv2.imread('/home/claude/fondos_guardados/poza_de_luna/imagen_original.jpg')
CW=1080; X0=0; rng=np.random.default_rng(77); L=np.zeros((TOT,CW,3),np.float32); L[T:B]=I0[:,:CW]; L[T:T+2]=L[T+2]
# cielo
yy,xx=np.mgrid[0:T+60,0:CW].astype(np.float32); v=(T-yy)/T; n1=noise(T+60,CW,90,31)+.5*noise(T+60,CW,36,32); neb=np.clip(n1*.5+.35,0,1.4)*np.clip(v*1.6,0,1); vv_=np.clip(v*1.5,0,1)
sky=np.stack([47+vv_*24+neb*30,39+vv_*1+neb*17,29-vv_*8+neb*9],2)+rng.normal(0,1.3,(T+60,CW,1))
for _ in range(230):
    x,y=rng.integers(5,CW-5),rng.integers(4,T-10); am=(rng.random()**4*200+24); r=.6+rng.random()*.8; g=np.exp(-((np.mgrid[-4:5,-4:5]**2).sum(0))/(2*r*r))[...,None]*am*np.array([1,.94,.84]); y0_=max(0,y-4); sky[y0_:y+5,x-4:x+5]+=g[y0_-(y-4):]
mt=np.clip((T+52-yy)/60,0,1)[...,None]; L[:T+60]=L[:T+60]*(1-mt)+sky*mt
# abajo: agua reflejada
h=TOT-B+110; xs=np.abs(np.arange(CW)-960)+960; m=FULL[B-110:][:,np.clip(xs-925,0,CWs-1)]; yy,xx=np.mgrid[0:h,0:CW].astype(np.float32); ed=np.clip((yy-26+noise(h,CW,14,9)*16)/62,0,1)[...,None]; L[B-110:]=L[B-110:]*(1-ed)+m*ed
# unión con la parte ya hecha (full.png empieza en x = 925)
w=np.clip((np.arange(CW)-930)/60,0,1)[None,:,None]; F=np.zeros_like(L); F[:,925:]=FULL[:,:CW-925]; W=np.ones((TOT,1,1)); L=L*(1-w)+F*w
# la rama de la que cuelga el capullo
Fm=lambda l:[(x,y+T) for x,y in l]
strip(L,S1,(33,30),Fm([(1120,-30),(960,-78),(800,-96),(640,-74),(470,-92),(300,-70),(130,-104),(-80,-80)]),(27,15)); strip(L,S1,(33,30),Fm([(690,-80),(600,-140),(480,-175),(400,-240)]),(11,3)); strip(L,S1,(33,30),Fm([(330,-76),(250,-30),(170,10),(110,20)]),(9,3)); strip(L,S1,(33,30),Fm([(860,-92),(780,-30),(735,20)]),(8,3))
X0=0
for x,y,r_,an,ti in [(400,-240,80,-2.0,.62),(480,-185,85,-1.2,.7),(590,-150,80,-2.2,.75),(110,20,85,2.6,.85),(170,0,85,1.6,.9),(735,25,80,1.7,.9),(60,-110,90,-2.4,.75),(200,-125,85,-1.3,.75),(840,-125,90,-1.8,.8),(760,-120,70,-.7,.7),(930,-110,80,-1.5,.75)]: fan(L,x,y+T,r_,an,2.0,np.array([232,196,184])*ti,np.array([176,134,126])*ti)
E1=[(120,-120,0,1,20,.8),(30,-60,1,1,-10,.85),(210,-140,1,0,-20,.72),(95,30,0,1,-30,.95),(175,-5,1,1,15,.95),(405,-235,1,0,10,.62),(500,-190,0,1,-15,.72),(600,-150,1,1,20,.78),(740,30,0,1,10,.95),(790,-30,1,0,-25,.85),(850,-135,0,1,15,.8),(935,-110,1,1,-10,.8),(700,-115,0,0,30,.72),(320,-105,0,0,0,.75),(20,-190,0,0,10,.6),(270,-200,1,0,-10,.55)]
for x,y,i_,l_,an,ti in E1+[(x,y,i_,l_,an,ti) for x,y,i_,l_,an,ti in FO if x<1150]: u,m=LV[i_][l_]; paste(L,u,m,x,y+T,an+rng.uniform(-6,6),ti*1.02,rng.random()<.5)
cv2.imwrite('/tmp/en/izq.png',np.clip(L,0,255).astype(np.uint8))
