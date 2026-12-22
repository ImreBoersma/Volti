package nl.imreboersma.volti.data

import nl.imreboersma.volti.data.NameFormat.COMPOSER_TITLE_PART
import nl.imreboersma.volti.data.NameFormat.TITLE_COMPOSER_PART
import nl.imreboersma.volti.data.NameFormat.TITLE_PART
import org.junit.Assert.assertEquals
import org.junit.Test

class NameLessonsTest {
    private val read = Credits(composer = "J0HN SM1TH", title = "ORKEST ARCHIEF ZUID", part = "F Horn")

    private fun learned(
        saved: String,
        format: NameFormat = COMPOSER_TITLE_PART,
        corrections: Map<String, String> = emptyMap(),
    ) = lessons(read, format, corrections, saved)

    /** A stamp taken as the title, and I type the real title: the stamp is the wrong line, not a misread title. */
    @Test
    fun aTitleIReplaceIsAStamp() {
        assertEquals(Lessons(stamps = setOf("orkest archief zuid")), learned("J0HN SM1TH - Farandole - F Horn"))
        assertEquals(
            Lessons(stamps = setOf("orkest archief zuid")),
            learned("Farandole (J0HN SM1TH) - F Horn", TITLE_COMPOSER_PART),
        )
    }

    @Test
    fun aFieldIChangeALittleIsACorrection() {
        assertEquals(
            Lessons(corrections = mapOf("j0hn sm1th" to "John Smith")),
            learned("John Smith - ORKEST ARCHIEF ZUID - F Horn"),
        )
        assertEquals(
            Lessons(corrections = mapOf("j0hn sm1th" to "John Smith")),
            learned("ORKEST ARCHIEF ZUID (John Smith) - F Horn", TITLE_COMPOSER_PART),
        )
    }

    /** #113: Rename shows "John Mccartney". "John McCartney" is a correction; the same line all in capitals is not. */
    @Test
    fun aChangeOfTheCapitalsIsACorrection() {
        val read = Credits(composer = "John Mccartney", title = "Yesterday", part = "F Horn")
        assertEquals(
            Lessons(corrections = mapOf("john mccartney" to "John McCartney")),
            lessons(read, COMPOSER_TITLE_PART, emptyMap(), "John McCartney - Yesterday - F Horn"),
        )
        assertEquals(Lessons(), lessons(read, COMPOSER_TITLE_PART, emptyMap(), "JOHN MCCARTNEY - YESTERDAY - F Horn"))
    }

    /** A part number is right for one part only, so it must not go to the next part. */
    @Test
    fun thePartTeachesNothing() {
        assertEquals(Lessons(), learned("J0HN SM1TH - ORKEST ARCHIEF ZUID - Hoorn 1"))
    }

    /** "Bizet" for "Georges Bizet" is how I want it in this name. The line is still right for the next scan. */
    @Test
    fun aShorterOrLongerFieldTeachesNothing() {
        val bizet = Credits(composer = "Georges Bizet", title = "Farandole", part = "F Horn")
        assertEquals(
            Lessons(),
            lessons(bizet, COMPOSER_TITLE_PART, emptyMap(), "Bizet - Farandole (L'Arlesienne) - F Horn"),
        )
        assertEquals(Lessons(), lessons(bizet, COMPOSER_TITLE_PART, emptyMap(), "G. Bizet - Farandole - F Horn"))
    }

    @Test
    fun aNameOfAnotherShapeTeachesNothing() {
        assertEquals(Lessons(), learned(""))
        assertEquals(Lessons(), learned("Farandole - F Horn"))
        assertEquals(Lessons(), learned("A - B - C - D"))
        assertEquals(Lessons(), learned("j0hn  sm1th  -  orkest archief zuid - F Horn"))
        assertEquals(Lessons(), lessons(read.copy(title = "Farandole"), TITLE_PART, emptyMap(), ""))
    }

    /** "Kopie" and "Polka" share their letters, but one is not a misread of the other. */
    @Test
    fun lettersInAnotherOrderAreNotACorrection() {
        val kopie = Credits(title = "Kopie")
        assertEquals(Lessons(stamps = setOf("kopie")), lessons(kopie, TITLE_PART, emptyMap(), "Polka"))
    }

    /** Rename showed my correction. I type back what OCR read: the correction goes, and nothing else is learned. */
    @Test
    fun aCorrectionIUndoGoes() {
        val corrections = mapOf("j0hn sm1th" to "Jane Smith")
        assertEquals(
            Lessons(corrections = mapOf("j0hn sm1th" to "J0HN SM1TH")),
            learned("J0HN SM1TH - ORKEST ARCHIEF ZUID - F Horn", corrections = corrections),
        )
        assertEquals(Lessons(), learned("Jane Smith - ORKEST ARCHIEF ZUID - F Horn", corrections = corrections))
        assertEquals(
            setOf(correctionEntry("orkest archief zuid", "Farandole")),
            withCorrections(
                setOf(correctionEntry("j0hn sm1th", "Jane Smith"), correctionEntry("orkest archief zuid", "Carmen")),
                mapOf("j0hn sm1th" to "J0HN SM1TH", "orkest archief zuid" to "Farandole"),
            ),
        )
    }

    @Test
    fun myCorrectionsAreMadeFieldByField() {
        assertEquals(
            Credits(composer = "John Smith", title = "ORKEST ARCHIEF ZUID", part = "F Horn"),
            read.corrected(mapOf("j0hn sm1th" to "John Smith", "f horn" to "Hoorn F")),
        )
    }
}
