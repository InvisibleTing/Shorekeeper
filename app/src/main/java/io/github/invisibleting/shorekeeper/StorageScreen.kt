package io.github.invisibleting.shorekeeper

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.annotation.ExperimentalCoilApi
import coil.imageLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

private fun mb(b: Long) = if (b in 1..52_428) "< 0.1 MB" else String.format(Locale.US, "%.1f MB", b / 1048576.0)

/** Ajustes → Liberar espacio: lo recopilado, lo traducido y los temporales, con su tamaño, para borrarlo cuando quieras. */
@OptIn(ExperimentalCoilApi::class)
@Composable
fun StorageSettings() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var again by remember { mutableIntStateOf(0) }
    var use by remember { mutableStateOf<Library.Usage?>(null) }
    var temp by remember { mutableStateOf(0L) }
    var chapters by remember { mutableStateOf(true) }
    var translations by remember { mutableStateOf(true) }
    var temporary by remember { mutableStateOf(true) }
    var confirm by remember { mutableStateOf(false) }
    var one by remember { mutableStateOf<Library.NovelUsage?>(null) }
    var busy by remember { mutableStateOf(false) }
    LaunchedEffect(again) {
        withContext(Dispatchers.IO) { val u = Library.usage(); val t = ctx.cacheDir.walkTopDown().filter { it.isFile }.sumOf { it.length() }; use = u; temp = t }
    }
    val u = use
    if (u == null) { Text(L("Calculando…", "Calculating…")); return }

    @Composable fun line(on: Boolean, set: (Boolean) -> Unit, title: String, size: Long, sub: String) =
        Row(Modifier.fillMaxWidth().clickable { set(!on) }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Checkbox(on, set)
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(mb(size), Modifier.padding(start = 8.dp), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleSmall)
        }
    line(chapters, { chapters = it }, L("Capítulos recopilados", "Collected chapters"), u.chapters,
        L("El texto bajado de los sitios. Se vuelve a bajar si abres el capítulo.", "Text downloaded from sites. It downloads again when you open the chapter."))
    line(translations, { translations = it }, L("Traducciones guardadas", "Saved translations"), u.translations,
        L("Si las borras, esos capítulos se traducen de nuevo al leerlos.", "If cleared, those chapters are translated again when read."))
    line(temporary, { temporary = it }, L("Archivos temporales", "Temporary files"), temp,
        L("Portadas en memoria y audios de prueba.", "Cached covers and test audio."))
    Gap(8)
    val total = (if (chapters) u.chapters else 0L) + (if (translations) u.translations else 0L) + (if (temporary) temp else 0L)
    Button(enabled = !busy && total > 0, onClick = { confirm = true }, modifier = Modifier.fillMaxWidth()) {
        Text(if (busy) L("Borrando…", "Clearing…") else L("Liberar ", "Free up ") + mb(total))
    }
    Gap(6)
    Text(L("Tus novelas, el progreso, las portadas elegidas y los archivos EPUB, PDF y TXT del teléfono no se tocan.",
        "Your novels, progress, chosen covers and the EPUB, PDF and TXT files on the phone aren't touched.") +
        (if (u.own > 0) L(" Los libros copiados dentro de la app ocupan ${mb(u.own)}; para quitarlos, bórralos en la Biblioteca.",
            " Books copied into the app use ${mb(u.own)}; to remove them, delete them in the Library.") else ""),
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

    if (u.novels.isNotEmpty()) {
        Gap(16)
        Text(L("Por novela", "By novel"), style = MaterialTheme.typography.titleMedium)
        for (n in u.novels.take(40)) {
            Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(n.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                    Text(mb(n.bytes) + (if (!n.inLibrary) L(" · no está en tu biblioteca", " · not in your library") else ""),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                TextButton(enabled = !busy, onClick = { one = n }) { Text(L("Borrar", "Clear")) }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f))
        }
    }
    fun clear(keys: List<String>?, ch: Boolean, tr: Boolean, tmp: Boolean) {
        if (Work.busy()) { toast(ctx, L("Espera a que terminen las descargas", "Wait for downloads to finish")); return }
        busy = true
        scope.launch {
            withContext(Dispatchers.IO) {
                try {
                    Library.clearSaved(keys, ch, tr)
                    if (tmp) { ctx.imageLoader.memoryCache?.clear(); ctx.imageLoader.diskCache?.clear(); if (!Speech.active) ctx.cacheDir.listFiles()?.filter { it.name != "image_cache" }?.forEach { it.deleteRecursively() } }
                } catch (e: Exception) { ErrorLog.record("Liberar espacio", e) }
            }
            busy = false; again++
            toast(ctx, L("Espacio liberado", "Space freed"))
        }
    }
    if (confirm) AlertDialog(modifier = Modifier.warmTint(), onDismissRequest = { confirm = false },
        title = { Text(L("¿Liberar ${mb(total)}?", "Free up ${mb(total)}?")) },
        text = { Text(L("Se borra lo que marcaste de todas las novelas. Para volver a leer esos capítulos necesitarás internet.",
            "What you checked is cleared for every novel. You'll need internet to read those chapters again.")) },
        confirmButton = { TextButton(onClick = { confirm = false; clear(null, chapters, translations, temporary) }) { Text(L("Borrar", "Clear"), color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text(L("Cancelar", "Cancel")) } })
    one?.let { n -> AlertDialog(modifier = Modifier.warmTint(), onDismissRequest = { one = null },
        title = { Text(L("¿Borrar lo guardado de «${n.title}»?", "Clear what's saved from \"${n.title}\"?")) },
        text = { Text(L("Se borran sus capítulos recopilados y sus traducciones (${mb(n.bytes)}). La novela y tu progreso se quedan.",
            "Its collected chapters and translations are cleared (${mb(n.bytes)}). The novel and your progress stay.")) },
        confirmButton = { TextButton(onClick = { one = null; clear(listOf(n.key), true, true, false) }) { Text(L("Borrar", "Clear"), color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = { one = null }) { Text(L("Cancelar", "Cancel")) } }) }
}
