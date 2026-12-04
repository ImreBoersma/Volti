package nl.imreboersma.volti.data

import nl.imreboersma.volti.db.EnsembleFile
import org.junit.Assert.assertEquals
import org.junit.Test

class EnsembleBrowseTest {
    private fun pdf(name: String, vararg folders: String) =
        EnsembleFile(1, "$name@${folders.joinToString("/")}", null, name, folders.toList(), "0".repeat(32), 1)

    private val files = listOf(
        pdf("Happy - F-hoorn 1.pdf"),
        pdf("Cassiopeia - F-hoorn 10.pdf"),
        pdf("Cassiopeia - F-hoorn 2.pdf"),
        pdf("Despacito - Hoorn 2.pdf", "Pop"),
        pdf("Mas que Nada - Hoorn 1-2.pdf", "Pop", "Latin"),
        pdf("Hymne.pdf", "Concert"),
    )

    private fun names(rows: List<EnsembleRow>) = rows.map {
        when (it) {
            is EnsembleRow.Folder -> it.name + "/"
            is EnsembleRow.Pdf -> it.file.name
        }
    }

    @Test
    fun theTopShowsFoldersFirstThenPdfsInNaturalOrder() {
        assertEquals(
            "folders first, then the PDFs in natural order",
            listOf(
                "Concert/",
                "Pop/",
                "Cassiopeia - F-hoorn 2.pdf",
                "Cassiopeia - F-hoorn 10.pdf",
                "Happy - F-hoorn 1.pdf",
            ),
            names(ensembleRows(files, emptyList())),
        )
    }

    @Test
    fun aSubfolderShowsItsOwnFoldersAndPdfs() {
        assertEquals(
            "Pop, its folder and its PDF",
            listOf("Latin/", "Despacito - Hoorn 2.pdf"),
            names(ensembleRows(files, listOf("Pop"))),
        )
        assertEquals(
            "Latin inside Pop, its one PDF",
            listOf("Mas que Nada - Hoorn 1-2.pdf"),
            names(ensembleRows(files, listOf("Pop", "Latin"))),
        )
        assertEquals("a folder gone is empty", emptyList<String>(), names(ensembleRows(files, listOf("Gone"))))
    }

    @Test
    fun aFolderNamedLikeTheStartOfAnotherIsNotConfused() {
        val tricky = listOf(pdf("a.pdf", "Pop"), pdf("b.pdf", "Pop music"))
        assertEquals("Pop, not Pop music", listOf("a.pdf"), names(ensembleRows(tricky, listOf("Pop"))))
    }

    @Test
    fun aFolderThatIsGoneFallsBackToTheNearestOneThatIsThere() {
        assertEquals("a folder there stays", listOf("Pop", "Latin"), existingPath(files, listOf("Pop", "Latin")))
        assertEquals("back to Pop when Rock is gone", listOf("Pop"), existingPath(files, listOf("Pop", "Rock")))
        assertEquals("back to the top", emptyList<String>(), existingPath(files, listOf("Jazz", "Swing")))
        assertEquals("the top of an empty ensemble", emptyList<String>(), existingPath(emptyList(), listOf("Pop")))
    }

    @Test
    fun searchCoversTheWholeEnsembleAndItsFolders() {
        assertEquals(
            "the horn parts in Pop and its subfolder",
            listOf("Despacito - Hoorn 2.pdf", "Mas que Nada - Hoorn 1-2.pdf"),
            searchEnsemble(files, "pop hoorn").map { it.name },
        )
        assertEquals(
            "found by its folder, whatever the case",
            listOf("Mas que Nada - Hoorn 1-2.pdf"),
            searchEnsemble(files, "LATIN").map { it.name },
        )
        assertEquals("found by its name", listOf("Hymne.pdf"), searchEnsemble(files, "hymne").map { it.name })
        assertEquals("nothing for only spaces", emptyList<String>(), searchEnsemble(files, "   ").map { it.name })
    }

    @Test
    fun myNameIsFoundSortedByAndShownTheFileNameToo() {
        val renamed = pdf("Farandole-Hoorn_in_F.pdf").copy(displayName = "Bizet - Farandole - F Horn 1")
        val other = pdf("Arlésienne.pdf")
        assertEquals("by my name", listOf(renamed), searchEnsemble(listOf(renamed, other), "bizet")) // By my name,
        // and by its file name.
        assertEquals("by its file name", listOf(renamed), searchEnsemble(listOf(renamed, other), "farandole hoorn"))
        // Sorted by the name it shows: "Arlésienne.pdf" before "Bizet - …", although "Farandole-…" would be after it.
        assertEquals("sorted by the name it shows", listOf(other, renamed), sortedByPlace(listOf(renamed, other)))
        assertEquals("my name shown", "Bizet - Farandole - F Horn 1", renamed.shownName)
        assertEquals("the file name shown", "Arlésienne", other.shownName) // Without ".pdf": every part is a PDF.
    }

