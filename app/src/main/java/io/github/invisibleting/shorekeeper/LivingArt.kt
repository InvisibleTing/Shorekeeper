package io.github.invisibleting.shorekeeper

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Paint
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import android.os.PowerManager
import androidx.annotation.RequiresApi
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.sin

/*
 * El fondo vivo: la imagen de siempre, separada en capas y movida punto por punto por la tarjeta gráfica.
 *  - fondo_capa: la imagen sin las mariposas · fondo_vuelo: solo la silueta de cada mariposa (se suma como luz).
 *  - fondo_mariposa: la mariposa nueva, en dos tamaños (tools/prototipos/fondo/mariposa_nueva.py)
 *    tools/prototipos/fondo/mariposas.py limpia las siluetas; sin_flor.py quitó la que estaba pegada al ala grande.
 *  - fondo_zonas: qué se mueve y cuánto. Rojo = cercanía, verde = telas y listones, azul = cabello y velo.
 * Las capas y la vista previa salen de tools/prototipos/fondo. Necesita Android 13; en los anteriores se usa [MovingArt].
 */
private const val ART_SHADER = """
uniform float T; uniform float BLINK; uniform float2 S; uniform float K; uniform float2 O;
uniform shader A; uniform shader M; uniform shader F; uniform shader B;
vec3 ART(vec2 p){ return A.eval(p).rgb; }
vec3 MASK(vec2 p){ return M.eval(p*0.5).rgb; }
vec3 FLY(vec2 p){ return F.eval(p).rgb; }
vec4 BUG(vec2 p){ return B.eval(p); }
float ss(float a,float b,float x){ float t=clamp((x-a)/(b-a),0.,1.); return t*t*(3.-2.*t); }
float zone(vec2 p,vec2 c,vec2 r,float h){ return 1.-ss(h,1.,length((p-c)/r)); }
// Ruido que da lo mismo en cualquier tarjeta gráfica: con el anterior, algunas redondeaban distinto a cada lado de una casilla y el dibujo salía cortado.
float hash(vec2 p){ p=mod(p,256.); vec3 q=fract(vec3(p.x,p.y,p.x)*.1031); q+=dot(q,q.yzx+33.33); return fract((q.x+q.y)*q.z); }
float nz(vec2 p){ vec2 i=floor(p),f=fract(p); f=f*f*(3.-2.*f); return mix(mix(hash(i),hash(i+vec2(1.,0.)),f.x),mix(hash(i+vec2(0.,1.)),hash(i+vec2(1.,1.)),f.x),f.y); }
vec2 turn(vec2 v,float a){ float c=cos(a),s=sin(a); return vec2(v.x*c-v.y*s,v.x*s+v.y*c); }

// Una mariposa: c = dónde está en la imagen, r = su tamaño, ax = dirección del cuerpo, ph = su ritmo
vec3 moth(vec2 p,vec2 c,float r,float ax,float ph,float sp,float go){
  float t=T*sp;
  vec2 at=c+go*vec2(sin(t*.41+ph)+.45*sin(t*.93+ph*2.),.8*sin(t*.53+ph*1.7)+.35*sin(t*1.21+ph));
  vec2 v=p-at; if(dot(v,v)>r*r*1.3) return vec3(0.);
  float beat=sin(t*6.+ph+1.2*sin(t*.7+ph));
  // aleteo: las alas se acercan al cuerpo sin cerrarse del todo (antes llegaban a un tercio y parecían pétalos)
  v=turn(v,-ax-.10*sin(t*.41+ph+1.)); v.x/=.81+.19*beat; v.y-=1.2*beat;
  float e=length(v)/r; if(e>1.) return vec3(0.);
  return FLY(c+turn(v,ax))*(1.+.18*beat)*(1.-ss(.85,1.,e));
}

// La mariposa nueva (fondo_mariposa): cada ala se cierra por su lado, así de cualquier forma se ve como mariposa.
// at = dónde está, r = tamaño, ang = hacia dónde mira, op = alas abiertas (0..1), kl y kr = cuánto se ve de cada ala
vec3 bug(vec3 c,vec2 p,vec2 at,float r,float ang,float op,float kl,float kr,float dark){
  vec2 v=turn(p-at,-ang)/r; float far=dot(v,v); if(far>3.4) return c;
  float ha=exp(-far*1.9); c=mix(c+vec3(.10,.30,.52)*ha*.55,c*vec3(.30,.36,.62),ha*.80*dark);   // luz alrededor, o sombra si está posada (dark)
  float k=(v.x<0.?kl:kr)*(.50+.50*op); v.x/=k; v.y+=abs(v.x)*(1.-op)*.22;     // al cerrarse, las puntas suben
  if(abs(v.x)>.98||abs(v.y)>.98) return c;
  vec4 b=r*K>70.?BUG((v*.5+.5)*256.):BUG(vec2(256.,0.)+(v*.5+.5)*128.);
  return c*(1.-b.a)+b.rgb*(.94+.10*op);
}
// Cuánto se mueve la cabeza en el punto a (lo mismo que hace scene con el gorro)
vec2 headAt(vec2 a){
  float br=sin(T*1.35)+.18*sin(T*2.7); vec2 h=a-vec2(325.,478.);
  return vec2(sin(T*.33)+.35*sin(T*.71+1.),.6*sin(T*.27+.8))*10.5*.36+vec2(-h.y,h.x)*(.034*sin(T*.62)+.012*sin(T*1.35+.6))+vec2(0.,-2.4*br);
}

// p = punto de la imagen; v = el mismo punto sin reflejar, para que los rayos de luz bajen seguidos desde arriba
vec3 scene(vec2 p,vec2 v){
  // la cámara deriva despacio: lo cercano se mueve más que el cielo. Se busca en tres pasos qué punto de la imagen cae aquí
  vec2 cam=vec2(sin(T*.33)+.35*sin(T*.71+1.),.6*sin(T*.27+.8))*10.5;
  vec3 k=MASK(p); vec2 d=cam*(k.r-.42); k=MASK(p-d); d=cam*(k.r-.42); k=MASK(p-d); d=cam*(k.r-.42); k=MASK(p-d);
  float dep=k.r;
  float br=sin(T*1.35)+.18*sin(T*2.7);
  d+=zone(p,vec2(440.,600.),vec2(210.,230.),.05)*vec2(1.6,-5.6)*br;
  float hd=zone(p,vec2(262.,372.),vec2(225.,175.),.42);
  vec2 h=p-vec2(325.,478.); d+=hd*(vec2(-h.y,h.x)*(.034*sin(T*.62)+.012*sin(T*1.35+.6))+vec2(0.,-2.4*br));
  vec2 a=p-vec2(470.,745.); d+=zone(p,vec2(612.,555.),vec2(125.,140.),.35)*(vec2(-a.y,a.x)*(.038*sin(T*.62+.9)+.010*sin(T*1.9))+vec2(0.,-1.6*br));
  // viento: ráfagas que pasan de derecha a izquierda
  float gust=.55+.75*nz(vec2(p.x*.0035+T*.42,p.y*.002+T*.11));
  d+=k.b*gust*vec2(8.5*sin(p.y*.021+p.x*.006-T*2.1)+3.2*sin(p.y*.055+p.x*.02-T*3.7),6.5*sin(p.x*.024-p.y*.006+T*2.0)+2.2*sin(p.x*.06+T*3.4));
  d+=k.g*gust*vec2(8.*sin(p.y*.017+p.x*.008-T*1.5),10.*sin(p.x*.020+p.y*.007+T*1.65)+2.8*sin(p.x*.05+T*3.));
  // las alas grandes del cielo
  vec2 w=p-vec2(582.,212.); float wz=zone(p,vec2(500.,130.),vec2(290.,210.),.25)*(1.-ss(.45,.6,dep));
  d+=wz*vec2(w.x*.075*sin(T*.9),w.y*.045*sin(T*.9+.5));
  // nubes y nebulosa
  float sky=1.-ss(.14,.40,dep);
  vec2 n=vec2(nz(p*.011+vec2(T*.09,0.)),nz(p*.011+vec2(7.,T*.08)))-.5; d+=sky*n*16.;
  // agua
  float wat=ss(836.,872.,p.y)*ss(480.,590.,p.x+(p.y-836.)*.2); float far=clamp((p.y-836.)/190.,0.,1.);
  d+=wat*(.35+far)*vec2(3.4*sin(p.y*.17-T*2.0+2.5*nz(p*.018+T*.1))+3.*sin(p.y*.07+T*1.2),1.6*sin(p.x*.035+p.y*.05-T*1.7));
  // párpados
  if(BLINK>0.){ for(int i=0;i<2;i++){ vec3 e=i==0?vec3(288.,390.,-.66):vec3(327.,367.,-.6); vec2 r=i==0?vec2(27.,17.):vec2(15.,12.); vec2 v=turn(p-d-e.xy,-e.z); 
    d+=turn(vec2(0.,1.),e.z)*r.y*.62*BLINK*(1.-ss(.15,1.,length(v/r))); } }
  // los bordes de la imagen no se mueven
  float edge=ss(0.,30.,min(min(p.x,760.-p.x),min(p.y,1024.-p.y))); 
  vec2 q=p-d*edge; vec3 c=ART(q);
  float lum=dot(c,vec3(.3,.55,.15));
  // estrellas que titilan y brillos del agua
  float tw=nz(vec2(q*.16)+T*.55)*nz(vec2(q.yx*.10)-T*.4);
  float hi=lum-dot(ART(q+vec2(5.,3.))+ART(q-vec2(5.,3.)),vec3(.15,.275,.075));   // solo lo que brilla más que su alrededor
  c+=sky*ss(.05,.22,hi)*max(tw*4.2-.75,-.12)*vec3(.55,.68,.9);
  c+=wat*ss(.40,.85,lum)*(.10+.13*sin(p.x*.05+p.y*.16-T*2.2+4.*nz(p*vec2(.02,.06)+T*.3)))*vec3(.7,.85,1.);
  // resplandor del horizonte y rayos suaves
  float glow=exp(-pow((p.y-740.)/210.,2.))*(.5+.5*sin(T*.45+p.x*.004));
  c+=vec3(.05,.12,.22)*glow*(1.-.6*ss(.4,.8,dep))*.75;
  vec2 rp=v-vec2(720.,-420.); float ra=atan(rp.x,rp.y); float ray=nz(vec2(ra*21.+T*.10,T*.13))*nz(vec2(ra*46.-T*.07,3.));
  c+=vec3(.25,.42,.75)*ss(.18,.65,ray)*exp(-length(rp)/760.)*.80;
  // destello que recorre las telas y el cabello con el viento
  c*=1.+(k.b+k.g)*.16*(gust-.9);
  // la de la mano, la que descansa junto al ala grande y la que va posada en el gorro
  float beat=sin(T*6.+1.2*sin(T*.7));
  vec2 m1=vec2(588.,410.)+26.*vec2(sin(T*.41)+.45*sin(T*.93),.8*sin(T*.53)+.35*sin(T*1.21));
  c=bug(c,p,m1+vec2(0.,-1.6*beat),50.,.34+.12*sin(T*.41+1.),.5+.5*beat,.70,.98,0.);
  c=bug(c,p,vec2(494.,250.)+vec2(2.*sin(T*.6),2.6*sin(T*.9+1.)),43.,-.30+.05*sin(T*.5),.70+.30*sin(T*1.5),.98,.74,0.);
  float rest=.62+.30*sin(T*1.1)+.25*sin(T*9.)*ss(.80,1.,sin(T*.37));         // casi siempre abre y cierra despacio; a ratos aletea
  c=bug(c,p,vec2(212.,362.)+headAt(vec2(212.,362.)),49.,.42+.034*sin(T*.62),clamp(rest,0.,1.),.98,.84,1.);
  c+=moth(p,vec2(699.,622.),82.,.10,1.7,.9,24.)
    +moth(p,vec2(256.,216.),46.,.45,.6,1.2,34.)+moth(p,vec2(178.,886.),58.,.15,2.2,.95,22.)+moth(p,vec2(711.,927.),34.,.1,4.,1.1,18.)+moth(p,vec2(36.,478.),34.,-.3,5.,1.1,16.);
  return c;
}

half4 main(float2 px){
  // K = escala de la imagen y O = su esquina, según la distancia elegida (ver artFrame). Arriba y abajo de la imagen
  // se ve su reflejo, más oscuro: el cielo sigue hacia arriba y el agua refleja hacia abajo.
  vec2 p=(px-O)/K;
  vec2 v=p; float up=max(-p.y,0.), down=max(p.y-1024.,0.);
  if(up>0.) p.y=-p.y;
  else if(down>0.){ p.y=2048.-p.y; p.x+=(2.+down*.03)*sin(down*.11-T*1.6)+1.5*sin(down*.043+p.x*.02+T*.9); }   // el reflejo ondula
  vec3 c=scene(p,v);
  c=mix(c,vec3(.025,.04,.12),ss(0.,380.,up)*.72);
  c=mix(c,vec3(.03,.06,.15),ss(0.,420.,down)*.7);
  return half4(half3(clamp(c,0.,1.)),1.);
}
"""

