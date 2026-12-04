package nl.imreboersma.volti.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp

/**
 * Cream paper with ink, the Bauhaus blue for actions, ink for what is switched on (a filled chip), and red only for
 * errors: on cream the icon's darker red, readable as text (6.2:1).
 */
internal val LightColors = lightColorScheme(
    primary = BauhausBlue,
    onPrimary = CreamLight,
    primaryContainer = BauhausBlue,
    onPrimaryContainer = CreamLight,
    secondary = Ink,
    onSecondary = CreamLight,
    secondaryContainer = Ink,
    onSecondaryContainer = CreamLight,
    error = BauhausRedShadow,
    onError = CreamLight,
    tertiary = BauhausRedShadow,
    onTertiary = CreamLight,
    background = Cream,
    onBackground = Ink,
    surface = Cream,
    onSurface = Ink,
    surfaceVariant = CreamDim,
    onSurfaceVariant = InkMuted,
    surfaceContainerLowest = CreamLight,
    surfaceContainerLow = CreamLight,
    surfaceContainer = CreamLight,
    // A dialog's: its buttons' blue reads at 5:1 on light cream, 3.75:1 on the dim one.
    surfaceContainerHigh = CreamLight,
    surfaceContainerHighest = CreamDim,
    outline = InkMuted,
    outlineVariant = CreamLine,
)

/** The icon itself: near-black, cream for what is switched on, and lighter blue and red so they read on the dark. */
internal val DarkColors = darkColorScheme(
    primary = BlueLight,
    onPrimary = Ink,
    primaryContainer = BauhausBlue,
    onPrimaryContainer = Cream,
    secondary = Cream,
    onSecondary = Ink,
    secondaryContainer = Cream,
    onSecondaryContainer = Ink,
    error = RedLight,
    onError = Ink,
    tertiary = Cream,
    onTertiary = Ink,
    background = Ink,
    onBackground = Cream,
    surface = Ink,
    onSurface = Cream,
    surfaceVariant = InkHigh,
    onSurfaceVariant = CreamMuted,
    surfaceContainerLowest = Ink,
    surfaceContainerLow = InkRaised,
    surfaceContainer = InkRaised,
    surfaceContainerHigh = InkHigh,
    surfaceContainerHighest = InkHigh,
    outline = CreamMuted,
    outlineVariant = InkLine,
)

/** The widest a form or settings column gets: on a wide window, fields and rows don't stretch across it. */
val MaxContentWidth = 600.dp

/**
 * The reader's own colours. The page is white paper in both themes, so what touches it is fixed rather than
 * taken from the scheme: around the page, white in the light theme (cream would frame each page as a white box)
 * and ink in the dark one; the half-turn line is drawn across paper, so dark in both. [markPaper]: what a symbol
 * or a pen colour is shown on in the toolbar, paper white in every theme, so a black or purple mark shows on a dark
 * reader too.
 */
data class ReaderColors(val surround: Color, val line: Color, val message: Color, val markPaper: Color = Paper)

internal val LightReader = ReaderColors(surround = Paper, line = InkMuted, message = Ink)
internal val DarkReader = ReaderColors(surround = Ink, line = InkMuted, message = Cream)

val LocalReaderColors = staticCompositionLocalOf { LightReader }

/** The WCAG contrast formula's allowance for screen flare, added to both luminances. */
private const val CONTRAST_FLARE = 0.05f

/**
 * The reader's colours around a score whose paper is [paper]: the paper's own colour, so page and surround are one,
 * with ink or cream on it, whichever contrasts more with that paper, whatever the theme.
 */
fun readerColorsOn(paper: Color): ReaderColors {
    fun contrast(a: Color) = (
        maxOf(
            a.luminance(),
            paper.luminance(),
        ) + CONTRAST_FLARE
        ) / (minOf(a.luminance(), paper.luminance()) + CONTRAST_FLARE)
    // The line too: on mid-grey paper a muted line all but disappears.
    val ink = if (contrast(Ink) >= contrast(Cream)) Ink else Cream
    return ReaderColors(surround = paper, line = ink, message = ink)
}

/**
 * The icon's colours, light or dark with the system. No dynamic colour: the wallpaper's colours would replace
 * the palette that makes the app recognisable.
 */
@Composable
fun VoltiTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalReaderColors provides if (darkTheme) DarkReader else LightReader) {
        MaterialTheme(
            colorScheme = if (darkTheme) DarkColors else LightColors,
            typography = Typography,
            content = content,
        )
    }
}
