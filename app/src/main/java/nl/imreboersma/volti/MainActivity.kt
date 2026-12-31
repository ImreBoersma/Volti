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
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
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
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import nl.imreboersma.volti.annotate.AnnotationControls
import nl.imreboersma.volti.annotate.AnnotationViewModel
import nl.imreboersma.volti.annotate.PAGE_WIDTH
import nl.imreboersma.volti.annotate.PageAnnotations
import nl.imreboersma.volti.annotate.PageZoom
import nl.imreboersma.volti.annotate.zoomToAnnotate
import nl.imreboersma.volti.drive.Received
import nl.imreboersma.volti.drive.Syncer
import nl.imreboersma.volti.setlist.NewSetlist
import nl.imreboersma.volti.setlist.OpenShared
import nl.imreboersma.volti.setlist.OpenSharedScreen
import nl.imreboersma.volti.setlist.SetlistLine
import nl.imreboersma.volti.setlist.SetlistPlayerViewModel
import nl.imreboersma.volti.setlist.SetlistScreen
import nl.imreboersma.volti.setlist.SetlistsSection
import nl.imreboersma.volti.setlist.Skip
import nl.imreboersma.volti.ui.AddEnsembleScreen
import nl.imreboersma.volti.ui.CorrectLinesButton
import nl.imreboersma.volti.ui.Enlarged
import nl.imreboersma.volti.ui.EnsembleScreen
import nl.imreboersma.volti.ui.HomeScreen
import nl.imreboersma.volti.ui.ImportIntoScreen
import nl.imreboersma.volti.ui.LinesButton
import nl.imreboersma.volti.ui.PageJump
import nl.imreboersma.volti.ui.PartsScreen
import nl.imreboersma.volti.ui.PieceTitle
import nl.imreboersma.volti.ui.ReaderScreen
import nl.imreboersma.volti.ui.ReaderState
import nl.imreboersma.volti.ui.ReaderViewModel
import nl.imreboersma.volti.ui.SettingsScreen
import nl.imreboersma.volti.ui.StageMode
import nl.imreboersma.volti.ui.theme.VoltiTheme
import kotlin.reflect.KClass
import kotlin.reflect.KType
import kotlin.reflect.typeOf

/** Where the app opens: the ensembles. */
@Serializable
object Home

@Serializable
data class AddEnsemble(val importing: String? = null)

/**
 * PDFs that Volti already copied (from a share, or the folder that Volti read in place before) as [batch]. They wait
 * for me to pick their ensemble. [dropped]: the PDFs over the maximum that one share brings in.
 */
@Serializable
data class ImportInto(val batch: String, val dropped: Int = 0)

@Serializable
object Settings

/** My parts from every ensemble. [search]: it opens to search through every part, with the keyboard shown. */
@Serializable
data class Parts(val search: Boolean = false)

/**
 * One ensemble's files. [id] is its row in the database. [importing]: a batch of copied PDFs to import here, into
 * the folder that I go to.
 */
@Serializable
data class EnsembleFiles(val id: Long, val importing: String? = null)

/** One setlist's pieces. */
@Serializable
data class SetlistPieces(val setlistId: Long)

