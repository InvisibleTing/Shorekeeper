package io.github.invisibleting.shorekeeper

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.time.LocalTime

/** Pestaña de Inicio: Shorekeeper completa y una sola ventana con la última novela leída o escuchada. */
@Composable
fun StartScreen() {
    val listenKey = Prefs.getString("lastListen", "")
    val listenAt = Prefs.getString("lastListenAt", "0").toLongOrNull() ?: 0L
    val novels = Library.novels.values.filter { it.inLibrary }
    val last = novels.maxByOrNull { maxOf(it.lastReadAt, if (it.key == listenKey) listenAt else 0L) }
        ?.takeIf { maxOf(it.lastReadAt, if (it.key == listenKey) listenAt else 0L) > 0L }
        ?: novels.maxByOrNull { it.addedAt }
    val name = Prefs.getString("readerName", "")
    val hour = LocalTime.now().hour
    val hello = when (hour) {
        in 5..11 -> L("Buenos días", "Good morning")
        in 12..18 -> L("Buenas tardes", "Good afternoon")
        else -> L("Buenas noches", "Good evening")
    } + if (name.isNotBlank()) ", $name" else ""

    Box(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Shorekeeper", Modifier.glass(20).padding(horizontal = 16.dp, vertical = 6.dp),
                style = MaterialTheme.typography.headlineSmall.copy(fontFamily = Serif))
            Spacer(Modifier.weight(1f))
            Row(Modifier.glass(24)) { DayNightButton() }
        }
        Column(Modifier.fillMaxSize().navigationBarsPadding().padding(start = 16.dp, end = 16.dp, bottom = 100.dp)) {
            Spacer(Modifier.weight(1f))
            Text(hello, Modifier.padding(start = 6.dp, bottom = 8.dp).glass(14).padding(horizontal = 12.dp, vertical = 4.dp),
                style = MaterialTheme.typography.titleMedium)
            if (last == null) {
                Column(Modifier.fillMaxWidth().glass(26).padding(20.dp)) {
                    Text(L("Tu próxima historia te espera", "Your next story awaits"), style = MaterialTheme.typography.headlineSmall)
                    Text(L("Busca una novela, explora un sitio o importa un EPUB.", "Find a novel, browse a site or import an EPUB."),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(14.dp))
                    Button(onClick = { Nav.tab = 2 }, Modifier.fillMaxWidth()) { Text(L("Buscar novelas", "Find novels")) }
                }
            } else {
                LastNovelCard(last, listening = Speech.playing && Speech.novelKey == last.key,
                    listenedLast = last.key == listenKey && listenAt > last.lastReadAt)
            }
        }
    }
}

@Composable
private fun LastNovelCard(n: LibNovel, listening: Boolean, listenedLast: Boolean) {
    val chs = Library.chapters(n.key)
    val idx = n.lastChapter.coerceAtLeast(0)
    val chName = chs.getOrNull(n.lastChapter)?.name
    Row(Modifier.fillMaxWidth().glass(26).padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
        Cover(n.cover, n.title, Modifier.width(96.dp), corner = 14)
        Column(Modifier.weight(1f).padding(start = 14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                when {
                    listening -> L("ESCUCHANDO AHORA", "LISTENING NOW")
                    listenedLast -> L("ÚLTIMO AUDIO", "LAST LISTENED")
                    n.lastChapter >= 0 -> L("CONTINUAR LEYENDO", "CONTINUE READING")
                    else -> L("SIN EMPEZAR", "NOT STARTED")
                },
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary,
            )
            Text(n.title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleLarge)
            if (chName != null) Text(chName, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (chs.isNotEmpty()) {
                LinearProgressIndicator({ ((n.lastChapter + 1).coerceAtLeast(0) / chs.size.toFloat()).coerceIn(0f, 1f) },
                    Modifier.fillMaxWidth().padding(vertical = 4.dp))
                Text(L("${n.lastChapter + 1} de ${chs.size} capítulos", "${n.lastChapter + 1} of ${chs.size} chapters").let {
                    if (n.lastChapter < 0) L("${chs.size} capítulos", "${chs.size} chapters") else it },
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { if (chs.isNotEmpty()) Nav.go(Screen.Reader(n.key, idx)) else Nav.openNovel(n.sourceId, n.path, n.title, n.cover) },
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 14.dp)) {
                    Text(if (n.lastChapter >= 0) L("Leer", "Read") else L("Empezar", "Start"))
                }
                OutlinedButton(onClick = { Nav.go(Screen.Player(n.key)) },
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 14.dp)) {
                    Text(L("Escuchar", "Listen"))
                }
            }
        }
    }
}
