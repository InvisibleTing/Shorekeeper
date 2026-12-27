"""Quita la mariposa pegada al ala grande (parecía una flor de loto) de fondo_capa y fondo, y continúa la cinta."""
import cv2,numpy as np
from PIL import Image
R='/home/claude/shorekeeper/app/src/main/res/drawable-nodpi/'
rd=lambda n: np.array(Image.open(R+n).convert('RGB'))[:,:,::-1].copy()
Z=lambda pts:np.array([(360+x/2,120+y/2) for x,y in pts],np.float32)
petals=[[(268,120),(296,120),(300,190),(292,262),(262,262),(256,190)],            # pétalo de arriba
 [(186,205),(212,196),(232,206),(250,232),(268,262),(268,292),(236,290),(212,262),(204,230),(186,226)],
 [(156,292),(172,284),(210,276),(262,282),(272,300),(250,322),(210,324),(180,310)],
 [(258,284),(270,262),(300,252),(340,250),(338,272),(312,290),(280,304),(280,356),(256,356)]]
def fix(im,name):
    m=np.zeros(im.shape[:2],np.uint8)
    for p in petals: cv2.fillPoly(m,[np.round(Z(p)).astype(np.int32)],255)
    m=cv2.dilate(m,cv2.getStructuringElement(cv2.MORPH_ELLIPSE,(5,5)))
    out=cv2.inpaint(im,m,7,cv2.INPAINT_TELEA)
    f=cv2.GaussianBlur((m>0).astype(np.float32),(0,0),1.2)[...,None]
    soft=cv2.GaussianBlur(out,(0,0),3.2).astype(np.float32); n=cv2.GaussianBlur(np.random.default_rng(5).normal(0,9,im.shape[:2]).astype(np.float32),(0,0),.9)[...,None]
    out=out*(1-f)+(soft+n)*f
    # la cinta sigue por donde estaba la mariposa
    lay=np.zeros((im.shape[0]*4,im.shape[1]*4),np.uint8); a,b,c,d=Z([(184,216),(236,222),(262,268),(334,266)]); t=np.linspace(0,1,60)[:,None]
    c1=((1-t)**3*a+3*(1-t)**2*t*b+3*(1-t)*t*t*c+t**3*d); cv2.polylines(lay,[np.round(c1*4).astype(np.int32)],False,255,5,cv2.LINE_AA)
    l=cv2.resize(lay,(im.shape[1],im.shape[0]),interpolation=cv2.INTER_AREA).astype(np.float32)[...,None]/255
    out=out*(1-.8*l)+np.array([255,222,214],np.float32)*.8*l
    for x,y,r in((222,226,1.6),(268,256,1.9),(306,268,1.3)):
        q=Z([(x,y)])[0]; yy,xx=np.mgrid[0:im.shape[0],0:im.shape[1]]; g=np.exp(-((xx-q[0])**2+(yy-q[1])**2)/(2*r*r))[...,None]; out=out*(1-.8*g)+255*.8*g
    out=np.clip(out,0,255).astype(np.uint8); Image.fromarray(out[:,:,::-1]).save(name+'.png'); return out
cap=rd('fondo_capa.webp'); fon=rd('fondo.webp'); a=fix(cap,'plate'); b=fix(fon,'fondo2')
cv2.imwrite('x.jpg',cv2.resize(np.hstack([im[120:380,360:640] for im in(cap,a,b)]),None,fx=2,fy=2))
