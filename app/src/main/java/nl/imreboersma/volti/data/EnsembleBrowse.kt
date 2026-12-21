package nl.imreboersma.volti.data

import nl.imreboersma.volti.data.VoltiColour
import nl.imreboersma.volti.db.EnsembleFile

/** What an ensemble's folder shows: its subfolders, then its PDFs. */
sealed interface EnsembleRow {
    data class Folder(val name: String) : EnsembleRow
    data class Pdf(val file: EnsembleFile) : EnsembleRow
}

/**
 * The rows at [path] (folder names down from the folder of the ensemble), as the library lists a folder. Folders
 * come first, then PDFs, each in natural order. A folder exists only through the PDFs in it, so a folder
 * without PDFs anywhere below it is not there.
 */
fun ensembleRows(files: List<EnsembleFile>, path: List<String>): List<EnsembleRow> {
    val order = NaturalOrder()
    val below = files.filter { it.folders.size >= path.size && it.folders.subList(0, path.size) == path }
    val folders = below.filter { it.folders.size > path.size }.map { it.folders[path.size] }.distinct()
    val pdfs = below.filter { it.folders.size == path.size }
    return folders.sortedWith(order).map { EnsembleRow.Folder(it) } +
        pdfs.sortedWith(compareBy(order) { it.shownName }).map { EnsembleRow.Pdf(it) }
}

/**
 * [path], or as much of it as still has PDFs below it. A sync can remove or rename the folder that I was in. Then I
 * go to the nearest folder that is still there, not to an empty one.
 */
fun existingPath(files: List<EnsembleFile>, path: List<String>): List<String> {
    var n = path.size
    while (n > 0 && files.none { it.folders.size >= n && it.folders.subList(0, n) == path.subList(0, n) }) n--
    return path.subList(0, n)
}

/**
 * The PDFs in the whole ensemble that match [query], as the library searches. Every word is in my name for it, its
 * arranger, its file name or a folder on the path, case and accents ignored. By folder, then name.
 */
fun searchEnsemble(files: List<EnsembleFile>, query: String): List<EnsembleFile> {
    val words = searchWords(query)
    return sortedByPlace(
        files.filter {
            matchesWords(
                words,
                (it.folders + it.name + listOfNotNull(it.displayName, it.parts?.arranger)).map(::searchable),
            )
        },
    )
}

/** By folder, then name, in natural order: how a list across folders reads. */
fun sortedByPlace(files: List<EnsembleFile>): List<EnsembleFile> {
    val order = NaturalOrder()
    return files.sortedWith(
        compareBy<EnsembleFile, String>(order) { it.folders.joinToString("\u0000") }.thenBy(order) { it.shownName },
    )
}

/**
 * A file name as a name to start from: `Farandole-Hoorn_in_F.pdf` becomes `Farandole - Hoorn in F`. Without ".pdf",
 * underscores as spaces, and a dash between words as " - " unless the name has a spaced dash already
 * (`Saint-Saëns - Danse macabre` keeps its hyphen) or it is between digits (`Trompet 1-2`).
 */
fun cleanName(fileName: String): String {
    val name = fileName.replace(Regex("""\.pdf$""", RegexOption.IGNORE_CASE), "").replace('_', ' ')
    // A dash between digits is a range or a date ("1-2", "2024-12"). It stays.
    val dashed = if (" - " in name) name else name.replace(Regex("""(?<!\d)\s*-\s*|\s*-\s*(?!\d)"""), " - ")
    return dashed.replace(Regex("""\s+"""), " ").trim()
}

/** A part and the name of the ensemble it is in: how a list across ensembles shows it. */
data class PartIn(val file: EnsembleFile, val ensemble: String, val colour: VoltiColour? = null)

/**
 * The parts in every ensemble that match [query], as the search of an ensemble does. Its name counts as one more
 * folder on the path ("harmonie farandole"). Mine come first, because I look for them most. Then by name. [mine]:
 * whether a part counts as mine here (see [myParts]).
 */
fun searchEverywhere(parts: List<PartIn>, query: String, mine: (EnsembleFile) -> Boolean = { it.mine }): List<PartIn> {
    val words = searchWords(query)
    val found = parts.filter {
        matchesWords(
            words,
            (
                listOf(
                    it.ensemble,
                ) + it.file.folders + it.file.name + listOfNotNull(it.file.displayName, it.file.parts?.arranger)
                ).map(::searchable),
        )
    }
    return byName(found).sortedByDescending { mine(it.file) }
}

/**
 * My parts from every ensemble, by name. [mine]: whether a part counts as mine here. The screen keeps a part that I
 * untick in its place until I leave, so a slip of the finger does not remove it from under me.
 */
fun myParts(parts: List<PartIn>, mine: (EnsembleFile) -> Boolean = { it.mine }): List<PartIn> = byName(
    parts.filter { mine(it.file) },
)

/** Every part from every ensemble, by name. */
fun allParts(parts: List<PartIn>): List<PartIn> = byName(parts)

/** By the name it shows, then its ensemble and folder: the same part in two ensembles stays together. */
private fun byName(parts: List<PartIn>): List<PartIn> {
    val order = NaturalOrder()
    return parts.sortedWith(
        compareBy<PartIn, String>(
            order,
        ) { it.file.shownName }.thenBy(order) { it.ensemble }.thenBy(order) { it.file.folders.joinToString("\u0000") },
    )
}
