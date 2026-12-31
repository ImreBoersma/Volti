package nl.imreboersma.volti.annotate

import android.app.Application
import android.net.Uri
import androidx.core.net.toUri
import androidx.ink.brush.Brush
import androidx.ink.brush.SelfOverlap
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
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import nl.imreboersma.volti.Diagnostics
import nl.imreboersma.volti.Reader
import nl.imreboersma.volti.ReaderTypes
import nl.imreboersma.volti.data.ReaderSettings
import nl.imreboersma.volti.data.ReaderSettingsStore
import nl.imreboersma.volti.data.ToolChoice
import nl.imreboersma.volti.data.ToolbarTool
import nl.imreboersma.volti.data.shownItems
import nl.imreboersma.volti.db.VoltiDatabase
import nl.imreboersma.volti.db.fileIdOf
import nl.imreboersma.volti.db.localKey
import nl.imreboersma.volti.drive.Syncer
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.util.UUID

/** In page units, on a page 1000 wide. This is about half a millimetre on an A4 part. A finger draws it evenly. */
private const val PEN_SIZE = 3f

/** The lightest line of the pen. It is thinner than a finger's, because pressure only adds to it (up to 1.5 times). */
private const val STYLUS_SIZE = 2.5f

/** The stock pen of ink starts to thicken a line at 80% pressure. */
private const val PEN_BAND_START = 0.8f

/**
 * The pressure of the pen, changed for the stock pen of ink. That pen thickens a line only between 80% and 100%
 * pressure. Writing almost never reaches it, so my light and hard strokes looked the same. Thus the whole range goes
 * into that band. It is stored as given, so a stroke drawn again has the weight that I drew it with.
 */
internal fun penPressure(pressure: Float) = PEN_BAND_START + (1f - PEN_BAND_START) * pressure.coerceIn(0f, 1f)

/**
 * The highlighter's one colour: a half-transparent yellow. It is the only mark that is not opaque, so its alpha tells
 * a highlight from a pen stroke, in the database and in a backup. On the page it multiplies with the music, so the
 * notes stay black.
 */
internal const val HIGHLIGHT = 0x80FFEB3B.toInt()

/** In page units: about 4 mm on an A4 part, half the height of a staff. */
private const val HIGHLIGHT_SIZE = 20f

/** A highlight, not a pen stroke: only the highlighter is not opaque (data.md). */
internal fun isHighlight(argb: Int) = android.graphics.Color.alpha(argb) != OPAQUE

private const val OPAQUE = 0xFF

/** Whether the rubber at [at] touches [mark], a symbol or a text. */
private fun touchesMark(mark: AnnotationSymbol, at: Point) = if (mark.isText) {
    touchesText(mark, at, ERASER_RADIUS)
} else {
    touchesSymbol(Point(mark.x, mark.y), at, ERASER_RADIUS)
}

/** How close the rubber must come to a stroke, in page units. */
private const val ERASER_RADIUS = 12f

/** The score changed under my marks. The reader tells me. */
sealed interface ScoreChange {
    /**
     * A newer version than the one that I made my marks on. [previousUri] is the version before, to compare. It is
     * null when its PDF is not on this device (after a restore from a backup, which keeps no previous versions).
     */
    data class Changed(val previousUri: String?) : ScoreChange

    /** This is that previous version, open to compare. */
    data object ShowingPrevious : ScoreChange
}

/** What a pen (or a finger, when I annotate) does on the page. */
sealed interface Tool {
    data object Pen : Tool
    data object Eraser : Tool

    /** A wide yellow line under the music. */
    data object Highlighter : Tool

    /** A tap types a text there, or opens a text to change it. A long press drags a text. */
    data object Text : Tool

    /** Each tap places [symbol]. */
    data class Stamp(val symbol: Symbol) : Tool

    /** One tap places where a jump is. The next tap places where it goes, on this page or a page I turn to. */
    data object Jump : Tool
}

