package nl.imreboersma.volti.drive

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.database.sqlite.SQLiteFullException
import android.net.Uri
import android.os.SystemClock
import android.os.storage.StorageManager
import android.provider.OpenableColumns
import androidx.annotation.VisibleForTesting
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import nl.imreboersma.volti.Diagnostics
import nl.imreboersma.volti.annotate.MarkWrites
import nl.imreboersma.volti.backup.Backups
import nl.imreboersma.volti.data.FolderStore
import nl.imreboersma.volti.data.WIFI_ONLY
import nl.imreboersma.volti.data.dataStore
import nl.imreboersma.volti.data.notSaved
import nl.imreboersma.volti.db.Ensemble
import nl.imreboersma.volti.db.EnsembleFile
import nl.imreboersma.volti.db.VoltiDatabase
import nl.imreboersma.volti.db.localKey
import nl.imreboersma.volti.setlist.MAX_SETLISTS
import nl.imreboersma.volti.setlist.MAX_SHARED_BYTES
import nl.imreboersma.volti.setlist.isSetlist
import nl.imreboersma.volti.setlist.sharedSetlistDir
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong

sealed interface SyncState {
    data object Idle : SyncState
    data object Listing : SyncState

    /** File [done] of [total]. [now] downloads at this time, and [waiting] download later in this sync. */
    data class Downloading(
        val done: Int,
        val total: Int,
        val now: String? = null,
        val waiting: Set<String> = emptySet(),
    ) : SyncState

    /**
     * [stopped]: the folder was too big to list completely. [failed]: the downloads that the next sync tries again.
     * [noSpace]: they failed because the device is full. [waiting]: the downloads that wait for Wi-Fi (#122).
     */
    data class Done(val stopped: Boolean, val failed: Int, val noSpace: Boolean = false, val waiting: Int = 0) :
        SyncState
    data class Failed(val problem: DriveProblem) : SyncState
}

/** Drive refused the request. The file or folder is not there, or it is not shared with this account. */
private val NO_ACCESS = setOf(HttpURLConnection.HTTP_FORBIDDEN, HttpURLConnection.HTTP_NOT_FOUND)

/**
 * Why Volti could not download a file, from what [e] says. Volti checks for a refusal here (a full device) before a
 * network error, because a refusal is an IOException too. The errors of Play services (for example, offline with an
 * expired token) mean no connection.
 */
internal fun downloadProblem(e: Exception): DriveProblem = when (e) {
    is DriveException -> if (e.status in NO_ACCESS) DriveProblem.FileGone else DriveProblem.DriveError(e.status)
    is DownloadRejected -> DriveProblem.Rejected(e.reason)
    else -> DriveProblem.Unreachable
}

/** How often Volti checks that a copy from another app still receives data. */
private const val STALL_CHECK_MS = 1_000L

/** How long a copy from another app waits for the import. After this time, Volti deletes it. */
private const val INCOMING_KEPT_MS = 24 * 60 * 60 * 1000L

/**
 * A PDF that Volti copied from another app, before the import. It has its [name] in that app, its [copy] next to the
 * store (a file name) and its [md5]. [folders] are its subfolders below the folder that I imported (none for a file).
 */
@Serializable
data class Incoming(val name: String, val copy: String, val md5: String, val folders: List<String> = emptyList())

/**
 * What one [Syncer.receive] copied, and what it could not copy, with the reason. Volti keeps it as [batch], a file
 * next to the copies. Thus a route carries only its id for any number of PDFs, and it outlives the process.
 * [oldFolder]: the folder that Volti read in place before. Volti releases it after this import.
 */
@Serializable
data class Received(
    val batch: String,
    val incoming: List<Incoming>,
    val problems: List<Pair<String, Rejection>>,
    val oldFolder: Boolean = false,
)

enum class ImportStep { Copying, Importing }

/** A share that Volti copied as [batch]. [dropped] of its files were more than the maximum for one share. */
data class Shared(val batch: String, val dropped: Int)

/** How far an import is: [done] of [total] files in [step]. */
data class ImportProgress(val step: ImportStep, val done: Int, val total: Int)

/** The name that another app gives a file. Without a name from the app, the end of the address of the file. */
@Suppress("TooGenericExceptionCaught") // Another app's provider can fail in any way.
fun displayName(resolver: ContentResolver, uri: Uri): String {
    // The provider of each app answers this, but it can also throw.
    val name = try {
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }
    } catch (e: Exception) {
        Diagnostics.w("Can't read a shared PDF's name", e) // Then Volti uses the file name from its link.
        null
    }
    return name ?: uri.lastPathSegment ?: "Imported.pdf"
}

/** An automatic sync skips an ensemble synced this recently. When I go back and forth, Drive gets no new request. */
const val RESYNC_AFTER_MS = 60_000L

