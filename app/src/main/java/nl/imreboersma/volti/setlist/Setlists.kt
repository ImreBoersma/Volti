package nl.imreboersma.volti.setlist

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.migration.AutoMigrationSpec
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow
import nl.imreboersma.volti.db.Ensemble
import nl.imreboersma.volti.db.EnsembleFile
import java.util.UUID

/**
 * A concert or a rehearsal: pieces in the order I play them, from any of my ensembles. [ensembleId]: the ensemble
 * where I made it. Its parts come first when I add pieces. Null when I made it in the library, or when that ensemble
 * is gone (the setlist stays).
 */
@Entity(
    tableName = "setlist",
    foreignKeys = [
        ForeignKey(
            entity = Ensemble::class,
            parentColumns = ["id"],
            childColumns = ["ensembleId"],
            onDelete = ForeignKey.SET_NULL,
        ),
    ],
    indices = [Index(value = ["ensembleId"])],
)
data class Setlist(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val ensembleId: Long?,
    val name: String,
    val createdAt: Long,
)

/**
 * A piece in a setlist: file [fileId] of ensemble [ensembleId], at [position] (0 first). A piece is in a setlist once.
 * No foreign key to the file: a sync replaces an ensemble's rows, and that must not remove pieces from setlists.
 * [name]: only for a piece from a shared setlist that I have no part for (#138). It has no ensemble and no file
 * ([titleKey]), and it keeps its place until I pick a part for it.
 */
