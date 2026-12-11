package nl.imreboersma.volti.ui

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.toArgb
import nl.imreboersma.volti.ui.theme.Cream
import nl.imreboersma.volti.ui.theme.Ink

/**
 * The score in cream on black, for a dark stage (#117). Only the lightness turns around: paper becomes ink, black notes
 * become cream, and a colour keeps its hue. My red pen stays red, lighter, and the yellow of the highlighter goes dim.
 * The paper of the score is black, also when it is yellowed, because the lightness counts from the paper's.
 */
private const val INVERT = """
uniform shader content;
uniform half paper;
uniform half3 ink;
uniform half3 cream;

half4 main(float2 p) {
    half4 c = content.eval(p);
    if (c.a == 0.0) return c;
    half3 rgb = c.rgb / c.a;
    half y = dot(rgb, half3(0.299, 0.587, 0.114));
    half light = clamp(1.0 - y / paper, 0.0, 1.0);
    half3 o = ink + light * (cream - ink + rgb - y);
    return half4(clamp(o, 0.0, 1.0) * c.a, c.a);
}
"""

/** Paper darker than this is a dark scan, not paper: then the lightness counts from this. */
private const val DARKEST_PAPER = 0.3f

// The Rec. 601 weights that make a lightness of a colour, as in the shader and in Margins.
private const val LUMA_RED = 0.299f
private const val LUMA_GREEN = 0.587f
private const val LUMA_BLUE = 0.114f

private fun luma(c: Color) = LUMA_RED * c.red + LUMA_GREEN * c.green + LUMA_BLUE * c.blue

/** The lightness of [paper] (ARGB), from which white on black counts. Unknown paper is white. */
fun paperLight(paper: Int?): Float = (paper?.let { luma(Color(it)) } ?: 1f).coerceAtLeast(DARKEST_PAPER)

/**
 * With white on black, the lightness of the paper of the score; else null. The ink that I draw is in a view of its
 * own, which the shader does not reach, so it takes its colour from [invertedArgb].
 */
val LocalInvert = staticCompositionLocalOf<Float?> { null }

/** [argb] as the shader shows it on paper as light as [paper]: the same maths, for one colour. */
fun invertedArgb(argb: Int, paper: Float): Int {
    val c = Color(argb)
    val y = luma(c)
    val light = (1f - y / paper).coerceIn(0f, 1f)
    fun channel(ink: Float, cream: Float, value: Float) = (ink + light * (cream - ink + value - y)).coerceIn(0f, 1f)
    return Color(
        channel(Ink.red, Cream.red, c.red),
        channel(Ink.green, Cream.green, c.green),
        channel(Ink.blue, Cream.blue, c.blue),
        c.alpha,
    ).toArgb()
}

/** The shader for a score whose paper is [paper] light. Made again only when the paper changes, not at each turn. */
@Composable
fun rememberInverted(paper: Float): androidx.compose.ui.graphics.RenderEffect = remember(paper) {
    val shader = RuntimeShader(INVERT).apply {
        setFloatUniform("paper", paper)
        setFloatUniform("ink", Ink.red, Ink.green, Ink.blue)
        setFloatUniform("cream", Cream.red, Cream.green, Cream.blue)
    }
    RenderEffect.createRuntimeShaderEffect(shader, "content").asComposeRenderEffect()
}
