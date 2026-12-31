package nl.imreboersma.volti.annotate

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlin.math.hypot

/**
 * One pen stroke on one page of a score. [scoreKey] tells which score: `file:<file id>` for an ensemble's, so a new
 * version keeps it. `local:<md5>` for a local file, so a rename keeps it. [inputs] are the input points of the stroke
 * in page units, in the format of androidx.ink. The stroke is drawn again from those, its [color] and [size].
 */
@Entity(tableName = "annotation_stroke", indices = [Index(value = ["scoreKey"])])
data class AnnotationStroke(
    @PrimaryKey val id: String,
    val scoreKey: String,
    val page: Int,
    val color: Int,
    val size: Float,
    val inputs: ByteArray,
) {
    // A ByteArray compares by identity. The id makes a stroke the same one.
    override fun equals(other: Any?) = other is AnnotationStroke && other.id == id
    override fun hashCode() = id.hashCode()
}

/**
 * A music symbol stamped on a page: which one ([Symbol] by name), its centre in page units, and its colour. Or a
 * [text] that I typed, such as "2x": then [symbol] is [TEXT_MARK], and x and y are where the text starts, at the middle
 * of its height.
 */
@Entity(tableName = "annotation_symbol", indices = [Index(value = ["scoreKey"])])
data class AnnotationSymbol(
    @PrimaryKey val id: String,
    val scoreKey: String,
    val page: Int,
    val symbol: String,
    val x: Float,
    val y: Float,
    val color: Int,
    @ColumnInfo(defaultValue = "NULL") val text: String? = null,
) {
    val isText get() = symbol == TEXT_MARK
}

/** The stored name of a text. Not a [Symbol]: an older Volti skips it, as it skips each name that it does not know. */
const val TEXT_MARK = "Text"

/** The height of a text in page units: about that of a dynamic marking. It scales with the page, as a stamp does. */
const val TEXT_SIZE = 28f

/** About how wide a letter of a text is, as a part of [TEXT_SIZE]. Enough to find a text with a tap or the rubber. */
private const val LETTER_WIDTH = 0.6f

/** Whether [at] is on text [mark], or within [radius] of it. All in page units. */
fun touchesText(mark: AnnotationSymbol, at: Point, radius: Float): Boolean {
    val width = TEXT_SIZE * LETTER_WIDTH * (mark.text?.length ?: 0)
    return at.x in mark.x - radius..mark.x + width + radius &&
        at.y in mark.y - TEXT_SIZE / 2 - radius..mark.y + TEXT_SIZE / 2 + radius
}

/**
 * A jump that I set. A turn from [fromPage], where the D.S. (or D.C., repeat, To Coda) is, goes to [toPage], the
 * target. Both ends show where I placed them, in page units, in [color]. One row holds both ends, so a half-set jump
 * is not kept.
 */
@Entity(tableName = "annotation_jump", indices = [Index(value = ["scoreKey"])])
data class AnnotationJump(
    @PrimaryKey val id: String,
    val scoreKey: String,
    val fromPage: Int,
    val fromX: Float,
    val fromY: Float,
    val toPage: Int,
    val toX: Float,
    val toY: Float,
    val color: Int,
)

/**
 * Where the line falls in a half turn from page [page] with page [top] above it. It is [y] down [page], 0 to 1 of its
 * whole height, where I dragged it, between two systems. By both pages: from a page with a D.S., the page above is
 * the segno's the first time, the next page's the second time. Without one, the line is in the middle of the screen.
 */
@Entity(tableName = "annotation_half_turn", primaryKeys = ["scoreKey", "page", "top"])
data class AnnotationSplit(val scoreKey: String, val page: Int, val top: Int, val y: Float)

/**
 * Where I put the borders between the lines of page [page], when Volti cut them wrongly. [edges]: how far down the
 * page each is, 0 to 1, top to bottom, with commas; empty for one whole page. For one [version] of the file (its md5):
 * the lines of a new version lie elsewhere.
 */
@Entity(tableName = "line_borders", primaryKeys = ["scoreKey", "version", "page"])
data class LineBorders(val scoreKey: String, val version: String, val page: Int, val edges: String) {
    val borders get() = edges.split(',').mapNotNull { it.toFloatOrNull() }
}

/** The jumps in the order I read them, by where they start. This gives their numbers on the page and the turn order. */
fun inReadingOrder(jumps: Collection<AnnotationJump>): List<AnnotationJump> =
    jumps.sortedWith(compareBy({ it.fromPage }, { it.fromY }, { it.fromX }, { it.id }))

@Dao
interface AnnotationDao {
    @Query("SELECT * FROM annotation_stroke WHERE scoreKey = :scoreKey")
    suspend fun forScore(scoreKey: String): List<AnnotationStroke>

    @Insert
    suspend fun add(strokes: List<AnnotationStroke>)

    @Query("DELETE FROM annotation_stroke WHERE id IN (:ids)")
    suspend fun remove(ids: List<String>)

