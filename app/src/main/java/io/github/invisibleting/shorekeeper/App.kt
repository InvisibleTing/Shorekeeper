package io.github.invisibleting.shorekeeper

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.launch

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        ctx = this
        Prefs.init(this)
        ErrorLog.init(this)
        Piper.cleanOld()
        // Si el cristal líquido falla, se guarda el error y se apaga en vez de cerrar la app.
        io.github.invisibleting.shorekeeper.glass.backdrop.BackdropErrors.handler = { e ->
            ErrorLog.record("Cristal líquido", e)
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                if (Live.liquid) {
                    Live.putLiquid(false)
                    android.widget.Toast.makeText(this, L("El cristal líquido falló en este teléfono y se apagó", "Liquid glass failed on this phone and was turned off"),
                        android.widget.Toast.LENGTH_LONG).show()
                }
            }
        }
        Library.init(this)
        val restored = java.io.File(filesDir, CloudBackup.MARK).delete()
        if (restored) for (k in listOf("folderSeen", "importFolderSeen", "importFolders")) Prefs.setString(k, "")     // los permisos de carpetas no viajan
        Work.scope.launch(kotlinx.coroutines.Dispatchers.IO) {
            if (restored) try { Library.recheckFiles() } catch (e: Exception) { ErrorLog.record("Tras restaurar", e) }
            Updater.cleanOld(this@App)
        }
        Jobs.load()
        Secrets.migrate()
        AiTranslator.load()
        Sources.init(this)
    }

    companion object {
        lateinit var ctx: Context
            private set
    }
}

/** Claves de IA: en su propio archivo, excluido de la copia de seguridad de Android (res/xml/backup_rules.xml). */
object Secrets {
    private val sp by lazy { App.ctx.getSharedPreferences("claves", Context.MODE_PRIVATE) }
    fun get(k: String, d: String): String = sp.getString(k, d) ?: d
    fun set(k: String, v: String) = sp.edit().putString(k, v).apply()

    /** Hasta la 0.9.14 las claves estaban con los demás ajustes. */
    fun migrate() {
        val old = App.ctx.getSharedPreferences("shorekeeper", Context.MODE_PRIVATE)
        val v = old.getString("aiProviders", null) ?: return
        if (!sp.contains("aiProviders")) sp.edit().putString("aiProviders", v).commit()
        old.edit().remove("aiProviders").apply()
    }
}

/** Texto en español o inglés según el ajuste de idioma (o el del teléfono). */
object Lang {
    var code by mutableStateOf("es")

    fun refresh() {
        code = when (Prefs.language) {
            "es", "en" -> Prefs.language
            else -> if (Locale.getDefault().language == "es") "es" else "en"
        }
    }
}

/** L("Hola", "Hello") */
fun L(es: String, en: String): String = if (Lang.code == "es") es else en

/** Ajustes guardados. Cada uno es observable por Compose. */
object Prefs {
    private lateinit var sp: SharedPreferences

