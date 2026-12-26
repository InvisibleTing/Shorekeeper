import cv2,numpy as np
im=cv2.imread('/tmp/fondo.jpg'); 
from PIL import Image
im=np.array(Image.open('/home/claude/shorekeeper/app/src/main/res/drawable-nodpi/fondo.webp').convert('RGB'))[:,:,::-1].copy()
H,W=im.shape[:2]; yy,xx=np.mgrid[0:H,0:W].astype(np.float32)
# --- mariposas: cx,cy,rx,ry
B=[(588,408,68,60),(699,620,64,66),(492,238,56,52),(255,215,36,32),(178,885,46,44),(711,927,26,26),(36,478,26,28)]
m=np.zeros((H,W),np.uint8)
for x,y,a,b in B: cv2.ellipse(m,(x,y),(a,b),0,0,360,255,-1)
# solo lo brillante respecto del fondo suavizado
g=cv2.cvtColor(im,cv2.COLOR_BGR2GRAY).astype(np.float32)
plate=cv2.inpaint(im,m,5,cv2.INPAINT_TELEA)
soft=cv2.GaussianBlur(plate,(0,0),7); mf=cv2.GaussianBlur((m>0).astype(np.float32),(0,0),2)[...,None]
plate=(plate*(1-mf)+soft*mf)
rng=np.random.default_rng(3); plate=np.clip(plate+mf*cv2.GaussianBlur(rng.normal(0,14,(H,W)).astype(np.float32),(0,0),1.2)[...,None],0,255)
diff=np.clip(im.astype(np.float32)-plate,0,255)
w=np.zeros((H,W),np.float32)
for x,y,a,b in B:
    d=np.sqrt(((xx-x)/a)**2+((yy-y)/b)**2); w=np.maximum(w,np.clip((1.0-d)/0.18,0,1))
diff*=w[...,None]; diff[diff.max(2)<7]=0
cv2.imwrite('plate.png',plate.astype(np.uint8)); cv2.imwrite('fly.png',diff.astype(np.uint8))
# --- figura
gc=np.full((H,W),cv2.GC_PR_BGD,np.uint8)
pr=np.array([(50,270),(150,262),(240,285),(365,320),(362,365),(430,400),(440,500),(490,540),(500,640),(560,545),(630,480),(685,475),(685,520),(600,590),(500,750),(560,800),(580,905),(440,1024),(270,1024),(280,900),(0,900),(0,600),(130,600),(0,540),(0,510),(110,520),(140,420),(105,340)])
cv2.fillPoly(gc,[pr],cv2.GC_PR_FGD)
sure=[[(170,310),(330,330),(350,380),(330,450),(420,520),(460,600),(480,700),(440,900),(300,1000),(330,800),(320,600),(230,470),(160,420)],[(400,690),(470,740),(590,580),(620,530),(570,555),(460,690)]]
for s in sure: cv2.fillPoly(gc,[np.array(s)],cv2.GC_FGD)
gc[0:240]=cv2.GC_BGD; gc[:,700:]=cv2.GC_BGD; gc[200:800,640:][gc[200:800,640:]!=cv2.GC_PR_FGD]=cv2.GC_BGD
b1=np.zeros((1,65));b2=np.zeros((1,65)); cv2.grabCut(im,gc,None,b1,b2,6,cv2.GC_INIT_WITH_MASK)
fig=((gc==1)|(gc==3)).astype(np.uint8); fig=cv2.morphologyEx(fig,cv2.MORPH_OPEN,np.ones((3,3)))
n,l,st,_=cv2.connectedComponentsWithStats(fig); fig=(l==1+np.argmax(st[1:,4])).astype(np.uint8)
hsv=cv2.cvtColor(im,cv2.COLOR_BGR2HSV); b,gg,r=[im[...,i].astype(np.float32) for i in range(3)]
skin=((r>gg*0.98)&(r>120)&(r>b*0.80)&(fig>0)).astype(np.uint8); skin=cv2.morphologyEx(skin,cv2.MORPH_CLOSE,np.ones((9,9)));skin=cv2.morphologyEx(skin,cv2.MORPH_OPEN,np.ones((5,5)))
cv2.imwrite('fig.png',fig*255); cv2.imwrite('skin.png',skin*255)
v=np.hstack([plate.astype(np.uint8),diff.astype(np.uint8),cv2.cvtColor(fig*255,cv2.COLOR_GRAY2BGR),cv2.cvtColor(skin*255,cv2.COLOR_GRAY2BGR)])
cv2.imwrite('v.jpg',cv2.resize(v,None,fx=.6,fy=.6))
