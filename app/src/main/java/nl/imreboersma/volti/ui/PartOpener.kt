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
import nl.imreboersma.volti.db.EnsembleFile
import nl.imreboersma.volti.db.VoltiDatabase
import nl.imreboersma.volti.drive.DriveProblem
import nl.imreboersma.volti.drive.Syncer

/** Why part [fileId] of ensemble [ensembleId] couldn't be opened: said on its row, where I tapped. */
data class OpenProblem(val ensembleId: Long, val fileId: String, val problem: DriveProblem) {
    fun isFor(file: EnsembleFile) = file.ensembleId == ensembleId && file.fileId == fileId
}

/** A part ready to open in the reader: its PDF on the device and its marks' key. */
data class ToOpen(val uri: String, val scoreKey: String)

/**
 * Opens an ensemble's part for a screen that lists parts: an ensemble's own, or my parts from every ensemble. Tells
 * [onProblem] why it didn't open, and null as a new open starts.
 */
class PartOpener(
    private val scope: CoroutineScope,
    private val db: VoltiDatabase,
    private val syncer: Syncer,
    private val onProblem: (OpenProblem?) -> Unit,
) {
    /**
     * Opens the newest version on the device, once it is recorded as the one I saw: from then on it is kept, also
     * while a later sync brings a newer one. One that isn't here is downloaded first, beside any other download: a
     * file that is here opens meanwhile. One still downloading when another opened opens nothing when it's done (the
     * screen isn't showing any more). The sync has stopped by the time the reader shows: none runs while reading.
     */
    fun open(file: EnsembleFile) {
        val key = file.ensembleId to file.fileId
        latest = key
        if (key in fetching) return // A second tap on the same file waits for the first.
        onProblem(null)
        opening[key] = scope.launch {
            // Through the store's lock also when it is here, so a sync can't delete it between the tap and the reader.
            if (file.localMd5 == null) fetching += key
            val problem = try {
                syncer.fetch(file.ensembleId, file.fileId, open = true)
            } finally {
                fetching -= key
            }
            opening.remove(key)
            if (key != latest) return@launch // I tapped another meanwhile: that one opens, this one is here now.
            val here = db.files().all(file.ensembleId).firstOrNull { it.fileId == file.fileId }?.seenMd5
            when {
                problem != null -> onProblem(OpenProblem(file.ensembleId, file.fileId, problem))
                here != null -> _toOpen.value = ToOpen(Uri.fromFile(syncer.fileFor(here)).toString(), file.scoreKey)
            }
        }
    }

    /** Downloads pause while reading: one still going to open a file stops too (its copy is cleaned up). */
    fun stop() {
        opening.values.toList().forEach { it.cancel() }
        opening.clear()
        latest = null
        _toOpen.value = null
    }

    private val _toOpen = MutableStateFlow<ToOpen?>(null)

    /**
     * The part to open, once it is here: kept until a screen opens it, so one made again as the tablet turned
     * opens it too. Not a call into the screen that tapped: that one can be gone by then.
     */
    val toOpen: StateFlow<ToOpen?> = _toOpen.asStateFlow()

    /** The reader for [toOpen] is on its way. */
    fun opened() {
        _toOpen.value = null
    }

    private val fetching = mutableSetOf<Pair<Long, String>>()

    /** The file I tapped last: only it opens, also when another one I tapped finishes downloading first. */
    private var latest: Pair<Long, String>? = null

    /** Downloads to open a file: they stop with the screen, as the sync does. */
    private val opening = mutableMapOf<Pair<Long, String>, Job>()
}

/** Opens what [opener] has ready, with [onOpen], while this screen is the one I see. */
@Composable
fun OpenWhenReady(opener: PartOpener, onOpen: (uri: String, scoreKey: String) -> Unit) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val open by rememberUpdatedState(onOpen)
    LaunchedEffect(opener, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            opener.toOpen.filterNotNull().collect {
                opener.opened()
                open(it.uri, it.scoreKey)
            }
        }
    }
}
