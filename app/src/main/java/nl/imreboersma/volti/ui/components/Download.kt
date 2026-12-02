package nl.imreboersma.volti.ui.components

import nl.imreboersma.volti.drive.SyncState

/** A sheet's place in what is being downloaded. */
enum class Download { Now, Waiting }

/** [fileId]'s download: now (whatever for: [downloading] holds them all), waiting its turn in the sync, or none. */
fun downloadOf(fileId: String, sync: SyncState, downloading: Set<String>): Download? = when {
    fileId in downloading -> Download.Now
    sync is SyncState.Downloading && fileId in sync.waiting -> Download.Waiting
    else -> null
}
