package io.github.invisibleting.shorekeeper

import android.app.DownloadManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import kotlinx.coroutines.delay
import android.provider.Settings
import androidx.core.content.FileProvider
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

data class UpdateInfo(val version: String, val url: String, val notes: String, val size: Long)

/** Actualización automática desde GitHub Releases (InvisibleTing/Shorekeeper). */
object Updater {
    const val REPO = "InvisibleTing/Shorekeeper"

    fun currentCode(ctx: Context): Int = try {
        ctx.packageManager.getPackageInfo(ctx.packageName, 0).longVersionCode.toInt()
    } catch (e: Exception) { 0 }

    fun currentName(ctx: Context): String = try {
        ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "0"
    } catch (e: Exception) { "0" }

    private fun api(path: String): JSONObject? {
        val req = Request.Builder().url("https://api.github.com/repos/$REPO/$path")
            .header("User-Agent", Http.UA).header("Accept", "application/vnd.github+json").build()
        Http.client.newCall(req).execute().use {
            if (it.code == 404) return null
            if (!it.isSuccessful) error("GitHub HTTP ${it.code}")
            return JSONObject(it.body!!.string())
        }
    }

    /** null = no hay versión nueva. */
    fun check(ctx: Context): UpdateInfo? {
        val j = api("releases/latest") ?: return null
        val tag = j.optString("tag_name").removePrefix("v")
        if (!newerVersion(tag, currentName(ctx))) return null
        val assets = j.optJSONArray("assets") ?: return null
        val abi = Build.SUPPORTED_ABIS.firstOrNull().orEmpty()
        var best: JSONObject? = null
        var universal: JSONObject? = null
        for (i in 0 until assets.length()) {
            val a = assets.getJSONObject(i)
            val n = a.optString("name")
            if (!n.endsWith(".apk")) continue
            if (abi.isNotEmpty() && n.contains(abi)) best = a
            if (n.contains("universal")) universal = a
            if (universal == null && best == null) universal = a
        }
        val pick = best ?: universal ?: return null
        return UpdateInfo(tag, pick.optString("browser_download_url"), j.optString("body"), pick.optLong("size"))
    }

    /** Notas de una versión ya instalada (para «Novedades de esta versión»). */
    fun notesFor(ctx: Context, version: String): String {
        try {
            ctx.assets.open("v$version.md").bufferedReader().use { return it.readText() }
        } catch (_: Exception) { }
        return try { api("releases/tags/v$version")?.optString("body").orEmpty() } catch (e: Exception) { "" }
    }

