package io.github.invisibleting.shorekeeper

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import coil.size.Size
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Calidad de las portadas: cuáles son pequeñas o están en blanco, y cómo conseguir una mejor. */
object CoverCare {
    /** [w] y [h] en puntos; [blank] = la típica hoja blanca de «sin portada»; [print] = huella para reconocer la misma imagen. */
    class Info(val w: Int, val h: Int, val blank: Boolean, val print: Long)

    /** Menos de este ancho se ve borrosa. */
    const val GOOD = 420
    private val seen = mutableStateMapOf<String, Info>()          // por dirección de la portada

    fun isBlank(url: String) = seen[url]?.blank == true
    fun info(n: LibNovel): Info? = seen[n.cover ?: ""]
    fun best(parts: List<LibNovel>): String? = (parts.filter { !it.cover.isNullOrBlank() && !it.cover.startsWith("sk:") && info(it)?.blank != true }
        .maxByOrNull { info(it)?.w ?: 1 } ?: parts.first()).cover

    private fun measure(b: Bitmap): Info {
        // Huella: 8×9 tonos de gris; cada bit dice si un punto es más claro que el de su derecha.
        val s = Bitmap.createScaledBitmap(b, 9, 8, true); var print = 0L
        fun lum(c: Int) = Color.red(c) * 3 + Color.green(c) * 6 + Color.blue(c)
        for (y in 0 until 8) for (x in 0 until 8) print = (print shl 1) or (if (lum(s.getPixel(x, y)) > lum(s.getPixel(x + 1, y))) 1L else 0L)
        // En blanco: casi todo muy claro y sin color, o de un solo tono.
        val t = Bitmap.createScaledBitmap(b, 24, 34, true); val px = IntArray(24 * 34); t.getPixels(px, 0, 24, 0, 0, 24, 34)
        val pale = px.count { val r = Color.red(it); val g = Color.green(it); val l = Color.blue(it); minOf(r, g, l) > 205 && maxOf(r, g, l) - minOf(r, g, l) < 16 }
        return Info(b.width, b.height, pale > px.size * 0.90f, print)
    }

    fun decode(bytes: ByteArray): Bitmap? = try {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }; BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
        var k = 1; while (maxOf(o.outWidth, o.outHeight) / k > 3000) k *= 2
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = k })
    } catch (e: Throwable) { null }

    fun infoOf(b: Bitmap) = measure(b)
    fun same(a: Info, b: Info) = java.lang.Long.bitCount(a.print xor b.print) <= 10 && !a.blank

    private suspend fun look(url: String): Info? = seen[url] ?: try {
        val c = App.ctx
        val r = c.imageLoader.execute(ImageRequest.Builder(c).data(url).size(Size.ORIGINAL).allowHardware(false).addHeader("User-Agent", Http.UA).build())
        ((r as? SuccessResult)?.drawable as? android.graphics.drawable.BitmapDrawable)?.bitmap?.let { measure(it) }?.also { i -> withContext(Dispatchers.Main) { seen[url] = i } }
    } catch (e: CancellationException) { throw e } catch (e: Throwable) { null }

    /** La misma imagen en el mismo sitio, sin el recorte: muchos la sirven en miniatura según cómo se pida. */
    internal fun bigger(url: String): List<String> {
        if (!url.startsWith("http")) return emptyList()
        val out = LinkedHashSet<String>()
        if ("bookcover.yuewen.com" in url || "qidian.qpic.cn" in url) out += url.replace(Regex("/(90|150|180|300)(\\.webp)?$"), "/600")
        val base = url.substringBefore('?'); val q = url.substringAfter('?', "")
        if (Regex("imageMogr2|imageView2|(^|&)(w|h|width|height|resize|fit|quality|size|thumb)=", RegexOption.IGNORE_CASE).containsMatchIn(q)) out += base
        base.replace(Regex("-\\d{2,4}x\\d{2,4}(\\.(?:jpe?g|png|webp))$", RegexOption.IGNORE_CASE), "$1").let { if (it != base) out += it }
        return out.filter { it != url }
    }

    /** Guarda [bytes] como portada elegida: así no la pisa la del sitio al actualizar la novela. */
    fun apply(key: String, bytes: ByteArray): Boolean {
        val b = decode(bytes) ?: return false
        if (b.width < 60 || b.height < 60) return false
        val d = Library.dir(key); val f = File(d, "cover_custom_${System.currentTimeMillis()}.jpg")
        f.writeBytes(bytes)
        d.listFiles()?.filter { it.name.startsWith("cover_custom") && it.name != f.name }?.forEach { it.delete() }
        Library.setCover(key, Uri.fromFile(f).toString())
        return true
    }

    @Volatile private var running = false

    /** Mide las portadas de la biblioteca y mejora las que se pueda sin preguntar (solo si es la misma imagen, más grande). */
    suspend fun tend() {
        if (running) return
        running = true
        try {
            val tried = Prefs.getString("coverTried", "").split('\n').filter { it.isNotBlank() }.toMutableList(); var asked = 0
            for (n in Library.novels.values.filter { it.inLibrary }) {
                val url = n.cover?.takeIf { it.isNotBlank() && !it.startsWith("sk:") } ?: continue
                val now = look(url) ?: continue
                val id = sha(url)
                if (now.w >= GOOD || now.blank || id in tried || asked >= 15) continue
                val options = bigger(url)
                if (options.isNotEmpty()) asked++
                tried += id
                for (u in options) {
                    val bytes = Http.bytes(u) ?: continue
                    val b = decode(bytes) ?: continue
                    val i = measure(b)
                    if (i.w > now.w * 1.25f && same(now, i) && apply(n.key, bytes)) { Library.novels[n.key]?.cover?.let { look(it) }; break }
                }
            }
            Prefs.setString("coverTried", tried.takeLast(600).joinToString("\n"))
        } catch (e: CancellationException) { throw e } catch (e: Throwable) { ErrorLog.record("Portadas", e) } finally { running = false }
    }

    /** Novelas cuya portada se ve mal: pequeña, en blanco o sin portada. */
    fun poor(): List<LibNovel> = Library.novels.values.filter { n ->
        n.inLibrary && (n.cover.isNullOrBlank() || info(n)?.let { it.blank || it.w < GOOD } == true)
    }.sortedBy { it.title.lowercase() }
}

