package nl.imreboersma.volti.ui

import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import nl.imreboersma.volti.Reader
import nl.imreboersma.volti.db.EnsembleFile
import nl.imreboersma.volti.db.VoltiDatabase
import nl.imreboersma.volti.drive.DriveProblem
import nl.imreboersma.volti.drive.Syncer

/** Why part [fileId] of ensemble [ensembleId] did not open. Its row, where I tapped, shows it. */
data class OpenProblem(val ensembleId: Long, val fileId: String, val problem: DriveProblem) {
    fun isFor(file: EnsembleFile) = file.ensembleId == ensembleId && file.fileId == fileId
}

/** A part of ensemble [ensembleId] ready to open in the reader: its PDF on the device and its marks' key. */
data class ToOpen(val uri: String, val scoreKey: String, val ensembleId: Long) {
    fun reader() = Reader(uri, scoreKey, ensembleId = ensembleId)
}

/**
 * Opens a part of an ensemble for a screen that lists parts: the parts of one ensemble, or my parts from every
 * ensemble. Tells [onProblem] why it did not open, and null when a new open starts.
 */
class PartOpener(
    private val scope: CoroutineScope,
    private val db: VoltiDatabase,
    private val syncer: Syncer,
    private val onProblem: (OpenProblem?) -> Unit,
) {
    /**
     * Opens the newest version on the device, after it is recorded as the one I saw. From then on it is kept, also
     * when a later sync brings a newer one. A file that is not here downloads first, beside any other download. A
     * file that is here opens in the meantime. A download not done when another file opened opens nothing at its end
     * (the screen is not shown any more). The sync stops before the reader shows. No sync runs while I read.
     */
    fun open(file: EnsembleFile) {
        val key = file.ensembleId to file.fileId
        latest = key
        if (key in fetching) return // A second tap on the same file waits for the first.
        onProblem(null)
        opening[key] = scope.launch {
            // Through the store's lock also when it is here, so a sync cannot delete it between the tap and the reader.
            if (file.localMd5 == null) fetching += key
            // The second tap on a part that waits for Wi-Fi downloads it on mobile data.
            val anyway = key == waiting
            waiting = null
            val problem = try {
                syncer.fetch(file.ensembleId, file.fileId, open = true, anyway)
            } finally {
                fetching -= key
            }
            opening.remove(key)
            if (key != latest) return@launch // I tapped another in the meantime. That one opens. This one is here now.
            val here = db.files().all(file.ensembleId).firstOrNull { it.fileId == file.fileId }?.seenMd5
            when {
                problem != null -> {
                    if (problem == DriveProblem.WaitsForWifi) waiting = key
                    onProblem(OpenProblem(file.ensembleId, file.fileId, problem))
                }

                here != null -> _toOpen.value = ToOpen(
                    Uri.fromFile(syncer.fileFor(here)).toString(),
                    file.scoreKey,
                    file.ensembleId,
                )
            }
        }
    }

    /** Downloads pause while I read. A download to open a file stops too (Volti deletes its copy). */
    fun stop() {
        opening.values.toList().forEach { it.cancel() }
        opening.clear()
        latest = null
        waiting = null // A tap after I come back asks again.
        _toOpen.value = null
    }

    private val _toOpen = MutableStateFlow<ToOpen?>(null)

    /**
     * The part to open, after it is here. It is kept until a screen opens it, so a screen made again after the tablet
     * turned opens it too. It is not a call into the screen that I tapped, because that screen can be gone by then.
     */
    val toOpen: StateFlow<ToOpen?> = _toOpen.asStateFlow()

    /** The reader for [toOpen] is on its way. */
    fun opened() {
        _toOpen.value = null
    }

    private val fetching = mutableSetOf<Pair<Long, String>>()

    /** The part that said it waits for Wi-Fi. A tap on it again downloads it now. */
    private var waiting: Pair<Long, String>? = null

    /** The file that I tapped last. Only it opens, also when the download of another file that I tapped ends first. */
    private var latest: Pair<Long, String>? = null

    /** Downloads to open a file. They stop with the screen, as the sync does. */
    private val opening = mutableMapOf<Pair<Long, String>, Job>()
}

/** Opens what [opener] has ready, with [onOpen], while this screen is the one I see. */
@Composable
fun OpenWhenReady(opener: PartOpener, onOpen: (ToOpen) -> Unit) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val open by rememberUpdatedState(onOpen)
    LaunchedEffect(opener, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            opener.toOpen.filterNotNull().collect {
                opener.opened()
                open(it)
            }
        }
    }
}
