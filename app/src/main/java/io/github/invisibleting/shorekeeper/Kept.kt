package io.github.invisibleting.shorekeeper

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * Lo que cada pantalla recuerda mientras sigue en el historial: posición de la lista, búsqueda,
 * resultados, filtros… Al volver atrás la pantalla aparece como estaba; al cerrarla se olvida.
 */
val LocalKept = staticCompositionLocalOf<HashMap<String, Any>> { HashMap() }

object KeptScreens {
    private val all = HashMap<String, HashMap<String, Any>>()

    fun of(key: String): HashMap<String, Any> = all.getOrPut(key) { HashMap() }

    /** Olvida las pantallas que ya no están en el historial. */
    fun prune(alive: Set<String>) { all.keys.retainAll(alive) }
}

/** Como remember, pero sobrevive a abrir otra pantalla y volver. [name] es único dentro de la pantalla. */
@Composable
fun <T : Any> kept(name: String, init: () -> T): T {
    val m = LocalKept.current
    @Suppress("UNCHECKED_CAST")
    return remember(m, name) { m.getOrPut(name, init) as T }
}
