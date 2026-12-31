# Fondo de la entrada: cuadro a cuadro a 60 por segundo, con cámara. Uso: mundo.py desde hasta
import os,sys,json; a0,a1=int(sys.argv[1]),int(sys.argv[2]); sys.path.insert(0,'/tmp/w'); os.chdir('/tmp/w'); sys.argv=['x','n']
s=open('anim.py').read().split("if __name__==")[0]; l=[x for x in s.split('\n') if x.strip().startswith('fly(im,CY,fx+28')][0]; ind=l[:len(l)-len(l.lstrip())]
s=s.replace(l,f"{ind}global MPOS; MPOS=[float(fx+28),float(fy-99+3*np.cos(9*p+.3)),float(.07*np.sin(2*p+1)),float(beat(9*p+.6,.6,p,.7)),float(fx),float(fy)]\n{ind}if CON: {l.strip()}"); CON=False; exec(s)
N=452; END=N/60; LAND=6.45                       # 7,533 s; al final la poza llega a su cuadro 0
cl=lambda v:np.clip(v,0,1); ss=lambda x:x*x*(3-2*x); eio=lambda x:4*x**3 if x<.5 else 1-(-2*x+2)**3/2; seg=lambda t,a,b:float(np.clip((t-a)/(b-a),0,1))
IZ=cv2.imread('/tmp/en/izq.png'); IZ2=up2(clean(IZ)); hs=cv2.cvtColor(IZ,cv2.COLOR_BGR2HSV)
q=((hs[...,0]>104)&(hs[...,0]<136)&(hs[...,1]>18)&(hs[...,1]<130)&(hs[...,2]>70)).astype(np.uint8)*255; q[720:]=0; q=cv2.morphologyEx(q,cv2.MORPH_OPEN,np.ones((5,5),np.uint8)); FOLI=cv2.GaussianBlur(cv2.resize(q,(hx,hy),interpolation=cv2.INTER_AREA),(0,0),7).astype(np.float32)/255; FOLI=cl(FOLI*1.5)
g1=lambda c,r:np.exp(-((WXf-c[0])/r)**2-((WYf-c[1])/r)**2); LK=cl((WYf-520)/80)*cl((1120-WYf)/200)*(1-cl(g1((60,760),190)*1.6)); PO=cl((WYf-1040)/240)
RIB=np.zeros((OH,OW),np.uint8); cv2.fillPoly(RIB,[np.array([(80,1010),(240,1000),(260,1080),(170,1120),(230,1260),(330,1330),(200,1340),(110,1210)])],255); RIB=cv2.GaussianBlur(cv2.resize(RIB,(hx,hy)),(0,0),9).astype(np.float32)/255
DRL=cl((WXf-430)/80)*cl((WYf-1130)/60)*cl((1560-WYf)/120)
gr=cv2.cvtColor(IZ,cv2.COLOR_BGR2GRAY); FOAM=cl((cv2.GaussianBlur(gr,(0,0),2).astype(np.float32)-150)/70); FOAM[:780]=0; FOAM[1130:]*=.5; FOAM=cv2.resize(FOAM,(hx,hy),interpolation=cv2.INTER_AREA)
yo2,xo2=np.mgrid[0:OH,0:OW].astype(np.float32)
def izq(f):
    p=TAU*f/360; sn=lambda k,e:np.sin(k*p-e); sx,sy,ca=water(p); sh=(1-.55*DRL)
    dx=LK*(2.6*np.sin(WYf/11-6*p+WXf/110)+sx*24)+PO*sh*sx*22; dy=LK*sy*16+PO*sh*sy*17
    dx+=FOAM*(5*sn(2,WYf/60+WXf/170)+2.2*sn(5,WXf/60)); dy+=FOAM*3.2*sn(3,WXf/120)                 # la espuma va y viene
    dx+=FOLI*(6.5*sn(2,WXf/190+WYf/150)+3.2*sn(5,WXf/75+WYf/60)+1.4*sn(9,WXf/34-WYf/40)); dy+=FOLI*(4.2*sn(3,WXf/130+1)+2.0*sn(7,WXf/50))
    dx+=RIB*(13*sn(2,WYf/90)+4*sn(5,WYf/55)); dy+=RIB*5*sn(3,WXf/60); dx+=DRL*(6*sn(2,WXf/130+WYf/160)+2*sn(5,WXf/60)); dy+=DRL*4.5*sn(3,WXf/110+WYf/170)
    mx=xo2+cv2.resize(dx.astype(np.float32),(OW,OH),interpolation=cv2.INTER_CUBIC); my=yo2+cv2.resize(dy.astype(np.float32),(OW,OH),interpolation=cv2.INTER_CUBIC)
    im=cv2.remap(IZ2,2*mx+.5,2*my+.5,cv2.INTER_CUBIC,borderMode=cv2.BORDER_REFLECT).astype(np.float32)
    cz=cv2.resize((PO*(1-.4*DRL)*np.clip(ca-1.2,0,3)*13+LK*np.clip(sy*3-.02,0,1)*26+FOAM*LK*(16*sn(3,WXf/90+WYf/40))).astype(np.float32),(OW,OH),interpolation=cv2.INTER_CUBIC)
    return np.clip(im+(cz*(.35+.9*im.mean(2)/255))[...,None]*np.array([1,.93,.74],np.float32),0,255)
