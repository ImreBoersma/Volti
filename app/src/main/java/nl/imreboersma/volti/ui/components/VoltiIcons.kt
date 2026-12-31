package nl.imreboersma.volti.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Volti's icons: Google's Material Symbols (Outlined), with their paths copied in, one each. Eighteen icons do not
 * need an icon library. The app's screens use weight 400, Material's own. The reader's buttons use weight 600,
 * because I read them at arm's length on a stand. The tint comes where they are used. The musical symbols are not
 * here. Material has none, so Volti draws them (SymbolDrawing).
 */
object VoltiIcons {
    /** Material Symbols' "arrow back": back, in the app's screens. */
    val ArrowBack: ImageVector = symbol(
        "ArrowBack",
        "m313-440 224 224-57 56-320-320 320-320 57 56-224 224h487v80H313Z",
        autoMirror = true,
    )

    /** "search": the library's search. */
    val Search: ImageVector = symbol(
        "Search",
        "M784-120 532-372q-30 24-69 38t-83 14q-109 0-184.5-75.5T120-580q0-109 75.5-184.5T380-840q109 0 1" +
            "84.5 75.5T640-580q0 44-14 83t-38 69l252 252-56 56ZM380-400q75 0 127.5-52.5T560-580q0-75-52.5-12" +
            "7.5T380-760q-75 0-127.5 52.5T200-580q0 75 52.5 127.5T380-400Z",
    )

    /** "cloud": a part in Google Drive (or imported) but not on the device yet. */
    val Cloud: ImageVector = symbol(
        "Cloud",
        "M260-160q-91 0-155.5-63T40-377q0-78 47-139t123-78q25-92 100-149t170-57q117 0 198.5 81.5T760-520" +
            "q69 8 114.5 59.5T920-340q0 75-52.5 127.5T740-160H260Zm0-80h480q42 0 71-29t29-71q0-42-29-71t-71-" +
            "29h-60v-80q0-83-58.5-141.5T480-720q-83 0-141.5 58.5T280-520h-20q-58 0-99 41t-41 99q0 58 41 99t9" +
            "9 41Zm220-240Z",
    )

    /** "download": a part waiting its turn to download. */
    val Download: ImageVector = symbol(
        "Download",
        "M480-320 280-520l56-58 104 104v-326h80v326l104-104 56 58-200 200ZM240-160q-33 0-56.5-23.5T160-2" +
            "40v-120h80v120h480v-120h80v120q0 33-23.5 56.5T720-160H240Z",
        size = 20.dp,
    )

    /** "more vert": a row's More menu. */
    val MoreVert: ImageVector = symbol(
        "MoreVert",
        "M480-160q-33 0-56.5-23.5T400-240q0-33 23.5-56.5T480-320q33 0 56.5 23.5T560-240q0 33-23.5 56.5T4" +
            "80-160Zm0-240q-33 0-56.5-23.5T400-480q0-33 23.5-56.5T480-560q33 0 56.5 23.5T560-480q0 33-23.5 5" +
            "6.5T480-400Zm0-240q-33 0-56.5-23.5T400-720q0-33 23.5-56.5T480-800q33 0 56.5 23.5T560-720q0 33-2" +
            "3.5 56.5T480-640Z",
    )

    /** "check": in front of a chip that is on, so it says so without colour. */
    val Check: ImageVector = symbol("Check", "M382-240 154-468l57-57 171 171 367-367 57 57-424 424Z", size = 18.dp)

    /** "keyboard arrow up": a tool of the toolbar one place up, in Settings. */
    val ArrowUp: ImageVector = symbol("ArrowUp", "M480-528 296-344l-56-56 240-240 240 240-56 56-184-184Z")

    /** "keyboard arrow down": a tool of the toolbar one place down, in Settings. */
    val ArrowDown: ImageVector = symbol("ArrowDown", "M480-344 240-584l56-56 184 184 184-184 56 56-240 240Z")

    /** "drag handle": where I hold a setlist's piece to move it. */
    val DragHandle: ImageVector = symbol("DragHandle", "M160-360v-80h640v80H160Zm0-160v-80h640v80H160Z")

    /** "arrow back", heavier: the reader's corner button, read at arm's length. */
    val ReaderBack: ImageVector = symbol(
        "ReaderBack",
        "m344.09-427 211.56 211.57L480-140.78 140.78-480 480-819.22l75.65 74.65L344.09-533h475.13v106H34" +
            "4.09Z",
        autoMirror = true,
    )

    /** "edit": the reader's corner button to annotate. */
    val Annotate: ImageVector = symbol(
        "Annotate",
        "M206.22-206.78h57.56l352.57-352.57-56.44-57-353.69 353.7v55.87Zm-105.44 106v-206.18l526.87-526." +
            "43q13.13-12.7 29.33-19.26 16.19-6.57 33.89-6.57 17.13 0 33.83 6.57 16.69 6.56 29.95 19.69l79.31" +
            " 78.61q13.13 12.7 19.48 29.68 6.34 16.97 6.34 34.24 0 17.69-6.34 34.17-6.35 16.48-19.48 29.61L3" +
            "08.09-100.78H100.78Zm646.78-589.65L691-747.56l56.56 57.13ZM587.91-587.91l-28-28.44 56.44 57-28." +
            "44-28.56Z",
    )

