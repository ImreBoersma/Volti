package nl.imreboersma.volti.data

import nl.imreboersma.volti.db.Ensemble
import nl.imreboersma.volti.db.EnsembleFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PartLearnerTest {
    private fun PartModel.chanceFor(name: String) = chance(
        features(parseInstrument(harmonie.instrument), name, emptyList(), emptySet()),
    )

    private val harmonie = Ensemble(id = 1, name = "Harmonie", instrument = "Hoorn 1")
    private val kwartet = Ensemble(id = 2, name = "Kwartet", instrument = "F Horn 2")

    private fun file(
        name: String,
        ensemble: Ensemble = harmonie,
        mine: Boolean = false,
        decided: Boolean = false,
        folders: List<String> = emptyList(),
    ) = EnsembleFile(
        ensemble.id, "$name@${ensemble.id}", null, name, folders,
        "0".repeat(
            32,
        ),
        1, mine = mine, decided = decided,
    )

    private fun mine(name: String, ensemble: Ensemble = harmonie) = file(name, ensemble, mine = true, decided = true)
    private fun turnedDown(name: String, ensemble: Ensemble = harmonie) = file(name, ensemble, decided = true)

    private fun learned(vararg decisions: EnsembleFile, forgotten: Set<String> = emptySet()) =
        learnParts(listOf(harmonie, kwartet), decisions.toList(), mapOf("horn" to forgotten))["horn"]

    private fun suggests(model: PartModel?, name: String, ensemble: Ensemble = harmonie) = suggested(
        model,
        ensemble.instrument,
        file(name, ensemble),
    )

    @Test
    fun beforeAnyDecisionItSuggestsWhatTheRulesDo() {
        val names = listOf(
            "Bolero - Hoorn 1.pdf",
            "Bolero - Hoorn 2.pdf",
            "Bolero - Hoorn 1-2.pdf",
            "Bolero - Trompet 1.pdf",
            "Bolero - Waldhorn 1.pdf",
            "Bolero - Hoorn in Es 1.pdf",
            "Bolero.pdf",
            "1e hoorn.pdf",
        )
        val me = parseInstrument(harmonie.instrument)
        for (name in names) assertEquals(name, looksLikeMyPart(me, name, emptyList()), suggests(null, name))
    }

    @Test
    fun aWordForMyPartIsLearnedFromTwoPartsIMarked() {
        val model = learned(
            mine("Bolero - Waldhorn 1.pdf"),
            mine("Farandole - Waldhorn 1.pdf"),
            turnedDown("Bolero - Waldhorn 2.pdf"),
            turnedDown("Farandole - Waldhorn 2.pdf"),
            mine("Hymne - Hoorn 1.pdf"),
        )
        assertTrue("Waldhorn 1, learned from the two I marked", suggests(model, "Danse macabre - Waldhorn 1.pdf"))
        assertFalse("not the other part number", suggests(model, "Danse macabre - Waldhorn 2.pdf"))
        assertTrue("the rules still hold", suggests(model, "Danse macabre - Hoorn 1.pdf"))
        assertEquals(
            "waldhorn learned as a word for my part",
            listOf("waldhorn"),
            model!!.learned.yes.filter { it == "waldhorn" },
        )
        assertTrue("what the rules know isn't a lesson", model.learned.yes.none { it in setOf("hoorn", "in", "f") })
    }

    @Test
    fun aPartNumberAfterTheKeyIsRead() {
        val me = parseInstrument(harmonie.instrument)
        assertTrue("Wh in F 2 is not my part", OTHER + "wh" in features(me, "Bolero - Wh in F 2.pdf", emptyList()))
        assertTrue("Wh in F 1 is", WORD + "wh" in features(me, "Bolero - Wh in F 1.pdf", emptyList()))
        assertTrue("Wh II is not", OTHER + "wh" in features(me, "Bolero - Wh II.pdf", emptyList()))
        assertTrue("Wh 1-4 is", WORD + "wh" in features(me, "Bolero - Wh 1-4.pdf", emptyList()))
    }

    @Test
    fun aNumberTooLongForAPartTeachesLikeNone() {
        learned(mine("Bolero - Hoorn 99999999999.pdf"), turnedDown("Bolero - Trompet 99999999999.pdf"))
    }

    /** The first suggestion was the copy of the conductor, and I refused it. The rules still suggest my parts. */
    @Test
    fun oneTurnedDownSuggestionDoesntOutweighTheRules() {
        val model = learned(turnedDown("Mars - Hoorn.pdf"))
        assertTrue("Hoorn 1 still mine", suggests(model, "Danse - Hoorn 1.pdf"))
    }

    /** One part is marked mine. The rules still suggest what they match, and only that. */
    @Test
    fun onePartMarkedMineKeepsTheRules() {
        val model = learned(mine("Bolero - Hoorn 1.pdf"))
        assertTrue("Hoorn 1 still mine", suggests(model, "Danse - Hoorn 1.pdf"))
        assertFalse("Trompet 1 still not", suggests(model, "Danse - Trompet 1.pdf"))
    }

    /** I refused two parts that the rules matched. They weaken the rules, but they do not reverse them. */
    @Test
    fun twoTurnedDownLeanAwayFromTheRules() {
        val model = learned(turnedDown("Mars - Hoorn 1.pdf"), turnedDown("Polka - Hoorn 1.pdf"))
        val danse = "Danse - Hoorn 1.pdf"
        assertTrue("less sure", model!!.chanceFor(danse) < PartModel.RULES.chanceFor(danse))
        assertFalse("Trompet 1 not suggested", suggests(model, "Danse - Trompet 1.pdf"))
    }

    /** My first decisions were parts that the rules missed. Volti still suggests what the rules match. */
    @Test
    fun partsTheRulesMissedDontTurnTheRulesOff() {
        val model = learned(mine("Bolero - Partij A.pdf"), mine("Farandole - Partij A.pdf"))
        assertTrue("Hoorn 1 still mine", suggests(model, "Danse - Hoorn 1.pdf"))
    }

    @Test
    fun oneOddFileTeachesNothing() {
        val model = learned(mine("Bolero - Waldhorn 1.pdf"), mine("Hymne - Hoorn 1.pdf"))
        assertFalse("one Waldhorn part teaches nothing", suggests(model, "Danse macabre - Waldhorn 1.pdf"))
        assertTrue("nothing learned", model!!.learned.yes.isEmpty())
    }

    @Test
    fun aWordInPartsITurnDownStopsASuggestion() {
        val model = learned(
            turnedDown("Bolero - Hoorn 1 solo.pdf"),
            turnedDown("Farandole - Hoorn 1 solo.pdf"),
            mine("Bolero - Hoorn 1.pdf"),
            mine("Farandole - Hoorn 1.pdf"),
        )
        assertFalse("solo, turned down twice, not suggested", suggests(model, "Danse macabre - Hoorn 1 solo.pdf"))
        assertTrue("my part without solo still suggested", suggests(model, "Danse macabre - Hoorn 1.pdf"))
        assertTrue("solo learned as not mine", "solo" in model!!.learned.no)
    }

    @Test
    fun aForgottenWordCountsNoMore() {
        val decisions = arrayOf(
            turnedDown("Bolero - Hoorn 1 solo.pdf"),
            turnedDown("Farandole - Hoorn 1 solo.pdf"),
            mine("Bolero - Hoorn 1.pdf"),
            mine("Farandole - Hoorn 1.pdf"),
        )
        val model = learned(*decisions, forgotten = setOf("solo"))
        assertTrue("solo forgotten: suggested again", suggests(model, "Danse macabre - Hoorn 1 solo.pdf"))
        assertFalse("solo no longer learned", "solo" in model!!.learned.no)
    }

    @Test
    fun myPartNumberIsReadPerEnsemble() {
        // Part 1 in the harmonie, part 2 in the quartet. It is the same instrument, so they learn together and do not
        // contradict.
        val model = learned(
            mine("Bolero - Hoorn 1.pdf"),
            mine("Farandole - Hoorn 1.pdf"),
            turnedDown("Hymne - Hoorn 2.pdf", harmonie),
            mine("Air - Horn 2.pdf", kwartet),
            mine("Gavotte - Horn 2.pdf", kwartet),
            turnedDown("Menuet - Horn 1.pdf", kwartet),
        )
        assertTrue("part 1 in the harmonie", suggests(model, "Danse - Hoorn 1.pdf", harmonie))
        assertFalse("not part 2 in the harmonie", suggests(model, "Danse - Hoorn 2.pdf", harmonie))
        assertTrue("part 2 in the quartet", suggests(model, "Danse - Horn 2.pdf", kwartet))
        assertFalse("not part 1 in the quartet", suggests(model, "Danse - Horn 1.pdf", kwartet))
    }

    @Test
    fun instrumentsLearnTogetherByFamily() {
        assertEquals("Hoorn, a horn", "horn", instrumentGroup("Hoorn 1"))
        assertEquals("F Horn, a horn", "horn", instrumentGroup("F Horn 2"))
        assertEquals("klarinet, a clarinet", "clarinet", instrumentGroup("Bb klarinet 2"))
        assertEquals("an instrument Volti does not know, by its name", "ukelele", instrumentGroup("Ukelele"))
    }

    @Test
    fun aFolderEveryFileIsInDoesntMakeEveryFileMine() {
        // The orchestra uses its own "Wh" for horn, and every part is in "Stemmen". Only "Wh" tells mine from the rest.
        val pieces = listOf("Bolero", "Farandole", "Hymne", "Air", "Gavotte", "Menuet")
        val all = pieces.flatMap { piece ->
            listOf("Wh 1", "Wh 2", "Trompet 1", "Fluit", "Klarinet 1", "Slagwerk").map { part ->
                val name = "$piece - $part.pdf"
                file(name, folders = listOf("Stemmen", piece), mine = part == "Wh 1", decided = part == "Wh 1")
            }
        }
        val models = learnParts(listOf(harmonie), all)
        val common = commonWords(all)
        assertTrue("Stemmen is in every file", "stemmen" in common)
        val model = models["horn"]
        fun suggests(name: String, folders: List<String>) = suggested(
            model,
            harmonie.instrument,
            file(name, folders = folders),
            common,
        )
        assertTrue("Wh 1, my part", suggests("Danse - Wh 1.pdf", listOf("Stemmen", "Danse")))
        assertFalse("not every part in the folder", suggests("Danse - Trompet 1.pdf", listOf("Stemmen", "Danse")))
        assertFalse("not the flute part in the folder", suggests("Danse - Fluit.pdf", listOf("Stemmen", "Danse")))
    }
}
