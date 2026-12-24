package io.github.invisibleting.shorekeeper

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** Con qué se traduce. Es el mismo ajuste en Ajustes, al recopilar y al crear audiolibros; cada tarea guarda el que tenía al empezar. */
@Composable
fun TranslatorPicker(title: Boolean = true) {
    Column(Modifier.fillMaxWidth()) {
        if (title) Text(L("Traducir con", "Translate with"), style = MaterialTheme.typography.labelLarge)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for ((id, name) in listOf("google" to "Google", "edge" to "Microsoft", "ai" to L("IA", "AI"), "phone" to L("Teléfono", "Phone")))
                FilterChip(Prefs.translator == id, { Prefs.setTranslator(id) }, { Text(name) })
        }
        Text(when (Prefs.translator) {
            "ai" -> if (AiTranslator.active().isEmpty()) L("⚠ No hay ninguna IA con clave: se usará Google. Añádela en Ajustes → Traducción.", "⚠ No AI has a key: Google will be used. Add one in Settings → Translation.")
                else L("Tus IA en orden; si todas llegan a su límite, sigue Google.", "Your AIs in order; if all hit their limit, Google continues.")
            "edge" -> L("Microsoft; si falla, prueba con Google.", "Microsoft; if it fails, tries Google.")
            "phone" -> L("Traduce en el teléfono, sin internet. Es la de menor calidad; la primera vez descarga el idioma.", "Translates on the phone, offline. Lowest quality; downloads the language the first time.")
            else -> L("Google; si falla, prueba con Microsoft.", "Google; if it fails, tries Microsoft.")
        }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (Prefs.translator != "phone") SwitchRow(L("Si fallan, usar el traductor del teléfono", "If they fail, use the phone translator"), Prefs.phoneBackup,
            if (Prefs.phoneBackup) L("No se detiene, pero esos capítulos salen con peor traducción.", "It won't stop, but those chapters get a worse translation.")
            else L("Apagado: si no responden, la tarea se detiene y la continúas luego.", "Off: if they don't answer, the task stops and you can continue later.")) { Prefs.setPhoneBackup(it) }
    }
}
