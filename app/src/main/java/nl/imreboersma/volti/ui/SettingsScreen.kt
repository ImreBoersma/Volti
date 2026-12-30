package nl.imreboersma.volti.ui

import android.app.Application
import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import nl.imreboersma.volti.R
import nl.imreboersma.volti.annotate.MarkChoices
import nl.imreboersma.volti.annotate.MarkChoicesStore
import nl.imreboersma.volti.data.Credits
import nl.imreboersma.volti.data.EnsembleColors
import nl.imreboersma.volti.data.Learned
import nl.imreboersma.volti.data.Lessons
import nl.imreboersma.volti.data.NameFormat
import nl.imreboersma.volti.data.NameLearning
import nl.imreboersma.volti.data.PartLearning
import nl.imreboersma.volti.data.ReaderSettings
import nl.imreboersma.volti.data.ReaderSettingsStore
import nl.imreboersma.volti.data.TapTurns
import nl.imreboersma.volti.data.ToolbarPlace
import nl.imreboersma.volti.data.VoltiColor
import nl.imreboersma.volti.data.Writes
import nl.imreboersma.volti.data.instrumentGroup
import nl.imreboersma.volti.data.partNotation
import nl.imreboersma.volti.db.Ensemble
import nl.imreboersma.volti.db.VoltiDatabase
import nl.imreboersma.volti.db.shownColor
import nl.imreboersma.volti.drive.Syncer
import nl.imreboersma.volti.ui.components.AppBackButton
import nl.imreboersma.volti.ui.components.ChoiceRow
import nl.imreboersma.volti.ui.components.ListCard
import nl.imreboersma.volti.ui.components.ListItemRow
import nl.imreboersma.volti.ui.components.NAME_LINES
import nl.imreboersma.volti.ui.components.SecondaryButton
import nl.imreboersma.volti.ui.components.SectionHeading
import nl.imreboersma.volti.ui.components.Space
import nl.imreboersma.volti.ui.components.SwitchRow
import nl.imreboersma.volti.ui.components.VoltiIcons
import nl.imreboersma.volti.ui.components.cardRow
import nl.imreboersma.volti.ui.components.fieldColors
import nl.imreboersma.volti.ui.components.oneLine
import nl.imreboersma.volti.ui.theme.MaxContentWidth
import nl.imreboersma.volti.ui.theme.fill
import nl.imreboersma.volti.ui.theme.onEnsembleFill

class SettingsViewModel(app: Application) : AndroidViewModel(app) {
    private val readerSettings = ReaderSettingsStore(app)
    private val dao = VoltiDatabase.get(app).ensembles()
    private val syncer = Syncer.get(app)

