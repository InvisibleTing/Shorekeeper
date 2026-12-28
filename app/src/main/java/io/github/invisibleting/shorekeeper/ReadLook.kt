package io.github.invisibleting.shorekeeper

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** El aspecto de la lectura: márgenes, letra, temas propios, botones de la barra y orientación. */
object ReadLook {
    private fun num(k: String, d: Float) = Prefs.getString(k, "").toFloatOrNull() ?: d

    // Márgenes. El izquierdo es Prefs.margin (el único que había); los otros parten de lo que ya se veía.
    var right by mutableStateOf(num("margD", -1f)); private set
    var top by mutableStateOf(num("margA", 40f)); private set
    var bottom by mutableStateOf(num("margB", 48f)); private set
    val end get() = if (right < 0f) Prefs.margin else right
    fun putLeft(v: Float) { if (right < 0f) putRight(Prefs.margin); Prefs.setMargin(v) }
    fun putRight(v: Float) { right = v; Prefs.setString("margD", v.toString()) }
    fun putTop(v: Float) { top = v; Prefs.setString("margA", v.toString()) }
    fun putBottom(v: Float) { bottom = v; Prefs.setString("margB", v.toString()) }
    fun resetMargins() { Prefs.setMargin(18f); right = -1f; Prefs.setString("margD", ""); putTop(40f); putBottom(48f) }

    var bold by mutableStateOf(Prefs.getString("letraNegrita", "") == "1"); private set
    fun putBold(v: Boolean) { bold = v; Prefs.setString("letraNegrita", if (v) "1" else "") }
    var italic by mutableStateOf(Prefs.getString("letraCursiva", "") == "1"); private set
    fun putItalic(v: Boolean) { italic = v; Prefs.setString("letraCursiva", if (v) "1" else "") }
    /** Espacio entre letras, en partes del tamaño de la letra. */
    var spacing by mutableStateOf(num("letraEspacio", 0f)); private set
    fun putSpacing(v: Float) { spacing = if (v < 0.004f) 0f else v; Prefs.setString("letraEspacio", spacing.toString()) }

    val FONTS = listOf("serif" to "Lora", "garamond" to "Garamond", "montserrat" to "Montserrat", "sans" to "Sans", "mono" to "Mono")
    fun font(id: String): FontFamily = when (id) { "sans" -> FontFamily.SansSerif; "mono" -> FontFamily.Monospace; "garamond" -> Garamond; "montserrat" -> Grotesk; else -> Serif }

    // ── Temas propios ──
    var mine by mutableStateOf(load()); private set
    private fun load(): List<ReadTheme> = try {
        val a = JSONArray(Prefs.getString("temasMios", "[]"))
        List(a.length()) { i -> a.getJSONObject(i).let { ReadTheme(it.getString("id"), it.getString("n"), Color(it.getInt("bg")), Color(it.getInt("fg")), Color(it.getInt("ac")), it.optString("img"), it.optDouble("a", 0.5).toFloat()) } }
    } catch (e: Exception) { emptyList() }
    private fun store(l: List<ReadTheme>) {
        mine = l
        Prefs.setString("temasMios", JSONArray(l.map { JSONObject().put("id", it.id).put("n", it.name).put("bg", it.bg.toArgb()).put("fg", it.fg.toArgb()).put("ac", it.accent.toArgb()).put("img", it.image).put("a", it.shown.toDouble()) }).toString())
    }
    fun save(t: ReadTheme) { store(if (mine.any { it.id == t.id }) mine.map { if (it.id == t.id) t else it } else mine + t); clean() }
    fun delete(t: ReadTheme) {
        store(mine.filter { it.id != t.id }); clean()
        for (k in listOf("readerDay" to "papel", "readerNight" to "noche")) if (Prefs.getString(k.first, "") == t.id) Prefs.setString(k.first, k.second)
        if (Prefs.readerTheme == t.id) Prefs.setReaderTheme("noche")
    }

