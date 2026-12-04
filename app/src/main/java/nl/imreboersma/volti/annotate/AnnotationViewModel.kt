package nl.imreboersma.volti.annotate

import android.app.Application
import android.net.Uri
import android.util.Log
import androidx.core.net.toUri
import androidx.ink.brush.Brush
import androidx.ink.brush.StockBrushes
import androidx.ink.storage.decode
import androidx.ink.storage.encode
import androidx.ink.strokes.Stroke
import androidx.ink.strokes.StrokeInput
import androidx.ink.strokes.StrokeInputBatch
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import nl.imreboersma.volti.Reader
import nl.imreboersma.volti.ReaderTypes
import nl.imreboersma.volti.db.VoltiDatabase
import nl.imreboersma.volti.db.fileIdOf
import nl.imreboersma.volti.db.localKey
import nl.imreboersma.volti.drive.Syncer
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.util.UUID

/** In page units, on a page 1000 wide: about half a millimetre on an A4 part. A finger draws this, evenly. */
private const val PEN_SIZE = 3f

/** The pen's lightest line: thinner than a finger's, since pressing only adds to it (up to 1.5 times). */
private const val STYLUS_SIZE = 2.5f

/** Where ink's stock pen starts to thicken a line: 80% pressure. */
private const val PEN_BAND_START = 0.8f

/**
 * The pen's pressure as ink's stock pen should get it. That pen only thickens a line between 80% and 100% pressure,
 * which writing hardly reaches, so my light and hard strokes looked the same: the whole range goes into that band.
 * Stored as given, so a stroke drawn again has the weight I drew it with.
 */
internal fun penPressure(pressure: Float) = PEN_BAND_START + (1f - PEN_BAND_START) * pressure.coerceIn(0f, 1f)

/** How close the rubber must come to a stroke, in page units. */
private const val ERASER_RADIUS = 12f

/** That the score changed under my marks, for the reader to say. */
sealed interface ScoreChange {
    /**
     * A newer version than the one I made my marks on: [previousUri] is the one before, to compare. Null when its
     * PDF isn't on this device (restored from a backup, which keeps no previous versions).
     */
    data class Changed(val previousUri: String?) : ScoreChange

    /** This is that previous version, open to compare. */
    data object ShowingPrevious : ScoreChange
}

/** What a pen (or, while annotating, a finger) does on the page. */
sealed interface Tool {
    data object Pen : Tool
    data object Eraser : Tool

    /** Each tap places [symbol]. */
    data class Stamp(val symbol: Symbol) : Tool

    /** A tap places where a jump is, the next one where it goes: on this page, or another I turn to. */
    data object Jump : Tool
}

/** Where a jump I'm setting is, until I tap where it goes. */
data class JumpStart(val page: Int, val at: Point)

/** A stroke on a page: what is stored, the ink stroke drawn from it, and its points for the rubber. */
class Drawn(val row: AnnotationStroke, val stroke: Stroke, val points: List<Point>)

/**
 * The annotations of the score in the reader: its strokes and symbols per page, the tools, and undo. Strokes are kept here and
 * written to the database behind them, so a finished stroke shows at once. The score is the reader's route: a Drive
 * file id it was opened with, or else the file's content.
 */
class AnnotationViewModel(app: Application, handle: SavedStateHandle) : AndroidViewModel(app) {
    private val dao = VoltiDatabase.get(app).annotations()
    private val files = VoltiDatabase.get(app).files()
    private var scoreKey: String? = null

    private val _strokes = MutableStateFlow<Map<Int, List<Drawn>>>(emptyMap())

    /** Per page index. */
    val strokes: StateFlow<Map<Int, List<Drawn>>> = _strokes.asStateFlow()

    private val _symbols = MutableStateFlow<Map<Int, List<AnnotationSymbol>>>(emptyMap())

    /** Per page index. */
    val symbols: StateFlow<Map<Int, List<AnnotationSymbol>>> = _symbols.asStateFlow()

    private val _jumps = MutableStateFlow<List<AnnotationJump>>(emptyList())

    /** In reading order: their numbers on the page, and the order a turn takes them. */
    val jumps: StateFlow<List<AnnotationJump>> = _jumps.asStateFlow()

    private val _splits = MutableStateFlow<Map<Pair<Int, Int>, Float>>(emptyMap())

    /** Per page and the page above it: where the line of that half turn falls, down the page (see [AnnotationSplit]). */
    val splits: StateFlow<Map<Pair<Int, Int>, Float>> = _splits.asStateFlow()

    private val _jumpStart = MutableStateFlow<JumpStart?>(null)

    /** A jump placed, waiting for where it goes. */
    val jumpStart: StateFlow<JumpStart?> = _jumpStart.asStateFlow()