    val settings: StateFlow<ReaderSettings> = readerSettings.settings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ReaderSettings())

    val ensembles: StateFlow<List<Ensemble>?> =
        dao.all().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val learning = PartLearning.get(app)

    /**
     * What Volti learned about my parts, for each instrument, named by what I typed for it ("Hoorn 1, F Horn 2"). It
     * includes the words that I told it to forget. Null until the words load.
     */
    val learned: StateFlow<List<LearnedFor>?> = combine(
        dao.all(),
        learning.models,
        learning.forgotten.words,
    ) { ensembles, models, forgotten ->
        (models.keys + forgotten.keys).mapNotNull { group ->
            val words = models[group]?.learned ?: Learned(emptyList(), emptyList())
            val gone = forgotten[group].orEmpty().sorted()
            if (words.yes.isEmpty() && words.no.isEmpty() && gone.isEmpty()) return@mapNotNull null
            val instruments = ensembles.filter {
                instrumentGroup(
                    it.instrument,
                ) == group
            }.map { it.instrument }.distinct()
            if (instruments.isEmpty()) return@mapNotNull null // No ensemble plays it any more.
            LearnedFor(group, instruments.joinToString(", "), words, gone)
        }.sortedBy { it.instruments }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val nameLearning = NameLearning(app)

    /** What Rename learned from the names I saved: the stamps it leaves out and my corrections. Null until loaded. */
    val nameLessons: StateFlow<Lessons?> = nameLearning.lessons
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Rename uses this line in a name again. */
    fun forgetStamp(line: String) {
        Writes.launch { nameLearning.forgetStamp(line) }
    }

    /** Rename no longer corrects [wrong]. */
    fun forgetCorrection(wrong: String) {
        Writes.launch { nameLearning.forgetCorrection(wrong) }
    }

    /** Undoes a wrong lesson. [word] no longer counts for [group]. */
    fun forget(group: String, word: String) {
        Writes.launch { learning.forgotten.forget(group, word) }
    }

    /** For a word that I forgot by mistake. [word] counts again. */
    fun remember(group: String, word: String) {
        Writes.launch { learning.forgotten.remember(group, word) }
    }

    /** The ensembles that hold parts I imported. When I remove one, Volti says that those parts go permanently. */
    val withImports: StateFlow<Set<Long>> = VoltiDatabase.get(app).files().withImports().map { it.toSet() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    private val marks = MarkChoicesStore(app)

    /** The pen colours and the symbols that the toolbar shows (#120). */
    val markChoices: StateFlow<MarkChoices> =
        marks.choices.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), MarkChoices.of(null, null))

    /** A change to the colours or the symbols of the toolbar. */
    fun setMarks(change: suspend MarkChoicesStore.() -> Unit) {
        Writes.launch { marks.change() }
    }

    /** A change to how the reader shows a score, or to how Rename names a part. */
    fun setReading(change: suspend ReaderSettingsStore.() -> Unit) {
        Writes.launch { readerSettings.change() }
    }

    /** A new instrument changes which parts Volti suggests as mine. What I already decided stays. */
    fun rename(ensemble: Ensemble, name: String, instrument: String) {
        if (name.isBlank() || instrument.isBlank()) return
        Writes.launch { dao.rename(ensemble.id, name.trim(), instrument.trim()) }
    }

    fun setColor(ensemble: Ensemble, color: VoltiColor) {
        Writes.launch { dao.setColor(ensemble.id, color.name) }
    }

    /** The ensemble goes, and the PDFs that only it needed. Volti does not change Drive. */
    fun remove(ensemble: Ensemble) {
        Writes.launch { syncer.remove(ensemble) }
    }
}

/** The words learned for one instrument [group], shown under [instruments], and those I told it to [forgotten]. */
data class LearnedFor(val group: String, val instruments: String, val words: Learned, val forgotten: List<String>)

/** The sections of Settings, each on a page of its own. [detail] says what is in it, in the list of sections. */
enum class SettingsSection(@param:StringRes val title: Int, @param:StringRes val detail: Int) {
    READING(R.string.reading, R.string.reading_section_detail),
    MARKS(R.string.marks_section, R.string.annotate_section_detail),
    APPEARANCE(R.string.appearance, R.string.appearance_section_detail),
    ENSEMBLES(R.string.ensembles, R.string.ensembles_section_detail),
    LEARNING(R.string.learning, R.string.learning_section_detail),
    BACKUP(R.string.backup, R.string.backup_section_detail),
}

/** How wide the list of sections is, beside the open section in a wide window. */
private val SECTIONS_WIDTH = 320.dp

/**
 * Settings: a list of sections, and the page of the section that I open, as in the settings of Android. In a wide
 * window the list is beside the page. In a narrower window the page takes the window, and Back goes to the list.
 */
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    viewModel: SettingsViewModel = viewModel(),
    backup: BackupViewModel = viewModel(),
) {
    var open by rememberSaveable { mutableStateOf<SettingsSection?>(null) }
    val window = LocalWindowInfo.current.containerSize
    val expanded = with(LocalDensity.current) { window.width.toDp() } >= EXPANDED_WIDTH
    BackHandler(enabled = open != null && !expanded) { open = null }
    // A wide window shows Reading before I pick a section. It stays open when the window gets narrower.
    LaunchedEffect(expanded) { if (expanded && open == null) open = SettingsSection.READING }

    Scaffold(modifier = Modifier.fillMaxSize()) { padding ->
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .consumeWindowInsets(padding)
                .imePadding()
                .padding(Space.s4),
        ) {
            // A wide window shows a page before I pick one.
            val page = open ?: SettingsSection.READING.takeIf { expanded }
            if (expanded || page == null) {
                Column(
                    modifier = Modifier.widthIn(max = if (expanded) SECTIONS_WIDTH else MaxContentWidth)
                        .fillMaxHeight()
                        .verticalScroll(rememberScrollState()),
                ) {
                    SettingsHeader(onBack)
                    SectionList(selected = page.takeIf { expanded }, onOpen = { open = it })
                }
            }
            page?.let { section ->
                Column(
                    modifier = Modifier
                        .widthIn(max = MaxContentWidth)
                        .fillMaxSize()
                        .padding(start = if (expanded) Space.s6 else 0.dp),
                ) {
                    PageTitle(section, onBack = if (expanded) null else ({ open = null }))
                    SectionPage(section, viewModel, backup)
                }
            }
        }
    }
    RestoreQuestion(backup)
}

