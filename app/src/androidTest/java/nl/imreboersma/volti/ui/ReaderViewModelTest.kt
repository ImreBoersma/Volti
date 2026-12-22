package nl.imreboersma.volti.ui

import android.app.Application
import android.graphics.Bitmap
import android.os.SystemClock
import androidx.core.graphics.createBitmap
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.IOException
import java.util.Collections
import java.util.IdentityHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

@RunWith(AndroidJUnit4::class)
class ReaderViewModelTest {
    private val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as Application
    private val events: MutableList<String> = Collections.synchronizedList(mutableListOf())
    private val reused = AtomicInteger()
    private val cropped = AtomicInteger()
    private val closed = CountDownLatch(1)

    /** A render is running on the PDF thread. */
    private val renderStarted = CountDownLatch(1)
    private val store = ViewModelStore()
    private val collector = CoroutineScope(Dispatchers.Default)
    private val size = PixelSize(1600, 2400)
    private lateinit var vm: ReaderViewModel

    /**
     * The stand-in UI's own record, independent of the ViewModel's. It holds every state that it saw, the bitmap
     * on screen, the bitmaps in recorded frames that are not presented yet, and when each bitmap left the screen.
     * [screenLock] guards it.
     */
    private val screenLock = Any()
    private val states = mutableListOf<ReaderState>()
    private var onScreen: List<Bitmap> = emptyList()
    private val notYetPresented = mutableListOf<Bitmap>()
    private val leftScreenAt = IdentityHashMap<Bitmap, Long>()

