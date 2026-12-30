package io.github.invisibleting.shorekeeper

import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.draw.drawBehind
import io.github.invisibleting.shorekeeper.glass.backdrop.drawBackdrop
import io.github.invisibleting.shorekeeper.glass.backdrop.effects.blur
import io.github.invisibleting.shorekeeper.glass.backdrop.effects.lens
import io.github.invisibleting.shorekeeper.glass.backdrop.effects.vibrancy
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest

// ── Navegación ──

sealed class Screen {
    data object Home : Screen()
    data class Source(val id: String, val query: String = "") : Screen()
    data class GlobalSearch(val query: String) : Screen()
    data class Novel(val sourceId: String, val path: String, val title: String = "", val cover: String? = null, val collect: Boolean = false) : Screen()
    data class Reader(val key: String, val index: Int) : Screen()
    data class Player(val key: String) : Screen()
    data object PluginsManager : Screen()
    data object RulesManager : Screen()
    data object LinkSites : Screen()
    data object SourceList : Screen()
    data class Browser(val url: String) : Screen()
    data class Settings(val page: String) : Screen()
}

object Nav {
    /** Posición continua del deslizador de pestañas (0..3), para animar el fondo y la barra. */
    var pagerPos by androidx.compose.runtime.mutableFloatStateOf(0f)
    val stack = mutableStateListOf<Screen>(Screen.Home)
    var tab by mutableStateOf(0)
    val top: Screen get() = stack.last()
    fun go(s: Screen) { stack.add(s) }
    fun back(): Boolean {
        if (stack.size <= 1) return false
        stack.removeAt(stack.size - 1); return true
    }
    /** Abre una novela; si ya está en la biblioteca usa su ficha guardada. */
    fun openNovel(sourceId: String, path: String, title: String = "", cover: String? = null, collect: Boolean = false) = go(Screen.Novel(sourceId, path, title, cover, collect))
}

// ── Utilidades ──

fun copyText(ctx: Context, label: String, text: String) {
    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText(label, text))
    Toast.makeText(ctx, L("Copiado", "Copied"), Toast.LENGTH_SHORT).show()
}

fun toast(ctx: Context, msg: String) = Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()

fun langName(code: String): String = when (code.lowercase()) {
    "en", "english" -> "English"
    "es", "spanish", "español" -> "Español"
    "pt", "pt-br", "portuguese" -> "Português"
    "fr", "french" -> "Français"
    "id", "indonesian" -> "Indonesia"
    "zh", "chinese", "中文" -> "中文"
    "ja", "japanese", "日本語" -> "日本語"
    "ko", "korean", "한국어" -> "한국어"
    "ru", "russian" -> "Русский"
    "vi", "vietnamese" -> "Tiếng Việt"
    "ar", "arabic" -> "العربية"
    "tr", "turkish" -> "Türkçe"
    "th", "thai" -> "ไทย"
    "de", "german" -> "Deutsch"
    "it", "italian" -> "Italiano"
    "multi", "" -> L("Varios", "Multi")
    else -> code
}

// ── Componentes ──

