package nl.imreboersma.volti.db

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Delete
import androidx.room.DeleteTable
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import androidx.room.Upsert
import androidx.room.migration.AutoMigrationSpec
import androidx.room.withTransaction
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.json.Json
import nl.imreboersma.volti.annotate.AnnotationDao
import nl.imreboersma.volti.annotate.AnnotationJump
import nl.imreboersma.volti.annotate.AnnotationSplit
import nl.imreboersma.volti.annotate.AnnotationStroke
import nl.imreboersma.volti.annotate.AnnotationSymbol
import nl.imreboersma.volti.annotate.LineBorders
import nl.imreboersma.volti.backup.BackupDao
import nl.imreboersma.volti.data.EnsembleColors
import nl.imreboersma.volti.data.VoltiColor
import nl.imreboersma.volti.setlist.Setlist
import nl.imreboersma.volti.setlist.SetlistDao
import nl.imreboersma.volti.setlist.SetlistEntry
import nl.imreboersma.volti.setlist.SetlistPiecesKnowTheirEnsemble

/**
 * An orchestra, and what I play in it. Its files come from its shared Drive folder ([folderId]), from imports, or
 * from both. Without a folder, they come only from imports.
 */
@Entity(tableName = "ensemble", indices = [Index(value = ["folderId"], unique = true)])
data class Ensemble(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val instrument: String,
    val folderId: String? = null,
    val resourceKey: String? = null,
    /** When the last sync finished. Null until the first sync. */
    val lastSynced: Long? = null,
    /** When I last left the ensemble's screen. The files added after that are new. */
    val lookedAt: Long? = null,
    /** The colour I chose for it, a [VoltiColor] name. Null means the next colour in line when I added it. */
    @ColumnInfo(name = "colour", defaultValue = "NULL") val color: String? = null, // Stored with its old name.
)

/** The colour I chose, so I know my ensembles at a glance. Else the next colour in the order that I added them. */
val Ensemble.shownColor: VoltiColor
    get() = EnsembleColors.firstOrNull { it.name == color } ?: EnsembleColors[(id - 1).mod(EnsembleColors.size)]

/** How many files are new in an ensemble. A new file came after I last looked. */
data class NewFiles(val ensembleId: Long, val count: Int)

/**
 * A PDF in an ensemble, from its Drive folder or imported, and the versions of it that are on the tablet. PdfStore
 * keeps the PDFs by checksum, so a version is its md5. The tablet keeps [localMd5], and [seenMd5] until I open the
 * newer one.
 */