/**
 * Syncs ensembles with Drive, one at a time, for the whole app. The home screen syncs all of them. The screen of an
 * ensemble syncs only that ensemble. It syncs only while one of those screens shows. They [stop] it when they go (to
 * the reader, or out of the app), so nothing syncs while I read or while Volti is in the background. A screen stops
 * only its own sync, because in a crossfade the next screen starts before the last one stops.
 *
 * A sync lists the folder, updates the rows (see [reconcile]) and downloads my parts. It also downloads new versions
 * of what I have opened, and deletes what nothing needs any more. Volti downloads any other file when I open it
 * ([fetch]).
 */
class Syncer private constructor(context: Context) {
    private val app = context.applicationContext
    private val db = VoltiDatabase.get(app)
    private val auth = DriveAuth(app)

    // filesDir, from the path of the data directory. The getter reads the disk, and the main thread makes Syncer.
    private val files = File(app.applicationInfo.dataDir, "files")

    /** What Android can make free for Volti's files. A test sets a full device here. */
    internal var freeBytes: () -> Long = {
        val storage = app.getSystemService(StorageManager::class.java)
        storage.getAllocatableBytes(storage.getUuidForPath(files))
    }
    private val store = PdfStore(File(files, "drive")) { freeBytes() }
    private val network = Metered(app)

    /** The network costs data. A test sets mobile data here. */
    internal var metered: () -> Boolean = { network.now() }

    /** Downloads only on Wi-Fi is on, and the network costs data. The list still syncs. */
    private suspend fun waitsForWifi() = app.dataStore.data.first()[WIFI_ONLY] == true && metered()

    /** Calls its argument once, when a network that does not cost data comes. A test calls it itself. */
    internal var whenFree: (() -> Unit) -> Unit = { network.whenFree(it) }

    /**
     * Wi-Fi came, or I turned downloads on Wi-Fi only off. The next sync runs, also if one ran a moment ago: else it
     * would still say that parts wait.
     */
    private var resync = false

    /**
     * When Wi-Fi comes, the sync of the ensembles that I see downloads what waits. While I read, or while Volti is not
     * on the screen, nothing syncs: the next sync does it.
     */
    private fun waitForWifi() = whenFree {
        scope.launch {
            val shown = owner
            if (shown == null) resync = true else sync(asked, shown, force = true)
        }
    }

    /** One sync, or clean-up, at a time. They share the store, and clean-up deletes what is not in use. */
    private val storeLock = Mutex()

