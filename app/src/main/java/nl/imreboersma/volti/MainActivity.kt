package nl.imreboersma.volti

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.BadParcelableException
import android.os.Bundle
import android.os.StrictMode
import android.os.SystemClock
import android.util.Log
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.dropUnlessResumed
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.withResumed
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import nl.imreboersma.volti.annotate.AnnotationControls
import nl.imreboersma.volti.annotate.AnnotationViewModel
import nl.imreboersma.volti.annotate.PageAnnotations
import nl.imreboersma.volti.annotate.PageZoom
import nl.imreboersma.volti.annotate.zoomToAnnotate
import nl.imreboersma.volti.drive.Received
import nl.imreboersma.volti.drive.Syncer
import nl.imreboersma.volti.setlist.NewSetlist
import nl.imreboersma.volti.setlist.SetlistLine
import nl.imreboersma.volti.setlist.SetlistPlayerViewModel
import nl.imreboersma.volti.setlist.SetlistScreen
import nl.imreboersma.volti.setlist.SetlistsSection
import nl.imreboersma.volti.setlist.Skip
import nl.imreboersma.volti.ui.AddEnsembleScreen
import nl.imreboersma.volti.ui.Enlarged
import nl.imreboersma.volti.ui.EnsembleScreen
import nl.imreboersma.volti.ui.HomeScreen
import nl.imreboersma.volti.ui.ImportIntoScreen
import nl.imreboersma.volti.ui.PageJump
import nl.imreboersma.volti.ui.PartsScreen
import nl.imreboersma.volti.ui.ReaderScreen
import nl.imreboersma.volti.ui.ReaderState
import nl.imreboersma.volti.ui.ReaderViewModel
import nl.imreboersma.volti.ui.SettingsScreen
import nl.imreboersma.volti.ui.StageMode
import nl.imreboersma.volti.ui.theme.VoltiTheme
import kotlin.reflect.KType
import kotlin.reflect.typeOf

/** Where the app opens: the ensembles. */
@Serializable
object Home

@Serializable
data class AddEnsemble(val importing: String? = null)

/**
 * PDFs copied in already (a share, or the folder Volti used to read in place) as [batch], waiting for me to pick the
 * ensemble they go into. [dropped]: past the most one share brings in.
 */
@Serializable
data class ImportInto(val batch: String, val dropped: Int = 0)

@Serializable
object Settings

/** My parts from every ensemble. [search]: opened to search through every part, with the keyboard up. */
@Serializable
data class Parts(val search: Boolean = false)

/**
 * One ensemble's files; [id] is its row in the database. [importing]: a batch of copied-in PDFs to import here, into
 * the folder I go to.
 */
@Serializable
data class EnsembleFiles(val id: Long, val importing: String? = null)

/** One setlist's pieces. */
@Serializable
data class SetlistPieces(val setlistId: Long)

/**
 * [uri] is the document URI of the score, as a string. [scoreKey] is what its annotations belong to when the opener
 * knows (`file:<file id>` for an ensemble's score); without it, the file's content decides. [previous]: this is the
 * version before a change, opened to compare my marks against. [fromEnd]: open at the last page. [setlistId] and
 * [position]: the score is piece [position] of that setlist, so turning past its ends goes on to the next or previous
 * piece (the reader itself doesn't know; see `setlist/`). [skipped]: why the pieces before this one were passed over.
 */
@Serializable
data class Reader(
    val uri: String,
    val scoreKey: String? = null,
    val previous: Boolean = false,
    val fromEnd: Boolean = false,
    val setlistId: Long? = null,
    val position: Int = 0,
    val skipped: List<Skip> = emptyList(),
)

