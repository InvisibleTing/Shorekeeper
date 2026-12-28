package io.github.invisibleting.shorekeeper

import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Los archivos EPUB, PDF y TXT de las novelas y cómo borrarlos del teléfono.
 * Android solo deja borrar lo que creó la app o lo que está en una carpeta que elegiste con permiso para cambiarla;
 * si falta ese permiso se pide la carpeta una vez.
 */
object NovelFiles {
    private const val STORAGE = "com.android.externalstorage.documents"

    /** [owner] = novela (ficha) de la que salió el archivo. */
    class Item(val owner: String, val uri: Uri, val name: String, val size: Long)

    sealed interface Outcome {
        object Done : Outcome
        /** Hace falta permiso para cambiar la carpeta [folder] (se abre ahí el selector). */
        class NeedsFolder(val folder: Uri, val label: String) : Outcome
        class Failed(val why: String) : Outcome
    }

    private fun info(ctx: Context, uri: Uri): Pair<String, Long>? = try {
        ctx.contentResolver.query(uri, arrayOf(MediaStore.MediaColumns.DISPLAY_NAME, "_size"), null, null, null)?.use { c ->
            if (c.moveToFirst()) (c.getString(0) ?: "archivo") to (if (c.isNull(1)) 0L else c.getLong(1)) else null
        }
    } catch (_: Exception) { null }

    private fun origin(n: LibNovel): Uri? = n.file.ifBlank {
        Library.chapters(n.key).firstOrNull { it.path.startsWith("ref:") }?.path?.removePrefix("ref:")?.substringBeforeLast('!').orEmpty()
    }.ifBlank { null }?.let { Uri.parse(it) }

