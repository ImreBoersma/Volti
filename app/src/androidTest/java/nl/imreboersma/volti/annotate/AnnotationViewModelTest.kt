package nl.imreboersma.volti.annotate

import android.app.Application
import android.database.sqlite.SQLiteFullException
import androidx.ink.brush.Brush
import androidx.ink.brush.SelfOverlap
import androidx.ink.brush.StockBrushes
import androidx.ink.strokes.MutableStrokeInputBatch
import androidx.ink.strokes.Stroke
import androidx.ink.strokes.StrokeInput
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import nl.imreboersma.volti.db.VoltiDatabase
import nl.imreboersma.volti.db.fileKey
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

/** Stamps and strokes through the ViewModel: place, erase, undo, and what reaches the database. */
@RunWith(AndroidJUnit4::class)
class AnnotationViewModelTest {
    // The colour that I pick stays only while the toolbar shows it.
    @get:Rule
    val marks = StandardMarkChoices()

    private val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as Application
    private val db = VoltiDatabase.get(app)
    private val key = "test:" + UUID.randomUUID()
    private lateinit var vm: AnnotationViewModel

    @Before
    fun open() {
        runBlocking {
            vm = withContext(
                Dispatchers.Main,
            ) { AnnotationViewModel(app, SavedStateHandle(mapOf("uri" to "file:///none.pdf", "scoreKey" to key))) }
            vm.ready.first { it }
        }
    }

    @After
    fun clean() = runBlocking {
        db.annotations().forScore(key).let { db.annotations().remove(it.map { s -> s.id }) }
        db.annotations().symbolsForScore(key).let { db.annotations().removeSymbols(it.map { s -> s.id }) }
    }

    private fun stroke(vararg points: Point): Stroke {
        val inputs = MutableStrokeInputBatch()
        points.forEachIndexed { i, p -> inputs.add(StrokeInput.create(p.x, p.y, i * 10L)) }
        return Stroke(Brush.createWithColorIntArgb(StockBrushes.pressurePen(), PenColor.Black.argb, 3f, 0.1f), inputs)
    }

    /** Until the writes behind the screen are done. */
    private suspend fun stored(strokes: Int, symbols: Int) {
        repeat(100) {
            if (db.annotations().forScore(
                    key,
                ).size == strokes && db.annotations().symbolsForScore(key).size == symbols
            ) {
                return
            }
            kotlinx.coroutines.delay(20)
        }
        assertEquals("strokes stored", strokes, db.annotations().forScore(key).size)
        assertEquals("stamps stored", symbols, db.annotations().symbolsForScore(key).size)
    }

    private suspend fun main(block: () -> Unit) = withContext(Dispatchers.Main) { block() }

    @Test
    fun aStampIsPlacedAndUndone() = runBlocking {
        main { vm.place(0, Point(100f, 200f), Symbol.Fermata) }
        assertEquals("the fermata on the page", listOf("Fermata"), vm.symbols.value[0]?.map { it.symbol })
        stored(strokes = 0, symbols = 1)
        main { vm.undo() }
        assertTrue("the stamp gone after undo", vm.symbols.value[0].isNullOrEmpty())
        stored(strokes = 0, symbols = 0)
    }

    @Test
    fun oneEraseTakesStrokesAndStampsAndOneUndoBringsThemBack() = runBlocking {
        main {
            vm.finished(0, stroke(Point(90f, 200f), Point(110f, 200f)))
            vm.place(0, Point(100f, 210f), Symbol.MF)
            vm.place(1, Point(100f, 200f), Symbol.Breath) // Another page: untouched by an erase on page 0.
            vm.eraser.start()
            vm.eraser.at(0, Point(100f, 205f))
            vm.eraser.end()
        }
        assertTrue("the stroke erased", vm.strokes.value[0].isNullOrEmpty())
        assertTrue("the stamp erased", vm.symbols.value[0].isNullOrEmpty())
        assertEquals("the stamp on the other page untouched", 1, vm.symbols.value[1]?.size)
        stored(strokes = 0, symbols = 1)
        main { vm.undo() }
        assertEquals("the stroke back after undo", 1, vm.strokes.value[0]?.size)
        assertEquals("the stamp back after undo", listOf("MF"), vm.symbols.value[0]?.map { it.symbol })
        stored(strokes = 1, symbols = 2)
    }

