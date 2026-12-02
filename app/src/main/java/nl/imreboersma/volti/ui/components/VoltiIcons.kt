package nl.imreboersma.volti.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * Volti's icons: Material's own shapes, copied as paths, one each. No icon library for six icons. Tinted where used.
 */
object VoltiIcons {
    /** Material's "arrow back", the one glyph needed: no icon library for it. */
    val ArrowBack: ImageVector = ImageVector.Builder("ArrowBack", 24.dp, 24.dp, 24f, 24f, autoMirror = true)
        .path(fill = SolidColor(Color.Black)) {
            moveTo(20f, 11f)
            horizontalLineTo(7.83f)
            lineToRelative(5.59f, -5.59f)
            lineTo(12f, 4f)
            lineToRelative(-8f, 8f)
            lineToRelative(8f, 8f)
            lineToRelative(1.41f, -1.41f)
            lineTo(7.83f, 13f)
            horizontalLineTo(20f)
            close()
        }
        .build()

    /** Material's "search" magnifier: no icon library for it, as for the back arrow. */
    val Search: ImageVector = ImageVector.Builder("Search", 24.dp, 24.dp, 24f, 24f)
        .addPath(
            addPathNodes(
                "M15.5,14h-0.79l-0.28,-0.27C15.41,12.59 16,11.11 16,9.5 16,5.91 13.09,3 9.5,3S3,5.91 " +
                    "3,9.5 5.91,16 9.5,16" +
                    "c1.61,0 3.09,-0.59 " +
                    "4.23,-1.57l0.27,0.28v0.79l5,4.99L20.49,19l-4.99,-5zM9.5,14C7.01,14 5,11.99 5,9.5" +
                    "S7.01,5 9.5,5 14,7.01 14,9.5 11.99,14 9.5,14z",
            ),
            fill = SolidColor(Color.Black),
        )
        .build()

    /** Material's "cloud" outline: a part that is in Google Drive (or was imported) but not on the device yet. */
    val Cloud: ImageVector = ImageVector.Builder("Cloud", 24.dp, 24.dp, 24f, 24f)
        .addPath(
            addPathNodes(
                "M19.35,10.04C18.67,6.59 15.64,4 12,4 9.11,4 6.6,5.64 5.35,8.04 2.34,8.36 0,10.91 " +
                    "0,14c0,3.31 2.69,6 6,6h13" +
                    "c2.76,0 5,-2.24 5,-5 0,-2.64 -2.05,-4.78 -4.65,-4.96zM19,18H6c-2.21,0 -4,-1.79 " +
                    "-4,-4s1.79,-4 4,-4h0.71" +
                    "C7.37,7.69 9.48,6 12,6c3.04,0 5.5,2.46 5.5,5.5v0.5H19c1.66,0 3,1.34 3,3s-1.34,3 -3,3z",
            ),
            fill = SolidColor(Color.Black),
        )
        .build()

    /** Material's "download" arrow: no icon library for it, as for the back arrow. */
    val Download: ImageVector = ImageVector.Builder("Download", 20.dp, 20.dp, 24f, 24f)
        .path(fill = SolidColor(Color.Black)) {
            moveTo(19f, 9f)
            horizontalLineToRelative(-4f)
            verticalLineTo(3f)
            horizontalLineTo(9f)
            verticalLineToRelative(6f)
            horizontalLineTo(5f)
            lineToRelative(7f, 7f)
            close()
            moveTo(5f, 18f)
            verticalLineToRelative(2f)
            horizontalLineToRelative(14f)
            verticalLineToRelative(-2f)
            close()
        }
        .build()

    /** Material's "more vert": the three dots of a row's More menu. */
    val MoreVert: ImageVector = ImageVector.Builder("MoreVert", 24.dp, 24.dp, 24f, 24f)
        .addPath(
            addPathNodes(
                "M12,8c1.1,0 2,-0.9 2,-2s-0.9,-2 -2,-2 -2,0.9 -2,2 0.9,2 2,2zM12,10c-1.1,0 -2,0.9 -2,2s0.9,2 2,2 " +
                    "2,-0.9 2,-2 -0.9,-2 -2,-2zM12,16c-1.1,0 -2,0.9 -2,2s0.9,2 2,2 2,-0.9 2,-2 -0.9,-2 -2,-2z",
            ),
            fill = SolidColor(Color.Black),
        )
        .build()

    /** Material's "drag handle": where a setlist's piece is held to move it. */
    val DragHandle: ImageVector = ImageVector.Builder("DragHandle", 24.dp, 24.dp, 24f, 24f)
        .addPath(addPathNodes("M20,9H4v2h16V9zM4,15h16v-2H4V15z"), fill = SolidColor(Color.Black))
        .build()
}