    fun init(c: Context) {
        sp = c.getSharedPreferences("shorekeeper", Context.MODE_PRIVATE)
        themeMode = sp.getString("themeMode", "oscuro")!!
        palette = sp.getString("palette", "shorekeeper")!!
        language = sp.getString("language", "auto")!!
        splash = sp.getBoolean("splash", true)
        introSound = sp.getBoolean("introSound", true)
        artBackground = sp.getBoolean("artBackground", true)
        artStrength = sp.getFloat("artStrength2", 0.6f)
        advanced = sp.getBoolean("advanced", false)
        guideSeen = sp.getBoolean("guideSeen", false)
        autoUpdate = sp.getBoolean("autoUpdate", true)
        checkNewOnOpen = sp.getBoolean("checkNewOnOpen", false)
        targetLang = sp.getString("targetLang", "es")!!
        translator = sp.getString("translator", "google")!!
        phoneBackup = sp.getBoolean("phoneBackup", false)
        autoEngines = sp.getString("autoEngines", "google,edge,ai")!!.split(',').filter { it.isNotBlank() }.toSet().ifEmpty { setOf("google", "edge", "ai") }
        autoStart = sp.getString("autoStart", "web")!!
        artDistance = sp.getFloat("artDistance", 0.6f)
        artSpeed = sp.getFloat("artSpeed", 1.35f)
        parallel = sp.getInt("parallel", 3)
        libraryColumns = sp.getInt("libraryColumns", 3)
        librarySort = sp.getString("librarySort", "lastRead")!!
        readerTheme = sp.getString("readerTheme", "noche")!!
        fontSize = sp.getFloat("fontSize", 18f)
        lineHeight = sp.getFloat("lineHeight", 1.6f)
        margin = sp.getFloat("margin", 18f)
        fontFamily = sp.getString("fontFamily", "serif")!!
        justify = sp.getBoolean("justify", true)
        keepScreenOn = sp.getBoolean("keepScreenOn", true)
        volumeKeys = sp.getBoolean("volumeKeys", false)
        autoSpeed = sp.getFloat("autoSpeed", 28f)
        autoTranslate = sp.getBoolean("autoTranslate", false)
        ttsRate = sp.getFloat("ttsRate", 1.0f)
        lastVersionSeen = sp.getString("lastVersionSeen", "")!!
        repos = sp.getString("repos", DEFAULT_REPO)!!
        categories = sp.getString("categories", "")!!
        ttsEngine = sp.getString("ttsEngine", "edge")!!
        piperVoice = sp.getString("piperVoice", "vits-piper-es_MX-claude-high")!!
        ttsVoice = sp.getString("ttsVoice", "es-MX-DaliaNeural")!!
        ttsPitch = sp.getInt("ttsPitch", 0)
        ttsVolume = sp.getInt("ttsVolume", 100)
        ttsPause = sp.getInt("ttsPause", 250)
        ttsContinue = sp.getBoolean("ttsContinue", true)
        indent = sp.getBoolean("indent", true)
        paraSpacing = sp.getFloat("paraSpacing", 0.7f)
        texture = sp.getBoolean("texture", true)
        tapZones = sp.getBoolean("tapZones", true)
        brightness = sp.getFloat("brightness", -1f)
        showStatus = sp.getBoolean("showStatus", true)
        Lang.refresh()
    }

    const val DEFAULT_REPO = "https://raw.githubusercontent.com/LNReader/lnreader-plugins/plugins/v3.0.0/.dist/plugins.min.json"

    private fun put(k: String, v: Any) {
        val e = sp.edit()
        when (v) {
            is String -> e.putString(k, v)
            is Boolean -> e.putBoolean(k, v)
            is Int -> e.putInt(k, v)
            is Float -> e.putFloat(k, v)
            is Long -> e.putLong(k, v)
        }
        e.apply()
    }

    fun getString(k: String, d: String): String = sp.getString(k, d) ?: d
    @JvmName("putString") fun setString(k: String, v: String) = put(k, v)