    private val _change = MutableStateFlow<ScoreChange?>(null)
    val change: StateFlow<ScoreChange?> = _change.asStateFlow()

    private val _ready = MutableStateFlow(false)

    /** The score's identity is known and its stored strokes are loaded: from now on a stroke can be kept. */
    val ready: StateFlow<Boolean> = _ready.asStateFlow()

    /** Still annotating after Android stopped Volti to free memory; not after I left the score myself. */
    private val _annotating = handle.getMutableStateFlow("annotating", false)

    /** The toolbar is out, and a finger draws instead of turning pages. A pen always draws. */
    val annotating: StateFlow<Boolean> = _annotating.asStateFlow()

    private val _tool = MutableStateFlow<Tool>(Tool.Pen)
    val tool: StateFlow<Tool> = _tool.asStateFlow()

    private val penColors = PenColorStore(app)
    private var picked = false
    private val _color = MutableStateFlow(PenColor.Black)

    /** The pen's colour, and the symbols': the one I used last, until I pick another. */
    val color: StateFlow<PenColor> = _color.asStateFlow()

    /** What undo takes back: marks added, or marks erased in one go. */
    private class Change(
        val added: Boolean,
        val strokes: List<AnnotationStroke>,
        val symbols: List<AnnotationSymbol>,
        val jumps: List<AnnotationJump> = emptyList(),
    )

    private val changes = ArrayDeque<Change>()
    private val _canUndo = MutableStateFlow(false)
    val canUndo: StateFlow<Boolean> = _canUndo.asStateFlow()

    /** Erased by the rubber now down; one undo brings them all back. */
    private var erasing: Erased? = null

    private class Erased {
        val strokes = mutableListOf<AnnotationStroke>()
        val symbols = mutableListOf<AnnotationSymbol>()
        val jumps = mutableListOf<AnnotationJump>()
    }

    init {
        val route = handle.toRoute<Reader>(ReaderTypes)
        // Known at once, not after the marks are read: until then the previous version would offer Annotate.
        if (route.previous) _change.value = ScoreChange.ShowingPrevious
        // The colour used last; unless I picked one already while it was being read.
        viewModelScope.launch { penColors.last().let { if (!picked) _color.value = it } }
        viewModelScope.launch {
            // Marks of this score still on their way to the database (it was open a moment ago, in a setlist) first.
            MarkWrites.flush()
            MarkWrites.forgetProblem()
            val key = route.scoreKey ?: contentKey(route.uri) ?: return@launch
            scoreKey = key
            val rows = dao.forScore(key)
            val drawn = withContext(Dispatchers.Default) { rows.mapNotNull(::draw) }
            _strokes.value = drawn.groupBy { it.row.page }
            _symbols.value = dao.symbolsForScore(key).filter { Symbol.named(it.symbol) != null }.groupBy { it.page }
            _jumps.value = inReadingOrder(dao.jumpsForScore(key))
            _splits.value = dao.splitsForScore(key).associate { (it.page to it.top) to it.y }
            // The previous version is to look at only: the marks are the new version's, and one written on the old
            // layout would land on the new one in the wrong place.
            _ready.value = !route.previous
            _change.value = if (route.previous) ScoreChange.ShowingPrevious else changeOf(key)
        }
    }

