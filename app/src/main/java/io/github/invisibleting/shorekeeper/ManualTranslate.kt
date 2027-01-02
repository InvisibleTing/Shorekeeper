package io.github.invisibleting.shorekeeper

import androidx.compose.ui.Modifier
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import java.net.URLEncoder
import java.util.zip.ZipInputStream

/**
 * Traducción manual con Google Traductor (como en Quetzal):
 *  1. Shorekeeper crea un DOCX sin traducir en Descargas/Shorekeeper.
 *  2. Lo subes a Google Traductor → Documentos y descargas el traducido.
 *  3. «Importar traducido» lo convierte al formato elegido (EPUB, PDF o DOCX).
 */
class ManualJob(val key: String, val format: String, val savedAs: String, val chapters: Int, val marks: String = "")

object ManualTranslate {
    var job by mutableStateOf<ManualJob?>(null)
    /** Último trabajo por novela, para importar más tarde. */
    private val last: HashMap<String, ManualJob> by lazy {
        val m = HashMap<String, ManualJob>()
        try { val o = org.json.JSONObject(Prefs.getString("traduccionMano", "{}"))
            for (k in o.keys()) o.getJSONObject(k).let { m[k] = ManualJob(k, it.getString("f"), it.getString("s"), it.getInt("c"), it.optString("m")) } } catch (_: Exception) { }
        m
    }
    fun lastOf(key: String): ManualJob? = last[key]
    /** Se guarda en el teléfono: puedes importar el traducido aunque se haya cerrado la app. */
    fun keep(j: ManualJob) {
        last[j.key] = j
        val o = org.json.JSONObject()
        for ((k, v) in last) if (k == j.key || Library.get(k) != null) o.put(k, org.json.JSONObject().put("f", v.format).put("s", v.savedAs).put("c", v.chapters).put("m", v.marks))
        Prefs.setString("traduccionMano", o.toString())
    }
    /** Trabajo que se está traduciendo en el navegador de la app (muestra el botón «Importar» allí). */
    var pending by mutableStateOf<ManualJob?>(null)

    /** Los capítulos que van en ese DOCX. */
    private fun chaptersOf(j: ManualJob): List<Int> {
        val chs = Library.chapters(j.key)
        Jobs.places(chs, j.marks)?.takeIf { it.isNotEmpty() }?.let { return it }
        // DOCX de una versión anterior: el tramo está en el nombre, «(1-100)».
        val r = Regex("\\((\\d+)-(\\d+)\\) \\(para traducir").find(j.savedAs)?.destructured?.let { (a, b) -> a.toInt() - 1..b.toInt() - 1 } ?: chs.indices
        return r.filter { it in chs.indices }
    }

    /** Traduce esos mismos capítulos con Google dentro de la app y crea el archivo: sin subir ni descargar nada. */
    fun translateHere(ctx: Context, j: ManualJob) {
        job = null; pending = null
        val n = Library.get(j.key); val l = chaptersOf(j).sorted()
        if (n == null || l.isEmpty()) { toast(ctx, L("La novela ya no está", "Novel no longer exists")); return }
        Exporter.export(n, l.first(), l.last(), j.format, true, pick = l, engine = "pagina")
        toast(ctx, L("Traduciendo con Google… mira Actividad", "Translating with Google… see Activity"))
    }

    /** true = ese DOCX «traducido» es el original: Google lo devolvió igual. */
    fun sameAsOriginal(bytes: ByteArray, j: ManualJob): Boolean = try {
        val got = parseDocx(bytes, j.chapters).third.flatMap { it.paragraphs }.filter { p -> p.count { it.isLetter() } > 8 }
        val chs = Library.chapters(j.key)
        val orig = HashSet<String>()
        for (i in chaptersOf(j)) Library.loadText(j.key, chs[i].path)?.forEach { orig += it.trim() }
        got.size >= 3 && orig.isNotEmpty() && got.count { it in orig } > got.size * 0.6
    } catch (_: Exception) { false }
    val SAME get() = L("Google devolvió el archivo sin traducir. Toca «Traducir aquí» y la app lo traduce sola.", "Google returned the file untranslated. Tap \"Translate here\" and the app will translate it.")

    fun googleDocsUrl(): String = "https://translate.google.com/?sl=auto&tl=${Prefs.targetLang}&op=docs"

    /** Página del capítulo traducida por Google (traducción web, fuera de la app). */
    fun googleWebUrl(url: String): String =
        "https://translate.google.com/translate?sl=auto&tl=${Prefs.targetLang}&u=" + URLEncoder.encode(url, "UTF-8")