    @Test
    fun aFileNameIsCleanedToStartANameFrom() {
        assertEquals("spaced, no underscores", "Farandole - Hoorn in F", cleanName("Farandole-Hoorn_in_F.pdf"))
        assertEquals(
            "spaces in the title kept",
            "Er is nog zomer - Hoorn in F",
            cleanName("Er is nog zomer-Hoorn_in_F.pdf"),
        )
        // A spaced dash: hyphens stay.
        assertEquals(
            "a hyphen in a name kept",
            "Saint-Saëns - Danse macabre",
            cleanName("Saint-Saëns - Danse macabre.PDF"),
        )
        assertEquals("no spaces at the ends", "Hymne", cleanName("  Hymne__.pdf"))
        assertEquals("a range kept", "Trompet 1-2", cleanName("Trompet_1-2.pdf")) // A range keeps its dash,
        // so does a date. Any case of .pdf goes.
        assertEquals("a date kept", "Kerst 2024-12 - Hoorn", cleanName("Kerst_2024-12-Hoorn.Pdf"))
    }

    @Test
    fun savingTheStartUnchangedKeepsFollowingTheFileName() {
        val file = pdf("Farandole-Hoorn_in_F.pdf")
        // When I save the cleaned start as it is, it is the name I chose. The list shows it (else it looked unsaved).
        assertEquals(
            "the cleaned start, my name",
            "Farandole - Hoorn in F",
            nl.imreboersma.volti.ui.chosenName(file, "Farandole - Hoorn in F"),
        )
        // The file name itself,
        assertEquals(
            "the file name, no name of my own",
            null,
            nl.imreboersma.volti.ui.chosenName(file, "Farandole-Hoorn_in_F.pdf"),
        )
        // or nothing: no name of my own.
        assertEquals("nothing, no name of my own", null, nl.imreboersma.volti.ui.chosenName(file, "   "))
        assertEquals(
            "my name, without spaces at the ends",
            "Bizet - Farandole",
            nl.imreboersma.volti.ui.chosenName(file, " Bizet - Farandole "),
        )
        // Once I have a name, saving the cleaned one is a choice of mine.
        val named = file.copy(displayName = "Bizet - Farandole")
        assertEquals(
            "the cleaned start, chosen over my name",
            "Farandole - Hoorn in F",
            nl.imreboersma.volti.ui.chosenName(named, "Farandole - Hoorn in F"),
        )
    }

    @Test
    fun everyEnsembleIsSearchedWithMyPartsFirstAndItsNameAsAFolder() {
        val harmonie = files.map { PartIn(it, "Harmonie") }
        val bigBand = PartIn(pdf("Despacito - Trompet 1.pdf").copy(ensembleId = 2, mine = true), "Big Band")
        val all = harmonie + bigBand
        // Mine first, then by name.
        assertEquals(
            "my part first",
            listOf("Despacito - Trompet 1.pdf", "Despacito - Hoorn 2.pdf"),
            searchEverywhere(all, "despacito").map { it.file.name },
        )
        // The ensemble's name makes the search narrower, as a folder does.
        assertEquals(
            "only the Big Band's",
            listOf("Despacito - Trompet 1.pdf"),
            searchEverywhere(all, "big despacito").map { it.file.name },
        )
        assertEquals(
            "the Harmonie's, in its folder",
            listOf("Hymne.pdf"),
            searchEverywhere(all, "harmonie concert").map { it.file.name },
        )
        assertEquals("nothing for only spaces", emptyList<PartIn>(), searchEverywhere(all, "   "))
    }

    @Test
    fun myPartsFromEveryEnsembleByTheNameTheyShow() {
        val a = PartIn(pdf("Zomer.pdf").copy(mine = true, displayName = "Avond"), "Harmonie")
        val b = PartIn(pdf("Bolero.pdf").copy(ensembleId = 2, mine = true), "Big Band")
        val notMine = PartIn(pdf("Alles.pdf"), "Harmonie")
        assertEquals("only mine, by the name they show", listOf(a, b), myParts(listOf(b, notMine, a)))
    }

    @Test
    fun aPartKeepsItsPlaceAsTheScreenSaysItIsMine() {
        val unticked = PartIn(pdf("Bolero.pdf"), "Harmonie") // Was mine when the screen opened.
        val other = PartIn(pdf("Alles.pdf"), "Harmonie")
        val wasMine = { file: EnsembleFile -> file == unticked.file }
        assertEquals("still in my parts", listOf(unticked), myParts(listOf(other, unticked), wasMine))
        assertEquals(
            "still first in search",
            listOf(unticked, other),
            searchEverywhere(listOf(other, unticked), "pdf", wasMine),
        )
    }
}
