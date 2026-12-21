package io.github.invisibleting.shorekeeper

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale

/** Modo audiolibro: portada, la frase que se lee con la palabra resaltada y controles grandes. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerScreen(key: String) {
    val n = Library.novels[key]
    var sheet by remember { mutableStateOf(false) }
    val here = Speech.active && Speech.novelKey == key
    val accent = MaterialTheme.colorScheme.secondary

    Box(Modifier.fillMaxSize()) {
        ArtBackground()
        Column(Modifier.fillMaxSize()) {
            BackBar(n?.title ?: L("Audiolibro", "Audiobook"), if (here) Speech.chapterName else "") {
                if (n != null) TextButton(onClick = { Nav.go(Screen.Reader(key, if (here) Speech.chapter else n.lastChapter.coerceAtLeast(0))) }) {
                    Text(L("Ver texto", "Show text"))
                }
            }
            if (n == null) { ErrorBox(L("La novela ya no está", "Novel no longer exists")); return@Column }

            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                Gap(6)
                Cover(n.cover, n.title, Modifier.width(150.dp), corner = 18)
                Gap(12)
                Strapline(L("Audiolibro", "Audiobook"))
                NovelName(n.title, big = 36f)
                if (here) Text(Speech.chapterName, style = MaterialTheme.typography.bodyLarge.copy(fontFamily = Garamond, fontStyle = androidx.compose.ui.text.font.FontStyle.Italic),
                    color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, maxLines = 2)
                Gap(14)
                // La frase actual, grande, con la palabra que se dice en color.
                Column(Modifier.fillMaxWidth().heightIn(min = 160.dp).glass(24).padding(20.dp)) {
                    if (!here) {
                        Text(L("Escucha la novela desde donde la dejaste. La voz sigue con la pantalla apagada y pasa sola al siguiente capítulo.",
                            "Listen from where you left off. The voice keeps going with the screen off and moves to the next chapter on its own."),
                            style = MaterialTheme.typography.bodyLarge)
                    } else if (Speech.loading) {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                        Gap(); Text(L("Preparando el capítulo…", "Preparing chapter…"))
                    } else {
                        val u = Speech.current
                        val p = u?.let { Speech.paras.getOrNull(it.para) }
                        if (u != null && p != null && u.end <= p.length) {
                            val ws = Speech.wordStart; val we = Speech.wordEnd
                            Text(buildAnnotatedString {
                                if (ws >= u.start && we <= u.end && we > ws) {
                                    withStyle(SpanStyle(color = accent)) { append(p.substring(u.start, ws)) }
                                    withStyle(SpanStyle(color = accent, fontWeight = FontWeight.Bold, background = accent.copy(alpha = 0.18f))) { append(p.substring(ws, we)) }
                                    append(p.substring(we, u.end))
                                } else append(p.substring(u.start, u.end))
                            }, fontFamily = Serif, fontSize = 24.sp, lineHeight = 34.sp)
                            // La frase siguiente, tenue, para no perder el hilo.
                            Speech.units.getOrNull(Speech.idx + 1)?.let { nx ->
                                Speech.paras.getOrNull(nx.para)?.takeIf { nx.end <= it.length }?.let { t ->
                                    Gap(10)
                                    Text(t.substring(nx.start, nx.end), fontSize = 17.sp, lineHeight = 25.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f), maxLines = 3, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                    if (here && Speech.status.isNotBlank()) { Gap(8); Text(Speech.status, color = accent, style = MaterialTheme.typography.bodySmall) }
                }
                Gap(14)
            }

            // Controles
            Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp).glass(28).navigationBarsPadding().padding(14.dp)) {
                if (here && Speech.units.isNotEmpty()) {
                    var drag by remember { mutableFloatStateOf(-1f) }
                    val total = Speech.units.size
                    Slider(if (drag >= 0f) drag else Speech.idx.toFloat(), { drag = it }, valueRange = 0f..(total - 1).coerceAtLeast(1).toFloat(),
                        onValueChangeFinished = { Speech.seek(drag.toInt()); drag = -1f })
                    // Tiempo restante estimado según los caracteres que faltan.
                    val left = Speech.units.drop(Speech.idx).sumOf { it.end - it.start }
                    val secs = (left / (14.5f * Prefs.ttsRate)).toLong()
                    Row(Modifier.fillMaxWidth()) {
                        Text(L("Frase ", "Sentence ") + "${Speech.idx + 1} / $total", style = MaterialTheme.typography.labelMedium)
                        Spacer(Modifier.weight(1f))
                        Text("≈ " + fmtTime(secs * 1000) + L(" restante", " left"), style = MaterialTheme.typography.labelMedium)
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    // Velocidad: cada toque cambia al siguiente valor.
                    TextButton(onClick = {
                        val steps = listOf(0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f, 2.5f)
                        val next = steps.firstOrNull { it > Prefs.ttsRate + 0.01f } ?: steps.first()
                        Prefs.setTtsRate(next); Speech.settingsChanged()
                    }) { Text(String.format(Locale.US, "%.2g×", Prefs.ttsRate), fontWeight = FontWeight.Bold) }
                    IconButton(onClick = { Speech.chapterSkip(-1) }, enabled = here) { Icon(painterResource(R.drawable.ic_n_prev), L("Capítulo anterior", "Previous chapter")) }
                    IconButton(onClick = { Speech.skip(-1) }, enabled = here) { Icon(painterResource(R.drawable.ic_n_rew), L("Frase anterior", "Previous sentence")) }
                    Box(Modifier.size(66.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary)
                        .border(2.dp, accent.copy(alpha = 0.6f), CircleShape)
                        .clickable {
                            if (here) Speech.toggle()
                            else Speech.play(n, n.lastChapter.coerceAtLeast(0), null, n.lastPos, Prefs.autoTranslate)
                        }, contentAlignment = Alignment.Center) {
                        Icon(painterResource(if (here && Speech.playing) R.drawable.ic_n_pause else R.drawable.ic_n_play), null,
                            tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(36.dp))
                    }
                    IconButton(onClick = { Speech.skip(1) }, enabled = here) { Icon(painterResource(R.drawable.ic_n_ff), L("Frase siguiente", "Next sentence")) }
                    IconButton(onClick = { Speech.chapterSkip(1) }, enabled = here) { Icon(painterResource(R.drawable.ic_n_next), L("Capítulo siguiente", "Next chapter")) }
                    IconButton(onClick = { sheet = true }) {
                        Icon(painterResource(R.drawable.ic_n_timer), L("Voz y temporizador", "Voice and timer"),
                            tint = if (Speech.sleepAt > 0 || Speech.sleepEndChapter) accent else MaterialTheme.colorScheme.onSurface)
                    }
                }
                if (Speech.sleepAt > 0) Text("⏲ " + L("se detiene en ", "stops in ") + fmtTime(Speech.sleepAt - System.currentTimeMillis()),
                    Modifier.align(Alignment.CenterHorizontally), style = MaterialTheme.typography.labelSmall, color = accent)
                if (!here && n.lastChapter >= 0) Text(L("Continúa en: ", "Continues at: ") + (Library.chapters(key).getOrNull(n.lastChapter)?.name ?: ""),
                    Modifier.align(Alignment.CenterHorizontally), style = MaterialTheme.typography.labelSmall, maxLines = 1)
                if (here) TextButton(onClick = { Speech.stop() }, modifier = Modifier.align(Alignment.CenterHorizontally)) { Text(L("Detener", "Stop")) }
            }
            Gap(8)
        }
    }
    if (sheet) ModalBottomSheet(onDismissRequest = { sheet = false }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) { VoiceSettings() }
}

