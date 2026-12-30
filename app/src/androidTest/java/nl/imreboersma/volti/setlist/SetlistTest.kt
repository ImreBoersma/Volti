package nl.imreboersma.volti.setlist

import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import nl.imreboersma.volti.SetlistPieces
import nl.imreboersma.volti.VoltiApp
import nl.imreboersma.volti.db.Ensemble
import nl.imreboersma.volti.db.EnsembleFile
import nl.imreboersma.volti.db.VoltiDatabase
import nl.imreboersma.volti.ui.tapBesideTheDialogue
import nl.imreboersma.volti.ui.theme.VoltiTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class SetlistTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    private fun file(ensembleId: Long, id: String) =
        EnsembleFile(ensembleId, id, null, "$id.pdf", emptyList(), "0".repeat(32), 1, mine = true)

    @Test
    fun piecesKeepTheirOrderAndAGoneFileShowsAsGone() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, VoltiDatabase::class.java).build()
        try {
            val ensemble = db.ensembles().add(Ensemble(name = "E", instrument = "Horn", folderId = "folderAAAAAA"))
            db.files().save(listOf(file(ensemble, "a"), file(ensemble, "b")))
            val setlist = db.setlists().add(Setlist(ensembleId = ensemble, name = "Concert", createdAt = 1))
            db.setlists().setPieces(setlist, listOf("b", "gone", "a").map { PieceKey(ensemble, it) })
            val pieces = db.setlists().pieces(setlist).first()
            assertEquals(
                "the pieces in the order I set, the gone one too",
                listOf("b", "gone", "a"),
                pieces.map { it.fileId },
            )
            assertEquals("the first piece, its file", "b.pdf", pieces[0].file?.name)
            assertNull("the gone piece has no file", pieces[1].file)
            db.removeEnsemble(db.ensembles().get(ensemble)!!) // The setlist stays, its Drive pieces too. Gone for now.
            val kept = db.setlists().observe(setlist).first()!!
            assertEquals("the setlist kept, without an ensemble", null, kept.ensembleId)
            assertEquals("every piece kept in its place", listOf("b", "gone", "a"), db.setlists().fileIds(setlist))
            assertEquals(
                "all its pieces gone for now",
                listOf(null, null, null),
                db.setlists().pieces(setlist).first().map { it.file },
            )

            // I add the folder again and it syncs. They are its pieces again, in their places.
            val again = db.ensembles().add(Ensemble(name = "E", instrument = "Horn", folderId = "folderAAAAAA"))
            db.files().replace(again) { listOf(file(again, "a"), file(again, "b")) }
            assertEquals(
                "the pieces back in their places",
                listOf("b.pdf", null, "a.pdf"),
                db.setlists().pieces(setlist).first().map { it.file?.name },
            )
            assertEquals(
                "the pieces in the ensemble added again",
                listOf(again, again),
                db.setlists().keys(setlist).filter { it.fileId != "gone" }.map { it.ensembleId },
            )
        } finally {
            db.close()
        }
    }

    @Test
    fun reorderingOnlyReordersAndQuickChangesDontUndoEachOther() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, VoltiDatabase::class.java).build()
        try {
            val ensemble = db.ensembles().add(Ensemble(name = "E", instrument = "Horn", folderId = "folderAAAAAA"))
            val setlist = db.setlists().add(Setlist(ensembleId = ensemble, name = "Concert", createdAt = 1))
            val dao = db.setlists()
            dao.addPieces(setlist, listOf("a", "b").map { PieceKey(ensemble, it) })
            dao.addPieces(setlist, listOf("c").map { PieceKey(ensemble, it) })
            dao.removePiece(setlist, PieceKey(ensemble, "a"))
            dao.removePiece(setlist, PieceKey(ensemble, "b")) // Right after, from what is stored, so "a" stays gone.
            assertEquals("both removed, from what is stored", listOf("c"), dao.fileIds(setlist))
            dao.addPieces(setlist, listOf("d", "e").map { PieceKey(ensemble, it) })
            dao.reorder(
                setlist,
                listOf("e", "a", "c").map {
                    PieceKey(ensemble, it)
                },
            ) // An old order. It does not restore "a", and it does not drop "d".
            assertEquals(
                "an old order brings nothing back and drops nothing",
                listOf("e", "c", "d"),
                dao.fileIds(setlist),
            )
        } finally {
            db.close()
        }
    }

    /** A piece from a shared setlist that I have no part for keeps its name and its place, until I pick my part. */
    @Test
    fun aPieceThatIsOnlyANameKeepsItsPlaceUntilIPickMyPart() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, VoltiDatabase::class.java).build()
        try {
            val ensemble = db.ensembles().add(Ensemble(name = "E", instrument = "Horn", folderId = "folderAAAAAA"))
            db.files().save(listOf(file(ensemble, "a"), file(ensemble, "b"), file(ensemble, "mine")))
            val named = titleKey()
            val name = SharedPiece("Harbour Lights", "Ana Ruiz")
            val dao = db.setlists()
            val setlist = dao.addWithPieces(
                Setlist(ensembleId = ensemble, name = "Shared", createdAt = 1),
                listOf(
                    SetlistEntry(0, ensemble, "a", 0),
                    SetlistEntry(0, named.ensembleId, named.fileId, 0, name),
                    SetlistEntry(0, ensemble, "b", 0),
                ),
            )
            dao.addPieces(setlist, listOf(PieceKey(ensemble, "mine")))
            dao.reorder(setlist, listOf("b", "a").map { PieceKey(ensemble, it) } + named)
            val pieces = dao.pieces(setlist).first()
            assertEquals("in my order", listOf("b", "a", named.fileId, "mine"), pieces.map { it.fileId })
            assertEquals("still its name, with no file", name to null, pieces[2].name to pieces[2].file)

            dao.pickPart(setlist, named, PieceKey(ensemble, "mine"))
            assertEquals("my part in its place, once", listOf("b", "a", "mine"), dao.fileIds(setlist))
            assertEquals("no name left", emptyList<SetlistEntry>(), dao.named(setlist))
        } finally {
            db.close()
        }
    }

    /** The piece says that I can pick my part, and the part I pick takes its place. */
    @Test
    fun iPickMyPartForAPieceThatIsOnlyAName() {
        val db = VoltiDatabase.get(context)
        val named = titleKey()
        val setlist = runBlocking {
            val ensemble = db.ensembles().add(
                Ensemble(
                    name = "Setlist test",
                    instrument = "Horn",
                    folderId = "f" + UUID.randomUUID().toString().take(12),
                ),
            )
            val harbour = file(ensemble, "harbour").copy(name = "Ana Ruiz - Harbour Lights - Horn 1.pdf")
            db.files().save(listOf(file(ensemble, "one"), harbour))
            db.setlists().addWithPieces(
                Setlist(ensembleId = ensemble, name = "Concert", createdAt = 1),
                listOf(
                    SetlistEntry(0, ensemble, "one", 0),
                    SetlistEntry(0, named.ensembleId, named.fileId, 0, SharedPiece("harbour lights")),
                ),
            )
        }
        compose.setContent {
            nav = rememberNavController()
            VoltiTheme { VoltiApp(nav) }
        }
        compose.runOnUiThread { nav.navigate(SetlistPieces(setlist)) }
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Pick your part").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Pick your part").performClick() // A tap on the piece.
        compose.onNodeWithText("Ana Ruiz - Harbour Lights - Horn 1").performClick()
        compose.waitUntil(10_000) { runBlocking { db.setlists().fileIds(setlist).last() != named.fileId } }
        val stored = runBlocking { db.setlists().fileIds(setlist) }
        assertEquals("my part in the place of the name", listOf("one", "harbour"), stored)
    }

    @Test
    fun anImportedPartLeavesItsSetlistsWithItsEnsemble() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, VoltiDatabase::class.java).build()
        try {
            val ensemble = db.ensembles().add(Ensemble(name = "E", instrument = "Horn"))
            db.files().save(listOf(file(ensemble, "drive"), file(ensemble, "imported").copy(imported = true)))
            val setlist = db.setlists().add(Setlist(ensembleId = ensemble, name = "Concert", createdAt = 1))
            db.setlists().setPieces(setlist, listOf("drive", "imported").map { PieceKey(ensemble, it) })
            db.removeEnsemble(db.ensembles().get(ensemble)!!)
            assertEquals(
                "only the piece from Drive kept",
                listOf("drive"),
                db.setlists().fileIds(setlist),
            ) // It cannot come back. One from Drive can.
        } finally {
            db.close()
        }
    }

    @Test
    fun aSetlistHoldsPartsFromTwoEnsemblesAndShowsInBoth() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, VoltiDatabase::class.java).build()
        try {
            val harmonie = db.ensembles().add(
                Ensemble(name = "Harmonie", instrument = "Horn", folderId = "folderAAAAAA"),
            )
            val bigBand = db.ensembles().add(
                Ensemble(name = "Big Band", instrument = "Horn", folderId = "folderBBBBBB"),
            )
            // The same Drive file in both: two pieces, one per ensemble.
            db.files().save(listOf(file(harmonie, "x"), file(bigBand, "x"), file(bigBand, "y")))
            val setlist = db.setlists().add(Setlist(ensembleId = harmonie, name = "Together", createdAt = 1))
            db.setlists().setPieces(
                setlist,
                listOf(PieceKey(harmonie, "x"), PieceKey(bigBand, "y"), PieceKey(bigBand, "x")),
            )
            val pieces = db.setlists().pieces(setlist).first()
            assertEquals(
                "each piece shows its own ensemble",
                listOf("Harmonie", "Big Band", "Big Band"),
                pieces.map { it.ensembleName },
            )
            assertEquals(
                "the second ensemble's pieces, its files",
                listOf(bigBand, bigBand),
                pieces.drop(1).map { it.file?.ensembleId },
            )
            assertEquals(
                "in the ensemble it was made in",
                listOf(setlist),
                db.setlists().forEnsemble(harmonie).first().map { it.id },
            ) // Made there,
            // and holds its parts.
            assertEquals(
                "in the ensemble it holds parts from",
                listOf(setlist),
                db.setlists().forEnsemble(bigBand).first().map { it.id },
            )
            assertEquals("once among all setlists", listOf(setlist), db.setlists().all().first().map { it.id })
        } finally {
            db.close()
        }
    }

    private lateinit var nav: NavHostController

    @After
    fun clean() = runBlocking {
        val db = VoltiDatabase.get(context)
        db.ensembles().all().first().filter { it.name == "Setlist test" }.forEach { ensemble ->
            // Setlists outlive their ensemble now. The setlists of this test go with it.
            db.setlists().forEnsemble(ensemble.id).first().forEach { db.setlists().remove(it.id) }
            db.ensembles().remove(ensemble)
        }
    }

    @Test
    fun aDragAfterAddingInTwoRoundsKeepsEveryPiece() {
        val db = VoltiDatabase.get(context)
        val setlist = runBlocking {
            val ensemble = db.ensembles().add(
                Ensemble(
                    name = "Setlist test",
                    instrument = "Horn",
                    folderId = "f" + UUID.randomUUID().toString().take(12),
                ),
            )
            db.files().save(listOf("one", "two", "three").map { file(ensemble, it) })
            db.setlists().add(
                Setlist(ensembleId = ensemble, name = "Concert", createdAt = 1),
            ).also { db.setlists().addPieces(it, listOf("one").map { PieceKey(ensemble, it) }) }
        }
        compose.setContent {
            nav = rememberNavController()
            VoltiTheme { VoltiApp(nav) } // As MainActivity shows it.
        }
        compose.runOnUiThread { nav.navigate(SetlistPieces(setlist)) }
        compose.waitUntil(10_000) { compose.onAllNodesWithText("one").fetchSemanticsNodes().isNotEmpty() }
        runBlocking {
            db.setlists().addPieces(
                setlist,
                listOf("two", "three").map { PieceKey(db.setlists().keys(setlist).first().ensembleId, it) },
            )
        } // A second round, while the screen shows.
        compose.waitUntil(10_000) { compose.onAllNodesWithText("three").fetchSemanticsNodes().isNotEmpty() }
        compose.onAllNodesWithContentDescription("Drag to move")[0].performTouchInput {
            swipe(center, center.copy(y = center.y + 80.dp.toPx()), durationMillis = 600)
        }
        compose.waitForIdle()
        val order = runBlocking {
            var stored = emptyList<String>()
            repeat(50) {
                stored = db.setlists().fileIds(setlist)
                if (stored.firstOrNull() == "two") return@runBlocking stored
                kotlinx.coroutines.delay(20)
            }
            stored
        }
        assertEquals("the dragged piece one down, none lost", listOf("two", "one", "three"), order)
    }

    @Test
    fun draggingAPieceDownTwoPlacesStoresTheNewOrder() {
        val db = VoltiDatabase.get(context)
        val setlist = runBlocking {
            val ensemble = db.ensembles().add(
                Ensemble(
                    name = "Setlist test",
                    instrument = "Horn",
                    folderId = "f" + UUID.randomUUID().toString().take(12),
                ),
            )
            db.files().save(listOf("one", "two", "three", "four").map { file(ensemble, it) })
            db.setlists().add(Setlist(ensembleId = ensemble, name = "Concert", createdAt = 1)).also {
                db.setlists().setPieces(it, listOf("one", "two", "three", "four").map { PieceKey(ensemble, it) })
            }
        }
        compose.setContent {
            nav = rememberNavController()
            VoltiTheme { VoltiApp(nav) } // As MainActivity shows it.
        }
        compose.runOnUiThread { nav.navigate(SetlistPieces(setlist)) }
        compose.waitUntil(10_000) { compose.onAllNodesWithText("one").fetchSemanticsNodes().isNotEmpty() }
        // The handle of the first piece, dragged down a little more than two rows (a row is 64 dp).
        compose.onAllNodesWithContentDescription("Drag to move")[0].performTouchInput {
            swipe(center, center.copy(y = center.y + 140.dp.toPx()), durationMillis = 600)
        }
        compose.waitForIdle()
        val order = runBlocking {
            var stored = emptyList<String>()
            repeat(50) {
                stored = db.setlists().pieces(setlist).first().map { it.fileId }
                if (stored.first() != "one") return@runBlocking stored
                kotlinx.coroutines.delay(20)
            }
            stored
        }
        assertEquals("the first piece moved down two places", listOf("two", "three", "one", "four"), order)
    }

    /** Dropped, the piece stays where I put it. It does not jump back for a moment before Volti stores the order. */
    @Test
    fun aDroppedPieceDoesntJumpBack() {
        val db = VoltiDatabase.get(context)
        val setlist = runBlocking {
            val ensemble = db.ensembles().add(
                Ensemble(
                    name = "Setlist test",
                    instrument = "Horn",
                    folderId = "f" + UUID.randomUUID().toString().take(12),
                ),
            )
            db.files().save(listOf("one", "two", "three").map { file(ensemble, it) })
            db.setlists().add(Setlist(ensembleId = ensemble, name = "Concert", createdAt = 1)).also {
                db.setlists().setPieces(it, listOf("one", "two", "three").map { PieceKey(ensemble, it) })
            }
        }
        compose.setContent {
            nav = rememberNavController()
            VoltiTheme { VoltiApp(nav) } // As MainActivity shows it.
        }
        compose.runOnUiThread { nav.navigate(SetlistPieces(setlist)) }
        compose.waitUntil(10_000) { compose.onAllNodesWithText("one").fetchSemanticsNodes().isNotEmpty() }
        fun top(name: String) = compose.onAllNodesWithText(name).fetchSemanticsNodes().single().boundsInRoot.top
        // A slow storage. It stores the new order only after a while, as on a busy tablet.
        val busy = Thread { db.runInTransaction { Thread.sleep(BUSY_MS) } }.apply { start() }
        val handle = compose.onAllNodesWithContentDescription("Drag to move")[0]
        handle.performTouchInput {
            down(center)
            moveBy(Offset(0f, 80.dp.toPx()), delayMillis = 300)
        }
        compose.waitForIdle() // Frames while my finger is still down, as on the stand.
        handle.performTouchInput { up() }
        compose.waitForIdle()
        assertTrue("the storage is still busy", busy.isAlive)
        assertTrue("one stays below two", top("one") > top("two"))
        busy.join()
    }

    /** Moved down and up again before Volti stored the first move. It ends where I left it, on screen and stored. */
    @Test
    fun twoQuickDragsEndWhereILeftThePiece() {
        val db = VoltiDatabase.get(context)
        val setlist = runBlocking {
            val ensemble = db.ensembles().add(
                Ensemble(
                    name = "Setlist test",
                    instrument = "Horn",
                    folderId = "f" + UUID.randomUUID().toString().take(12),
                ),
            )
            db.files().save(listOf("one", "two", "three").map { file(ensemble, it) })
            db.setlists().add(Setlist(ensembleId = ensemble, name = "Concert", createdAt = 1)).also {
                db.setlists().setPieces(it, listOf("one", "two", "three").map { PieceKey(ensemble, it) })
            }
        }
        compose.setContent {
            nav = rememberNavController()
            VoltiTheme { VoltiApp(nav) } // As MainActivity shows it.
        }
        compose.runOnUiThread { nav.navigate(SetlistPieces(setlist)) }
        compose.waitUntil(10_000) { compose.onAllNodesWithText("one").fetchSemanticsNodes().isNotEmpty() }
        fun top(name: String) = compose.onAllNodesWithText(name).fetchSemanticsNodes().single().boundsInRoot.top
        fun drag(handle: Int, dp: Int) {
            val node = compose.onAllNodesWithContentDescription("Drag to move")[handle]
            node.performTouchInput {
                down(center)
                moveBy(Offset(0f, dp.dp.toPx()), delayMillis = 300)
            }
            compose.waitForIdle() // Frames while my finger is still down.
            node.performTouchInput { up() }
            compose.waitForIdle()
        }
        val busy = Thread { db.runInTransaction { Thread.sleep(BUSY_MS) } }.apply { start() }
        drag(0, 80) // One down: two, one, three.
        drag(1, -80) // And back up: one, two, three.
        busy.join()
        val stored = runBlocking {
            kotlinx.coroutines.delay(500) // Time for the two writes to complete.
            db.setlists().fileIds(setlist)
        }
        assertEquals("stored where I left it", listOf("one", "two", "three"), stored)
        compose.waitForIdle()
        assertTrue("shown where I left it", top("one") < top("two"))
    }

    /** Made in one ensemble, a setlist takes a part from another; the library shows it too. */
    @Test
    fun aPartFromAnotherEnsembleIsAddedAndTheLibraryShowsTheSetlist() {
        val db = VoltiDatabase.get(context)
        val setlist = runBlocking {
            val here = db.ensembles().add(
                Ensemble(
                    name = "Setlist test",
                    instrument = "Horn",
                    folderId = "f" + UUID.randomUUID().toString().take(12),
                ),
            )
            val there = db.ensembles().add(
                Ensemble(
                    name = "Setlist test",
                    instrument = "Trumpet",
                    folderId = "f" + UUID.randomUUID().toString().take(12),
                ),
            )
            db.files().save(listOf(file(here, "Ouverture"), file(there, "Bigband-solo")))
            db.setlists().add(Setlist(ensembleId = here, name = "Together", createdAt = System.currentTimeMillis()))
        }
        compose.setContent {
            nav = rememberNavController()
            VoltiTheme { VoltiApp(nav) }
        }
        compose.runOnUiThread { nav.navigate(SetlistPieces(setlist)) }
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Add pieces").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Add pieces").performClick()
        // Find it by its name. On a device with ensembles of its own, it can be far down the list.
        compose.onNode(hasSetTextAction()).performTextInput("Bigband")
        compose.waitForIdle() // The dialogue knows that I typed: a tap beside it does not close it.
        tapBesideTheDialogue()
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Bigband-solo").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Bigband-solo").performClick()
        compose.onNodeWithText("Add 1").performClick()
        compose.waitUntil(10_000) { runBlocking { db.setlists().fileIds(setlist) } == listOf("Bigband-solo") }

        compose.runOnUiThread { nav.popBackStack(nav.graph.startDestinationId, inclusive = false) } // The library.
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Together").fetchSemanticsNodes().isNotEmpty() }
    }

    private companion object {
        /** Longer than the drag, so the drop comes while the storage is still busy. */
        const val BUSY_MS = 1_500L
    }
}