    fun dir(ctx: Context) = File(ctx.filesDir, "temas").apply { mkdirs() }
    private fun clean() { val used = mine.map { it.image }.toSet(); dir(App.ctx).listFiles()?.forEach { if (it.name !in used) it.delete() } }
    /** Copia la imagen dentro de la app, a un tamaño razonable. Devuelve su nombre. */
    fun importImage(ctx: Context, uri: Uri): String {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        ctx.contentResolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it, null, o) }
        require(o.outWidth > 0) { L("Ese archivo no es una imagen", "That file isn't an image") }
        var s = 1; while (o.outWidth / (s * 2) >= 1080 && o.outHeight / (s * 2) >= 1080) s *= 2
        val b = ctx.contentResolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = s }) } ?: error(L("No se pudo abrir la imagen", "Couldn't open the image"))
        val turn = try { ctx.contentResolver.openInputStream(uri)!!.use { android.media.ExifInterface(it).getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, 1) } } catch (_: Exception) { 1 }
        val deg = when (turn) { 3 -> 180f; 6 -> 90f; 8 -> 270f; else -> 0f }
        val f = if (deg == 0f) b else android.graphics.Bitmap.createBitmap(b, 0, 0, b.width, b.height, android.graphics.Matrix().apply { postRotate(deg) }, true)
        val name = "t${System.currentTimeMillis()}.jpg"
        File(dir(ctx), name).outputStream().use { f.compress(android.graphics.Bitmap.CompressFormat.JPEG, 88, it) }
        return name
    }

    // ── Botones de la barra de lectura ──
    val BUTTONS = listOf("prev", "caps", "voice", "auto", "day", "settings", "next", "mark", "search", "info", "tr", "names", "turn")
    private const val FIRST = "prev,caps,voice,auto,day,settings,next"
    const val MAX = 8
    var bar by mutableStateOf(Prefs.getString("barra", FIRST).split(',').filter { it in BUTTONS }); private set
    fun putBar(l: List<String>) { bar = l.take(MAX); Prefs.setString("barra", bar.joinToString(",")) }
    fun resetBar() = putBar(FIRST.split(','))
    fun label(b: String) = when (b) {
        "prev" -> L("Capítulo anterior", "Previous chapter"); "caps" -> L("Capítulos", "Chapters"); "voice" -> L("Leer en voz alta", "Read aloud"); "auto" -> L("Desplazamiento automático", "Auto-scroll")
        "day" -> L("Día / noche", "Day / night"); "settings" -> L("Ajustes de lectura", "Reading settings"); "next" -> L("Capítulo siguiente", "Next chapter"); "mark" -> L("Poner marcador", "Add bookmark")
        "search" -> L("Buscar en la novela", "Search in the novel"); "info" -> L("Información del libro", "Book information"); "tr" -> L("Traducir", "Translate"); "names" -> L("Corregir nombres", "Fix names")
        else -> L("Orientación de la pantalla", "Screen orientation")
    }

    // ── Orientación al leer ──
    var turn by mutableStateOf(Prefs.getString("orientacion", "auto")); private set      // auto | vertical | horizontal
    fun putTurn(v: String) { turn = v; Prefs.setString("orientacion", v) }
}

/** Mantiene la orientación elegida mientras el lector está a la vista. */
@Composable
fun KeepTurn() {
    val act = LocalView.current.context as? Activity
    DisposableEffect(ReadLook.turn) {
        act?.requestedOrientation = when (ReadLook.turn) { "vertical" -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT; "horizontal" -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE; else -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED }
        onDispose { act?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED }
    }
}

/** Fondo del tema: su imagen, si tiene. */
@Composable
fun ThemeImage(t: ReadTheme) {
    if (t.image.isBlank()) return
    AsyncImage(File(ReadLook.dir(LocalContext.current), t.image), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alpha = t.shown)
}