    var themeMode by mutableStateOf("oscuro"); private set
    var palette by mutableStateOf("shorekeeper"); private set
    var language by mutableStateOf("auto"); private set
    var splash by mutableStateOf(true); private set
    /** Sonido al abrirse el capullo en la animación de entrada. */
    var introSound by mutableStateOf(true); private set
    var artBackground by mutableStateOf(true); private set
    var artStrength by mutableStateOf(0.6f); private set
    var advanced by mutableStateOf(false); private set
    var guideSeen by mutableStateOf(false); private set
    var autoUpdate by mutableStateOf(true); private set
    var checkNewOnOpen by mutableStateOf(false); private set
    var targetLang by mutableStateOf("es"); private set
    var translator by mutableStateOf("google"); private set
    var phoneBackup by mutableStateOf(false); private set
    /** Modo automático de traducción: qué traductores puede usar (google, edge, ai) y con cuál empieza (web · ai). */
    var autoEngines by mutableStateOf(setOf("google", "edge", "ai")); private set
    var autoStart by mutableStateOf("web"); private set
    /** Qué tan lejos se ve el fondo: 0 = como antes (llena la pantalla), 1 = se ve casi completo. */
    var artDistance by mutableStateOf(0.6f); private set
    /** Velocidad del fondo en movimiento (1 = la original). */
    var artSpeed by mutableStateOf(1.35f); private set
    var parallel by mutableStateOf(3); private set
    var libraryColumns by mutableStateOf(3); private set
    var librarySort by mutableStateOf("lastRead"); private set
    var readerTheme by mutableStateOf("noche"); private set
    var fontSize by mutableStateOf(18f); private set
    var lineHeight by mutableStateOf(1.6f); private set
    var margin by mutableStateOf(18f); private set
    var fontFamily by mutableStateOf("serif"); private set
    var justify by mutableStateOf(true); private set
    var keepScreenOn by mutableStateOf(true); private set
    var volumeKeys by mutableStateOf(false); private set
    /** Desplazamiento automático del lector, en dp por segundo. */
    var autoSpeed by mutableStateOf(28f); private set
    var autoTranslate by mutableStateOf(false); private set
    var ttsRate by mutableStateOf(1.0f); private set
    var lastVersionSeen by mutableStateOf(""); private set
    var repos by mutableStateOf(DEFAULT_REPO); private set
    var categories by mutableStateOf(""); private set
    var ttsEngine by mutableStateOf("edge"); private set
    var piperVoice by mutableStateOf("vits-piper-es_MX-claude-high"); private set
    var ttsVoice by mutableStateOf("es-MX-DaliaNeural"); private set
    var ttsPitch by mutableStateOf(0); private set
    var ttsVolume by mutableStateOf(100); private set
    var ttsPause by mutableStateOf(250); private set
    var ttsContinue by mutableStateOf(true); private set
    var indent by mutableStateOf(true); private set
    var paraSpacing by mutableStateOf(0.7f); private set
    var texture by mutableStateOf(true); private set
    var tapZones by mutableStateOf(true); private set
    var brightness by mutableStateOf(-1f); private set
    var showStatus by mutableStateOf(true); private set