/** How [Reader.skipped] travels in the route: as JSON. Given to every `toRoute<Reader>` on a SavedStateHandle. */
val ReaderTypes: Map<KType, NavType<*>> = mapOf(
    typeOf<List<Skip>>() to object : NavType<List<Skip>>(isNullableAllowed = false) {
        override fun put(bundle: Bundle, key: String, value: List<Skip>) = bundle.putString(
            key,
            Json.encodeToString(value),
        )
        override fun get(bundle: Bundle, key: String): List<Skip>? = bundle.getString(
            key,
        )?.let { Json.decodeFromString(it) }
        override fun parseValue(value: String): List<Skip> = Json.decodeFromString(value)
        override fun serializeAsValue(value: List<Skip>): String = Uri.encode(Json.encodeToString(value))
    },
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        // Debug builds log disk or network on the main thread, and leaks: each one is a bug (quality.md).
        if (BuildConfig.DEBUG) {
            StrictMode.setThreadPolicy(StrictMode.ThreadPolicy.Builder().detectAll().penaltyLog().build())
            StrictMode.setVmPolicy(StrictMode.VmPolicy.Builder().detectAll().penaltyLog().build())
        }
        super.onCreate(savedInstanceState)
        // Transparent system bars, also in the light theme: the default light scrim would put a whitish strip over
        // the cream. Icons still follow light or dark.
        enableEdgeToEdge(navigationBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT))
        window.isNavigationBarContrastEnforced = false
        // Shared with Volti: only on the first start, a recreated activity has them in its back stack already, and
        // a start from Recents replays an old share whose files can't be read any more.
        if (savedInstanceState == null) share(intent)
        setContent {
            VoltiTheme {
                VoltiApp(shared = shared.receiveAsFlow())
            }
        }
    }

    private val shared = Channel<List<Uri>>(Channel.UNLIMITED)

    /** Shared while Volti is open: one Volti, so it comes here. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        share(intent)
    }

    private fun share(intent: Intent) {
        if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        val uris = try {
            sharedPdfs(intent).filter { fromAnotherApp(this, it) }
        } catch (e: BadParcelableException) {
            // Another app sent what Android can't read: I'm told the share couldn't be read, Volti stays open.
            Log.w("Volti", "Can't read a share", e)
            shared.trySend(UNREADABLE_SHARE)
            return
        }
        if (uris.isNotEmpty()) shared.trySend(uris)
    }

    /** Esc does what Back does, on every screen: a keyboard user has no Back key. Only an Esc nothing else took. */
    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode != KeyEvent.KEYCODE_ESCAPE) return super.onKeyDown(keyCode, event)
        if (event.repeatCount == 0) onBackPressedDispatcher.onBackPressed()
        return true
    }
}

/**
 * Only files another app offers through its provider: never a path, and never one of Volti's own files, which Volti
 * could read but the other app couldn't.
 */
fun fromAnotherApp(context: Context, uri: Uri): Boolean = uri.scheme == ContentResolver.SCHEME_CONTENT &&
    context.packageManager.resolveContentProvider(uri.authority.orEmpty(), 0)?.packageName != context.packageName

/** The PDFs an Open with or a Share hands Volti; none for an ordinary start. */
fun sharedPdfs(intent: Intent): List<Uri> = when (intent.action) {
    Intent.ACTION_VIEW -> listOfNotNull(intent.data)
    Intent.ACTION_SEND -> listOfNotNull(intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java))
    Intent.ACTION_SEND_MULTIPLE -> intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
    else -> emptyList()
}

/**
 * [block], only while this screen is the resumed one and has been for [SETTLE_MS]: screens change at once, so a quick
 * second tap on Back would land on the next screen's Back, in the same corner, and go back a screen too far.
 */
@Composable
private fun dropUnlessSettled(block: () -> Unit): () -> Unit {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val resumedAt = remember { longArrayOf(SystemClock.uptimeMillis()) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { resumedAt[0] = SystemClock.uptimeMillis() }
    return {
        val settled = SystemClock.uptimeMillis() - resumedAt[0] >= SETTLE_MS
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) && settled) block()
    }
}

