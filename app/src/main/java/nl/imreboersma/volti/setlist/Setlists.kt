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

/**
 * A concert or a rehearsal: pieces in the order I play them, from any of my ensembles. [ensembleId]: the ensemble it
 * was made in, whose parts come first when I add pieces; null when made in the library, or once that ensemble is gone
 * (the setlist stays).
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
 * No foreign key to the file: a sync replaces an ensemble's rows, and that mustn't take pieces out of setlists.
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
)

/** Which file a piece is: the same Drive file can be in two ensembles. */
data class PieceKey(val ensembleId: Long, val fileId: String)

/**
 * A setlist's piece with its file as it is now, and its ensemble's name; [file] is null once the file is gone from the
 * ensemble, [ensembleName] once the ensemble is.
 */
data class SetlistPiece(
    val ensembleId: Long,
    val fileId: String,
    val position: Int,
    val ensembleName: String?,
    @Embedded(prefix = "file_") val file: EnsembleFile?,
) {
    val key get() = PieceKey(ensembleId, fileId)
}

/** Setlists were an ensemble's, so were their pieces: each piece now says its ensemble, the one its setlist had. */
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

    /** The setlists made in ensemble [ensembleId] or holding any of its parts, the newest first. */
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
            "f.displayName AS file_displayName " +
            "FROM setlist_entry e LEFT JOIN ensemble n ON n.id = e.ensembleId " +
            "LEFT JOIN ensemble_file f ON f.ensembleId = e.ensembleId AND f.fileId = e.fileId " +
            "WHERE e.setlistId = :setlistId ORDER BY e.position",
    )
    fun pieces(setlistId: Long): Flow<List<SetlistPiece>>

    @Query("SELECT ensembleId, fileId FROM setlist_entry WHERE setlistId = :setlistId ORDER BY position")
    suspend fun keys(setlistId: Long): List<PieceKey>

    /** The pieces' file ids, in order: for a check that doesn't care which ensemble. */
    @Query("SELECT fileId FROM setlist_entry WHERE setlistId = :setlistId ORDER BY position")
    suspend fun fileIds(setlistId: Long): List<String>

    @Query("DELETE FROM setlist_entry WHERE setlistId = :setlistId")
    suspend fun clear(setlistId: Long)

    /** [fileId] of ensemble [ensembleId] out of every setlist: it was deleted. */
    @Query("DELETE FROM setlist_entry WHERE ensembleId = :ensembleId AND fileId = :fileId")
    suspend fun removeEverywhere(ensembleId: Long, fileId: String)

    /**
     * The parts of ensemble [ensembleId] I imported out of every setlist: the ensemble goes, and they can't come back.
     * Its parts from Drive stay in their setlists, to come back with the folder (see `EnsembleFileDao.replace`).
     */
    @Query(
        "DELETE FROM setlist_entry WHERE ensembleId = :ensembleId " +
            "AND fileId IN (SELECT fileId FROM ensemble_file WHERE ensembleId = :ensembleId AND imported = 1)",
    )
    suspend fun removeImportsOf(ensembleId: Long)

    @Insert
    suspend fun addEntries(entries: List<SetlistEntry>)

    /** The setlist's pieces, in this order, in one go. */
    @Transaction
    suspend fun setPieces(setlistId: Long, keys: List<PieceKey>) {
        clear(setlistId)
        addEntries(keys.distinct().mapIndexed { i, key -> SetlistEntry(setlistId, key.ensembleId, key.fileId, i) })
    }

    // Each change starts from the pieces as stored, inside one transaction: two quick changes can't undo each other.

    /** [keys] at the end. */
    @Transaction
    suspend fun addPieces(setlistId: Long, keys: List<PieceKey>) = setPieces(setlistId, keys(setlistId) + keys)

    @Transaction
    suspend fun removePiece(setlistId: Long, key: PieceKey) = setPieces(setlistId, keys(setlistId) - key)

    /**
     * The stored pieces put in [order]: only reordered, never added to or taken from. One not in [order] (added
     * meanwhile) keeps its place at the end.
     */
    @Transaction
    suspend fun reorder(setlistId: Long, order: List<PieceKey>) {
        val now = keys(setlistId)
        setPieces(setlistId, order.filter { it in now } + now.filter { it !in order })
    }
}

/** [items] with the one at [from] moved to [to], the rest keeping their order. Out of range: unchanged. */
fun <T> List<T>.moved(from: Int, to: Int): List<T> {
    if (from !in indices || to !in indices || from == to) return this
    return toMutableList().apply { add(to, removeAt(from)) }
}