@RequiresApi(33)
private object ArtLayers {
    private fun load(ctx: Context, id: Int): Bitmap = BitmapFactory.decodeResource(ctx.resources, id, BitmapFactory.Options().apply { inScaled = false })
    @Volatile private var bitmaps: List<Bitmap>? = null

    /** Un sombreador nuevo por pantalla (cada una lleva su reloj); las imágenes se cargan una sola vez. */
    fun shader(ctx: Context): RuntimeShader? = try {
        val b = bitmaps ?: synchronized(this) { bitmaps ?: listOf(R.drawable.fondo_capa, R.drawable.fondo_zonas, R.drawable.fondo_vuelo, R.drawable.fondo_mariposa).map { load(ctx, it) }.also { bitmaps = it } }
        RuntimeShader(ART_SHADER).apply {
            for ((i, n) in listOf("A", "M", "F", "B").withIndex())
                setInputShader(n, BitmapShader(b[i], Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { filterMode = BitmapShader.FILTER_MODE_LINEAR })
        }
    } catch (e: Throwable) { ErrorLog.record("Fondo vivo", e); null }
}

private fun blinkAt(t: Float): Float {
    val s = t % 13f
    for (t0 in floatArrayOf(2.6f, 6.9f, 7.35f, 11.8f)) { val q = (s - t0) / 0.30f; if (q > 0f && q < 1f) return sin(PI.toFloat() * q) }
    return 0f
}

/**
 * Cuánto detalle y cuántos cuadros lleva el fondo vivo. La imagen mide 760×1024: calcularla a los 1440×3200 de algunas
 * pantallas no añade detalle, solo trabajo. Se calcula a un tamaño cercano al suyo y la tarjeta gráfica la estira.
 * Si aun así el teléfono no llega, baja un escalón (y no vuelve a subir hasta reabrir la app).
 */
internal object ArtPace {
    private val detail = floatArrayOf(1.35f, 1.2f, 1.0f, 0.8f)     // puntos por cada punto de la imagen
    private val wait = longArrayOf(16, 25, 33, 42)                 // milisegundos entre cuadros
    var level by mutableStateOf(0); private set
    /** Mientras se desliza entre pestañas el fondo espera: la pantalla queda libre para seguir al dedo. */
    var scrolling by mutableStateOf(false)
    /** Mientras la animación de entrada lo tapa tampoco se dibuja. */
    var covered by mutableStateOf(false)
    val hold: Boolean get() = scrolling || covered
    private var slow = 0; private var good = 0; private var ups = 0