@Composable
fun Cover(url: String?, title: String, modifier: Modifier = Modifier, corner: Int = 10, label: Boolean = true) {
    val ctx = LocalContext.current
    Box(
        modifier.aspectRatio(0.7f).clip(RoundedCornerShape(corner.dp))
            .background(Brush.linearGradient(listOf(Color(0xFF0B1240), Color(0xFF1E3C9A), Color(0xFF4F86E8)),
                start = androidx.compose.ui.geometry.Offset.Zero, end = androidx.compose.ui.geometry.Offset.Infinite))
    ) {
        // Portada de Shorekeeper: noche azul, una mariposa y el título en Garamond.
        androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
            val w = size.width; val h = size.height
            drawCircle(Brush.radialGradient(listOf(Color(0x557FD4FF), Color.Transparent), androidx.compose.ui.geometry.Offset(w * 0.5f, h * 0.3f), w * 0.7f),
                w * 0.7f, androidx.compose.ui.geometry.Offset(w * 0.5f, h * 0.3f))
            artButterfly(androidx.compose.ui.geometry.Offset(w * 0.5f, h * (if (label) 0.27f else 0.45f)), w * 0.18f, 0.95f, 0f, 0.95f, true)
        }
        if (label) Text(
            title, Modifier.align(Alignment.BottomCenter).padding(horizontal = 8.dp, vertical = 14.dp), maxLines = 4, overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.titleSmall.copy(fontFamily = Garamond), textAlign = TextAlign.Center, color = Color(0xFFEFF5FF),
        )
        // Las hojas blancas de «sin portada» que ponen algunos sitios se cambian por la de Shorekeeper.
        if (!url.isNullOrBlank() && !url.startsWith("sk:") && !CoverCare.isBlank(url)) {
            AsyncImage(
                model = ImageRequest.Builder(ctx).data(url).crossfade(true).addHeader("User-Agent", Http.UA).build(),
                contentDescription = title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BackBar(title: String, subtitle: String = "", actions: @Composable () -> Unit = {}) {
    TopAppBar(
        title = {
            Column {
                Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleLarge)
                if (subtitle.isNotBlank()) Text(subtitle, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        navigationIcon = { IconButton(onClick = { Nav.back() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, L("Atrás", "Back")) } },
        actions = { actions() },
        colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
    )
}

@Composable
fun Loading(text: String = "") {
    Column(Modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        CircularProgressIndicator()
        if (text.isNotBlank()) {
            Spacer(Modifier.height(12.dp))
            Text(text, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun EmptyState(title: String, text: String, action: (@Composable () -> Unit)? = null) {
    Column(Modifier.fillMaxWidth().padding(20.dp).glass(24).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Image(painterResource(R.drawable.ic_mark), null, Modifier.size(84.dp).alpha(0.85f))
        Spacer(Modifier.height(12.dp))
        Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        Spacer(Modifier.height(6.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (action != null) { Spacer(Modifier.height(16.dp)); action() }
    }
}

/** Caja de error con botón «Copiar informe de errores». */
@Composable
fun ErrorBox(message: String, detail: String = "", onRetry: (() -> Unit)? = null) {
    val ctx = LocalContext.current
    Surface(
        Modifier.fillMaxWidth().padding(16.dp), shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.6f),
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(L("Algo salió mal", "Something went wrong"), fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onErrorContainer)
            Spacer(Modifier.height(4.dp))
            Text(message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onErrorContainer)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (onRetry != null) OutlinedButton(onClick = onRetry) { Text(L("Reintentar", "Retry")) }
                TextButton(onClick = { copyText(ctx, "informe", ErrorLog.report(ctx, "$message\n$detail")) }) {
                    Text(L("Copiar informe de errores", "Copy error report"))
                }
            }
        }
    }
}

@Composable
fun Badge(text: String, color: Color = MaterialTheme.colorScheme.primary, onColor: Color = MaterialTheme.colorScheme.onPrimary) {
    Box(Modifier.clip(RoundedCornerShape(6.dp)).background(color).padding(horizontal = 6.dp, vertical = 2.dp)) {
        Text(text, color = onColor, fontSize = 11.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
fun SourceIcon(url: String?, name: String, size: Int = 36) {
    Box(
        Modifier.size(size.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Text(name.take(1).uppercase(), color = MaterialTheme.colorScheme.onPrimaryContainer, fontWeight = FontWeight.Bold)
        if (!url.isNullOrBlank()) AsyncImage(url, name, Modifier.fillMaxSize().clip(CircleShape), contentScale = ContentScale.Crop)
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier.padding(start = 12.dp, end = 12.dp, top = 16.dp, bottom = 6.dp).glass(12).padding(horizontal = 12.dp, vertical = 6.dp),
        style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
}

@Composable
fun InfoDialog(title: String, text: String, onDismiss: () -> Unit) {
    AlertDialog(modifier = Modifier.warmTint(), onDismissRequest = onDismiss, confirmButton = { TextButton(onClick = onDismiss) { Text("OK") } },
        title = { Text(title) }, text = { Text(text) })
}

/** Texto markdown muy simple (títulos, viñetas y negritas básicas) para las notas de versión. */
@Composable
fun SimpleMarkdown(md: String) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        md.lines().forEach { raw ->
            val l = raw.trimEnd()
            when {
                l.isBlank() -> Spacer(Modifier.height(4.dp))
                l.startsWith("#") -> Text(l.trimStart('#').trim(), style = MaterialTheme.typography.titleMedium)
                l.trimStart().startsWith("- ") || l.trimStart().startsWith("* ") ->
                    Row { Text("•  "); Text(l.trimStart().drop(2).replace("**", ""), style = MaterialTheme.typography.bodyMedium) }
                else -> Text(l.replace("**", ""), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

val ScreenPadding = PaddingValues(horizontal = 16.dp)

/** Botón rápido de día / noche para toda la app. */
@Composable
fun DayNightButton() {
    val dark = isDark()
    androidx.compose.material3.IconButton(onClick = { Prefs.setThemeMode(if (dark) "claro" else "oscuro") }) {
        androidx.compose.material3.Icon(painterResource(if (dark) R.drawable.ic_sun else R.drawable.ic_moon),
            if (dark) L("Modo día", "Day mode") else L("Modo noche", "Night mode"))
    }
}

/** Color «cristal»: superficie translúcida para que el texto se lea sobre el fondo con arte. */
@Composable
fun glassColor(): Color = MaterialTheme.colorScheme.surface.copy(alpha = if (isDark()) 0.60f else 0.72f)

/** Cuánto se ha bajado en la portada de la Biblioteca (0 = arriba del todo, 1 = abajo). Mueve el fondo. */
object Hero { var lib by androidx.compose.runtime.mutableFloatStateOf(0f) }

@Composable
fun Modifier.glass(corner: Int = 20, frost: Int = 9, tint: Color? = null): Modifier {
    val shape = RoundedCornerShape(corner.dp)
    val slot = LocalGlass.current
    // Cristal líquido (Android 13+): difumina y deforma el fondo de verdad, con el borde iluminado.
    if (slot != null && slot.active && Live.liquid && corner > 10 && android.os.Build.VERSION.SDK_INT >= 33) {
        val d = androidx.compose.ui.platform.LocalDensity.current
        val dark = isDark()
        val fill = (tint ?: MaterialTheme.colorScheme.surface).copy(alpha = (if (dark) (if (Prefs.artBackground && Live.fondo.bright) 0.70f else 0.42f) else 0.5f) + (if (frost > 9) 0.1f else 0f))
        val scale = 0.33f
        val blurPx = with(d) { frost.dp.toPx() } * scale
        val bandPx = with(d) { 20.dp.toPx() } * scale
        val amountPx = with(d) { 24.dp.toPx() } * scale
        // Se recuerda entre redibujos: sin esto, el brillo y la sombra se volvían a grabar cada vez.
        return this.then(androidx.compose.runtime.remember(slot, corner, frost, fill, d) { Modifier.drawBackdrop(
            backdrop = slot.backdrop, shape = { shape },
            effects = {
                vibrancy()
                blur(blurPx)
                lens(kotlin.math.min(bandPx, kotlin.math.min(size.width, size.height) / 2f), amountPx, depthEffect = true, chromaticAberration = true)
            },
            onDrawSurface = { drawRect(fill) },
            backdropScale = scale,
        ) })
    }
    return this.clip(shape).background(tint?.copy(alpha = 0.93f) ?: glassColor()).border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f), shape)
}

/** El fondo que muestrea el cristal de una pantalla. Lo graba [ArtBackground]. */
class GlassSlot(
    /** Donde se graba el fondo. */
    val layer: io.github.invisibleting.shorekeeper.glass.backdrop.backdrops.LayerBackdrop,
    /** Lo que lee el cristal: ese fondo, solo o combinado con otro. */
    val backdrop: io.github.invisibleting.shorekeeper.glass.backdrop.Backdrop = layer,
) {
    var active by androidx.compose.runtime.mutableStateOf(false)
}
val LocalGlass = androidx.compose.runtime.staticCompositionLocalOf<GlassSlot?> { null }

/** Cada pantalla tiene su propio fondo para el cristal. */
@Composable
fun GlassScope(content: @Composable () -> Unit) {
    val b = io.github.invisibleting.shorekeeper.glass.backdrop.backdrops.rememberLayerBackdrop()
    val slot = androidx.compose.runtime.remember(b) { GlassSlot(b) }
    androidx.compose.runtime.CompositionLocalProvider(LocalGlass provides slot) { content() }
}

/** Nombre de la pantalla en letra caligráfica. */
@Composable
fun PageTitle(text: String, modifier: Modifier = Modifier, onArt: Boolean = false, clear: Boolean = false) {
    if (clear && Prefs.artBackground && Live.fondo.busy) {
        val ink = Color(0xFF0B1430)
        Text(text, modifier.drawBehind {
            // Mancha oscura muy difuminada, más ancha que el título, para que no se confunda con el dibujo.
            val r = size.width * 0.75f
            scale(1f, 0.42f, center) { drawCircle(androidx.compose.ui.graphics.Brush.radialGradient(0f to ink.copy(alpha = 0.72f), 0.55f to ink.copy(alpha = 0.50f), 1f to Color.Transparent, center = center, radius = r), r) }
        }, style = SkType.Page.copy(shadow = androidx.compose.ui.graphics.Shadow(ink.copy(alpha = 0.9f), androidx.compose.ui.geometry.Offset(0f, 2f), 14f)), color = Color(0xFFF7FAFF), maxLines = 1)
        return
    }
    // Sobre un fondo claro sin oscurecer (Inicio de noche) el título va en tinta.
    if (clear && isDark() && Prefs.artBackground && Live.fondo.bright) {
        Text(text, modifier, style = SkType.Page.copy(shadow = androidx.compose.ui.graphics.Shadow(Color.White.copy(alpha = 0.7f), androidx.compose.ui.geometry.Offset.Zero, 14f)), color = Color(0xFF16233F), maxLines = 1)
        return
    }
    // Sobre un fondo de cielo oscuro el título va claro aun de día; sobre uno claro, según el tema.
    val pale = onArt && (isDark() || !Live.fondo.bright)
    val light = pale || isDark()
    val shadow = androidx.compose.ui.graphics.Shadow(Color.Black.copy(alpha = if (light) 0.6f else 0.2f), androidx.compose.ui.geometry.Offset(0f, 2f), 12f)
    Text(text, modifier, style = SkType.Page.copy(shadow = shadow), color = if (pale) Color(0xFFF2F7FF) else MaterialTheme.colorScheme.onBackground, maxLines = 1)
}

/** Etiqueta pequeña en mayúsculas espaciadas, sobre un encabezado. */
@Composable
fun Strapline(text: String, modifier: Modifier = Modifier) {
    Text(text.uppercase(), modifier, style = SkType.Strap, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
}

/** Panel de cristal con contenido en columna. */
@Composable
fun Glass(modifier: Modifier = Modifier, padding: Int = 16, content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    Column(modifier.glass().padding(padding.dp), content = content)
}

@Composable
fun Gap(h: Int = 8) = Spacer(Modifier.height(h.dp))

@Composable
fun HGap(w: Int = 8) = Spacer(Modifier.width(w.dp))


/** Nombre de una novela como encabezado: caligráfico si es corto y en letras latinas (la letra no tiene chino ni japonés). */
@Composable
fun NovelName(title: String, modifier: Modifier = Modifier, big: Float = 40f) {
    val latin = title.isNotBlank() && title.count { it.isLetter() && it.code < 0x2000 } >= title.count { it.isLetter() } * 0.9f
    val caps = title.any { it.isUpperCase() } && title.none { it.isLowerCase() }
    val style = if (latin && !caps && title.length <= 42) SkType.Page.copy(fontSize = big.sp, lineHeight = (big * 1.12f).sp)
                else MaterialTheme.typography.headlineMedium
    Text(title, modifier, style = style, textAlign = TextAlign.Center, maxLines = 3, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
}
