package io.github.invisibleting.shorekeeper

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight
import androidx.core.view.WindowCompat

/** Quetzal Design System: paleta con colores claros, oscuros y de acento. */
class Pal(
    val id: String, val name: String,
    val lp: Long, val lc: Long, val dp: Long, val dc: Long,
    val accL: Long, val accD: Long,
    val bgL: Long, val bgD: Long, val sfD: Long, val olL: Long, val olD: Long,
)

val PALETTES = listOf(
    // Predeterminada: azules del ícono (mar nocturno, mariposas y cabello) sobre noche azul-violeta.
    Pal("shorekeeper", "Shorekeeper", 0xFF2D4D9B, 0xFFDCE6FF, 0xFF9DB8F5, 0xFF1C3679, 0xFF1B7FC4, 0xFF7FD6FF,
        0xFFF5F7FF, 0xFF080A22, 0xFF10153A, 0xFFC7D0EC, 0xFF2A3566),
    Pal("mariposa", "Mariposa", 0xFF0F6FA8, 0xFFD5EEFF, 0xFF7FD6FF, 0xFF0B4A73, 0xFF5B4FC4, 0xFFB9A8FF,
        0xFFF3FAFF, 0xFF060E22, 0xFF0D1A33, 0xFFC1DCEC, 0xFF23405C),
    Pal("noche", "Noche violeta", 0xFF4B3FB0, 0xFFE5E0FF, 0xFFB9A8FF, 0xFF3A2D8C, 0xFFB8860B, 0xFFF2C14E,
        0xFFF8F7FF, 0xFF0B0A1E, 0xFF15132E, 0xFFD0CCEB, 0xFF3A3768),
    Pal("estrella", "Estrella", 0xFF3D5A80, 0xFFE0E8F5, 0xFFC9D6EA, 0xFF2B4466, 0xFF9C7A2E, 0xFFE9D9A6,
        0xFFF7F8FB, 0xFF0C0F1A, 0xFF151A28, 0xFFCDD4E0, 0xFF384258),
    Pal("quetzal", "Quetzal", 0xFF117A8A, 0xFFD3F1F2, 0xFF63D2C6, 0xFF0E4E5C, 0xFFB38600, 0xFFF2C14E,
        0xFFF4FAFB, 0xFF070924, 0xFF10133A, 0xFFC4DADD, 0xFF2B3070),
    Pal("bosque", "Bosque", 0xFF2E7D4F, 0xFFDDF2E4, 0xFFA8DDB8, 0xFF1F5A38, 0xFFB8860B, 0xFFE0B84C,
        0xFFF6FBF7, 0xFF101713, 0xFF18211B, 0xFFC5D9CB, 0xFF3B4C41),
    Pal("atardecer", "Atardecer", 0xFFC2551F, 0xFFFFE3D4, 0xFFFFB596, 0xFF8A3A12, 0xFF8E3B6B, 0xFFF0A0C8,
        0xFFFFF8F4, 0xFF1C1310, 0xFF271B16, 0xFFE6CDBF, 0xFF55403A),
    Pal("grafito", "Grafito", 0xFF3F4850, 0xFFE2E5E8, 0xFFC5CCD2, 0xFF3A4147, 0xFF8A6A00, 0xFFE0B84C,
        0xFFF7F7F8, 0xFF121314, 0xFF1B1C1E, 0xFFD0D3D6, 0xFF45484C),
)

const val DYNAMIC_ID = "dinamico"
val dynamicAvailable: Boolean get() = Build.VERSION.SDK_INT >= 31

/** Fuente serif incluida en la app (Lora, licencia OFL) para títulos y lectura. */
val Serif = FontFamily(Font(R.font.lora_400, FontWeight.Normal), Font(R.font.lora_600, FontWeight.SemiBold), Font(R.font.lora_700, FontWeight.Bold))

/*
 * Estilo editorial tomado de AETHER (GPL-3.0), con letras de licencia libre (SIL OFL):
 * Pinyon Script para el nombre de cada pantalla, EB Garamond para encabezados y títulos,
 * Montserrat en mayúsculas espaciadas para etiquetas. Lora queda para leer novelas.
 */
// Un archivo por grosor: con las letras variables, Android usaba el grosor de fábrica del archivo, y el de
// Montserrat es el más fino (100): las etiquetas y los botones casi no se leían.
private fun face(resId: Int, weight: Int, italic: Boolean = false) = Font(resId, FontWeight(weight),
    if (italic) androidx.compose.ui.text.font.FontStyle.Italic else androidx.compose.ui.text.font.FontStyle.Normal)

/** Letra caligráfica: solo para el nombre de la app y de cada pantalla. */
val Script = FontFamily(Font(R.font.pinyon_script, FontWeight.Normal))
val Garamond = FontFamily(face(R.font.eb_garamond_400, 400), face(R.font.eb_garamond_500, 500), face(R.font.eb_garamond_600, 600),
    face(R.font.eb_garamond_700, 700), face(R.font.eb_garamond_italic_400, 400, true), face(R.font.eb_garamond_italic_500, 500, true))
val Grotesk = FontFamily(face(R.font.montserrat_400, 400), face(R.font.montserrat_500, 500), face(R.font.montserrat_600, 600))

