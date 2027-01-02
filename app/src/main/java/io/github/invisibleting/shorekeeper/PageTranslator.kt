package io.github.invisibleting.shorekeeper

import android.annotation.SuppressLint
import android.os.Handler
import android.os.Looper
import android.view.View
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * Google traduciendo una página, como en el navegador de la app, pero con los capítulos y sin que se vea. Sustituye a
 * «subir un DOCX a Google Traductor → Documentos»: desde enero de 2027 ese apartado devuelve el mismo archivo sin traducir.
 */
object PageTranslator {
    private val main = Handler(Looper.getMainLooper())
    private val turn = Mutex()          // una página, un grupo de párrafos cada vez
    private var web: WebView? = null
    @Volatile private var ready = CompletableDeferred<Boolean>()
    private val calls = ConcurrentHashMap<Int, CompletableDeferred<String>>()
    private val seq = AtomicInteger()
    private var lang = ""

    private class Bridge {
        @JavascriptInterface fun ready() { ready.complete(true) }
        @JavascriptInterface fun done(id: Int, json: String) { calls[id]?.complete(json) }
    }

    private fun drop(why: String) {
        val old = web; web = null
        ready.complete(false); ready = CompletableDeferred()
        try { old?.stopLoading(); old?.destroy() } catch (_: Exception) { }
        calls.values.toList().forEach { it.completeExceptionally(IOException(why)) }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun ensure(tgt: String) = main.post {
        if (web != null && lang == tgt) return@post
        if (web != null) drop("")
        lang = tgt
        try {
            val w = WebView(App.ctx)
            w.settings.javaScriptEnabled = true
            w.settings.domStorageEnabled = true
            w.settings.userAgentString = Http.UA
            // Letra diminuta: así todo el texto cabe «en pantalla» y Google lo traduce de una vez.
            w.settings.minimumFontSize = 1; w.settings.minimumLogicalFontSize = 1
            w.webViewClient = object : WebViewClient() {
                override fun onRenderProcessGone(view: WebView, d: RenderProcessGoneDetail): Boolean {
                    ErrorLog.note("Traducir con Google", "El motor web se cerró; se reinicia")
                    if (view === web) drop(L("El traductor se reinició", "The translator restarted"))
                    return true
                }
            }
            w.addJavascriptInterface(Bridge(), "SKPT")
            val wide = View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY); val high = View.MeasureSpec.makeMeasureSpec(2400, View.MeasureSpec.EXACTLY)
            w.measure(wide, high); w.layout(0, 0, 1080, 2400)
            w.loadDataWithBaseURL("https://shorekeeper.invalid/", PAGE.replace("%LANG%", tgt), "text/html", "utf-8", null)
            web = w
        } catch (e: Throwable) { ErrorLog.record("PageTranslator", e); ready.complete(false) }
    }

