package nl.imreboersma.volti.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import nl.imreboersma.volti.Diagnostics

/**
 * A change that Volti cannot save (the device is full, the database is not writable) is no crash. The screen shows
 * it as it was, and Volti still tries the next change.
 */
internal val notSaved = CoroutineExceptionHandler { _, e -> Diagnostics.w("Can't save a change", e) }

/**
 * Volti writes what I change (a setting, a name, my parts, a setlist) to the end, also when I leave the screen right
 * after. It uses a scope of its own, not the scope of the screen. It starts on the main thread, so two quick changes
 * go in the order that I made them.
 */
object Writes {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate + notSaved)

    fun launch(block: suspend () -> Unit) {
        scope.launch { block() }
    }

    /** A write whose result the screen still wants, if it is still there. Call [savedOrNull] from the screen. */
    fun <T> async(block: suspend () -> T): Deferred<T> = scope.async { block() }
}

/** What the write gave, or null when Volti could not save it, as [notSaved] says. */
@Suppress("TooGenericExceptionCaught") // A database write: any failure leaves the screen as it was.
suspend fun <T> Deferred<T>.savedOrNull(): T? = try {
    await()
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    Diagnostics.w("Can't save a change", e)
    null
}
