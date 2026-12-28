package io.github.invisibleting.shorekeeper

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown

/** Toques, bordes y lectura enfocada del lector. */
object ReadStyle {
    val ACTIONS = listOf("menu", "next", "prev", "nextCh", "prevCh", "voice", "auto", "tr", "day", "none")
    fun label(a: String) = when (a) {
        "menu" -> L("Menú", "Menu"); "next" -> L("Avanzar", "Forward"); "prev" -> L("Retroceder", "Back"); "nextCh" -> L("Capítulo siguiente", "Next chapter")
        "prevCh" -> L("Capítulo anterior", "Previous chapter"); "voice" -> L("Escuchar", "Listen"); "auto" -> L("Bajar solo", "Auto-scroll"); "tr" -> L("Traducir", "Translate")
        "day" -> L("Día / noche", "Day / night"); else -> L("Nada", "Nothing")
    }
    private const val SIDES = "prev,menu,next,prev,menu,next,prev,menu,next"
    var zones by mutableStateOf(Prefs.getString("zonas", SIDES).split(',').let { if (it.size == 9) it else SIDES.split(',') }); private set
    fun putZone(i: Int, a: String) { zones = zones.toMutableList().also { it[i] = a }; Prefs.setString("zonas", zones.joinToString(",")) }
    fun resetZones() { zones = SIDES.split(','); Prefs.setString("zonas", SIDES) }
    /** Qué hace un toque ahí. Sin ninguna zona de menú, el centro lo abre: si no, no habría forma de salir. */
    fun at(x: Float, y: Float): String { val i = (y * 3).toInt().coerceIn(0, 2) * 3 + (x * 3).toInt().coerceIn(0, 2); return if (i == 4 && "menu" !in zones) "menu" else zones[i] }

    var edges by mutableStateOf(Prefs.getString("bordes", "1") == "1"); private set
    fun putEdges(v: Boolean) { edges = v; Prefs.setString("bordes", if (v) "1" else "0") }
    var hold by mutableStateOf(Prefs.getString("mantener", "palabra")); private set       // palabra | leer
    fun putHold(v: String) { hold = v; Prefs.setString("mantener", v) }
    var focus by mutableStateOf(Prefs.getString("enfoque", "off")); private set           // off | inicio | regla
    fun putFocus(v: String) { focus = v; Prefs.setString("enfoque", v) }
    var ruler by mutableStateOf(Prefs.getString("reglaAlto", "0.38").toFloatOrNull() ?: 0.38f); private set
    fun putRuler(v: Float) { ruler = v; Prefs.setString("reglaAlto", v.toString()) }

    private val WORD = Regex("\\p{L}+")
    /** El comienzo de cada palabra, para resaltarlo: casi la mitad de sus letras. */
    fun starts(p: String): List<IntRange> = WORD.findAll(p).map { m -> val n = m.value.length; m.range.first until m.range.first + (if (n <= 3) 1 else (n * 2 + 2) / 5) }.toList()
}

/** Deslizar por el borde: izquierda = brillo, derecha = luz cálida. [show] recibe el texto que se enseña ("" al soltar). */
fun Modifier.edgeSlide(on: Boolean, show: (String) -> Unit): Modifier = if (!on) this else pointerInput(Unit) {
    awaitEachGesture {
        val d = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        val strip = 26.dp.toPx(); val left = d.position.x < strip
        // Arriba y abajo se dejan libres: ahí están las barras del teléfono.
        if ((!left && d.position.x < size.width - strip) || d.position.y < size.height * 0.08f || d.position.y > size.height * 0.92f) return@awaitEachGesture
        var active = false; var v0 = 0f
        while (true) {
            val c = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == d.id } ?: break
            if (!c.pressed) break
            val dy = d.position.y - c.position.y
            if (!active) {
                if (kotlin.math.abs(c.position.x - d.position.x) > viewConfiguration.touchSlop * 2) break
                if (kotlin.math.abs(dy) < viewConfiguration.touchSlop) continue
                active = true
                v0 = if (left) (if (Prefs.brightness < 0f) 0.5f else Prefs.brightness) else if (Warm.active) Warm.strength else 0f
            }
            c.consume()
            val v = (v0 + dy / (size.height * 0.6f)).coerceIn(0f, 1f)
            if (left) { Prefs.setBrightness(v.coerceAtLeast(0.02f)); show(L("Brillo ", "Brightness ") + "${(v * 100).toInt()} %") }
            else {
                Warm.putStrength(v)
                if (v > 0.02f && !Warm.active) Warm.putMode("on") else if (v <= 0.02f && Warm.mode == "on") Warm.putMode("off")
                show(L("Luz cálida ", "Warm light ") + (if (v <= 0.02f) L("apagada", "off") else "${(v * 100).toInt()} %"))
            }
        }
        if (active) show("")
    }
}