    /** A local file's annotations belong to its content: a rename keeps them, an edited PDF starts clean. */
    @Suppress("TooGenericExceptionCaught") // Reads another app's file: any failure is no annotations, not a crash.
    private suspend fun contentKey(uri: String): String? = withContext(Dispatchers.IO) {
        try {
            val digest = MessageDigest.getInstance("MD5")
            getApplication<Application>().contentResolver.openInputStream(uri.toUri())?.use { input ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    digest.update(buffer, 0, n)
                }
            } ?: return@withContext null
            localKey(digest.digest().joinToString("") { "%02x".format(it) })
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("Volti", "Can't read the score for its annotations", e)
            null // The reader says what's wrong with the file; without a key it just has no annotations.
        }
    }

    /**
     * Whether a Drive score changed since I opened it last: only worth saying when I have marks on it. Without marks
     * there is nothing to check, and the previous version is let go at once.
     */
    private suspend fun changeOf(key: String): ScoreChange? {
        val fileId = fileIdOf(key) ?: return null
        val previous = files.previousOf(fileId) ?: return null
        if (_strokes.value.values.all { it.isEmpty() } && _symbols.value.values.all { it.isEmpty() } &&
            _jumps.value.isEmpty()
        ) {
            files.checked(fileId)
            return null
        }
        val file = Syncer.get(getApplication()).fileFor(previous)
        return ScoreChange.Changed(Uri.fromFile(file).toString().takeIf { withContext(Dispatchers.IO) { file.isFile } })
    }

    /** I dragged the line of a half turn from [page], [top] above it, to [y] down [page]: there from now on. */
    fun setSplit(page: Int, top: Int, y: Float) {
        val key = scoreKey ?: return // Only offered once ready (see MainActivity).
        _splits.update { it + ((page to top) to y) }
        MarkWrites.write { dao.setSplit(AnnotationSplit(key, page, top, y)) }
    }

    /** The notice that the part changed since I made my marks: what I can do about it. */
    val notice = Notice()

    inner class Notice {
        /** I turned the page: playing on, so the notice that the part changed goes, as with Not now. */
        fun turned() {
            if (_change.value is ScoreChange.Changed) later()
        }

        /** Not now: the notice goes for this opening; it comes back next time, and the previous version stays. */
        fun later() {
            _change.value = null
        }

        /** My marks fit the new version: the previous one can go. */
        fun marksChecked() {
            val key = scoreKey ?: return
            _change.value = null
            val fileId = fileIdOf(key) ?: return
            viewModelScope.launch { files.checked(fileId) }
        }
    }

    fun start() {
        _annotating.value = true
    }

    fun done() {
        _annotating.value = false
        _tool.value = Tool.Pen
        _jumpStart.value = null
    }

    /** The colour of what comes next: the pen, or the symbol being stamped. From the rubber, back to the pen. Kept for the next score. */
    fun pickColor(color: PenColor) {
        picked = true
        _color.value = color
        penColors.keep(color)
        if (_tool.value == Tool.Eraser) _tool.value = Tool.Pen
    }

    /** The symbol (or jump) I stamped last: Symbols starts from it again. */
    var lastStamp: Tool = Tool.Stamp(Symbol.Breath)
        private set

    fun pick(tool: Tool) {
        _tool.value = tool
        if (tool is Tool.Stamp || tool == Tool.Jump) lastStamp = tool
        if (tool != Tool.Jump) _jumpStart.value = null // A jump half set isn't kept.
    }

    /** The jump I was setting, let go. */
    fun cancelJump() {
        _jumpStart.value = null
    }

    /** A tap with the jump on [page] at [at]: first where the jump is, then where it goes, in the pen's colour. */
    fun placeJump(page: Int, at: Point) {
        val key = scoreKey ?: return
        val start = _jumpStart.value
        if (start == null) {
            _jumpStart.value = JumpStart(page, at)
            return
        }
        _jumpStart.value = null
        val row = AnnotationJump(
            UUID.randomUUID().toString(),
            key,
            start.page,
            start.at.x,
            start.at.y,
            page,
            at.x,
            at.y,
            _color.value.argb,
        )
        add(emptyList(), emptyList(), listOf(row))
        record(Change(added = true, emptyList(), emptyList(), listOf(row)))
    }

    /** The brush for a stroke by the pen ([stylus]) or by a finger. */
    fun brush(stylus: Boolean): Brush = brush(_color.value.argb, if (stylus) STYLUS_SIZE else PEN_SIZE)

    /**
     * A stroke the pen finished on [page] (the page it was started on), in page units, with the brush it was drawn
     * with. Shown at once, stored behind.
     */
    fun finished(page: Int, stroke: Stroke) {
        val key = scoreKey ?: return // Not reached: input only starts once the key is known.
        val row = AnnotationStroke(
            UUID.randomUUID().toString(),
            key,
            page,
            stroke.brush.colorIntArgb,
            stroke.brush.size,
            encode(stroke),
        )
        // The stroke ink handed over, as it is: not decoded again, in the frame that must not flicker.
        add(listOf(Drawn(row, stroke, points(stroke.inputs))), emptyList())
        record(Change(added = true, listOf(row), emptyList()))
    }

    /** [symbol] stamped on [page] at [at], in page units, in the pen's colour. */
    fun place(page: Int, at: Point, symbol: Symbol) {
        val key = scoreKey ?: return
        val row = AnnotationSymbol(UUID.randomUUID().toString(), key, page, symbol.name, at.x, at.y, _color.value.argb)
        add(emptyList(), listOf(row))
        record(Change(added = true, emptyList(), listOf(row)))
    }

    /** The rubber, while it touches the page. */
    val eraser = Eraser()

    inner class Eraser {
        /** The rubber touches the page: what it takes away until it lifts is one undo. */
        fun start() {
            erasing = Erased()
        }

        /** The rubber at [at] on [page], in page units: every stroke, symbol and jump (by either end) it touches goes. */
        fun at(page: Int, at: Point) {
            val strokes = _strokes.value[page].orEmpty().filter { touches(it.points, at, ERASER_RADIUS) }.map { it.row }
            val symbols = _symbols.value[page].orEmpty().filter { touchesSymbol(Point(it.x, it.y), at, ERASER_RADIUS) }
            val jumps = _jumps.value.filter {
                (it.fromPage == page && touchesSymbol(Point(it.fromX, it.fromY), at, ERASER_RADIUS)) ||
                    (it.toPage == page && touchesSymbol(Point(it.toX, it.toY), at, ERASER_RADIUS))
            }
            if (strokes.isEmpty() && symbols.isEmpty() && jumps.isEmpty()) return
            remove(strokes, symbols, jumps)
            erasing?.let {
                it.strokes += strokes
                it.symbols += symbols
                it.jumps += jumps
            }
        }

        /** The rubber lifts. */
        fun end() {
            erasing?.let {
                if (it.strokes.isNotEmpty() || it.symbols.isNotEmpty() || it.jumps.isNotEmpty()) {
                    record(Change(added = false, it.strokes, it.symbols, it.jumps))
                }
            }
            erasing = null
        }
    }

    fun undo() {
        val change = changes.removeLastOrNull() ?: return
        _canUndo.value = changes.isNotEmpty()
        // Erased strokes come back from their stored form; one that can't be read stays out, also of the database.
        if (change.added) {
            remove(change.strokes, change.symbols, change.jumps)
        } else {
            add(change.strokes.mapNotNull(::draw), change.symbols, change.jumps)
        }
    }

    /** Onto the pages at once, into the database behind (in order, also when I leave the reader at once). */
    private fun add(drawn: List<Drawn>, symbols: List<AnnotationSymbol>, jumps: List<AnnotationJump> = emptyList()) {
        val strokes = drawn.map { it.row }
        _strokes.update { pages ->
            drawn.groupBy { it.row.page }.entries.fold(
                pages,
            ) { acc, (page, list) -> acc + (page to acc[page].orEmpty() + list) }
        }
        _symbols.update { pages ->
            symbols.groupBy { it.page }.entries.fold(
                pages,
            ) { acc, (page, list) -> acc + (page to acc[page].orEmpty() + list) }
        }
        if (jumps.isNotEmpty()) _jumps.update { inReadingOrder(it + jumps) }
        MarkWrites.write {
            if (strokes.isNotEmpty()) dao.add(strokes)
            if (symbols.isNotEmpty()) dao.addSymbols(symbols)
            if (jumps.isNotEmpty()) dao.addJumps(jumps)
        }
    }

    private fun remove(
        strokes: List<AnnotationStroke>,
        symbols: List<AnnotationSymbol>,
        jumps: List<AnnotationJump> = emptyList(),
    ) {
        val strokeIds = strokes.map { it.id }.toSet()
        val symbolIds = symbols.map { it.id }.toSet()
        val jumpIds = jumps.map { it.id }.toSet()
        _strokes.update { pages -> pages.mapValues { (_, list) -> list.filter { it.row.id !in strokeIds } } }
        _symbols.update { pages -> pages.mapValues { (_, list) -> list.filter { it.id !in symbolIds } } }
        if (jumpIds.isNotEmpty()) _jumps.update { list -> list.filter { it.id !in jumpIds } }
        MarkWrites.write {
            if (strokeIds.isNotEmpty()) dao.remove(strokeIds.toList())
            if (symbolIds.isNotEmpty()) dao.removeSymbols(symbolIds.toList())
            if (jumpIds.isNotEmpty()) dao.removeJumps(jumpIds.toList())
        }
    }

    private fun record(change: Change) {
        changes.addLast(change)
        _canUndo.value = true
    }

    private fun brush(color: Int, size: Float): Brush =
        Brush.createWithColorIntArgb(StockBrushes.pressurePen(), color, size, epsilon = 0.1f)

    private fun encode(stroke: Stroke): ByteArray = ByteArrayOutputStream().also {
        stroke.inputs.encode(
            it,
        )
    }.toByteArray()

    /** A stored stroke drawn again; null if its data can't be read (it is then left out, not shown wrongly). */
    @Suppress("TooGenericExceptionCaught") // Decodes ink's own bytes: whatever it throws, the stroke is left out.
    private fun draw(row: AnnotationStroke): Drawn? = try {
        val inputs = StrokeInputBatch.decode(ByteArrayInputStream(row.inputs))
        Drawn(row, Stroke(brush(row.color, row.size), inputs), points(inputs))
    } catch (e: Exception) {
        Log.w("Volti", "Can't read a stored stroke", e)
        null
    }

    private fun points(inputs: StrokeInputBatch): List<Point> {
        val input = StrokeInput()
        return (0 until inputs.size).map { i -> inputs.populate(i, input).let { Point(it.x, it.y) } }
    }
}