    /**
     * A highlight is wide, so the rubber takes it from its edge, where it would miss a pen line. Opened again (a new
     * version of a Drive score keeps its key), it is still a yellow highlight, not a pen line.
     */
    @Test
    fun aHighlightIsKeptAsAHighlightAndRubbedOutFromItsEdge() = runBlocking {
        val line = arrayOf(Point(90f, 200f), Point(110f, 200f))
        main {
            vm.pick(Tool.Highlighter)
            vm.finished(0, Stroke(vm.brush(stylus = true), stroke(*line).inputs))
            vm.pick(Tool.Pen)
            vm.finished(1, Stroke(vm.brush(stylus = true), stroke(*line).inputs))
        }
        stored(strokes = 2, symbols = 0)
        val again = withContext(Dispatchers.Main) {
            AnnotationViewModel(app, SavedStateHandle(mapOf("uri" to "file:///none.pdf", "scoreKey" to key)))
        }
        again.ready.first { it }
        val highlight = again.strokes.value[0]!!.single().stroke.brush
        assertEquals("still yellow", HIGHLIGHT, highlight.colorIntArgb)
        assertEquals("still the highlighter", StockBrushes.highlighter(SelfOverlap.DISCARD), highlight.family)
        main {
            again.eraser.start()
            again.eraser.at(0, Point(100f, 218f))
            again.eraser.at(1, Point(100f, 218f))
            again.eraser.end()
        }
        assertTrue("the highlight rubbed out from its edge", again.strokes.value[0].isNullOrEmpty())
        assertEquals("the pen line as far away stays", 1, again.strokes.value[1]?.size)
        main { again.undo() }
        assertEquals("undo brings the highlight back", HIGHLIGHT, again.strokes.value[0]?.single()?.row?.color)
        again.viewModelScope.cancel()
    }

    /** A Drive score in an ensemble that I opened at version 1, then at version 2. */
    private suspend fun changedDriveScore(fileId: String): Long = driveScore(fileId).also {
        db.files().opened(it, fileId, "2".repeat(32))
    }

    /** A Drive score in an ensemble, at version 2 on the device, that I opened at version 1. */
    private suspend fun driveScore(fileId: String): Long {
        val ensemble = db.ensembles().add(
            nl.imreboersma.volti.db.Ensemble(
                name = "Test",
                instrument = "Horn",
                folderId = "f" + UUID.randomUUID().toString().take(12),
            ),
        )
        val v1 = "1".repeat(32)
        val v2 = "2".repeat(32)
        db.files().save(
            listOf(
                nl.imreboersma.volti.db.EnsembleFile(
                    ensemble,
                    fileId,
                    null,
                    "a.pdf",
                    emptyList(),
                    v2,
                    1,
                    localMd5 = v2,
                ),
            ),
        )
        db.files().opened(ensemble, fileId, v1)
        return ensemble
    }

    private suspend fun openDrive(fileId: String): AnnotationViewModel {
        val vm = withContext(
            Dispatchers.Main,
        ) {
            AnnotationViewModel(
                app,
                SavedStateHandle(mapOf("uri" to "file:///none.pdf", "scoreKey" to fileKey(fileId))),
            )
        }
        vm.ready.first { it }
        repeat(50) {
            if (vm.change.value != null) return vm
            kotlinx.coroutines.delay(20)
        }
        return vm
    }

    @Test
    fun theNextScoreStartsWithTheColourUsedLast() = runBlocking<Unit> {
        val was = PenColorStore(app).last()
        val first = openDrive("file" + UUID.randomUUID().toString().take(8))
        try {
            main { first.pickColor(PenColor.Green) }
            withTimeout(2_000) { while (PenColorStore(app).last() != PenColor.Green) kotlinx.coroutines.delay(20) }
            val next = openDrive("file" + UUID.randomUUID().toString().take(8))
            withTimeout(2_000) { next.color.first { it == PenColor.Green } }
        } finally {
            PenColorStore(app).keep(was) // As it was: on a device I play from, my own pen.
            // Stored before the next test: a slow write of green must not land after it.
            withTimeout(2_000) { while (PenColorStore(app).last() != was) kotlinx.coroutines.delay(20) }
        }
    }

    @Test
    fun aMarkMadeRightBeforeLeavingTheReaderIsKept() = runBlocking {
        val fileId = "file" + UUID.randomUUID().toString().take(8)
        val vm = openDrive(fileId)
        // The queue is held, so the mark's write surely still waits when the reader goes.
        val gate = CompletableDeferred<Unit>()
        MarkWrites.write { gate.await() }
        try {
            try {
                main { vm.place(0, Point(100f, 100f), Symbol.entries.first()) }
                main { vm.viewModelScope.cancel() } // I leave the reader, and its scope goes.
            } finally {
                gate.complete(Unit) // Also when this fails. Held, every later write and flush would wait for ever.
            }
            MarkWrites.flush()
            assertEquals(
                "the mark saved after I left the reader",
                1,
                db.annotations().symbolsForScore(fileKey(fileId)).size,
            )
        } finally {
            MarkWrites.flush() // Also after a failure: a mark still on its way would land after the clean-up.
            db.annotations().removeScore(fileKey(fileId))
        }
    }