    /** "ink eraser": the rubber. */
    val Eraser: ImageVector = symbol(
        "Eraser",
        "M720.52-246.78h190v106h-296l106-106Zm-552 106-86.13-86.13q-30.91-30.92-31.13-74.81-.22-43.89 30" +
            ".7-75.8l434.91-444.13q30.91-31.92 74.87-31.63 43.96.28 74.87 31.19l187.13 187.13q30.91 30.92 30" +
            ".91 75.09t-30.91 75.09l-338.83 344H168.52Zm301.8-106L779.09-560.3 592.39-747 156.61-302.87l56.0" +
            "9 56.09h257.62ZM480-480Z",
    )

    /** "ink highlighter": the highlighter. */
    val Highlighter: ImageVector = symbol(
        "Highlighter",
        "M517.43-380.78 416.26-481.96 241.7-307.39l101.17 101.17 174.56-174.56Zm-25.52-176.83 101.18 101.1" +
            "8 204.65-204.09-101.17-101.74-204.66 204.65Zm-112.26-37.04L630.7-344.17 417.52-131q-30.78 30.78" +
            "-74.37 30.78T268.78-131l-.87-.87-32.22 31.65h-200l132.22-131.65-1.43-1.43q-31.35-31.35-31.35-74" +
            ".09t31.35-74.09l213.17-213.17Zm0 0 242.26-242.26q31.92-31.92 74.66-31.92 42.73 0 74.65 31.92l10" +
            "1.17 101.73q31.92 31.92 31.92 74.66 0 42.74-31.92 74.65L630.7-344.17 379.65-594.65Z",
    )

    /** "text fields": text on the page. */
    val Text: ImageVector = symbol(
        "Text",
        "M262.48-142.48V-680h-200v-137.52H600V-680H400v537.52H262.48Zm377.52 0v-320H520V-600h377.52v137.52h-120v32" +
            "0H640Z",
    )

    /** "undo": to undo the last mark. */
    val Undo: ImageVector = symbol(
        "Undo",
        "M286.78-180.78v-106h289.09q56.22 0 96.78-37.46 40.57-37.46 40.57-92.37 0-54.91-40.57-92.65Q632." +
            "09-547 575.87-547H342.52l92.13 92.13-74.08 74.09L140.78-600l219.79-219.22 74.08 74.09L342.52-65" +
            "3h233.35q100.39 0 171.87 68.37t71.48 167.46q0 99.08-71.48 167.74-71.48 68.65-171.87 68.65H286.7" +
            "8Z",
        autoMirror = true,
    )

    /** "view agenda": the part line by line, large. */
    val Lines: ImageVector = symbol(
        "Lines",
        "M120-520v-320h720v320H120Zm80-80h560v-160H200v160Zm-80 480v-320h720v320H120Zm80-80h560v-160H200v160Z",
    )

    /** "article": whole pages again. */
    val WholePage: ImageVector = symbol(
        "WholePage",
        "M200-80q-33 0-56.5-23.5T120-160v-640q0-33 23.5-56.5T200-880h560q33 0 56.5 23.5T840-800v640q0 33-23.5 " +
            "56.5T760-80H200Zm0-80h560v-640H200v640Zm80-120h280v-80H280v80Zm0-160h400v-80H280v80Zm0-160h400v-80H280v80Z",
    )

    /** "border_horizontal": I correct where the lines are cut. */
    val Borders: ImageVector = symbol(
        "Borders",
        "M120-120v-80h80v80h-80Zm0-640v-80h80v80h-80Zm160 640v-80h80v80h-80Zm0-640v-80h80v80h-80Z" +
            "m160 640v-80h80v80h-80Zm0-640v-80h80v80h-80Zm160 640v-80h80v80h-80Zm0-640v-80h80v80h-80Z" +
            "m160 640v-80h80v80h-80Zm0-640v-80h80v80h-80ZM120-440v-80h720v80H120Z",
    )

    /** "check": I am done with the marks. */
    val Done: ImageVector = symbol(
        "Done",
        "M382-221.91 135.91-468l75.66-75.65L382-373.22l366.43-366.43L824.09-664 382-221.91Z",
    )
}

/**
 * One Material Symbol from its [path]. Material draws a symbol in a 960-unit box where y goes from -960 to 0. Moved
 * down by its height, it fills the icon. [autoMirror]: a symbol that points (back, undo) turns in a right-to-left
 * language.
 */
private fun symbol(name: String, path: String, size: Dp = 24.dp, autoMirror: Boolean = false): ImageVector =
    ImageVector.Builder(name, size, size, SYMBOL_BOX, SYMBOL_BOX, autoMirror = autoMirror)
        .addGroup(translationY = SYMBOL_BOX)
        .addPath(addPathNodes(path), fill = SolidColor(Color.Black))
        .clearGroup()
        .build()

/** The units a Material Symbol is drawn in, each way. */
private const val SYMBOL_BOX = 960f

/**
 * [icon] as a glyph for a button that draws its own disc and ring (the reader's corner buttons, the toolbar): 24 dp,
 * centred, in the ink it is given.
 */
@Composable
fun iconGlyph(icon: ImageVector): DrawScope.(ink: Color) -> Unit {
    val painter = rememberVectorPainter(icon)
    return { ink ->
        val side = icon.defaultWidth.toPx()
        translate((size.width - side) / 2, (size.height - side) / 2) {
            with(painter) { draw(Size(side, side), colorFilter = ColorFilter.tint(ink)) }
        }
    }
}