/** La regla: deja clara una franja y apaga el resto. No estorba a los toques. */
@Composable
fun ReadingRuler(bg: Color, accent: Color, linePx: Float) {
    Canvas(Modifier.fillMaxSize()) {
        val h = linePx * 3.2f; val top = (size.height - h) * ReadStyle.ruler; val shade = bg.copy(alpha = 0.74f)
        drawRect(shade, Offset.Zero, Size(size.width, top)); drawRect(shade, Offset(0f, top + h), Size(size.width, size.height - top - h))
        drawRect(accent.copy(alpha = 0.55f), Offset(0f, top + h), Size(size.width, 1.5.dp.toPx())); drawRect(accent.copy(alpha = 0.25f), Offset(0f, top - 1.dp.toPx()), Size(size.width, 1.dp.toPx()))
    }
}

@Composable
fun GestureSettings() {
    Column(Modifier.fillMaxWidth()) {
        Text(L("Lectura enfocada", "Focused reading"), style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for ((id, l) in listOf("off" to L("Normal", "Normal"), "inicio" to L("Inicio de palabra", "Word starts"), "regla" to L("Regla", "Ruler"))) FilterChip(ReadStyle.focus == id, { ReadStyle.putFocus(id) }, { Text(l) })
        }
        if (ReadStyle.focus == "regla") { Text(L("Altura de la regla", "Ruler height"), style = MaterialTheme.typography.labelMedium); Slider(ReadStyle.ruler, { ReadStyle.putRuler(it) }, valueRange = 0.1f..0.9f) }
        Gap(6)
        WarmSettings()
        Gap(6)
        SwitchRow(L("Deslizar por los bordes", "Slide along the edges"), ReadStyle.edges, L("Izquierda: brillo · Derecha: luz cálida", "Left: brightness · Right: warm light")) { ReadStyle.putEdges(it) }
        Text(L("Al mantener pulsado el texto", "On long-press"), style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(ReadStyle.hold == "palabra", { ReadStyle.putHold("palabra") }, { Text(L("Significado y opciones", "Meaning and options")) })
            FilterChip(ReadStyle.hold == "leer", { ReadStyle.putHold("leer") }, { Text(L("Escuchar desde ahí", "Listen from there")) })
        }
        Gap(6)
        SwitchRow(L("Zonas de toque", "Tap zones"), Prefs.tapZones, L("Apagado: tocar en cualquier parte abre el menú", "Off: tapping anywhere opens the menu")) { Prefs.setTapZones(it) }
        if (Prefs.tapZones) {
            Text(L("Toca un cuadro para elegir qué hace esa parte de la pantalla.", "Tap a square to choose what that part of the screen does."), style = MaterialTheme.typography.bodySmall)
            Gap(4)
            var open by remember { mutableStateOf(-1) }
            for (r in 0..2) Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                for (c in 0..2) { val i = r * 3 + c
                    Box(Modifier.weight(1f).height(58.dp).clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                        .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f), RoundedCornerShape(10.dp)).clickable { open = i }, contentAlignment = Alignment.Center) {
                        Text(ReadStyle.label(ReadStyle.zones[i]), textAlign = TextAlign.Center, style = MaterialTheme.typography.labelMedium)
                        DropdownMenu(open == i, { open = -1 }) { for (a in ReadStyle.ACTIONS) DropdownMenuItem({ Text((if (ReadStyle.zones[i] == a) "✓ " else "") + ReadStyle.label(a)) }, { ReadStyle.putZone(i, a); open = -1 }) }
                    }
                }
            }
            TextButton(onClick = { ReadStyle.resetZones() }) { Text(L("Como venían", "Reset")) }
        }
    }
}