/** How long a screen just shown ignores Back: longer than a double tap, shorter than a deliberate second Back. */
private const val SETTLE_MS = 300L

/** A share that couldn't be read: none of its files are known, not even how many. */
private val UNREADABLE_SHARE = emptyList<Uri>()

/** The most PDFs one share brings in: a route carries them, and its saved state has a size limit. */
const val MAX_SHARED = 50

/** [shared]: PDFs shared with Volti, to import: copied in at once, then I'm asked which ensemble they go into. */
@Composable
fun VoltiApp(navController: NavHostController = rememberNavController(), shared: Flow<List<Uri>> = emptyFlow()) {
    val context = LocalContext.current
    val res = LocalResources.current
    LaunchedEffect(shared) {
        shared.collect { uris ->
            val name = res.getString(R.string.shared_file)
            val unreadable = if (uris === UNREADABLE_SHARE) listOf(name) else emptyList()
            val dropped = (uris.size - MAX_SHARED).coerceAtLeast(0)
            Syncer.get(context).imports.share(uris.take(MAX_SHARED), dropped, unreadable)
        }
    }
    // Copied in: which ensemble? Also a share copied while the tablet turned, or this screen was made again.
    LaunchedEffect(Unit) {
        val imports = Syncer.get(context).imports
        imports.shared.collect { waiting ->
            waiting.forEach {
                navController.navigate(ImportInto(it.batch, it.dropped))
                imports.asked(it)
            }
        }
    }
    // Stage mode follows the current destination, not the reader screen's own lifetime: the outgoing
    // screen can outlive the switch by a frame, and its clean-up would switch off the next reader.
    val entry by navController.currentBackStackEntryAsState()
    val readerEntry = entry?.takeIf { it.destination.hasRoute<Reader>() }
    if (readerEntry != null) {
        // The same ViewModel instance ReaderScreen uses: scoped to this back stack entry.
        val reader = viewModel<ReaderViewModel>(viewModelStoreOwner = readerEntry)
        val state by reader.state.collectAsStateWithLifecycle()
        // A file that can't be opened doesn't need the screen on.
        if (state !is ReaderState.Failed) StageMode()
    }
    NavHost(
        navController = navController,
        startDestination = Home,
        modifier = Modifier.fillMaxSize(),
        // Screens change at once: a crossfade is decoration, and it held up every score I opened by 700 ms.
        enterTransition = { EnterTransition.None },
        exitTransition = { ExitTransition.None },
    ) {
        home(navController)
        parts(navController)
        composable<Settings> {
            SettingsScreen(onBack = dropUnlessSettled { navController.popBackStack() })
        }
        addEnsemble(navController)
        importInto(navController, context)
        ensembleFiles(navController)
        composable<SetlistPieces> { entry ->
            SetlistScreen(
                onPlay = { reader -> entry.lifecycle.withResumed { navController.navigate(reader) } },
                onBack = dropUnlessSettled { navController.popBackStack() },
                onDeleted = dropUnlessResumed { navController.popBackStack() },
            )
        }
        composable<Reader>(typeMap = ReaderTypes) { entry -> ReaderDestination(entry, navController) }
    }
}

/** The library: my ensembles, and from there everything else. */
private fun NavGraphBuilder.home(navController: NavHostController) {
    composable<Home> { entry ->
        // As for the reader: a second tap during a crossfade must not open a screen twice.
        fun go(route: Any) {
            if (entry.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) navController.navigate(route)
        }
        var naming by rememberSaveable { mutableStateOf(false) } // A new setlist's name: kept across a rotation.
        HomeScreen(
            onOpenEnsemble = { id -> go(EnsembleFiles(id)) },
            onAddEnsemble = { go(AddEnsemble()) },
            // From the copy finishing, not a tap: no second tap to guard against, and it may come while Home
            // is only starting again.
            onImportOldFolder = { batch -> navController.navigate(ImportInto(batch)) },
            onOpenSettings = { go(Settings) },
            onOpenParts = { search -> go(Parts(search)) },
            // Every setlist, from setlist/: the library only gives them room.
            setlists = { anyEnsemble ->
                SetlistsSection(
                    onOpen = { id -> go(SetlistPieces(id)) },
                    onNew = { naming = true },
                    showEmpty = anyEnsemble,
                )
            },
        )
        if (naming) NewSetlist(onOpen = { id -> go(SetlistPieces(id)) }, onClose = { naming = false })
    }
}

