package nl.imreboersma.volti.data

import androidx.annotation.StringRes
import nl.imreboersma.volti.R

/**
 * Volti's named colours, the one list that pens and ensembles choose from. Each has the full colour, for white paper
 * and the light theme, and a light one for the dark theme. A colour always shows with its name.
 */
enum class VoltiColour(val full: Int, val light: Int, @StringRes val label: Int) {
    Black(0xFF0F0F0F.toInt(), 0xFFEFE8D8.toInt(), R.string.colour_black),
    Red(0xFFC83823.toInt(), 0xFFF08A76.toInt(), R.string.colour_red),
    Blue(0xFF2568BA.toInt(), 0xFF8DB3E6.toInt(), R.string.colour_blue),
    Green(0xFF2E7D32.toInt(), 0xFF81C784.toInt(), R.string.colour_green),
    Orange(0xFFC45100.toInt(), 0xFFFFB27A.toInt(), R.string.colour_orange),
    Purple(0xFF6A1B9A.toInt(), 0xFFCE93D8.toInt(), R.string.colour_purple),
    Ochre(0xFF7A5600.toInt(), 0xFFE8C25A.toInt(), R.string.colour_ochre),
}

/**
 * The colours that an ensemble can have, in the order that new ensembles get them. Not black, because ink with a
 * check is my parts from every ensemble. Not red, because red is for problems. Not orange: too light for a letter.
 */
val EnsembleColours = listOf(VoltiColour.Blue, VoltiColour.Ochre, VoltiColour.Green, VoltiColour.Purple)
