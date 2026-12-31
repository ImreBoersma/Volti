package nl.imreboersma.volti.ui

import android.app.Application
import android.graphics.Bitmap
import androidx.core.graphics.createBitmap
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import nl.imreboersma.volti.data.PageArea
import nl.imreboersma.volti.data.PageNotThereException
import nl.imreboersma.volti.data.PageScan
import nl.imreboersma.volti.data.PixelSize
import nl.imreboersma.volti.data.ReaderSettings
import nl.imreboersma.volti.data.ScoreDocument
import nl.imreboersma.volti.data.TextLine
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.time.Duration.Companion.seconds

private const val URI = "content://provider/tree/a%3AScores/document/a%3AScores%2FBolero.pdf"

/** The reader's model in the system-by-system view, on files that are not what they say. */
@RunWith(AndroidJUnit4::class)
class ReaderViewModelLinesTest {
    private val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as Application
    private val store = ViewModelStore()

    /** Pages without a line of music, so each is one line. It counts [pageCount] pages and has [realPages]. */
    private class Document(override val pageCount: Int, private val realPages: Int = pageCount) : ScoreDocument {
        override fun scanPage(index: Int): PageScan {
            if (index >= realPages) throw PageNotThereException()
            return PageScan(PageArea.WHOLE, 0xffffffff.toInt())
        }

        override fun pageText(index: Int): List<TextLine> = emptyList()

        override fun renderPage(index: Int, max: PixelSize, reuse: Bitmap?, area: PageArea): Bitmap {
            if (index >= realPages) throw PageNotThereException()
            return reuse ?: createBitmap(1, 1)
        }

        override fun close() = Unit
    }

    private fun open(
        document: Document,
        lines: Boolean,
        fromEnd: Boolean,
        halves: Boolean = false,
        saved: Map<String, Any> = emptyMap(),
    ): ReaderViewModel {
        val settings = ReaderSettings(
            cropMargins = false,
            halfPageTurns = halves,
            linesViewScores = if (lines) setOf(URI) else emptySet(),
        )
        val factory = viewModelFactory {
            initializer {
                ReaderViewModel(
                    app,
                    SavedStateHandle(mapOf("uri" to URI, "fromEnd" to fromEnd) + saved),
                    open = { document },
                    loadSettings = { settings },
                    saveLinesView = { _, _ -> },
                )
            }
        }
        return ViewModelProvider.create(store, factory)[ReaderViewModel::class]
            .also { it.render(PixelSize(1600, 2400)) }
    }

    @After
    fun tearDown() = store.clear()

    private fun ReaderViewModel.await(predicate: (ReaderState) -> Boolean) =
        runBlocking { withTimeout(5.seconds) { state.first(predicate) } }

    private fun ReaderViewModel.awaitLinesOf(page: Int) =
        await { it is ReaderState.Lines && it.strips.first().at.page == page }

    @Test
    fun linesOfAFileThatCountsTooManyPagesStopAtTheLastPageThatIsThere() {
        val vm = open(Document(pageCount = 10, realPages = 2), lines = true, fromEnd = true)
        vm.awaitLinesOf(1)
        vm.step(false)
        vm.awaitLinesOf(0)
        vm.step(true)
        vm.awaitLinesOf(1)

        // Past the end: on to the next piece, not back up this one.
        runBlocking {
            val edge = async(start = CoroutineStart.UNDISPATCHED) { vm.edge.first() }
            vm.step(true)
            assertEquals(1, withTimeout(5.seconds) { edge.await() })
        }
    }

    @Test
    fun backAfterATurnPastEveryJumpDoesNotReturnAlongTheJump() {
        val vm = open(Document(pageCount = 5), lines = true, fromEnd = false)
        vm.setJumps(listOf(PageJump("ds", 0, 2)))
        vm.awaitLinesOf(0)
        vm.step(true)
        vm.awaitLinesOf(2)
        vm.turnPlain(1)
        vm.awaitLinesOf(3)

        vm.step(false)

        vm.awaitLinesOf(2)
    }

    @Test
    fun aViewSwitchInAHalfTurnKeepsTheJump() {
        val vm = open(Document(pageCount = 5), lines = false, fromEnd = false, halves = true)
        vm.setJumps(listOf(PageJump("coda", 0, 3)))
        vm.await { it is ReaderState.Page }
        vm.step(true) // Half a turn: the top of the target, and I still read the first page.
        vm.await { it is ReaderState.Page && it.half }

        vm.setLinesView(true)
        vm.awaitLinesOf(0)
        vm.step(true)

        vm.awaitLinesOf(3)
    }

    /** Android stopped Volti at the second line that I made on a page. The borders load after the first screen. */
    @Test
    fun myPlaceOnACorrectedPageComesBack() {
        val saved = mapOf("readerPage" to 1, "readerLine" to 1)
        val vm = open(Document(pageCount = 3), lines = true, fromEnd = false, saved = saved)
        vm.awaitLinesOf(1)

        vm.lineBorders = mapOf(1 to listOf(0f, 0.5f, 1f))

        vm.await { it is ReaderState.Lines && it.strips.first().at == LineAt(1, 1) }
    }

    @Test
    fun theViewStartsWhereIAmAlsoWhenTheScoreOpenedAtItsEnd() {
        val vm = open(Document(pageCount = 3), lines = false, fromEnd = true)
        vm.await { it is ReaderState.Page && it.index == 2 }
        vm.step(false)
        vm.await { it is ReaderState.Page && it.index == 1 }

        vm.setLinesView(true)

        vm.awaitLinesOf(1)
    }
}