    /** Las importadas como copia antes de la 0.13 no recuerdan su archivo: se busca por el nombre en su carpeta. */
    private fun search(ctx: Context, n: LibNovel): Item? {
        val kind = n.path.substringBefore(':')
        if (kind !in setOf("epub", "pdf", "txt")) return null
        fun same(name: String) = name.endsWith(".$kind", true) && name.substringBeforeLast('.').trim().equals(n.title.trim(), true)
        try {
            if (n.origin.isEmpty() || n.origin == "sk") {
                val col = MediaStore.Downloads.EXTERNAL_CONTENT_URI
                ctx.contentResolver.query(col, arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.SIZE),
                    "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?", arrayOf("Download/Shorekeeper/%"), null)?.use { c ->
                    while (c.moveToNext()) if (same(c.getString(1) ?: "")) return Item(n.key, ContentUris.withAppendedId(col, c.getLong(0)), c.getString(1), c.getLong(2))
                }
            }
            for (t in FolderImport.folders()) if (n.origin.isEmpty() || n.origin == "sk" || n.origin == t.toString())
                (try { FolderImport.list(ctx, t) } catch (_: Exception) { emptyList() }).firstOrNull { same(it.name) }?.let { return Item(n.key, it.uri, it.name, it.size) }
        } catch (e: Exception) { ErrorLog.note("Buscar archivo", e.message ?: "") }
        return null
    }

    /**
     * Archivos de una novela. Si es de internet, los que exportaste de ella (la app los tiene fichados, pero no los
     * muestra dos veces en la biblioteca).
     */
    fun of(ctx: Context, n: LibNovel): List<Item> {
        val from = if (n.sourceId == "local") listOf(n)
            else Library.novels.values.filter { it.sourceId == "local" && !it.inLibrary && FolderSync.norm(it.title) == FolderSync.norm(n.title) }
        return from.mapNotNull { l ->
            origin(l)?.let { u -> info(ctx, u)?.let { Item(l.key, u, it.first, it.second) } } ?: search(ctx, l)
        }.distinctBy { it.name to it.size }
    }

    /** Ruta «primary:Carpeta/archivo.epub» de un archivo, si se puede saber. */
    private fun docId(ctx: Context, uri: Uri): String? = try {
        when {
            uri.authority == STORAGE -> DocumentsContract.getDocumentId(uri)
            uri.authority == MediaStore.AUTHORITY -> ctx.contentResolver.query(uri, arrayOf(MediaStore.MediaColumns.RELATIVE_PATH, MediaStore.MediaColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) "primary:" + c.getString(0).trim('/') + "/" + c.getString(1) else null
            }
            // Selector «Descargas»: a veces la dirección trae la ruta completa.
            else -> DocumentsContract.getDocumentId(uri).takeIf { it.startsWith("raw:/storage/emulated/0/") }?.let { "primary:" + it.removePrefix("raw:/storage/emulated/0/") }
        }
    } catch (_: Exception) { null }

    private fun inside(id: String, tree: String) = id == tree || tree.endsWith(":") && id.startsWith(tree) || id.startsWith("$tree/")

    fun delete(ctx: Context, item: Item): Outcome {
        val cr = ctx.contentResolver
        val id = docId(ctx, item.uri)
        fun done(): Outcome { forget(item, id); return Outcome.Done }
        // 1. Directo: lo que creó la app, o un archivo que Android dio con permiso para cambiarlo.
        try {
            if (item.uri.authority == MediaStore.AUTHORITY) { if (cr.delete(item.uri, null, null) > 0) return done() }
            else if (DocumentsContract.deleteDocument(cr, item.uri)) return done()
        } catch (_: Exception) { }
        if (info(ctx, item.uri) == null) return done()          // ya no existe
        if (id == null) return Outcome.Failed(L("Android no deja que Shorekeeper borre este archivo", "Android won't let Shorekeeper delete this file"))
        // 2. A través de una carpeta elegida con permiso para cambiarla.
        for (p in cr.persistedUriPermissions) if (p.isWritePermission) try {
            val tree = DocumentsContract.getTreeDocumentId(p.uri)
            if (p.uri.authority == STORAGE && inside(id, tree) && DocumentsContract.deleteDocument(cr, DocumentsContract.buildDocumentUriUsingTree(p.uri, id))) return done()
        } catch (_: Exception) { }
        // 3. Falta el permiso: se pide la carpeta (la que ya usas, o donde está el archivo).
        val known = FolderImport.folders().mapNotNull { try { DocumentsContract.getTreeDocumentId(it) } catch (_: Exception) { null } }.firstOrNull { inside(id, it) }
        val parent = known ?: id.substringBeforeLast('/', "")
        if (parent.isEmpty() || parent.endsWith(":") || parent == "primary:Download")
            return Outcome.Failed(L("está en una carpeta que Android protege; bórralo desde la app Archivos", "it's in a folder Android protects; delete it from the Files app"))
        return Outcome.NeedsFolder(DocumentsContract.buildDocumentUri(STORAGE, parent), parent.substringAfter(':').substringAfterLast('/'))
    }

    /** Se olvida como «ya visto»: si vuelves a guardar la novela, entra otra vez en la biblioteca. */
    private fun forget(item: Item, id: String?) {
        val sig = "${item.name}|${item.size}"
        Prefs.setString("folderSeen", Prefs.getString("folderSeen", "").split('\n').filter { it.isNotBlank() && it != sig }.joinToString("\n"))
        if (id != null) FolderImport.forgetFile(id)
    }
}

/**
 * Borra novelas de forma definitiva: muestra qué archivos se borrarán, pide la carpeta si falta permiso
 * y al final dice qué se pudo borrar. Lo que no se pudo borrar se queda en la biblioteca.
 */
