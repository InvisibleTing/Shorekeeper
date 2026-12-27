"""La mariposa del fondo (la forma de la entrada, con los colores de la ilustración): fondo_mariposa.webp, 384×256.
A la izquierda grande (256) y a la derecha pequeña (128), para que no se pixele de lejos. También arma las capas."""
import re,sys,subprocess
ROOT='/home/claude/shorekeeper/'
js=open(ROOT+'tools/splash_preview.html').read()
arr=lambda n:[float(x) for x in re.search(r'const '+n+r' = \[([^\]]*)\]',js).group(1).split(',')]
FO,HI,TA,PF,PH=[arr(x) for x in('FORE','HIND','TAIL','PALE_F','PALE_H')]
def P(p,s):
    f=lambda i:'%.3f,%.3f'%(s*p[i],p[i+1]); return 'M'+f(0)+''.join('C%s %s %s'%(f(i),f(i+2),f(i+4)) for i in range(2,len(p)-5,6))+'Z'
V=[[(.42,-.64,1.08,-1.24),(.44,-.46,.96,-.78),(.36,-.25,.71,-.42),(.40,-.80,.86,-1.30)],[(.32,.02,.63,.25),(.28,.15,.58,.48),(.18,.23,.44,.64)]]
o=''
for s in(-1,1):
    o+=f'<path d="{P(TA,s)}" fill="#8fe6ff" fill-opacity=".9" stroke="#e8fbff" stroke-width=".014"/><path d="{P(HI,s)}" fill="url(#h)" stroke="#eafcff" stroke-width=".018"/><path d="{P(PH,s)}" fill="#fff" fill-opacity=".45"/>'
    o+=f'<path d="{P(FO,s)}" fill="url(#f)" stroke="#eafcff" stroke-width=".020"/><path d="{P(PF,s)}" fill="#fff" fill-opacity=".42"/>'
    for l,y in((V[0],-.07),(V[1],.05)): o+=''.join(f'<path d="M{s*.06},{y}Q{s*a},{b} {s*c},{d}" fill="none" stroke="#2f8fd8" stroke-opacity=".55" stroke-width=".016"/>' for a,b,c,d in l)
    o+=''.join(f'<ellipse cx="{s*x}" cy="{y}" rx="{rx}" ry="{ry}" transform="rotate({s*35} {s*x} {y})" fill="#fff"/>' for x,y,rx,ry in((1.05,-1.16,.036,.11),(.92,-.94,.03,.075),(1.2,-1.33,.02,.055)))
    o+=f'<path d="M0,-.22Q{s*.04},-.6 {s*.22},-.92" fill="none" stroke="#dff6ff" stroke-width=".02"/>'
o+='<path d="M0,-.26Q.08,.08 0,.46Q-.08,.08 0,-.26Z" fill="#f2fcff" stroke="#3f9fe0" stroke-width=".014"/>'
g=lambda i,r:f'<radialGradient id="{i}" gradientUnits="userSpaceOnUse" cx="0" cy="0" r="{r}"><stop offset="0" stop-color="#fbffff"/><stop offset=".30" stop-color="#c4f7ff"/><stop offset=".58" stop-color="#6fe0fb"/><stop offset=".82" stop-color="#3fa6f4"/><stop offset="1" stop-color="#3f6cec"/></radialGradient>'
svg=lambda x,y,z:f'<svg x="{x}" y="{y}" width="{z}" height="{z}" viewBox="-1.75 -1.75 3.5 3.5"><use href="#m" filter="url(#g)" opacity=".75"/><use href="#m"/></svg>'
open('m.html','w').write(f'<body style="margin:0;background:transparent"><svg xmlns="http://www.w3.org/2000/svg" width="384" height="256"><defs>{g("h",1.12)}{g("f",2.0)}<filter id="g" x="-30%" y="-30%" width="160%" height="160%"><feGaussianBlur stdDeviation=".10"/></filter><g id="m">{o}</g></defs>{svg(0,0,256)}{svg(256,0,128)}</svg>')
subprocess.run(['google-chrome','--headless','--no-sandbox','--default-background-color=00000000','--window-size=384,256','--screenshot=mari.png','file://'+__import__('os').getcwd()+'/m.html'],stderr=subprocess.DEVNULL)
