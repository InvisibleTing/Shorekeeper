package io.github.invisibleting.shorekeeper

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.TextStyle
import java.util.Locale

/** Cuánto leíste y escuchaste cada día. */
object DayLog {
    class Day(val read: Long, val listen: Long, val chapters: Int) { val total get() = read + listen }
    private var data: JSONObject? = null
    private var savedAt = 0L

    private fun all(): JSONObject = data ?: (try { JSONObject(Prefs.getString("stDiario", "{}")) } catch (_: Exception) { JSONObject() }).also { data = it }

    @Synchronized fun add(read: Long = 0, listen: Long = 0, chapters: Int = 0) {
        val o = all(); val k = LocalDate.now().toString(); val a = o.optJSONArray(k) ?: JSONArray(listOf(0L, 0L, 0))
        o.put(k, JSONArray(listOf(a.optLong(0) + read, a.optLong(1) + listen, a.optInt(2) + chapters)))
        // La voz suma tras cada frase: no hace falta escribir en el disco cada vez.
        val now = System.currentTimeMillis()
        if (listen == 0L || now - savedAt > 15_000) { savedAt = now; Prefs.setString("stDiario", o.toString()) }
    }
    @Synchronized fun of(d: LocalDate): Day? = all().optJSONArray(d.toString())?.let { Day(it.optLong(0), it.optLong(1), it.optInt(2)) }
    @Synchronized fun month(m: YearMonth): Day = (1..m.lengthOfMonth()).mapNotNull { of(m.atDay(it)) }.let { l -> Day(l.sumOf { it.read }, l.sumOf { it.listen }, l.sumOf { it.chapters }) }
    /** Días seguidos leyendo, hasta hoy (o hasta ayer, si hoy aún no abriste nada). */
    fun streak(): Int { var d = LocalDate.now(); if (of(d) == null) d = d.minusDays(1); var n = 0; while (of(d) != null) { n++; d = d.minusDays(1) }; return n }
}

@Composable
fun ReadCalendar() {
    val loc = if (Lang.code == "es") Locale("es") else Locale.ENGLISH
    val today = remember { LocalDate.now() }
    var month by remember { mutableStateOf(YearMonth.now()) }
    var day by remember { mutableStateOf(today) }
    val c = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth()) {
        Text(L("Calendario de lectura", "Reading calendar"), style = MaterialTheme.typography.titleMedium)
        val s = remember { DayLog.streak() }
        Text(if (s > 1) L("$s días seguidos leyendo", "$s days in a row") else L("Cada día que leas o escuches se va pintando", "Each day you read or listen gets colored"), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { month = month.minusMonths(1) }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, L("Mes anterior", "Previous month")) }
            Text(month.month.getDisplayName(TextStyle.FULL_STANDALONE, loc).replaceFirstChar { it.uppercase() } + " ${month.year}", Modifier.weight(1f), textAlign = TextAlign.Center, style = MaterialTheme.typography.titleSmall)
            IconButton(enabled = month < YearMonth.now(), onClick = { month = month.plusMonths(1) }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, L("Mes siguiente", "Next month")) }
        }
        Row(Modifier.fillMaxWidth()) { for (d in java.time.DayOfWeek.entries) Text(d.getDisplayName(TextStyle.NARROW, loc), Modifier.weight(1f), textAlign = TextAlign.Center, style = MaterialTheme.typography.labelSmall, color = c.onSurfaceVariant) }
        val lead = month.atDay(1).dayOfWeek.value - 1
        for (w in 0 until (lead + month.lengthOfMonth() + 6) / 7) Row(Modifier.fillMaxWidth()) {
            for (i in 0..6) {
                val n = w * 7 + i - lead + 1
                if (n !in 1..month.lengthOfMonth()) { Spacer(Modifier.weight(1f)); continue }
                val d = month.atDay(n); val v = DayLog.of(d)
                // De tenue a intenso: dos horas o más ya es el tono completo.
                val k = if (v == null) 0f else 0.22f + 0.78f * (v.total / 7_200_000f).coerceAtMost(1f)
                Box(Modifier.weight(1f).aspectRatio(1f).padding(2.dp).clip(RoundedCornerShape(9.dp)).background(if (v == null) c.surfaceVariant.copy(alpha = 0.25f) else c.primary.copy(alpha = k))
                    .border(if (d == day) 2.dp else if (d == today) 1.dp else 0.dp, if (d == day) c.onSurface else if (d == today) c.primary else androidx.compose.ui.graphics.Color.Transparent, RoundedCornerShape(9.dp))
                    .clickable { day = d }, contentAlignment = Alignment.Center) { Text("$n", style = MaterialTheme.typography.labelMedium, color = if (k > 0.6f) c.onPrimary else c.onSurface) }
            }
        }
        Gap(8)
        @Composable fun line(name: String, v: DayLog.Day?) = Text(name + ": " + if (v == null || v.total == 0L && v.chapters == 0) L("nada registrado", "nothing logged")
            else L("leíste ${Stats.hours(v.read)}, escuchaste ${Stats.hours(v.listen)}, ${v.chapters} capítulos", "read ${Stats.hours(v.read)}, listened ${Stats.hours(v.listen)}, ${v.chapters} chapters"), Modifier.padding(vertical = 2.dp), style = MaterialTheme.typography.bodyMedium)
        line("${day.dayOfMonth} " + day.month.getDisplayName(TextStyle.SHORT, loc), DayLog.of(day))
        line(L("Todo el mes", "Whole month"), DayLog.month(month))
        // El año, mes a mes.
        val year = remember(month.year) { (1..12).map { DayLog.month(YearMonth.of(month.year, it)).total } }; val top = year.max().coerceAtLeast(1L)
        Row(Modifier.fillMaxWidth().height(74.dp).padding(top = 10.dp), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            for ((i, v) in year.withIndex()) Column(Modifier.weight(1f).clickable(enabled = YearMonth.of(month.year, i + 1) <= YearMonth.now()) { month = YearMonth.of(month.year, i + 1) }, horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.fillMaxWidth().height((3 + 40 * v / top).toInt().dp).clip(RoundedCornerShape(3.dp)).background(if (i + 1 == month.monthValue) c.primary else c.primary.copy(alpha = if (v > 0) 0.45f else 0.15f)))
                Text(java.time.Month.of(i + 1).getDisplayName(TextStyle.NARROW_STANDALONE, loc), style = MaterialTheme.typography.labelSmall)
            }
        }
        Text(L("Se cuenta desde la versión 0.16.0.", "Counted since version 0.16.0."), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
    }
}