@Composable
fun DeleteForeverFlow(keys: List<String>, onDone: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var plan by remember { mutableStateOf<Map<String, List<NovelFiles.Item>>?>(null) }
    var busy by remember { mutableStateOf(false) }
    var need by remember { mutableStateOf<NovelFiles.Outcome.NeedsFolder?>(null) }
    var asked by remember { mutableStateOf("") }
    var failures by remember { mutableStateOf<List<String>>(emptyList()) }
    LaunchedEffect(Unit) { plan = withContext(Dispatchers.IO) { keys.mapNotNull { Library.get(it) }.associate { it.key to NovelFiles.of(ctx, it) } } }

    fun run() {
        val todo = plan ?: return
        busy = true
        scope.launch {
            var ask: NovelFiles.Outcome.NeedsFolder? = null
            val left = LinkedHashMap<String, List<NovelFiles.Item>>()
            val bad = ArrayList<String>()
            if (Speech.novelKey in todo) Speech.stop()
            for ((key, items) in todo) {
                val rest = ArrayList<NovelFiles.Item>(); var blocked = false
                for (it in items) when (val r = withContext(Dispatchers.IO) { NovelFiles.delete(ctx, it) }) {
                    is NovelFiles.Outcome.Done -> if (it.owner != key) Library.remove(it.owner)
                    is NovelFiles.Outcome.NeedsFolder ->
                        if (r.folder.toString() == asked) { bad += "${it.name}: " + L("no elegiste su carpeta", "its folder wasn't chosen"); blocked = true }
                        else { rest += it; if (ask == null) ask = r }
                    is NovelFiles.Outcome.Failed -> { bad += "${it.name}: ${r.why}"; blocked = true }
                }
                if (rest.isNotEmpty()) left[key] = rest else if (!blocked) Library.remove(key)
            }
            busy = false; failures = failures + bad
            plan = left; need = ask
            if (ask == null && failures.isEmpty()) {
                toast(ctx, if (keys.size == 1) L("Novela eliminada del teléfono", "Novel deleted from the phone") else L("${keys.size} novelas eliminadas del teléfono", "${keys.size} novels deleted from the phone"))
                onDone()
            }
        }
    }
    val picker = rememberLauncherForActivityResult(object : ActivityResultContracts.OpenDocumentTree() {
        override fun createIntent(context: Context, input: Uri?): Intent = super.createIntent(context, input)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
    }) { tree ->
        need = null
        if (tree != null) FolderImport.grant(ctx, tree)
        run()
    }
    val all = plan
    when {
        need != null -> need!!.let { q -> AlertDialog(modifier = Modifier.warmTint(), 
            onDismissRequest = { },
            title = { Text(L("Falta un permiso", "Permission needed")) },
            text = { Text(L("Android pide que confirmes la carpeta «${q.label}» para poder borrar archivos en ella. En la siguiente pantalla toca «Usar esta carpeta» y luego «Permitir». Solo se pide una vez por carpeta.",
                "Android needs you to confirm the \"${q.label}\" folder before files there can be deleted. On the next screen tap \"Use this folder\", then \"Allow\". It's asked once per folder.")) },
            confirmButton = { TextButton(onClick = {
                asked = q.folder.toString()
                try { picker.launch(q.folder) } catch (e: Exception) { need = null; failures = failures + L("Este teléfono no tiene selector de carpetas", "This phone has no folder picker") }
            }) { Text(L("Continuar", "Continue")) } },
            dismissButton = { TextButton(onClick = onDone) { Text(L("Cancelar", "Cancel")) } }) }
        failures.isNotEmpty() && !busy -> AlertDialog(modifier = Modifier.warmTint(), 
            onDismissRequest = onDone,
            title = { Text(L("Algunos archivos no se borraron", "Some files weren't deleted")) },
            text = { Text(failures.distinct().joinToString("\n") { "• $it" }, Modifier.heightIn(max = 340.dp).verticalScroll(rememberScrollState())) },
            confirmButton = { TextButton(onClick = onDone) { Text(L("Entendido", "Got it")) } })
        all != null -> AlertDialog(modifier = Modifier.warmTint(), 
            onDismissRequest = { if (!busy) onDone() },
            title = { Text(if (keys.size == 1) L("¿Eliminar «${Library.get(keys[0])?.title.orEmpty()}» para siempre?", "Delete \"${Library.get(keys[0])?.title.orEmpty()}\" forever?")
                else L("¿Eliminar ${keys.size} novelas para siempre?", "Delete ${keys.size} novels forever?")) },
            text = { Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                val files = all.values.flatten()
                Text(L("Se borran de la app, con su progreso, capítulos y traducciones guardadas. No se puede deshacer.",
                    "They're removed from the app with their progress, saved chapters and translations. This can't be undone."))
                Gap(10)
                if (files.isEmpty()) Text(L("No encontré archivos de estas novelas en el teléfono.", "No files of these novels were found on the phone."), color = MaterialTheme.colorScheme.onSurfaceVariant)
                else {
                    Text(if (files.size == 1) L("También se borra este archivo de tu teléfono:", "This file is also deleted from your phone:")
                        else L("También se borran estos ${files.size} archivos de tu teléfono:", "These ${files.size} files are also deleted from your phone:"), color = MaterialTheme.colorScheme.error)
                    for (f in files) Text("• " + f.name, style = MaterialTheme.typography.bodySmall)
                }
            } },
            confirmButton = { TextButton(enabled = !busy, onClick = { run() }) { Text(if (busy) L("Borrando…", "Deleting…") else L("Eliminar para siempre", "Delete forever"), color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(enabled = !busy, onClick = onDone) { Text(L("Cancelar", "Cancel")) } })
    }
}
