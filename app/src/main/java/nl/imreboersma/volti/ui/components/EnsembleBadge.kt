package nl.imreboersma.volti.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import nl.imreboersma.volti.data.VoltiColour
import nl.imreboersma.volti.ui.theme.fill
import nl.imreboersma.volti.ui.theme.onEnsembleFill

/** An ensemble's colour with its first letter on it, in front of its name: which one, at a glance. */
@Composable
fun EnsembleBadge(name: String, colour: VoltiColour, modifier: Modifier = Modifier) {
    val dark = MaterialTheme.colorScheme.background.luminance() <= 0.5f
    Badge(colour.fill(dark), modifier) {
        Text(
            name.trim().take(1).uppercase(),
            color = onEnsembleFill(dark),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
        )
    }
}

/** In front of my parts from every ensemble: ink with a check, as a part that is mine. */
@Composable
fun MyPartsBadge(modifier: Modifier = Modifier) {
    Badge(MaterialTheme.colorScheme.secondaryContainer, modifier) {
        Icon(VoltiIcons.Check, contentDescription = null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
    }
}

/** The badges' square; it grows with the letter at a large font size. Its name is beside it, so it says nothing itself. */
@Composable
private fun Badge(fill: Color, modifier: Modifier, content: @Composable () -> Unit) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .sizeIn(minWidth = BADGE, minHeight = BADGE)
            .clip(MaterialTheme.shapes.small)
            .background(fill)
            .padding(horizontal = Space.s1)
            .clearAndSetSemantics {},
    ) { content() }
}

/** A part's ensemble's colour, small, before where it is. */
@Composable
internal fun EnsembleDot(colour: VoltiColour) {
    val dark = MaterialTheme.colorScheme.background.luminance() <= 0.5f
    Box(Modifier.size(DOT).clip(MaterialTheme.shapes.extraSmall).background(colour.fill(dark)))
}

private val BADGE = 40.dp
private val DOT = 10.dp
