package nl.imreboersma.volti.ui

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import androidx.core.net.toUri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import nl.imreboersma.volti.BuildConfig
import nl.imreboersma.volti.Reader
import nl.imreboersma.volti.ReaderTypes
import nl.imreboersma.volti.data.PageArea
import nl.imreboersma.volti.data.PageNotThereException
import nl.imreboersma.volti.data.PasswordProtectedException
import nl.imreboersma.volti.data.PixelSize
import nl.imreboersma.volti.data.ReaderSettings
import nl.imreboersma.volti.data.ReaderSettingsStore
import nl.imreboersma.volti.data.ScoreDocument
import nl.imreboersma.volti.data.blue
import nl.imreboersma.volti.data.green
import nl.imreboersma.volti.data.red
import nl.imreboersma.volti.data.samplePages
import nl.imreboersma.volti.drive.Syncer
import nl.imreboersma.volti.render.openIsolated
import kotlin.time.Duration.Companion.milliseconds

sealed interface ReaderState {
    data object Loading : ReaderState

    /** The file could not be opened. Final. */
    data class Failed(val problem: Problem = Problem.Unreadable) : ReaderState

    enum class Problem { Unreadable, PasswordProtected, TooSlow }

    /**
     * Page [index] is on screen; [bitmap] is null when that one page could not be rendered. In a [half] turn the
     * top half of the screen already shows page [topIndex] (the next one, or where a jump goes), [top] (null if that
     * page could not be rendered), and the bottom half still shows the end of this one.
     */
    data class Page(
        val bitmap: Bitmap?,
        val index: Int,
        val pageCount: Int,
        val half: Boolean = false,
        val top: Bitmap? = null,
        /** The part of each page the bitmaps show: the score's margin crop. */
        val area: PageArea = PageArea.WHOLE,
        val topIndex: Int = index + 1,
    ) : ReaderState {
        /** Everything this state puts on screen. */
        val bitmaps get() = listOfNotNull(bitmap, top)
    }
}

/**
 * A bitmap is not drawn into until this long after it was replaced, about three frames at 60 Hz:
 * replaced in the state, and replaced on screen as reported by [ReaderViewModel.onPresented].
 */
internal const val REUSE_DELAY_MS = 50L

/** The crop's sample may take this share of the time a first page may take: a third. */
private const val SAMPLE_SHARE_OF_OPEN = 3

private const val SAVED_PAGE = "readerPage"
private const val SAVED_HALF = "readerHalf"
private const val SAVED_TOP = "readerTop"
private const val SAVED_SPENT = "readerSpentJumps"