/**
 * The tool that I start with, and that a second tap on a tool goes back to: the pen. When I hid the pen, the first
 * tool that I kept. Without one, the pen, so that the pen on the glass still writes. Symbols starts with the symbol
 * that I stamped last, not with the jump: a jump that I did not choose would start at my first tap on the page. Of
 * the [stamps] that I keep, the first symbol, if the last one was the jump. When I keep only the jump, the pen.
 */
internal fun List<ToolChoice>.home(lastStamp: Tool, stamps: List<Tool> = STAMP_TOOLS): Tool {
    val shown = shownItems()
    if (ToolbarTool.PEN in shown) return Tool.Pen
    return when (shown.firstOrNull { it != ToolbarTool.UNDO }) {
        ToolbarTool.HIGHLIGHTER -> Tool.Highlighter

        ToolbarTool.TEXT -> Tool.Text

        ToolbarTool.SYMBOLS -> lastStamp.takeIf { it is Tool.Stamp } ?: stamps.firstOrNull { it is Tool.Stamp }
            ?: Tool.Pen

        ToolbarTool.ERASER -> Tool.Eraser

        else -> Tool.Pen
    }
}

/** The button of the toolbar that shows that I use this tool. */
internal val Tool.button: ToolbarTool
    get() = when (this) {
        Tool.Pen -> ToolbarTool.PEN
        Tool.Eraser -> ToolbarTool.ERASER
        Tool.Highlighter -> ToolbarTool.HIGHLIGHTER
        Tool.Text -> ToolbarTool.TEXT
        is Tool.Stamp, Tool.Jump -> ToolbarTool.SYMBOLS
    }

/** Where the jump that I set is, until I tap where it goes. */
data class JumpStart(val page: Int, val at: Point)

/** The text that I type now: on [page] at [at], and the text that it changes ([was]), or null for a new one. */
data class TextEdit(val page: Int, val at: Point, val was: AnnotationSymbol?)

/** A stroke on a page: what is stored, the ink stroke drawn from it, and its points for the rubber. */
class Drawn(val row: AnnotationStroke, val stroke: Stroke, val points: List<Point>)

/**
 * The annotations of the score in the reader: its strokes and symbols per page, the tools, and undo. This class
 * keeps the strokes in memory and writes them to the database later, so a finished stroke shows at once. The route
 * of the reader identifies the score: the Drive file id that opened it, or else the content of the file.
 */
class AnnotationViewModel(app: Application, handle: SavedStateHandle) : AndroidViewModel(app) {
    private val dao = VoltiDatabase.get(app).annotations()
    private val files = VoltiDatabase.get(app).files()
    private var scoreKey: String? = null

    /** Where the toolbar is and which tools it has, from Settings (#118, #119). Null until Settings is read. */
    val toolbar: StateFlow<ReaderSettings?> = ReaderSettingsStore(app).settings
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** The tool that I start with, and that a second tap on a tool goes back to (see [List.home]). */
    val home: Tool get() = toolbar.value?.toolbarTools.orEmpty().home(stamp, marks.value.stamps.shownItems())

    private val marksStore = MarkChoicesStore(app)

    /** The pen colours and the symbols that the toolbar shows, in my order (#120). */
    val marks: StateFlow<MarkChoices> = marksStore.choices
        .stateIn(viewModelScope, SharingStarted.Eagerly, MarkChoices.of(null, null))

    /** The symbol that Symbols starts with: the one that I stamped last, if I keep it. Else the first that I keep. */
    val stamp: Tool get() = marks.value.stamps.shownItems().let { kept ->
        lastStamp.takeIf { it in kept }
            ?: kept.first()
    }

    private val _strokes = MutableStateFlow<Map<Int, List<Drawn>>>(emptyMap())

    /** Per page index. */
    val strokes: StateFlow<Map<Int, List<Drawn>>> = _strokes.asStateFlow()

