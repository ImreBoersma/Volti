package nl.imreboersma.volti.data

import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.launch

/**
 * A change that can't be saved (the device is full, the database can't be written) is no crash: the screen shows it
 * as it was, and the next change is tried still.
 */
internal val notSaved = CoroutineExceptionHandler { _, e -> Log.w("Volti", "Can't save a change", e) }

/**
 * What I change (a setting, a name, my parts, a setlist) is written to the end, also when I leave the screen right
 * after: in a scope of its own, not the screen's. Started on the main thread, so two quick changes are written in
 * the order I made them.
 */
object Writes {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate + notSaved)

    fun launch(block: suspend () -> Unit) {
        scope.launch { block() }
    }

    /** A write whose result the screen still wants, if it is still there: [savedOrNull] it from the screen. */
    fun <T> async(block: suspend () -> T): Deferred<T> = scope.async { block() }
}

/** What the write gave, or null when it couldn't be saved, as [notSaved] says. */
@Suppress("TooGenericExceptionCaught") // A database write: any failure leaves the screen as it was.
suspend fun <T> Deferred<T>.savedOrNull(): T? = try {
    await()
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    Log.w("Volti", "Can't save a change", e)
    null
}
