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
 * errors. On cream, it is the darker red of the icon, readable as text (6.2:1).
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

/** The widest a form or settings column gets. On a wide window, fields and rows do not stretch across it. */
val MaxContentWidth = 600.dp

/**
 * The reader's own colours. The page is white paper in both themes, so the colours that touch it are fixed, not
 * from the scheme. Around the page: white in the light theme (cream would frame each page as a white box), and ink
 * in the dark one. The half-turn line goes across paper, so it is dark in both. [markPaper]: the background of a
 * symbol or a pen colour in the toolbar. It is paper white in every theme, so a black or purple mark shows on a dark
 * reader too.
 */
data class ReaderColors(val surround: Color, val line: Color, val message: Color, val markPaper: Color = Paper)

internal val LightReader = ReaderColors(surround = Paper, line = InkMuted, message = Ink)
internal val DarkReader = ReaderColors(surround = Ink, line = InkMuted, message = Cream)

val LocalReaderColors = staticCompositionLocalOf { LightReader }

/** The WCAG contrast formula's allowance for screen flare, added to both luminances. */
private const val CONTRAST_FLARE = 0.05f

/**
 * The reader's colours around a score whose paper is [paper]: the paper's own colour, so page and surround are one.
 * On it, ink or cream, whichever contrasts more with that paper, whatever the theme.
 */
fun readerColorsOn(paper: Color): ReaderColors {
    fun contrast(a: Color) = (
        maxOf(
            a.luminance(),
            paper.luminance(),
        ) + CONTRAST_FLARE
        ) / (minOf(a.luminance(), paper.luminance()) + CONTRAST_FLARE)
    // The line too. On mid-grey paper, a muted line almost disappears.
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
