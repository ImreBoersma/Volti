package nl.imreboersma.volti.drive

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Test

/** The parts I marked mine download one at a time, and wait while I read. */
class MineDownloadsTest {
    private val started = mutableListOf<String>()
    private val done = mutableMapOf<String, CompletableDeferred<Boolean>>()

    /** A download that ends when the test says so: true, or false for a full device. */
    private fun CoroutineScope.downloads() = MineDownloads(this) { _, fileId ->
        started += fileId
        done.getOrPut(fileId) { CompletableDeferred() }.await().also { done.remove(fileId) }
    }

    /** All that can happen on the test's one thread has happened: nothing else is waiting to run. */
    private suspend fun settle() = repeat(5) { yield() }

    @Test
    fun oneAtATime() = runBlocking {
        val mine = downloads()
        mine.add(1, "a")
        mine.add(1, "b")
        settle()
        assertEquals("only the first starts", listOf("a"), started)
        done.getValue("a").complete(true)
        settle()
        assertEquals("the second after the first", listOf("a", "b"), started)
        coroutineContext.cancelChildren()
    }

    @Test
    fun readingPausesAndTheHalfDoneOneStartsAgainAfter() = runBlocking {
        val mine = downloads()
        mine.add(1, "a")
        settle()
        mine.reading(true)
        settle()
        mine.add(1, "b")
        settle()
        assertEquals("nothing new while I read", listOf("a"), started)
        mine.reading(false)
        settle()
        assertEquals("the half-done one again", listOf("a", "a"), started)
        done.getValue("a").complete(true)
        settle()
        assertEquals("then the next", listOf("a", "a", "b"), started)
        coroutineContext.cancelChildren()
    }

    @Test
    fun aSecondReaderKeepsThemPausedUntilBothGo() = runBlocking {
        val mine = downloads()
        mine.reading(true) // The next piece of a setlist opens before the last one goes.
        mine.reading(true)
        mine.reading(false)
        settle()
        mine.add(1, "a")
        settle()
        assertEquals("still a reader open", emptyList<String>(), started)
        mine.reading(false)
        settle()
        assertEquals("both readers gone", listOf("a"), started)
        coroutineContext.cancelChildren()
    }

    @Test
    fun aFullDeviceLeavesTheRestForTheNextSync() = runBlocking {
        val mine = downloads()
        mine.add(1, "a")
        mine.add(1, "b")
        settle()
        done.getValue("a").complete(false)
        settle()
        assertEquals("the rest wouldn't fit either", listOf("a"), started)
        mine.add(1, "c")
        settle()
        assertEquals("a new one still goes", listOf("a", "c"), started)
        coroutineContext.cancelChildren()
    }
}
