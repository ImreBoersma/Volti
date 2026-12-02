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
import nl.imreboersma.volti.data.PasswordProtectedException
import nl.imreboersma.volti.data.PixelSize
import nl.imreboersma.volti.data.ReaderSettings
import nl.imreboersma.volti.data.ReaderSettingsStore
import nl.imreboersma.volti.data.ScoreDocument
import nl.imreboersma.volti.data.blue
import nl.imreboersma.volti.data.green
import nl.imreboersma.volti.data.red
import nl.imreboersma.volti.data.samplePages
import nl.imreboersma.volti.render.openIsolated
import kotlin.time.Duration.Companion.milliseconds

sealed interface ReaderState {
    data object Loading : ReaderState

    /** The file could not be opened. Final. */
    data class Failed(val problem: Problem = Problem.Unreadable) : ReaderState

    enum class Problem { Unreadable, PasswordProtected, TooSlow }

    /**
     * Page [index] is on screen; [bitmap] is null when that one page could not be rendered. In a [half] turn the
     * top half of the screen already shows the next page, [top] (null if that page could not be rendered), and
     * the bottom half still shows the end of this one.
     */
    data class Page(
        val bitmap: Bitmap?,
        val index: Int,
        val pageCount: Int,
        val half: Boolean = false,
        val top: Bitmap? = null,
        /** The part of each page the bitmaps show: the score's margin crop. */
        val area: PageArea = PageArea.WHOLE,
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

private const val SAVED_PAGE = "readerPage"
private const val SAVED_HALF = "readerHalf"

class ReaderViewModel @JvmOverloads constructor(
    app: Application,
    private val handle: SavedStateHandle,
    private val open: (Uri) -> ScoreDocument = { openIsolated(app, it) },
    private val openTimeoutMs: Long = 10_000,
    private val loadSettings: suspend () -> ReaderSettings = { ReaderSettingsStore(app).settings.first() },
) : AndroidViewModel(app) {
    private val route = handle.toRoute<Reader>(ReaderTypes)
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
     * Back where I was when Android stopped Volti to free memory; a score I left myself, or a Volti I swiped away,
     * opens at its start again (the saved state is gone then).
     */
    private var current = handle.get<Int>(SAVED_PAGE) ?: 0

    /** Half-page turns: the top half of the screen already shows the next page. */
    private var half = handle.get<Boolean>(SAVED_HALF) ?: false

    /**
     * Rendered pages around [current], at [size]: previous, current and next; with half-page turns also the one
     * after next, which a half turn shows next.
     */
    private val window = mutableMapOf<Int, Bitmap>()
    private val windowRange get() = current - 1..current + if (settings?.halfPageTurns == true) 2 else 1

    /** Pages that threw while rendering. Not retried: a broken page stays broken. */
    private val brokenPages = mutableSetOf<Int>()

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
                    startAt(it.pageCount)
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
        val sample = if (settings?.cropMargins == true) samplePages(doc.pageCount) else listOf(0)
        val scans = sample.mapNotNull { index ->
            try {
                doc.scanPage(index)
            } catch (e: Exception) {
                Log.w("Volti", "Can't look at page ${index + 1} of $uri", e)
                brokenPages += index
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
        if (_state.value !is ReaderState.Page) return
        sharpJob?.cancel() // A turn doesn't wait behind a sharp part of the page it leaves.
        val tapped = SystemClock.uptimeMillis()
        onPdfThread {
            val doc = document ?: return@onPdfThread
            if (size == null) return@onPdfThread
            val halfTurns = settings?.halfPageTurns == true
            val moved = if (halfTurns) halfStep(delta, doc.pageCount) else step(delta, doc.pageCount)
            if (moved) showCurrent(doc, since = tapped) else _edge.tryEmit(delta)
        }
    }

    /** A whole page on, or back; false at the score's end, or its start. */
    private fun step(delta: Int, pageCount: Int): Boolean =
        (current + delta in 0 until pageCount).also { if (it) current += delta }

    /**
     * Half a page on: first the next page's top half over this one, then the next page whole. Back the same way.
     * False at the score's end, or its start.
     */
    private fun halfStep(delta: Int, pageCount: Int): Boolean = when {
        delta > 0 && half -> {
            current += 1
            half = false
            true
        }

        delta > 0 && current + 1 < pageCount -> {
            half = true
            true
        }

        delta < 0 && half -> {
            half = false
            true
        }

        delta < 0 && current > 0 -> {
            current -= 1
            half = true
            true
        }

        else -> false
    }

    /** The page a newly opened score starts on. */
    private fun startAt(pageCount: Int) {
        val last = (pageCount - 1).coerceAtLeast(0)
        // Come back to from the score after it: its end, where I left off.
        if (route.fromEnd && SAVED_PAGE !in handle) current = last
        // A saved page past the end: the file changed meanwhile.
        if (current > last) current = last
        if (current == last) half = false
    }

    /**
     * Shows [current], from the window if it is there, then fills the surrounding window.
     * Stops before each neighbour if a newer size has arrived.
     */
    private suspend fun showCurrent(doc: ScoreDocument, since: Long) {
        val shown = if (half) listOf(current, current + 1) else listOf(current)
        val ready = shown.all { it in window || it in brokenPages }
        val bitmap = window[current] ?: renderInto(doc, current)
        val top = if (half) window[current + 1] ?: renderInto(doc, current + 1) else null
        publish(ReaderState.Page(bitmap, current, doc.pageCount, half, top, scoreArea ?: PageArea.WHOLE))
        val (page, isHalf) = current to half
        // The handle isn't thread-safe; Android reads it on the main thread when it stops Volti.
        viewModelScope.launch(Dispatchers.Main) {
            handle[SAVED_PAGE] = page
            handle[SAVED_HALF] = isHalf
        }
        // Per page: debug builds only, where the time to the turn is measured.
        if (BuildConfig.DEBUG) {
            Log.d(
                "Volti",
                "Page ${current + 1}${if (half) "½" else ""}: ${if (ready) "ready" else "rendered"} " +
                    "${SystemClock.uptimeMillis() - since} ms after the tap",
            )
        }
        // Forward first: reading forward is the common case.
        for (i in (current + 1..windowRange.last) + (current - 1)) {
            currentCoroutineContext().ensureActive()
            if (i in 0 until doc.pageCount && i !in window) renderInto(doc, i)
        }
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
        val dropped = window.keys.filter { it !in windowRange }.mapNotNull { window.remove(it) }
        val reuse = if (dropped.isEmpty()) null else safeToDrawInto(dropped)
        return try {
            doc.renderPage(index, size, reuse, area = scoreArea ?: PageArea.WHOLE).also { window[index] = it }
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
