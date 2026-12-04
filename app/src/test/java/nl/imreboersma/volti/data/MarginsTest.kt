package nl.imreboersma.volti.data

import org.junit.Assert.assertEquals
import org.junit.Test

class MarginsTest {
    private val white = 0xffffffff.toInt()
    private val black = 0xff000000.toInt()

    private fun page(width: Int = 100, height: Int = 100, draw: (IntArray) -> Unit = {}) =
        IntArray(width * height) { white }.also(draw)

    private fun IntArray.block(x0: Int, y0: Int, x1: Int, y1: Int, width: Int = 100) {
        for (y in y0 until y1) for (x in x0 until x1) this[y * width + x] = black
    }

    private fun assertArea(expected: PageArea, actual: PageArea) {
        listOf(
            expected.left to actual.left,
            expected.top to actual.top,
            expected.right to actual.right,
            expected.bottom to actual.bottom,
        )
            .forEach { (e, a) -> assertEquals("$expected vs $actual", e, a, 0.001f) }
    }

    @Test
    fun cropsToTheContentWithPadding() {
        val pixels = page { it.block(10, 12, 90, 88) }
        assertArea(PageArea(0.08f, 0.10f, 0.92f, 0.90f), contentArea(pixels, 100, 100))
    }

    @Test
    fun aBlankPageIsShownWhole() {
        assertEquals("a blank page shown whole", PageArea.WHOLE, contentArea(page(), 100, 100))
    }

    @Test
    fun dustOnAScanIsNotContent() {
        val pixels = page {
            it.block(10, 12, 90, 88)
            it[2 * 100 + 2] = black // A speck in each corner, outside the cap. Counted, they would keep the whole page.
            it[97 * 100 + 97] = black
        }
        assertArea(PageArea(0.08f, 0.10f, 0.92f, 0.90f), contentArea(pixels, 100, 100, minDarkShare = 0.02f))
    }

    @Test
    fun neverCutsMoreThanTheCapFromASide() {
        // One short line in the middle. Without the cap, this would zoom in very far.
        val pixels = page { it.block(45, 49, 55, 51) }
        assertArea(PageArea(0.15f, 0.15f, 0.85f, 0.85f), contentArea(pixels, 100, 100))
    }

    @Test
    fun contentToTheEdgeKeepsTheEdge() {
        val pixels = page { it.block(0, 0, 100, 100) }
        assertEquals("ink to the edges: the page whole", PageArea.WHOLE, contentArea(pixels, 100, 100))
    }

    @Test
    fun greyBelowTheThresholdIsNotContent() {
        val light = 0xffd0d0d0.toInt() // A light scan background.
        val pixels = IntArray(100 * 100) { light }.also { it.block(10, 12, 90, 88) }
        assertArea(PageArea(0.08f, 0.10f, 0.92f, 0.90f), contentArea(pixels, 100, 100))
    }

    @Test
    fun thinStaffLinesShrunkToLightGreyStillCount() {
        // The 1-px staff lines of a scan, shrunk for detection, become light grey (218) on an off-white page (250).
        // A fixed threshold for "dark" missed them all and showed the page whole, margins included.
        val paper = 0xfffafafa.toInt()
        val line = 0xffdadada.toInt()
        val pixels = IntArray(100 * 100) { paper }
        for (y in listOf(14, 30, 46, 62, 78, 86)) for (x in 10 until 90) pixels[y * 100 + x] = line
        assertArea(PageArea(0.08f, 0.12f, 0.92f, 0.89f), contentArea(pixels, 100, 100))
    }

    @Test
    fun scanNoiseIsNotContent() {
        // Speckle of +-12 around the paper colour on all of the page. There is no content anywhere.
        val random = java.util.Random(1)
        val pixels = IntArray(100 * 100) {
            val v = 238 + random.nextInt(25) - 12
            (0xff shl 24) or (v shl 16) or (v shl 8) or v
        }
        assertEquals("scan noise alone: the page whole", PageArea.WHOLE, contentArea(pixels, 100, 100))
    }

