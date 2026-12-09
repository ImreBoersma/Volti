# Words

This file tells which word means what. It also tells how to write buttons, empty lists and other text that is not a message. [messages.md](messages.md) is about messages. [android.md](android.md) is about the labels of settings. Both use the terms in this file.

The text speaks to the musician as "you" (see [android.md](android.md), Settings).

## Terms

Use one word for one thing, on every screen. Use the word of the musician, not the word of the system. A musician does not think in files.

| Word                         | Means                                                                                                                                                                              | Not                                       | Dutch                  |
|------------------------------|------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|-------------------------------------------|------------------------|
| **ensemble**                 | A band or orchestra that I play in. The ensemble is the shared Google Drive folder of the band, or only what I imported into it.                                                   | band, group, library                      | ensemble               |
| **part**                     | One PDF in an ensemble. I open it and play from it. `All parts`, `Your parts`, `This part changed`.                                                                                | score, file, sheet                        | partij                 |
| **piece**                    | The place of a part in a setlist. `Add pieces`, `Opening the next piece…`                                                                                                          | item, entry, song                         | stuk                   |
| **setlist**                  | The pieces of one concert or rehearsal, in the order that I play them.                                                                                                             | programme, playlist                       | setlist                |
| **marks**                    | The strokes and symbols that I draw or stamp on a part.                                                                                                                            | annotations (the code's word), notes, ink | aantekeningen          |
| **PDF**                      | A file before it is in an ensemble (picked, shared, or in a folder that Volti imports at that time). Also a file when the format is important (`This PDF is password-protected.`). | document                                  | pdf                    |
| **file**                     | Only for the file itself. For example, its file name, or a link to a file instead of a folder.                                                                                     |                                           | bestand                |
| **score**                    | Not used. Volti cannot see the difference between the score of a conductor and a part. Thus everything in an ensemble is a part.                                                   |                                           | partituur              |
| **Google Drive**, **device** | See [messages.md](messages.md), Wording.                                                                                                                                           |                                           | Google Drive, apparaat |

**Code may keep its own names** (`EnsembleFile`, `scoreKey`, annotations). A change to a stored name is a migration (see [data.md](data.md)). The rule is for the text that the musician reads.

## Delete and remove

**Delete** (Dutch: Verwijderen, as Android itself says it) means that the thing is gone from this device. It does not come back automatically. Examples are an imported part and a setlist.

**Remove** (Dutch: Weghalen) means that the thing goes out of a list or out of Volti, but it still exists in a different location. Examples:

- a piece from a setlist (the part stays in the ensemble)
- an ensemble (its folder stays in Google Drive, and my marks stay on the device)
- the old folder after the move to ensembles

**Clear** empties a field (the search). There is no third verb for things. The Dutch word is Wissen. Never use Wissen for Delete.

The confirmation dialogue says what goes and what stays (see [messages.md](messages.md), Where it appears). Do not use a third verb.

## Buttons and menu items

**A verb that says what happens.** Write it in sentence case: `Delete`, `Add pieces`, `Import here`, `Try again`. Never write `OK`, `Yes`, `Submit` or `Confirm`.

**A dialogue's confirm-button repeats the verb of its title**: `Delete Concert 14 December?` → `Delete`. The way out is `Cancel` when it undoes the step. The way out is `Not now` when the question can return later.

**A button named in a sentence is passed in from its own string, in quotes**: `In an ensemble, tap “Your part” next to the parts you play.`, `via “Importeren” en dan “Een map”`. If you rename the button, its name in the sentence also changes. The quotes show that its capital letter is part of a label, not a mistake (2026-12-02).

**Short enough for the tablet at font scale 2.0**, so that the text does not wrap. Keep it short in Dutch too, because Dutch text is approximately a third longer.

## Empty lists and states

**What will be here, then the one way to fill it.** Use one or two sentences: `No setlists yet. Make one for a concert or a rehearsal, and put its pieces in the order you play them.`, `No pieces yet. Add them from your parts.` Do not use illustrations or "Get started".

**Search with no results repeats what was searched for**: `Nothing found for "farandole"`.

## Text that can be translated

From milestone 10, Volti is in English and Dutch. It uses the per-app language of Android. This is the language of the system, unless I pick a different language in the settings of Android or of Volti. These rules apply from now on. They apply to all text after it moves.

**Text lives in `strings.xml`**, never in Kotlin. Logs and code comments stay in English in the code.

**Whole sentences, never stitched together.** Use one string for each sentence, with numbered placeholders (`%1$s`, `%1$d`). Use `<plurals>` for counts. Do not write `"1 file looks" + " like my part"` or `"this ${deviceName()}"`. Dutch says "deze tablet" and "deze telefoon", but "dit apparaat". Thus each device gets its own phrase.

**Numbers and dates in the language's format.** Use `NumberFormat` and `DateTimeFormatter` for the current locale: `5,000` in English, `5.000` in Dutch.

**Names stay as they are.** Do not translate instrument names, file names or ensemble names. The word lists that match parts (klarinet, cl.) already include the two languages. One exception: Rename's suggestion writes the part in one notation, key + instrument + part numbers, with the instrument in Volti's language (`instrument_*`, `voice_*`, `voiced_instrument`). The order is the same in both languages, because it is a name, not a sentence (decision of 2026-12-09).

## Not yet following this

Nothing known.
