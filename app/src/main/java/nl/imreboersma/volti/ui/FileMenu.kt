package nl.imreboersma.volti.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.map
import nl.imreboersma.volti.R
import nl.imreboersma.volti.data.NameFormat
import nl.imreboersma.volti.data.ReaderSettingsStore
import nl.imreboersma.volti.data.cleanName
import nl.imreboersma.volti.db.EnsembleFile
import nl.imreboersma.volti.db.NameParts
import nl.imreboersma.volti.ui.components.Status
import nl.imreboersma.volti.ui.components.StatusLabel
import nl.imreboersma.volti.ui.components.fieldColors
import nl.imreboersma.volti.ui.components.oneLine

/**
 * My name for [file], in its pieces, and on one line in my own convention. It starts from the name the file has, or its
 * cleaned file name. The title must have text. If I tap "Use the file name", it returns to the name of the file, and
 * [onSave] gets null. A part
 * without a name of my own gets the name from its first page, in my format, from [suggestions], unless I typed first.
 * When I save a name that Rename read from a scan, Rename learns from what I changed in it.
 */
@Composable
fun RenameFile(
    file: EnsembleFile,
    suggestions: NameSuggestions,
    onSave: (String?, NameParts?) -> Unit,
    onCancel: () -> Unit,
) {
    // Not before my format is known: a format that changes under the fields would put back what I typed (rotation).
    val format = rememberNameFormat() ?: return
    // The pieces of my name, else of the cleaned file name.
    val start = remember(file.fileId) { file.parts ?: format.parts(file.displayName ?: cleanName(file.name)) }
    val fields = Field.entries.map { field ->
        rememberSaveable(file.fileId, field) { mutableStateOf(field.of(start).orEmpty()) }
    }
    var typed by rememberSaveable(file.fileId) { mutableStateOf(false) }
    // Rename learns only from a suggestion that I saw in the fields, not from one that came after I typed.
    var filled by rememberSaveable(file.fileId) { mutableStateOf(false) }
    val suggestion by suggestions.state.collectAsStateWithLifecycle()
    // Only for a part without a name of my own: a name I chose is never replaced.
    val mine = suggestion?.takeIf { it.fileId == file.fileId && file.displayName == null }
    DisposableEffect(file.fileId) {
        suggestions.suggest(file)
        onDispose(suggestions::stop)
    }
    LaunchedEffect(mine?.parts) {
        val parts = mine?.parts
        if (!typed && parts != null) {
            Field.entries.forEachIndexed { i, field -> fields[i].value = field.of(parts).orEmpty() }
            filled = true
        }
    }
    fun save() {
        val (title, composer, arranger, instrument) = fields.map { it.value.trim().ifEmpty { null } }
        val parts = NameParts(title ?: return, composer, arranger, instrument)
        val line = format.name(parts)
        // The line can be the file name and still have a piece that the line does not show, such as the arranger.
        val name = chosenName(file, line) ?: line.takeIf { format.parts(it) != parts }
        if (filled && name != null) mine?.let { suggestions.learn(it, name) }
        onSave(name, parts.takeIf { name != null })
    }
    AlertDialog(
        onDismissRequest = onCancel,
        // A tap beside the dialogue does not throw away what I typed (#142).
        properties = DialogProperties(dismissOnClickOutside = !typed),
        title = { Text(stringResource(R.string.rename)) },
        text = {
            // Scrolls, because a file name of thousands of characters must not push the buttons below out of reach.
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Field.entries.forEachIndexed { i, field ->
                    val last = i == Field.entries.lastIndex
                    OutlinedTextField(
                        colors = fieldColors(),
                        value = fields[i].value,
                        onValueChange = {
                            fields[i].value = it.oneLine()
                            typed = true
                        },
                        label = { Text(stringResource(field.label)) },
                        singleLine = true,
                        // Enter goes to the next field, and in the last one it does what Save does (android.md).
                        keyboardOptions = KeyboardOptions(imeAction = if (last) ImeAction.Done else ImeAction.Next),
                        keyboardActions = KeyboardActions(onDone = { save() }),
                    )
                }
                RenameNotes(file, mine?.takeIf { !typed }) { onSave(null, null) }
            }
        },
        confirmButton = {
            TextButton(onClick = ::save, enabled = fields.first().value.isNotBlank()) {
                Text(
                    stringResource(R.string.rename),
                )
            }
        },
        dismissButton = { TextButton(onClick = onCancel) { Text(stringResource(R.string.cancel)) } },
    )
}

/** Under the fields: where the suggestion [from] comes from, the file name, and the way back to it. */
@Composable
private fun RenameNotes(file: EnsembleFile, from: NameSuggestion?, onUseFileName: () -> Unit) {
    // A name that OCR read from a scan can have a wrong letter, so I check it.
    from?.let {
        val line = sourceLine(it)
        if (line == R.string.from_scan) {
            StatusLabel(stringResource(line), status = Status.Changed)
        } else {
            SmallText(stringResource(line))
        }
    }
    // The name in Google Drive or in the place it came from. That name stays as it is.
    SmallText(stringResource(R.string.file_name, file.name))
    if (file.displayName != null) TextButton(onClick = onUseFileName) { Text(stringResource(R.string.use_file_name)) }
}

/** The fields of Rename (#126), each a piece of the name. */
private enum class Field(val label: Int, val of: (NameParts) -> String?) {
    Title(R.string.name_title, NameParts::title),
    Composer(R.string.name_composer, NameParts::composer),
    Arranger(R.string.name_arranger, NameParts::arranger),
    Instrument(R.string.name_instrument, NameParts::instrument),
}

/** What Rename says under the fields about where [suggestion] comes from, as it reads, and after. */
fun sourceLine(suggestion: NameSuggestion) = when {
    !suggestion.done -> R.string.reading_first_page
    suggestion.name == null -> R.string.from_file_name
    suggestion.scan -> R.string.from_scan
    else -> R.string.from_first_page
}

@Composable
private fun SmallText(text: String) =
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

/**
 * What the name [typed] for [file] means. It is null (its file name, which follows renames in Drive) when it is empty
 * or when it is the file name itself. The cleaned name that the dialogue starts from is a name I chose if I save it as
 * it is. The list shows it.
 */
fun chosenName(file: EnsembleFile, typed: String): String? {
    val name = typed.trim()
    return name.takeUnless { it.isEmpty() || it == file.name }
}

/** My name format from Settings: how a list splits the name of a part into its pieces (#126). */
@Composable
fun rememberNameFormat(): NameFormat? {
    val context = LocalContext.current
    val format = remember { ReaderSettingsStore(context).settings.map { it.nameFormat } }
    return format.collectAsStateWithLifecycle(null).value
}