    private inner class FakeDocument(
        override val pageCount: Int = 1,
        private val renderMillis: Long = 0,
        private val broken: Set<Int> = emptySet(),
        private val scanMillis: Long = 0,
        /** Fewer pages than [pageCount] says: a page tree that lies. */
        private val realPages: Int = pageCount,
        /** Pages in the middle that the renderer cannot load. */
        private val holes: Set<Int> = emptySet(),
    ) : ScoreDocument {
        override fun scanPage(index: Int): PageScan {
            if (index >= realPages || index in holes) throw PageNotThereException()
            Thread.sleep(scanMillis)
            return PageScan(PageArea(0.1f, 0.1f, 0.9f, 0.9f), 0xffeee2be.toInt())
        }

        override fun pageText(index: Int): List<TextLine> = emptyList()

        override fun renderPage(index: Int, max: PixelSize, reuse: Bitmap?, area: PageArea): Bitmap {
            if (area != PageArea.WHOLE) cropped.incrementAndGet()
            if (index >= realPages || index in holes) throw PageNotThereException()
            renderStarted.countDown()
            Thread.sleep(renderMillis)
            if (index in broken) {
                events += "broken $index"
                throw IllegalStateException("corrupt page")
            }
            if (reuse != null) {
                reused.incrementAndGet()
                synchronized(screenLock) {
                    val left = leftScreenAt[reuse]
                    val shown = onScreen.any { it === reuse } || notYetPresented.any { it === reuse }
                    val leftJustNow = left != null && SystemClock.uptimeMillis() - left < REUSE_DELAY_MS
                    if (shown || leftJustNow) {
                        val id = { b: Bitmap -> System.identityHashCode(b).toString(16) }
                        events += "drew into a bitmap on screen: ${id(
                            reuse,
                        )} for page $index; on screen ${onScreen.map(id)}, " +
                            "pending ${notYetPresented.map(
                                id,
                            )}, left ${left?.let { SystemClock.uptimeMillis() - it }} ms ago"
                    }
                }
            }
            events += "render $index ${max.width}x${max.height}"
            return reuse ?: createBitmap(1, 1)
        }

        override fun close() {
            events += "close"
            closed.countDown()
        }
    }

    /**
     * The stand-in UI. Once per [frameMillis] (a long one is a busy main thread) it records a frame with the
     * latest state and reports onDrawn. [presentMillis] later (a long one is a busy render thread), that frame
     * reaches the screen, and it reports onPresented, as ReaderScreen does.
     */
    private fun viewModel(
        openTimeoutMs: Long = 10_000,
        frameMillis: Long = 16,
        presentMillis: Long = 5,
        settings: ReaderSettings = ReaderSettings(cropMargins = false),
        standInUi: Boolean = true,
        handle: SavedStateHandle = savedState(),
        open: () -> ScoreDocument,
    ): ReaderViewModel {
        val factory = viewModelFactory {
            initializer {
                ReaderViewModel(
                    app,
                    handle,
                    open = {
                        events += "open $it"
                        open()
                    },
                    openTimeoutMs = openTimeoutMs,
                    loadSettings = { settings },
                )
            }
        }
        vm = ViewModelProvider.create(store, factory)[ReaderViewModel::class]
        if (!standInUi) return vm
        // Recorded frames, in order, for the presenter. Like a real render thread, it shows them in that order.
        val frames = Channel<Pair<List<Bitmap>, Long>>(Channel.UNLIMITED)
        collector.launch {
            var hadPage = false
            while (true) {
                delay(frameMillis.milliseconds)
                val state = vm.state.value
                val bitmaps = (state as? ReaderState.Page)?.bitmaps.orEmpty()
                synchronized(screenLock) { if (states.lastOrNull() != state) states += state }
                // As in ReaderScreen, frames with pages report themselves. A frame without pages reports only when
                // the pages just disappeared (PageView disposed). Loading frames before the first page report nothing.
                if (bitmaps.isEmpty() && !hadPage) continue
                hadPage = bitmaps.isNotEmpty()
                synchronized(screenLock) {
                    notYetPresented += bitmaps
                    vm.onDrawn(bitmaps)
                }
                frames.send(bitmaps to SystemClock.uptimeMillis())
            }
        }
        collector.launch {
            for ((bitmaps, recordedAt) in frames) {
                delay((recordedAt + presentMillis - SystemClock.uptimeMillis()).milliseconds)
                synchronized(screenLock) {
                    val now = SystemClock.uptimeMillis()
                    onScreen.filter { old -> bitmaps.none { it === old } }.forEach { leftScreenAt[it] = now }
                    onScreen = bitmaps
                    bitmaps.forEach { b -> notYetPresented.remove(notYetPresented.firstOrNull { it === b }) }
                    vm.onPresented(bitmaps)
                }
            }
        }
        return vm
    }

    // A content URI with an encoded slash, as the library passes it.
    private fun savedState() =
        SavedStateHandle(mapOf("uri" to "content://provider/tree/a%3AScores/document/a%3AScores%2FBolero.pdf"))

    @After
    fun tearDown() {
        collector.cancel()
        store.clear()
    }

    private fun awaitState(predicate: (ReaderState) -> Boolean) = runBlocking {
        withTimeout(10.seconds) { vm.state.first(predicate) }
    }

    private fun awaitPage(index: Int) = awaitState { it is ReaderState.Page && it.index == index } as ReaderState.Page

    private fun awaitEvents(count: Int) = runBlocking {
        withTimeout(10.seconds) { while (events.size < count) delay(10.milliseconds) }
    }

    private fun renders() = events.filter { it.startsWith("render") }

    @Test
    fun afterAndroidStoppedVoltiTheScoreIsBackWhereILeftIt() {
        val handle = savedState()
        viewModel(handle = handle) { FakeDocument(pageCount = 5) }
        vm.render(size)
        awaitPage(0)
        onMain { vm.next() }
        awaitPage(1)
        onMain { vm.next() }
        awaitPage(2)
        // The ViewModel saves the page on the main thread, after it shows the page: wait until it is saved.
        runBlocking { withTimeout(10.seconds) { while (savedPage(handle) != 2) delay(10.milliseconds) } }
        store.clear() // Android stops Volti. Only its saved state is left.

        viewModel(handle = handle, standInUi = false) { FakeDocument(pageCount = 5) }
        vm.render(size)
        assertEquals(
            "opened on the page I left",
            2,
            awaitState { it is ReaderState.Page }.let { (it as ReaderState.Page).index },
        )
    }

    private fun cameBackTo() = SavedStateHandle(
        mapOf("uri" to "content://provider/tree/a%3AScores/document/a%3AScores%2FBolero.pdf", "fromEnd" to true),
    )

    @Test
    fun aScoreWithFewerPagesThanItSaysOpensFromItsRealEnd() {
        // Back from the next piece into a part that says 100,000 pages and has 3. Its last real page comes in a few
        // renders, not one for each page that it does not have.
        viewModel(handle = cameBackTo()) { FakeDocument(pageCount = 100_000, realPages = 3) }
        vm.render(size)
        val page = awaitPage(2)
        assertEquals("the pages that are there", 3, page.pageCount)
        assertTrue("few renders: ${renders().size}", renders().size < 60)
    }

    @Test
    fun aPageThatCantBeLoadedInTheMiddleIsNoEnd() {
        viewModel { FakeDocument(pageCount = 4, holes = setOf(1)) }
        vm.render(size)
        awaitPage(0)
        onMain { vm.next() }
        assertNull("the page that can't be loaded shows as broken", awaitPage(1).bitmap)
        onMain { vm.next() }
        assertEquals("the pages after it are still there", 4, awaitPage(2).pageCount)
    }

    @Test
    fun aMissingPageFoundAheadCorrectsTheCountShown() {
        viewModel { FakeDocument(pageCount = 5, realPages = 2) } // Crop off: no sample finds it first.
        vm.render(size)
        awaitPage(0)
        onMain { vm.next() }
        assertEquals(
            "page 2 of 2, not of 5",
            2,
            awaitState { it is ReaderState.Page && it.pageCount == 2 }.let {
                (it as ReaderState.Page).pageCount
            },
        )
    }

    /** Back from the next piece into one without jumps. A D.C. that I set there now is ready to take. */
    @Test
    fun aJumpISetOnAScoreCameBackToIsThereToTake() {
        viewModel(handle = cameBackTo()) { FakeDocument(pageCount = 3) }
        vm.render(size)
        awaitPage(2)
        vm.setJumps(emptyList()) // Its jumps, loaded: none.
        vm.setJumps(listOf(PageJump("dc", from = 2, to = 0)))
        onMain { vm.next() }
        awaitPage(0)
    }

    /** The jumps that I took as I came back stay taken after Android stopped Volti. */
    @Test
    fun theJumpsTakenComingBackAreSaved() {
        val handle = cameBackTo()
        viewModel(handle = handle) { FakeDocument(pageCount = 3) }
        vm.render(size)
        awaitPage(2)
        vm.setJumps(listOf(PageJump("dc", from = 2, to = 0)))
        runBlocking {
            withTimeout(5_000) {
                while (handle.get<ArrayList<String>>("readerSpentJumps")?.contains("dc") != true) delay(10)
            }
        }
    }

    @Test
    fun opensOnceAcrossResizesAndSkipsUnchangedOrEmptySizes() {
        viewModel { FakeDocument() }

        vm.render(PixelSize(0, 1000))
        vm.render(size)
        awaitEvents(2)
        vm.render(size)
        Thread.sleep(200) // Room for a duplicate render, if one were started.
        assertEquals("the same size renders once", 2, events.size)
        vm.render(PixelSize(2560, 1500))
        awaitEvents(3)
        Thread.sleep(100) // Room for a render of the old size, if one were still made.

        assertEquals(
            "opened once, rendered at each size",
            listOf(
                "open content://provider/tree/a%3AScores/document/a%3AScores%2FBolero.pdf",
                "render 0 1600x2400",
                "render 0 2560x1500",
            ),
            events.toList(),
        )
    }

    @Test
    fun closesAfterTheRenderInFlight() {
        viewModel { FakeDocument(renderMillis = 300) }

        vm.render(size)
        assertTrue("a render started", renderStarted.await(5, TimeUnit.SECONDS)) // It runs on the PDF thread now.
        store.clear()

        assertTrue("document was not closed", closed.await(5, TimeUnit.SECONDS))
        assertEquals("the render finished, then closed", listOf("render 0 1600x2400", "close"), events.drop(1))
    }

    @Test
    fun openFailureIsFinal() {
        viewModel { throw IllegalArgumentException("File descriptor not seekable") }

        vm.render(size)
        awaitState { it is ReaderState.Failed }
        vm.render(PixelSize(2560, 1500))
        vm.next()
        Thread.sleep(100) // Room for a second open or a turn, if a failed score allowed one.

        assertEquals("a part that fails is opened once", 1, events.count { it.startsWith("open") })
    }

    @Test
    fun ioExceptionGivesFailed() {
        viewModel { throw IOException("No pages") }
        vm.render(size)
        awaitState { it is ReaderState.Failed }
    }

    @Test
    fun nextPageIsRenderedBeforeTheTurn() {
        viewModel { FakeDocument(pageCount = 5) }

        vm.render(size)
        awaitPage(0)
        awaitEvents(3) // open, page 0, page 1
        vm.next()
        awaitPage(1)
        awaitEvents(4)
        Thread.sleep(100) // Room for renders beyond the new neighbour, if any were made.

        // Page 1 was ready before the turn. The turn only renders the new neighbour, page 2.
        assertEquals(
            "only the new neighbour rendered on the turn",
            listOf("render 0", "render 1", "render 2"),
            renders().map { it.substringBeforeLast(' ') },
        )
    }

    @Test
    fun turnsStopAtTheFirstAndLastPage() {
        viewModel { FakeDocument(pageCount = 2) }

        vm.render(size)
        awaitPage(0)
        vm.previous()
        Thread.sleep(100) // Room for a turn before the first page, if one were made.
        assertEquals("still on the first page", 0, (vm.state.value as ReaderState.Page).index)

        vm.next()
        awaitPage(1)
        vm.next()
        Thread.sleep(100) // Room for a turn past the last page, if one were made.
        assertEquals("still on the last page", 1, (vm.state.value as ReaderState.Page).index)
    }

    @Test
    fun reusesDroppedBitmaps() {
        viewModel { FakeDocument(pageCount = 8) }

        vm.render(size)
        awaitPage(0)
        for (page in 1..6) {
            Thread.sleep(REUSE_DELAY_MS + 20) // At the pace of a reader, older bitmaps are free again.
            vm.next()
            awaitPage(page)
        }
        awaitEvents(1 + 8) // open, then every page once
        Thread.sleep(100) // Room for a page rendered twice, if one were.

        assertEquals("every page rendered once", (0..7).map { "render $it 1600x2400" }, events.drop(1))
        assertTrue("no bitmap was reused", reused.get() > 0)
    }

    @Test
    fun burstsOfTapsNeverShowABlankPageOrGoBackwards() {
        viewModel { FakeDocument(pageCount = 12, renderMillis = 100) }

        vm.render(size)
        awaitPage(0)
        repeat(6) { vm.next() }
        awaitPage(6)
        repeat(4) { vm.previous() }
        awaitPage(2)
        Thread.sleep(300) // Room for a frame that skipped a page, if one were shown.

        val seen = synchronized(screenLock) { states.dropWhile { it !is ReaderState.Page } }
        assertTrue(
            "a non-page state after the first page: $seen",
            seen.all { it is ReaderState.Page && it.bitmap != null },
        )
        val indices = seen.map { (it as ReaderState.Page).index }
        val forward = indices.takeWhile { it < 6 } + 6
        assertEquals("pages only went forward in the burst", forward.sorted(), forward)
        assertEquals("never drawn into a page on screen", listOf<String>(), events.filter { it.startsWith("drew") })
    }

    @Test
    fun fastRendersNeverDrawIntoABitmapThatJustLeftTheScreen() {
        viewModel { FakeDocument(pageCount = 30, renderMillis = 0) }

        vm.render(size)
        awaitPage(0)
        repeat(20) { vm.next() }
        awaitPage(20)
        repeat(10) { vm.previous() }
        awaitPage(10)
        Thread.sleep(100) // Room for a late draw into a bitmap on screen, if one came.

        assertEquals("never drawn into a page on screen", listOf<String>(), events.filter { it.startsWith("drew") })
    }

    @Test
    fun aBrokenPageIsShownAsUnreadableAndTheRestStaysReadable() {
        viewModel { FakeDocument(pageCount = 5, broken = setOf(2)) }

        vm.render(size)
        awaitPage(0)
        vm.next()
        awaitPage(1)
        // Page 2 fails in the prefetch.
        runBlocking { withTimeout(10.seconds) { while ("broken 2" !in events) delay(10.milliseconds) } }
        assertTrue("a broken neighbour leaves my page on screen", vm.state.value is ReaderState.Page)

        vm.next()
        assertNull("the broken page shows as unreadable", awaitPage(2).bitmap)
        vm.next()
        assertTrue("the page after it reads", awaitPage(3).bitmap != null)
        vm.previous()
        awaitPage(2)
        Thread.sleep(100) // Room for the broken page to be tried again, if it were.

        assertEquals("a broken page is tried once", 1, events.count { it.startsWith("broken") })
    }

    @Test
    fun aNewSizeStopsTheOldSizeBeforeItsNeighbours() {
        viewModel { FakeDocument(pageCount = 5, renderMillis = 100) }

        vm.render(size)
        assertTrue("page 0 at the first size is rendering", renderStarted.await(5, TimeUnit.SECONDS))
        vm.render(PixelSize(2560, 1500))
        awaitEvents(1 + 3)
        Thread.sleep(300) // Room for renders beyond the window, if any were made.

        assertEquals(
            "the old size stopped before its neighbours",
            listOf("render 0 1600x2400", "render 0 2560x1500", "render 1 2560x1500"),
            renders(),
        )
    }

    @Test
    fun aFileThatHangsGivesUpAndStaysGivenUp() {
        val hang = CountDownLatch(1)
        viewModel(openTimeoutMs = 200) {
            hang.await(5, TimeUnit.SECONDS)
            FakeDocument()
        }

        vm.render(size)
        assertEquals(
            "a hanging part gives up as too slow",
            ReaderState.Failed(ReaderState.Problem.TooSlow),
            awaitState { it is ReaderState.Failed },
        )

        hang.countDown() // The renderer finally returns.
        awaitEvents(2) // open, then page 0 is rendered after all
        Thread.sleep(100) // Room for the late page to replace the problem, if it did.
        assertEquals(
            "still given up after the late page",
            ReaderState.Failed(ReaderState.Problem.TooSlow),
            vm.state.value,
        )
    }

    @Test
    fun slowPagesInTheCropSampleDontMakeTheScoreTooSlow() {
        // Six sampled pages of 500 ms each would take 3 s, more than the 1.2 s that a first page may take.
        // The sample stops early, and the crop comes from the pages that it examined until then.
        viewModel(openTimeoutMs = 1_200, settings = ReaderSettings(cropMargins = true)) {
            FakeDocument(pageCount = 8, scanMillis = 500)
        }
        vm.render(size)
        assertTrue("the first page shows", awaitState { it !is ReaderState.Loading } is ReaderState.Page)
    }

    @Test
    fun aBusyMainThreadNeverGetsItsPageDrawnOver() {
        // The UI draws only every 200 ms, while pages turn every 60 ms. A page stays on screen long
        // after the state changed. This failed on the CI emulator when reuse only examined the state.
        viewModel(frameMillis = 200) { FakeDocument(pageCount = 30) }

        vm.render(size)
        awaitPage(0)
        repeat(15) {
            onMain { vm.next() }
            Thread.sleep(60)
        }
        awaitPage(15)
        Thread.sleep(500) // Room for a late draw into a bitmap on screen, if one came.

        assertEquals("never drawn into a page on screen", listOf<String>(), events.filter { it.startsWith("drew") })
    }

    @Test
    fun aBusyRenderThreadNeverGetsItsPageDrawnOver() {
        // Each frame reaches the screen 120 ms after the UI recorded it. The old page is still on screen after
        // the UI drew the new one. A count from onDrawn instead of onPresented would draw into it.
        viewModel(frameMillis = 30, presentMillis = 120) { FakeDocument(pageCount = 30) }

        vm.render(size)
        awaitPage(0)
        repeat(15) {
            onMain { vm.next() }
            Thread.sleep(60)
        }
        awaitPage(15)
        Thread.sleep(500) // Room for a late draw into a bitmap on screen, if one came.

        assertEquals("never drawn into a page on screen", listOf<String>(), events.filter { it.startsWith("drew") })
    }

    /** Taps arrive on the main thread. In these tests, turns do too. */
    private fun onMain(block: () -> Unit) = InstrumentationRegistry.getInstrumentation().runOnMainSync(block)

    /** The page in [handle], read on the main thread, as Android reads it when it stops Volti. */
    private fun savedPage(handle: SavedStateHandle): Int? {
        var page: Int? = null
        onMain { page = handle["readerPage"] }
        return page
    }

    @Test
    fun halfPageTurnsGoThroughTheTopHalfOfTheNextPage() {
        viewModel(settings = ReaderSettings(cropMargins = false, halfPageTurns = true)) { FakeDocument(pageCount = 3) }
        fun at() = (vm.state.value as ReaderState.Page).let { "${it.index}${if (it.half) "½" else ""}" }
        fun step(turn: () -> Unit, expected: String) {
            onMain(turn)
            awaitState { it is ReaderState.Page && "${it.index}${if (it.half) "½" else ""}" == expected }
        }

        vm.render(size)
        awaitPage(0)
        step(vm::next, "0½")
        val half = vm.state.value as ReaderState.Page
        assertTrue("the top half shows the next page", half.top != null && half.top !== half.bitmap)
        step(vm::next, "1")
        step(vm::next, "1½")
        step(vm::next, "2")
        onMain(vm::next) // The last page: nowhere further.
        Thread.sleep(100) // Room for a turn past the last page, if one were made.
        assertEquals("still on the last page", "2", at())
        step(vm::previous, "1½")
        step(vm::previous, "1")
        step(vm::previous, "0½")
        step(vm::previous, "0")
        onMain(vm::previous)
        Thread.sleep(100) // Room for a turn before the first page, if one were made.
        assertEquals("still on the first page", "0", at())
    }

    @Test
    fun halfPageTurnsNeverShowABlankHalfInABurst() {
        viewModel(settings = ReaderSettings(cropMargins = false, halfPageTurns = true)) {
            FakeDocument(pageCount = 12, renderMillis = 100)
        }

        vm.render(size)
        awaitPage(0)
        repeat(9) { onMain(vm::next) }
        awaitState { it is ReaderState.Page && it.index == 4 && it.half }
        repeat(5) { onMain(vm::previous) }
        awaitState { it is ReaderState.Page && it.index == 2 && !it.half }
        Thread.sleep(300) // Room for a frame that skipped a half, if one were shown.

        val seen = synchronized(screenLock) { states.dropWhile { it !is ReaderState.Page } }
        assertTrue(
            "a blank page or half: $seen",
            seen.all { it is ReaderState.Page && it.bitmap != null && (!it.half || it.top != null) },
        )
        assertEquals("never drawn into a page on screen", listOf<String>(), events.filter { it.startsWith("drew") })
    }

    @Test
    fun theCropSettingReachesTheRenderer() {
        viewModel(settings = ReaderSettings(cropMargins = true)) { FakeDocument(pageCount = 3) }
        vm.render(size)
        awaitPage(0)
        awaitEvents(1 + 2)
        assertTrue("the crop setting reaches the renderer", cropped.get() >= 2)
        assertEquals("the paper colour reaches the reader", 0xffeee2be.toInt(), vm.paper.value)
    }

    @Test
    fun rotatingDuringAHalfTurnKeepsBothHalves() {
        // A new size empties the window. The ViewModel must render both halves again, not only the page underneath.
        viewModel(settings = ReaderSettings(cropMargins = false, halfPageTurns = true)) { FakeDocument(pageCount = 4) }

        vm.render(size)
        awaitPage(0)
        onMain(vm::next)
        awaitState { it is ReaderState.Page && it.half }
        vm.render(PixelSize(2560, 1500))
        awaitEvents(events.size + 1)
        val rotated = awaitState {
            it is ReaderState.Page && events.any { e ->
                e.endsWith(
                    "2560x1500",
                )
            }
        } as ReaderState.Page
        // The rest of the new size rendered: both halves, not only one.
        runBlocking {
            withTimeout(10.seconds) { while (events.count { it.endsWith("2560x1500") } < 2) delay(10.milliseconds) }
        }
        val now = awaitState { it is ReaderState.Page && it.top != null } as ReaderState.Page
        assertTrue("still a half turn: $now", now.half && now.index == 0)
        assertTrue("the top half is there after the rotation: $now", now.top != null)
        assertTrue("the page is there after the rotation", rotated.bitmap != null)
    }

    @Test
    fun aLateFrameWithoutAPageDoesNotReleaseThePagesDrawnAfterIt() {
        // aBusyRenderThreadNeverGetsItsPageDrawnOver found this in about 3 of 10 runs. The UI reported the loading
        // frame (no page) as presented after it drew page 1, and that released page 1. Here in a fixed order.
        viewModel(standInUi = false) { FakeDocument(pageCount = 6) }
        vm.render(size)
        val first = awaitPage(0).bitmap!!
        synchronized(screenLock) { notYetPresented += first } // Page 1 is in a frame on its way to the screen.
        onMain {
            vm.onDrawn(emptyList()) // The loading frame,
            vm.onDrawn(listOf(first)) // then page 1.
            vm.onPresented(emptyList()) // The loading frame reaches the screen late. Page 1 is still on its way.
        }
        repeat(3) {
            Thread.sleep(REUSE_DELAY_MS + 20)
            onMain(vm::next) // Page 1 falls out of the window. Nothing must draw into its bitmap.
            awaitPage(it + 1)
        }
        awaitEvents(1 + 5)
        Thread.sleep(100) // Room for a late draw into a bitmap on screen, if one came.

        assertEquals("never drawn into a page on screen", listOf<String>(), events.filter { it.startsWith("drew") })
    }

    private val onItsSide = PixelSize(2560, 1600)
    private val twoPages = ReaderSettings(cropMargins = false, twoPages = true)

    /** The check of milestone 16: with two pages, bursts of turns never show a pair with a page missing. */
    @Test
    fun twoPagesNeverShowABlankPageInABurst() = burstOfPairs(halfPageTurns = false)

    /** The same with half turns, where the next page shows on the left first. */
    @Test
    fun twoPagesWithHalfTurnsNeverShowABlankPageInABurst() = burstOfPairs(halfPageTurns = true)

    private fun burstOfPairs(halfPageTurns: Boolean) {
        viewModel(settings = twoPages.copy(halfPageTurns = halfPageTurns)) {
            FakeDocument(pageCount = 12, renderMillis = 100)
        }
        vm.render(onItsSide, wide = true)
        awaitPage(0)
        repeat(5) { onMain(vm::next) }
        awaitState { it is ReaderState.Page && it.pairs && it.index >= 4 }
        repeat(2) { onMain(vm::previous) }
        Thread.sleep(600) // Room for a frame with a page missing, if one were shown.

        val seen = synchronized(screenLock) { states.dropWhile { it !is ReaderState.Page } }
        assertTrue(
            "a pair with a page missing: $seen",
            seen.all {
                it is ReaderState.Page && it.bitmap != null && it.right != null && (!it.half || it.top != null)
            },
        )
        assertEquals("never drawn into a page on screen", listOf<String>(), events.filter { it.startsWith("drew") })
    }

    /** Back from the next piece with two pages: its last pair. */
    @Test
    fun twoPagesFromTheEndShowTheLastPair() {
        viewModel(settings = twoPages, handle = cameBackTo()) { FakeDocument(pageCount = 6) }
        vm.render(onItsSide, wide = true)
        assertEquals("pages 5 and 6", 5, awaitPage(4).rightIndex)
    }

    /** Back from the next piece with two pages, at an odd count: the last page alone, on the left. */
    @Test
    fun twoPagesFromTheEndOfAnOddCountShowTheLastPageOnTheLeft() {
        viewModel(settings = twoPages, handle = cameBackTo()) { FakeDocument(pageCount = 5) }
        vm.render(onItsSide, wide = true)
        val last = awaitPage(4)
        assertTrue("page 5 alone, on the left", last.pairs && last.rightIndex == null)
    }

    /** A part that says 10 pages and has 6, opened from its end with two pages: pages 5 and 6, not page 6 alone. */
    @Test
    fun twoPagesAtTheRealEndShowTheLastPair() {
        viewModel(settings = twoPages, handle = cameBackTo()) { FakeDocument(pageCount = 10, realPages = 6) }
        vm.render(onItsSide, wide = true)
        val page = awaitState { it is ReaderState.Page && it.pageCount == 6 } as ReaderState.Page
        assertEquals("pages 5 and 6", 4 to 5, page.index to page.rightIndex)
    }

    /** The page beside the left one is not there: the left page shows alone, and the count says the pages there are. */
    @Test
    fun aRightPageThatIsntThereLeavesTheLeftAlone() {
        viewModel(settings = twoPages) { FakeDocument(pageCount = 5, realPages = 3) }
        vm.render(onItsSide, wide = true)
        awaitPage(0)
        onMain(vm::next)
        val page = awaitState { it is ReaderState.Page && it.index == 2 && it.pageCount == 3 } as ReaderState.Page
        assertNull("nothing beside page 3", page.rightIndex)
    }

    /** In the half view of a jump, the tablet turns on its side: the page I read, whole, and the next turn jumps. */
    @Test
    fun aHalfViewOfAJumpKeepsItsJumpWhenTheTabletTurns() {
        viewModel(settings = twoPages.copy(halfPageTurns = true)) { FakeDocument(pageCount = 8) }
        vm.setJumps(listOf(PageJump("ds", from = 5, to = 2)))
        vm.render(size)
        awaitPage(0)
        repeat(10) { onMain(vm::next) } // Half a page on each time, to page 6 whole.
        awaitState { it is ReaderState.Page && it.index == 5 && !it.half }
        onMain(vm::next)
        awaitState { it is ReaderState.Page && it.index == 5 && it.half && it.topIndex == 2 }
        vm.render(onItsSide, wide = true)
        val turned = awaitState { it is ReaderState.Page && it.pairs } as ReaderState.Page
        assertEquals("pages 6 and 7", 5 to 6, turned.index to turned.rightIndex)
        onMain(vm::next)
        // I still read page 6, on the left: the segno goes beside it, then on the left.
        awaitState { it is ReaderState.Page && it.pairs && it.half && it.index == 5 && it.rightIndex == 2 }
        onMain(vm::next)
        awaitState { it is ReaderState.Page && it.pairs && !it.half && it.index == 2 }
    }

    /** In a half view of two pages (3 | 2), the tablet turns upright: page 2, the one I read. */
    @Test
    fun aHalfViewOfTwoPagesShowsThePageIReadWhenTheTabletTurnsUpright() {
        viewModel(settings = twoPages.copy(halfPageTurns = true)) { FakeDocument(pageCount = 8) }
        vm.render(onItsSide, wide = true)
        awaitPage(0)
        onMain(vm::next)
        awaitState { it is ReaderState.Page && it.half && it.topIndex == 2 && it.rightIndex == 1 }
        vm.render(size)
        awaitState { it is ReaderState.Page && !it.pairs && !it.half && it.index == 1 }
    }

    /** Android stopped Volti in a half view of two pages (3 | 2). It comes back as it was. */
    @Test
    fun aHalfViewOfTwoPagesComesBackAfterAndroidStoppedVolti() {
        val handle = savedState().apply {
            set("readerPage", 0)
            set("readerHalf", true)
            set("readerTop", 2)
            set("readerReading", 1)
            set("readerPairs", true)
        }
        viewModel(settings = twoPages.copy(halfPageTurns = true), handle = handle) { FakeDocument(pageCount = 8) }
        vm.render(onItsSide, wide = true)
        awaitState { it is ReaderState.Page && it.half && it.topIndex == 2 && it.rightIndex == 1 }
    }
}