FE=np.clip((np.arange(1080)-1004)/62,0,1)[None,:,None].astype(np.float32)
def cam(t):
    u=seg(t,3.72,5.30); u=u*u*u*(u*(u*6-15)+10); z=1.5+.07*(1-ss(seg(t,0,3.7))); z=z*(1-u)+1*u; x=372*(1-u)+1540*u+7*np.sin(t*.9)*(1-u); y=(170+780+6*np.sin(t*.7+1))*(1-u)+1170*u; return x,y,z
O=(1080,2340); vy,vx=np.mgrid[0:2340,0:1080].astype(np.float32); VIG=cl(1.18-((vx-540)/780)**2*.55-((vy-1140)/1575)**2*.75)[...,None]
C={}; os.makedirs('/tmp/en/bg',exist_ok=True); pos={}
for i in range(a0,a1):
    t=i/60; f=(360-N//2+i//2)%360; key=i//2
    if key not in C:
        C.clear(); w=np.zeros((OH,2080,3),np.float32); x,y,z=cam(t); left=x-540/z; right=x+540/z
        if left<1075: w[:,:1080]=izq(f)
        if right>1000:
            CON=False; r=frame(f).astype(np.float32); d=ss(seg(t,LAND+.45,LAND+.80))
            if d>0: CON=True; r=r*(1-d)+frame(f)*d
            if left<1075: w[:,1000:1080]=w[:,1000:1080]*(1-FE[:,1000:1080]*1)+r[:,:80]*FE[:,1000:1080]; w[:,1080:]=r[:,80:]
            else: w[:,1000:]=r
        else: MPOS=None
        C[key]=(np.clip(w,0,255).astype(np.uint8),MPOS)
    w,mp=C[key]; x,y,z=cam(t); k=z; src=w
    im=cv2.warpAffine(src,np.float32([[k,0,540-x*k],[0,k,1170-y*k]]),O,flags=cv2.INTER_LINEAR,borderMode=cv2.BORDER_REPLICATE).astype(np.float32)
    dk=ss(seg(t,3.6,5.0)); bl=3.0*(1-dk)
    if bl>.2: im=cv2.GaussianBlur(im,(0,0),bl)
    im=im*(np.array([1.38,1.02,.80],np.float32)*(1-dk)+dk)+np.array([20,9,3],np.float32)*(1-dk); lum=.60+.40*ss(seg(t,3.5,5.9)); lum*=1+.35*np.exp(-((t-1.85)/.35)**2); im=im*lum; im=im*(VIG*(1-dk)+dk); im*=ss(seg(t,0,.55))
    cv2.imwrite(f'/tmp/en/bg/{i:04d}.jpg',np.clip(im,0,255).astype(np.uint8),[1,95]); pos[i]=[*cam(t),*(mp or [])]
json.dump(pos,open(f'/tmp/en/pos_{a0}.json','w'))
