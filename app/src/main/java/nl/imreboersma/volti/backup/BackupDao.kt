package nl.imreboersma.volti.backup

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import androidx.room.Upsert
import nl.imreboersma.volti.annotate.AnnotationJump
import nl.imreboersma.volti.annotate.AnnotationSplit
import nl.imreboersma.volti.annotate.AnnotationStroke
import nl.imreboersma.volti.annotate.AnnotationSymbol
import nl.imreboersma.volti.annotate.LineBorders
import nl.imreboersma.volti.db.Ensemble
import nl.imreboersma.volti.db.EnsembleFile
import nl.imreboersma.volti.db.FileName
import nl.imreboersma.volti.setlist.Setlist
import nl.imreboersma.volti.setlist.SetlistEntry

/** Everything I made, read and written whole: for a backup and a restore. */
@Dao
interface BackupDao {
    @Query("SELECT * FROM ensemble")
    suspend fun ensembles(): List<Ensemble>

    @Query("SELECT * FROM ensemble_file")
    suspend fun files(): List<EnsembleFile>

    @Query("SELECT * FROM file_name")
    suspend fun names(): List<FileName>

    @Query("SELECT * FROM annotation_stroke")
    suspend fun strokes(): List<AnnotationStroke>

    @Query("SELECT * FROM annotation_symbol")
    suspend fun symbols(): List<AnnotationSymbol>

    @Query("SELECT * FROM annotation_jump")
    suspend fun jumps(): List<AnnotationJump>

    @Query("SELECT * FROM annotation_half_turn")
    suspend fun splits(): List<AnnotationSplit>

    @Query("SELECT * FROM line_borders")
    suspend fun lines(): List<LineBorders>

    @Query("SELECT * FROM setlist")
    suspend fun setlists(): List<Setlist>

    @Query("SELECT * FROM setlist_entry ORDER BY setlistId, position")
    suspend fun entries(): List<SetlistEntry>

    @Insert
    suspend fun insert(ensemble: Ensemble): Long

    @Update
    suspend fun update(ensemble: Ensemble)

    @Upsert
    suspend fun upsertFiles(files: List<EnsembleFile>)

    @Upsert
    suspend fun upsertNames(names: List<FileName>)

    @Upsert
    suspend fun upsertStrokes(strokes: List<AnnotationStroke>)

    @Upsert
    suspend fun upsertSymbols(symbols: List<AnnotationSymbol>)

    @Upsert
    suspend fun upsertJumps(jumps: List<AnnotationJump>)

    @Upsert
    suspend fun upsertSplits(splits: List<AnnotationSplit>)

    @Upsert
    suspend fun upsertLines(lines: List<LineBorders>)

    @Insert
    suspend fun insert(setlist: Setlist): Long

    @Query("DELETE FROM setlist_entry WHERE setlistId = :setlistId")
    suspend fun clearPieces(setlistId: Long)

    @Insert
    suspend fun insertPieces(pieces: List<SetlistEntry>)
}