/** My parts from every ensemble, each opening its score. */
private fun NavGraphBuilder.parts(navController: NavHostController) {
    composable<Parts> { entry ->
        PartsScreen(
            search = entry.toRoute<Parts>().search,
            onOpenScore = { uri, scoreKey ->
                if (entry.lifecycle.currentState.isAtLeast(
                        Lifecycle.State.RESUMED,
                    )
                ) {
                    navController.navigate(Reader(uri, scoreKey))
                }
            },
            onBack = dropUnlessSettled { navController.popBackStack() },
        )
    }
}

/** The form for a new ensemble; once it is added, its files take the form's place. */
private fun NavGraphBuilder.addEnsemble(navController: NavHostController) {
    composable<AddEnsemble> { entry ->
        AddEnsembleScreen(
            onBack = dropUnlessSettled { navController.popBackStack() },
            onAdded = { id ->
                if (entry.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                    // In place of the form: back from the new ensemble goes to the library, not to the form.
                    val importing = entry.toRoute<AddEnsemble>().importing
                    navController.navigate(
                        EnsembleFiles(id, importing),
                    ) { popUpTo<AddEnsemble> { inclusive = true } }
                }
            },
        )
    }
}

/** Which ensemble the PDFs shared with Volti go into. */
private fun NavGraphBuilder.importInto(navController: NavHostController, context: Context) {
    composable<ImportInto> { entry ->
        val route = entry.toRoute<ImportInto>()
        // Read once: null while reading, then what came in (none once it was imported or cleaned up).
        val received by produceState<Received?>(null, route.batch) {
            value = Syncer.get(context).imports.received(route.batch) ?: Received(route.batch, emptyList(), emptyList())
        }
        val batch = received ?: return@composable

        // In place of this question: back from the ensemble goes to the library.
        fun go(next: Any) {
            if (entry.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                navController.navigate(next) { popUpTo<ImportInto> { inclusive = true } }
            }
        }
        val cancel = dropUnlessResumed {
            Syncer.get(context).imports.discard(batch)
            navController.popBackStack()
        }
        BackHandler(onBack = cancel) // Back is no to all of it, as Cancel is: the copies go too.
        ImportIntoScreen(
            count = batch.incoming.size,
            notReceived = batch.problems,
            dropped = route.dropped,
            onChoose = { id -> go(EnsembleFiles(id, route.batch)) },
            onNewEnsemble = { go(AddEnsemble(route.batch)) },
            onCancel = cancel,
        )
    }
}

/** One ensemble's scores, with its setlists. */
private fun NavGraphBuilder.ensembleFiles(navController: NavHostController) {
    composable<EnsembleFiles> { entry ->
        fun open(id: Long) {
            if (entry.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                navController.navigate(SetlistPieces(id))
            }
        }
        var naming by rememberSaveable { mutableStateOf(false) } // A new setlist's name: kept across a rotation.
        EnsembleScreen(
            onOpenScore = { uri, scoreKey ->
                if (entry.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                    navController.navigate(Reader(uri, scoreKey))
                }
            },
            // Its setlists above (or beside) its scores, from setlist/: the ensemble screen only gives them room.
            setlists = {
                SetlistsSection(onOpen = ::open, onNew = { naming = true })
            },
            onBack = dropUnlessSettled { navController.popBackStack() },
        )
        if (naming) NewSetlist(onOpen = ::open, onClose = { naming = false })
    }
}

