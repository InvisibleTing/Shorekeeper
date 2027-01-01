package io.github.invisibleting.shorekeeper

import android.app.backup.BackupAgent
import android.app.backup.BackupDataInput
import android.app.backup.BackupDataOutput
import android.app.backup.FullBackupDataOutput
import android.os.ParcelFileDescriptor
import java.io.File

/**
 * La copia que Android hace sola en tu cuenta de Google. Solo caben 25 MB y, si se pasa, Google no guarda nada: aquí va
 * lo importante (biblioteca, avance, marcas de leído y ajustes) y las portadas que quepan. Los capítulos se vuelven a bajar.
 * Android la ejecuta sin arrancar la app: aquí no se puede usar App.ctx, Prefs ni Library.
 */
class CloudBackup : BackupAgent() {
    override fun onBackup(old: ParcelFileDescriptor?, data: BackupDataOutput?, new: ParcelFileDescriptor?) {}
    override fun onRestore(data: BackupDataInput?, version: Int, new: ParcelFileDescriptor?) {}

    override fun onFullBackup(data: FullBackupDataOutput) {
        // De un teléfono a otro no hay ese límite: pasa todo (menos lo que excluyen res/xml/backup_rules y data_extraction_rules).
        if (data.transportFlags and FLAG_DEVICE_TO_DEVICE_TRANSFER != 0) { super.onFullBackup(data); return }
        var left = (data.quota.takeIf { it in 1..100_000_000L } ?: 25_000_000L) * 8 / 10
        fun add(f: File) { if (f.isFile && !f.name.endsWith(".tmp") && f.length() < left) { left -= f.length() + 1024; fullBackupFile(f, data) } }
        val d = filesDir
        File(dataDir, "shared_prefs").listFiles()?.filter { it.name != "claves.xml" && it.name != "trabajos.xml" }?.forEach { add(it) }
        for (n in listOf("library.json", "library.json.bak", "reglas.json")) add(File(d, n))
        val novels = File(d, "novels").listFiles()?.filter { it.isDirectory }.orEmpty()
        novels.forEach { add(File(it, "chapters.json")) }
        File(d, "plugins").listFiles()?.forEach { add(it) }
        File(d, "temas").listFiles()?.forEach { add(it) }
        novels.flatMap { n -> n.listFiles()?.filter { it.isFile && it.name.startsWith("cover") }.orEmpty() }.sortedBy { it.length() }.forEach { add(it) }
    }

    override fun onRestoreFinished() { try { File(filesDir, MARK).createNewFile() } catch (_: Exception) { } }

    companion object { const val MARK = "restaurado" }
}