@Composable
private fun SlideRow(label: String, value: String, v: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.width(92.dp), style = MaterialTheme.typography.bodyMedium)
        Slider(v, onChange, Modifier.weight(1f), valueRange = range)
        Text(value, Modifier.width(56.dp).padding(start = 8.dp), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
    }
}

@Composable
fun MarginSettings() {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(L("Márgenes", "Margins"), Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
        TextButton(onClick = { ReadLook.resetMargins() }) { Text(L("Como venían", "Reset")) }
    }
    SlideRow(L("Izquierdo", "Left"), "${Prefs.margin.toInt()}", Prefs.margin, 4f..64f) { ReadLook.putLeft(it) }
    SlideRow(L("Derecho", "Right"), "${ReadLook.end.toInt()}", ReadLook.end, 4f..64f) { ReadLook.putRight(it) }
    SlideRow(L("Superior", "Top"), "${ReadLook.top.toInt()}", ReadLook.top, 0f..120f) { ReadLook.putTop(it) }
    SlideRow(L("Inferior", "Bottom"), "${ReadLook.bottom.toInt()}", ReadLook.bottom, 0f..120f) { ReadLook.putBottom(it) }
}

@Composable
fun LetterSettings() {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for ((id, name) in ReadLook.FONTS) FilterChip(Prefs.fontFamily == id, { Prefs.setFontFamily(id) }, { Text(name, fontFamily = ReadLook.font(id)) })
    }
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        FilterChip(ReadLook.bold, { ReadLook.putBold(!ReadLook.bold) }, { Text(L("Negrita", "Bold")) })
        FilterChip(ReadLook.italic, { ReadLook.putItalic(!ReadLook.italic) }, { Text(L("Cursiva", "Italic")) })
    }
    SlideRow(L("Entre letras", "Letter gap"), "${(ReadLook.spacing * 100).toInt()} %", ReadLook.spacing, 0f..0.2f) { ReadLook.putSpacing(it) }
}

