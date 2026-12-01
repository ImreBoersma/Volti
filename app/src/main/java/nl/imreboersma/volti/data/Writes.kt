package nl.imreboersma.volti.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.launch

/**
 * What I change (a setting, a name, my parts, a setlist) is written to the end, also when I leave the screen right
 * after: in a scope of its own, not the screen's. Started on the main thread, so two quick changes are written in
 * the order I made them.
 */
object Writes {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    fun launch(block: suspend () -> Unit) {
        scope.launch { block() }
    }

    /** A write whose result the screen still wants, if it is still there: [Deferred.await] it from the screen. */
    fun <T> async(block: suspend () -> T): Deferred<T> = scope.async { block() }
}