    private val _symbols = MutableStateFlow<Map<Int, List<AnnotationSymbol>>>(emptyMap())

    /** Per page index. */
    val symbols: StateFlow<Map<Int, List<AnnotationSymbol>>> = _symbols.asStateFlow()

    private val _jumps = MutableStateFlow<List<AnnotationJump>>(emptyList())

    /** In the order that I read them. This gives their numbers on the page and the order in which a turn takes them. */
    val jumps: StateFlow<List<AnnotationJump>> = _jumps.asStateFlow()

    /** How far up and down my marks reach on each page (see [markReach]). */
    val reach = combine(_strokes, _symbols, _jumps) { strokes, symbols, jumps ->
        markReach(
            strokes.mapValues { (_, list) -> list.map { it.points } },
            symbols.values.flatten(),
            jumps,
        )
    }

    private val _splits = MutableStateFlow<Map<Pair<Int, Int>, Float>>(emptyMap())

    /** Per page and the page above it: where the line of that half turn falls on the page (see [AnnotationSplit]). */
    val splits: StateFlow<Map<Pair<Int, Int>, Float>> = _splits.asStateFlow()

    val lineBorders = LineBorderMarks(dao)

    private val _jumpStart = MutableStateFlow<JumpStart?>(null)

    /** A jump that I placed. It waits for where it goes. */
    val jumpStart: StateFlow<JumpStart?> = _jumpStart.asStateFlow()

    private val _change = MutableStateFlow<ScoreChange?>(null)
    val change: StateFlow<ScoreChange?> = _change.asStateFlow()

    private val _ready = MutableStateFlow(false)

    /** The identity of the score is known and its stored strokes are loaded. From now on, a stroke can be kept. */
    val ready: StateFlow<Boolean> = _ready.asStateFlow()

    /** Annotate stays on after Android stopped Volti to free memory, but not after I left the score myself. */
    private val _annotating = handle.getMutableStateFlow("annotating", false)

    /** The toolbar shows, and a finger draws. It does not turn pages. A pen always draws. */
    val annotating: StateFlow<Boolean> = _annotating.asStateFlow()

    private val _tool = MutableStateFlow<Tool>(Tool.Pen)
    val tool: StateFlow<Tool> = _tool.asStateFlow()

    private val penColors = PenColorStore(app)
    private var picked = false
    private val _color = MutableStateFlow(PenColor.Black)

    /** The colour of the pen and the symbols. It is the colour that I used last, until I pick another. */
    val color: StateFlow<PenColor> = _color.asStateFlow()

    private val _editing = MutableStateFlow<TextEdit?>(null)

    /** The text that I type now, if any. */
    val editing: StateFlow<TextEdit?> = _editing.asStateFlow()
    private var typed = ""

    /**
     * What undo reverses: marks that I added, or marks that I erased in one action. A text that I changed or moved is
     * added, and it [replaces] the text as it was. Undo puts that back.
     */
    private class Change(
        val added: Boolean,
        val strokes: List<AnnotationStroke>,
        val symbols: List<AnnotationSymbol>,
        val jumps: List<AnnotationJump> = emptyList(),
        val replaces: List<AnnotationSymbol> = emptyList(),
    )

    private val changes = ArrayDeque<Change>()
    private val _canUndo = MutableStateFlow(false)
    val canUndo: StateFlow<Boolean> = _canUndo.asStateFlow()

    /** The marks that the rubber erases while it touches the page. One undo restores all of them. */
    private var erasing: Erased? = null

    private class Erased {
        val strokes = mutableListOf<AnnotationStroke>()
        val symbols = mutableListOf<AnnotationSymbol>()
        val jumps = mutableListOf<AnnotationJump>()
    }

