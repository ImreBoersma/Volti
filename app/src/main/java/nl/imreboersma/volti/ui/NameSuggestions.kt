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
import nl.imreboersma.volti.data.Credits
import nl.imreboersma.volti.data.NameFormat
import nl.imreboersma.volti.data.ReaderSettingsStore
import nl.imreboersma.volti.data.cleanName
import nl.imreboersma.volti.data.parseInstrument
import nl.imreboersma.volti.data.readCredits
import nl.imreboersma.volti.db.EnsembleFile
import nl.imreboersma.volti.db.VoltiDatabase
import nl.imreboersma.volti.drive.Syncer
import nl.imreboersma.volti.render.openIsolated

/** What Rename suggests for [fileId]: [name], or null when the page gives none. Until [done], Volti still reads. */
data class NameSuggestion(val fileId: String, val name: String? = null, val done: Boolean = false)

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
            val name = read(file)?.let { suggestedName(it, file.name, settings.settings.first().nameFormat) }
            _state.value = NameSuggestion(file.fileId, name, done = true)
        }
    }

    /** Rename closed: what it still read is of no use. A download that started goes on, as the sync's do. */
    fun stop() {
        reading?.cancel()
        reading = null
        _state.value = null
    }

    /** What the first page says, or null when the part is not here and does not download, or has no text. */
    @Suppress("TooGenericExceptionCaught")
    private suspend fun read(file: EnsembleFile): Credits? {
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
                    readCredits(doc.pageText(0).ifEmpty { doc.readText(0) })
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

/**
 * The name for a part whose first page says [credits]. Without a title, the page says too little, and the cleaned
 * file name is better: null. Without a part, the part comes from the last piece of the file name, if it names an
 * instrument ("Farandole - Hoorn 1.pdf").
 */
fun suggestedName(credits: Credits, fileName: String, format: NameFormat): String? {
    if (credits.title == null) return null
    val part = credits.part ?: cleanName(
        fileName,
    ).substringAfterLast(" - ").takeIf { parseInstrument(it).family != null }
    return format.name(credits.copy(part = part))
}
