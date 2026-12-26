import cv2,numpy as np
fig=(cv2.imread('fig.png',0)>0).astype(np.float32); skin=(cv2.imread('skin.png',0)>0).astype(np.float32); H,W=fig.shape
fig[300:505,60:112]=0; fig[330:480,60:122]=0
fig[460:600,560:700]=cv2.dilate(fig[460:600,560:700],np.ones((9,9)))
yy,xx=np.mgrid[0:H,0:W].astype(np.float32)
def poly(pts,f): m=np.zeros((H,W),np.float32); cv2.fillPoly(m,[np.array(pts)],1.0); return cv2.GaussianBlur(m,(0,0),f)
keep=np.zeros((H,W),np.float32) # rostro, cuello y brazo quietos
cv2.fillPoly(keep,[np.array([(268,385),(300,365),(345,360),(360,400),(350,440),(330,465),(345,500),(300,500),(270,470),(255,430)])],1.0)
keep=np.maximum(keep,skin); keep[830:]=0; keep[620:,:380]=0
keep=cv2.GaussianBlur(cv2.dilate(keep,cv2.getStructuringElement(cv2.MORPH_ELLIPSE,(19,19))),(0,0),6)
hair=np.maximum.reduce([poly([(366,352),(392,362),(414,402),(432,455),(418,484),(388,482),(368,468),(372,440),(376,400)],9)*1.0,
 poly([(215,420),(255,400),(285,470),(320,520),(270,520),(210,480)],9)*.8,
 poly([(0,480),(110,500),(150,400),(230,440),(235,500),(150,580),(230,600),(260,650),(130,655),(110,600),(0,620)],14)*1.0,
 poly([(40,265),(110,290),(100,330),(50,300)],8)*.6])
cloth=np.maximum.reduce([poly([(0,590),(120,610),(230,720),(300,760),(300,1000),(0,1000)],22)*1.0,
 poly([(495,675),(560,670),(645,700),(630,750),(590,745),(530,712)],8)*1.0,
 poly([(655,440),(760,375),(760,420),(680,450)],8)*.7, poly([(690,560),(760,540),(760,590)],8)*.5,
 poly([(440,770),(560,800),(590,910),(440,1010),(330,1010),(350,860)],26)*.6, poly([(225,500),(270,520),(270,640),(330,680),(300,690),(230,620)],9)*.45])
hair*=1-np.clip(keep,0,1); cloth*=1-np.clip(keep,0,1)
wing=poly([(300,30),(450,80),(560,200),(560,60),(620,0),(670,0),(670,90),(600,190),(690,200),(680,270),(560,280),(460,220),(340,120)],16)
fore=poly([(0,880),(150,940),(330,1024),(0,1024)],20)
depth=np.maximum.reduce([cv2.GaussianBlur(cv2.dilate(fig,cv2.getStructuringElement(cv2.MORPH_ELLIPSE,(19,19))),(0,0),8)*.78,wing*.40,fore*1.0,np.full((H,W),.12,np.float32)])
water=np.clip((yy-832)/30,0,1)*np.clip((xx-470)/90,0,1); depth=depth*(1-water)+np.maximum(.12+.6*np.clip((yy-832)/190,0,1),0)*water
o=np.dstack([hair,cloth,depth]);o=np.clip(cv2.GaussianBlur(o.astype(np.float32),(0,0),2),0,1)
cv2.imwrite('mask.png',cv2.resize((o*255).astype(np.uint8),(380,512),interpolation=cv2.INTER_AREA))
im=cv2.imread('plate.png'); cv2.imwrite('v2.jpg',np.hstack([(o*255).astype(np.uint8),(im*.45+o*140).astype(np.uint8)]))