/**
 * [uri] is the document URI of the score, as a string. [scoreKey] is the key of its annotations, when the opener
 * knows it (`file:<file id>` for an ensemble's score). Without it, the content of the file decides. [previous]: the
 * version before a change, which I open to compare my marks with. [fromEnd]: open at the last page. [setlistId] and
 * [position]: the score is piece [position] of that setlist. A turn past its ends opens the next or previous piece
 * (the reader itself does not know this; see `setlist/`). [skipped]: why Volti skipped the pieces before this one.
 * [ensembleId]: the score is a part of that ensemble, opened from the ensemble or from my parts. The title at the top
 * then lists my other parts in it.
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
    val ensembleId: Long? = null,
)

/** [Reader.skipped] goes in the route as JSON. Every `toRoute<Reader>` on a SavedStateHandle gets this. */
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
        // Debug builds log disk or network on the main thread, and leaks. Each one is a bug (quality.md).
        if (BuildConfig.DEBUG) {
            StrictMode.setThreadPolicy(StrictMode.ThreadPolicy.Builder().detectAll().penaltyLog().build())
            StrictMode.setVmPolicy(StrictMode.VmPolicy.Builder().detectAll().penaltyLog().build())
        }
        super.onCreate(savedInstanceState)
        Diagnostics.start(this)
        // Transparent system bars, also in the light theme. The default light scrim would put a whitish strip over
        // the cream. The icons still follow light or dark.
        enableEdgeToEdge(navigationBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT))
        window.isNavigationBarContrastEnforced = false
        // Shared with Volti: only on the first start. A recreated activity already has them in its back stack. A start
        // from Recents replays an old share, and Volti cannot read its files any more.
        if (savedInstanceState == null) share(intent)
        setContent {
            VoltiTheme {
                VoltiApp(shared = shared.receiveAsFlow())
            }
        }
    }

    private val shared = Channel<List<Uri>>(Channel.UNLIMITED)

    /** Shared while Volti is open. There is only one Volti, so the share comes here. */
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
            // Another app sent what Android cannot read. Volti tells me that it cannot read the share, and stays open.
            Diagnostics.w("Can't read a share", e)
            shared.trySend(UNREADABLE_SHARE)
            return
        }
        if (uris.isNotEmpty()) shared.trySend(uris)
    }

    /** Esc does what Back does, on every screen. A keyboard user has no Back key. Only an Esc nothing else took. */
    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode != KeyEvent.KEYCODE_ESCAPE) return super.onKeyDown(keyCode, event)
        if (event.repeatCount == 0) onBackPressedDispatcher.onBackPressed()
        return true
    }
}

/**
 * Only files that another app offers through its provider. Never a path, and never one of Volti's own files. Volti
 * could read those, but the other app could not.
 */
fun fromAnotherApp(context: Context, uri: Uri): Boolean = uri.scheme == ContentResolver.SCHEME_CONTENT &&
    context.packageManager.resolveContentProvider(uri.authority.orEmpty(), 0)?.packageName != context.packageName

/** The files (PDFs, or a shared setlist) that an Open with or a Share gives to Volti. None for an ordinary start. */
fun sharedPdfs(intent: Intent): List<Uri> = when (intent.action) {
    Intent.ACTION_VIEW -> listOfNotNull(intent.data)
    Intent.ACTION_SEND -> listOfNotNull(intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java))
    Intent.ACTION_SEND_MULTIPLE -> intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
    else -> emptyList()
}

/**
 * [block], only while this screen is the resumed one, and was for [SETTLE_MS] or more. Screens change at once. A quick
 * second tap on Back would thus land on the next screen's Back, in the same corner, and go back one screen too far.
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

/** How long a new screen ignores Back. This is longer than a double tap, and shorter than a deliberate second Back. */
private const val SETTLE_MS = 300L

/** A share that Volti could not read. Volti knows none of its files, not even how many. */
private val UNREADABLE_SHARE = emptyList<Uri>()

/** The maximum number of PDFs that one share brings in. A route carries them, and its saved state has a size limit. */
const val MAX_SHARED = 50

