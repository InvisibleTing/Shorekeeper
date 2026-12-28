package io.github.invisibleting.shorekeeper

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** Qué hay en cada página de Ajustes, para encontrarlo escribiendo. */
object SettingsIndex {
    /** [also] = otras palabras con las que alguien lo buscaría. */
    class Item(val page: String, val es: String, val en: String, val also: String = "") { val title get() = L(es, en) }
    var query by mutableStateOf("")

    fun page(p: String) = when (p) {
        "apariencia" -> L("Apariencia", "Appearance"); "lector" -> L("Lectura", "Reading"); "voz" -> L("Lectura en voz alta", "Read aloud"); "traduccion" -> L("Traducción", "Translation")
        "biblioteca" -> L("Biblioteca y descargas", "Library and downloads"); "espacio" -> L("Liberar espacio", "Free up space"); "fuentes" -> L("Fuentes", "Sources"); "perfil" -> L("Tu perfil de lector", "Your reader profile")
        "creditos" -> L("Créditos y licencias", "Credits and licenses"); else -> L("Acerca de", "About")
    }

    val ITEMS = listOf(
        Item("apariencia", "Tema claro, noche o automático", "Light, dark or automatic theme", "modo oscuro dia dark mode color"), Item("apariencia", "Paleta de colores", "Color palette", "tema color"),
        Item("apariencia", "Elegir el fondo", "Choose the background", "imagen video mariposas estrellas al azar wallpaper"), Item("apariencia", "Intensidad del fondo", "Background strength", "transparencia"),
        Item("apariencia", "Fondo en movimiento y velocidad", "Moving background and speed", "animado video bateria"), Item("apariencia", "Luz cálida", "Warm light", "luz azul noche filtro"),
        Item("apariencia", "Cristal líquido", "Liquid glass", "vidrio transparente"), Item("apariencia", "Vibración suave", "Soft vibration", "haptica"),
        Item("apariencia", "Animación y sonido de entrada", "Intro animation and sound", "capullo mariposa boom"), Item("apariencia", "Widget de la pantalla de inicio", "Home screen widget"), Item("apariencia", "Idioma de la app", "App language", "español ingles english"),
        Item("lector", "Temas de lectura y temas propios", "Reading themes and your own", "color fondo papel sepia amoled crear imagen"), Item("lector", "Tipo de letra, negrita y cursiva", "Font, bold and italic", "fuente garamond lora"),
        Item("lector", "Tamaño de letra", "Font size", "grande pequeña texto"), Item("lector", "Interlineado y espacios", "Line and letter spacing", "parrafo renglon"), Item("lector", "Márgenes", "Margins", "bordes"),
        Item("lector", "Texto justificado y sangría", "Justified text and indent"), Item("lector", "Brillo", "Brightness"), Item("lector", "Orientación al leer", "Orientation while reading", "girar rotar horizontal vertical pantalla"),
        Item("lector", "Botones de la barra de lectura", "Reading bar buttons", "personalizar iconos"), Item("lector", "Lectura enfocada y regla", "Focused reading and ruler"), Item("lector", "Zonas de toque", "Tap zones", "tocar pagina"),
        Item("lector", "Deslizar por los bordes", "Slide along the edges", "gestos"), Item("lector", "Al mantener pulsado el texto", "On long-press", "diccionario significado"), Item("lector", "Pasar página con el volumen", "Volume keys scroll", "botones"),
        Item("lector", "Pantalla siempre encendida", "Keep screen on"), Item("lector", "Línea de estado", "Status line", "hora bateria"),
        Item("voz", "Elegir la voz", "Choose the voice", "edge piper telefono tts escuchar audio"), Item("voz", "Velocidad y tono de la voz", "Voice speed and pitch", "rapido lento volumen"), Item("voz", "Temporizador", "Sleep timer", "apagar dormir"),
        Item("traduccion", "Idioma de traducción", "Translation language", "traducir español"), Item("traduccion", "Motor de traducción", "Translation engine", "google edge ia"), Item("traduccion", "Claves de IA", "AI keys", "gemini api openai"),
        Item("biblioteca", "Copia de seguridad y restaurar", "Backup and restore", "respaldo guardar"), Item("biblioteca", "Copia automática cada semana", "Weekly automatic backup", "respaldo"), Item("biblioteca", "Categorías", "Categories"),
        Item("biblioteca", "Buscar capítulos nuevos al abrir", "Check new chapters on open", "novedades"), Item("biblioteca", "Descargas simultáneas", "Parallel downloads"), Item("biblioteca", "Archivos de Descargas/Shorekeeper", "Files in Downloads/Shorekeeper", "carpeta epub pdf"),
        Item("espacio", "Liberar espacio", "Free up space", "borrar memoria cache temporales almacenamiento"), Item("fuentes", "Plugins, repositorios y reglas", "Plugins, repositories and rules", "sitios"),
        Item("perfil", "Perfil y calendario de lectura", "Profile and reading calendar", "estadisticas nombre dias"), Item("acerca", "Actualizaciones y versión", "Updates and version", "actualizar"), Item("creditos", "Créditos y licencias", "Credits and licenses"),
    )

    /** Todas las palabras escritas deben aparecer, sin importar tildes. */
    fun find(q: String): List<Item> {
        val w = Fold.fold(q).split(' ').filter { it.isNotBlank() }
        return ITEMS.filter { i -> val t = Fold.fold(i.es + " " + i.en + " " + i.also + " " + page(i.page)); w.all { it in t } }
            .sortedByDescending { i -> val t = Fold.fold(i.title); w.count { it in t } }
    }
}

@Composable
fun SettingsSearch() {
    val q = SettingsIndex.query
    OutlinedTextField(q, { SettingsIndex.query = it }, Modifier.fillMaxWidth().padding(horizontal = 10.dp).padding(bottom = 10.dp).glass(28), singleLine = true, shape = androidx.compose.foundation.shape.RoundedCornerShape(28.dp),
        leadingIcon = { Icon(Icons.Default.Search, null) }, placeholder = { Text(L("Buscar en Ajustes", "Search settings")) },
        trailingIcon = { if (q.isNotEmpty()) IconButton(onClick = { SettingsIndex.query = "" }) { Icon(Icons.Default.Clear, L("Borrar", "Clear")) } })
    androidx.activity.compose.BackHandler(q.isNotEmpty()) { SettingsIndex.query = "" }
    if (q.isBlank()) return
    val found = SettingsIndex.find(q)
    Column(Modifier.padding(horizontal = 10.dp).fillMaxWidth().glass().padding(vertical = 6.dp)) {
        if (found.isEmpty()) Text(L("No encontré «$q» en los ajustes", "\"$q\" isn't in settings"), Modifier.padding(16.dp))
        for (i in found) Column(Modifier.fillMaxWidth().clickable { Nav.go(Screen.Settings(i.page)) }.padding(horizontal = 16.dp, vertical = 11.dp)) {
            Text(i.title, style = MaterialTheme.typography.titleSmall)
            Text(SettingsIndex.page(i.page), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    Gap(120)
}