class ReaderViewModel @JvmOverloads constructor(
    app: Application,
    private val handle: SavedStateHandle,
    private val open: (Uri) -> ScoreDocument = { openIsolated(app, it) },
    private val openTimeoutMs: Long = 10_000,
    private val loadSettings: suspend () -> ReaderSettings = { ReaderSettingsStore(app).settings.first() },
) : AndroidViewModel(app) {
    private val route = handle.toRoute<Reader>(ReaderTypes)

    init {
        Syncer.get(app).mine.reading(true) // My parts' downloads wait while I read: until onCleared.
    }
    private val uri = route.uri.toUri()

    private val _edge = MutableSharedFlow<Int>(extraBufferCapacity = 1)

    /**
     * A turn past the last page (+1) or back before the first (-1): the score ends there. For whoever has a score
     * that comes next or before; the reader itself stays put.
     */
    val edge: SharedFlow<Int> = _edge.asSharedFlow()

    /** The renderer is not thread-safe: everything below this line is only touched on this one thread. */
    private val pdfThread = Dispatchers.IO.limitedParallelism(1)
    private var document: ScoreDocument? = null
    private var size: PixelSize? = null
    private var settings: ReaderSettings? = null

    /**
     * One crop for the whole score, so the music keeps its size and place from page to page and the pages keep one
     * size, so their bitmaps can be reused. The union of a sample of pages, each detected in its own renderer call:
     * a page that crashes the renderer is skipped (and marked broken), not the score. Null until detected.
     */
    private var scoreArea: PageArea? = null

    /**
     * Back where I was (and which jumps I took) when Android stopped Volti to free memory; a score I left myself, or
     * a Volti I swiped away, opens at its start again with every jump to take (the saved state is gone then).
     */
    private val turns = PageTurns(
        handle.get<Int>(SAVED_PAGE) ?: 0,
        handle.get<Boolean>(SAVED_HALF) ?: false,
        handle.get<Int>(SAVED_TOP),
        handle.get<ArrayList<String>>(SAVED_SPENT)?.toSet().orEmpty(),
    )
    private val current get() = turns.current
    private val half get() = turns.half

    /**
     * Rendered pages around [current], at [size]: previous, current and where a turn goes next (the next page or a
     * jump's target; with half-page turns also the one after), and back where a jump was just taken.
     */
    private val window = mutableMapOf<Int, Bitmap>()
    private fun windowPages(pageCount: Int) =
        setOf(current - 1, current) + turns.ahead(pageCount, settings?.halfPageTurns == true)

    /**
     * Come back to from the score after this one (in a setlist): its jumps count as taken, so a turn on from its end
     * goes on to that score again, not round this one. Only for the jumps there when it opened: the first list given.
     */
    private var spendJumps = route.fromEnd && SAVED_PAGE !in handle

    /** Setting where a jump goes: every turn (the pedal's too) passes jumps and stays in this score. */
    @Volatile
    var findingTarget = false

    /** The jumps I set on this score, in reading order, as loaded: a turn from their page goes where they go. */
    fun setJumps(jumps: List<PageJump>) {
        viewModelScope.launch(pdfThread) {
            turns.jumps = jumps
            if (spendJumps) {
                spendJumps = false
                turns.spendAll()
                val spent = ArrayList(turns.spentJumps)
                viewModelScope.launch(Dispatchers.Main) { handle[SAVED_SPENT] = spent }
            }
            // Their targets are ready before the turn that needs them.
            val doc = document ?: return@launch
            if (size != null && _state.value is ReaderState.Page) fillWindow(doc)
        }
    }

    /** Pages that threw while rendering. Not retried: a broken page stays broken. */
    private val brokenPages = mutableSetOf<Int>()

    /** The score's pages: fewer than the file says when a page it counts turns out not to be there. */
    private var pageCount = 0

    /** The bitmaps last published, and bitmaps they replaced, with the time they were replaced. */
    private var onScreen: List<Bitmap> = emptyList()
    private val leftScreen = ArrayDeque<Pair<Bitmap, Long>>()

    /**
     * What the UI really put on screen, from [onDrawn] and [onPresented]. The state alone is not enough:
     * a busy main thread or render thread can keep an older page on screen well after a newer one was
     * published. Written on the main thread, read on the PDF thread: guarded by [drawnLock].
     */
    private val drawnLock = Any()

    /**
     * Recorded frames that may still be on screen, oldest first, each with the bitmaps it draws (two in a half
     * turn): the one presented last and any drawn since. Frames reach the screen in recording order.
     */
    private val drawn = ArrayDeque<List<Bitmap>>()
    private val stoppedDrawing = ArrayDeque<Pair<Bitmap, Long>>()

    /** Main thread only. */
    private var lastSize: PixelSize? = null
    private var resizeJob: Job? = null

    private val _state = MutableStateFlow<ReaderState>(ReaderState.Loading)
    val state: StateFlow<ReaderState> = _state

    /** The colour of the score's paper (ARGB), for around the page. Null until the score has been looked at. */
    private val _paper = MutableStateFlow<Int?>(null)
    val paper: StateFlow<Int?> = _paper

    /**
     * Renders the current page and its neighbours at [size]. Called again on rotation; the file stays open.
     * Skips empty and unchanged sizes, and gives up for good once the file failed.
     */
    @Suppress("TooGenericExceptionCaught") // Untrusted PDFs: whatever the renderer throws, the file can't be shown.
    fun render(size: PixelSize) {
        val empty = size.width <= 0 || size.height <= 0
        if (empty || size == lastSize || _state.value is ReaderState.Failed) return
        if (lastSize == null) watchFirstPage()
        lastSize = size
        resizeJob?.cancel()
        sharpJob?.cancel()
        resizeJob = onPdfThread {
            val doc = document ?: try {
                open(uri).also {
                    Log.i("Volti", "Opened $uri, ${it.pageCount} pages")
                    document = it
                    pageCount = it.pageCount
                    startAt(pageCount)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Untrusted input: whatever the parser throws means this file can't be shown.
                Log.w("Volti", "Can't open $uri", e)
                val problem = if (e is PasswordProtectedException) {
                    ReaderState.Problem.PasswordProtected
                } else {
                    ReaderState.Problem.Unreadable
                }
                _state.value = ReaderState.Failed(problem)
                return@onPdfThread
            }
            if (settings == null) settings = loadSettings()
            if (scoreArea == null) scanScore(doc)
            this.size = size
            window.clear()
            showCurrent(doc, since = SystemClock.uptimeMillis())
        }
    }

    /**
     * Looks at a sample of pages once, for the crop ([scoreArea], only with crop margins on) and the paper colour
     * ([paper], always): the median of the sampled pages, so one odd page doesn't decide it.
     */
    @Suppress("TooGenericExceptionCaught") // Untrusted PDFs: whatever the renderer throws, that page is left out.
    private fun scanScore(doc: ScoreDocument) {
        val started = SystemClock.uptimeMillis()
        // The crop needs the whole sample; the paper colour alone is fine from the first page (about 55 ms, not 330).
        val sample = if (settings?.cropMargins == true) samplePages(pageCount) else listOf(0)
        val scans = sample.mapNotNull { index ->
            // Pages that are slow to look at: the crop comes from those looked at so far, in time for the first page.
            if (SystemClock.uptimeMillis() - started > openTimeoutMs / SAMPLE_SHARE_OF_OPEN) return@mapNotNull null
            try {
                doc.scanPage(index)
            } catch (e: PageNotThereException) {
                notThere(doc, index, e)
                null
            } catch (e: Exception) {
                // Not marked broken: a heavy page may only be too slow to look at in the short time a look gets.
                Log.w("Volti", "Can't look at page ${index + 1} of $uri", e)
                null
            }
        }
        scoreArea = if (settings?.cropMargins == true) {
            scans.map { it.area }.reduceOrNull(
                PageArea::union,
            ) ?: PageArea.WHOLE
        } else {
            PageArea.WHOLE
        }
        _paper.value = scans.map { it.paper }.sortedBy { red(it) + green(it) + blue(it) }
            .getOrNull(scans.size / 2)
        val paper = _paper.value?.let { "#%06X".format(it and 0xffffff) }
        Log.d(
            "Volti",
            "Scanned ${scans.size} pages in ${SystemClock.uptimeMillis() - started} ms: $scoreArea, paper $paper",
        )
    }

    /**
     * Native rendering can't be interrupted, and the Play renderer runs every document under one
     * process-wide lock. A file that hangs it would leave a blank reader with the screen kept on.
     * After [openTimeoutMs] without a first page, give up on this file and say so.
     */
    private fun watchFirstPage() {
        viewModelScope.launch {
            delay(openTimeoutMs.milliseconds)
            if (_state.compareAndSet(ReaderState.Loading, ReaderState.Failed(ReaderState.Problem.TooSlow))) {
                Log.w("Volti", "Can't open $uri within $openTimeoutMs ms")
            }
        }
    }

    /**
     * Called by the UI when it records a frame drawing [bitmaps]: from now on they may be on screen. Also for a
     * frame without a page (empty), so a late [onPresented] for it can't release the pages drawn after it.
     */
    fun onDrawn(bitmaps: List<Bitmap>) = synchronized(drawnLock) {
        if (!sameBitmaps(drawn.lastOrNull(), bitmaps)) drawn.addLast(bitmaps)
    }

    /**
     * Called by the UI once the frame drawing [bitmaps] (empty: no page) has been committed to the screen.
     * Bitmaps only in older frames have then left it; bitmaps from newer frames are still on their way.
     * An unknown frame releases nothing: holding on too long is safe, letting go too early is not.
     */
    fun onPresented(bitmaps: List<Bitmap>) = synchronized(drawnLock) {
        val now = SystemClock.uptimeMillis()
        val older = drawn.indexOfFirst { sameBitmaps(it, bitmaps) }.coerceAtLeast(0)
        repeat(older) {
            drawn.removeFirst().filter { gone -> bitmaps.none { it === gone } }.forEach {
                stoppedDrawing.addLast(
                    it to now,
                )
            }
        }
    }

    private fun sameBitmaps(a: List<Bitmap>?, b: List<Bitmap>) =
        a != null && a.size == b.size && a.indices.all { a[it] === b[it] }

    /** A part of page [index] rendered sharp for where it shows enlarged ([part]). */
    class Sharp(val index: Int, val part: SharpPart, val bitmap: Bitmap)

    private val _sharp = MutableStateFlow<Sharp?>(null)

    /** What of the enlarged page is on screen, rendered at the screen's resolution: the music sharp, not stretched. */
    val sharp: StateFlow<Sharp?> = _sharp

    private var sharpJob: Job? = null

    /**
     * The bitmaps sharp parts are rendered into, the newest last: one is drawn again only once it is off screen (as
     * for pages, [safeToDrawInto]), and no more than two are kept. Each is the size of the screen.
     */
    private val sharpBitmaps = ArrayDeque<Bitmap>()

    /**
     * Renders [part] of page [index] at the size it shows, after the last one asked for (the fingers moved on);
     * null: none, the page shows whole, and the bitmaps for it go.
     */
    @Suppress("TooGenericExceptionCaught") // Untrusted PDFs: whatever the renderer throws, the page stays softer.
    fun sharpen(index: Int, part: SharpPart?) {
        sharpJob?.cancel()
        if (part == null) {
            _sharp.value = null
            onPdfThread { sharpBitmaps.clear() }
            return
        }
        sharpJob = onPdfThread {
            val doc = document ?: return@onPdfThread
            val shown = _sharp.value?.bitmap
            val reuse = safeToDrawInto(
                sharpBitmaps.filter { it !== shown && it.width == part.width && it.height == part.height },
            )
            val bitmap = try {
                doc.renderPage(index, PixelSize(part.width, part.height), reuse, area = part.area)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // The enlarged page still shows, only softer: nothing to tell.
                Log.w("Volti", "Can't render page ${index + 1} of $uri sharp", e)
                return@onPdfThread
            }
            if (bitmap !== reuse) {
                sharpBitmaps.addLast(bitmap)
                while (sharpBitmaps.size > 2) sharpBitmaps.removeFirst()
            }
            // Asked away meanwhile (Done, a turn): the render can't be stopped, its result isn't shown.
            currentCoroutineContext().ensureActive()
            _sharp.value = Sharp(index, part, bitmap)
        }
    }

    fun next() = turn(+1)

    fun previous() = turn(-1)

    private fun turn(delta: Int) {
        if (findingTarget) return turnPlain(delta)
        if (_state.value !is ReaderState.Page) return
        sharpJob?.cancel() // A turn doesn't wait behind a sharp part of the page it leaves.
        val tapped = SystemClock.uptimeMillis()
        onPdfThread {
            val doc = document ?: return@onPdfThread
            if (size == null) return@onPdfThread
            // Half a page on: first the next page's top half over this one, then the next page whole. Back the same way.
            val halfTurns = settings?.halfPageTurns == true
            val moved = if (delta > 0) turns.forward(pageCount, halfTurns) else turns.back(pageCount, halfTurns)
            if (moved) showCurrent(doc, since = tapped) else _edge.tryEmit(delta)
        }
    }

    /** A whole page on or back past every jump, and never on to another score: to find where a jump I set goes. */
    fun turnPlain(delta: Int) {
        if (_state.value !is ReaderState.Page) return
        sharpJob?.cancel()
        val tapped = SystemClock.uptimeMillis()
        onPdfThread {
            val doc = document ?: return@onPdfThread
            if (size != null && turns.plain(delta, pageCount)) showCurrent(doc, since = tapped)
        }
    }

    /** The page a newly opened score starts on. */
    private fun startAt(pageCount: Int) {
        val last = (pageCount - 1).coerceAtLeast(0)
        when {
            // Come back to from the score after it: its end, where I left off.
            route.fromEnd && SAVED_PAGE !in handle -> turns.startAt(last)

            // A saved page past the end: the file changed meanwhile.
            current > last -> turns.startAt(last)

            // Half a turn into a page that isn't there any more: the page whole.
            half && turns.top > last -> turns.startAt(current)
        }
    }

    /**
     * Shows [current], from the window if it is there, then fills the surrounding window.
     * Stops before each neighbour if a newer size has arrived.
     */
    private suspend fun showCurrent(doc: ScoreDocument, since: Long) {
        val topIndex = turns.top
        val shown = if (half) listOf(current, topIndex) else listOf(current)
        val ready = shown.all { it in window || it in brokenPages }
        val bitmap = window[current] ?: renderInto(doc, current)
        val top = if (half) window[topIndex] ?: renderInto(doc, topIndex) else null
        // A page that turned out not to be there: the last one that is, whole.
        if (pastTheEnd()) {
            findEnd(doc)
            if (pageCount == 0) return run { _state.value = ReaderState.Failed() } // Not even a first page.
            turns.startAt(minOf(current, pageCount - 1))
            return showCurrent(doc, since)
        }
        publish(ReaderState.Page(bitmap, current, pageCount, half, top, scoreArea ?: PageArea.WHOLE, topIndex))
        val page = current
        val isHalf = half
        val spent = ArrayList(turns.spentJumps)
        // The handle isn't thread-safe; Android reads it on the main thread when it stops Volti.
        viewModelScope.launch(Dispatchers.Main) {
            handle[SAVED_PAGE] = page
            handle[SAVED_HALF] = isHalf
            handle[SAVED_TOP] = topIndex
            handle[SAVED_SPENT] = spent
        }
        // Per page: debug builds only, where the time to the turn is measured.
        if (BuildConfig.DEBUG) {
            Log.d(
                "Volti",
                "Page ${current + 1}${if (half) "½" else ""}: ${if (ready) "ready" else "rendered"} " +
                    "${SystemClock.uptimeMillis() - since} ms after the tap",
            )
        }
        fillWindow(doc)
    }

    /** Whether the last page the file counts can be loaded; null until a page couldn't be. */
    private var lastLoads: Boolean? = null

    /**
     * Page [index] can't be loaded. When the last page the file counts can't be either, the file counts pages it
     * hasn't got, and the score ends before this one. Else this one is a hole: broken, with the pages after it.
     */
    private fun notThere(doc: ScoreDocument, index: Int, e: Exception) {
        val last = doc.pageCount - 1
        val hole = index < last && (lastLoads ?: loads(doc, last).also { lastLoads = it })
        if (hole) {
            Log.w("Volti", "Can't load page ${index + 1} of $uri", e)
            brokenPages += index
        } else {
            Log.w("Volti", "Page ${index + 1} of $uri isn't there: the score ends before it", e)
            pageCount = minOf(pageCount, index)
        }
    }

    /** A small look at page [index]: there, also when it is broken, unless it can't be loaded. */
    @Suppress("TooGenericExceptionCaught", "SwallowedException") // A broken page is still there.
    private fun loads(doc: ScoreDocument, index: Int) = try {
        doc.scanPage(index)
        true
    } catch (e: PageNotThereException) {
        false
    } catch (e: Exception) {
        true
    }

    /** On a page, or with a top half, that turned out not to be there. */
    private fun pastTheEnd() = current >= pageCount || (half && turns.top >= pageCount)

    /** Whether page [index] is there: rendered (into the window), or broken, but not missing. */
    private fun isThere(doc: ScoreDocument, index: Int): Boolean {
        if (index !in window) renderInto(doc, index)
        return index < pageCount
    }

    /**
     * After a page turned out not to be there: the last one that is, as [pageCount]. In few renders, also when the
     * file says thousands of pages more than it has: back in growing steps, then halving the gap.
     */
    private fun findEnd(doc: ScoreDocument) {
        var step = 1
        var there = -1 // The last page known to be there.
        while (there < 0 && _state.value !is ReaderState.Failed) {
            val index = (pageCount - step).coerceAtLeast(0)
            when {
                isThere(doc, index) -> there = index
                index == 0 -> return // Not even the first page.
            }
            step *= 2
        }
        while (there + 1 < pageCount && _state.value !is ReaderState.Failed) {
            val middle = (there + pageCount) / 2
            if (isThere(doc, middle)) there = middle
        }
    }

    /** Renders what a turn from here can show next. Forward first: reading forward is the common case. */
    private suspend fun fillWindow(doc: ScoreDocument) {
        val before = pageCount
        for (i in turns.ahead(pageCount, settings?.halfPageTurns == true) + (current - 1)) {
            currentCoroutineContext().ensureActive()
            if (i in 0 until pageCount && i !in window) renderInto(doc, i)
        }
        // A page ahead turned out not to be there: the count shown is the pages that are.
        if (pageCount != before) _state.update { (it as? ReaderState.Page)?.copy(pageCount = pageCount) ?: it }
    }

    private fun publish(page: ReaderState.Page) {
        val now = SystemClock.uptimeMillis()
        onScreen.filter { old -> page.bitmaps.none { it === old } }.forEach { leftScreen.addLast(it to now) }
        onScreen = page.bitmaps
        // Not over a Failed: the time limit may have given up on this file while the render ran.
        _state.update { it as? ReaderState.Failed ?: page }
    }

    /**
     * Renders [index], into the bitmap of a page that fell out of the window when that bitmap is safe to
     * draw into. Returns null for a page that throws; the rest of the score stays readable.
     */
    @Suppress("TooGenericExceptionCaught") // Untrusted PDFs: whatever the renderer throws, that page is left out.
    private fun renderInto(doc: ScoreDocument, index: Int): Bitmap? {
        val size = size
        if (index in brokenPages || size == null) return null
        val keep = windowPages(pageCount)
        val dropped = window.keys.filter { it !in keep }.mapNotNull { window.remove(it) }
        val reuse = if (dropped.isEmpty()) null else safeToDrawInto(dropped)
        return try {
            doc.renderPage(index, size, reuse, area = scoreArea ?: PageArea.WHOLE).also { window[index] = it }
        } catch (e: PageNotThereException) {
            notThere(doc, index, e)
            null
        } catch (e: Exception) {
            Log.w("Volti", "Can't render page ${index + 1} of $uri", e)
            brokenPages += index
            null
        }
    }

    /**
     * The first of [candidates] that is not the published page and not possibly on screen, and was replaced
     * in both at least [REUSE_DELAY_MS] ago. Drawing into anything else could show a half-rendered page.
     */
    private fun safeToDrawInto(candidates: List<Bitmap>): Bitmap? {
        val now = SystemClock.uptimeMillis()
        while (leftScreen.isNotEmpty() && now - leftScreen.first().second >= REUSE_DELAY_MS) leftScreen.removeFirst()
        return synchronized(drawnLock) {
            while (stoppedDrawing.isNotEmpty() &&
                now - stoppedDrawing.first().second >= REUSE_DELAY_MS
            ) {
                stoppedDrawing.removeFirst()
            }
            candidates.firstOrNull { bitmap ->
                onScreen.none { it === bitmap } &&
                    leftScreen.none { it.first === bitmap } &&
                    drawn.none { frame -> frame.any { it === bitmap } } &&
                    stoppedDrawing.none { it.first === bitmap }
            }
        }
    }

    private fun onPdfThread(block: suspend () -> Unit): Job = viewModelScope.launch(pdfThread) {
        if (_state.value !is ReaderState.Failed) block()
    }

    @Suppress("TooGenericExceptionCaught") // Closing a renderer that may be gone already: whatever it throws.
    override fun onCleared() {
        Syncer.get(getApplication()).mine.reading(false)
        // viewModelScope is already cancelled. Close on pdfThread, so it waits for a render in flight.
        CoroutineScope(pdfThread).launch {
            try {
                document?.close()
            } catch (e: Exception) {
                Log.w("Volti", "Can't close $uri", e)
            }
            document = null
        }
    }
}