@Entity(
    tableName = "setlist_entry",
    primaryKeys = ["setlistId", "ensembleId", "fileId"],
    foreignKeys = [
        ForeignKey(
            entity = Setlist::class,
            parentColumns = ["id"],
            childColumns = ["setlistId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class SetlistEntry(
    val setlistId: Long,
    @ColumnInfo(
        defaultValue = "0",
    ) val ensembleId: Long,
    val fileId: String,
    val position: Int,
    @Embedded(prefix = "name_") val name: SharedPiece? = null,
)

/** Which file a piece is: the same Drive file can be in two ensembles. */
data class PieceKey(val ensembleId: Long, val fileId: String)

/** A new key for a piece that is only its name. No file and no ensemble have it. */
fun titleKey() = PieceKey(0, TITLE_PREFIX + UUID.randomUUID())

/** The start of the file id of a piece that is only a name. */
const val TITLE_PREFIX = "title:"

/**
 * A setlist's piece with its file as it is now, and its ensemble's name. [file] is null when the file is gone from the
 * ensemble, and [ensembleName] when the ensemble is gone.
 */
data class SetlistPiece(
    val ensembleId: Long,
    val fileId: String,
    val position: Int,
    val ensembleName: String?,
    @Embedded(prefix = "file_") val file: EnsembleFile?,
    /** Only a name, from a shared setlist: I have no part for it yet. */
    @Embedded(prefix = "name_") val name: SharedPiece? = null,
) {
    val key get() = PieceKey(ensembleId, fileId)
}

/** Setlists belonged to an ensemble, and so did their pieces. Each piece now says its ensemble, from its setlist. */
class SetlistPiecesKnowTheirEnsemble : AutoMigrationSpec {
    override fun onPostMigrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "UPDATE setlist_entry SET ensembleId = (SELECT ensembleId FROM setlist WHERE setlist.id = setlist_entry.setlistId)",
        )
    }
}

@Dao
interface SetlistDao {
    /** Every setlist, the newest first: the library's. */
    @Query("SELECT * FROM setlist ORDER BY createdAt DESC")
    fun all(): Flow<List<Setlist>>

    /** The setlists made in ensemble [ensembleId] or that hold any of its parts, the newest first. */
    @Query(
        "SELECT * FROM setlist WHERE ensembleId = :ensembleId OR id IN (SELECT setlistId FROM " +
            "setlist_entry WHERE ensembleId = :ensembleId) " +
            "ORDER BY createdAt DESC",
    )
    fun forEnsemble(ensembleId: Long): Flow<List<Setlist>>

    @Query("SELECT * FROM setlist WHERE id = :id")
    fun observe(id: Long): Flow<Setlist?>

    @Insert
    suspend fun add(setlist: Setlist): Long

    @Query("UPDATE setlist SET name = :name WHERE id = :id")
    suspend fun rename(id: Long, name: String)

    @Query("DELETE FROM setlist WHERE id = :id")
    suspend fun remove(id: Long)

    @Query(
        "SELECT e.ensembleId AS ensembleId, e.fileId AS fileId, e.position AS position, n.name AS ensembleName, " +
            "f.ensembleId AS file_ensembleId, f.fileId AS file_fileId, f.resourceKey AS " +
            "file_resourceKey, f.name AS file_name, " +
            "f.folders AS file_folders, f.md5 AS file_md5, f.size AS file_size, f.localMd5 AS file_localMd5, " +
            "f.seenMd5 AS file_seenMd5, f.removed AS file_removed, f.addedAt AS file_addedAt, f.mine AS file_mine, " +
            "f.decided AS file_decided, f.previousMd5 AS file_previousMd5, f.imported AS file_imported, " +
            "f.displayName AS file_displayName, f.parts_title AS file_parts_title, " +
            "f.parts_composer AS file_parts_composer, f.parts_arranger AS file_parts_arranger, " +
            "f.parts_instrument AS file_parts_instrument, " +
            "e.name_title AS name_title, e.name_composer AS name_composer, e.name_arranger AS name_arranger " +
            "FROM setlist_entry e LEFT JOIN ensemble n ON n.id = e.ensembleId " +
            "LEFT JOIN ensemble_file f ON f.ensembleId = e.ensembleId AND f.fileId = e.fileId " +
            "WHERE e.setlistId = :setlistId ORDER BY e.position",
    )
    fun pieces(setlistId: Long): Flow<List<SetlistPiece>>

    @Query("SELECT ensembleId, fileId FROM setlist_entry WHERE setlistId = :setlistId ORDER BY position")
    suspend fun keys(setlistId: Long): List<PieceKey>

    /** The pieces' file ids, in order. For a check where the ensemble is not important. */
    @Query("SELECT fileId FROM setlist_entry WHERE setlistId = :setlistId ORDER BY position")
    suspend fun fileIds(setlistId: Long): List<String>

    @Query("DELETE FROM setlist_entry WHERE setlistId = :setlistId")
    suspend fun clear(setlistId: Long)

    /** Removes [fileId] of ensemble [ensembleId] from every setlist, because it was deleted. */
    @Query("DELETE FROM setlist_entry WHERE ensembleId = :ensembleId AND fileId = :fileId")
    suspend fun removeEverywhere(ensembleId: Long, fileId: String)

    /**
     * Removes the parts of ensemble [ensembleId] that I imported from every setlist. The ensemble goes, and they cannot
     * return. Its parts from Drive stay in their setlists, to return with the folder (see `EnsembleFileDao.replace`).
     */
    @Query(
        "DELETE FROM setlist_entry WHERE ensembleId = :ensembleId " +
            "AND fileId IN (SELECT fileId FROM ensemble_file WHERE ensembleId = :ensembleId AND imported = 1)",
    )
    suspend fun removeImportsOf(ensembleId: Long)

    @Insert
    suspend fun addEntries(entries: List<SetlistEntry>)

    @Query("SELECT * FROM setlist_entry WHERE setlistId = :setlistId AND name_title IS NOT NULL")
    suspend fun named(setlistId: Long): List<SetlistEntry>

    /** The setlist's pieces, in this order, all at one time. A piece that is only a name keeps its name. */
    @Transaction
    suspend fun setPieces(setlistId: Long, keys: List<PieceKey>) {
        val names = named(setlistId).associate { PieceKey(it.ensembleId, it.fileId) to it.name }
        clear(setlistId)
        addEntries(
            keys.distinct().mapIndexed { i, key -> SetlistEntry(setlistId, key.ensembleId, key.fileId, i, names[key]) },
        )
    }

    /** A setlist with [pieces], in their order: parts, and names of pieces that I have no part for. */
    @Transaction
    suspend fun addWithPieces(setlist: Setlist, pieces: List<SetlistEntry>): Long {
        val id = add(setlist)
        addEntries(pieces.mapIndexed { i, piece -> piece.copy(setlistId = id, position = i) })
        return id
    }

    /** My part [part] in the place of [named], a piece that was only a name. The part is in the setlist once. */
    @Transaction
    suspend fun pickPart(setlistId: Long, named: PieceKey, part: PieceKey) =
        setPieces(setlistId, keys(setlistId).map { if (it == named) part else it })

    // Each change starts from the stored pieces, in one transaction. Thus two quick changes cannot undo each other.

    /** [keys] at the end. */
    @Transaction
    suspend fun addPieces(setlistId: Long, keys: List<PieceKey>) = setPieces(setlistId, keys(setlistId) + keys)

    @Transaction
    suspend fun removePiece(setlistId: Long, key: PieceKey) = setPieces(setlistId, keys(setlistId) - key)

    /**
     * The stored pieces in [order]. Volti only changes their order, and never adds or removes a piece. A piece not in
     * [order] (added meanwhile) keeps its place at the end.
     */
    @Transaction
    suspend fun reorder(setlistId: Long, order: List<PieceKey>) {
        val now = keys(setlistId)
        setPieces(setlistId, order.filter { it in now } + now.filter { it !in order })
    }
}

/** [items] with the one at [from] moved to [to], and the others keep their order. Out of range: unchanged. */
fun <T> List<T>.moved(from: Int, to: Int): List<T> {
    if (from !in indices || to !in indices || from == to) return this
    return toMutableList().apply { add(to, removeAt(from)) }
}
