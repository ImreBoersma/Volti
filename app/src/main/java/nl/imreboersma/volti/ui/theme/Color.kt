package nl.imreboersma.volti.ui.theme

import androidx.compose.ui.graphics.Color
import nl.imreboersma.volti.data.VoltiColour

// The app icon's palette (design/volti_icon_master.svg).
val Ink = Color(0xFF0F0F0F)
val BauhausBlue = Color(0xFF2568BA)
val BauhausRed = Color(0xFFC83823)
val BauhausRedShadow = Color(0xFF9D2918)
val Cream = Color(0xFFEFE8D8)

// Derived for the light theme: a lighter paper for cards and fields, and a muted ink for secondary text.
val CreamLight = Color(0xFFF7F3EA)
val InkMuted = Color(0xFF4A4741)
val CreamDim = Color(0xFFDCD3C0)

// Lines and borders: at least 3:1 against the background, the minimum for controls that are not text.
val CreamLine = Color(0xFF8A8378)
val InkLine = Color(0xFF6B665E)

/** Pages are white paper, whatever the theme. */
val Paper = Color(0xFFFFFFFF)

// Derived for the dark theme. On near-black, the blue and red of the icon are too dark for text (about 3.4:1).
// Thus lighter versions of the same hues, and raised surfaces just above the ink.
val BlueLight = Color(0xFF8DB3E6)
val RedLight = Color(0xFFF08A76)
val InkRaised = Color(0xFF1B1A19)
val InkHigh = Color(0xFF2A2826)
val CreamMuted = Color(0xFFC9C1B0)

// A part that is not on the device yet. It is faded against the downloaded parts but still readable (4.5:1 or more).
// The line colour on cream (4.6:1), and its counterpart on ink (5.5:1).
val InkFaded = InkLine
val CreamFaded = Color(0xFF8F887B)

// What is new or changed about a part, other than red (only for errors). The blue of the icon for new, and
// the third Bauhaus colour, yellow, for changed. Yellow is unreadable on cream (1.4:1), so an ochre there (5.5:1). On
// ink, a light yellow (11:1). Blue: BauhausBlue on cream (4.6:1), BlueLight on ink (8.9:1).
val Ochre = Color(0xFF7A5600)
val YellowLight = Color(0xFFE8C25A)

/**
 * A named colour as a fill: the full one on cream, the light one on ink, as blue is in each theme. The letter of an
 * ensemble goes on it in [onEnsembleFill], at 4.5:1 (ThemeContrastTest).
 */
fun VoltiColour.fill(dark: Boolean): Color = Color(if (dark) light else full)

/** What goes on an ensemble's colour: cream on the full colours, ink on the light ones. */
fun onEnsembleFill(dark: Boolean): Color = if (dark) Ink else CreamLight