    @Test
    fun aMarkAndItsUndoLandInOrder() = runBlocking {
        val fileId = "file" + UUID.randomUUID().toString().take(8)
        val vm = openDrive(fileId)
        val gate = CompletableDeferred<Unit>()
        MarkWrites.write { gate.await() } // Both wait behind this, then go in the order they were made.
        try {
            try {
                main {
                    vm.place(0, Point(100f, 100f), Symbol.entries.first())
                    vm.undo()
                }
            } finally {
                gate.complete(Unit) // Also when this fails. Held, every later write and flush would wait for ever.
            }
            MarkWrites.flush()
            assertTrue("the mark and its undo cancel out", db.annotations().symbolsForScore(fileKey(fileId)).isEmpty())
        } finally {
            MarkWrites.flush() // Also after a failure: a mark still on its way would land after the clean-up.
            db.annotations().removeScore(fileKey(fileId))
        }
    }

    /** Dragged per page, kept for the next time. An imported file keeps those it had, not the ones on its way in. */
    @Test
    fun theLineOfAHalfTurnIsKeptPerPage() = runBlocking {
        val imported = "local:" + UUID.randomUUID()
        main {
            vm.setSplit(2, 3, 0.3f)
            vm.setSplit(5, 6, 0.4f)
        }
        MarkWrites.flush()
        try {
            val again = withContext(Dispatchers.Main) {
                AnnotationViewModel(app, SavedStateHandle(mapOf("uri" to "file:///none.pdf", "scoreKey" to key)))
            }
            again.ready.first { it }
            assertEquals("kept for its pages", mapOf((2 to 3) to 0.3f, (5 to 6) to 0.4f), again.splits.value)
            withContext(Dispatchers.Main) { again.viewModelScope.cancel() }
            db.annotations().setSplit(AnnotationSplit(imported, 2, 3, 0.7f))
            db.annotations().setSplit(AnnotationSplit(imported, 3, 4, 0.6f))
            db.annotations().moveScore(key, imported)
            assertEquals(
                "its own line where both had one, and the one it didn't have",
                listOf(2 to 0.7f, 3 to 0.6f, 5 to 0.4f),
                db.annotations().splitsForScore(imported).map { it.page to it.y }.sortedBy { it.first },
            )
            assertTrue("none left behind", db.annotations().splitsForScore(key).isEmpty())
        } finally {
            db.annotations().removeScore(key)
            db.annotations().removeScore(imported)
        }
    }

    @Test
    fun aMarkThatCantBeSavedIsSaidUntilOneIsAgain() = runBlocking {
        MarkWrites.write { throw SQLiteFullException("the tablet is full") }
        MarkWrites.flush()
        assertEquals("a full tablet said", MarkProblem.Full, MarkWrites.problem.value)
        MarkWrites.write { }
        MarkWrites.flush()
        assertEquals("said no more once a mark saves", null, MarkWrites.problem.value)
    }

    private fun texts(on: AnnotationViewModel = vm) = on.symbols.value[0].orEmpty().filter { it.isText }

    /** A text: typed, changed, moved, emptied and rubbed out. One undo reverses each. */
    @Test
    fun aTextIsTypedChangedMovedAndUndone() = runBlocking {
        main {
            vm.pick(Tool.Text)
            vm.texts.tapText(0, Point(100f, 200f), null)
            vm.texts.type("2x")
            vm.texts.placeText()
        }
        assertEquals("typed", listOf("2x"), texts().map { it.text })
        val typed = texts().single()
        assertEquals("a tap on its letters finds it", typed, vm.texts.textAt(0, Point(110f, 205f)))
        main {
            vm.texts.tapText(0, Point(110f, 205f), typed)
            assertEquals("open to change it", typed, vm.editing.value?.was)
            vm.texts.type("3x")
            vm.texts.tapText(0, Point(500f, 500f), null) // A tap somewhere else places it.
        }
        assertEquals("changed, still one", listOf("3x"), texts().map { it.text })
        assertEquals("the tap placed it and opened nothing new", null, vm.editing.value)
        main { vm.undo() }
        assertEquals("undo: as it was", listOf("2x"), texts().map { it.text })
        main { vm.texts.moveText(texts().single(), Point(300f, 400f)) }
        assertEquals("moved", listOf(300f to 400f), texts().map { it.x to it.y })
        main { vm.undo() }
        assertEquals("undo: back", listOf(100f to 200f), texts().map { it.x to it.y })
        main {
            vm.texts.tapText(0, Point(100f, 200f), texts().single())
            vm.texts.type(" ")
            vm.texts.placeText()
        }
        assertTrue("emptied: gone", texts().isEmpty())
        main { vm.undo() }
        assertEquals("undo: back", listOf("2x"), texts().map { it.text })
        main {
            vm.eraser.start()
            vm.eraser.at(0, Point(130f, 200f))
            vm.eraser.end()
        }
        assertTrue("rubbed out", texts().isEmpty())
        main { vm.undo() }
        MarkWrites.flush() // Every write in order: the rows pass through one text more than once on the way.
        assertEquals("stored as typed", listOf("2x"), db.annotations().symbolsForScore(key).map { it.text })
    }