@Entity(
    tableName = "ensemble_file",
    primaryKeys = ["ensembleId", "fileId"],
    foreignKeys = [
        ForeignKey(
            entity = Ensemble::class,
            parentColumns = ["id"],
            childColumns = ["ensembleId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class EnsembleFile(
    val ensembleId: Long,
    val fileId: String,
    val resourceKey: String? = null,
    val name: String,
    /** The subfolders on the path to it, from the ensemble's folder down. Empty at the top. */
    val folders: List<String>,
    /** The version in Drive. */
    val md5: String,
    val size: Long,
    /** The newest version on the tablet. Null until the first download. Older than [md5] until the new one is here. */
    val localMd5: String? = null,
    /** The version I last opened. Null if I never opened it. When it is not [localMd5], the part changed after that. */
    val seenMd5: String? = null,
    /** Gone from Drive, but I opened it or marked it as mine. Volti keeps it, so I can still play from it. */
    val removed: Boolean = false,
    /** When a sync added it. Null for what the first sync of the ensemble found, because that is not new. */
    val addedAt: Long? = null,
    /** I play this one. */
    @ColumnInfo(defaultValue = "0") val mine: Boolean = false,
    /** I said whether it is mine (I marked it, or I refused the suggestion). Volti does not suggest it again. */
    @ColumnInfo(defaultValue = "0") val decided: Boolean = false,
    /**
     * The version I saw before I opened a newer one. Volti keeps it to compare my marks with, until I say that
     * they are checked. Null when there is nothing to check.
     */
    val previousMd5: String? = null,
    /** Imported from the device or another app, not from Drive. [fileId] is Volti's own. A sync does not change it. */
    @ColumnInfo(defaultValue = "0") val imported: Boolean = false,
    /**
     * My own name for it ("Bizet - Farandole - F Horn 1"). Null means its file name. The file in Drive keeps its
     * name. This is a copy of the [FileName] for this file, which outlives this row.
     */
    val displayName: String? = null,
    /** The pieces of my own name (#126), from Rename. Null for a name from before, and for its file name. */
    @Embedded(prefix = "parts_") val parts: NameParts? = null,
) {
    /** The name that it shows: mine, else the file name without ".pdf" (every part is a PDF, so it tells nothing). */
    val shownName get() = displayName ?: name.replace(PDF_SUFFIX, "")

    val changed get() = seenMd5 != null && localMd5 != null && seenMd5 != localMd5

    /** What its annotations belong to. This is the file, so that they stay with it through new versions. */
    val scoreKey get() = fileKey(fileId)
}

/**
 * My name for a file, by its [fileKey], as its marks are. It outlives the rows of the ensemble. Thus the same Drive
 * file in another ensemble, or in this ensemble when I add it again, has the name too.
 */
@Entity(tableName = "file_name")
data class FileName(
    @PrimaryKey val fileKey: String,
    val name: String,
    @Embedded(prefix = "parts_") val parts: NameParts? = null,
)

/**
 * My name for a part, in its pieces (#126): in a list, the title is the large text and the rest is under it. [title]
 * is never empty.
 */
data class NameParts(
    val title: String,
    val composer: String? = null,
    val arranger: String? = null,
    val instrument: String? = null,
)

/** The row of [FileName] for the row of ensemble_file that a query changes. */
private const val NAME_OF = "FROM file_name WHERE fileKey = 'file:' || ensemble_file.fileId"

private val PDF_SUFFIX = Regex("""\.pdf$""", RegexOption.IGNORE_CASE)

/** The annotation key of an ensemble's file [fileId]. */
fun fileKey(fileId: String) = "file:$fileId"

/** The annotation key of a local file with content [md5]. A rename keeps its marks. An edited PDF starts clean. */
fun localKey(md5: String) = "local:$md5"

/** The ensemble file that an annotation key [key] belongs to. Null for the key of a local score. */
fun fileIdOf(key: String): String? = key.removePrefix("file:").takeIf { key.startsWith("file:") }

/**
 * Both pages keep the line of a half turn, not only the bottom page. Version 14 ran only in tests (2026-12-03), so
 * the data that it kept goes.
 */
@DeleteTable(tableName = "annotation_split")
class HalfTurnLinesByBothPages : AutoMigrationSpec

/**
 * Annotation keys said `drive:` while every ensemble file came from Drive. Now imports are ensemble files too, so
 * the keys say `file:`.
 */
class DriveKeysToFileKeys : AutoMigrationSpec {
    override fun onPostMigrate(db: SupportSQLiteDatabase) {
        listOf("annotation_stroke", "annotation_symbol").forEach { table ->
            db.execSQL("UPDATE $table SET scoreKey = 'file:' || substr(scoreKey, 7) WHERE scoreKey LIKE 'drive:%'")
        }
    }
}

class Converters {
    @TypeConverter
    fun fromFolders(folders: List<String>): String = Json.encodeToString(folders)

    @TypeConverter
    fun toFolders(json: String): List<String> = Json.decodeFromString(json)
}

@Dao
interface EnsembleDao {
    @Query("SELECT * FROM ensemble ORDER BY name COLLATE NOCASE")
    fun all(): Flow<List<Ensemble>>

    @Query("SELECT * FROM ensemble WHERE id = :id")
    suspend fun get(id: Long): Ensemble?

    @Query("SELECT * FROM ensemble WHERE id = :id")
    fun observe(id: Long): Flow<Ensemble?>

    @Query("UPDATE ensemble SET lastSynced = :time WHERE id = :id")
    suspend fun synced(id: Long, time: Long)

    @Query("UPDATE ensemble SET lookedAt = :time WHERE id = :id")
    suspend fun looked(id: Long, time: Long)

    @Query("UPDATE ensemble SET name = :name, instrument = :instrument WHERE id = :id")
    suspend fun rename(id: Long, name: String, instrument: String)

    @Query("UPDATE ensemble SET colour = :color WHERE id = :id")
    suspend fun setColor(id: Long, color: String)

    @Query(
        "SELECT f.ensembleId AS ensembleId, COUNT(*) AS count FROM ensemble_file f JOIN ensemble e " +
            "ON e.id = f.ensembleId " +
            "WHERE f.addedAt IS NOT NULL AND (e.lookedAt IS NULL OR f.addedAt > e.lookedAt) GROUP BY f.ensembleId",
    )
    fun newFiles(): Flow<List<NewFiles>>

    /** Throws [android.database.sqlite.SQLiteConstraintException] when the folder is already an ensemble. */
    @Insert
    suspend fun add(ensemble: Ensemble): Long

    @Delete
    suspend fun remove(ensemble: Ensemble)
}

@Dao
interface EnsembleFileDao {
    @Query("SELECT * FROM ensemble_file WHERE ensembleId = :ensembleId")
    fun shown(ensembleId: Long): Flow<List<EnsembleFile>>

    /** The ensembles that hold parts I imported. When I remove one, Volti deletes those parts for good. */
    @Query("SELECT DISTINCT ensembleId FROM ensemble_file WHERE imported = 1")
    fun withImports(): Flow<List<Long>>

    /** The files of every ensemble, to search them all and to show my parts from all of them. */
    @Query("SELECT * FROM ensemble_file")
    fun everywhere(): Flow<List<EnsembleFile>>

    @Query("SELECT * FROM ensemble_file WHERE ensembleId = :ensembleId")
    suspend fun all(ensembleId: Long): List<EnsembleFile>

    @Upsert
    suspend fun save(files: List<EnsembleFile>)

    @Query("DELETE FROM ensemble_file WHERE ensembleId = :ensembleId")
    suspend fun clear(ensembleId: Long)

    /** Marks [fileIds] as mine or not, and as decided. Volti does not suggest them again. */
    @Query("UPDATE ensemble_file SET mine = :mine, decided = 1 WHERE ensembleId = :ensembleId AND fileId IN (:fileIds)")
    suspend fun setMine(ensembleId: Long, fileIds: List<String>, mine: Boolean)

    /**
     * I opened version [md5]. Volti keeps it until I open a newer one. Then the one I saw becomes
     * [EnsembleFile.previousMd5]. When I open it again, or after a change I did not check, the one already there stays.
     * The same Drive file in two ensembles shares its marks, so it shares what I saw. If I never opened it here, the
     * version I saw through the other is the one before. A version I already saw through the other is no change.
     */
    @Query(
        "UPDATE ensemble_file SET previousMd5 = CASE WHEN previousMd5 IS NULL " +
            "AND NOT EXISTS (SELECT 1 FROM ensemble_file o WHERE o.fileId = :fileId AND o.seenMd5 = :md5) " +
            "THEN NULLIF(COALESCE(seenMd5, (SELECT o.seenMd5 FROM ensemble_file o WHERE o.fileId = :fileId " +
            "AND o.seenMd5 IS NOT NULL LIMIT 1)), :md5) " +
            "ELSE previousMd5 END, seenMd5 = :md5 WHERE ensembleId = :ensembleId AND fileId = :fileId",
    )
    suspend fun opened(ensembleId: Long, fileId: String, md5: String)

    /** The previous version of the Drive file [fileId], while there is one to compare against. */
    @Query("SELECT previousMd5 FROM ensemble_file WHERE fileId = :fileId AND previousMd5 IS NOT NULL LIMIT 1")
    suspend fun previousOf(fileId: String): String?

    /** There is nothing to compare any more, so the previous version can go. */
    @Query("UPDATE ensemble_file SET previousMd5 = NULL WHERE fileId = :fileId")
    suspend fun checked(fileId: String)

    @Query(
        "UPDATE ensemble_file SET localMd5 = :md5 WHERE ensembleId = :ensembleId AND fileId = :fileId AND md5 = :md5",
    )
    suspend fun downloaded(ensembleId: Long, fileId: String, md5: String): Int

    /** An imported file gets a new version. Only the version changes, not what I changed on it in the meantime. */
    @Query(
        "UPDATE ensemble_file SET md5 = :md5, localMd5 = :md5, size = :size WHERE ensembleId = :ensembleId AND fileId = :fileId",
    )
    suspend fun replaceVersion(ensembleId: Long, fileId: String, md5: String, size: Long): Int

    /** From Drive, not mine and not opened, so the device does not keep it. Volti downloads it again when I open it. */
    @Query(
        "UPDATE ensemble_file SET localMd5 = NULL WHERE ensembleId = :ensembleId AND mine = 0 AND seenMd5 IS NULL AND imported = 0",
    )
    suspend fun forgetUnused(ensembleId: Long)

    @Query("DELETE FROM ensemble_file WHERE ensembleId = :ensembleId AND fileId = :fileId")
    suspend fun remove(ensembleId: Long, fileId: String)

    @Query(
        "UPDATE ensemble_file SET displayName = :name, parts_title = :title, parts_composer = :composer, " +
            "parts_arranger = :arranger, parts_instrument = :instrument WHERE fileId = :fileId",
    )
    suspend fun showName(
        fileId: String,
        name: String?,
        title: String?,
        composer: String?,
        arranger: String?,
        instrument: String?,
    )

    @Upsert
    suspend fun keepName(name: FileName)

    @Query("DELETE FROM file_name WHERE fileKey = :fileKey")
    suspend fun forgetName(fileKey: String)

    /** Every row of ensemble [ensembleId] with my name for its file. This includes the rows that a sync just made. */
    @Query(
        "UPDATE ensemble_file SET displayName = (SELECT name $NAME_OF), " +
            "parts_title = (SELECT parts_title $NAME_OF), parts_composer = (SELECT parts_composer $NAME_OF), " +
            "parts_arranger = (SELECT parts_arranger $NAME_OF), parts_instrument = (SELECT parts_instrument " +
            "$NAME_OF) WHERE ensembleId = :ensembleId",
    )
    suspend fun applyNames(ensembleId: Long)

    /** My name for file [fileId], in every ensemble it is in, as its marks are. Null goes back to its file name. */
    @Transaction
    suspend fun rename(fileId: String, name: String?, parts: NameParts? = null) {
        if (name == null) forgetName(fileKey(fileId)) else keepName(FileName(fileKey(fileId), name, parts))
        val kept = parts.takeIf { name != null }
        showName(fileId, name, kept?.title, kept?.composer, kept?.arranger, kept?.instrument)
    }

    /** Every version that a row still needs on the tablet. */
    @Query(
        "SELECT localMd5 FROM ensemble_file WHERE localMd5 IS NOT NULL UNION SELECT seenMd5 FROM " +
            "ensemble_file WHERE seenMd5 IS NOT NULL " +
            "UNION SELECT previousMd5 FROM ensemble_file WHERE previousMd5 IS NOT NULL",
    )
    suspend fun versionsInUse(): List<String>

    /** The result of one sync in one go, with the rows that it drops. A list that is half written would lose files. */
    @Transaction
    suspend fun replace(ensembleId: Long, update: (List<EnsembleFile>) -> List<EnsembleFile>) {
        val updated = update(all(ensembleId))
        clear(ensembleId)
        save(updated)
        applyNames(ensembleId)
        relinkPieces(ensembleId)
    }

    /**
     * Pieces of a removed ensemble whose Drive file is in [ensembleId] now. I added the folder again, so they are its
     * pieces again, in their places. A Drive file id is the same in every ensemble that it is in.
     */
    @Query(
        "UPDATE OR IGNORE setlist_entry SET ensembleId = :ensembleId WHERE ensembleId NOT IN (SELECT " +
            "id FROM ensemble) " +
            "AND fileId IN (SELECT fileId FROM ensemble_file WHERE ensembleId = :ensembleId)",
    )
    suspend fun relinkPieces(ensembleId: Long)
}

@Database(
    entities = [
        Ensemble::class, EnsembleFile::class, FileName::class, AnnotationStroke::class, AnnotationSymbol::class,
        Setlist::class, SetlistEntry::class, AnnotationJump::class, AnnotationSplit::class,
        LineBorders::class,
    ],
    version = 19,
    autoMigrations = [
        AutoMigration(from = 1, to = 2),
        AutoMigration(from = 2, to = 3),
        AutoMigration(from = 3, to = 4),
        AutoMigration(from = 4, to = 5),
        AutoMigration(from = 5, to = 6),
        AutoMigration(from = 6, to = 7),
        AutoMigration(from = 7, to = 8),
        AutoMigration(from = 8, to = 9, spec = DriveKeysToFileKeys::class),
        AutoMigration(from = 9, to = 10),
        AutoMigration(from = 10, to = 11, spec = SetlistPiecesKnowTheirEnsemble::class),
        AutoMigration(from = 11, to = 12),
        AutoMigration(from = 12, to = 13),
        AutoMigration(from = 13, to = 14),
        AutoMigration(from = 14, to = 15, spec = HalfTurnLinesByBothPages::class),
        AutoMigration(from = 15, to = 16),
        AutoMigration(from = 16, to = 17),
        AutoMigration(from = 17, to = 18),
        AutoMigration(from = 18, to = 19),
    ],
)
@TypeConverters(Converters::class)
abstract class VoltiDatabase : RoomDatabase() {
    abstract fun ensembles(): EnsembleDao

    abstract fun files(): EnsembleFileDao

    abstract fun annotations(): AnnotationDao

    abstract fun setlists(): SetlistDao

    abstract fun backups(): BackupDao

    /**
     * The row of an imported file, with the marks I made on the same PDF before (on score [marksFrom]), in one go.
     * The part never shows without them, also when the process stops halfway.
     */
    suspend fun saveImported(file: EnsembleFile, marksFrom: String, replacing: Boolean = false) = withTransaction {
        // I deleted the file that it replaces while the import ran. It comes back, as it would after a new import.
        if (!replacing || files().replaceVersion(file.ensembleId, file.fileId, file.md5, file.size) == 0) {
            files().save(listOf(file))
        }
        annotations().moveScore(from = marksFrom, to = file.scoreKey)
    }

    /** An imported file, with its places in setlists and its marks, in one go. Nothing of it stays half done. */
    suspend fun deleteImported(file: EnsembleFile) = withTransaction {
        files().remove(file.ensembleId, file.fileId)
        setlists().removeEverywhere(file.ensembleId, file.fileId)
        annotations().removeScore(file.scoreKey)
        files().forgetName(file.scoreKey)
    }

    /**
     * An ensemble goes, with its files. Its imports cannot come back (a PDF I import again gets a new id), so their
     * marks and names go too. Those of a Drive part stay, for when I add its folder again.
     */
    suspend fun removeEnsemble(ensemble: Ensemble) = withTransaction {
        setlists().removeImportsOf(ensemble.id) // Before its rows go, because they tell which parts I imported.
        files().all(ensemble.id).filter { it.imported }.forEach {
            annotations().removeScore(it.scoreKey)
            files().forgetName(it.scoreKey)
        }
        ensembles().remove(ensemble)
    }

    companion object {
        @Volatile
        private var instance: VoltiDatabase? = null

        fun get(context: Context): VoltiDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(context.applicationContext, VoltiDatabase::class.java, "volti.db")
                .build()
                .also { instance = it }
        }
    }
}