    fun open(ctx: Context, url: String) {
        try { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        catch (e: Exception) { toast(ctx, e.message ?: "") }
    }

    /** Lee el DOCX traducido: título, sinopsis y capítulos (cada «Título 1» es un capítulo). */
    private fun parseDocx(bytes: ByteArray, expected: Int): Triple<String, String, List<Chapter>> {
        var xml: String? = null
        ZipInputStream(bytes.inputStream()).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                if (e.name == "word/document.xml") { xml = z.readBytes().toString(Charsets.UTF_8); break }
            }
        }
        val doc = Jsoup.parse(xml ?: error(L("El archivo no es un DOCX válido", "Not a valid DOCX file")), "", Parser.xmlParser())
        var title = ""
        val sections = ArrayList<Pair<String, MutableList<String>>>()
        for (p in doc.select("w|p")) {
            val style = p.selectFirst("w|pStyle")?.attr("w:val").orEmpty()
            val text = p.select("w|t").joinToString("") { it.wholeText() }.trim()
            when {
                style.equals("Title", true) -> if (title.isBlank()) title = text
                style.equals("Heading1", true) ->
                    sections += text to mutableListOf()
                text.isNotEmpty() && sections.isNotEmpty() -> sections.last().second += text
            }
        }
        require(sections.isNotEmpty()) { L("No encontré capítulos en el archivo traducido", "No chapters found in the translated file") }
        // Los últimos «expected» apartados son los capítulos; antes están el índice y la sinopsis.
        val chapters = sections.takeLast(minOf(expected, sections.size)).map { Chapter(it.first, it.second) }
        val before = sections.dropLast(chapters.size)
        val synopsis = if (before.size >= 2) before.first().second.joinToString("\n") else ""
        return Triple(title, synopsis, chapters)
    }

    fun importTranslated(ctx: Context, uri: Uri, j: ManualJob): Task =
        Work.launch(L("Importando traducción", "Importing translation")) { t ->
            val n = Library.get(j.key) ?: error(L("La novela ya no está", "Novel no longer exists"))
            Work.report(t, L("Leyendo el archivo…", "Reading file…"), 0.2f)
            val bytes = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: error(L("No se pudo abrir", "Could not open"))
            if (sameAsOriginal(bytes, j)) { withContext(Dispatchers.Main) { job = j }; error(SAME) }
            val (title0, synopsis, chapters) = parseDocx(bytes, j.chapters)
            val title = title0.ifBlank { n.title }
            Work.report(t, L("Creando archivo…", "Building file…"), 0.7f)
            val cover = n.cover?.let { Covers.normalize(Http.bytes(it)) }
            val link = Sources.get(n.sourceId)?.takeIf { it.kind != "local" }?.webUrl(n.path).orEmpty()
            val name = fileNameWith(title, " (${Prefs.targetLang})")
            when (j.format) {
                "pdf" -> saveToDownloads(ctx, "$name.pdf", "application/pdf") { PdfBuilder.build(it, title, n.author, synopsis, cover, chapters, link) }
                "docx" -> saveToDownloads(ctx, "$name.docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document") {
                    DocxBuilder.build(it, title, n.author, synopsis, cover, chapters, link)
                }
                else -> saveToDownloads(ctx, "$name.epub", "application/epub+zip") {
                    EpubBuilder.build(it, title, n.author, Prefs.targetLang, cover, synopsis, chapters, link)
                }
            }
            L("Guardado en Descargas/Shorekeeper: ", "Saved to Downloads/Shorekeeper: ") + "$name.${j.format}" +
                "\n" + L("${chapters.size} capítulos", "${chapters.size} chapters")
        }
}

@Composable
fun ManualTranslateDialog(j: ManualJob) {
    val ctx = LocalContext.current
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            ManualTranslate.importTranslated(ctx, uri, j)
            ManualTranslate.job = null
            toast(ctx, L("Importando… mira Actividad", "Importing… see Activity"))
        }
    }
    AlertDialog(modifier = Modifier.warmTint(), 
        onDismissRequest = { },
        title = { Text(L("Traducir con Google", "Translate with Google Translate")) },
        text = {
            Column {
                Text(L("Lo más fácil: toca «Traducir aquí». La app traduce los ${j.chapters} capítulos con Google y crea el ${j.format.uppercase()}, sin subir ni descargar nada.",
                    "Easiest: tap \"Translate here\". The app translates the ${j.chapters} chapters with Google and builds the ${j.format.uppercase()}, with nothing to upload or download."))
                Gap(10)
                Button(onClick = { ManualTranslate.translateHere(ctx, j) }) { Text(L("Traducir aquí", "Translate here")) }
                Gap(14)
                Text(L("A mano con el archivo (ahora mismo Google suele devolverlo sin traducir):", "By hand with the file (right now Google often returns it untranslated):"), style = MaterialTheme.typography.titleSmall)
                Gap()
                Text(L("1. Abre Google Traductor → «Documentos» y sube «${j.savedAs}» (está en Descargas/Shorekeeper).",
                    "1. Open Google Translate → \"Documents\" and upload \"${j.savedAs}\" (in Downloads/Shorekeeper)."))
                Gap()
                Text(L("2. Traduce y descarga el resultado.", "2. Translate and download the result."))
                Gap()
                Text(L("3. Vuelve aquí y toca «Importar traducido». Se creará el ${j.format.uppercase()} traducido.",
                    "3. Come back and tap \"Import translated\". The translated ${j.format.uppercase()} will be created."))
                Gap()
                Text(L("Google acepta archivos de hasta 10 MB; si la novela es muy larga, exporta por partes.",
                    "Google accepts files up to 10 MB; for long novels, export in parts."), style = MaterialTheme.typography.bodySmall)
                Gap(12)
                // Se abre en el navegador de la app, con un botón para importar el traducido ahí mismo.
                OutlinedButton(onClick = {
                    ManualTranslate.pending = j; ManualTranslate.job = null
                    Nav.go(Screen.Browser(ManualTranslate.googleDocsUrl()))
                }) { Text(L("Abrir Google Traductor aquí", "Open Google Translate here")) }
                TextButton(onClick = { ManualTranslate.open(ctx, ManualTranslate.googleDocsUrl()) }) {
                    Text(L("Abrir en Chrome", "Open in Chrome"))
                }
            }
        },
        confirmButton = { TextButton(onClick = { picker.launch(arrayOf("*/*")) }) { Text(L("Importar traducido", "Import translated")) } },
        dismissButton = { TextButton(onClick = { ManualTranslate.job = null }) { Text(L("Después", "Later")) } },
    )
}