/**
 * The jumps I set go to the reader's turns, as I set or erase them; not on the [previous] version, to look at only:
 * they are the new version's. While I set where one goes, turns pass them.
 */
@Composable
private fun FollowJumps(reader: ReaderViewModel, annotations: AnnotationViewModel, previous: Boolean) {
    LaunchedEffect(reader, annotations) {
        if (!previous) {
            // Once loaded: the reader takes the first list as the jumps there when the score opened.
            annotations.ready.first { it }
            annotations.jumps.collect { jumps ->
                reader.setJumps(
                    jumps.map { PageJump(it.id, it.fromPage, it.toPage) },
                )
            }
        }
    }
    LaunchedEffect(reader, annotations) { annotations.jumpStart.collect { reader.findingTarget = it != null } }
}

/** The reader with my annotations over it and, for a piece of a setlist, the way on to the next piece. */
@Composable
private fun ReaderDestination(entry: NavBackStackEntry, navController: NavHostController) {
    // Annotations go over the reader through its slots; the reader itself doesn't know about them.
    val annotations: AnnotationViewModel = viewModel()
    // So does a setlist: past a piece's ends, the next or previous piece takes this one's place, so Back
    // still goes to the setlist.
    val inSetlist = entry.toRoute<Reader>().setlistId != null
    val setlist: SetlistPlayerViewModel? = if (inSetlist) viewModel() else null
    // The reader's own ViewModel, for its turns: heard here, by the setlist and the annotations, not by the
    // reader. A notice over the music goes at the first turn: I'm playing on.
    val reader: ReaderViewModel = viewModel()
    LaunchedEffect(reader, setlist, annotations) {
        reader.state.filterIsInstance<ReaderState.Page>().map { it.index to it.half }.distinctUntilChanged()
            .drop(1).collect {
                setlist?.turned()
                annotations.notice.turned()
            }
    }
    FollowJumps(reader, annotations, previous = entry.toRoute<Reader>().previous)
    val annotating by annotations.annotating.collectAsStateWithLifecycle()
    val splits by annotations.splits.collectAsStateWithLifecycle()
    val marksReady by annotations.ready.collectAsStateWithLifecycle()
    // Two fingers zoom in, while annotating: the reader only shows its page image enlarged.
    val zoom = remember { PageZoom() }
    ReaderScreen(
        modifier = Modifier.zoomToAnnotate(zoom, enabled = annotating),
        enlarged = { Enlarged(zoom.scale, zoom.offset.x, zoom.offset.y) },
        splits = splits,
        // Once a line can be kept: not on the previous version, to look at only, nor while the marks load.
        onSplit = remember(annotations, marksReady) { annotations::setSplit.takeIf { marksReady } },
        // Only while the reader is the resumed screen: a second tap during the crossfade would also pop the
        // library and leave nothing on screen.
        onBack = dropUnlessSettled { navController.popBackStack() },
        overlay = { page -> PageAnnotations(page, annotations, zoom) },
        controls = {
            AnnotationControls(
                annotations,
                onTurn = reader::turnPlain,
                onOpenPrevious = { uri ->
                    if (entry.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                        // To look at only: not as a piece of a setlist, and from its start.
                        navController.navigate(
                            entry.toRoute<Reader>().copy(
                                uri = uri,
                                previous = true,
                                fromEnd = false,
                                setlistId = null,
                                skipped = emptyList(),
                            ),
                        )
                    }
                },
            )
            // Not over the annotation toolbar, which is at the bottom too.
            if (!annotating) setlist?.let { SetlistLine(it) }
        },
        onEdge = setlist?.let { player ->
            { step ->
                // Found while the screen was off: opened once I'm back, not dropped.
                player.go(
                    step,
                ) { next ->
                    entry.lifecycle.withResumed {
                        navController.navigate(
                            next,
                        ) { popUpTo<Reader> { inclusive = true } }
                    }
                }
            }
        },
    )
}
