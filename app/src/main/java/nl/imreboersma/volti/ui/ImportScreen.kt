package nl.imreboersma.volti.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import nl.imreboersma.volti.MAX_SHARED
import nl.imreboersma.volti.R
import nl.imreboersma.volti.db.Ensemble
import nl.imreboersma.volti.drive.Rejection
import nl.imreboersma.volti.ui.components.AppBackButton
import nl.imreboersma.volti.ui.components.NAME_LINES
import nl.imreboersma.volti.ui.components.SecondaryButton
import nl.imreboersma.volti.ui.components.Space
import nl.imreboersma.volti.ui.components.cardRow
import nl.imreboersma.volti.ui.theme.MaxContentWidth

/**
 * [count] PDFs that another app shared with Volti. Which ensemble do they go into? In the ensemble, I then pick the
 * folder, or Volti makes a new ensemble for them. Volti could not copy [notReceived]. [dropped] were more than the
 * maximum for one share.
 */
@Composable
fun ImportIntoScreen(
    count: Int,
    notReceived: List<Pair<String, Rejection>>,
    dropped: Int,
    onChoose: (ensembleId: Long) -> Unit,
    onNewEnsemble: () -> Unit,
    onCancel: () -> Unit,
    viewModel: HomeViewModel = viewModel(),
) {
    val ensembles by viewModel.ensembles.collectAsStateWithLifecycle()
    val res = LocalResources.current
    Scaffold(modifier = Modifier.fillMaxSize()) { padding ->
        Column(modifier = Modifier.widthIn(max = MaxContentWidth).fillMaxSize().padding(padding).padding(Space.s4)) {
            ImportIntoHeader(count, onCancel)
            if (notReceived.isNotEmpty()) {
                Text(
                    notImportedText(res, notReceived, device()),
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(top = Space.s4),
                )
            }
            if (dropped > 0) {
                Text(
                    pluralStringResource(R.plurals.share_dropped, dropped, count(res, MAX_SHARED), count(res, dropped)),
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(top = Space.s4),
                )
            }
            if (count == 0) return@Column // Nothing came in: show only the reason.
            Text(stringResource(R.string.into_which_ensemble), modifier = Modifier.padding(vertical = Space.s4))
            LazyColumn(modifier = Modifier.weight(1f, fill = false)) {
                val shown = ensembles.orEmpty()
                itemsIndexed(shown, key = { _, item -> item.id }) { i, ensemble ->
                    Column(Modifier.cardRow(first = i == 0, last = i == shown.lastIndex)) {
                        EnsembleChoice(ensemble) { onChoose(ensemble.id) }
                        if (i < shown.lastIndex) HorizontalDivider()
                    }
                }
            }
            SecondaryButton(
                onClick = onNewEnsemble,
                modifier = Modifier.padding(top = Space.s3),
            ) { Text(stringResource(R.string.new_ensemble)) }
        }
    }
}

/** Back, and how many PDFs came in for the import, or that none did. */
@Composable
private fun ImportIntoHeader(count: Int, onCancel: () -> Unit) {
    val res = LocalResources.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        AppBackButton(onCancel, stringResource(R.string.dont_import))
        Text(
            if (count == 0) {
                stringResource(R.string.nothing_to_import)
            } else {
                pluralStringResource(R.plurals.import_pdfs, count, count(res, count))
            },
            style = MaterialTheme.typography.headlineLarge,
        )
    }
}

/** One of my ensembles, by name and what I play in it: a tap imports the PDFs into it. */
@Composable
private fun EnsembleChoice(ensemble: Ensemble, onChoose: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(
                onClickLabel = stringResource(R.string.import_into, ensemble.name),
            ) { onChoose() }
            .padding(vertical = Space.s3),
    ) {
        Text(
            ensemble.name,
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.SemiBold,
            maxLines = NAME_LINES,
            overflow = TextOverflow.Ellipsis,
        )
        Text(ensemble.instrument, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
