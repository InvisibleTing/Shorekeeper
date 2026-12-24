package io.github.invisibleting.shorekeeper

import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException

/** Se acabó el tiempo de espera. Es un error normal: se puede reintentar o seguir con lo demás. */
class TimeUp(what: String) : IOException(what)

/**
 * Como withTimeout, pero al agotarse lanza [TimeUp]. withTimeout lanza una «cancelación», y eso
 * detenía en silencio la tarea entera (descargas, búsqueda global, lectura en voz alta).
 */
suspend fun <T> timed(ms: Long, what: String, block: suspend () -> T): T {
    val r = withTimeoutOrNull(ms) { arrayOf<Any?>(block()) } ?: throw TimeUp(what)
    @Suppress("UNCHECKED_CAST") return r[0] as T
}

/** 1.25 → «1.25×», 1.0 → «1×». */
fun fmtSpeed(v: Float): String = String.format(java.util.Locale.US, "%.2f", v).trimEnd('0').trimEnd('.') + "×"