/** Los temas de la app y los tuyos. */
@Composable
fun ThemeSettings() {
    var editing by remember { mutableStateOf<ReadTheme?>(null) }
    Row(Modifier.padding(vertical = 8.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        for (t in ReadLook.mine + READ_THEMES) Column(Modifier.width(62.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            val on = Prefs.readerTheme == t.id
            Box(Modifier.size(46.dp).clip(CircleShape).background(t.bg).border(if (on) 3.dp else 1.dp, if (on) t.accent else Color.Gray.copy(alpha = 0.4f), CircleShape)
                .clickable { Prefs.setReaderTheme(t.id) }, contentAlignment = Alignment.Center) {
                ThemeImage(t)
                Text("Aa", color = t.fg, fontFamily = Serif)
            }
            Text(t.name, maxLines = 1, style = MaterialTheme.typography.labelSmall, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        }
    }
    val now = readTheme()
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { editing = now.copy(id = "mio${System.currentTimeMillis()}", name = L("Mi tema ${ReadLook.mine.size + 1}", "My theme ${ReadLook.mine.size + 1}"), image = "") }) { Text(L("Crear tema", "Create theme")) }
        if (ReadLook.mine.any { it.id == now.id }) OutlinedButton(onClick = { editing = now }) { Text(L("Editar «${now.name}»", "Edit \"${now.name}\""), maxLines = 1) }
    }
    editing?.let { ThemeEditor(it) { editing = null } }
}

private val PAPERS = listOf(0xFFFFFFFF, 0xFFFAF7F0, 0xFFF1E7D0, 0xFFDCD7D1, 0xFFDDEEDD, 0xFFD9E6F2, 0xFFF3DDE4, 0xFF3A4149, 0xFF26272B, 0xFF0A1430, 0xFF1B1230, 0xFF10231C, 0xFF000000)
private val INKS = listOf(0xFF000000, 0xFF2A2A2A, 0xFF5B4636, 0xFF16233F, 0xFF1E4D3A, 0xFFFFFFFF, 0xFFDAD7EC, 0xFFC9C9C9, 0xFFCFE0FF, 0xFFF2E3C2, 0xFFBFE3CF)
private val ACCENTS = listOf(0xFF2D4D9B, 0xFF8A5A2B, 0xFF117A8A, 0xFF8E3B6B, 0xFF9DB8F5, 0xFF7FD6FF, 0xFFB9A8FF, 0xFFF2C14E, 0xFF63D2C6, 0xFFFFB596)

@Composable
private fun ColorPick(title: String, c: Color, ready: List<Long>, onChange: (Color) -> Unit) {
    var fine by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
        TextButton(onClick = { fine = !fine }) { Text(if (fine) L("Listo", "Done") else L("Ajustar", "Fine-tune")) }
    }
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (l in ready) { val x = Color(l); Box(Modifier.size(34.dp).clip(CircleShape).background(x).border(if (x == c) 3.dp else 1.dp, if (x == c) MaterialTheme.colorScheme.primary else Color.Gray.copy(alpha = 0.5f), CircleShape).clickable { onChange(x) }) }
    }
    if (fine) {
        // El tono se recuerda aparte: con gris o negro el color ya no lo dice y la barra volvería a cero.
        var hsv by remember { mutableStateOf(FloatArray(3).also { android.graphics.Color.colorToHSV(c.toArgb(), it) }) }
        fun put(i: Int, v: Float) { hsv = hsv.copyOf().also { it[i] = v }; onChange(Color(android.graphics.Color.HSVToColor(hsv))) }
        SlideRow(L("Tono", "Hue"), "${hsv[0].toInt()}°", hsv[0], 0f..359f) { put(0, it) }
        SlideRow(L("Color", "Saturation"), "${(hsv[1] * 100).toInt()} %", hsv[1], 0f..1f) { put(1, it) }
        SlideRow(L("Luz", "Brightness"), "${(hsv[2] * 100).toInt()} %", hsv[2], 0f..1f) { put(2, it) }
    }
    Gap(6)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ThemeEditor(start: ReadTheme, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var t by remember { mutableStateOf(start) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            try { val name = withContext(Dispatchers.IO) { ReadLook.importImage(ctx, uri) }; t = t.copy(image = name, shown = if (t.image.isBlank()) 0.4f else t.shown) }
            catch (e: Exception) { ErrorLog.record("Imagen del tema", e); toast(ctx, L("No se pudo usar: ", "Couldn't use it: ") + e.message) }
        }
    }
    val own = ReadLook.mine.any { it.id == start.id }
    ModalBottomSheet(modifier = Modifier.warmTint(), onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.9f).padding(horizontal = 20.dp)) {
            Box(Modifier.fillMaxWidth().height(150.dp).clip(RoundedCornerShape(16.dp)).background(t.bg).border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp))) {
                ThemeImage(t)
                Column(Modifier.padding(16.dp)) {
                    Text(L("Capítulo 1: La orilla", "Chapter 1: The shore"), color = t.fg, fontFamily = Garamond, style = MaterialTheme.typography.titleLarge)
                    Text(androidx.compose.ui.text.buildAnnotatedString {
                        append(L("La luna caía despacio sobre la orilla ", "The moon fell slowly over the shore ")); val a = length
                        append(L("y el viento respondió.", "and the wind answered.")); addStyle(androidx.compose.ui.text.SpanStyle(color = t.accent, background = t.accent.copy(alpha = 0.22f)), a, length)
                    }, Modifier.padding(top = 8.dp), color = t.fg, fontFamily = ReadLook.font(Prefs.fontFamily), style = MaterialTheme.typography.bodyLarge)
                }
            }
            if (kotlin.math.abs(t.bg.luminance() - t.fg.luminance()) < 0.18f) Text(L("El texto y el fondo se parecen mucho: costará leer.", "Text and background are too similar: it'll be hard to read."), Modifier.padding(top = 6.dp), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(top = 8.dp)) {
                OutlinedTextField(t.name, { t = t.copy(name = it.take(24)) }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(L("Nombre", "Name")) })
                Gap(8)
                ColorPick(L("Fondo", "Background"), t.bg, PAPERS) { t = t.copy(bg = it) }
                ColorPick(L("Texto", "Text"), t.fg, INKS) { t = t.copy(fg = it) }
                ColorPick(L("Detalles y voz", "Accents and voice"), t.accent, ACCENTS) { t = t.copy(accent = it) }
                Text(L("Imagen de fondo", "Background image"), style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { try { picker.launch(arrayOf("image/*")) } catch (e: Exception) { toast(ctx, L("Este teléfono no tiene selector de archivos", "This phone has no file picker")) } }) { Text(if (t.image.isBlank()) L("Elegir imagen", "Choose image") else L("Cambiar imagen", "Change image")) }
                    if (t.image.isNotBlank()) TextButton(onClick = { t = t.copy(image = "") }) { Text(L("Quitar", "Remove")) }
                }
                if (t.image.isNotBlank()) SlideRow(L("Intensidad", "Strength"), "${(t.shown * 100).toInt()} %", t.shown, 0.05f..1f) { t = t.copy(shown = it) }
                Gap(12)
            }
            Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (own) TextButton(onClick = { ReadLook.delete(start); onDismiss() }) { Text(L("Eliminar", "Delete"), color = MaterialTheme.colorScheme.error) }
                Box(Modifier.weight(1f))
                TextButton(onClick = onDismiss) { Text(L("Cancelar", "Cancel")) }
                Button(onClick = { ReadLook.save(t.copy(name = t.name.trim().ifBlank { L("Mi tema", "My theme") })); Prefs.setReaderTheme(t.id); onDismiss() }) { Text(L("Guardar tema", "Save theme")) }
            }
        }
    }
}