    val step: Long get() = wait[level]
    fun shrink(k: Float) = (k / detail[level]).coerceAtLeast(1f)

    /** [gap] = nanosegundos que tardó el siguiente cuadro después de dibujar el fondo. */
    fun drew(gap: Long) {
        if (gap > 24_000_000L) { slow += 2; good = 0 } else { slow = (slow - 1).coerceAtLeast(0); good++ }
        if (slow > 40 && level < detail.lastIndex) { slow = 0; level++; ErrorLog.note("Fondo vivo", "nivel $level") }
        // Un tirón al abrir la app no debe dejarlo lento para siempre: si va sobrado, vuelve a subir (dos veces como mucho).
        else if (good > 400 && level > 0 && ups < 2) { good = 0; slow = 0; ups++; level-- }
    }

    // El reloj del fondo: avanza según la velocidad elegida y no salta al pausarse.
    private var last = 0L
    var time = 0f; private set
    fun tick(): Float {
        val now = System.nanoTime()
        if (last != 0L) time += ((now - last) / 1e9f).coerceAtMost(0.1f) * Prefs.artSpeed
        last = now
        return time
    }
}

/** El fondo en movimiento que toca según el teléfono. */
@Composable
fun LivingArt(modifier: Modifier) { if (Build.VERSION.SDK_INT >= 33) ShaderArt(modifier) else MovingArt(modifier) }

@RequiresApi(33)
@Composable
private fun ShaderArt(modifier: Modifier) {
    val ctx = LocalContext.current
    var failed by remember { mutableStateOf(false) }
    val shader by produceState<RuntimeShader?>(null) { value = withContext(Dispatchers.Default) { ArtLayers.shader(ctx) }; if (value == null) failed = true }
    if (failed) { MovingArt(modifier); return }
    val sh = shader ?: return
    var clock by remember { mutableFloatStateOf(ArtPace.time) }
    var saving by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        val pm = ctx.getSystemService(Context.POWER_SERVICE) as PowerManager
        while (true) { saving = pm.isPowerSaveMode; delay(5000) }
    }
    LaunchedEffect(saving) {
        // Entre cuadro y cuadro se duerme: antes despertaba a la pantalla 120 veces por segundo aunque no hubiera nada que dibujar.
        if (!saving) while (true) {
            if (ArtPace.hold) { delay(40); continue }
            val a = withFrameNanos { clock = ArtPace.tick(); it }
            ArtPace.drew(withFrameNanos { if (it - a > 12_000_000L) clock = ArtPace.tick(); it } - a)      // en pantallas de 60 se dibuja en los dos
            // En el primer nivel no duerme: 60 cuadros por segundo en pantallas de 120.
            if (ArtPace.level > 0) delay((ArtPace.step - 14).coerceAtLeast(8))
        }
    }
    val paint = remember(sh) { Paint().apply { this.shader = sh } }
    Canvas(modifier.lowRes()) {
        val t = clock
        val f = artFrame(size.width, size.height, Prefs.artDistance)
        sh.setFloatUniform("T", t % 3600f); sh.setFloatUniform("BLINK", blinkAt(t)); sh.setFloatUniform("S", size.width, size.height)
        sh.setFloatUniform("K", f[0]); sh.setFloatUniform("O", f[1], f[2])
        paint.shader = sh
        drawIntoCanvas { it.nativeCanvas.drawRect(0f, 0f, size.width, size.height, paint) }
    }
}

/** Dibuja en una capa más pequeña y la estira hasta llenar el sitio. */
private fun Modifier.lowRes(): Modifier = this.layout { m, c ->
    val w = c.maxWidth; val h = c.maxHeight
    val f = ArtPace.shrink(artFrame(w.toFloat(), h.toFloat(), Prefs.artDistance)[0])
    val sw = (w / f).toInt().coerceAtLeast(1); val sh = (h / f).toInt().coerceAtLeast(1)
    val p = m.measure(androidx.compose.ui.unit.Constraints.fixed(sw, sh))
    layout(w, h) {
        p.placeWithLayer(0, 0) {
            transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 0f)
            scaleX = w / sw.toFloat(); scaleY = h / sh.toFloat()
            compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen
        }
    }
}
