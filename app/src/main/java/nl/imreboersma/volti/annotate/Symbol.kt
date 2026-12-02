package nl.imreboersma.volti.annotate

import android.graphics.Paint
import android.graphics.Typeface
import androidx.annotation.StringRes
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import nl.imreboersma.volti.R

/** The marks I write most. Drawn by Volti itself, so they look the same whatever fonts the device has. */
enum class Symbol(@StringRes val label: Int) {
    Breath(R.string.symbol_breath),
    Fermata(R.string.symbol_fermata),
    Glasses(R.string.symbol_glasses),
    PP(R.string.symbol_pp),
    P(R.string.symbol_p),
    MP(R.string.symbol_mp),
    MF(R.string.symbol_mf),
    F(R.string.symbol_f),
    FF(R.string.symbol_ff),
    Sharp(R.string.symbol_sharp),
    Flat(R.string.symbol_flat),
    Natural(R.string.symbol_natural),
    ;

    val dynamic get() = this in DYNAMICS

    companion object {
        private val DYNAMICS = setOf(PP, P, MP, MF, F, FF)

        /** A stored name, or null for one this version doesn't know (left out, not shown wrongly). */
        fun named(name: String) = entries.firstOrNull { it.name == name }
    }
}