/** Elegir una portada en el navegador de la app: para qué novela es, y la imagen que se acaba de señalar. */
object CoverPick {
    var target by mutableStateOf<String?>(null)
    var found by mutableStateOf<Pair<List<String>, String>?>(null)       // direcciones (la mejor primero) y la página de donde salió

    fun open(n: LibNovel, words: String) {
        target = n.key; found = null
        Nav.go(Screen.Browser(url(words)))
    }
    fun url(words: String) = Prefs.getString("coverSearch", "https://www.bing.com/images/search?q=%s").replace("%s", java.net.URLEncoder.encode(words, "UTF-8"))

    /** Busca la imagen que hay bajo el dedo y, si el buscador la indica, la dirección de la original. */
    fun js(x: Float, y: Float) = """(function(){try{var v=window.visualViewport,k=(window.devicePixelRatio||1)*(v?v.scale:1),x=$x/k+(v?v.offsetLeft:0),y=$y/k+(v?v.offsetTop:0);
var r=[],l=document.elementsFromPoint(x,y);function add(u){if(u&&r.indexOf(u)<0&&/^(https?:|data:image)/.test(u))r.push(u)}
function abs(u){try{return new URL(u,location.href).href}catch(e){return ''}}
for(var i=0;i<l.length&&i<12;i++){var e=l[i],a=e.closest?e.closest('[m]'):null;if(a){try{add(JSON.parse(a.getAttribute('m')).murl)}catch(z){}}
var g=e.tagName=='IMG'?e:null;if(!g&&e.querySelectorAll){var q=e.querySelectorAll('img');if(q.length==1)g=q[0]}
if(g){var s=(g.getAttribute('srcset')||'').split(/,\s+/).pop().trim().split(/\s+/)[0];if(s)add(abs(s));add(abs(g.currentSrc||g.src));break}
var b=getComputedStyle(e).backgroundImage.match(/url\(["']?(.*?)["']?\)/);if(b){add(abs(b[1]));break}}
var p=new URLSearchParams(location.search).get('mediaurl');if(p)r.unshift(p);return JSON.stringify(r)}catch(e){return '[]'}})()"""

    fun load(urls: List<String>, page: String): ByteArray? {
        for (u in urls) {
            val b = if (u.startsWith("data:")) try { android.util.Base64.decode(u.substringAfter("base64,", ""), android.util.Base64.DEFAULT) } catch (e: Exception) { null }
                // Las miniaturas de Bing se piden recortadas: sin el tamaño llega entera.
                else Http.bytes(if (Regex("bing\\.(com|net)/th").containsMatchIn(u)) u.replace(Regex("&(w|h|c|r|o|dpr|pid|rm|rs|qlt)=[^&]*"), "") else u, page)
            if (b != null && b.isNotEmpty() && CoverCare.decode(b) != null) return b
        }
        return null
    }
}