    /**
     * The downloads of the sync and of my parts take turns, so Volti does not download a part twice. When I open a
     * file, it does not wait for them. They wait for it.
     */
    private val transfers = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate + notSaved)
    private var job: Job? = null
    private var asked: List<Long> = emptyList()
    private var owner: Any? = null

    /** I tapped Try again while a sync of the same ensembles ran. Volti syncs them again when that sync ends. */
    private var again: List<Long> = emptyList()

    private val _states = MutableStateFlow<Map<Long, SyncState>>(emptyMap())

    /** Per ensemble id. An ensemble that is not in the map is [SyncState.Idle]. */
    val states: StateFlow<Map<Long, SyncState>> = _states.asStateFlow()

    private val _consent = MutableStateFlow<PendingIntent?>(null)

    /** Google wants me to pick an account or agree first. The result goes to [consented]. */
    val consent: StateFlow<PendingIntent?> = _consent.asStateFlow()

    fun fileFor(md5: String): File = store.fileFor(md5)

    /** Backups share the store and its lock with syncs, so a restore adds its imported PDFs and rows together. */
    fun backups() = Backups(db, store, storeLock, app.dataStore)

    init {
        // After a day, Volti deletes the copies of shares that I never imported or discarded (the process ended at
        // the question).
        scope.launch(Dispatchers.IO) { store.clearIncoming(olderThan = System.currentTimeMillis() - INCOMING_KEPT_MS) }
        // When I turn downloads on Wi-Fi only off, the parts that wait come with the next sync.
        scope.launch {
            app.dataStore.data.map { it[WIFI_ONLY] == true }.distinctUntilChanged().drop(1)
                .collect { on -> if (!on) resync = true }
        }
    }

    /**
     * Syncs [ids] in turn for [owner], in place of any sync that runs at this time. Without [force], it skips the
     * ensembles that synced recently.
     */
    fun sync(ids: List<Long>, owner: Any, force: Boolean = false) {
        val forced = force || resync
        resync = false
        // Volti syncs these already (a second pull, or the library goes to the screen of an ensemble). Continue,
        // because a new start discards the file that is halfway through its download.
        if (job?.isActive == true && asked.containsAll(ids)) {
            this.owner = owner
            if (forced) again = (again + ids).distinct()
            return
        }
        job?.cancel()
        settle()
        asked = ids
        again = emptyList()
        this.owner = owner
        job = scope.launch { syncAll(ids, forced) }
            .also { it.invokeOnCompletion { stopped -> if (stopped == null) scope.launch { syncAgain() } } }
    }

    private suspend fun syncAll(ids: List<Long>, force: Boolean) {
        // First ask Drive about every ensemble, then download. The check is one short period, and after it every
        // ensemble shows what it will download.
        val listed = mutableListOf<Pair<Ensemble, Listed>>()
        for (id in ids) {
            val ensemble = due(id, force) ?: continue
            set(id, SyncState.Listing)
            when (val result = withAccess { token -> list(ensemble, token) }) {
                null -> return signedOut(id)

                // Volti waits for consent. The other ensembles wait too.
                is Outcome.Failed -> set(id, result.state)

                is Outcome.Ok -> {
                    listed += ensemble to result.value
                    set(id, planned(result.value))
                }
            }
        }
        for ((ensemble, plan) in listed) {
            when (val result = withAccess { token -> downloadAll(ensemble, plan, token) }) {
                null -> return signedOut(ensemble.id)
                is Outcome.Failed -> set(ensemble.id, result.state)
                is Outcome.Ok -> set(ensemble.id, result.value)
            }
        }
    }

    /** Syncs the ensembles that I tapped Try again for while the last sync ran, now that it is done. */
    private fun syncAgain() {
        val ids = again.takeIf { it.isNotEmpty() } ?: return
        again = emptyList()
        owner?.let { sync(ids, it, force = true) }
    }

    /** The request for consent stopped the sync. That ensemble says so, and the other ensembles are idle. */
    private fun signedOut(id: Long) {
        settle()
        set(id, SyncState.Failed(DriveProblem.SignedOut))
    }

    /** Nothing lists or downloads now, so no ensemble and no sheet says that it does. */
    private fun settle() = _states.update { states ->
        states.mapValues { (_, s) ->
            if (s is SyncState.Listing ||
                s is SyncState.Downloading
            ) {
                SyncState.Idle
            } else {
                s
            }
        }
    }

    /** Ensemble [id], if Volti must ask Drive about it now. It has a folder in Drive, and it did not sync recently. */
    private suspend fun due(id: Long, force: Boolean): Ensemble? {
        val ensemble = db.ensembles().get(id)?.takeIf { it.folderId != null } ?: return null // Only imports: no Drive.
        val last = ensemble.lastSynced
        val recent = last != null && System.currentTimeMillis() - last < RESYNC_AFTER_MS
        return ensemble.takeIf { force || !recent }
    }

    /** [owner] went away. Its sync stops. The next time, Volti deletes a download that is half done. */
    fun stop(owner: Any) {
        if (owner !== this.owner) return
        this.owner = null
        again = emptyList()
        job?.cancel()
        settle()
    }

    /** Google wants me to sign in again. The screens that need Drive offer it until I do ([consented]). */
    internal fun askToSignIn(intent: PendingIntent) {
        _consent.value = intent
    }

    /** I am back from the consent screen of Google. Continue with the request from before. */
    fun consented(data: Intent?) {
        if (auth.tokenFrom(data) == null) {
            // I left the screen of Google without consent. The sign-in option stays, not only Try again.
            asked.forEach { set(it, SyncState.Failed(DriveProblem.SignedOut)) }
            return
        }
        _consent.value = null
        owner?.let { sync(asked, it, force = true) }
    }

    /**
     * I left the ensemble at [time], so I saw what is in it now. This is here, not in the scope of the screen, because
     * that scope stops when the screen goes.
     */
    fun looked(id: Long, time: Long) {
        scope.launch { db.ensembles().looked(id, time) }
    }

    /**
     * Gets one file onto the device, because I open it or because I marked it mine. With [open], it also records the
     * file as opened in the same step, so no sync deletes it between the two. To open, a version on the device is
     * sufficient. A newer one comes with the sync, and offline the version here still opens. It never waits for the
     * download of another file, because a transfer holds nothing. Returns the problem if it fails, null when the file
     * is here.
     */
    @Suppress("TooGenericExceptionCaught") // Play services and the network fail in their own ways.
    suspend fun fetch(ensembleId: Long, fileId: String, open: Boolean, anyway: Boolean = false): DriveProblem? = try {
        // If the file is here and I only open it, Volti does not need Google. Thus it works offline.
        val file = storeLock.withLock {
            db.files().all(ensembleId).firstOrNull { it.fileId == fileId }?.also { file ->
                file.localMd5?.let { if (open) db.files().opened(ensembleId, fileId, it) }
            }
        }
        // Check that its file is there too. After a power cut, the row can say so when it is not. Then Volti
        // downloads it again.
        val here = file?.localMd5?.let { withContext(Dispatchers.IO) { store.has(it) } } == true
        when {
            here && (open || file?.imported == true) -> null

            file?.imported == true -> DriveProblem.ImportGone

            // An import was only ever on this device.
            else -> fromDrive(ensembleId, fileId, open, anyway)
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Diagnostics.w("Can't download a file", e)
        downloadProblem(e)
    }

    /**
     * Copies one PDF from another app, and stops when no data came for [stallMs]. Thus a stalled app delays only its
     * own file, and the rest of the share comes in. A slow app is fine while bytes continue to come. The copy runs
     * separately, because nothing can interrupt a blocked read in the other app. Thus it ends by itself, and Volti
     * deletes its half copy with the other leftovers.
     */
    private suspend fun receiveOne(resolver: ContentResolver, uri: Uri): Pair<File, String> {
        val lastBytes = AtomicLong(SystemClock.uptimeMillis())
        val copying = scope.async(Dispatchers.IO) {
            (resolver.openInputStream(uri) ?: throw IOException("Can't read a shared PDF")).use { input ->
                store.receive(input) { lastBytes.set(SystemClock.uptimeMillis()) }
            }
        }
        try {
            while (true) {
                withTimeoutOrNull(STALL_CHECK_MS) { copying.await() }?.let { return it }
                if (SystemClock.uptimeMillis() - lastBytes.get() > stallMs) throw IOException("A shared PDF stalled")
            }
        } finally {
            if (!copying.isCompleted) copying.cancel()
        }
    }

    /** How long a shared PDF may send nothing before it counts as unreadable. A test makes it short. */
    internal var stallMs = 30_000L

    private val _downloading = MutableStateFlow<Set<String>>(emptySet())

    /** The files that download now, by file id: for the sync, for a file I open, or for a file I marked mine. */
    val downloading: StateFlow<Set<String>> = _downloading.asStateFlow()

    private val _importing = MutableStateFlow<Map<Long, ImportProgress>>(emptyMap())

    /**
     * Per ensemble id, the progress of an import into it. This is here, not in a screen, because the import continues
     * when I leave. The screen that I return to still sees it.
     */
    val importing: StateFlow<Map<Long, ImportProgress>> = _importing.asStateFlow()

    private fun showImport(ensembleId: Long?, progress: ImportProgress?) {
        if (ensembleId == null) return
        _importing.update { if (progress == null) it - ensembleId else it + (ensembleId to progress) }
    }

    /** Deletes an imported file: its row, its place in setlists and its marks. The PDF goes at the next clean-up. */
    suspend fun delete(file: EnsembleFile) {
        if (!file.imported) return // The files of Drive appear and disappear with the folder.
        MarkWrites.flush() // Otherwise a mark on it that is still on its way would arrive after its marks are gone.
        storeLock.withLock {
            db.deleteImported(file)
            cleanUp() // An ensemble of imports never syncs, so its clean-up is here.
        }
    }

    /**
     * When I mark a file mine, Volti downloads it now, not at the next sync. This is here, so it continues when I
     * leave the screen. Not when I unmarked it meanwhile. A full device, a sign-in or mobile data with downloads only
     * on Wi-Fi stops the rest. The next sync
     * tries them, and says why they did not download.
     */
    internal val mine = MineDownloads(scope) { ensembleId, fileId ->
        transfers.withLock {
            val still = db.files().all(ensembleId).any { it.fileId == fileId && it.mine }
            val problem = if (still) fetch(ensembleId, fileId, open = false) else null
            problem !in setOf(
                DriveProblem.SignedOut,
                DriveProblem.Rejected(Rejection.NoSpace),
                DriveProblem.WaitsForWifi,
            )
        }
    }

    /** Only a part that I open, and then tap again ([anyway]), comes over mobile data when downloads wait for Wi-Fi. */
    private suspend fun fromDrive(ensembleId: Long, fileId: String, open: Boolean, anyway: Boolean): DriveProblem? {
        if (!anyway && waitsForWifi()) return DriveProblem.WaitsForWifi.also { if (!open) waitForWifi() }
        if (open) mine.reading(true) // To open: my parts' downloads wait, and it is not downloaded twice.
        return try {
            fetchWithAccess(ensembleId, fileId, open, retry = true)
        } finally {
            if (open) mine.reading(false)
        }
    }

    private suspend fun fetchWithAccess(
        ensembleId: Long,
        fileId: String,
        open: Boolean,
        retry: Boolean,
    ): DriveProblem? = when (val access = auth.authorize()) {
        is DriveAccess.NeedsConsent -> {
            askToSignIn(access.intent)
            DriveProblem.SignedOut
        }

        is DriveAccess.Granted -> try {
            _consent.value = null // I signed in after all, so no line asks me to sign in now.
            val file = db.files().all(ensembleId).firstOrNull { it.fileId == fileId }
            if (file == null) {
                DriveProblem.FileGone
            } else {
                // This runs beside the downloads of the sync. Neither waits for the transfer of the other.
                download(DriveApi(access.token), file) { if (open) db.files().opened(ensembleId, fileId, file.md5) }
                null
            }
        } catch (e: DriveException) {
            if (e.status != HttpURLConnection.HTTP_UNAUTHORIZED || !retry) throw e
            auth.forget(access.token)
            fetchWithAccess(ensembleId, fileId, open, retry = false)
        }
    }

    /** Downloads [file]'s version in Drive into the store, unless it is there already. Under [storeLock]. */
    private suspend fun download(api: DriveApi, file: EnsembleFile, alsoUnderLock: suspend () -> Unit = {}) {
        var copy: File? = null
        _downloading.update { it + file.fileId }
        try {
            while (true) {
                // The file is here already (checked under the lock, so no clean-up comes between), or just copied.
                // Put it into the store and record it in one step.
                val done = storeLock.withLock {
                    val here = withContext(Dispatchers.IO) { store.has(file.md5) }
                    val taking = copy
                    if (taking == null && !here) return@withLock false
                    if (taking != null) withContext(Dispatchers.IO) { store.keep(taking, file.md5) }
                    copy = null
                    // If I deleted its ensemble meanwhile, or Drive has a newer version, the clean-up removes the copy.
                    if (db.files().downloaded(file.ensembleId, file.fileId, file.md5) == 0) cleanUp()
                    alsoUnderLock()
                    true
                }
                if (done) return
                // The transfer runs without the lock, so a transfer of one minute delays nothing else. It stops
                // within a buffer when the sync stops, because a blocking read does not see that by itself.
                val context = currentCoroutineContext()
                requireNotTooLarge(file.size) // A file that is too large: Volti does not even ask for it.
                // Volti knows the copy when it is whole. A stop while the connection closes still finds it, below.
                copy = api.download(DriveFolderLink(file.fileId, file.resourceKey)) {
                    store.download(file.md5, file.size, it) { context.ensureActive() }.also { whole -> copy = whole }
                }
            }
        } finally {
            _downloading.update { it - file.fileId }
            // A stop between the transfer and the store (the reader opened, the screen went) leaves no full copy.
            copy?.let { withContext(NonCancellable + Dispatchers.IO) { it.delete() } }
        }
    }

    /** Deletes the ensemble, and the PDFs only it needed. */
    suspend fun remove(ensemble: Ensemble) {
        job?.cancel()
        settle() // The other ensembles' sync stops with it: none of them still says it is checking or downloading.
        MarkWrites.flush() // Else a mark on one of its imports, still on its way, would arrive after its marks go.
        storeLock.withLock {
            db.removeEnsemble(ensemble)
            cleanUp()
        }
    }

    /** Ensemble [id]'s sync state; for a test also an ensemble the sync is only said to check. */
    @VisibleForTesting
    internal fun set(id: Long, state: SyncState) = _states.update { it + (id to state) }

    private suspend fun cleanUp() = withContext(Dispatchers.IO) { store.keepOnly(db.files().versionsInUse().toSet()) }

    /** A step of a sync: its result, or the state that says why it failed. */
    private sealed interface Outcome<out T> {
        class Ok<T>(val value: T) : Outcome<T>
        class Failed(val state: SyncState.Failed) : Outcome<Nothing>
    }

    /**
     * Runs [step] with a Drive token. Returns null while Google wants consent first. Volti drops an expired token (401)
     * and runs the step once more with a new one. Any other failure ends as a [SyncState.Failed], never a crash.
     */
    @Suppress("TooGenericExceptionCaught") // Play services and the network fail in their own ways.
    private suspend fun <T> withAccess(retry: Boolean = true, step: suspend (token: String) -> T): Outcome<T>? = try {
        when (val access = auth.authorize()) {
            is DriveAccess.NeedsConsent -> {
                _consent.value = access.intent
                null
            }

            is DriveAccess.Granted -> try {
                _consent.value = null // I signed in after all, so no line asks me to sign in now.
                Outcome.Ok(step(access.token))
            } catch (e: DriveException) {
                if (e.status != HttpURLConnection.HTTP_UNAUTHORIZED || !retry) throw e
                auth.forget(access.token)
                withAccess(retry = false, step)
            }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: NotAFolder) {
        Diagnostics.w("Can't sync an ensemble: its link is to a file", e)
        Outcome.Failed(SyncState.Failed(DriveProblem.NotAFolder))
    } catch (e: DriveException) {
        Diagnostics.w("Can't sync an ensemble: Google Drive answered ${e.status}", e)
        Outcome.Failed(
            SyncState.Failed(
                if (e.status in NO_ACCESS) {
                    DriveProblem.NotShared
                } else {
                    DriveProblem.DriveError(
                        e.status,
                    )
                },
            ),
        )
    } catch (e: IOException) {
        Diagnostics.w("Can't sync an ensemble", e) // Not the folder id: for a link-shared folder, that is the link.
        Outcome.Failed(SyncState.Failed(DriveProblem.Unreachable))
    } catch (e: Exception) {
        // The errors of Play services (for example, offline with an expired token).
        Diagnostics.w("Can't sync an ensemble", e)
        Outcome.Failed(SyncState.Failed(DriveProblem.Unreachable))
    }

    private class NotAFolder : IOException("The link is to a file")

    /** What a listing found to download, and whether it stopped at the limit. */
    private class Listed(val todo: List<EnsembleFile>, val stopped: Boolean)

    /** The state before the downloads start: what comes next, or done already. */
    private fun planned(listed: Listed): SyncState = if (listed.todo.isEmpty()) {
        SyncState.Done(listed.stopped, 0)
    } else {
        SyncState.Downloading(
            0,
            listed.todo.size,
            now = null,
            waiting = listed.todo.mapTo(HashSet()) { it.fileId },
        )
    }

    /** Lists the folder of the ensemble and updates its rows (see [reconcile]). Returns what to download. */
    private suspend fun list(ensemble: Ensemble, token: String): Listed {
        val id = ensemble.id
        val folder = DriveFolderLink(ensemble.folderId ?: return Listed(emptyList(), false), ensemble.resourceKey)
        val api = DriveApi(token)
        if (api.folderInfo(folder).mimeType != FOLDER_TYPE) throw NotAFolder()
        val listing = walkDriveFolder(folder) { f, page -> api.listPage(f, page) }
        val files = db.files()
        val todo = storeLock.withLock {
            // The first listing finds what is there. Only later listings bring new files. Use the rows, not
            // lastSynced, because a first sync that stopped during its downloads has listed already.
            val now = System.currentTimeMillis()
            files.replace(id) { old ->
                // Imports do not count. Thus the first listing of the Drive files still finds nothing new.
                reconcile(
                    id,
                    old,
                    listing.pdfs,
                    complete = !listing.stopped,
                    addedAt = now.takeIf { old.any { !it.imported } },
                )
            }
            val all = files.all(id)
            // Only what I play, and what I have opened, stays on the device. The rest comes when I open it. Until I
            // mark parts in an ensemble, nothing here goes, because it can be all that I have offline.
            if (all.any { it.mine && !it.imported }) files.forgetUnused(id)
            withContext(Dispatchers.IO) { files.all(id).filter { it.toDownload(here = store.has(it.md5)) } }
        }
        if (todo.isEmpty()) synced(id)
        return Listed(todo, listing.stopped)
    }

    /** Downloads what [list] found, one at a time. The next sync tries a failed file again. */
    private suspend fun downloadAll(ensemble: Ensemble, listed: Listed, token: String): SyncState {
        val id = ensemble.id
        val todo = listed.todo
        if (todo.isEmpty()) return SyncState.Done(listed.stopped, 0)
        val api = DriveApi(token)
        var failed = 0
        var noSpace = false
        var waiting = 0
        for (i in todo.indices) {
            // Checked for each part: when I leave the Wi-Fi of the hall, the rest does not come over mobile data.
            if (waiting == 0 && !noSpace && waitsForWifi()) {
                waiting = todo.size - i
                waitForWifi()
            }
            // Full, so the rest would not fit either. They wait for the next sync, and Volti says the device is full.
            if (noSpace || waiting > 0) {
                if (noSpace) failed++
                continue
            }
            try {
                downloadOne(api, todo, i)
            } catch (e: DriveException) {
                if (e.status == HttpURLConnection.HTTP_UNAUTHORIZED) throw e // Start again with a new token.
                Diagnostics.w("Can't download a file: Google Drive answered ${e.status}", e)
                failed++
            } catch (e: IOException) {
                Diagnostics.w("Can't download a file", e) // Do not log the name, because it can be private.
                noSpace = (e as? DownloadRejected)?.reason == Rejection.NoSpace
                failed++
            }
        }
        synced(id)
        return SyncState.Done(listed.stopped, failed, noSpace, waiting)
    }

    /** Part [i] of [todo], in turn with the other transfers. */
    private suspend fun downloadOne(api: DriveApi, todo: List<EnsembleFile>, i: Int) = transfers.withLock {
        val file = todo[i]
        val id = file.ensembleId
        set(id, SyncState.Downloading(i, todo.size, file.fileId, todo.drop(i + 1).mapTo(HashSet()) { it.fileId }))
        // The transfer runs without the store's lock, so a file that I open meanwhile does not wait.
        val now = db.files().all(id).firstOrNull { it.fileId == file.fileId }
        // Not "unless it is here": a row can say so after a power cut. download() skips what is here.
        if (now != null && now.md5 == file.md5) download(api, now)
    }

    /** An ensemble is done. Volti deletes what nothing needs now, and records that the ensemble synced now. */
    private suspend fun synced(id: Long) {
        storeLock.withLock { cleanUp() }
        db.ensembles().synced(id, System.currentTimeMillis())
    }

    /** Import: Volti copies PDFs from another app or the device, then adds them to an ensemble. */
    val imports = Imports()

    inner class Imports {
        private val _shared = MutableStateFlow<List<Shared>>(emptyList())

        /**
         * Shares that Volti copied. Each waits for the question about which ensemble it goes into. Volti keeps
         * each until [asked], so a screen made again after a turn of the tablet cannot lose one. This is also true
         * when I open Volti again later. I shared it, so Volti still asks.
         */
        val shared: StateFlow<List<Shared>> = _shared.asStateFlow()

        /** The question for [share] shows. */
        fun asked(share: Shared) = _shared.update { it - share }

        private val _setlists = MutableStateFlow<List<String>>(emptyList())

        /**
         * Shared setlists that came in (#137), each as the name of its copy in [sharedSetlistDir]. Each waits until
         * it is [opened], as [shared] does.
         */
        val setlists: StateFlow<List<String>> = _setlists.asStateFlow()

        /** The setlist [name] shows, to check. */
        fun opened(name: String) = _setlists.update { it - name }

        /**
         * Copies the [uris] of a share, then gives the setlists to [setlists] and the rest to [shared]. This is here,
         * not in a screen, so a turn of the tablet or another screen does not lose it during the copy. [dropped]: more
         * than the maximum for one share. Volti reads the start of each file: JSON is a shared setlist, at most
         * [MAX_SETLISTS] of them. All else goes to the import, which refuses a file that is not a PDF.
         */
        fun share(uris: List<Uri>, dropped: Int, unreadable: List<String> = emptyList()) {
            scope.launch {
                val pdfs = mutableListOf<Uri>()
                var more = dropped
                var setlists = 0
                for (uri in uris) {
                    val start = startOf(uri)?.takeIf(::isSetlist)
                    val kept = if (start != null && setlists < MAX_SETLISTS) keepSetlist(start) else null
                    when {
                        kept != null -> {
                            setlists++
                            _setlists.update { it + kept }
                        }

                        start != null && setlists == MAX_SETLISTS -> more++

                        else -> pdfs += uri
                    }
                }
                val onlySetlists = pdfs.isEmpty() && unreadable.isEmpty() && more == 0
                if (onlySetlists && uris.isNotEmpty()) return@launch
                val received = receive(pdfs, unreadable = unreadable).await()
                _shared.update { it + Shared(received.batch, more) }
            }
        }

        /**
         * The start of [uri], up to one byte more than a shared setlist can have. Null when the other app fails or
         * sends nothing for [stallMs]. The read runs separately, as in [receiveOne], because nothing can interrupt it.
         */
        @Suppress("TooGenericExceptionCaught") // Another app's provider can fail in any way: the import then says so.
        private suspend fun startOf(uri: Uri): ByteArray? {
            val reading = scope.async(Dispatchers.IO) {
                app.contentResolver.openInputStream(uri)?.use { it.readNBytes(MAX_SHARED_BYTES + 1) }
            }
            return try {
                withTimeoutOrNull(stallMs) { reading.await() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Diagnostics.w("Can't read a shared file", e)
                null
            } finally {
                if (!reading.isCompleted) reading.cancel()
            }
        }

        /** A copy of a shared setlist in [sharedSetlistDir], by its new name. Null when the device is full. */
        private suspend fun keepSetlist(bytes: ByteArray): String? = withContext(Dispatchers.IO) {
            try {
                val name = "${UUID.randomUUID()}.json"
                File(sharedSetlistDir(app).apply { mkdirs() }, name).writeBytes(bytes)
                name
            } catch (e: IOException) {
                Diagnostics.w("Can't keep a shared setlist", e)
                null
            }
        }

        /**
         * Copies [uris] from other apps now, next to the store, while Volti can still read them. The permission of
         * another app to read a file ends with the screen that got it. This is here, not in the scope of a screen, so
         * it continues when I leave the screen. It uses no lock, so a slow app delays only its own files. Completes
         * with the copies, which [import] adds, and what Volti could not copy. [unreadable]: the names of the files in
         * a share that Volti could not even name.
         */
        @Suppress("TooGenericExceptionCaught") // Another app's provider can fail in any way: that file is not imported.
        fun receive(
            uris: List<Uri>,
            folders: List<List<String>> = uris.map { emptyList() },
            oldFolder: Boolean = false,
            into: Long? = null,
            unreadable: List<String> = emptyList(),
            progress: (done: Int, total: Int) -> Unit = { _, _ -> },
        ): Deferred<Received> = scope.async {
            try {
                val resolver = app.contentResolver
                val copies = mutableListOf<Incoming>()
                val problems = unreadable.mapTo(mutableListOf()) { it to Rejection.Unreadable }
                for ((i, pair) in uris.zip(folders).withIndex()) {
                    val (uri, inFolders) = pair
                    progress(i, uris.size)
                    showImport(into, ImportProgress(ImportStep.Copying, i, uris.size))
                    val name = withContext(Dispatchers.IO) { displayName(resolver, uri) }
                    try {
                        val (copy, md5) = receiveOne(resolver, uri)
                        copies += Incoming(name, copy.name, md5, inFolders)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: DownloadRejected) {
                        Diagnostics.w("Can't import a PDF", e) // Do not log the name, because it can be private.
                        problems += name to e.reason
                        // A full device stays full, so the rest does not fit either. Volti tells me once how many
                        // did not come in.
                        if (e.reason == Rejection.NoSpace) {
                            withContext(Dispatchers.IO) {
                                uris.drop(i + 1).forEach { problems += displayName(resolver, it) to Rejection.NoSpace }
                            }
                            break
                        }
                    } catch (e: Exception) {
                        // Another app's provider can fail in any way. Volti skips that file and imports the rest.
                        Diagnostics.w("Can't import a PDF", e)
                        problems += name to Rejection.Unreadable
                    }
                }
                val batch = "batch-${UUID.randomUUID()}"
                val received = Received(batch, copies, problems, oldFolder)
                try {
                    withContext(Dispatchers.IO) {
                        // Whole or not at all, so a process that ends during the write leaves no half batch.
                        val temp = store.incoming("$batch.tmp")
                        temp.writeText(Json.encodeToString(received))
                        if (!temp.renameTo(store.incoming(batch))) throw IOException("Can't keep an import's list")
                    }
                    received
                } catch (e: IOException) {
                    // The device is too full even for the list. Volti cannot import the copies, so it deletes them
                    // and tells me.
                    Diagnostics.w("Can't keep an import's list", e)
                    withContext(Dispatchers.IO) { copies.forEach { store.incoming(it.copy).delete() } }
                    Received(batch, emptyList(), problems + copies.map { it.name to Rejection.NoSpace }, oldFolder)
                }
            } finally {
                showImport(into, null)
            }
        }

        /** What [receive] copied as [batch]. Null after the import, discard or clean-up, or if Volti cannot read it. */
        @Suppress("TooGenericExceptionCaught") // Volti's own file, possibly incomplete: unreadable means gone.
        suspend fun received(batch: String): Received? = withContext(Dispatchers.IO) {
            val file = store.incoming(batch).takeIf { it.isFile } ?: return@withContext null
            try {
                Json.decodeFromString<Received>(file.readText())
            } catch (e: Exception) {
                Diagnostics.w("Can't read an import's list", e)
                null
            }
        }

        /**
         * Adds what [receive] copied, [received], to ensemble [ensembleId]. Each file goes into the folder [into], in
         * the subfolders that it was in. It adds one at a time under the lock of the store. With [replace], a file with
         * the name of an imported file in its folder is a new version of it, as when a Drive file changes. Its marks
         * stay, and Volti tells me that the score changed under them. Without [replace], it gets its own name. A new
         * file gets the marks I made on the same PDF as a local file. Completes with what Volti could not add (a copy
         * that the clean-up deleted meanwhile).
         */
        fun import(
            ensembleId: Long,
            into: List<String>,
            received: Received,
            replace: Boolean,
            progress: (done: Int, total: Int) -> Unit = { _, _ -> },
        ): Deferred<List<Pair<String, Rejection>>> = scope.async {
            try {
                val problems = mutableListOf<Pair<String, Rejection>>()
                // Read once and updated here, so a folder of thousands does not read the table thousands of times.
                val rows = db.files().all(ensembleId).toMutableList()
                for ((i, file) in received.incoming.withIndex()) {
                    progress(i, received.incoming.size)
                    showImport(ensembleId, ImportProgress(ImportStep.Importing, i, received.incoming.size))
                    val folders = into + file.folders
                    try {
                        storeLock.withLock {
                            val size = withContext(Dispatchers.IO) {
                                store.keep(store.incoming(file.copy), file.md5)
                                store.fileFor(file.md5).length()
                            }
                            val here = rows.filter { it.folders == folders }
                            val replaced = here.firstOrNull { it.imported && it.name == file.name }.takeIf { replace }
                            val row = replaced?.copy(md5 = file.md5, localMd5 = file.md5, size = size) ?: EnsembleFile(
                                ensembleId, UUID.randomUUID().toString(), null,
                                freeName(
                                    file.name,
                                    here.mapTo(HashSet()) { it.name },
                                ),
                                folders, file.md5, size,
                                localMd5 = file.md5,
                                addedAt = System.currentTimeMillis(),
                                imported = true,
                            )
                            // The marks I made on exactly this PDF when Volti read it in place come too, also onto a
                            // replaced file (after the marks that are still on their way are in).
                            MarkWrites.flush()
                            // A replaced file: only its version, so a change to it during this import stays.
                            db.saveImported(row, marksFrom = localKey(file.md5), replacing = replaced != null)
                            rows.remove(replaced)
                            rows += row
                        }
                    } catch (e: IOException) {
                        Diagnostics.w("Can't import a PDF", e)
                        problems += file.name to Rejection.Unreadable
                    } catch (e: SQLiteFullException) {
                        // The database cannot grow, nor can the rest. Volti tells me once how many did not come in.
                        Diagnostics.w("Can't import a PDF", e)
                        problems += received.incoming.drop(i).map { it.name to Rejection.NoSpace }
                        break
                    }
                }
                withContext(Dispatchers.IO) { store.incoming(received.batch).delete() }
                // Its PDFs belong to Volti now. Thus the folder that Volti read in place can go, and the offer with it.
                if (received.oldFolder) FolderStore(app).forget()
                problems
            } finally {
                showImport(ensembleId, null)
            }
        }

        /** What I decided not to import: the copies and the batch go. */
        fun discard(received: Received) {
            scope.launch(Dispatchers.IO) {
                received.incoming.forEach { store.incoming(it.copy).delete() }
                store.incoming(received.batch).delete()
            }
        }

        /**
         * The files that an import of [received] into [into] of ensemble [ensembleId] would replace. They have the name
         * that they show here (my name, if I gave one), because that is how I know them in the list.
         */
        suspend fun alreadyImported(ensembleId: Long, into: List<String>, received: Received): List<String> {
            val here = db.files().all(ensembleId).filter { it.imported }.associateBy { it.folders to it.name }
            return received.incoming.mapNotNull { here[(into + it.folders) to it.name]?.shownName }
        }
    }

    companion object {
        // Holds only the application context, which lives as long as the process anyway.
        @SuppressLint("StaticFieldLeak")
        @Volatile
        private var instance: Syncer? = null

        fun get(context: Context): Syncer = instance ?: synchronized(this) {
            instance ?: Syncer(context).also { instance = it }
        }
    }
}