@Composable
fun TurnSettings() {
    Text(L("Orientación al leer", "Orientation while reading"), style = MaterialTheme.typography.labelLarge)
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for ((id, l) in listOf("auto" to L("La del teléfono", "Phone's"), "vertical" to L("Vertical", "Portrait"), "horizontal" to L("Horizontal", "Landscape"))) FilterChip(ReadLook.turn == id, { ReadLook.putTurn(id) }, { Text(l) })
    }
}

/** Qué botones salen en la barra de lectura y en qué orden. */
@Composable
fun BarSettings() {
    var open by remember { mutableStateOf(false) }
    OutlinedButton(onClick = { open = true }, Modifier.fillMaxWidth()) { Text(L("Botones de la barra de lectura", "Reading bar buttons")) }
    if (open) BarSheet { open = false }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BarSheet(onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val on = ReadLook.bar
    ModalBottomSheet(modifier = Modifier.warmTint(), onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 24.dp)) {
            Text(L("Botones de la barra", "Bar buttons"), style = MaterialTheme.typography.titleLarge)
            Text(L("Marca hasta ${ReadLook.MAX} y ordénalos con las flechas. Lo que quites sigue en el menú ⋮.", "Check up to ${ReadLook.MAX} and sort them with the arrows. What you remove stays in the ⋮ menu."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(Modifier.fillMaxWidth().padding(vertical = 10.dp).clip(RoundedCornerShape(20.dp)).background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)).padding(vertical = 10.dp), horizontalArrangement = Arrangement.SpaceEvenly) { for (b in on) BarIcon(b, MaterialTheme.colorScheme.onSurface) }
            for (b in on + ReadLook.BUTTONS.filter { it !in on }) { val i = on.indexOf(b)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(i >= 0, { v -> if (!v) ReadLook.putBar(on - b) else if (on.size >= ReadLook.MAX) toast(ctx, L("Caben ${ReadLook.MAX}: quita uno antes", "Only ${ReadLook.MAX} fit: remove one first")) else ReadLook.putBar(on + b) })
                    BarIcon(b, MaterialTheme.colorScheme.primary)
                    Text(ReadLook.label(b), Modifier.weight(1f).padding(start = 12.dp))
                    if (i >= 0) {
                        fun move(d: Int) = ReadLook.putBar(on.toMutableList().also { it.removeAt(i); it.add(i + d, b) })
                        IconButton(enabled = i > 0, onClick = { move(-1) }) { Icon(Icons.Default.KeyboardArrowUp, L("Subir ", "Move up ") + ReadLook.label(b)) }
                        IconButton(enabled = i < on.lastIndex, onClick = { move(1) }) { Icon(Icons.Default.KeyboardArrowDown, L("Bajar ", "Move down ") + ReadLook.label(b)) }
                    }
                }
            }
            TextButton(onClick = { ReadLook.resetBar() }) { Text(L("Como venían", "Reset")) }
        }
    }
}

