import numpy as np,cv2,subprocess,sys
im=cv2.imread('/tmp/fondo.png');H,W=im.shape[:2]
Y,X=np.mgrid[0:H,0:W].astype(np.float32)
def ss(a,b,x): t=np.clip((x-a)/(b-a),0,1);return t*t*(3-2*t)
def e(cx,cy,rx,ry,hard=.0):
    return 1-ss(hard,1,np.sqrt(((X-cx)/rx)**2+((Y-cy)/ry)**2))
sin,cos,pi=np.sin,np.cos,np.pi
Mh=e(262,372,215,165,.45); Mt=e(455,600,185,210,.1); Mha=e(612,560,120,135,.35)
Mr=e(415,440,75,115); Ml=e(100,560,165,140); Mb=e(110,790,210,200); Mrr=e(600,705,85,75); Msk=e(470,900,130,150); Mhb=e(270,480,150,90)
Mw=ss(835,880,Y)*ss(500,600,X); Mbig=e(500,120,270,190,.2); Mfl=e(130,320,120,90)
B=[(585,412,72,60,0.0,8.3),(695,622,70,70,1.7,7.4),(493,243,58,62,3.1,9.1),(257,218,42,36,.6,10),(182,884,50,48,2.2,8),(711,928,30,28,4,9.5),(36,482,28,30,5,9)]
def frame(t):
    dx=np.zeros_like(X);dy=np.zeros_like(X)
    b=sin(2*pi*t/4.0)
    dx+=Mt*1.4*b; dy+=Mt*-4.2*b
    a=.020*sin(2*pi*t/8)+.007*sin(2*pi*t/4+1)
    dx+=Mh*(-(Y-478)*a); dy+=Mh*((X-325)*a-1.6*b)
    a2=.020*sin(2*pi*t/8+.8); dx+=Mha*(-(Y-745)*a2); dy+=Mha*((X-470)*a2-1.5*b)
    w1=sin(2*pi*t/2.6667-Y*.030); w2=sin(2*pi*t/4+X*.022)
    dx+=Mr*6.5*w1; dy+=Mr*1.5*w1
    dx+=Mhb*3*sin(2*pi*t/4-Y*.03)
    dx+=Ml*3*w2; dy+=Ml*9*sin(2*pi*t/4+X*.020)
    dx+=Mb*4*sin(2*pi*t/4+Y*.02); dy+=Mb*7*sin(2*pi*t/4+X*.018+1)
    dy+=Mrr*8*sin(2*pi*t/2.6667+X*.05); dx+=Msk*4*sin(2*pi*t/4+Y*.02)
    dy+=Mfl*3*sin(2*pi*t/4+X*.03)
    dx+=Mw*(3.2*sin(Y*.22+2*pi*t/2)+2*sin(Y*.09-2*pi*t/2.6667)); dy+=Mw*1.2*sin(X*.05+2*pi*t/2)
    k=.035*sin(2*pi*t/8); dx+=Mbig*(X-575)*k; dy+=Mbig*(Y-210)*k*.6
    sx=X-dx; sy=Y-dy
    for cx,cy,rx,ry,ph,sp in B:
        n=round(sp*8/(2*pi)); f=.5+.5*sin(2*pi*t*n/8+ph)
        m=e(cx,cy,rx*1.3,ry*1.3,.15); bob=2.5*sin(2*pi*t/4+ph)
        sx+=m*(X-cx)*.50*f; sy+=m*(-bob+(Y-cy)*-.06*f)
    bl=0
    for t0 in(2.6,6.4):
        q=(t-t0)/.34
        if 0<q<1: bl=sin(pi*q)
    if bl>0:
        for cx,cy,rx,ry,an in EYES:
            c,q2=cos(an),sin(an); U=(X-cx)*c+(Y-cy)*q2; V=-(X-cx)*q2+(Y-cy)*c
            m=1-ss(0,1,np.sqrt((U/rx)**2+(V/ry)**2)); d=m*V*.62*bl
            sx+=-q2*d; sy+=c*d
    return cv2.remap(im,sx.astype(np.float32),sy.astype(np.float32),cv2.INTER_CUBIC,borderMode=cv2.BORDER_REPLICATE)
EYES=[(288,390,26,15,-.66),(327,367,14,11,-.6)]
if __name__=='__main__':
    if sys.argv[1]=='v':
        p=subprocess.Popen('ffmpeg -v error -y -f rawvideo -pix_fmt bgr24 -s 760x1024 -r 30 -i - -c:v libx264 -crf 17 -pix_fmt yuv420p -movflags +faststart /tmp/mov/mov.mp4'.split(),stdin=subprocess.PIPE)
        for i in range(240): p.stdin.write(frame(i/30).tobytes())
        p.stdin.close();p.wait()
    else:
        fs=[frame(float(x)) for x in sys.argv[1:]]; cv2.imwrite('/tmp/mov/s.jpg',cv2.hconcat(fs))