    private suspend fun group(list: List<String>, tgt: String): Pair<List<String>, List<Boolean>> {
        ensure(tgt)
        val ok = try { timed(30_000, L("Google no cargó", "Google didn't load")) { ready.await() } } catch (e: Exception) { main.post { drop("") }; throw e }
        if (!ok) { main.post { drop("") }; throw IOException(L("No se pudo iniciar el traductor de Google", "Couldn't start Google's translator")) }
        val id = seq.incrementAndGet(); val d = CompletableDeferred<String>(); calls[id] = d
        try {
            main.post { web?.evaluateJavascript("SK_put($id,${JSONArray(list)})", null) ?: d.completeExceptionally(IOException(L("El traductor se reinició", "The translator restarted"))) }
            val o = JSONObject(timed(45_000, L("Google tardó demasiado en traducir", "Google took too long to translate")) { d.await() })
            val t = o.getJSONArray("t"); val k = o.getJSONArray("k")
            return List(t.length()) { t.getString(it).replace(Regex("\\s*\\n\\s*"), " ").trim() } to List(k.length()) { k.getInt(it) == 1 }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { main.post { drop("") }; throw e }
        finally { calls.remove(id) }
    }

    /** Devuelve un párrafo por cada uno recibido. Si Google no traduce, da error: nunca entrega el original como si fuera la traducción. */
    suspend fun translate(paragraphs: List<String>, tgt: String): List<String> {
        val out = paragraphs.toMutableList()
        val todo = paragraphs.indices.filter { i -> paragraphs[i].any { it.isLetter() } }
        var i = 0
        while (i < todo.size) {
            val g = ArrayList<Int>(); var size = 0
            while (i < todo.size && g.size < 150 && (g.isEmpty() || size + paragraphs[todo[i]].length <= 5000)) { size += paragraphs[todo[i]].length; g += todo[i]; i++ }
            var left: List<Int> = g
            for (attempt in 1..3) {
                val (t, k) = turn.withLock { group(left.map { paragraphs[it] }, tgt) }
                if (t.size != left.size) throw IOException(L("Google devolvió otra cantidad de párrafos", "Google returned a different number of paragraphs"))
                left.forEachIndexed { n, p -> if (k[n] && t[n].isNotBlank()) out[p] = t[n] }
                left = left.filterIndexed { n, _ -> !(k[n] && t[n].isNotBlank()) }
                if (left.isEmpty()) break
                kotlinx.coroutines.delay(1500L * attempt)
            }
            // Un nombre o un sonido suelto puede quedarse igual; si falta más que eso, no está traducido.
            if (left.sumOf { paragraphs[it].length } > maxOf(40, size / 20) || left.size == g.size && g.size > 1)
                throw IOException(L("Google no tradujo ${left.size} de ${g.size} párrafos", "Google didn't translate ${left.size} of ${g.size} paragraphs"))
        }
        return out
    }

    private const val PAGE = """<!doctype html><html><head><meta charset="utf-8"><meta name="viewport" content="width=device-width">
<style>#g,.skiptranslate{display:none!important}body{margin:0;font-size:2px;line-height:1}p{margin:0}</style>
<script>
// La página no se ve: Android no le avisa de los dibujos ni de qué está en pantalla, y Google espera esos avisos.
window.requestAnimationFrame = function(f){ return setTimeout(function(){ f(performance.now()); }, 16); };
window.cancelAnimationFrame = function(i){ clearTimeout(i); };
window.IntersectionObserver = function(cb){ var me = this;
 me.observe = function(e){ setTimeout(function(){ var r = e.getBoundingClientRect(); cb([{target:e,isIntersecting:true,intersectionRatio:1,boundingClientRect:r,intersectionRect:r,rootBounds:null,time:performance.now()}], me); }, 0); };
 me.unobserve = me.disconnect = function(){}; me.takeRecords = function(){ return []; }; };
try { Object.defineProperty(document, 'hidden', {get:function(){return false}}); Object.defineProperty(document, 'visibilityState', {get:function(){return 'visible'}}); } catch (e) { }
try { document.cookie = 'googtrans=/auto/%LANG%;path=/'; } catch (e) { }
function SK_init(){
 new google.translate.TranslateElement({pageLanguage:'auto',autoDisplay:false}, 'g');
 var n = 0, iv = setInterval(function(){
  var s = document.querySelector('select.goog-te-combo');
  if (s && s.options.length && s.value !== '%LANG%') { s.value = '%LANG%'; s.dispatchEvent(new Event('change')); }
  if (s && s.value === '%LANG%' && ++n > 1) { clearInterval(iv); SKPT.ready(); }
 }, 250);
}
function SK_put(id, a){
 var b = document.getElementById('b'), ps = [], t0 = Date.now(), last = -1, at = t0; b.textContent = '';
 a.forEach(function(t){ var p = document.createElement('p'); p.textContent = t; b.appendChild(p); ps.push(p); });
 (function look(){
  var k = ps.map(function(p){ return p.querySelector('font') ? 1 : 0; }), n = k.reduce(function(x,y){ return x+y; }, 0), now = Date.now();
  if (n !== last) { last = n; at = now; }
  // Lista, o sin avanzar: se entrega lo que haya y la app decide.
  if (n === ps.length || now - at > (n ? 4000 : 15000)) SKPT.done(id, JSON.stringify({t: ps.map(function(p){ return p.textContent; }), k: k}));
  else setTimeout(look, 120);
 })();
}
</script></head><body><div id="g" class="notranslate"></div><div id="b"></div>
<script src="https://translate.google.com/translate_a/element.js?cb=SK_init"></script></body></html>"""
}
