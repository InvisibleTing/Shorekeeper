import cv2,numpy as np,sys
F=np.load('crop.npy');M=np.load('M.npy');L=442;PAD=150;H,W0=F.shape[1:3];W=W0+PAD
h=lambda A:np.vstack([A,[0,0,1]])
R=F[L].copy()
ss=lambda a,b,x:(lambda t:t*t*(3-2*t))(np.clip((x-a)/(b-a),0,1))
def handmask(f):
    m=((f[...,2].astype(int)>132)&(f[...,2].astype(int)>f[...,0].astype(int)-95)).astype(np.uint8); return m
# mano de referencia (para lo que se sale por la derecha), con la punta del índice completada
Re=np.zeros((H,W,3),np.uint8); Re[:,:W0]=R; Rm=np.zeros((H,W),np.uint8)
hm=handmask(R); hm[:, :400]=0; hm[:145]=0; hm[320:]=0
n,l,s,_=cv2.connectedComponentsWithStats(hm); hm=(l==1+s[1:,4].argmax()).astype(np.uint8)
hm=cv2.dilate(cv2.morphologyEx(hm,cv2.MORPH_CLOSE,np.ones((5,5),np.uint8)),cv2.getStructuringElement(cv2.MORPH_ELLIPSE,(5,5)))
Rm[:,:W0]=hm*255
S=4; big=cv2.resize(Re,None,fx=S,fy=S,interpolation=cv2.INTER_CUBIC); bm=cv2.resize(Rm,None,fx=S,fy=S)
top=[(478,168.0),(483,164),(487.5,161.5),(489.5,162),(489,166),(486.5,172),(483,179),(478,188.5)]
pts=np.array(top)*S+S/2; t=np.linspace(0,1,len(pts)); q=np.array([np.interp(np.linspace(0,1,60),t,cv2.GaussianBlur(pts[:,k:k+1].astype(np.float32),(1,3),.6)[:,0]) for k in(0,1)]).T.astype(np.int32)
fill=np.zeros(bm.shape,np.uint8); cv2.fillPoly(fill,[q],255); fill[:, :int(479*S)]=0
col=np.median(R[170:182,474:478].reshape(-1,3),0); 
big[fill>0]=col
cv2.polylines(big,[q],False,(110,50,45),S+1,cv2.LINE_AA); lm=np.zeros_like(bm); cv2.polylines(lm,[q],False,255,S+2,cv2.LINE_AA); lm[:, :int(479*S)]=0
bm=np.maximum(bm,np.maximum(fill,lm)); k=big[:, :int(479*S)]; k[:]=cv2.resize(Re,None,fx=S,fy=S,interpolation=cv2.INTER_CUBIC)[:, :int(479*S)]
Re=cv2.resize(big,(W,H),interpolation=cv2.INTER_AREA); Rm=cv2.resize(bm,(W,H),interpolation=cv2.INTER_AREA)
# deformación en el espacio de la mano: tabla radio de salida -> radio de origen
def table(pts,n=900):
    r=np.arange(n)*.5; s=np.interp(r,[p[0] for p in pts],[p[1] for p in pts]); return np.convolve(np.pad(s,12,'edge'),np.ones(25)/25,'valid')
G,K=float(sys.argv[2]),float(sys.argv[3])
def radial(x,y,c,d,tb,full,zero):
    vx,vy=x-c[0],y-c[1]; r=np.hypot(vx,vy)+1e-6; a=np.degrees(np.arccos(np.clip((vx*d[0]+vy*d[1])/r,-1,1)))
    w=1-ss(full,zero,a); src=np.interp(r,np.arange(len(tb))*.5,tb); k=1+(src/r-1)*w; k=np.where(r>440,1,k); return c[0]+vx*k,c[1]+vy*k
r1=205; T1=table([(0,0),(r1,r1/G),(355,355),(450,450)])
r2=45+121*K; T2=table([(0,0),(45,45),(r2,166),(250,250),(450,450)])
r3=22+65*.66; T3=table([(0,0),(22,22),(r3,87),(135,135),(450,450)])
PS,PC=.79,(345,297)
def slim(x,y):
    ax,ay=.963,-.27; vx,vy=x-PC[0],y-PC[1]; t=vx*ax+vy*ay; n=-vx*ay+vy*ax; a=np.abs(n)
    s=np.interp(a,[0,40*PS,120,900],[0,40,120,900]); w=ss(-105,-58,t)*(1-ss(45,105,t)); d=(s-a)*np.sign(n)*w-9*np.exp(-((t+40)/24)**2-((n+34)/26)**2)
    return x-ay*d, y+ax*d
def warp(x,y):
    x,y=radial(x,y,(298,348),(.78,-.62),T1,34,78)
    x,y=slim(x,y)
    x,y=radial(x,y,(385,290),(.6,-.8),T2,62,105)
    return radial(x,y,(426,234),(-.48,-.877),T3,24,50)
HM=Rm
SS=2; gy,gx=np.mgrid[0:H*SS,0:W0*SS].astype(np.float32); gx=(gx+.5)/SS-.5; gy=(gy+.5)/SS-.5
feather=np.clip((np.arange(W)-476)/3,0,1)[None,:,None]
def do(i):
    f=F[i]; T=(h(M[i])@np.linalg.inv(h(M[L])))
    m=cv2.warpAffine(Rm,T[:2],(W,H),flags=cv2.INTER_LINEAR); s=cv2.warpAffine(Re,T[:2],(W,H),flags=cv2.INTER_CUBIC)
    # cielo a la derecha del borde: el de al lado, sin la mano, reflejado
    im=(cv2.dilate(cv2.warpAffine(HM,T[:2],(W,H))[:,:W0],np.ones((13,13)))>20).astype(np.uint8)*255; im[:,:W0-165]=0
    cl=cv2.inpaint(f,im,5,cv2.INPAINT_TELEA); e=cv2.copyMakeBorder(cl,0,0,0,PAD,cv2.BORDER_REFLECT_101)
    e[:,W0:]=cv2.GaussianBlur(e,(0,0),2.5)[:,W0:]; e[:,:W0]=f
    a=(m/255.)[...,None]*feather; e=(e*(1-a)+s*a)
    I=np.linalg.inv(T); x=I[0,0]*gx+I[0,1]*gy+I[0,2]; y=I[1,0]*gx+I[1,1]*gy+I[1,2]
    x,y=warp(x,y); u=T[0,0]*x+T[0,1]*y+T[0,2]; v=T[1,0]*x+T[1,1]*y+T[1,2]
    o=cv2.remap(e.astype(np.float32),u.astype(np.float32),v.astype(np.float32),cv2.INTER_CUBIC,borderMode=cv2.BORDER_REPLICATE)
    return np.clip(cv2.resize(o,(W0,H),interpolation=cv2.INTER_AREA),0,255).astype(np.uint8)
if __name__=='__main__' and sys.argv[1]=='t':
    r=[np.vstack([F[i],do(i)]) for i in (0,140,300,442)]; cv2.imwrite('t.jpg',np.hstack([x[:, 120:] for x in r]))
