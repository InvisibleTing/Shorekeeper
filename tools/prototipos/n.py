import numpy as np,cv2,subprocess,sys
K=720/309;A=cv2.imread('/tmp/gif/001.png');C=cv2.imread('/tmp/gif/045.png')
fr=[cv2.imread(f'/tmp/gif/{i:03}.png') for i in(1,8,15,22,29,36,43,50,57)]
# el cuadro con los ojos cerrados: el de menor contraste oscuro/rojizo en los ojos
def red(x): e=x[160:182,112:186].astype(int); return (e[...,2]-e[...,0]).clip(-60,99).mean()
rs=[red(x) for x in fr];C=fr[int(np.argmin(rs))];print(np.round(rs,1))
g=lambda x:cv2.cvtColor(x,6)
M=np.eye(2,3,dtype=np.float32);mk=np.zeros(A.shape[:2],np.uint8);mk[185:225,100:200]=255;mk[120:160,90:210]=255
_,M=cv2.findTransformECC(g(A),g(C),M,cv2.MOTION_AFFINE,(3,200,1e-6),mk,5);C=cv2.warpAffine(C,M,(309,553),flags=cv2.INTER_LINEAR+cv2.WARP_INVERSE_MAP)
def up(x):
    x=cv2.bilateralFilter(x,5,16,3);x=cv2.resize(x,(720,1288),interpolation=cv2.INTER_LANCZOS4);b=cv2.GaussianBlur(x,(0,0),2);return cv2.addWeighted(x,1.45,b,-.45,0)
A,C=up(A),up(C);H,W=A.shape[:2]
Y,X=np.mgrid[0:H,0:W].astype(np.float32);x=X/K;y=Y/K
def ss(a,b,v): t=np.clip((v-a)/(b-a),0,1);return t*t*(3-2*t)
def e(cx,cy,rx,ry,hard=0.): return 1-ss(hard,1,np.sqrt(((x-cx)/rx)**2+((y-cy)/ry)**2))
sin,cos,pi=np.sin,np.cos,np.pi
Me=np.maximum(e(129,170,24,15,.45),e(170,172,24,15,.45))[...,None]
Mh=e(148,150,120,105,.45);Mt=e(165,330,90,110,.1);Mhl=e(45,265,60,85);Mhr=e(205,240,45,50);Mhb=e(78,92,46,55,.1);Mv=e(215,185,40,45)
L=262+np.clip(y-425,0,200)*.36-np.clip(300-y,0,20)*.6;Mw=ss(288,302,y)*ss(0,16,x-L);Mw2=ss(330,350,y)*(1-ss(30,55,x))*(1-ss(370,390,y))*.6;Mf=e(55,480,85,100);Md=e(225,490,95,105);Mhand=e(215,300,40,50,.2)
def frame(t):
    b=sin(2*pi*t/4);dx=np.zeros_like(x);dy=np.zeros_like(x)
    dx+=Mt*.5*b;dy+=Mt*-1.9*b
    a=.018*sin(2*pi*t/8)+.006*sin(2*pi*t/4+1);dx+=Mh*(-(y-228)*a);dy+=Mh*((x-148)*a-.8*b)
    dx+=Mhl*2.4*sin(2*pi*t/4-y*.05);dy+=Mhl*2.6*sin(2*pi*t/4+x*.06)
    dx+=Mhr*2.6*sin(2*pi*t/2.6667-y*.06);dy+=Mhr*1.4*sin(2*pi*t/4+x*.05);dx+=Mv*1.4*sin(2*pi*t/4-y*.05)
    dy+=Md*2.6*sin(2*pi*t/4+x*.045);dx+=Md*2.2*sin(2*pi*t/4+y*.04)
    dy+=Mf*1.3*sin(2*pi*t/4+x*.05);dx+=Mf*1.5*sin(2*pi*t/8+y*.03);dy+=Mhand*-.7*b
    dx+=(Mw+Mw2)*(1.5*sin(y*.55+2*pi*t/2)+1.0*sin(y*.22-2*pi*t/2.6667))
    sx=x-dx;sy=y-dy
    f=.5+.5*sin(2*pi*t*11/8);m=e(268,145,44,46,.15);sx+=m*(x-268)*.5*f;sy+=m*(2.4*sin(2*pi*t/4))
    f=.5+.5*sin(2*pi*t/2.6667);sx+=Mhb*(x-98)*.10*f;sy+=Mhb*(y-112)*.05*f
    bl=0
    for t0 in(2.4,6.6):
        q=(t-t0)/.36
        if 0<q<1: bl=min(1,1.5*sin(pi*q))
    im=A if bl==0 else np.clip(A*(1-Me*bl)+C*(Me*bl),0,255).astype(np.uint8)
    o=cv2.remap(im,(sx*K).astype(np.float32),(sy*K).astype(np.float32),cv2.INTER_CUBIC,borderMode=cv2.BORDER_REPLICATE)
    return o
if sys.argv[1]=='v':
    p=subprocess.Popen('ffmpeg -v error -y -f rawvideo -pix_fmt bgr24 -s 720x1288 -r 30 -i - -c:v libx264 -crf 18 -pix_fmt yuv420p -movflags +faststart /mnt/user-data/outputs/fondo-nuevo-prueba.mp4'.split(),stdin=subprocess.PIPE)
    for i in range(240): p.stdin.write(frame(i/30).tobytes())
    p.stdin.close();p.wait()
else: cv2.imwrite('/tmp/ns.jpg',cv2.hconcat([frame(float(v)) for v in sys.argv[1:]]))
