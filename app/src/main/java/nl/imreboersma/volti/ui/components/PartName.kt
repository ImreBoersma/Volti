package nl.imreboersma.volti.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.getTextLayoutResult
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.em
import nl.imreboersma.volti.R
import nl.imreboersma.volti.data.NameFormat
import nl.imreboersma.volti.data.nameParts
import nl.imreboersma.volti.db.EnsembleFile
import nl.imreboersma.volti.ui.device
import nl.imreboersma.volti.ui.theme.CreamFaded
import nl.imreboersma.volti.ui.theme.InkFaded

private const val CLOUD = "cloud"

/**
 * The colour of the name of a part that is not on the device yet: faded, with a cloud in front of the name
 * ([PartName]), so it shows at a glance and not by colour alone. Unspecified for a part that is here.
 */
@Composable
internal fun nameColour(file: EnsembleFile): Color = when {
    file.localMd5 != null -> Color.Unspecified
    MaterialTheme.colorScheme.background.luminance() > 0.5f -> InkFaded
    else -> CreamFaded
}

/**
 * The title of the piece, large, so that I find the piece first (#126). Under it, small: the composer, the arranger and
 * the instrument. The names of the parts that are here start at the left edge. A part that is not here has a small
 * cloud in the line of its title, so only its first line moves.
 */
@Composable
internal fun PartName(
    file: EnsembleFile,
    format: NameFormat,
    faded: Color = nameColour(file),
    titleLines: Int = NAME_LINES,
) {
    val parts = file.nameParts(format)
    val arranged = parts.arranger?.let { stringResource(R.string.arranged_by, it) }
    val under = listOfNotNull(parts.composer, arranged, parts.instrument).joinToString(" · ")
    val notHere = stringResource(
        device().pick(R.string.not_on_this_tablet, R.string.not_on_this_phone, R.string.not_on_this_device),
    )
    val here = file.localMd5 != null
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    Text(
        buildAnnotatedString {
            if (!here) {
                appendInlineContent(CLOUD, notHere)
                append(" ")
            }
            append(parts.title)
        },
        style = MaterialTheme.typography.bodyLarge,
        color = faded,
        maxLines = titleLines,
        overflow = TextOverflow.Ellipsis,
        inlineContent = mapOf(
            CLOUD to InlineTextContent(Placeholder(1.em, 1.em, PlaceholderVerticalAlign.TextCenter)) {
                Icon(VoltiIcons.Cloud, null, Modifier.fillMaxSize(), tint = faded)
            },
        ),
        onTextLayout = { layout = it },
        // The whole name in one line, as I gave it, not the alternate text of the cloud that the string holds. The
        // cloud as words. Its layout stays readable, so a test can count its lines.
        modifier = Modifier.clearAndSetSemantics {
            text = AnnotatedString(file.shownName)
            if (!here) contentDescription = notHere
            getTextLayoutResult { layouts -> layout?.let(layouts::add) != null }
        },
    )
    if (under.isNotEmpty()) {
        Text(
            under,
            style = MaterialTheme.typography.bodySmall,
            color = faded.takeOrElse { MaterialTheme.colorScheme.onSurfaceVariant },
            maxLines = NAME_LINES,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