@Composable
fun BarIcon(b: String, tint: Color, dark: Boolean = true, marked: Boolean = false) {
    val d = when (b) {
        "voice" -> R.drawable.ic_n_headphones; "auto" -> R.drawable.ic_scroll; "day" -> if (dark) R.drawable.ic_sun else R.drawable.ic_moon; "caps" -> R.drawable.ic_list
        "mark" -> if (marked) R.drawable.ic_bookmark_on else R.drawable.ic_bookmark; "tr" -> R.drawable.ic_globe; "names" -> R.drawable.ic_mark; "turn" -> R.drawable.ic_rotate; else -> 0
    }
    val l = ReadLook.label(b)
    if (d != 0) Icon(painterResource(d), l, Modifier.size(24.dp), tint = tint)
    else Icon(when (b) { "prev" -> Icons.AutoMirrored.Filled.KeyboardArrowLeft; "next" -> Icons.AutoMirrored.Filled.KeyboardArrowRight; "search" -> Icons.Default.Search; "info" -> Icons.Default.Info; else -> Icons.Default.Settings }, l, tint = tint)
}

/** Unos párrafos alrededor del que se tocó, para elegir el trozo que quieras y copiarlo o compartirlo. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SelectSheet(paras: List<String>, at: Int, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val near = remember { ((at - 3).coerceAtLeast(0)..(at + 5).coerceAtMost(paras.lastIndex)).filter { !paras[it].startsWith(IMG) } }
    val text = remember { near.joinToString("\n\n") { paras[it] } }
    var v by remember { val from = near.takeWhile { it < at }.sumOf { paras[it].length + 2 }; mutableStateOf(TextFieldValue(text, TextRange(from, from + paras[at].length))) }
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    androidx.compose.runtime.LaunchedEffect(Unit) { kotlinx.coroutines.delay(350); try { focus.requestFocus() } catch (_: Exception) { } }
    val chosen = v.text.substring(v.selection.min, v.selection.max).trim()
    ModalBottomSheet(modifier = Modifier.warmTint(), onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.8f).padding(horizontal = 20.dp).padding(bottom = 16.dp)) {
            Text(L("Mantén pulsada una palabra y arrastra las puntas para elegir el trozo.", "Long-press a word and drag the handles to choose the text."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Column(Modifier.weight(1f).padding(vertical = 10.dp).verticalScroll(rememberScrollState())) {
                BasicTextField(v, { v = it.copy(text = text) }, Modifier.fillMaxWidth().focusRequester(focus), readOnly = true, cursorBrush = SolidColor(Color.Transparent),
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface, fontFamily = ReadLook.font(Prefs.fontFamily)))
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(enabled = chosen.isNotEmpty(), onClick = { copyText(ctx, "Shorekeeper", chosen); onDismiss() }, modifier = Modifier.weight(1f)) { Text(L("Copiar", "Copy")) }
                OutlinedButton(enabled = chosen.isNotEmpty(), onClick = {
                    ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, chosen), null)); onDismiss()
                }, modifier = Modifier.weight(1f)) { Text(L("Compartir", "Share")) }
            }
        }
    }
}
