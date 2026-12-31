package nl.imreboersma.volti.db

import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import nl.imreboersma.volti.annotate.LineBorders
import nl.imreboersma.volti.setlist.PieceKey
import nl.imreboersma.volti.setlist.Setlist
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The database version the app is at now: every migration test ends there. */
private const val LATEST = 18

@RunWith(AndroidJUnit4::class)
class EnsembleFileDaoTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val db = Room.inMemoryDatabaseBuilder(context, VoltiDatabase::class.java).build()
    private val files = db.files()

    @get:Rule
    val migrations = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), VoltiDatabase::class.java)

    @After
    fun close() = db.close()

    private val v1 = "1".repeat(32)
    private val v2 = "2".repeat(32)

    private suspend fun ensemble() = db.ensembles().add(
        Ensemble(name = "Harmonie", instrument = "Horn", folderId = "folderAAAAAA"),
    )

    private fun file(
        ensembleId: Long,
        id: String,
        local: String? = null,
        seen: String? = null,
        removed: Boolean = false,
    ) = EnsembleFile(ensembleId, id, null, "$id.pdf", listOf("Hoorn", "Oud"), v1, 100, local, seen, removed)

    @Test
    fun replaceDropsTheRowsTheUpdateLeavesOut() = runBlocking {
        val id = ensemble()
        files.save(listOf(file(id, "a"), file(id, "b")))
        files.replace(id) { old -> old.filter { it.fileId == "a" } }
        val shown = files.shown(id).first()
        assertEquals("only the file the update kept", listOf("a"), shown.map { it.fileId })
        assertEquals("its folders, read back", listOf("Hoorn", "Oud"), shown.single().folders)
    }

    /** Rename in a setlist starts from the pieces of my name, so a save there keeps the arranger. */
    @Test
    fun aPieceInASetlistHasThePiecesOfMyName() = runBlocking {
        val id = ensemble()
        files.save(listOf(file(id, "a")))
        val parts = NameParts("Farandole", "Bizet", "Smith", "Hoorn 1")
        files.rename("a", "Bizet - Farandole - Hoorn 1", parts)
        val setlist = db.setlists().add(Setlist(ensembleId = id, name = "Concert", createdAt = 1))
        db.setlists().addPieces(setlist, listOf(PieceKey(id, "a")))
        assertEquals(parts, db.setlists().pieces(setlist).first().single().file?.parts)
    }

    @Test
    fun openingRecordsTheVersionISaw() = runBlocking {
        val id = ensemble()
        files.save(listOf(file(id, "a", local = v1)))
        files.opened(id, "a", v1)
        assertEquals("the version I opened, remembered as seen", v1, files.all(id).single().seenMd5)
    }

    @Test
    fun aDownloadCountsOnlyForTheVersionItWasFor() = runBlocking {
        val id = ensemble()
        files.save(listOf(file(id, "a")))
        files.downloaded(id, "a", v2) // Drive replaced this version after that, so it is ignored.
        assertEquals("a download of an old version doesn't count", null, files.all(id).single().localMd5)
        files.downloaded(id, "a", v1)
        assertEquals("the download of the current version counts", v1, files.all(id).single().localMd5)
    }

    @Test
    fun versionsInUseIncludeTheOnesISawAndRemovedFiles() = runBlocking {
        val id = ensemble()
        files.save(listOf(file(id, "a", local = v2, seen = v1), file(id, "b", local = v1, removed = true)))
        assertEquals(
            "the version I saw and the removed file's are both in use",
            setOf(v1, v2),
            files.versionsInUse().toSet(),
        )
    }

    @Test
    fun myNameFollowsTheFileIntoAnotherEnsembleAndBackAfterRemoval() = runBlocking {
        val first = ensemble()
        files.replace(first) { listOf(file(first, "x")) }
        files.rename("x", "Bizet - Farandole - F Horn 1")
        // The same Drive file, synced into a second ensemble (a subfolder added alone). It has my name there too.
        val second = db.ensembles().add(Ensemble(name = "Concert", instrument = "Horn", folderId = "folderBBBBBB"))
        files.replace(second) { listOf(file(second, "x")) }
        assertEquals(
            "my name, in the second ensemble too",
            "Bizet - Farandole - F Horn 1",
            files.all(second).single().displayName,
        )
        // I remove the first ensemble and add it again. Its first sync returns the name.
        db.ensembles().remove(db.ensembles().get(first)!!)
        val again = ensemble()
        files.replace(again) { listOf(file(again, "x")) }
        assertEquals(
            "my name, back with the ensemble added again",
            "Bizet - Farandole - F Horn 1",
            files.all(again).single().displayName,
        )
        // Back to the file name, everywhere.
        files.rename("x", null)
        files.replace(again) { it }
        assertEquals(
            "the file name again, in both ensembles",
            listOf(null, null),
            (files.all(second) + files.all(again)).map { it.displayName },
        )
    }

    @Test
    fun removingAnEnsembleRemovesItsFiles() = runBlocking {
        val id = ensemble()
        files.save(listOf(file(id, "a", local = v1)))
        db.ensembles().remove(db.ensembles().get(id)!!)
        assertTrue("nothing of the removed ensemble is kept", files.versionsInUse().isEmpty())
    }

    @Test
    fun newFilesAreTheOnesAddedSinceILastLooked() = runBlocking {
        val id = ensemble()
        files.save(
            listOf(file(id, "baseline"), file(id, "early").copy(addedAt = 100), file(id, "late").copy(addedAt = 300)),
        )
        assertEquals(
            "never looked: both added files are new",
            2,
            db.ensembles().newFiles().first().single().count,
        ) // I never looked, so all added files.
        db.ensembles().looked(id, 200)
        assertEquals(
            "looked in between: only the later file is new",
            1,
            db.ensembles().newFiles().first().single().count,
        )
        db.ensembles().looked(id, 400)
        assertTrue("looked after both: nothing new", db.ensembles().newFiles().first().isEmpty())
    }

    @Test
    fun markingMineAlsoDecides() = runBlocking {
        val id = ensemble()
        files.save(listOf(file(id, "a"), file(id, "b"), file(id, "c")))
        files.setMine(id, listOf("a", "b"), true)
        files.setMine(id, listOf("c"), false)
        val all = files.all(id).associateBy { it.fileId }
        assertEquals(
            "the two I marked are mine, the other not",
            listOf(true, true, false),
            listOf("a", "b", "c").map { all.getValue(it).mine },
        )
        assertTrue("all three decided", all.values.all { it.decided })
    }

    @Test
    fun onlyMyPartsAndWhatIOpenedStayOnTheDevice() = runBlocking {
        val id = ensemble()
        files.save(
            listOf(
                file(id, "mine", local = v1).copy(mine = true),
                file(id, "opened", local = v1, seen = v1),
                file(id, "other", local = v1),
            ),
        )
        files.forgetUnused(id)
        val local = files.all(id).associate { it.fileId to it.localMd5 }
        assertEquals(
            "my part and the one I opened kept, the other forgotten",
            mapOf("mine" to v1, "opened" to v1, "other" to null),
            local,
        )
    }

    @Test
    fun strokesAreKeptPerScore() = runBlocking {
        val strokes = db.annotations()
        fun stroke(id: String, score: String) = nl.imreboersma.volti.annotate.AnnotationStroke(
            id,
            score,
            0,
            0,
            3f,
            byteArrayOf(1, 2),
        )
        strokes.add(listOf(stroke("a", "drive:x"), stroke("b", "drive:x"), stroke("c", "local:y")))
        assertEquals(
            "the score's two strokes, not the other score's",
            setOf("a", "b"),
            strokes.forScore("drive:x").map { it.id }.toSet(),
        )
        strokes.remove(listOf("a"))
        assertEquals("the removed stroke gone", listOf("b"), strokes.forScore("drive:x").map { it.id })
    }

    @Test
    fun symbolsAreKeptPerScore() = runBlocking {
        val marks = db.annotations()
        fun symbol(id: String, score: String) = nl.imreboersma.volti.annotate.AnnotationSymbol(
            id,
            score,
            2,
            "Fermata",
            10f,
            20f,
            0,
        )
        marks.addSymbols(listOf(symbol("a", "drive:x"), symbol("b", "local:y")))
        assertEquals(
            "the score's symbol, not the other score's",
            listOf("a"),
            marks.symbolsForScore("drive:x").map { it.id },
        )
        marks.removeSymbols(listOf("a"))
        assertTrue("the removed symbol gone", marks.symbolsForScore("drive:x").isEmpty())
    }

    @Test
    fun openingANewerVersionKeepsTheOneISawUntilChecked() = runBlocking {
        val id = ensemble()
        files.save(listOf(file(id, "a", local = v1)))
        files.opened(id, "a", v1)
        assertEquals(
            "nothing before the first version I opened",
            null,
            files.previousOf("a"),
        ) // The first time there is nothing before it.
        files.opened(id, "a", v2)
        assertEquals("the version I saw before, kept to compare", v1, files.previousOf("a"))
        files.opened(id, "a", v2) // When I open it again, it keeps what there is to compare.
        assertEquals("still the version before, after opening it again", v1, files.previousOf("a"))
        assertTrue("the version before is kept on the device", v1 in files.versionsInUse())
        files.checked("a")
        assertEquals("nothing to compare once checked", null, files.previousOf("a"))
    }

    @Test
    fun checkedInOneEnsembleStaysCheckedInTheOther() = runBlocking {
        val a = ensemble()
        val b = db.ensembles().add(Ensemble(name = "Other", instrument = "Horn", folderId = "folderBBBBBB"))
        files.save(listOf(file(a, "x", local = v1), file(b, "x", local = v1)))
        files.opened(a, "x", v1)
        files.opened(b, "x", v1)
        files.opened(a, "x", v2) // A change, seen in the first ensemble,
        assertEquals("the version before, after the change in the first ensemble", v1, files.previousOf("x"))
        files.checked("x") // checked there,
        files.opened(b, "x", v2) // and the same version in the second is no change any more.
        assertEquals("no change left in the second ensemble once checked", null, files.previousOf("x"))
    }

    /** Seen and marked only in the first ensemble. The new version opened first in the second. It is still a change. */
    @Test
    fun aChangeOpenedFirstInTheOtherEnsembleIsStillAChange() = runBlocking {
        val a = ensemble()
        val b = db.ensembles().add(Ensemble(name = "Other", instrument = "Horn", folderId = "folderBBBBBB"))
        files.save(listOf(file(a, "x", local = v1), file(b, "x", local = v1)))
        files.opened(a, "x", v1)
        files.opened(b, "x", v2)
        files.opened(a, "x", v2)
        assertEquals("the version I saw in the first ensemble, kept to compare", v1, files.previousOf("x"))
    }

    @Test
    fun ensemblesSurviveTheMigrations() {
        val name = "migration-test"
        migrations.createDatabase(name, 1).use {
            it.execSQL("INSERT INTO ensemble (name, instrument, folderId) VALUES ('Harmonie', 'Horn', 'folderAAAAAA')")
        }
        migrations.runMigrationsAndValidate(name, LATEST, true).close()
        val migrated = Room.databaseBuilder(context, VoltiDatabase::class.java, name).build()
        try {
            val all = runBlocking { migrated.ensembles().all().first() }
            assertEquals("the ensemble, after every migration", listOf("Harmonie"), all.map { it.name })
        } finally {
            migrated.close()
            context.deleteDatabase(name)
        }
    }

    @Test
    fun marksOnADriveFileKeepTheirFileAfterVersion9() {
        val name = "migration-keys"
        migrations.createDatabase(name, 8).use {
            it.execSQL(
                "INSERT INTO annotation_symbol (id, scoreKey, page, symbol, x, y, color) VALUES ('s', 'drive:abc', 0, 'Fermata', 1, 1, 0)",
            )
            it.execSQL(
                "INSERT INTO annotation_symbol (id, scoreKey, page, symbol, x, y, color) VALUES ('l', 'local:123', 0, 'Fermata', 1, 1, 0)",
            )
        }
        try {
            migrations.runMigrationsAndValidate(name, LATEST, true).use {
                it.query("SELECT id, scoreKey FROM annotation_symbol ORDER BY id").use { c ->
                    val keys = buildMap { while (c.moveToNext()) put(c.getString(0), c.getString(1)) }
                    assertEquals(
                        "the drive symbol under its file's key, the local one as it was",
                        mapOf("l" to "local:123", "s" to fileKey("abc")),
                        keys,
                    )
                }
            }
        } finally {
            context.deleteDatabase(name)
        }
    }

    @Test
    fun aSymbolHasNoTextAfterVersion16() {
        val name = "migration-text"
        migrations.createDatabase(name, 15).use {
            it.execSQL("INSERT INTO annotation_symbol VALUES ('sy', 'local:1', 0, 'Fermata', 0.5, 0.25, 0)")
        }
        try {
            migrations.runMigrationsAndValidate(name, 16, true).use {
                assertEquals(
                    "the symbol as it was",
                    listOf("Fermata", null),
                    it.row("SELECT symbol, text FROM annotation_symbol"),
                )
            }
        } finally {
            context.deleteDatabase(name)
        }
    }

    /** A setlist piece from before version 18 is a part, with no name of its own (#138). */
    @Test
    fun aSetlistPieceHasNoNameAfterVersion18() {
        val name = "migration-setlist-names"
        migrations.createDatabase(name, 17).use {
            it.execSQL("INSERT INTO setlist (id, ensembleId, name, createdAt) VALUES (1, NULL, 'Concert', 1)")
            it.execSQL("INSERT INTO setlist_entry (setlistId, ensembleId, fileId, position) VALUES (1, 0, 'fileA', 0)")
        }
        try {
            migrations.runMigrationsAndValidate(name, 18, true).use {
                assertEquals(
                    "the piece as it was",
                    listOf("fileA", null, null, null),
                    it.row("SELECT fileId, name_title, name_composer, name_arranger FROM setlist_entry"),
                )
            }
        } finally {
            context.deleteDatabase(name)
        }
    }

    /** A name I gave before version 17 stays, without its pieces. Rename splits it again by my format. */
    @Test
    fun aNameHasNoPiecesAfterVersion17() {
        val name = "migration-parts"
        migrations.createDatabase(name, 16).use {
            it.execSQL(
                "INSERT INTO file_name (fileKey, name) VALUES (?, 'Bolero - Hoorn 1')",
                arrayOf(fileKey("fileA")),
            )
        }
        try {
            migrations.runMigrationsAndValidate(name, 17, true).use {
                assertEquals(
                    "the name as it was",
                    listOf("Bolero - Hoorn 1", null, null, null, null),
                    it.row(
                        "SELECT name, parts_title, parts_composer, parts_arranger, parts_instrument FROM file_name",
                    ),
                )
            }
        } finally {
            context.deleteDatabase(name)
        }
    }

    /** One row from a query, with its columns as text. This is what the migrations kept of something that I made. */
    private fun SupportSQLiteDatabase.row(sql: String, vararg args: Any): List<String?> = query(sql, args).use { c ->
        assertTrue("no row for $sql", c.moveToFirst())
        (0 until c.columnCount).map { c.getString(it) }
    }

    @Test
    fun everythingIMadeSurvivesFromVersion8ToTheLatest() {
        val name = "migration-everything"
        migrations.createDatabase(name, 8).use {
            it.execSQL(
                "INSERT INTO ensemble (id, name, instrument, folderId) VALUES (1, 'Harmonie', 'Horn', 'folderAAAAAA')",
            )
            it.execSQL(
                "INSERT INTO ensemble_file (ensembleId, fileId, name, folders, md5, size, localMd5, seenMd5, " +
                    "removed, mine, decided, previousMd5) VALUES (1, 'fileA', 'Bolero.pdf', '[\"Wind\"]', " +
                    "'md5new', 100, 'md5here', 'md5seen', 0, 1, 1, 'md5before')",
            )
            it.execSQL("INSERT INTO annotation_stroke VALUES ('st', 'drive:fileA', 0, -16777216, 2.5, X'0102')")
            it.execSQL("INSERT INTO annotation_symbol VALUES ('sy', 'drive:fileA', 1, 'Fermata', 0.5, 0.25, 0)")
            it.execSQL("INSERT INTO setlist (id, ensembleId, name, createdAt) VALUES (1, 1, 'Concert', 0)")
            it.execSQL("INSERT INTO setlist_entry (setlistId, fileId, position) VALUES (1, 'fileA', 0)")
        }
        try {
            migrations.runMigrationsAndValidate(name, LATEST, true).use {
                // Version 9 rebuilds the ensemble table. Its files (ON DELETE CASCADE) stay.
                assertEquals(
                    "my part, its versions and that it's mine",
                    listOf("Bolero.pdf", "md5new", "md5here", "md5seen", "md5before", "1", "1"),
                    it.row(
                        "SELECT name, md5, localMd5, seenMd5, previousMd5, mine, decided FROM ensemble_file " +
                            "WHERE ensembleId = 1 AND fileId = 'fileA'",
                    ),
                )
                assertEquals(
                    "the stroke, under its file's key",
                    listOf("0", "-16777216", "2.5", "1"),
                    it.row(
                        "SELECT page, color, size, inputs = X'0102' FROM annotation_stroke WHERE scoreKey = ?",
                        fileKey("fileA"),
                    ),
                )
                assertEquals(
                    "the symbol, under its file's key, and no text",
                    listOf(fileKey("fileA"), "1", "Fermata", "0.5", "0.25", null),
                    it.row("SELECT scoreKey, page, symbol, x, y, text FROM annotation_symbol WHERE id = 'sy'"),
                )
                assertEquals(
                    "the piece, knowing its ensemble",
                    listOf("1", "0"),
                    it.row("SELECT ensembleId, position FROM setlist_entry WHERE setlistId = 1 AND fileId = 'fileA'"),
                )
            }
            val migrated = Room.databaseBuilder(context, VoltiDatabase::class.java, name).build()
            try {
                assertEquals(
                    "no version of mine is cleaned up",
                    setOf("md5here", "md5seen", "md5before"),
                    runBlocking { migrated.files().versionsInUse() }.toSet(),
                )
            } finally {
                migrated.close()
            }
        } finally {
            context.deleteDatabase(name)
        }
    }

    @Test
    fun aNameIGaveSurvivesFromVersion10ToTheLatest() {
        val name = "migration-names"
        migrations.createDatabase(name, 10).use {
            it.execSQL(
                "INSERT INTO file_name (fileKey, name) VALUES (?, 'Boléro, 2nd horn')",
                arrayOf(fileKey("fileA")),
            )
        }
        try {
            migrations.runMigrationsAndValidate(name, LATEST, true).use {
                assertEquals(
                    "the name I gave",
                    listOf("Boléro, 2nd horn"),
                    it.row("SELECT name FROM file_name WHERE fileKey = ?", fileKey("fileA")),
                )
            }
        } finally {
            context.deleteDatabase(name)
        }
    }

    /** An ensemble from before it had a colour keeps its name and instrument, and gets the next colour in line. */
    @Test
    fun anEnsembleKeepsWhatItWasFromVersion11ToTheLatest() {
        val name = "migration-colour"
        migrations.createDatabase(name, 11).use {
            it.execSQL("INSERT INTO ensemble (id, name, instrument) VALUES (2, 'Koperensemble', 'Hoorn 1')")
        }
        try {
            migrations.runMigrationsAndValidate(name, LATEST, true).use {
                assertEquals(
                    "name and instrument as they were, no colour chosen",
                    listOf("Koperensemble", "Hoorn 1", null),
                    it.row("SELECT name, instrument, colour FROM ensemble WHERE id = 2"),
                )
            }
        } finally {
            context.deleteDatabase(name)
        }
    }

    /** Marks from before jumps stay as they were, and the jumps start empty. */
    @Test
    fun marksStayFromVersion12ToTheLatest() {
        val name = "migration-jumps"
        migrations.createDatabase(name, 12).use {
            it.execSQL(
                "INSERT INTO annotation_symbol (id, scoreKey, page, symbol, x, y, color) VALUES ('s', ?, 2, 'Fermata', 1, 1, 0)",
                arrayOf(fileKey("fileA")),
            )
        }
        try {
            migrations.runMigrationsAndValidate(name, LATEST, true).use {
                assertEquals("the symbol", listOf("s", "2"), it.row("SELECT id, page FROM annotation_symbol"))
                assertEquals("no jumps yet", listOf("0"), it.row("SELECT COUNT(*) FROM annotation_jump"))
                assertEquals("no lines dragged yet", listOf("0"), it.row("SELECT COUNT(*) FROM annotation_half_turn"))
            }
        } finally {
            context.deleteDatabase(name)
        }
    }

    /** A jump I drew before half-turn lines stays, with its symbol. */
    @Test
    fun aJumpStaysFromVersion13ToTheLatest() {
        val name = "migration-from-13"
        migrations.createDatabase(name, 13).use {
            it.execSQL(
                "INSERT INTO annotation_symbol (id, scoreKey, page, symbol, x, y, color) VALUES ('s', ?, 2, 'Fermata', 1, 1, 0)",
                arrayOf(fileKey("fileA")),
            )
            it.execSQL(
                "INSERT INTO annotation_jump (id, scoreKey, fromPage, fromX, fromY, toPage, toX, toY, color) " +
                    "VALUES ('j', ?, 4, 0.5, 0.9, 1, 0.1, 0.2, 7)",
                arrayOf(fileKey("fileA")),
            )
        }
        try {
            migrations.runMigrationsAndValidate(name, LATEST, true).use {
                assertEquals("the symbol", listOf("s", "2"), it.row("SELECT id, page FROM annotation_symbol"))
                assertEquals(
                    "the jump, from where to where",
                    listOf("j", fileKey("fileA"), "4", "1", "7"),
                    it.row("SELECT id, scoreKey, fromPage, toPage, color FROM annotation_jump"),
                )
            }
        } finally {
            context.deleteDatabase(name)
        }
    }

    /**
     * Version 14 kept a half-turn line only by its bottom page, and only ran in tests. Its lines go, but my other marks
     * stay.
     */
    @Test
    fun marksStayFromVersion14ToTheLatest() {
        val name = "migration-from-14"
        migrations.createDatabase(name, 14).use {
            it.execSQL(
                "INSERT INTO annotation_symbol (id, scoreKey, page, symbol, x, y, color) VALUES ('s', ?, 3, 'Breath', 1, 1, 0)",
                arrayOf(fileKey("fileA")),
            )
            it.execSQL("INSERT INTO annotation_split (scoreKey, page, y) VALUES (?, 3, 0.4)", arrayOf(fileKey("fileA")))
        }
        try {
            migrations.runMigrationsAndValidate(name, LATEST, true).use {
                assertEquals("the symbol", listOf("s", "3"), it.row("SELECT id, page FROM annotation_symbol"))
                assertEquals(
                    "the old lines went with their table",
                    listOf("0"),
                    it.row("SELECT COUNT(*) FROM sqlite_master WHERE name = 'annotation_split'"),
                )
            }
        } finally {
            context.deleteDatabase(name)
        }
    }

    /** My marks come through, and the table for corrected lines works, also when its score moves. */
    @Test
    fun correctedLinesCanBeKeptFromVersion19() {
        val name = "migration-lines"
        migrations.createDatabase(name, 18).use {
            it.execSQL("INSERT INTO annotation_symbol VALUES ('sy', 'local:a', 1, 'Fermata', 0.5, 0.25, 0, NULL)")
        }
        migrations.runMigrationsAndValidate(name, LATEST, true).close()
        val migrated = Room.databaseBuilder(context, VoltiDatabase::class.java, name).build()
        try {
            runBlocking {
                val marks = migrated.annotations()
                assertEquals("Fermata", marks.symbolsForScore("local:a").single().symbol)
                marks.setLines(LineBorders("local:a", "v", 0, "0.1,0.9"))
                marks.moveScore("local:a", "file:b")
                assertEquals(listOf(0.1f, 0.9f), marks.linesForScore("file:b", "v").single().borders)
                marks.removeScore("file:b")
                assertEquals(emptyList<LineBorders>(), marks.linesForScore("file:b", "v"))
            }
        } finally {
            migrated.close()
            context.deleteDatabase(name)
        }
    }

    /** A setlist from before setlists were their own. Its pieces get its ensemble, and it keeps where I made it. */
    @Test
    fun aSetlistsPiecesKnowTheirEnsembleAfterTheMigration() {
        val name = "migration-setlists"
        migrations.createDatabase(name, 10).use {
            it.execSQL(
                "INSERT INTO ensemble (id, name, instrument, folderId) VALUES (7, 'Harmonie', 'Horn', 'folderAAAAAA')",
            )
            it.execSQL("INSERT INTO setlist (id, ensembleId, name, createdAt) VALUES (3, 7, 'Concert', 1)")
            it.execSQL("INSERT INTO setlist_entry (setlistId, fileId, position) VALUES (3, 'a', 0), (3, 'b', 1)")
        }
        migrations.runMigrationsAndValidate(name, LATEST, true).close()
        val migrated = Room.databaseBuilder(context, VoltiDatabase::class.java, name).build()
        try {
            runBlocking {
                assertEquals("the setlist keeps its ensemble", 7L, migrated.setlists().observe(3).first()?.ensembleId)
                assertEquals(
                    "each piece knows the setlist's ensemble",
                    listOf(PieceKey(7, "a"), PieceKey(7, "b")),
                    migrated.setlists().keys(3),
                )
            }
        } finally {
            migrated.close()
            context.deleteDatabase(name)
        }
    }
}
