package io.github.invisibleting.shorekeeper

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.text.DateFormat
import java.util.Date

@Composable
fun ActivityScreen() {
    var tab by kept("act-tab") { mutableIntStateOf(if (Work.busy() || Jobs.unfinished().isNotEmpty()) 2 else 0) }
    Column(Modifier.fillMaxSize()) {
        PageTitle(L("Actividad", "Activity"), Modifier.padding(start = 16.dp, top = 4.dp))
        TabRow(tab, Modifier.padding(10.dp).glass(16), containerColor = Color.Transparent) {
            Tab(tab == 0, { tab = 0 }, text = { Text(L("Novedades", "Updates")) })
            Tab(tab == 1, { tab = 1 }, text = { Text(L("Historial", "History")) })
            Tab(tab == 2, { tab = 2 }, text = { Text(L("Tareas", "Tasks") + if (Work.busy() || Jobs.unfinished().isNotEmpty()) " •" else "") })
        }
        when (tab) {
            0 -> UpdatesTab()
            1 -> HistoryTab()
            else -> TasksTab()
        }
    }
}

@Composable
private fun UpdatesTab() {
    val withNew = Library.novels.values.filter { it.inLibrary && it.newCount > 0 }.sortedByDescending { it.checkedAt }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        item {
            Row(Modifier.fillMaxWidth().padding(10.dp).glass().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(L("Capítulos nuevos de tu biblioteca", "New chapters in your library"), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                Button(onClick = { Downloads.checkNew() }, enabled = !Work.tasks.any { !it.done && it.title.startsWith(L("Buscando", "Checking")) }) {
                    Text(L("Buscar ahora", "Check now"))
                }
            }
        }
        if (withNew.isEmpty()) item {
            EmptyState(L("Todo al día", "All caught up"), L("Toca «Buscar ahora» para revisar si hay capítulos nuevos.", "Tap \"Check now\" to look for new chapters."))
        }
        items(withNew, key = { it.key }) { n ->
            val news = Library.chapters(n.key).withIndex().filter { it.value.isNew }
            Column(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp).glass(16).clickable { Nav.openNovel(n.sourceId, n.path, n.title, n.cover) }.padding(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Cover(n.cover, n.title, Modifier.width(48.dp), corner = 6)
                    Column(Modifier.padding(start = 12.dp).weight(1f)) {
                        Text(n.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                        Text(L("${news.size} nuevos", "${news.size} new"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                        news.take(3).forEach { (i, c) ->
                            Text("· " + c.name, Modifier.clickable { Nav.go(Screen.Reader(n.key, i)) }, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HistoryTab() {
    val items = Library.history.mapNotNull { Library.novels[it] }.filter { it.lastChapter >= 0 }
    LazyColumn(Modifier.fillMaxSize(), state = kept("act-historial") { androidx.compose.foundation.lazy.LazyListState() }, contentPadding = PaddingValues(bottom = 24.dp)) {
        items(Jobs.unfinished(), key = { "tarea-" + it.id }) { j -> UnfinishedCard(j, Modifier.padding(horizontal = 10.dp, vertical = 4.dp)) }
        if (items.isEmpty()) item { EmptyState(L("Sin historial", "No history"), L("Lo que leas aparecerá aquí.", "What you read shows up here.")) }
        else item {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = { Library.clearHistory() }) { Text(L("Borrar historial", "Clear history")) }
            }
        }
        items(items, key = { it.key }) { n ->
            val ch = Library.chapters(n.key).getOrNull(n.lastChapter)?.name.orEmpty()
            Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp).glass(16).clickable { Nav.go(Screen.Reader(n.key, n.lastChapter)) }.padding(12.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Cover(n.cover, n.title, Modifier.width(48.dp), corner = 6)
                Column(Modifier.padding(start = 12.dp).weight(1f)) {
                    Text(n.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                    Text(ch, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                    Text(DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(n.lastReadAt)),
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                TextButton(onClick = { Nav.openNovel(n.sourceId, n.path, n.title, n.cover) }) { Text(L("Ficha", "Info")) }
            }
        }
    }
}

@Composable
private fun TasksTab() {
    val ctx = LocalContext.current
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        val pending = Jobs.unfinished()
        if (pending.isNotEmpty()) item { Text(L("Sin terminar", "Unfinished"), style = MaterialTheme.typography.titleMedium) }
        items(pending, key = { it.id }) { j -> UnfinishedCard(j) }
        if (Work.tasks.isEmpty() && pending.isEmpty()) item {
            EmptyState(L("Sin tareas", "No tasks"), L("Descargas, exportaciones y búsquedas de capítulos aparecen aquí.", "Downloads, exports and chapter checks show up here."))
        } else if (Work.tasks.isNotEmpty()) item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = { Work.clearFinished() }) { Text(L("Limpiar terminadas", "Clear finished")) }
            }
        }
        items(Work.tasks.toList()) { t ->
            Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.9f)) {
                Column(Modifier.fillMaxWidth().padding(14.dp)) {
                    Text(t.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (!t.done) {
                        Gap(6)
                        if (t.progress > 0f) LinearProgressIndicator(progress = { t.progress }, modifier = Modifier.fillMaxWidth())
                        else LinearProgressIndicator(Modifier.fillMaxWidth())
                        Gap(4)
                        Text(t.text, style = MaterialTheme.typography.bodySmall)
                        if (t.stopping.isNotEmpty()) Text(if (t.stopping == "pause") L("Pausando…", "Pausing…") else L("Cancelando…", "Cancelling…"), style = MaterialTheme.typography.labelLarge)
                        else Row {
                            if (t.saved != null) TextButton(onClick = { t.stop("pause") }) { Text(L("Pausar", "Pause")) }
                            TextButton(onClick = { t.stop("cancel") }) { Text(L("Cancelar", "Cancel")) }
                        }
                    } else {
                        Gap(4)
                        Text(t.result, style = MaterialTheme.typography.bodySmall,
                            color = if (t.failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                        if (t.failed) TextButton(onClick = { copyText(ctx, "informe", ErrorLog.report(ctx, t.title + "\n" + t.result)) }) {
                            Text(L("Copiar informe de errores", "Copy error report"))
                        }
                    }
                }
            }
        }
    }
}

/** Tarea pausada, cortada o con error: se continúa sin repetir lo que ya estaba hecho. */
@Composable
private fun UnfinishedCard(j: SavedJob, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    Surface(modifier, shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.9f)) {
        Column(Modifier.fillMaxWidth().padding(14.dp)) {
            Text(j.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(when (j.state) {
                "paused" -> L("Pausada", "Paused")
                "failed" -> L("Se detuvo", "Stopped")
                "partial" -> L("Terminó, pero faltó algo", "Finished with something missing")
                else -> L("Se interrumpió al cerrarse la app", "Interrupted when the app closed")
            }, style = MaterialTheme.typography.labelLarge, color = if (j.state == "failed") MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondary)
            if (j.info.isNotBlank()) Text(j.info, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (j.progress in 0.01f..0.99f) { Gap(6); LinearProgressIndicator(progress = { j.progress }, modifier = Modifier.fillMaxWidth()) }
            Gap(4)
            Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Button(onClick = { Haptics.tick(ctx); toast(ctx, Jobs.resume(j.id) ?: L("Continuando: mira Tareas", "Continuing: see Tasks")) }) { Text(L("Continuar", "Continue")) }
                if (j.state == "failed" && j.args.optBoolean("canForce")) TextButton(onClick = { Jobs.resume(j.id, force = true)?.let { toast(ctx, it) } }) {
                    Text(L("Crear así", "Build as is"))
                }
                TextButton(onClick = { Jobs.remove(j.id) }) { Text(L("Quitar", "Remove")) }
                if (j.state == "failed") TextButton(onClick = { copyText(ctx, "informe", ErrorLog.report(ctx, j.title + "\n" + j.info)) }) {
                    Text(L("Copiar informe", "Copy report"))
                }
            }
        }
    }
}
