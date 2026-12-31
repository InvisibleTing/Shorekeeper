s=open('/home/claude/shorekeeper/tools/splash_preview.html').read()
def r(a,b,n=1):
    global s
    assert s.count(a)==n,(a[:60],s.count(a)); s=s.replace(a,b)
s=s.replace("../app/src/main/res","/home/claude/shorekeeper/app/src/main/res"); r('width="540" height="1170"','width="720" height="1560"')
import re
s=re.sub(r'<img id="fondo"[^>]*>','<img id="sin" src="sin.png" style="display:none"><img id="con" src="con.png" style="display:none"><img id="arr" src="arriba.png" style="display:none"><img id="aba" src="abajo.png" style="display:none">',s)
r("const TOTAL = 5.75;","const TOTAL = 8.0;")
i=s.index("function render(t0){"); 
s=s[:i]+r'''
// ── El vuelo hasta la mano: puntos en coordenadas de la imagen (1080×2340) ──
const UP=4.10, LAND=6.45, END=8.0, FIN=[836.6,843.4], ROT=0.059, AX=Math.atan2(-0.954,-0.301);
const PTS=[[540,877],[490,570],[290,500],[185,860],[235,1310],[500,1545],[800,1420],[905,1120],FIN];
const ROUTE=(()=>{ // curva suave por todos los puntos, medida por longitud
  const P=PTS, n=P.length, g=(i)=>P[Math.max(0,Math.min(n-1,i))], out=[];
  for(let i=0;i<n-1;i++) for(let k=0;k<80;k++){ const t=k/80,a=g(i-1),b=g(i),c=g(i+1),d=g(i+2); out.push([0,1].map(j=>0.5*((2*b[j])+(-a[j]+c[j])*t+(2*a[j]-5*b[j]+4*c[j]-d[j])*t*t+(-a[j]+3*b[j]-3*c[j]+d[j])*t*t*t))); }
  out.push(FIN); const L=[0]; for(let i=1;i<out.length;i++) L.push(L[i-1]+Math.hypot(out[i][0]-out[i-1][0],out[i][1]-out[i-1][1])); return {p:out,L};
})();
function onRoute(u){ const {p,L}=ROUTE, d=clamp01(u)*L[L.length-1]; let i=1; while(i<L.length-1&&L[i]<d) i++; const f=(d-L[i-1])/(L[i]-L[i-1]||1); return [p[i-1][0]+(p[i][0]-p[i-1][0])*f,p[i-1][1]+(p[i][1]-p[i-1][1])*f]; }
// arranca despacio, vuela parejo y frena al llegar
const VEL=(()=>{ const N=400,a=[0]; for(let i=1;i<=N;i++){ const x=(i-.5)/N; a.push(a[i-1]+Math.min(1,0.18+x/0.20)*Math.min(1,0.05+Math.pow((1-x)/0.42,1.25))); } return a.map(v=>v/a[N]); })();
const prog=t0=>{ const x=seg(t0,UP,LAND)*400,i=Math.min(399,Math.floor(x)); return VEL[i]+(VEL[i+1]-VEL[i])*(x-i); };
// rumbo sin saltos (la mariposa gira por la izquierda): 0 = mirando arriba
const HEAD=(()=>{ const h=[]; let prev=0; for(let i=0;i<=300;i++){ const a=onRoute(i/300-0.012),b=onRoute(i/300+0.012); let q=Math.atan2(b[0]-a[0],-(b[1]-a[1])); while(q-prev>Math.PI) q-=2*Math.PI; while(q-prev<-Math.PI) q+=2*Math.PI; h.push(q); prev=q; } return h; })();
const LASTA=-2*Math.PI+(-0.301<0?-0.306:0)+ROT;
function heading(u){ const x=clamp01(u)*300,i=Math.min(299,Math.floor(x)),q=HEAD[i]+(HEAD[i+1]-HEAD[i])*(x-i), s0=easeInOut(seg(u,0,0.10)), e=easeInOut(seg(u,0.86,1)); return (q*s0)*(1-e)+LASTA*e; }
// las dos alas de la mariposa de la poza, dobladas cada una por su lado
const N_=[0.954,-0.301], A_=[-0.301,-0.954];
function sprite(g,x,y,size,rot,th,al,add){ if(al<=0.01) return; g.save(); g.translate(x,y); g.rotate(rot); g.scale(size/2,size/2); const ga=g.globalAlpha; g.globalAlpha=ga*al;
  for(const [id,sg] of [['aba',-1],['arr',1]]){ const l=Math.max(0.16,sg>0?0.30+0.82*th:1.24-0.62*th), sw=(sg>0?0.16:-0.20)*(th-0.70);
    const a=A_[0]*A_[0]+(N_[0]*l+A_[0]*sw)*N_[0], c=A_[0]*A_[1]+(N_[0]*l+A_[0]*sw)*N_[1], b=A_[1]*A_[0]+(N_[1]*l+A_[1]*sw)*N_[0], d=A_[1]*A_[1]+(N_[1]*l+A_[1]*sw)*N_[1];
    g.save(); g.transform(a,b,c,d,0,0); g.drawImage(document.getElementById(id),-236,-306); g.restore(); }
  g.restore(); }
const FFLY=(()=>{ const r=rng(515); return Array.from({length:34},()=>[r(),r(),r(),r(),0.8+r()*1.3]); })(), LEAF=(()=>{ const r=rng(616); return Array.from({length:13},()=>[r(),r(),r(),r()]); })();
const CAM=i=>{ const p=POS[i]; return p; };
const TRAIL=(()=>{ const r=rng(303); return Array.from({length:150},()=>[r(),r()*2-1,r()*2-1,0.5+r(),r()]); })();
function halo(g,x,y,R,c,a){ if(a<=0.004) return; const q=g.createRadialGradient(x,y,0,x,y,R); q.addColorStop(0,rgba(c,a)); q.addColorStop(0.35,rgba(c,a*0.38)); q.addColorStop(1,rgba(c,0)); g.fillStyle=q; g.fillRect(x-R,y-R,2*R,2*R); }
'''+s[i:]
r("  const exit = seg(t, 3.85, 4.2);","  const exit = 0, k = w/1080;")
i=s.index("  // fondo de la app al final"); j=s.index("  // estrellas del cielo",i)
s=s[:i]+'''  // el fondo ya viene animado y con la cámara puesta (mundo.py)
  const fi=Math.max(0,Math.min(451,Math.round(t0*60))), C0=CAM(0), CC=CAM(fi), pond=seg(t0,3.5,4.6), zoom=1;
  ctx.globalAlpha=1; ctx.drawImage(window.BGI,0,0,w,h);
  const IX = x => x*k, IY = y => y*k;                                          // destino: coordenadas de la poza
  const SX = (x,f) => 0;
  window.YB=((242-CC[1])*CC[2]+1170)*k;
  // luciérnagas y hojas que caen, por delante del agua
  ctx.globalCompositeOperation='lighter';
  for (const m of FFLY){ const pr=0.55+0.45*Math.min(1,m[3]), X=((m[0]*w*1.5-(CC[0]-C0[0])*pr*k*1.1+Math.sin(t0*m[4]*0.7+m[3]*9)*26*k)%(w*1.2)+w*1.2)%(w*1.2)-w*0.1, Y=(0.22+0.74*m[1])*h-t0*16*k*m[3]+Math.sin(t0*m[4]+m[2]*7)*18*k, a=(0.35+0.65*Math.pow(0.5+0.5*Math.sin(t0*m[4]*2.2+m[2]*20),2))*seg(t0,0.2,1.0)*(1-0.6*pond); halo(ctx,X,Y,(9+9*m[3])*k*1.6,m[2]>0.5?[140,220,255]:[255,226,160],0.75*a); star(ctx,X,Y,1.7*k*(0.6+m[3]),[240,250,255],0.7*a); }
  ctx.globalCompositeOperation='source-over';
  for (const m of LEAF){ const f=((t0*0.085*(0.8+0.5*m[3])+m[1])%1), X=((m[0]*w*1.4-(CC[0]-C0[0])*0.9*k+Math.sin(t0*1.3+m[2]*9)*34*k-f*90*k)%(w*1.3)+w*1.3)%(w*1.3)-w*0.15, Y=(-0.05+1.1*f)*h, q=(9+10*m[3])*k, an=m[2]*6+t0*(m[3]-0.5)*2.2, sq=Math.cos(t0*2.1*(0.6+m[3])+m[2]*8); ctx.save(); ctx.translate(X,Y); ctx.rotate(an+0.6*Math.sin(t0*1.3+m[2]*9)); ctx.scale(1,0.25+0.75*Math.abs(sq)); ctx.fillStyle=rgba([222,230,255],0.80*Math.min(1,8*f,8*(1-f))*seg(t0,0.1,0.8)*(0.75+0.25*pond)); ctx.beginPath(); ctx.moveTo(0,q); ctx.quadraticCurveTo(-q*1.15,-q*0.2,-q*0.9,-q*0.75); ctx.quadraticCurveTo(0,-q*1.25,q*0.9,-q*0.75); ctx.quadraticCurveTo(q*1.15,-q*0.2,0,q); ctx.fill(); ctx.strokeStyle=rgba([150,166,226],0.35); ctx.lineWidth=0.8*k; for(const e of [-0.5,-0.2,0.15,0.45]){ ctx.beginPath(); ctx.moveTo(0,q); ctx.lineTo(e*q*1.4,-q*0.85); ctx.stroke(); } ctx.restore(); }

'''+s[j:]
r("skyA*tw*0.8);","0);")
r("ctx.fillStyle = neb; ctx.fillRect(0,0,w,h);","")
r("  drawCocoon(ctx, t0, w, h);","  ctx.save(); ctx.translate((C0[0]-CC[0])*CC[2]*k*1.15,0); drawCocoon(ctx, t0, w, h); ctx.restore();")
r("g.moveTo(0,-cy-w*0.1); g.quadraticCurveTo(-w*0.012,-H-(cy-H)*0.5,0,-H*0.985)","g.moveTo(0,window.YB-cy); g.quadraticCurveTo(-w*0.010,-H-(cy-H-window.YB)*0.5,0,-H*0.985)")
r("  if (ring > 0){","  if (false){"); r("const ring = easeOut(seg(t, 2.2, 3.0));","const ring = 0;")
i=s.index("    } else {\n      const ft = t0-UP"); j=s.index("  // mariposas pequeñas que salen volando",i)
s=s[:i]+'''    }
  }
  if (t0>=UP){
    const pf=POS[fi], fol=easeInOut(seg(prog(t0),0.70,1)), u0=prog(t0), q0=onRoute(u0), q=[q0[0]+(pf.length>3?(pf[3]-FIN[0])*fol:0),q0[1]+(pf.length>3?(pf[4]-FIN[1])*fol:0)], camAt=T=>POS[Math.max(0,Math.min(451,Math.round(T*60)))][0], sz=u0<1?1:1, rest=seg(t0,LAND-0.25,LAND+0.05);
    const out0=1-easeInOut(seg(t0,UP,UP+0.55)), X=(q[0]*k)*out0+IX(q[0])*(1-out0), Y=by*out0+0*0+(IY(q[1]))*(1-out0);
    const big=1-easeInOut(seg(u0,0,0.50)), scale=1+big*1.62;                   // se va haciendo pequeña: se aleja hacia ella
    // agua que se riza por donde pasa rozando
    ctx.globalCompositeOperation='lighter';
    for (const [pu,py] of [[0.50,0],[0.565,0],[0.63,0],[0.695,0]]){ const x0=VEL.findIndex(v=>v>=pu)/400, t1=UP+x0*(LAND-UP), a=t0-t1; if(a<0||a>1.9) continue; const pq=onRoute(pu);
      for (let n=0;n<3;n++){ const e=a-n*0.20; if(e<=0) continue; const R=(18+150*easeOut(clamp01(e/1.7)))*k, al=0.34*Math.pow(1-clamp01(e/1.7),1.6)*(1-n*0.25); ctx.strokeStyle=rgba([176,232,255],al); ctx.lineWidth=2.6*k; ctx.beginPath(); ctx.ellipse(IX(pq[0]),IY(pq[1]+72),R,R*0.34,0,0,7); ctx.stroke(); } }
    // reflejo en el agua
    const near=bell(u0,0.38,0.58,0.76); if(near>0){ ctx.save(); ctx.translate(X,Y+150*k); ctx.scale(1,0.36); halo(ctx,0,0,190*k,[90,190,255],0.42*near); ctx.restore(); }
    // estela: polvo de luz que se queda atrás y cae despacio
    for (const m of TRAIL){ const pu=0.02+m[0]*0.96, x0=VEL.findIndex(v=>v>=pu)/400, t1=UP+x0*(LAND-UP), a=t0-t1, life=0.9+0.9*m[4], cs=a>0?(camAt(t1)-camAt(t0)):0; if(a<0||a>life) continue; const pq=onRoute(pu), f=a/life, sp=(1+1.3*(1-pu))*26;
      star(ctx,IX(pq[0]+cs+m[1]*sp*(0.4+f)),IY(pq[1]+m[2]*sp*(0.4+f)+46*f*f),u*0.0042*m[3]*(1-0.5*f),m[4]>0.55?[255,255,255]:[140,216,255],0.95*Math.sin(Math.PI*Math.min(1,0.25+f*0.75))*(1-f)); }
    // y un hilo de luz fino justo detrás
    let last=null; for(let n=0;n<26;n++){ const a=clamp01(u0-n*0.0085), c1=onRoute(a), tb=UP+VEL.findIndex(v=>v>=a)/400*(LAND-UP), c0=[c1[0]+(camAt(tb)-camAt(t0))*(n?1:0)*Math.min(1,n/3)+(q[0]-q0[0]),c1[1]+(q[1]-q0[1])], c=[IX(c0[0])*(1-out0)+c0[0]*k*out0,IY(c0[1])*(1-out0)+c0[1]*k*out0]; if(last&&u0>0){ ctx.strokeStyle=rgba([150,220,255],0.30*Math.pow(1-n/26,2)*(1-rest)*Math.min(1,u0*12)); ctx.lineWidth=(7*scale*(1-n/26)+1)*k; ctx.lineCap='round'; ctx.beginPath(); ctx.moveTo(last[0],last[1]); ctx.lineTo(c[0],c[1]); ctx.stroke(); } last=c; }
    halo(ctx,X,Y,(190*scale)*k,[80,180,255],0.34*(1-0.5*rest));
    ctx.globalCompositeOperation='source-over';
    // aleteo: fuerte al subir, planea a media vuelta, y bate rápido y corto al frenar
    const ph=2*Math.PI*(3.1*(t0-UP)+0.55*Math.max(0,t0-LAND+0.75)), brake=seg(u0,0.80,0.97), gl=bell(u0,0.30,0.45,0.60), calm=easeInOut(seg(t0,LAND,LAND+0.45));
    const e=(0.5-0.5*Math.cos(ph+0.45*Math.sin(ph)))*(1-0.72*gl), rot=heading(u0)+(pf.length>3?(pf[5]-ROT)*fol:0)+0.05*Math.sin(ph*0.5)*(1-rest), bob=(-9*Math.sin(ph)*scale*(1-rest)*Math.min(1,u0*10))*k;
    const mix=easeInOut(seg(u0,0.40,0.52));                                    // el relevo entre las dos se hace en pleno vuelo
    if(mix<1) drawButterfly(ctx,X,Y+bob,(110+181*Math.min(1,big*1.0))*k*(1),1-0.62*e,rot,1-mix,true,1-0.50*(0.5-0.5*Math.cos(ph-0.7+0.45*Math.sin(ph-0.7)))*(1-0.72*gl),-1);
    const th=(0.98-0.62*e)*(1-calm)+(pf.length>3?pf[6]:0.904)*calm, done=easeInOut(seg(t0,LAND+0.45,LAND+0.80));
    if(mix>0&&done<1) sprite(ctx,X,Y+bob,k*(1+(scale-1)*0.8),rot+0.306,th,mix*(1-done),0);
    // al tocar el dedo: brillo, ondas en el agua y una ola de luz que recorre la poza
    const c=t0-LAND+0.05; if(c>0){ ctx.globalCompositeOperation='lighter'; const fx=(pf.length>3?pf[7]:795)*k, fy=(pf.length>3?pf[8]:932)*k;
      halo(ctx,fx,fy,(120+300*easeOut(clamp01(c/0.8)))*k,[150,226,255],0.95*Math.pow(1-clamp01(c/1.0),2)); star(ctx,fx,fy,u*0.030*(0.5+easeOut(clamp01(c/0.4))),[235,250,255],Math.pow(1-clamp01(c/0.75),1.4));
      const R=1500*easeOut(clamp01(c/1.5))*k, wa=0.20*Math.pow(1-clamp01(c/1.5),1.3), wg=ctx.createRadialGradient(fx,fy,R*0.72,fx,fy,R+1); wg.addColorStop(0,rgba([110,200,255],0)); wg.addColorStop(0.8,rgba([130,214,255],wa)); wg.addColorStop(1,rgba([110,200,255],0)); ctx.fillStyle=wg; ctx.fillRect(0,0,w,h);
      for(const m of MOTES.slice(0,46)){ const f=clamp01(c/(1.1+0.6*m[3])), d=easeOut(f)*(60+330*m[1])*k; star(ctx,fx+Math.cos(m[0])*d,fy+Math.sin(m[0])*d*0.8+60*f*f*k,u*0.0036*m[4],m[2]>0.5?[255,255,255]:[150,220,255],(1-f)*Math.min(1,f*10)); }
      ctx.globalCompositeOperation='source-over'; }
  }
'''+s[j:]
r("  const name = seg(t, 2.7, 3.45);","  const name = seg(t0, 6.30, 7.05);"); r("const ty = by + bs*1.80 + u*0.10;","const ty = 1810*k; { const q=ctx.createRadialGradient(0,0,0,0,0,1); q.addColorStop(0,'rgba(6,14,52,'+0.74*name+')'); q.addColorStop(0.6,'rgba(6,14,52,'+0.46*name+')'); q.addColorStop(1,'rgba(6,14,52,0)'); ctx.save(); ctx.translate(cx,ty-10*k); ctx.scale(640*k,250*k); ctx.fillStyle=q; ctx.fillRect(-1,-1,2,2); ctx.restore(); }")
r("const sub = seg(t, 3.15, 3.6);","const sub = seg(t0, 6.75, 7.2);")
s=s.replace("render(4.1); });","});"); import json,glob
pos={}
for f in glob.glob('pos_*.json'): pos.update(json.load(open(f)))
s=s.replace('const TOTAL = 8.0;','const TOTAL = 8.0; const POS='+json.dumps([pos.get(str(i),[1540,1170,1]) for i in range(452)])+';')
open('entrada.html','w').write(s)
r('width="720" height="1560"','width="1080" height="2340"'); r('const name = seg(t0, 6.30, 7.05);','const name = 0;')
open('entrada_app.html','w').write(s)
