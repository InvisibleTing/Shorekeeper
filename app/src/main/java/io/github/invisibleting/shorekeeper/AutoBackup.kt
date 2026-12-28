package io.github.invisibleting.shorekeeper

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Copia de seguridad semanal: se hace sola al usar la app y conserva las tres últimas. */
object AutoBackup {
    private const val WEEK = 7 * 24 * 3600_000L
    private const val KEEP = 3
    var on by mutableStateOf(Prefs.getString("copiaAuto", "") == "1"); private set
    var folder by mutableStateOf(Prefs.getString("copiaCarpeta", "")); private set
    var ver by mutableIntStateOf(0); private set
    @Volatile private var busy = false

    val last: Long get() = Prefs.getString("copiaFecha", "0").toLongOrNull() ?: 0L
    val error: String get() = Prefs.getString("copiaError", "")
    fun put(v: Boolean) { on = v; Prefs.setString("copiaAuto", if (v) "1" else ""); if (v) check(App.ctx, 500) }
    fun putFolder(u: String) { folder = u; Prefs.setString("copiaCarpeta", u); Prefs.setString("copiaFecha", "0"); if (on) check(App.ctx, 500) }

    /** Si toca, la hace en segundo plano. */
    fun check(ctx: Context, wait: Long = 20_000) {
        if (!on || busy || System.currentTimeMillis() - last < WEEK) return
        busy = true
        Work.scope.launch(kotlinx.coroutines.Dispatchers.IO) {
            delay(wait)
            try {
                // Con una descarga en marcha se espera: la copia saldría a medias.
                var n = 0; while (Work.busy() && n++ < 60) delay(10_000)
                if (!Work.busy()) { make(ctx); Prefs.setString("copiaError", "") }
            } catch (e: Throwable) { ErrorLog.record("Copia automática", e); Prefs.setString("copiaError", e.message ?: e.javaClass.simpleName) }
            busy = false; ver++
        }
    }

    private fun make(ctx: Context) {
        val name = "Copia automática Shorekeeper ${java.time.LocalDate.now()}.zip"
        val uri: Uri = if (folder.isBlank()) saveToDownloads(ctx, name, "application/zip", "Copias") { Backup.write(ctx, it) } else {
            val tree = Uri.parse(folder)
            val dir = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
            val u = DocumentsContract.createDocument(ctx.contentResolver, dir, "application/zip", name) ?: error(L("No se pudo escribir en la carpeta", "Couldn't write to the folder"))
            try { ctx.contentResolver.openOutputStream(u)!!.use { Backup.write(ctx, it) } } catch (e: Exception) { try { DocumentsContract.deleteDocument(ctx.contentResolver, u) } catch (_: Exception) { }; throw e }
            u
        }
        Prefs.setString("copiaFecha", System.currentTimeMillis().toString())
        // Solo se borran copias que hizo esta función, nunca las tuyas.
        val mine = Prefs.getString("copiaLista", "").split('\n').filter { it.isNotBlank() && it != uri.toString() } + uri.toString()
        for (old in mine.dropLast(KEEP)) try {
            val o = Uri.parse(old)
            if (o.authority == android.provider.MediaStore.AUTHORITY) ctx.contentResolver.delete(o, null, null) else DocumentsContract.deleteDocument(ctx.contentResolver, o)
        } catch (_: Exception) { }
        Prefs.setString("copiaLista", mine.takeLast(KEEP).joinToString("\n"))
    }
}

@Composable
fun AutoBackupSettings() {
    val ctx = LocalContext.current
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree ->
        if (tree != null) try {
            ctx.contentResolver.takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            AutoBackup.putFolder(tree.toString())
        } catch (e: Exception) { ErrorLog.record("Carpeta de copias", e); toast(ctx, L("Esa carpeta no se puede usar", "That folder can't be used")) }
    }
    SwitchRow(L("Copia automática cada semana", "Weekly automatic backup"), AutoBackup.on, L("Se hace sola cuando usas la app. Conserva las 3 últimas.", "Runs by itself while you use the app. Keeps the last 3.")) { AutoBackup.put(it) }
    if (AutoBackup.on) {
        AutoBackup.ver
        val when_ = AutoBackup.last.let { if (it == 0L) L("aún no", "not yet") else java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT).format(java.util.Date(it)) }
        Text(L("Última: ", "Last: ") + when_, style = MaterialTheme.typography.bodySmall)
        Text(L("Carpeta: ", "Folder: ") + if (AutoBackup.folder.isBlank()) L("Descargas/Shorekeeper/Copias", "Downloads/Shorekeeper/Copias") else FolderImport.label(Uri.parse(AutoBackup.folder)), style = MaterialTheme.typography.bodySmall)
        if (AutoBackup.error.isNotBlank()) Text(L("La última falló: ", "The last one failed: ") + AutoBackup.error, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { try { picker.launch(null) } catch (e: Exception) { toast(ctx, L("Este teléfono no tiene selector de carpetas", "This phone has no folder picker")) } }) { Text(L("Elegir carpeta", "Choose folder")) }
            if (AutoBackup.folder.isNotBlank()) TextButton(onClick = { AutoBackup.putFolder("") }) { Text(L("La de siempre", "Use default")) }
        }
    }
}
