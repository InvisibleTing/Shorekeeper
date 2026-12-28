package io.github.invisibleting.shorekeeper

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import java.time.LocalTime

/** Luz cálida: quita azul a la pantalla para leer de noche. Siempre, nunca o a sus horas. */
object Warm {
    var mode by mutableStateOf(Prefs.getString("calMode", "off")); private set       // off | on | auto
    var strength by mutableStateOf(Prefs.getString("calFuerza", "0.5").toFloatOrNull() ?: 0.5f); private set
    var from by mutableIntStateOf(Prefs.getString("calDesde", "1260").toIntOrNull() ?: 1260); private set     // minutos desde medianoche
    var to by mutableIntStateOf(Prefs.getString("calHasta", "420").toIntOrNull() ?: 420); private set
    var minute by mutableIntStateOf(now()); internal set

    internal fun now() = LocalTime.now().let { it.hour * 60 + it.minute }
    fun putMode(m: String) { mode = m; Prefs.setString("calMode", m) }
    fun putStrength(s: Float) { strength = s.coerceIn(0f, 1f); Prefs.setString("calFuerza", strength.toString()) }
    fun putFrom(m: Int) { from = m; Prefs.setString("calDesde", m.toString()) }
    fun putTo(m: Int) { to = m; Prefs.setString("calHasta", m.toString()) }
    val active: Boolean get() = when (mode) { "on" -> true; "auto" -> if (from <= to) minute in from until to else minute >= from || minute < to; else -> false }
    fun clock(m: Int) = "%02d:%02d".format(m / 60 % 24, m % 60)
}

/** Tiñe lo que dibuja. Multiplicar solo resta azul y algo de verde: el negro sigue negro y no se lava el contraste. */
@Composable
fun Modifier.warmTint(): Modifier {
    val k by animateFloatAsState(if (Warm.active) 0.15f + Warm.strength * 0.85f else 0f, tween(900), label = "calida")
    return drawWithContent {
        drawContent()
        // Más grande que él mismo: las hojas que suben desde abajo crecen después de medirse.
        if (k > 0.004f) drawRect(Color(1f, 1f - 0.34f * k, 1f - 0.72f * k), androidx.compose.ui.geometry.Offset(-4000f, -4000f), androidx.compose.ui.geometry.Size(size.width + 8000f, size.height + 8000f), blendMode = BlendMode.Modulate)
    }
}

@Composable
fun WarmLight(content: @Composable () -> Unit) {
    LaunchedEffect(Unit) { while (true) { Warm.minute = Warm.now(); delay(20_000) } }
    Box(Modifier.fillMaxSize().warmTint()) { content() }
}

@Composable
fun WarmSettings() {
    Column {
        Text(L("Luz cálida", "Warm light"), style = MaterialTheme.typography.labelLarge)
        Text(L("Menos luz azul para leer de noche, en toda la app.", "Less blue light for night reading, across the app."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for ((id, label) in listOf("off" to L("Nunca", "Off"), "on" to L("Siempre", "Always"), "auto" to L("A sus horas", "Scheduled"))) FilterChip(Warm.mode == id, { Warm.putMode(id) }, { Text(label) })
        }
        if (Warm.mode != "off") {
            Text(L("Intensidad", "Strength"), style = MaterialTheme.typography.labelMedium)
            Slider(Warm.strength, { Warm.putStrength(it) })
        }
        if (Warm.mode == "auto") {
            Text(L("Se enciende a las ", "Turns on at ") + Warm.clock(Warm.from), style = MaterialTheme.typography.labelMedium)
            Slider(Warm.from / 30f, { Warm.putFrom(Math.round(it) * 30 % 1440) }, valueRange = 0f..47f, steps = 46)
            Text(L("Se apaga a las ", "Turns off at ") + Warm.clock(Warm.to), style = MaterialTheme.typography.labelMedium)
            Slider(Warm.to / 30f, { Warm.putTo(Math.round(it) * 30 % 1440) }, valueRange = 0f..47f, steps = 46)
        }
    }
}