/**
 * [shared]: files shared with Volti. Volti copies them at once. A shared setlist then opens, for me to check. For the
 * PDFs, Volti asks me which ensemble they go into.
 */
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
    AskForShares(navController)
    // Stage mode follows the current destination, not the lifetime of the reader screen. The old screen can stay
    // one frame after the switch, and its clean-up would then stop stage mode in the next reader.
    val entry by navController.currentBackStackEntryAsState()
    val readerEntry = entry?.takeIf { it.destination.hasRoute<Reader>() }
    if (readerEntry != null) {
        // The same ViewModel instance that ReaderScreen uses, scoped to this back stack entry.
        val reader = viewModel<ReaderViewModel>(viewModelStoreOwner = readerEntry)
        val state by reader.state.collectAsStateWithLifecycle()
        // A file that Volti cannot open does not need the screen on.
        if (state !is ReaderState.Failed) StageMode()
    }
    NavHost(
        navController = navController,
        startDestination = Home,
        modifier = Modifier.fillMaxSize(),
        // Screens change at once. A crossfade is decoration, and it delayed every score that I opened by 700 ms.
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
        openShared(navController)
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

/** A shared setlist that came in, to check (#137). Added, the setlist takes its place. */
private fun NavGraphBuilder.openShared(navController: NavHostController) {
    composable<OpenShared> { entry ->
        OpenSharedScreen(
            // The setlist in place of the question: back from it goes to where I was.
            onAdded = { id ->
                entry.lifecycle.withResumed {
                    navController.navigate(SetlistPieces(id)) { popUpTo<OpenShared> { inclusive = true } }
                }
            },
            onBack = dropUnlessSettled { navController.popBackStack() },
        )
    }
}

/**
 * What a share brought in, once Volti copied it: a PDF asks which ensemble it goes into, and a shared setlist opens, to
 * check. Also a share that Volti copied while the tablet turned, or while this screen was made again.
 */
@Composable
private fun AskForShares(navController: NavHostController) {
    val context = LocalContext.current
    LaunchedEffect(Unit) {
        val imports = Syncer.get(context).imports
        launch {
            imports.setlists.collect { waiting ->
                waiting.forEach {
                    navController.navigate(OpenShared(it))
                    imports.opened(it)
                }
            }
        }
        imports.shared.collect { waiting ->
            waiting.forEach {
                navController.navigate(ImportInto(it.batch, it.dropped))
                imports.asked(it)
            }
        }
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
            // From the end of the copy, not a tap. There is no second tap to guard against, and it can come before Home
            // has fully started again.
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

/** My parts from every ensemble. Each one opens its score. */
private fun NavGraphBuilder.parts(navController: NavHostController) {
    composable<Parts> { entry ->
        PartsScreen(
            search = entry.toRoute<Parts>().search,
            onOpenScore = {
                if (entry.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) navController.navigate(it.reader())
            },
            onBack = dropUnlessSettled { navController.popBackStack() },
        )
    }
}

/** The form for a new ensemble. When I add the ensemble, its files take the place of the form. */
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
        // Read once. Null during the read, then what came in (none after the import or the clean-up).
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
            onOpenScore = {
                if (entry.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) navController.navigate(it.reader())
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

/** What I can do in the reader: annotate, the line view, the setlist and the title. */
@Composable
private fun BoxScope.ReaderControls(
    entry: NavBackStackEntry,
    navController: NavHostController,
    reader: ReaderViewModel,
    setlist: SetlistPlayerViewModel?,
    view: KClass<out ReaderState>,
) {
    val annotations: AnnotationViewModel = viewModel()
    val annotating by annotations.annotating.collectAsStateWithLifecycle()
    val marksReady by annotations.ready.collectAsStateWithLifecycle()
    val previous = entry.toRoute<Reader>().previous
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
    if (annotating) return
    // Only when Volti can keep a correction: not while the marks load.
    LinesSwitch(view, previous, reader::setLinesView, { reader.correctingLines = true }.takeIf { marksReady })
    // Not over the annotation toolbar, which is at the bottom too.
    setlist?.let { SetlistLine(it) }
    PieceTitle(reader::step, onOpen = navController::replaceReader)
}

/** Only once the score shows, and not on the [previous] version, which is there to compare marks. */
@Composable
private fun BoxScope.LinesSwitch(
    view: KClass<out ReaderState>,
    previous: Boolean,
    onChange: (Boolean) -> Unit,
    onCorrect: (() -> Unit)?,
) {
    val lines = view == ReaderState.Lines::class
    if (!previous && (lines || view == ReaderState.Page::class)) {
        LinesButton(lines, onChange, Modifier.align(Alignment.TopEnd))
        if (lines && onCorrect != null) CorrectLinesButton(onCorrect, Modifier.align(Alignment.TopEnd))
    }
}

/** A turn of the reader goes to the setlist and the annotations. A screen of lines that moves on is a turn too. */
@Composable
private fun HearTurns(reader: ReaderViewModel, setlist: SetlistPlayerViewModel?, annotations: AnnotationViewModel) {
    LaunchedEffect(reader, setlist, annotations) {
        var before: Any? = null
        reader.state.mapNotNull { state ->
            when (state) {
                is ReaderState.Page -> state.index to state.half
                is ReaderState.Lines -> state.strips.first().at
                else -> null
            }
        }.distinctUntilChanged()
            .collect { now ->
                // To switch between pages and lines is not a turn.
                if (before?.let { it::class } == now::class) {
                    setlist?.turned()
                    annotations.notice.turned()
                }
                before = now
            }
    }
}

/**
 * The jumps that I set go to the reader's turns when I set or erase them. Not on the [previous] version, which is only
 * to look at, because the jumps belong to the new version. While I set the target of a jump, turns pass them.
 */
@Composable
private fun FollowJumps(reader: ReaderViewModel, annotations: AnnotationViewModel, previous: Boolean) {
    LaunchedEffect(reader, annotations) {
        if (!previous) {
            // After the load, the reader takes the first list as the jumps that were there when the score opened.
            annotations.ready.first { it }
            annotations.jumps.collect { jumps ->
                reader.setJumps(
                    jumps.map {
                        PageJump(it.id, it.fromPage, it.toPage, it.fromY / PAGE_WIDTH, it.toY / PAGE_WIDTH)
                    },
                )
            }
        }
    }
    // Not while I annotate: the lines of the view must not move under my pen. Once at the start also then, when
    // Android stopped Volti while I annotated.
    LaunchedEffect(reader, annotations) {
        annotations.ready.first { it }
        reader.markReach = annotations.reach.first()
        annotations.annotating.collectLatest { writing ->
            if (!writing) annotations.reach.collect { reader.markReach = it }
        }
    }
    LaunchedEffect(reader, annotations) {
        if (!previous) annotations.lineBorders.borders.collect { reader.lineBorders = it }
    }
    LaunchedEffect(reader, annotations) { annotations.jumpStart.collect { reader.findingTarget = it != null } }
}

/** Another piece in place of the one in the reader. Back thus still goes to the list where I opened the first. */
private fun NavHostController.replaceReader(next: Reader) = navigate(next) { popUpTo<Reader> { inclusive = true } }

/** The reader with my annotations over it and, for a piece of a setlist, the way on to the next piece. */
@Composable
private fun ReaderDestination(entry: NavBackStackEntry, navController: NavHostController) {
    // Annotations go over the reader through its slots. The reader itself does not know about them.
    val annotations: AnnotationViewModel = viewModel()
    // A setlist does too. Past the ends of a piece, the next or previous piece takes the place of this one. Back
    // thus still goes to the setlist.
    val inSetlist = entry.toRoute<Reader>().setlistId != null
    val setlist: SetlistPlayerViewModel? = if (inSetlist) viewModel() else null
    // The reader's own ViewModel, for its turns. The setlist and the annotations hear them here, not the reader.
    // A notice over the music goes at the first turn, because I continue to play.
    val reader: ReaderViewModel = viewModel()
    HearTurns(reader, setlist, annotations)
    FollowJumps(reader, annotations, previous = entry.toRoute<Reader>().previous)
    val annotating by annotations.annotating.collectAsStateWithLifecycle()
    val splits by annotations.splits.collectAsStateWithLifecycle()
    val marksReady by annotations.ready.collectAsStateWithLifecycle()
    // Only which view shows, so that a turn does not compose all of this again.
    val view by remember(reader) { reader.state.map { it::class } }.collectAsStateWithLifecycle(
        ReaderState.Loading::class,
    )
    // Two fingers zoom in when I annotate. The reader only shows its page image enlarged.
    val zoom = remember { PageZoom() }
    ReaderScreen(
        modifier = Modifier.zoomToAnnotate(zoom, enabled = annotating),
        enlarged = { Enlarged(zoom.scale, zoom.offset.x, zoom.offset.y) },
        splits = splits,
        // Only when Volti can keep a line. Not on the previous version, only to look at, nor while the marks load.
        onSplit = remember(annotations, marksReady) { annotations::setSplit.takeIf { marksReady } },
        // Only while the reader is the resumed screen. A second tap during the crossfade would also pop the
        // library and leave nothing on screen.
        onBack = dropUnlessSettled { navController.popBackStack() },
        overlay = { pages -> PageAnnotations(pages, annotations, zoom) },
        typing = annotations.editing.collectAsStateWithLifecycle().value != null,
        onBorders = annotations.lineBorders::set,
        controls = {
            // While I correct the lines, the reader shows only that. Back is Done.
            if (view == ReaderState.Correcting::class) {
                BackHandler { reader.correctingLines = false }
            } else {
                ReaderControls(entry, navController, reader, setlist, view)
            }
        },
        onEdge = setlist?.let { player ->
            { step ->
                // Found while the screen was off. It opens when I am back, and Volti does not drop it.
                player.go(
                    step,
                ) { next ->
                    entry.lifecycle.withResumed {
                        navController.replaceReader(next)
                    }
                }
            }
        },
    )
}
