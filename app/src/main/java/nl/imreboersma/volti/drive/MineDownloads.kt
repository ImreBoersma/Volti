package nl.imreboersma.volti.drive

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * The parts I marked mine, waiting to download: one at a time, so each sees the space the last one used, and not
 * while I read. The part that was halfway when a reader opened starts again when the last reader goes. Only on the
 * main thread, as [scope] must be.
 */
internal class MineDownloads(
    private val scope: CoroutineScope,
    /** Downloads one; false: the rest wait for the next sync. */
    private val fetch: suspend (ensembleId: Long, fileId: String) -> Boolean,
) {
    private val waiting = LinkedHashSet<Pair<Long, String>>()
    private var job: Job? = null

    /** The readers that show: in a setlist, the next piece opens before the last one goes. */
    private var readers = 0

    fun add(ensembleId: Long, fileId: String) {
        waiting += ensembleId to fileId
        go()
    }

    /** A reader opened ([on]) or went. From any thread: a ViewModel can be made off the main thread. */
    fun reading(on: Boolean) {
        scope.launch {
            readers = (readers + if (on) 1 else -1).coerceAtLeast(0)
            if (readers > 0) job?.cancel() else go()
        }
    }

    private fun go() {
        if (readers > 0 || job?.isActive == true) return
        job = scope.launch {
            while (true) {
                val (ensembleId, fileId) = waiting.firstOrNull() ?: break
                if (!fetch(ensembleId, fileId)) waiting.clear() else waiting -= ensembleId to fileId
            }
        }
    }
}