    @Test
    fun theWholeScoreIsSampledFirstLastAndBetween() {
        assertEquals("three pages, every one", listOf(0, 1, 2), samplePages(3))
        assertEquals("twenty pages, first, last and between", listOf(0, 3, 7, 11, 15, 19), samplePages(20))
        assertEquals("one page, that one", listOf(0), samplePages(1))
    }

    @Test
    fun oneCropHoldsEverySampledPage() {
        val a = PageArea(0.10f, 0.12f, 0.88f, 0.85f)
        val b = PageArea(0.15f, 0.05f, 0.90f, 0.80f)
        assertEquals("both crops held", PageArea(0.10f, 0.05f, 0.90f, 0.85f), a.union(b))
    }

    @Test
    fun anAreaFromTheOtherProcessIsChecked() {
        assertEquals(
            "a sound area kept",
            PageArea(0.1f, 0.1f, 0.9f, 0.9f),
            checkArea(floatArrayOf(0.1f, 0.1f, 0.9f, 0.9f)),
        )
        for (bad in listOf(
            null,
            floatArrayOf(0.1f, 0.1f, 0.9f),
            floatArrayOf(0.9f, 0.1f, 0.1f, 0.9f), // inside out
            floatArrayOf(0.5f, 0.5f, 0.52f, 0.9f), // a sliver: would zoom absurdly
            floatArrayOf(-1f, 0f, 1f, 1f),
            floatArrayOf(0f, 0f, Float.NaN, 1f),
        )) {
            assertEquals("a broken area shows the page whole: ${bad?.toList()}", PageArea.WHOLE, checkArea(bad))
        }
    }

    @Test
    fun aSmallPartToRenderSharpIsKept() {
        // Enlarged at the edge of the page, only a small area of the page can show. Render that area, not the whole
        // page shrunk into it.
        val sliver = floatArrayOf(0.5f, 0.95f, 0.75f, 1f)
        assertEquals("the part kept", PageArea(0.5f, 0.95f, 0.75f, 1f), checkArea(sliver, min = MIN_RENDER_AREA))
        assertEquals(
            "less than a hundredth of the page: a mistake",
            PageArea.WHOLE,
            checkArea(floatArrayOf(0.5f, 0.995f, 0.75f, 1f), min = MIN_RENDER_AREA),
        )
    }

    @Test
    fun thePaperColourIsThePapersNotTheInks() {
        val white = page { it.block(10, 12, 90, 88) } // Lots of ink: the paper is still white.
        assertEquals("white paper under lots of ink", this.white, paperColor(white))
        val yellowed = 0xffeee2be.toInt()
        val scan = IntArray(100 * 100) { yellowed }.also { it.block(20, 20, 80, 30) }
        assertEquals("the yellowed paper of a scan", yellowed, paperColor(scan))
    }

    @Test
    fun aScanFromTheOtherProcessIsChecked() {
        assertEquals(
            "the area and the paper colour kept",
            PageScan(PageArea(0.1f, 0.1f, 0.9f, 0.9f), 0xffeee2be.toInt()),
            checkScan(floatArrayOf(0.1f, 0.1f, 0.9f, 0.9f, 238f, 226f, 190f)),
        )
        assertEquals("nothing: the page whole on white", PageScan(PageArea.WHOLE, white), checkScan(null))
        // No colour: the area stays, and the paper reverts to white.
        assertEquals(
            "no colour: the area kept, on white",
            PageScan(PageArea(0.1f, 0.1f, 0.9f, 0.9f), white),
            checkScan(floatArrayOf(0.1f, 0.1f, 0.9f, 0.9f)),
        )
        assertEquals(
            "a colour out of range clamped",
            0xff00ff00.toInt(),
            checkScan(floatArrayOf(0f, 0f, 1f, 1f, -40f, 999f, 0f)).paper, // Clamped.
        )
    }
}
