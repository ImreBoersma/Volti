package nl.imreboersma.volti.annotate

import android.database.sqlite.SQLiteFullException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import nl.imreboersma.volti.Diagnostics

/** Why marks can't be saved: the device is full, or the database can't be written. */
enum class MarkProblem { Full, Unwritable }

/**
 * Where marks are written to the database: one after another, in the order that I made them (a stroke and its undo
 * never land the wrong way round), in a scope that outlives the reader. If I leave the reader just after the pen
 * lifts, the write continues. Only the end of the process can still lose what is queued, a few milliseconds of it.
 */
@Suppress("TooGenericExceptionCaught") // A database write. The reader shows any failure, and the next marks continue.
object MarkWrites {
    /** A write, or (not [saves]) only a mark in the queue that [flush] waits for. */
    private class Item(val saves: Boolean, val block: suspend () -> Unit)

    private val queue = Channel<Item>(Channel.UNLIMITED)

    private val _problem = MutableStateFlow<MarkProblem?>(null)

    /** Why the last mark could not be saved. Null after a mark is saved again. The reader shows it while it is true. */
    val problem: StateFlow<MarkProblem?> = _problem.asStateFlow()

    init {
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            for (item in queue) {
                try {
                    item.block()
                    // A wait is not a save. Only a mark that is saved again ends the problem.
                    if (item.saves) _problem.value = null
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // This mark is not kept. The reader says so, not only here. Volti still tries the next marks.
                    Diagnostics.w("Can't save a mark", e)
                    _problem.value = if (e is SQLiteFullException) MarkProblem.Full else MarkProblem.Unwritable
                }
            }
        }
    }

    /**
     * A reader opened. Volti forgets what it said about an earlier failure. If the device is still full, the next
     * mark says so again at once.
     */
    fun forgetProblem() {
        _problem.value = null
    }

    /** After every write asked for before it. */
    fun write(block: suspend () -> Unit) {
        queue.trySend(Item(saves = true, block))
    }

    /** Waits until the writes asked for so far are done. For tests, and for code that must read them again at once. */
    suspend fun flush() {
        val done = CompletableDeferred<Unit>()
        queue.send(Item(saves = false) { done.complete(Unit) })
        done.await()
    }
}