    /**
     * La descarga la hace Android (DownloadManager), así que sigue aunque salgas de la app.
     * Si ya había una descarga de esa misma versión, la reutiliza en vez de empezar de cero.
     */
    fun startDownload(ctx: Context, info: UpdateInfo): Long {
        val dm = ctx.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        val sp = ctx.getSharedPreferences("updater", Context.MODE_PRIVATE)
        val oldId = sp.getLong("id", -1L)
        if (oldId >= 0 && sp.getString("ver", "") == info.version) {
            val st = status(dm, oldId)
            if (st == DownloadManager.STATUS_SUCCESSFUL && apkFile(ctx, info.version).length() > 0) return oldId
            if (st == DownloadManager.STATUS_RUNNING || st == DownloadManager.STATUS_PENDING || st == DownloadManager.STATUS_PAUSED) return oldId
        }
        if (oldId >= 0) try { dm.remove(oldId) } catch (_: Exception) { }
        val dir = ctx.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
        dir?.listFiles()?.filter { it.name.startsWith("Shorekeeper-") && it.name.endsWith(".apk") }?.forEach { it.delete() }
        val req = DownloadManager.Request(Uri.parse(info.url))
            .addRequestHeader("User-Agent", Http.UA)
            .setTitle("Shorekeeper ${info.version}")
            .setDescription(L("Descargando la actualización", "Downloading the update"))
            .setMimeType("application/vnd.android.package-archive")
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE)
            .setDestinationInExternalFilesDir(ctx, Environment.DIRECTORY_DOWNLOADS, "Shorekeeper-${info.version}.apk")
        val id = dm.enqueue(req)
        sp.edit().putLong("id", id).putString("ver", info.version).apply()
        return id
    }

    /** Borra el instalador de una versión que ya está puesta (unos 100 MB). Nunca uno más nuevo, que aún falta instalar. */
    fun cleanOld(ctx: Context) {
        try {
            val now = currentName(ctx)
            val sp = ctx.getSharedPreferences("updater", Context.MODE_PRIVATE)
            val ver = sp.getString("ver", "").orEmpty(); val id = sp.getLong("id", -1L)
            if (id >= 0 && ver.isNotEmpty() && !newerVersion(ver, now)) {
                (ctx.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager).remove(id)
                sp.edit().remove("id").remove("ver").apply()
            }
            ctx.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)?.listFiles()?.forEach { f ->
                if (f.name.startsWith("Shorekeeper-") && f.name.endsWith(".apk") && !newerVersion(f.name.removePrefix("Shorekeeper-").removeSuffix(".apk"), now)) f.delete()
            }
        } catch (e: Exception) { ErrorLog.note("Instaladores viejos", e.message ?: "") }
    }

    fun apkFile(ctx: Context, version: String): File =
        File(ctx.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "Shorekeeper-$version.apk")

    private fun status(dm: DownloadManager, id: Long): Int = try {
        dm.query(DownloadManager.Query().setFilterById(id))?.use { c ->
            if (c.moveToFirst()) c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)) else -1
        } ?: -1
    } catch (_: Exception) { -1 }

    /** Espera la descarga mostrando el avance. Si sales de la app, la descarga sigue igual. */
    suspend fun download(ctx: Context, info: UpdateInfo, onProgress: (Float) -> Unit): File {
        val dm = ctx.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        val id = startDownload(ctx, info)
        while (true) {
            var st = -1; var done = 0L; var total = 0L; var reason = 0
            dm.query(DownloadManager.Query().setFilterById(id))?.use { c ->
                if (c.moveToFirst()) {
                    st = c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
                    done = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
                    total = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES))
                    reason = c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON))
                }
            }
            if (total <= 0) total = info.size
            when (st) {
                DownloadManager.STATUS_SUCCESSFUL -> { onProgress(1f); return apkFile(ctx, info.version) }
                DownloadManager.STATUS_FAILED -> {
                    ctx.getSharedPreferences("updater", Context.MODE_PRIVATE).edit().remove("id").apply()
                    error(L("La descarga falló (código $reason). Vuelve a tocar «Actualizar».", "Download failed (code $reason). Tap \"Update\" again."))
                }
                -1 -> error(L("La descarga se canceló. Vuelve a tocar «Actualizar».", "The download was cancelled. Tap \"Update\" again."))
            }
            if (total > 0) onProgress((done.toFloat() / total).coerceIn(0f, 0.99f))
            delay(500)
        }
    }

    /** Intent que abre el instalador del APK descargado. */
    fun installIntent(ctx: Context, file: File): Intent {
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", file)
        return Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    /** true si se abrió el instalador; false si falta el permiso (se abren sus ajustes). */
    fun install(ctx: Context, file: File): Boolean {
        if (!ctx.packageManager.canRequestPackageInstalls()) {
            ctx.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return false
        }
        ctx.startActivity(installIntent(ctx, file))
        return true
    }
}

/** Cuando Android termina de descargar la actualización (aunque la app esté cerrada), avisa con «Toca para instalar». */
class UpdateDoneReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action != DownloadManager.ACTION_DOWNLOAD_COMPLETE) return
        val id = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1L)
        val sp = ctx.getSharedPreferences("updater", Context.MODE_PRIVATE)
        if (id < 0 || id != sp.getLong("id", -2L)) return
        val ver = sp.getString("ver", "") ?: return
        val dm = ctx.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        val ok = try {
            dm.query(DownloadManager.Query().setFilterById(id))?.use { c ->
                c.moveToFirst() && c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)) == DownloadManager.STATUS_SUCCESSFUL
            } ?: false
        } catch (_: Exception) { false }
        val file = Updater.apkFile(ctx, ver)
        if (!ok || !file.exists()) return
        try {
            val nm = ctx.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(NotificationChannel("actualizacion", "Actualizaciones", NotificationManager.IMPORTANCE_HIGH))
            val pi = PendingIntent.getActivity(ctx, 7, Updater.installIntent(ctx, file),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            val n = androidx.core.app.NotificationCompat.Builder(ctx, "actualizacion")
                .setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setContentTitle("Shorekeeper $ver descargada")
                .setContentText("Toca para instalar la actualización")
                .setContentIntent(pi).setAutoCancel(true)
                .build()
            nm.notify(7707, n)
        } catch (_: SecurityException) { }   // sin permiso de notificaciones: se instala al volver a la app
    }
}