    @Query("SELECT * FROM annotation_symbol WHERE scoreKey = :scoreKey")
    suspend fun symbolsForScore(scoreKey: String): List<AnnotationSymbol>

    @Insert
    suspend fun addSymbols(symbols: List<AnnotationSymbol>)

    @Query("DELETE FROM annotation_symbol WHERE id IN (:ids)")
    suspend fun removeSymbols(ids: List<String>)

    @Query("SELECT * FROM annotation_jump WHERE scoreKey = :scoreKey")
    suspend fun jumpsForScore(scoreKey: String): List<AnnotationJump>

    @Insert
    suspend fun addJumps(jumps: List<AnnotationJump>)

    @Query("DELETE FROM annotation_jump WHERE id IN (:ids)")
    suspend fun removeJumps(ids: List<String>)

    @Query("DELETE FROM annotation_jump WHERE scoreKey = :scoreKey")
    suspend fun removeJumpsOf(scoreKey: String)

    @Query("UPDATE annotation_jump SET scoreKey = :to WHERE scoreKey = :from")
    suspend fun moveJumps(from: String, to: String)

    @Query("SELECT * FROM annotation_half_turn WHERE scoreKey = :scoreKey")
    suspend fun splitsForScore(scoreKey: String): List<AnnotationSplit>

    @Upsert
    suspend fun setSplit(split: AnnotationSplit)

    @Query("DELETE FROM annotation_half_turn WHERE scoreKey = :scoreKey")
    suspend fun removeSplitsOf(scoreKey: String)

    /** The score [to] already has its own lines. The line of a page stays where it is. */
    @Query("UPDATE OR IGNORE annotation_half_turn SET scoreKey = :to WHERE scoreKey = :from")
    suspend fun moveSplits(from: String, to: String)

    @Query("DELETE FROM annotation_stroke WHERE scoreKey = :scoreKey")
    suspend fun removeStrokesOf(scoreKey: String)

    @Query("DELETE FROM annotation_symbol WHERE scoreKey = :scoreKey")
    suspend fun removeSymbolsOf(scoreKey: String)

    @Query("UPDATE annotation_stroke SET scoreKey = :to WHERE scoreKey = :from")
    suspend fun moveStrokes(from: String, to: String)

    @Query("UPDATE annotation_symbol SET scoreKey = :to WHERE scoreKey = :from")
    suspend fun moveSymbols(from: String, to: String)

    @Query("SELECT * FROM line_borders WHERE scoreKey = :scoreKey AND version = :version")
    suspend fun linesForScore(scoreKey: String, version: String): List<LineBorders>

    @Upsert
    suspend fun setLines(lines: LineBorders)

    @Query("DELETE FROM line_borders WHERE scoreKey = :scoreKey AND version = :version AND page = :page")
    suspend fun removeLines(scoreKey: String, version: String, page: Int)

    @Query("DELETE FROM line_borders WHERE scoreKey = :scoreKey")
    suspend fun removeLinesOf(scoreKey: String)

    @Query("UPDATE OR IGNORE line_borders SET scoreKey = :to WHERE scoreKey = :from")
    suspend fun moveLines(from: String, to: String)

    /** Every mark on score [from] onto score [to]. A local file that I import keeps what I wrote on it. */
    @Transaction
    suspend fun moveScore(from: String, to: String) {
        moveStrokes(from, to)
        moveSymbols(from, to)
        moveJumps(from, to)
        moveSplits(from, to)
        removeSplitsOf(from) // Those [to] had already.
        moveLines(from, to)
        removeLinesOf(from)
    }

    /** Every mark on a score. */
    @Transaction
    suspend fun removeScore(scoreKey: String) {
        removeStrokesOf(scoreKey)
        removeSymbolsOf(scoreKey)
        removeJumpsOf(scoreKey)
        removeSplitsOf(scoreKey)
        removeLinesOf(scoreKey)
    }
}

/** Whether a stroke through [points] passes within [radius] of [at]: the rubber touches it. All in page units. */
fun touches(points: List<Point>, at: Point, radius: Float): Boolean {
    if (points.size == 1) return hypot(points[0].x - at.x, points[0].y - at.y) <= radius
    return points.zipWithNext().any { (a, b) -> distanceToSegment(at, a, b) <= radius }
}

/** Whether the rubber at [at], [radius] wide, touches a symbol centred on [center]. All in page units. */
fun touchesSymbol(center: Point, at: Point, radius: Float) = hypot(
    center.x - at.x,
    center.y - at.y,
) <= radius + SYMBOL_SIZE / 2

private fun distanceToSegment(p: Point, a: Point, b: Point): Float {
    val dx = b.x - a.x
    val dy = b.y - a.y
    val length2 = dx * dx + dy * dy
    val t = if (length2 == 0f) 0f else (((p.x - a.x) * dx + (p.y - a.y) * dy) / length2).coerceIn(0f, 1f)
    return hypot(p.x - (a.x + t * dx), p.y - (a.y + t * dy))
}
