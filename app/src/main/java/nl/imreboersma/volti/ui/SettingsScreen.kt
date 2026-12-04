package nl.imreboersma.volti.ui

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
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
import nl.imreboersma.volti.data.EnsembleColours
import nl.imreboersma.volti.data.Learned
import nl.imreboersma.volti.data.PartLearning
import nl.imreboersma.volti.data.ReaderSettings
import nl.imreboersma.volti.data.ReaderSettingsStore
import nl.imreboersma.volti.data.VoltiColour
import nl.imreboersma.volti.data.Writes
import nl.imreboersma.volti.data.instrumentGroup
import nl.imreboersma.volti.db.Ensemble
import nl.imreboersma.volti.db.VoltiDatabase
import nl.imreboersma.volti.db.shownColour
import nl.imreboersma.volti.drive.Syncer
import nl.imreboersma.volti.ui.components.AppBackButton
import nl.imreboersma.volti.ui.components.ListCard
import nl.imreboersma.volti.ui.components.NAME_LINES
import nl.imreboersma.volti.ui.components.PrimaryButton
import nl.imreboersma.volti.ui.components.SecondaryButton
import nl.imreboersma.volti.ui.components.SectionHeading
import nl.imreboersma.volti.ui.components.Space
import nl.imreboersma.volti.ui.components.SwitchRow
import nl.imreboersma.volti.ui.components.VoltiIcons
import nl.imreboersma.volti.ui.components.cardRow
import nl.imreboersma.volti.ui.components.fieldColors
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
     * What was learned about my parts, per instrument, named by what I typed for it ("Hoorn 1, F Horn 2"), with the
     * words I told it to forget. Null while loading.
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

    /** A wrong lesson undone: [word] no longer counts for [group]. */
    fun forget(group: String, word: String) {
        Writes.launch { learning.forgotten.forget(group, word) }
    }

    /** Forgotten by mistake: [word] counts again. */
    fun remember(group: String, word: String) {
        Writes.launch { learning.forgotten.remember(group, word) }
    }

    /** The ensembles holding parts I imported: removing one says those go for good. */
    val withImports: StateFlow<Set<Long>> = VoltiDatabase.get(app).files().withImports().map { it.toSet() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    fun setCropMargins(on: Boolean) {
        Writes.launch { readerSettings.setCropMargins(on) }
    }

    fun setHalfPageTurns(on: Boolean) {
        Writes.launch { readerSettings.setHalfPageTurns(on) }
    }

    /** A new instrument changes what is suggested as my part; what I already decided stays. */
    fun rename(ensemble: Ensemble, name: String, instrument: String) {
        if (name.isBlank() || instrument.isBlank()) return
        Writes.launch { dao.rename(ensemble.id, name.trim(), instrument.trim()) }
    }

    fun setColour(ensemble: Ensemble, colour: VoltiColour) {
        Writes.launch { dao.setColour(ensemble.id, colour.name) }
    }

    /** The ensemble and the PDFs only it needed go; Drive is not touched. */
    fun remove(ensemble: Ensemble) {
        Writes.launch { syncer.remove(ensemble) }
    }
}

/** The words learned for one instrument [group], shown under [instruments], and those I told it to [forgotten]. */
data class LearnedFor(val group: String, val instruments: String, val words: Learned, val forgotten: List<String>)

/** How scores open, and my ensembles: their names, what I play in each, and removing one. */
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    viewModel: SettingsViewModel = viewModel(),
    backup: BackupViewModel = viewModel(),
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val ensembles by viewModel.ensembles.collectAsStateWithLifecycle()
    val withImports by viewModel.withImports.collectAsStateWithLifecycle()
    val learned by viewModel.learned.collectAsStateWithLifecycle()
    val backupState by backup.state.collectAsStateWithLifecycle()
    val backupActions = rememberBackupActions(backup)

    Scaffold(modifier = Modifier.fillMaxSize()) { padding ->
        Column(
            modifier = Modifier
                .widthIn(max = MaxContentWidth)
                .fillMaxSize()
                .padding(padding)
                .consumeWindowInsets(padding)
                .imePadding()
                .padding(Space.s4),
        ) {
            SettingsHeader(onBack)
            LazyColumn(modifier = Modifier.fillMaxSize()) {
                item { Column(Modifier.cardRow(first = true, last = true)) { LanguageRow() } }
                readingItems(settings, viewModel::setCropMargins, viewModel::setHalfPageTurns)
                item { SectionHeading(stringResource(R.string.ensembles)) }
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
                            onColour = viewModel::setColour,
                            onRemove = viewModel::remove,
                        )
                        if (i < shown.lastIndex) HorizontalDivider()
                    }
                }
                learnedItems(learned, onForget = viewModel::forget, onRemember = viewModel::remember)
                backupItems(backupState, backupActions.backUp, backupActions.restore)
            }
        }
    }
    RestoreQuestion(backup)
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
) {
    item { SectionHeading(stringResource(R.string.reading)) }
    item {
        ListCard {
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
        }
    }
}