    @JvmName("putThemeMode") fun setThemeMode(v: String) { themeMode = v; put("themeMode", v) }
    @JvmName("putPalette") fun setPalette(v: String) { palette = v; put("palette", v) }
    @JvmName("putLanguage") fun setLanguage(v: String) { language = v; put("language", v); Lang.refresh() }
    @JvmName("putSplash") fun setSplash(v: Boolean) { splash = v; put("splash", v) }
    @JvmName("putIntroSound") fun setIntroSound(v: Boolean) { introSound = v; put("introSound", v) }
    @JvmName("putArtBackground") fun setArtBackground(v: Boolean) { artBackground = v; put("artBackground", v) }
    @JvmName("putArtStrength") fun setArtStrength(v: Float) { artStrength = v; put("artStrength2", v) }
    @JvmName("putAdvanced") fun setAdvanced(v: Boolean) { advanced = v; put("advanced", v) }
    @JvmName("putGuideSeen") fun setGuideSeen(v: Boolean) { guideSeen = v; put("guideSeen", v) }
    @JvmName("putAutoUpdate") fun setAutoUpdate(v: Boolean) { autoUpdate = v; put("autoUpdate", v) }
    @JvmName("putCheckNewOnOpen") fun setCheckNewOnOpen(v: Boolean) { checkNewOnOpen = v; put("checkNewOnOpen", v) }
    @JvmName("putTargetLang") fun setTargetLang(v: String) { targetLang = v; put("targetLang", v) }
    @JvmName("putTranslator") fun setTranslator(v: String) { translator = v; put("translator", v); Translator.resetEdge(); Translator.resetAuto() }
    @JvmName("putPhoneBackup") fun setPhoneBackup(v: Boolean) { phoneBackup = v; put("phoneBackup", v) }
    @JvmName("putAutoEngines") fun setAutoEngines(v: Set<String>) { if (v.isEmpty()) return; autoEngines = v; put("autoEngines", v.joinToString(",")); Translator.resetAuto() }
    @JvmName("putAutoStart") fun setAutoStart(v: String) { autoStart = v; put("autoStart", v); Translator.resetAuto() }
    @JvmName("putArtSpeed") fun setArtSpeed(v: Float) { artSpeed = v; put("artSpeed", v) }
    @JvmName("putArtDistance") fun setArtDistance(v: Float) { artDistance = v; put("artDistance", v) }
    @JvmName("putParallel") fun setParallel(v: Int) { parallel = v; put("parallel", v) }
    @JvmName("putLibraryColumns") fun setLibraryColumns(v: Int) { libraryColumns = v; put("libraryColumns", v) }
    @JvmName("putLibrarySort") fun setLibrarySort(v: String) { librarySort = v; put("librarySort", v) }
    @JvmName("putReaderTheme") fun setReaderTheme(v: String) { readerTheme = v; put("readerTheme", v) }
    @JvmName("putFontSize") fun setFontSize(v: Float) { fontSize = v; put("fontSize", v) }
    @JvmName("putLineHeight") fun setLineHeight(v: Float) { lineHeight = v; put("lineHeight", v) }
    @JvmName("putMargin") fun setMargin(v: Float) { margin = v; put("margin", v) }
    @JvmName("putFontFamily") fun setFontFamily(v: String) { fontFamily = v; put("fontFamily", v) }
    @JvmName("putJustify") fun setJustify(v: Boolean) { justify = v; put("justify", v) }
    @JvmName("putKeepScreenOn") fun setKeepScreenOn(v: Boolean) { keepScreenOn = v; put("keepScreenOn", v) }
    @JvmName("putAutoSpeed") fun setAutoSpeed(v: Float) { autoSpeed = v; put("autoSpeed", v) }
    @JvmName("putVolumeKeys") fun setVolumeKeys(v: Boolean) { volumeKeys = v; put("volumeKeys", v) }
    @JvmName("putAutoTranslate") fun setAutoTranslate(v: Boolean) { autoTranslate = v; put("autoTranslate", v) }
    @JvmName("putTtsRate") fun setTtsRate(v: Float) { ttsRate = v; put("ttsRate", v) }
    @JvmName("putLastVersionSeen") fun setLastVersionSeen(v: String) { lastVersionSeen = v; put("lastVersionSeen", v) }
    @JvmName("putRepos") fun setRepos(v: String) { repos = v; put("repos", v) }
    @JvmName("putCategories") fun setCategories(v: String) { categories = v; put("categories", v) }
    @JvmName("putTtsEngine") fun setTtsEngine(v: String) { ttsEngine = v; put("ttsEngine", v) }
    @JvmName("putPiperVoice") fun setPiperVoice(v: String) { piperVoice = v; put("piperVoice", v) }
    @JvmName("putTtsVoice") fun setTtsVoice(v: String) { ttsVoice = v; put("ttsVoice", v) }
    @JvmName("putTtsPitch") fun setTtsPitch(v: Int) { ttsPitch = v.coerceIn(-50, 50); put("ttsPitch", ttsPitch) }
    @JvmName("putTtsVolume") fun setTtsVolume(v: Int) { ttsVolume = v.coerceIn(0, 100); put("ttsVolume", ttsVolume) }
    @JvmName("putTtsPause") fun setTtsPause(v: Int) { ttsPause = v.coerceIn(0, 2000); put("ttsPause", ttsPause) }
    @JvmName("putTtsContinue") fun setTtsContinue(v: Boolean) { ttsContinue = v; put("ttsContinue", v) }
    @JvmName("putIndent") fun setIndent(v: Boolean) { indent = v; put("indent", v) }
    @JvmName("putParaSpacing") fun setParaSpacing(v: Float) { paraSpacing = v; put("paraSpacing", v) }
    @JvmName("putTexture") fun setTexture(v: Boolean) { texture = v; put("texture", v) }
    @JvmName("putTapZones") fun setTapZones(v: Boolean) { tapZones = v; put("tapZones", v) }
    @JvmName("putBrightness") fun setBrightness(v: Float) { brightness = v; put("brightness", v) }
    @JvmName("putShowStatus") fun setShowStatus(v: Boolean) { showStatus = v; put("showStatus", v) }