    /** Undo while a text is open and unchanged only closes it. The rubber places the open text first. */
    @Test
    fun undoAndTheRubberWhileITypeKeepMyOtherMarks() = runBlocking {
        main {
            vm.place(0, Point(500f, 500f), Symbol.Fermata)
            vm.pick(Tool.Text)
            vm.texts.tapText(0, Point(100f, 200f), null)
            vm.undo()
        }
        assertEquals("the fermata stays", listOf("Fermata"), vm.symbols.value[0]?.map { it.symbol })
        assertEquals("the field closed", null, vm.editing.value)
        main {
            vm.texts.tapText(0, Point(100f, 200f), null)
            vm.texts.type("2x")
            vm.eraser.start()
            vm.eraser.at(0, Point(110f, 200f))
            vm.eraser.end()
            vm.undo()
        }
        assertEquals("the text, back once", listOf("2x"), texts().map { it.text })
        main { vm.undo() }
        assertTrue("undo again: the text I typed goes", texts().isEmpty())
    }

    /** M15's "Done when": "2x" typed above a bar and an entry highlighted stay in place on a new version of the part. */
    @Test
    fun aTextAndAHighlightStayOnANewVersion() = runBlocking {
        val fileId = "file" + UUID.randomUUID().toString().take(8)
        val ensemble = driveScore(fileId)
        try {
            val first = openDrive(fileId)
            main {
                first.pick(Tool.Text)
                first.texts.tapText(0, Point(120f, 80f), null)
                first.texts.type("2x")
                first.pick(Tool.Highlighter) // Places the text.
                first.finished(
                    0,
                    Stroke(first.brush(stylus = true), stroke(Point(90f, 300f), Point(160f, 300f)).inputs),
                )
            }
            MarkWrites.flush()
            first.viewModelScope.cancel()
            db.files().opened(ensemble, fileId, "2".repeat(32)) // The new version comes.
            val next = openDrive(fileId)
            assertTrue("this is the new version", next.change.value is ScoreChange.Changed)
            assertEquals(
                "the text in place",
                listOf(Triple("2x", 120f, 80f)),
                texts(next).map { Triple(it.text, it.x, it.y) },
            )
            assertEquals("the highlight", HIGHLIGHT, next.strokes.value[0]?.single()?.row?.color)
            next.viewModelScope.cancel()
        } finally {
            db.annotations().removeScore(fileKey(fileId))
            db.ensembles().remove(db.ensembles().get(ensemble)!!)
        }
    }

    @Test
    fun aChangedScoreWithMyMarksSaysSo() = runBlocking {
        val fileId = "file" + UUID.randomUUID().toString().take(8)
        val ensemble = changedDriveScore(fileId)
        db.annotations().addSymbols(listOf(AnnotationSymbol("s-$fileId", fileKey(fileId), 0, "Fermata", 1f, 1f, 0)))
        try {
            val vm = openDrive(fileId)
            assertTrue("my marks on a changed part said", vm.change.value is ScoreChange.Changed)
            main { vm.notice.marksChecked() }
            repeat(50) {
                if (db.files().previousOf(fileId) == null) return@repeat
                kotlinx.coroutines.delay(20)
            }
            assertEquals("the previous version let go once I checked my marks", null, db.files().previousOf(fileId))
        } finally {
            db.annotations().removeSymbols(listOf("s-$fileId"))
            db.ensembles().remove(db.ensembles().get(ensemble)!!)
        }
    }

    @Test
    fun aChangedScoreWithoutMarksSaysNothingAndLetsThePreviousGo() = runBlocking {
        val fileId = "file" + UUID.randomUUID().toString().take(8)
        val ensemble = changedDriveScore(fileId)
        try {
            val vm = openDrive(fileId)
            assertEquals("a changed part without marks says nothing", null, vm.change.value)
            assertEquals("the previous version let go", null, db.files().previousOf(fileId))
        } finally {
            db.ensembles().remove(db.ensembles().get(ensemble)!!)
        }
    }

    @Test
    fun thePreviousVersionIsToLookAtOnly() = runBlocking {
        val previous = withContext(Dispatchers.Main) {
            AnnotationViewModel(
                app,
                SavedStateHandle(mapOf("uri" to "file:///none.pdf", "scoreKey" to key, "previous" to true)),
            )
        }
        repeat(50) {
            if (previous.change.value != null) return@repeat
            kotlinx.coroutines.delay(20)
        }
        assertEquals("the previous version shown", ScoreChange.ShowingPrevious, previous.change.value)
        assertEquals("no pen on the old layout", false, previous.ready.value)
    }
}