private val BaseType = Typography()
val AppTypography = Typography(
    displayLarge = BaseType.displayLarge.copy(fontFamily = Garamond),
    displayMedium = BaseType.displayMedium.copy(fontFamily = Garamond),
    displaySmall = BaseType.displaySmall.copy(fontFamily = Garamond),
    headlineLarge = BaseType.headlineLarge.copy(fontFamily = Garamond, fontWeight = FontWeight.Medium),
    headlineMedium = BaseType.headlineMedium.copy(fontFamily = Garamond, fontWeight = FontWeight.Medium),
    headlineSmall = BaseType.headlineSmall.copy(fontFamily = Garamond, fontWeight = FontWeight.Medium),
    titleLarge = BaseType.titleLarge.copy(fontFamily = Garamond, fontWeight = FontWeight.SemiBold),
    titleMedium = BaseType.titleMedium.copy(fontFamily = Garamond, fontWeight = FontWeight.SemiBold),
    labelLarge = BaseType.labelLarge.copy(fontFamily = Grotesk, fontWeight = FontWeight.Medium),
    labelMedium = BaseType.labelMedium.copy(fontFamily = Grotesk, fontWeight = FontWeight.Medium),
    labelSmall = BaseType.labelSmall.copy(fontFamily = Grotesk, fontWeight = FontWeight.Medium),
)

/** Estilos con nombre propio. */
object SkType {
    /** El nombre de la pantalla, grande y caligráfico: «Biblioteca», «Explorar». */
    val Page = androidx.compose.ui.text.TextStyle(fontFamily = Script, fontSize = 46.sp, lineHeight = 52.sp)
    /** Etiqueta pequeña en mayúsculas espaciadas encima de un encabezado. */
    val Strap = androidx.compose.ui.text.TextStyle(fontFamily = Grotesk, fontWeight = FontWeight.Medium, fontSize = 10.sp,
        letterSpacing = 2.4.sp)
}

/** Resortes como los de Apple (respuesta en segundos y amortiguación), en vez de animaciones de duración fija. */
object Fluid {
    /** [stop] = a qué distancia se da por terminada (en píxeles, para lo que se desliza). */
    fun <T> spring(response: Float = 0.45f, damping: Float = 0.86f, stop: T? = null): androidx.compose.animation.core.SpringSpec<T> {
        val w = 2f * kotlin.math.PI.toFloat() / response
        return androidx.compose.animation.core.spring(dampingRatio = damping, stiffness = w * w, visibilityThreshold = stop)
    }
    /** Un toque más elástico, para lo que se toca con el dedo. */
    fun <T> bouncy(): androidx.compose.animation.core.SpringSpec<T> = spring(0.4f, 0.72f)
}

private fun scheme(p: Pal, dark: Boolean): ColorScheme {
    return if (dark) {
        val sf = Color(p.sfD); val bg = Color(p.bgD); val ol = Color(p.olD)
        darkColorScheme(
            primary = Color(p.dp), onPrimary = Color(0xFF0B0B18),
            primaryContainer = Color(p.dc), onPrimaryContainer = Color(p.lc),
            secondary = Color(p.accD), onSecondary = Color(0xFF0B0B18),
            secondaryContainer = lerp(Color(p.dc), sf, 0.35f), onSecondaryContainer = Color(p.lc),
            background = bg, surface = sf, onBackground = Color(0xFFE6E6F2), onSurface = Color(0xFFE6E6F2),
            onSurfaceVariant = Color(0xFFB6B8CE), outline = lerp(ol, Color.White, 0.25f), outlineVariant = ol,
            surfaceVariant = lerp(sf, ol, 0.45f),
            surfaceContainerLowest = bg, surfaceContainerLow = sf, surfaceContainer = sf,
            surfaceContainerHigh = lerp(sf, ol, 0.2f), surfaceContainerHighest = lerp(sf, ol, 0.35f),
        )
    } else {
        val sf = Color.White; val bg = Color(p.bgL); val ol = Color(p.olL)
        lightColorScheme(
            primary = Color(p.lp), onPrimary = Color.White,
            primaryContainer = Color(p.lc), onPrimaryContainer = Color(p.dc),
            secondary = Color(p.accL), onSecondary = Color.White,
            secondaryContainer = lerp(Color(p.lc), Color.White, 0.3f), onSecondaryContainer = Color(p.dc),
            background = bg, surface = sf, onSurfaceVariant = Color(0xFF5B5D72),
            outline = lerp(ol, Color.Black, 0.25f), outlineVariant = ol, surfaceVariant = lerp(bg, ol, 0.4f),
            surfaceContainerLowest = Color.White, surfaceContainerLow = sf, surfaceContainer = bg,
            surfaceContainerHigh = lerp(bg, ol, 0.2f), surfaceContainerHighest = lerp(bg, ol, 0.35f),
        )
    }
}

@Composable
fun isDark(): Boolean = when (Prefs.themeMode) {
    "oscuro" -> true
    "claro" -> false
    else -> isSystemInDarkTheme()
}

@Composable
fun AppTheme(content: @Composable () -> Unit) {
    val dark = isDark()
    val ctx = LocalContext.current
    val colors = if (Prefs.palette == DYNAMIC_ID && dynamicAvailable) {
        if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
    } else scheme(PALETTES.firstOrNull { it.id == Prefs.palette } ?: PALETTES[0], dark)
    val view = LocalView.current
    SideEffect {
        val w = (view.context as? Activity)?.window ?: return@SideEffect
        val c = WindowCompat.getInsetsController(w, view)
        c.isAppearanceLightStatusBars = !dark
        c.isAppearanceLightNavigationBars = !dark
    }
    MaterialTheme(colorScheme = colors, typography = AppTypography) {
        CompositionLocalProvider(LocalContentColor provides colors.onBackground, content = content)
    }
}

fun swatch(id: String): Color =
    if (id == DYNAMIC_ID) Color(0xFF7A7A85) else Color((PALETTES.firstOrNull { it.id == id } ?: PALETTES[0]).dp)
