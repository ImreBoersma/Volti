package nl.imreboersma.volti.annotate

import androidx.core.net.toUri
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import nl.imreboersma.volti.db.localKey

/** The borders between lines that I corrected on the open score, loaded and saved with my marks. */
class LineBorderMarks(private val dao: AnnotationDao) {
    private val flow = MutableStateFlow<Map<Int, List<Float>>>(emptyMap())

    /** Per page where I put the borders between its lines (see [LineBorders]). */
    val borders: StateFlow<Map<Int, List<Float>>> = flow.asStateFlow()

    /** The score and the version (md5) of its file. Null until loaded, and then nothing is kept. */
    private var score: Pair<String, String>? = null

    suspend fun load(scoreKey: String, uri: String) {
        // The md5 of the file: a local key is made of it, and Volti's copy of any other file is named by it.
        val version = if (scoreKey.startsWith(localKey(""))) {
            scoreKey.removePrefix(localKey(""))
        } else {
            uri.toUri().lastPathSegment.orEmpty().removeSuffix(".pdf")
        }
        flow.value = dao.linesForScore(scoreKey, version).associate { it.page to it.borders }
        score = scoreKey to version
    }

    /** The borders between the lines of page [page], as I put them. Null: as Volti finds them. */
    fun set(page: Int, borders: List<Float>?) {
        val (key, version) = score ?: return
        flow.update { if (borders == null) it - page else it + (page to borders) }
        MarkWrites.write {
            if (borders == null) {
                dao.removeLines(key, version, page)
            } else {
                dao.setLines(LineBorders(key, version, page, borders.joinToString(",")))
            }
        }
    }
}