    init {
        val route = handle.toRoute<Reader>(ReaderTypes)
        // Known at once, not after the marks are read. Before that, the previous version would offer Annotate.
        if (route.previous) _change.value = ScoreChange.ShowingPrevious
        // The colour that I used last, unless I picked a colour while Volti read it.
        viewModelScope.launch {
            val last = penColors.last()
            val kept = marksStore.choices.first().colors.shownItems()
            if (!picked && last in kept) _color.value = last
        }
        // When I hide the colour of the pen, the pen takes the first colour that I keep. The same for the symbol.
        viewModelScope.launch {
            marks.collect { choices ->
                val kept = choices.colors.shownItems()
                if (_color.value !in kept) _color.value = kept.first()
                val tool = _tool.value
                if (tool in STAMP_TOOLS && tool !in choices.stamps.shownItems()) _tool.value = stamp
            }
        }
        // Settings came after Annotate (or Android stopped Volti while I annotated), or I hid the tool that I use: the
        // tool goes back to the home tool, so that a button always shows which tool I use.
        viewModelScope.launch {
            toolbar.filterNotNull().collect { settings ->
                val shown = settings.toolbarTools.shownItems()
                if (_annotating.value && _tool.value.button !in shown) _tool.value = home
            }
        }
        viewModelScope.launch {
            // First the marks of this score that are not in the database yet (it was open a moment ago, in a setlist).
            MarkWrites.flush()
            MarkWrites.forgetProblem()
            val key = route.scoreKey ?: contentKey(route.uri) ?: return@launch
            scoreKey = key
            val rows = dao.forScore(key)
            val drawn = withContext(Dispatchers.Default) { rows.mapNotNull(::draw) }
            _strokes.value = drawn.groupBy { it.row.page }
            _symbols.value = dao.symbolsForScore(
                key,
            ).filter { Symbol.named(it.symbol) != null || it.isText }.groupBy { it.page }
            _jumps.value = inReadingOrder(dao.jumpsForScore(key))
            _splits.value = dao.splitsForScore(key).associate { (it.page to it.top) to it.y }
            lineBorders.load(key, route.uri)
            // I can only look at the previous version. The marks belong to the new version. A mark written on the old
            // layout would land on the new layout in the wrong place.
            _ready.value = !route.previous
            _change.value = if (route.previous) ScoreChange.ShowingPrevious else changeOf(key)
        }
    }