/** The name of [section] above its page. With [onBack], a button goes back to the list of sections. */
@Composable
private fun PageTitle(section: SettingsSection, onBack: (() -> Unit)?) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        onBack?.let { AppBackButton(it, stringResource(R.string.back_to_settings)) }
        Text(
            stringResource(section.title),
            style = MaterialTheme.typography.headlineLarge,
            modifier = Modifier.semantics { heading() },
        )
    }
}

/** One row for each section. In a wide window the open one is [selected]. */
@Composable
private fun SectionList(selected: SettingsSection?, onOpen: (SettingsSection) -> Unit) {
    val sections = SettingsSection.entries
    Column(modifier = Modifier.selectableGroup()) {
        sections.forEachIndexed { i, section ->
            val chosen = section == selected
            ListItemRow(
                title = stringResource(section.title),
                detail = stringResource(section.detail),
                onClick = { onOpen(section) },
                modifier = Modifier
                    .cardRow(first = i == 0, last = i == sections.lastIndex, selected = chosen)
                    .semantics { if (selected != null) this.selected = chosen },
            )
        }
    }
}

/** What one section holds. Each section starts at its top. */
@Composable
private fun SectionPage(section: SettingsSection, viewModel: SettingsViewModel, backup: BackupViewModel) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val markChoices by viewModel.markChoices.collectAsStateWithLifecycle()
    val ensembles by viewModel.ensembles.collectAsStateWithLifecycle()
    val withImports by viewModel.withImports.collectAsStateWithLifecycle()
    val learned by viewModel.learned.collectAsStateWithLifecycle()
    val nameLessons by viewModel.nameLessons.collectAsStateWithLifecycle()
    val backupState by backup.state.collectAsStateWithLifecycle()
    val backupActions = rememberBackupActions(backup)
    key(section) {
        LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(top = Space.s3)) {
            when (section) {
                SettingsSection.READING ->
                    readingItems(
                        settings,
                        { on -> viewModel.setReading { setCropMargins(on) } },
                        { on -> viewModel.setReading { setHalfPageTurns(on) } },
                        { on -> viewModel.setReading { setTwoPages(on) } },
                        { on -> viewModel.setReading { setInverted(on) } },
                        { taps -> viewModel.setReading { setTapTurns(taps) } },
                        { on -> viewModel.setReading { setTimeAndBattery(on) } },
                    )

                SettingsSection.MARKS -> {
                    item {
                        Column(Modifier.cardRow(first = true, last = true)) {
                            ToolbarPlaceRow(settings.toolbarPlace) { viewModel.setReading { setToolbarPlace(it) } }
                        }
                    }
                    toolItems(settings.toolbarTools) { change -> viewModel.setReading { changeToolbarTools(change) } }
                    markChoiceItems(
                        markChoices,
                        { change -> viewModel.setMarks { changeColors(change) } },
                        { change -> viewModel.setMarks { changeStamps(change) } },
                    )
                }

                SettingsSection.APPEARANCE -> {
                    item { Column(Modifier.cardRow(first = true, last = true)) { LanguageRow() } }
                    item { Spacer(Modifier.height(Space.s3)) }
                    item {
                        Column(Modifier.cardRow(first = true, last = true)) {
                            NameFormatRow(settings.nameFormat) { viewModel.setReading { setNameFormat(it) } }
                        }
                    }
                }

                SettingsSection.ENSEMBLES -> ensembleItems(ensembles, withImports, settings.wifiOnly, viewModel)

                SettingsSection.LEARNING -> {
                    learnedItems(learned, onForget = viewModel::forget, onRemember = viewModel::remember)
                    nameLessonItems(nameLessons, viewModel::forgetStamp, viewModel::forgetCorrection)
                }

                SettingsSection.BACKUP -> backupItems(backupState, backupActions.backUp, backupActions.restore)
            }
        }
    }
}