/** What was learned about my parts, per instrument, each word to forget or bring back. */
private fun LazyListScope.learnedItems(
    learned: List<LearnedFor>?,
    onForget: (group: String, word: String) -> Unit,
    onRemember: (group: String, word: String) -> Unit,
) {
    // Where suggestions come from, so a wrong lesson can be seen and undone.
    item { SectionHeading(stringResource(R.string.learned_heading)) }
    // Null while the words load: "nothing learned yet" only once that is so.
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
 * For one instrument: the words that make Volti suggest a part, and those that stop it, each to forget; and the words
 * forgotten, each to bring back. Nothing is lost by a tap: a forgotten word stays here until I bring it back.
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
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.s2)) {
                words.forEach { word ->
                    val action = stringResource(if (forgotten) R.string.remember_word else R.string.forget_word, word)
                    InputChip(
                        selected = false,
                        onClick = { if (forgotten) onRemember(word) else onForget(word) },
                        label = { Text(word) },
                        // What a tap does, said once: the mark beside the word isn't read out as a sign of its own.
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
    }
}

/**
 * I leave with a name or what I play typed and not saved: Back never discards it, so it is saved then. The drafts
 * themselves, not a composition's copy: the last key can come in the same frame as Back. Only what I changed from
 * where the draft started: a name a restore gave meanwhile isn't put back.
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
    onColour: (Ensemble, VoltiColour) -> Unit,
    onRemove: (Ensemble) -> Unit,
) {
    val nameDraft = rememberSaveable(ensemble.id, ensemble.name) { mutableStateOf(ensemble.name) }
    val instrumentDraft = rememberSaveable(ensemble.id, ensemble.instrument) { mutableStateOf(ensemble.instrument) }
    var name by nameDraft
    var instrument by instrumentDraft
    var confirming by rememberSaveable { mutableStateOf(false) }
    val changed = name.trim() != ensemble.name || instrument.trim() != ensemble.instrument
    val canSave = changed && name.isNotBlank() && instrument.isNotBlank()
    SaveDraftOnLeave(ensemble, nameDraft, instrumentDraft, onSave)

    Column(verticalArrangement = Arrangement.spacedBy(Space.s2), modifier = Modifier.padding(vertical = Space.s3)) {
        Row(horizontalArrangement = Arrangement.spacedBy(Space.s2)) {
            OutlinedTextField(
                colors = fieldColors(),
                value = name,
                onValueChange = { name = it },
                label = { Text(stringResource(R.string.ensemble_label)) },
                singleLine = true,
                // Enter goes on to the next field, and on the last one saves, when there is something to save.
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                modifier = Modifier.weight(1f),
            )
            OutlinedTextField(
                colors = fieldColors(),
                value = instrument,
                onValueChange = { instrument = it },
                label = { Text(stringResource(R.string.what_you_play)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { if (canSave) onSave(ensemble, name, instrument) }),
                modifier = Modifier.weight(1f),
            )
        }
        EnsembleColourChoice(ensemble.shownColour) { onColour(ensemble, it) }
        Row(horizontalArrangement = Arrangement.spacedBy(Space.s2)) {
            PrimaryButton(
                onClick = { onSave(ensemble, name, instrument) },
                enabled = canSave,
            ) { Text(stringResource(R.string.save)) }
            SecondaryButton(onClick = { confirming = true }) { Text(stringResource(R.string.remove)) }
        }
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

/** The colours an ensemble can have, each by its name: a tap gives it that colour at once, as a switch does. */
@Composable
private fun EnsembleColourChoice(chosen: VoltiColour, onPick: (VoltiColour) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val dark = scheme.background.luminance() <= 0.5f
    Column(verticalArrangement = Arrangement.spacedBy(Space.s1)) {
        Text(
            stringResource(R.string.ensemble_colour),
            style = MaterialTheme.typography.labelLarge,
            color = scheme.onSurfaceVariant,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.s2), modifier = Modifier.selectableGroup()) {
            EnsembleColours.forEach { colour ->
                val picked = colour == chosen
                FilterChip(
                    selected = picked,
                    onClick = { onPick(colour) },
                    label = { Text(stringResource(colour.label)) },
                    // One colour of several: a choice of one, not the checkbox a filter chip says it is.
                    modifier = Modifier.semantics { role = Role.RadioButton },
                    // The colour itself in front, with a check on the one it has: not by the chip's fill alone.
                    leadingIcon = {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.size(SWATCH).clip(CircleShape).background(colour.fill(dark)),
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

/** Asked before an ensemble goes: what goes with it, and what stays. */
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
 * Volti's language: the system's, English or Dutch. The row says which; a dialogue picks another, and the screens
 * show it at once.
 */
@Composable
private fun LanguageRow() {
    val context = LocalContext.current
    // Read again when the language changes: the activity stays, and is only told.
    val locales = LocalConfiguration.current.locales
    val current = remember(locales) { appLanguage(context) }
    var choosing by rememberSaveable { mutableStateOf(false) }
    Column(modifier = Modifier.fillMaxWidth().clickable { choosing = true }.padding(vertical = Space.s3)) {
        Text(stringResource(R.string.language), style = MaterialTheme.typography.bodyLarge)
        Text(
            stringResource(current.label),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    if (choosing) {
        AlertDialog(
            onDismissRequest = { choosing = false },
            title = { Text(stringResource(R.string.language)) },
            text = {
                Column(modifier = Modifier.selectableGroup()) {
                    AppLanguage.entries.forEach { language ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .selectable(selected = language == current, role = Role.RadioButton) {
                                    choosing = false
                                    if (language != current) setAppLanguage(context, language)
                                }
                                .padding(vertical = Space.s3),
                        ) {
                            RadioButton(selected = language == current, onClick = null)
                            Text(stringResource(language.label), modifier = Modifier.padding(start = Space.s4))
                        }
                    }
                }
            },
            // Picking one is the choice: the only button is the way out.
            confirmButton = { TextButton(onClick = { choosing = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}