    /** The annotations of a local file belong to its content. A rename keeps them. An edited PDF starts clean. */
    @Suppress("TooGenericExceptionCaught") // Reads the file of another app. Any failure gives no annotations, no crash.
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
            Diagnostics.w("Can't read the score for its annotations", e)
            null // The reader tells what is wrong with the file. Without a key, it has no annotations.
        }
    }

    /**
     * Whether a Drive score changed since I opened it last. This is only important when I have marks on it. Without
     * marks, there is nothing to check, and Volti releases the previous version at once.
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

    /** I dragged the line of a half turn from [page], [top] above it, to [y] down [page]. It stays there now. */
    fun setSplit(page: Int, top: Int, y: Float) {
        val key = scoreKey ?: return // Only offered once ready (see MainActivity).
        _splits.update { it + ((page to top) to y) }
        MarkWrites.write { dao.setSplit(AnnotationSplit(key, page, top, y)) }
    }

    /** The notice that the part changed since I made my marks, and what I can do about it. */
    val notice = Notice()

    inner class Notice {
        /** I turned the page and I play on. Thus the notice that the part changed goes, as with Not now. */
        fun turned() {
            if (_change.value is ScoreChange.Changed) later()
        }

        /** Not now. The notice goes until I open the part again. Then it comes back, and the previous version stays. */
        fun later() {
            _change.value = null
        }

        /** My marks fit the new version. The previous version can go. */
        fun marksChecked() {
            val key = scoreKey ?: return
            _change.value = null
            val fileId = fileIdOf(key) ?: return
            viewModelScope.launch { files.checked(fileId) }
        }
    }

    fun start() {
        Diagnostics.trace("Annotate on")
        _annotating.value = true
        _tool.value = home
    }

    fun done() {
        texts.placeText()
        Diagnostics.trace("Annotate off")
        _annotating.value = false
        _tool.value = home
        _jumpStart.value = null
    }

    /** The colour of the pen or of the symbol I stamp. It selects the pen after the rubber. Kept for the next score. */
    fun pickColor(color: PenColor) {
        picked = true
        _color.value = color
        penColors.keep(color)
        if (_tool.value == Tool.Eraser) _tool.value = Tool.Pen
    }

    /** The symbol (or jump) that I stamped last. Symbols starts from it again. */
    var lastStamp: Tool = Tool.Stamp(Symbol.Breath)
        private set

    fun pick(tool: Tool) {
        // A tap on Text while I type places the text, also when Text is the tool that I go back to.
        if (tool != Tool.Text || _tool.value == Tool.Text) texts.placeText()
        _tool.value = tool
        if (tool is Tool.Stamp || tool == Tool.Jump) lastStamp = tool
        if (tool != Tool.Jump) _jumpStart.value = null // A half-set jump is not kept.
    }

    /** Forgets the jump that I started to set. */
    fun cancelJump() {
        _jumpStart.value = null
    }

    /** A tap with the jump on [page] at [at]. First where the jump is, then where it goes, in the colour of the pen. */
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

    /** The brush for a stroke by the pen ([stylus]) or by a finger: the highlighter's, or the pen's. */
    fun brush(stylus: Boolean): Brush = when {
        _tool.value == Tool.Highlighter -> brush(HIGHLIGHT, HIGHLIGHT_SIZE)
        else -> brush(_color.value.argb, if (stylus) STYLUS_SIZE else PEN_SIZE)
    }

    /**
     * A stroke that the pen finished on [page] (the page where it started), in page units, with the brush that drew
     * it. It shows at once, and the database stores it after that.
     */
    fun finished(page: Int, stroke: Stroke) {
        val key = scoreKey ?: return // Not reached. Input starts only after the key is known.
        val row = AnnotationStroke(
            UUID.randomUUID().toString(),
            key,
            page,
            stroke.brush.colorIntArgb,
            stroke.brush.size,
            encode(stroke),
        )
        // The stroke from ink, as it is. It is not decoded again, in the frame that must not flicker.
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

    /** The Text tool: a tap types a text, or opens one to change it. A long press drags one. */
    val texts = Texts()

    init {
        addCloseable { texts.placeText() } // I leave the reader while I type: the text stays.
    }

    inner class Texts {
        /** The text on [page] at [at], if there is one: a tap there opens it, and a long press drags it. */
        fun textAt(page: Int, at: Point): AnnotationSymbol? =
            _symbols.value[page].orEmpty().lastOrNull { it.isText && touchesText(it, at, 0f) }

        /**
         * A tap with the Text tool on [page] at [at], on text [on] or not. While I type, the tap places that text. Else it
         * opens [on] to change it, or a new text at [at].
         */
        fun tapText(page: Int, at: Point, on: AnnotationSymbol?) {
            if (_editing.value != null) return placeText()
            typed = on?.text.orEmpty()
            _editing.value = on?.let { TextEdit(page, Point(it.x, it.y), it) } ?: TextEdit(page, at, null)
        }

        /** What I typed until now. */
        fun type(text: String) {
            typed = text
        }

        /** The text that I typed goes on the page. A text that I emptied goes, as with the rubber. */
        fun placeText() {
            val edit = _editing.value ?: return
            _editing.value = null
            val key = scoreKey ?: return
            val text = typed.trim()
            val was = edit.was
            when {
                was == null && text.isEmpty() -> Unit

                was == null -> {
                    val row = AnnotationSymbol(
                        UUID.randomUUID().toString(),
                        key,
                        edit.page,
                        TEXT_MARK,
                        edit.at.x,
                        edit.at.y,
                        _color.value.argb,
                        text,
                    )
                    add(emptyList(), listOf(row))
                    record(Change(added = true, emptyList(), listOf(row)))
                }

                text == was.text -> Unit

                text.isEmpty() -> {
                    remove(emptyList(), listOf(was))
                    record(Change(added = false, emptyList(), listOf(was)))
                }

                else -> replace(was, was.copy(id = UUID.randomUUID().toString(), text = text))
            }
        }

        /** Text [mark] dragged to [to] on its page. */
        fun moveText(mark: AnnotationSymbol, to: Point) {
            if (to == Point(mark.x, mark.y)) return
            replace(mark, mark.copy(id = UUID.randomUUID().toString(), x = to.x, y = to.y))
        }

        /** A new row for a text that I changed: one undo puts the old one back. */
        private fun replace(old: AnnotationSymbol, new: AnnotationSymbol) {
            remove(emptyList(), listOf(old))
            add(emptyList(), listOf(new))
            record(Change(added = true, emptyList(), listOf(new), replaces = listOf(old)))
        }
    }

    /** The rubber, while it touches the page. */
    val eraser = Eraser()

    inner class Eraser {
        /** The rubber touches the page. What it removes until it lifts is one undo. */
        fun start() {
            texts.placeText() // The text that I type first, so the rubber can reach it as it is on the page.
            erasing = Erased()
        }

        /** The rubber at [at] on [page], in page units. Each stroke, symbol and jump (either end) it touches goes. */
        fun at(page: Int, at: Point) {
            val strokes = _strokes.value[page].orEmpty().filter {
                // From the edge of a wide highlight too, not only from its middle.
                touches(it.points, at, ERASER_RADIUS + it.row.size / 2)
            }.map { it.row }
            val symbols = _symbols.value[page].orEmpty().filter { touchesMark(it, at) }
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
        val typing = _editing.value != null
        val before = changes.size
        texts.placeText() // What I typed is a change too: undo takes it back.
        // A text that I left as it was, or empty: Undo only closes it. It does not take back an older mark.
        if (typing && changes.size == before) return
        val change = changes.removeLastOrNull() ?: return
        _canUndo.value = changes.isNotEmpty()
        // Erased strokes come back from their stored form. One that cannot be read stays out, also of the database.
        if (change.added) {
            remove(change.strokes, change.symbols, change.jumps)
            if (change.replaces.isNotEmpty()) add(emptyList(), change.replaces)
        } else {
            add(change.strokes.mapNotNull(::draw), change.symbols, change.jumps)
        }
    }

    /** Onto the pages at once, and into the database after that (in order, also when I leave the reader at once). */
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

    private fun brush(color: Int, size: Float): Brush = Brush.createWithColorIntArgb(
        // Where a highlight crosses itself, it is not darker.
        if (isHighlight(color)) StockBrushes.highlighter(SelfOverlap.DISCARD) else StockBrushes.pressurePen(),
        color,
        size,
        epsilon = 0.1f,
    )

    private fun encode(stroke: Stroke): ByteArray = ByteArrayOutputStream().also {
        stroke.inputs.encode(
            it,
        )
    }.toByteArray()

    /** A stored stroke, drawn again. Null if its data cannot be read. Then it is left out, not shown wrongly. */
    @Suppress("TooGenericExceptionCaught") // Decodes the bytes of ink. Whatever it throws, the stroke is left out.
    private fun draw(row: AnnotationStroke): Drawn? = try {
        val inputs = StrokeInputBatch.decode(ByteArrayInputStream(row.inputs))
        Drawn(row, Stroke(brush(row.color, row.size), inputs), points(inputs))
    } catch (e: Exception) {
        Diagnostics.w("Can't read a stored stroke", e)
        null
    }

    private fun points(inputs: StrokeInputBatch): List<Point> {
        val input = StrokeInput()
        return (0 until inputs.size).map { i -> inputs.populate(i, input).let { Point(it.x, it.y) } }
    }
}
