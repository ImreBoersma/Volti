package nl.imreboersma.volti.ui

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import nl.imreboersma.volti.Diagnostics
import nl.imreboersma.volti.R
import nl.imreboersma.volti.data.Credits
import nl.imreboersma.volti.data.NameFormat
import nl.imreboersma.volti.data.NameLearning
import nl.imreboersma.volti.data.ReaderSettingsStore
import nl.imreboersma.volti.data.TextLine
import nl.imreboersma.volti.data.Writes
import nl.imreboersma.volti.data.cleanName
import nl.imreboersma.volti.data.corrected
import nl.imreboersma.volti.data.parseInstrument
import nl.imreboersma.volti.data.partNotation
import nl.imreboersma.volti.data.readCredits
import nl.imreboersma.volti.data.scanLine
import nl.imreboersma.volti.db.EnsembleFile
import nl.imreboersma.volti.db.NameParts
import nl.imreboersma.volti.db.VoltiDatabase
import nl.imreboersma.volti.drive.Syncer
import nl.imreboersma.volti.render.openIsolated

/**
 * What Rename suggests for [fileId]: [name] and its [parts], or null when the page gives none. Until [done], Volti still
 * reads. [scan]: OCR read the name from a picture, so it can have a wrong letter, and I check it. Then [read] is what OCR
 * read, before my corrections, and [format] made [name] of it: what I save teaches Rename.
 */
data class NameSuggestion(
    val fileId: String,
    val name: String? = null,
    val done: Boolean = false,
    val scan: Boolean = false,
    val read: Credits? = null,
    val format: NameFormat = NameFormat.COMPOSER_TITLE_PART,
    val parts: NameParts? = null,
)

/**
 * The name that Rename suggests for a part without a name of my own, in my format, from its first page. A Drive part
 * that is not on the device downloads first. It is a class in the ViewModel of each screen with Rename, as
 * [PartOpener] is.
 */