/** Antes de buscar: con qué palabras. El título original suele encontrar mejor la portada. */
@Composable
fun CoverSearchDialog(n: LibNovel, onDismiss: () -> Unit) {
    val ctx = LocalContext.current; val scope = rememberCoroutineScope()
    var words by remember { mutableStateOf(Parts.split(n.title).first) }
    var busy by remember { mutableStateOf(false) }
    fun into(lang: String) { if (busy || words.isBlank()) return; busy = true; scope.launch {
        try { withContext(Dispatchers.IO) { Translator.translate(listOf(words), "auto", lang) }.firstOrNull()?.takeIf { it.isNotBlank() }?.let { words = it } }
        catch (e: CancellationException) { throw e } catch (e: Exception) { toast(ctx, L("No se pudo traducir", "Couldn't translate")) }
        busy = false
    } }
    AlertDialog(modifier = Modifier.warmTint(), onDismissRequest = onDismiss,
        title = { Text(L("Buscar una portada mejor", "Find a better cover")) },
        text = { Column {
            Text(L("Se abre un buscador de imágenes. Mantén pulsada la que te guste para usarla.", "An image search opens. Long-press the one you like to use it."), style = MaterialTheme.typography.bodyMedium)
            Gap(10)
            OutlinedTextField(words, { words = it }, Modifier.fillMaxWidth(), label = { Text(L("Qué buscar", "Search for")) }, maxLines = 3)
            Gap(4)
            Text(L("Si sabes el título original, escríbelo: suele encontrarla antes.", "If you know the original title, type it: it usually works better."), style = MaterialTheme.typography.bodySmall)
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(enabled = !busy, onClick = { into("zh-CN") }) { Text(L("Pasar a chino", "To Chinese")) }
                TextButton(enabled = !busy, onClick = { into("en") }) { Text(L("A inglés", "To English")) }
                if (busy) CircularProgressIndicator(Modifier.width(20.dp), strokeWidth = 2.dp)
            }
        } },
        confirmButton = { Button(enabled = words.isNotBlank() && !busy, onClick = { onDismiss(); CoverPick.open(n, words.trim() + (if (words.any { it.code > 0x2E80 }) " 小说 封面" else " novel cover")) }) { Text(L("Buscar", "Search")) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(L("Cancelar", "Cancel")) } })
}

/** La imagen señalada, para confirmarla. */
@Composable
fun CoverConfirmDialog() {
    val (urls, page) = CoverPick.found ?: return
    val n = Library.novels[CoverPick.target ?: return] ?: return
    val ctx = LocalContext.current
    var bytes by remember(urls) { mutableStateOf<ByteArray?>(null) }
    var info by remember(urls) { mutableStateOf<CoverCare.Info?>(null) }
    var failed by remember(urls) { mutableStateOf(false) }
    LaunchedEffect(urls) {
        val b = withContext(Dispatchers.IO) { CoverPick.load(urls, page)?.let { b -> CoverCare.decode(b)?.let { b to CoverCare.infoOf(it) } } }
        if (b == null) failed = true else { info = b.second; bytes = b.first }
    }
    AlertDialog(modifier = Modifier.warmTint(), onDismissRequest = { CoverPick.found = null },
        title = { Text(L("¿Usar esta portada?", "Use this cover?")) },
        text = {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                val i = info; val b = bytes
                if (failed) Text(L("No se pudo descargar esa imagen. Prueba con otra, o tócala para verla en grande y mantenla pulsada ahí.", "Couldn't download that image. Try another, or tap it to enlarge and long-press it there."))
                else if (i == null || b == null) Loading(L("Descargando…", "Downloading…"))
                else {
                    val file = remember(b) { File(ctx.cacheDir, "portada_${b.contentHashCode()}.jpg").apply { writeBytes(b) } }
                    Cover(Uri.fromFile(file).toString(), n.title, Modifier.width(170.dp), corner = 14, label = false)
                    Gap(8)
                    val old = CoverCare.info(n)
                    Text("${i.w} × ${i.h}" + (old?.let { L(" · la de ahora: ", " · current: ") + "${it.w} × ${it.h}" } ?: ""), style = MaterialTheme.typography.bodySmall)
                    if (i.w < 300) Text(L("Es pequeña: puede verse borrosa.", "It's small: it may look blurry."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = { Button(enabled = bytes != null, onClick = {
            val ok = bytes?.let { CoverCare.apply(n.key, it) } == true
            CoverPick.found = null
            if (ok) { CoverPick.target = null; Nav.back(); toast(ctx, L("Portada cambiada", "Cover changed")) } else toast(ctx, L("Esa imagen no sirve", "That image can't be used"))
        }) { Text(L("Usar", "Use")) } },
        dismissButton = { TextButton(onClick = { CoverPick.found = null }) { Text(L("Buscar otra", "Pick another")) } })
}

/** Lista de portadas que se ven mal, para arreglarlas una por una. */
@Composable
fun PoorCoversDialog(onDismiss: () -> Unit) {
    var search by remember { mutableStateOf<LibNovel?>(null) }
    search?.let { CoverSearchDialog(it) { search = null; if (CoverPick.target != null) onDismiss() }; return }
    val list = CoverCare.poor()
    AlertDialog(modifier = Modifier.warmTint(), onDismissRequest = onDismiss,
        title = { Text(L("Portadas por mejorar", "Covers to improve")) },
        text = {
            if (list.isEmpty()) Text(L("Todas tus portadas se ven bien.", "All your covers look good."))
            else LazyColumn(Modifier.heightIn(max = 460.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(list, key = { it.key }) { n ->
                    Row(Modifier.fillMaxWidth().clickable { search = n }, verticalAlignment = Alignment.CenterVertically) {
                        Box { Cover(n.cover, n.title, Modifier.width(48.dp), corner = 6, label = false) }
                        Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                            Text(n.title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                            val i = CoverCare.info(n)
                            Text(when { n.cover.isNullOrBlank() -> L("Sin portada", "No cover"); i?.blank == true -> L("En blanco", "Blank"); else -> L("Pequeña: ", "Small: ") + "${i?.w} × ${i?.h}" },
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text(L("Buscar", "Search"), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(L("Cerrar", "Close")) } })
}
