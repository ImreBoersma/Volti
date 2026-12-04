package nl.imreboersma.volti.ui.components

import nl.imreboersma.volti.drive.SyncState

/** The place of a sheet in the downloads. */
enum class Download { Now, Waiting }

/** The download of [fileId]: now (for any reason, [downloading] holds them all), in the queue of the sync, or none. */
fun downloadOf(fileId: String, sync: SyncState, downloading: Set<String>): Download? = when {
    fileId in downloading -> Download.Now
    sync is SyncState.Downloading && fileId in sync.waiting -> Download.Waiting
    else -> null
}