class NameSuggestions(
    private val scope: CoroutineScope,
    context: Context,
    private val db: VoltiDatabase,
    private val syncer: Syncer,
) {
    private val app = context.applicationContext
    private val settings = ReaderSettingsStore(app)
    private val learning = NameLearning(app)
    private val _state = MutableStateFlow<NameSuggestion?>(null)
    val state: StateFlow<NameSuggestion?> = _state.asStateFlow()
    private var reading: Job? = null

    /**
     * Reads [file] again each time Rename opens, so a new format or a new version of the part counts. Not for a part
     * with a name of my own: Rename then shows that name, as before.
     */
    fun suggest(file: EnsembleFile) {
        stop()
        if (file.displayName != null) return
        _state.value = NameSuggestion(file.fileId)
        reading = scope.launch {
            val format = settings.settings.first().nameFormat
            val (credits, scan) = read(file) ?: (null to false)
            val named = credits?.let { namedCredits(it, file.name, app::instrumentName) }
            val shown = if (scan) named?.corrected(learning.lessons.first().corrections) else named
            _state.value = NameSuggestion(
                file.fileId,
                shown?.let(format::name),
                done = true,
                scan = scan,
                read = named?.takeIf { scan },
                format = format,
                parts = shown?.title?.let { NameParts(it, shown.composer ?: shown.artist, shown.arranger, shown.part) },
            )
        }
    }

    /** Rename closed: what it still read is of no use. A download that started goes on, as the sync's do. */
    fun stop() {
        reading?.cancel()
        reading = null
        _state.value = null
    }

    /** [lines] that OCR read on a scan, without the stamps that I removed from a name before. */
    private suspend fun withoutStamps(lines: List<TextLine>): List<TextLine> {
        val stamps = learning.lessons.first().stamps
        return lines.filterNot { scanLine(it.text) in stamps }
    }

    /**
     * I saved [saved] where Rename suggested [suggestion]. For a name read from a scan, Volti learns the line that I
     * replaced and what I corrected, for the next scan.
     */
    fun learn(suggestion: NameSuggestion, saved: String) {
        val read = suggestion.read ?: return
        Writes.launch { learning.learn(read, suggestion.format, saved) }
    }

    /**
     * What the first page says, and if OCR read it from a scan. Null when the part is not here and does not download,
     * or when the renderer fails.
     */
    @Suppress("TooGenericExceptionCaught")
    private suspend fun read(file: EnsembleFile): Pair<Credits, Boolean>? {
        suspend fun here() = db.files().all(file.ensembleId).firstOrNull { it.fileId == file.fileId }?.localMd5
            ?.takeIf { withContext(Dispatchers.IO) { syncer.fileFor(it).exists() } }
        // A part on the device needs no Google, so this works offline and asks no sign-in.
        val md5 = here() ?: if (syncer.fetch(file.ensembleId, file.fileId, open = false) == null) here() else null
        if (md5 == null) return null
        return withContext(Dispatchers.IO) {
            // A PDF is untrusted: whatever the renderer throws, Rename keeps the file name.
            try {
                openIsolated(app, Uri.fromFile(syncer.fileFor(md5))).use { doc ->
                    // A scan has no text: then OCR reads the top of its first page.
                    val text = doc.pageText(0)
                    val scan = text.isEmpty()
                    readCredits(if (scan) withoutStamps(doc.readText(0)) else text, scan) to scan
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Diagnostics.w("Can't read the first page for Rename", e)
                null
            }
        }
    }
}

/** The instruments as the rules name them, in Volti's language. */
private val INSTRUMENTS = mapOf(
    "horn" to R.string.instrument_horn,
    "clarinet" to R.string.instrument_clarinet,
    "trumpet" to R.string.instrument_trumpet,
    "cornet" to R.string.instrument_cornet,
    "flugelhorn" to R.string.instrument_flugelhorn,
    "trombone" to R.string.instrument_trombone,
    "euphonium" to R.string.instrument_euphonium,
    "tuba" to R.string.instrument_tuba,
    "flute" to R.string.instrument_flute,
    "piccolo" to R.string.instrument_piccolo,
    "oboe" to R.string.instrument_oboe,
    "bassoon" to R.string.instrument_bassoon,
    "saxophone" to R.string.instrument_saxophone,
    "violin" to R.string.instrument_violin,
    "viola" to R.string.instrument_viola,
    "cello" to R.string.instrument_cello,
    "double bass" to R.string.instrument_double_bass,
)

private val VOICES = mapOf(
    "soprano" to R.string.voice_soprano,
    "alto" to R.string.voice_alto,
    "tenor" to R.string.voice_tenor,
    "baritone" to R.string.voice_baritone,
    "bass" to R.string.voice_bass,
)

/** An instrument in Volti's language, from its [voice] and [family] as the rules name them: "Alto Saxophone". */
internal fun Context.instrumentName(voice: String?, family: String): String {
    val name = INSTRUMENTS[family]?.let(::getString) ?: family
    val voiceName = voice?.let(VOICES::get)?.let(::getString) ?: return name
    val lower = resources.getBoolean(R.bool.voiced_instrument_lower_case)
    return getString(
        R.string.voiced_instrument,
        voiceName,
        if (lower) name.lowercase(resources.configuration.locales[0]) else name,
    )
}

/**
 * The name for a part whose first page says [credits]. Without a title, the page says too little, and the cleaned
 * file name is better: null. Without a part, the part comes from the last piece of the file name, if it names an
 * instrument ("Farandole - Hoorn 1.pdf"). The part is in one notation ([partNotation]), with [instrument] for the
 * words of the instrument.
 */
fun suggestedName(
    credits: Credits,
    fileName: String,
    format: NameFormat,
    instrument: (voice: String?, family: String) -> String,
): String? = namedCredits(credits, fileName, instrument)?.let(format::name)

/** [credits] as [suggestedName] puts them in the name, or null. */
private fun namedCredits(
    credits: Credits,
    fileName: String,
    instrument: (voice: String?, family: String) -> String,
): Credits? {
    if (credits.title == null) return null
    val part = credits.part ?: cleanName(
        fileName,
    ).substringAfterLast(" - ").takeIf { parseInstrument(it).family != null }
    return credits.copy(part = part?.let { partNotation(it, instrument) })
}
