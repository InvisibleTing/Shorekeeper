import sys; MODE=sys.argv[1]; sys.argv=['x','x','0.83','0.70']
import cv2,numpy as np,subprocess
from fix import *
c=cv2.VideoCapture('/mnt/user-data/uploads/fondo_animado_v3.mp4'); A0,B0,K=0,466,40
# máscara completa de la mano en el espacio de referencia (vieja) y ya acortada (nueva)
g=handmask(R); g[:140]=0; g[352:]=0; g[:,:292]=0
n,l,s,_=cv2.connectedComponentsWithStats(cv2.morphologyEx(g,cv2.MORPH_OPEN,np.ones((3,3),np.uint8))); g=(l==l[300,350]).astype(np.uint8)*255
old=np.zeros((H,W),np.uint8); old[:,:W0]=g; old=np.maximum(old,Rm); old=cv2.morphologyEx(old,cv2.MORPH_CLOSE,np.ones((9,9),np.uint8))
import fix; fix.HM=old
yy,xx=np.mgrid[0:H,0:W].astype(np.float32); u,v=warp(xx,yy); new=cv2.remap(old,u.astype(np.float32),v.astype(np.float32),cv2.INTER_LINEAR)
E=lambda r:cv2.getStructuringElement(cv2.MORPH_ELLIPSE,(2*r+1,2*r+1))
zz=np.maximum(old,new); cv2.circle(zz,(296,300),42,255,-1); cv2.circle(zz,(290,350),34,255,-1); zone=cv2.GaussianBlur(cv2.dilate(zz,E(13)),(0,0),5)
BR=np.load('br.npy'); lm=np.zeros((H,W0),np.uint8)
def ln(p,w): cv2.polylines(lm,[np.array(p,np.int32)],False,255,w,cv2.LINE_AA)
ln([(442,46),(432,62),(426,80),(423,92),(417,115),(411,128),(402,142),(397,158),(392,170)],15)
cv2.fillPoly(lm,[np.array([(380,104),(404,103),(422,90),(424,104),(404,116),(400,124),(386,130),(379,126)])],255)
ln([(356,220),(367,206),(380,194)],15); ln([(383,184),(383,186)],14); ln([(340,236),(352,224)],10)
def clean(i):
    f=F[i]; dx,dy=BR[i,1]-374,BR[i,2]-98; m=cv2.warpAffine(lm,np.float32([[1,0,dx],[0,1,dy]]),(W0,H))
    T=(h(M[i])@np.linalg.inv(h(M[L])))[:2]; hd=cv2.dilate(cv2.warpAffine(old,T,(W,H))[:,:W0],np.ones((5,5)))
    z=f.astype(int); cy=((z[...,2]<z[...,1]-45)&(z[...,0]>205)&(z[...,1]>185)).astype(np.uint8); cy=cv2.dilate(cy,np.ones((3,3)))
    m=((cv2.dilate(m,E(4))>60)&(hd<30)&((cy==0)|(np.arange(H)[:,None]>150))).astype(np.float32)
    bad=np.maximum(m,(cv2.dilate(hd,E(2))>30)); k=1-bad; G=lambda z,s:cv2.GaussianBlur(z,(0,0),s); f1=f.astype(np.float32); q=np.zeros_like(f1); wt=np.zeros((H,W0,1),np.float32)
    for s in (5,10,22):      # primero lo cercano; más lejos solo donde no alcanza
        d=G(k,s)[...,None]; v=G(f1*k[...,None],s)/np.maximum(d,1e-4); g=np.clip(d*6,0,1)*(1-wt); q+=v*g; wt+=g
    q/=np.maximum(wt,1e-4); a=G(m,1.6)[...,None]*(cv2.dilate(hd,E(1))<30)[...,None]
    return np.clip(f1*(1-a)+q*a+.5,0,255).astype(np.uint8)
def full(f,i):
    F[i]=clean(i)
    T=(h(M[i])@np.linalg.inv(h(M[L])))[:2]; a=cv2.warpAffine(zone,T,(W,H),flags=cv2.INTER_LINEAR,borderMode=cv2.BORDER_REPLICATE)[:,:W0,None]/255.
    o=f.copy(); o[860:1360,600:1080]=np.clip(F[i]*(1-a)+do(i)*a+.5,0,255).astype(np.uint8); return o
dis=cv2.DISOpticalFlow_create(cv2.DISOPTICAL_FLOW_PRESET_MEDIUM)
Y,X=np.mgrid[0:2340,0:1080].astype(np.float32)
def flow(a,b):
    p=[cv2.resize(cv2.cvtColor(z,cv2.COLOR_BGR2GRAY),(540,1170),interpolation=cv2.INTER_AREA) for z in (a,b)]
    f=dis.calc(p[0],p[1],None); f=cv2.GaussianBlur(cv2.medianBlur(f,5),(0,0),5); return cv2.resize(f,(1080,2340))*2
def morph(a,b,w):
    fa,fb=flow(a,b),flow(b,a)
    pa=cv2.remap(a,X-w*fa[...,0],Y-w*fa[...,1],cv2.INTER_CUBIC,borderMode=cv2.BORDER_REPLICATE)
    pb=cv2.remap(b,X-(1-w)*fb[...,0],Y-(1-w)*fb[...,1],cv2.INTER_CUBIC,borderMode=cv2.BORDER_REPLICATE)
    return cv2.addWeighted(pa,1-w,pb,w,0)
def rd(i): c.set(cv2.CAP_PROP_POS_FRAMES,i); return c.read()[1]
if MODE=='t':
    x=[full(rd(i),i) for i in (0,140,300,442)]; cv2.imwrite('t.jpg',np.hstack([z[860:1360,720:] for z in x]))
    j=20; a,b=full(rd(B0+j),B0+j),full(rd(A0+j),A0+j); m=morph(a,b,.5); cv2.imwrite('mm.jpg',cv2.resize(np.hstack([z[500:2100] for z in (a,m,b)]),None,fx=.5,fy=.5))
else:
    p=subprocess.Popen(['ffmpeg','-y','-loglevel','error','-f','rawvideo','-pix_fmt','bgr24','-s','1080x2340','-r','30','-i','-','-c:v','libx264','-preset','veryfast','-crf','10','-pix_fmt','yuv420p','master.mp4'],stdin=subprocess.PIPE)
    head=[]; ss1=lambda t:t*t*(3-2*t)
    for i in range(B0+K):
        f=full(c.read()[1],i)
        if i<A0+K: head.append(f); continue
        if i>=B0: j=i-B0; f=morph(f,head[j],ss1((j+1)/(K+1)))
        p.stdin.write(f.tobytes())
        if i%60==0: print(i,flush=True)
    p.stdin.close(); p.wait(); print('fin')
