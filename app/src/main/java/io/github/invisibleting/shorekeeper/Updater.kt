package io.github.invisibleting.shorekeeper

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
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

    fun download(ctx: Context, info: UpdateInfo, onProgress: (Float) -> Unit): File {
        val dir = File(ctx.cacheDir, "updates").apply { mkdirs(); listFiles()?.forEach { it.delete() } }
        val file = File(dir, "Shorekeeper-${info.version}.apk")
        val req = Request.Builder().url(info.url).header("User-Agent", Http.UA).build()
        Http.client.newBuilder().callTimeout(0, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).build()
            .newCall(req).execute().use { r ->
                if (!r.isSuccessful) error("HTTP ${r.code}")
                val body = r.body!!
                val total = body.contentLength().toFloat().takeIf { it > 0 } ?: info.size.toFloat()
                var done = 0L
                file.outputStream().use { out ->
                    body.byteStream().use { inp ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            val n = inp.read(buf); if (n < 0) break
                            out.write(buf, 0, n); done += n
                            if (total > 0) onProgress(done / total)
                        }
                    }
                }
            }
        return file
    }

    /** true si se abrió el instalador; false si falta el permiso (se abren sus ajustes). */
    fun install(ctx: Context, file: File): Boolean {
        if (!ctx.packageManager.canRequestPackageInstalls()) {
            ctx.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return false
        }
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", file)
        ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
        return true
    }
}