    val categoryList: List<String> get() = categories.split('\n').map { it.trim() }.filter { it.isNotEmpty() }
}

/**
 * Guarda los últimos errores (y el último cierre inesperado) para el botón
 * «Copiar informe de errores».
 */
object ErrorLog {
    private lateinit var file: File
    private lateinit var crashFile: File
    private val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)

    fun init(c: Context) {
        file = File(c.filesDir, "errores.log")
        crashFile = File(c.filesDir, "cierre.log")
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            try { crashFile.writeText("[${fmt.format(Date())}] Hilo ${t.name}\n${stack(e)}") } catch (_: Throwable) { }
            // Si el cierre vino del cristal líquido, se apaga para la próxima vez (se puede volver a encender en Ajustes).
            try {
                if (stack(e).contains("shorekeeper.glass"))
                    App.ctx.getSharedPreferences("shorekeeper", android.content.Context.MODE_PRIVATE).edit().putString("liquidGlass", "0").commit()
            } catch (_: Throwable) { }
            previous?.uncaughtException(t, e)
        }
    }

    fun stack(e: Throwable): String = StringWriter().also { e.printStackTrace(PrintWriter(it)) }.toString()

    @Synchronized
    fun record(where: String, e: Throwable) {
        try {
            val entry = AiTranslator.mask("[${fmt.format(Date())}] $where\n${stack(e).lines().take(25).joinToString("\n")}\n\n")
            val old = if (file.exists()) file.readText() else ""
            file.writeText((entry + old).take(60_000))
        } catch (_: Throwable) { }
    }

    @Synchronized
    fun note(where: String, msg: String) {
        try {
            val old = if (file.exists()) file.readText() else ""
            file.writeText((AiTranslator.mask("[${fmt.format(Date())}] $where: $msg") + "\n\n" + old).take(60_000))
        } catch (_: Throwable) { }
    }

    fun clear() { try { file.delete(); crashFile.delete() } catch (_: Throwable) { } }

    /** Informe completo para pegar en el chat. */
    fun report(c: Context, extra: String = ""): String = buildString {
        append("Shorekeeper ").append(Updater.currentName(c)).append(" (").append(Updater.currentCode(c)).append(")\n")
        append("Android ").append(Build.VERSION.RELEASE).append(" (API ").append(Build.VERSION.SDK_INT).append(")\n")
        append("Dispositivo: ").append(Build.MANUFACTURER).append(' ').append(Build.MODEL).append('\n')
        append("ABI: ").append(Build.SUPPORTED_ABIS.joinToString()).append('\n')
        append("Plugins instalados: ").append(Plugins.installed.size).append(" · Motor JS: ").append(PluginEngine.status).append('\n')
        append("Traductor: ").append(Prefs.translator).append(" · último error: ").append(Translator.lastError.ifBlank { "—" }).append('\n')
        if (extra.isNotBlank()) append("\n── Detalle ──\n").append(extra).append('\n')
        if (crashFile.exists()) append("\n── Último cierre inesperado ──\n").append(crashFile.readText().take(8000)).append('\n')
        append("\n── Errores recientes ──\n")
        append(if (file.exists()) AiTranslator.mask(file.readText().take(20_000)) else "(ninguno)")
    }
}