/** Downloads only on Wi-Fi, then my ensembles with their names, what I play in each, their colours, and how to remove one. */
private fun LazyListScope.ensembleItems(
    ensembles: List<Ensemble>?,
    withImports: Set<Long>,
    wifiOnly: Boolean,
    viewModel: SettingsViewModel,
) {
    // Parts can be large: on mobile data they wait for Wi-Fi, unless I open one.
    item {
        ListCard(Modifier.padding(bottom = Space.s4)) {
            SwitchRow(
                title = stringResource(R.string.wifi_only),
                detail = stringResource(R.string.wifi_only_detail),
                checked = wifiOnly,
                onChange = { on -> viewModel.setReading { setWifiOnly(on) } },
            )
        }
    }
    if (ensembles?.isEmpty() == true) {
        item {
            Text(
                stringResource(R.string.no_ensembles),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    val shown = ensembles.orEmpty()
    itemsIndexed(shown, key = { _, item -> item.id }) { i, ensemble ->
        Column(Modifier.cardRow(first = i == 0, last = i == shown.lastIndex)) {
            EnsembleSettings(
                ensemble,
                hasImports = ensemble.id in withImports,
                onSave = viewModel::rename,
                onColor = viewModel::setColor,
                onRemove = viewModel::remove,
            )
            if (i < shown.lastIndex) HorizontalDivider()
        }
    }
}

/** Back to the library, beside the screen's title. */
@Composable
private fun SettingsHeader(onBack: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        AppBackButton(onBack, stringResource(R.string.back_to_library))
        Text(stringResource(R.string.settings), style = MaterialTheme.typography.headlineLarge)
    }
}

/** How scores open: margins cropped or not, and whether a page turns in halves. */
private fun LazyListScope.readingItems(
    settings: ReaderSettings,
    onCropMargins: (Boolean) -> Unit,
    onHalfPageTurns: (Boolean) -> Unit,
    onTwoPages: (Boolean) -> Unit,
    onInverted: (Boolean) -> Unit,
    onTapTurns: (TapTurns) -> Unit,
    onTimeAndBattery: (Boolean) -> Unit,
) {
    item {
        ListCard {
            // A tap that I did not mean, on the notes or from the hand that holds the tablet, turns the page.
            ChoiceRow(
                stringResource(R.string.tap_turns),
                settings.tapTurns,
                TapTurns.entries,
                { stringResource(it.label) },
                onTapTurns,
                detail = stringResource(R.string.tap_turns_detail),
            )
            HorizontalDivider()
            SwitchRow(
                title = stringResource(R.string.crop_margins),
                detail = stringResource(R.string.crop_margins_detail),
                checked = settings.cropMargins,
                onChange = onCropMargins,
            )
            HorizontalDivider()
            SwitchRow(
                title = stringResource(R.string.half_page_turns),
                detail = stringResource(R.string.half_page_turns_detail),
                checked = settings.halfPageTurns,
                onChange = onHalfPageTurns,
            )
            HorizontalDivider()
            SwitchRow(
                title = stringResource(R.string.two_pages),
                detail = stringResource(R.string.two_pages_detail),
                checked = settings.twoPages,
                onChange = onTwoPages,
            )
            HorizontalDivider()
            SwitchRow(
                title = stringResource(R.string.inverted_score),
                detail = stringResource(R.string.inverted_score_detail),
                checked = settings.inverted,
                onChange = onInverted,
            )
            HorizontalDivider()
            SwitchRow(
                title = stringResource(R.string.time_and_battery),
                detail = stringResource(R.string.time_and_battery_detail),
                checked = settings.timeAndBattery,
                onChange = onTimeAndBattery,
            )
        }
    }
}

/** What Volti learned about my parts, for each instrument. I can forget each word, or make it count again. */
private fun LazyListScope.learnedItems(
    learned: List<LearnedFor>?,
    onForget: (group: String, word: String) -> Unit,
    onRemember: (group: String, word: String) -> Unit,
) {
    // Where suggestions come from, so that I can see and undo a wrong lesson.
    item { SectionHeading(stringResource(R.string.learned_heading), top = 0.dp) }
    // Null until the words load. Show "nothing learned yet" only when that is true.
    if (learned == null) return
    if (learned.isEmpty()) {
        item {
            Text(
                stringResource(R.string.learned_empty),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    itemsIndexed(learned, key = { _, item -> "learned:" + item.group }) { i, group ->
        Column(Modifier.cardRow(first = i == 0, last = i == learned.lastIndex)) {
            LearnedWords(
                group,
                onForget = { onForget(group.group, it) },
                onRemember = { onRemember(group.group, it) },
            )
            if (i < learned.lastIndex) HorizontalDivider()
        }
    }
}

/**
 * What Rename learned from the names that I saved for scans: the lines it leaves out (a stamp that I replaced) and my
 * corrections. A tap forgets one. It does not come back, but Rename learns it again when I make the same change.
 */
private fun LazyListScope.nameLessonItems(
    lessons: Lessons?,
    onForgetStamp: (String) -> Unit,
    onForgetCorrection: (String) -> Unit,
) {
    item { SectionHeading(stringResource(R.string.name_lessons_heading)) }
    if (lessons == null) return
    item {
        Column(
            verticalArrangement = Arrangement.spacedBy(Space.s1),
            modifier = Modifier.cardRow(first = true, last = true).padding(vertical = Space.s2),
        ) {
            if (lessons.stamps.isEmpty() && lessons.corrections.isEmpty()) {
                Text(stringResource(R.string.name_lessons_empty), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (lessons.stamps.isNotEmpty()) {
                SmallLabel(stringResource(R.string.name_lessons_stamps))
                ForgetChips(lessons.stamps.sorted(), forgotten = false, onTap = onForgetStamp)
            }
            if (lessons.corrections.isNotEmpty()) {
                SmallLabel(stringResource(R.string.name_lessons_corrections))
                val shown = lessons.corrections.entries.sortedBy {
                    it.key
                }.associate { (wrong, right) ->
                    "$wrong → $right" to
                        wrong
                }
                ForgetChips(shown.keys.toList(), forgotten = false, onTap = { onForgetCorrection(shown.getValue(it)) })
            }
        }
    }
}

@Composable
private fun SmallLabel(text: String) =
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

/** A chip for each of [words]. A tap forgets a word, or brings back one that is [forgotten]. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ForgetChips(words: List<String>, forgotten: Boolean, onTap: (String) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.s2)) {
        words.forEach { word ->
            val action = stringResource(if (forgotten) R.string.remember_word else R.string.forget_word, word)
            InputChip(
                selected = false,
                onClick = { onTap(word) },
                label = { Text(word) },
                // Says once what a tap does. TalkBack does not read the mark next to the word as a separate sign.
                trailingIcon = {
                    Text(
                        if (forgotten) "+" else "×",
                        modifier = Modifier.clearAndSetSemantics {},
                    )
                },
                modifier = Modifier.semantics { contentDescription = action },
            )
        }
    }
}

/**
 * For one instrument, the words that make Volti suggest a part and the words that stop it. I can forget each of them.
 * The forgotten words are here too, and I can make each count again. A tap loses nothing. A forgotten word stays here
 * until I make it count again.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LearnedWords(group: LearnedFor, onForget: (String) -> Unit, onRemember: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(Space.s1), modifier = Modifier.padding(vertical = Space.s2)) {
        Text(
            group.instruments,
            style = MaterialTheme.typography.bodyLarge,
            maxLines = NAME_LINES,
            overflow = TextOverflow.Ellipsis,
        )
        listOf(
            Triple(R.string.learned_yes, group.words.yes, false),
            Triple(R.string.learned_no, group.words.no, false),
            Triple(R.string.learned_forgotten, group.forgotten, true),
        ).forEach { (label, words, forgotten) ->
            if (words.isEmpty()) return@forEach
            Text(
                stringResource(label),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            ForgetChips(words, forgotten, onTap = { if (forgotten) onRemember(it) else onForget(it) })
        }
    }
}

/**
 * I leave with a name or what I play typed but not saved. Back never discards it, so Volti saves it then. This reads
 * the drafts themselves, not a copy of a composition, because the last key can come in the same frame as Back. It saves
 * only my changes from the start of the draft. Thus it does not put back a name that a restore gave in the meantime.
 */
@Composable
private fun SaveDraftOnLeave(
    ensemble: Ensemble,
    nameDraft: MutableState<String>,
    instrumentDraft: MutableState<String>,
    onSave: (Ensemble, String, String) -> Unit,
) {
    val started = remember(nameDraft, instrumentDraft) { ensemble }
    val now by rememberUpdatedState(ensemble)
    DisposableEffect(nameDraft, instrumentDraft) {
        onDispose {
            fun typed(draft: String, from: String) = draft.trim().takeIf { it.isNotBlank() && it != from }
            val newName = typed(nameDraft.value, started.name)
            val newInstrument = typed(instrumentDraft.value, started.instrument)
            if (newName != null || newInstrument != null) {
                onSave(now, newName ?: now.name, newInstrument ?: now.instrument)
            }
        }
    }
}

@Composable
private fun EnsembleSettings(
    ensemble: Ensemble,
    hasImports: Boolean,
    onSave: (Ensemble, String, String) -> Unit,
    onColor: (Ensemble, VoltiColor) -> Unit,
    onRemove: (Ensemble) -> Unit,
) {
    val nameDraft = rememberSaveable(ensemble.id, ensemble.name) { mutableStateOf(ensemble.name) }
    val instrumentDraft = rememberSaveable(ensemble.id, ensemble.instrument) { mutableStateOf(ensemble.instrument) }
    var name by nameDraft
    var instrument by instrumentDraft
    var confirming by rememberSaveable { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    fun save() {
        val changed = name.trim() != ensemble.name || instrument.trim() != ensemble.instrument
        if (changed && name.isNotBlank() && instrument.isNotBlank()) onSave(ensemble, name, instrument)
    }

    // There is no Save button: a field saves as I leave it, and an emptied one gets its old text back.
    fun savedOnLeaving(draft: MutableState<String>, saved: String) = Modifier.onFocusChanged {
        if (!it.isFocused) {
            if (draft.value.isBlank()) draft.value = saved
            save()
        }
    }
    SaveDraftOnLeave(ensemble, nameDraft, instrumentDraft, onSave)
    // A field can keep the focus while I go to another app, and Android can end Volti there.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { save() }

    Column(verticalArrangement = Arrangement.spacedBy(Space.s2), modifier = Modifier.padding(vertical = Space.s3)) {
        Row(horizontalArrangement = Arrangement.spacedBy(Space.s2)) {
            OutlinedTextField(
                colors = fieldColors(),
                value = name,
                onValueChange = { name = it.oneLine() },
                label = { Text(stringResource(R.string.ensemble_label)) },
                singleLine = true,
                // Enter goes to the next field. On the last field, it leaves the field, which saves.
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                modifier = savedOnLeaving(nameDraft, ensemble.name).weight(1f),
            )
            OutlinedTextField(
                colors = fieldColors(),
                value = instrument,
                onValueChange = { instrument = it.oneLine() },
                label = { Text(stringResource(R.string.what_you_play)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
                modifier = savedOnLeaving(instrumentDraft, ensemble.instrument).weight(1f),
            )
        }
        EnsembleColorChoice(ensemble.shownColor) { onColor(ensemble, it) }
        SecondaryButton(onClick = { confirming = true }) { Text(stringResource(R.string.remove)) }
    }
    if (confirming) {
        RemoveEnsembleDialog(
            ensemble,
            hasImports,
            onRemove = {
                confirming = false
                onRemove(ensemble)
            },
            onDismiss = { confirming = false },
        )
    }
}

/** The colours that an ensemble can have, each with its name. A tap gives it that colour at once, as a switch does. */
@Composable
private fun EnsembleColorChoice(chosen: VoltiColor, onPick: (VoltiColor) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val dark = scheme.background.luminance() <= 0.5f
    Column(verticalArrangement = Arrangement.spacedBy(Space.s1)) {
        Text(
            stringResource(R.string.ensemble_color),
            style = MaterialTheme.typography.labelLarge,
            color = scheme.onSurfaceVariant,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.s2), modifier = Modifier.selectableGroup()) {
            EnsembleColors.forEach { color ->
                val picked = color == chosen
                FilterChip(
                    selected = picked,
                    onClick = { onPick(color) },
                    label = { Text(stringResource(color.label)) },
                    // One colour of several. It is a choice of one, not the checkbox that a filter chip says it is.
                    modifier = Modifier.semantics { role = Role.RadioButton },
                    // The colour itself in front, with a check on the current colour. The fill of the chip is not the
                    // only sign.
                    leadingIcon = {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.size(SWATCH).clip(CircleShape).background(color.fill(dark)),
                        ) {
                            if (picked) {
                                Icon(VoltiIcons.Check, contentDescription = null, tint = onEnsembleFill(dark))
                            }
                        }
                    },
                    colors = FilterChipDefaults.filterChipColors(
                        labelColor = scheme.onSurface,
                        selectedContainerColor = scheme.secondaryContainer,
                        selectedLabelColor = scheme.onSecondaryContainer,
                    ),
                    border = FilterChipDefaults.filterChipBorder(
                        enabled = true,
                        selected = picked,
                        borderColor = scheme.outline,
                    ),
                )
            }
        }
    }
}

private val SWATCH = 20.dp

/** The question before an ensemble goes. It says what goes with it, and what stays. */
@Composable
private fun RemoveEnsembleDialog(
    ensemble: Ensemble,
    hasImports: Boolean,
    onRemove: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                stringResource(R.string.remove_title, ensemble.name),
                maxLines = NAME_LINES,
                overflow = TextOverflow.Ellipsis,
            )
        },
        text = {
            Text(
                removeEnsembleText(
                    LocalResources.current,
                    hasFolder = ensemble.folderId != null,
                    hasImports,
                    device(),
                ),
            )
        },
        confirmButton = {
            TextButton(onClick = onRemove) { Text(stringResource(R.string.remove)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/**
 * The language of Volti: the language of the system, English or Dutch. The row says which. A dialogue picks a different
 * one, and the screens show it at once.
 */
@Composable
private fun LanguageRow() {
    val context = LocalContext.current
    // Read again when the language changes. The activity stays, and only gets the change.
    val locales = LocalConfiguration.current.locales
    val current = remember(locales) { appLanguage(context) }
    ChoiceRow(
        stringResource(R.string.language),
        current,
        AppLanguage.entries,
        { stringResource(it.label) },
        { if (it != current) setAppLanguage(context, it) },
    )
}

private val TapTurns.label
    get() = when (this) {
        TapTurns.HALVES -> R.string.tap_turns_halves
        TapTurns.EDGES -> R.string.tap_turns_edges
        TapTurns.OFF -> R.string.tap_turns_off
    }

private val ToolbarPlace.label
    get() = when (this) {
        ToolbarPlace.BOTTOM -> R.string.toolbar_bottom
        ToolbarPlace.LEFT -> R.string.toolbar_left
        ToolbarPlace.RIGHT -> R.string.toolbar_right
    }

/**
 * The edge of the screen where the toolbar is while I make marks. At a side, it covers less of the last staff. It
 * stays at the same side when I turn the tablet.
 */
@Composable
private fun ToolbarPlaceRow(chosen: ToolbarPlace, onPick: (ToolbarPlace) -> Unit) {
    ChoiceRow(stringResource(R.string.toolbar), chosen, ToolbarPlace.entries, { stringResource(it.label) }, onPick)
}

/**
 * What Rename shows each format with. Names are not translated. The part is in the notation that Rename writes, so
 * its instrument is in Volti's language: "F Horn", "F Hoorn".
 */
private val EXAMPLE = Credits(composer = "Bizet", title = "Farandole", part = "Horn in F")

/** How Rename names a part from its first page: one of a few formats, shown with an example. */
@Composable
private fun NameFormatRow(chosen: NameFormat, onPick: (NameFormat) -> Unit) {
    val context = LocalContext.current
    // A new language redraws Settings in place: the configuration changes, the context stays.
    val example = remember(LocalConfiguration.current.locales) {
        EXAMPLE.copy(part = partNotation(EXAMPLE.part!!, context::instrumentName))
    }
    ChoiceRow(
        stringResource(R.string.name_format),
        chosen,
        NameFormat.entries,
        { it.name(example) },
        onPick,
        detail = stringResource(R.string.name_format_detail, stringResource(R.string.rename)),
    )
}
