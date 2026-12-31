package nl.imreboersma.volti.ui

import android.graphics.Bitmap
import android.os.SystemClock

/**
 * Which page bitmaps can be on screen, so that Volti never draws into one of them. The state alone is not sufficient: a
 * busy main thread or render thread can keep an older page on screen long after Volti published a newer page.
 */
internal class ShownBitmaps {
    /** The bitmaps that Volti published last, and those that they replaced, with the time. PDF thread only. */
    private var onScreen: List<Bitmap> = emptyList()
    private val leftScreen = ArrayDeque<Pair<Bitmap, Long>>()

    /** The main thread writes what follows and the PDF thread reads it, so this guards it. */
    private val lock = Any()

    /**
     * Recorded frames that can still be on screen, oldest first, each with the bitmaps that it draws (two in a half
     * turn). These are the frame presented last and all frames drawn after it. Frames reach the screen in that order.
     */
    private val drawn = ArrayDeque<List<Bitmap>>()
    private val stoppedDrawing = ArrayDeque<Pair<Bitmap, Long>>()

    /** Volti published [bitmaps]. */
    fun publish(bitmaps: List<Bitmap>) {
        val now = SystemClock.uptimeMillis()
        onScreen.filter { old -> bitmaps.none { it === old } }.forEach { leftScreen.addLast(it to now) }
        onScreen = bitmaps
    }

    /**
     * The UI calls this when it records a frame that draws [bitmaps]. From now on, they can be on screen. Also for a
     * frame without a page (empty), so a late [onPresented] for it cannot release the pages drawn after it.
     */
    fun onDrawn(bitmaps: List<Bitmap>) = synchronized(lock) {
        if (!sameBitmaps(drawn.lastOrNull(), bitmaps)) drawn.addLast(bitmaps)
    }

    /**
     * The UI calls this after it committed the frame that draws [bitmaps] (empty: no page) to the screen. Then the
     * bitmaps that are only in older frames are off the screen. Bitmaps from newer frames are still on their way.
     * An unknown frame releases nothing. To keep a bitmap too long is safe, but to release it too early is not.
     */
    fun onPresented(bitmaps: List<Bitmap>) = synchronized(lock) {
        val now = SystemClock.uptimeMillis()
        val older = drawn.indexOfFirst { sameBitmaps(it, bitmaps) }.coerceAtLeast(0)
        repeat(older) {
            drawn.removeFirst().filter { gone -> bitmaps.none { it === gone } }.forEach {
                stoppedDrawing.addLast(it to now)
            }
        }
    }

    /**
     * The first of [candidates] that is not the published page and not possibly on screen, and was replaced
     * in both at least [REUSE_DELAY_MS] ago. To draw into a different bitmap can show a half-rendered page.
     */
    fun safeToDrawInto(candidates: List<Bitmap>): Bitmap? {
        val now = SystemClock.uptimeMillis()
        while (leftScreen.isNotEmpty() && now - leftScreen.first().second >= REUSE_DELAY_MS) leftScreen.removeFirst()
        return synchronized(lock) {
            while (stoppedDrawing.isNotEmpty() && now - stoppedDrawing.first().second >= REUSE_DELAY_MS) {
                stoppedDrawing.removeFirst()
            }
            candidates.firstOrNull { bitmap ->
                onScreen.none { it === bitmap } &&
                    leftScreen.none { it.first === bitmap } &&
                    drawn.none { frame -> frame.any { it === bitmap } } &&
                    stoppedDrawing.none { it.first === bitmap }
            }
        }
    }

    private fun sameBitmaps(a: List<Bitmap>?, b: List<Bitmap>) =
        a != null && a.size == b.size && a.indices.all { a[it] === b[it] }
}
