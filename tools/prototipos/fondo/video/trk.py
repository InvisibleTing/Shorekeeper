import cv2,numpy as np
c=cv2.VideoCapture('/mnt/user-data/uploads/fondo_animado_v3.mp4'); F=[]
while True:
    ok,f=c.read()
    if not ok: break
    F.append(f[860:1360,600:1080])
F=np.array(F); np.save('crop.npy',F); print(F.shape)
# plantilla: palma en el cuadro 0
r=F[0]; g0=cv2.cvtColor(r,cv2.COLOR_BGR2GRAY)
# puntos sobre la palma/pulgar (coordenadas recorte: palma ~ x 310-440, y 260-370)
m=np.zeros_like(g0); m[230:360,305:440]=255
hsv=cv2.cvtColor(r,cv2.COLOR_BGR2HSV); skin=((hsv[...,2]>200)&(hsv[...,1]<70)).astype(np.uint8)*255
skin=cv2.dilate(skin,np.ones((7,7)));p0=cv2.goodFeaturesToTrack(g0,80,0.01,5,mask=cv2.bitwise_and(m,skin)); print(len(p0))
M=[];prev=g0;p=p0.copy();
for i,f in enumerate(F):
    g=cv2.cvtColor(f,cv2.COLOR_BGR2GRAY)
    q,st,e=cv2.calcOpticalFlowPyrLK(g0,g,p0,p.copy(),winSize=(31,31),maxLevel=4,flags=cv2.OPTFLOW_USE_INITIAL_FLOW)
    ok=st[:,0]==1; A,inl=cv2.estimateAffinePartial2D(p0[ok],q[ok],ransacReprojThreshold=1.5); M.append(A); p=cv2.transform(p0,A).astype(np.float32)
    if i%50==0: print(i,int(inl.sum()),np.round(A,3).tolist())
M=np.array(M); np.save('M.npy',M)
c=M@np.array([400,300,1.]); print('x',c[:,0].min(),c[:,0].argmin(),c[:,0].max(),'y',c[:,1].min(),c[:,1].max(),'esc',np.hypot(M[:,0,0],M[:,1,0]).min(),np.hypot(M[:,0,0],M[:,1,0]).max(),'ang',np.degrees(np.arctan2(M[:,1,0],M[:,0,0])).min(),np.degrees(np.arctan2(M[:,1,0],M[:,0,0])).max())
print('suavidad',np.abs(np.diff(c,axis=0)).max(0)); L=c[:,0].argmin()
o=[cv2.resize(F[k],None,fx=1.4,fy=1.4) for k in (0,int(L))]; cv2.imwrite('left.png',np.hstack(o))
# cielo: cuánto cambia alrededor
print('cielo var',F[:, 60:150, 200:330].astype(float).std(0).mean())
