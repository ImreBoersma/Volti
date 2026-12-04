# Code review: the whole codebase, 3 December 2026

Reviewed at `16e6464`. The code is the same as at `a7bf30d`: the commits since then change docs and one comment in `render/PdfRenderService.kt`. Paths are relative to `app/src/main/java/nl/imreboersma/volti/` unless they start with `app/`.

How it was done: six finders read the code from different angles (line by line, removed behaviour, across files, Kotlin and Compose pitfalls, wrappers, the project's own rules). One verifier checked each candidate against the code and the libraries' sources, and a last sweep looked for anything missed. Everything below was confirmed by reading the code unless it says "plausible". Nothing was run on a device or emulator. Each issue is on GitHub (#23 to #78); a fixed one is down to one sentence here.

## The 15 that matter most

### 1. A long number in a file name crashes the ensemble, every time it opens

Fixed (#23): a number too long for a part (a date or time in the file name) is read as no part number, everywhere the rules and the learner read numbers.

### 2. Writing with the pen in a half view turns the page

Fixed (#24): only a finger's tap turns the page; a pen or its rubber never does, also in a half view.

### 3. A jump set on a score I came back to is spent the moment I set it

Fixed (#25): the reader gets the jumps only once they are loaded, spends just that first list on a score I came back to, and saves what it spent.

### 4. Back to the top through a half view keeps the repeats already taken

Fixed (#26): every turn back that ends on the first page, the half view's too, brings the jumps back.

### 5. A year or date after a dash makes a part everyone's, or runs out of memory

Fixed (#27): after a dash only a part number in the same numerals, above the one before and up to 8, ends a range; a year, date, lower number or Roman movement ends the parts ("Hoorn 1 - 2 Allegro" still reads as parts 1 and 2: it can't be told from a combined part).

### 6. In a setlist, turning back while the next piece loads opens the previous piece

Fixed (#28): a turn the other way while the next piece is being found cancels it and stays in this piece.

### 7. Restoring a backup brings back an older imported version and deletes the newer one

Fixed (#29): a restore keeps the version of an imported part that is on the device and takes only what I decided from the backup.

### 8. On a full tablet, ordinary changes crash Volti

Fixed (#30): a change that can't be saved is logged instead of crashing (Writes, the sync, the pen's colour, setlists, letting go of the old folder), adding an ensemble that can't be saved says why, and unreadable settings start over. A settings read that fails otherwise than corrupt still isn't caught.

### 9. A touch the system cancels is kept as a mark

Fixed (#31): a touch the system cancels ends its stroke, symbol or jump end as no mark.

### 10. One turned-down suggestion stops all suggestions for that instrument

Fixed (#32): what the rules see counts as three decisions and the rules' match is always kept, so one or two decisions don't turn suggestions off; words learn as before.

### 11. Marks that fail to save are lost without a word when I write outside Annotate

Fixed (#33): marks that can't be saved are said at the bottom of the reader also when the pen writes without Annotate.

### 12. Rotating the tablet ticks every suggestion in the review again

Fixed (#34): the review, rename and delete dialogues and the New setlist name sit where the layout doesn't change, so turning the tablet keeps what I unticked or typed.

### 13. A part in two ensembles can change without a notice, and its old version is deleted

Fixed (#35): a part never opened in one ensemble takes the version I saw through the other as the one before, so the change is said and the old version kept.

### 14. A full tablet is reported as no connection

Fixed (#36): a download refused on the device is its own problem, worded per reason (no space, too large, not a PDF, damaged), in a part's row and in a setlist; a sync that finds the device full stops downloading and says so.

### 15. Parts I mark as mine all download at once and keep going while I read

Fixed (#37): parts marked mine download one at a time, in turn with the sync, and wait while a score opens or a reader shows; every download now keeps room for the others on their way.

## Also found, cut from the top 15

All confirmed unless marked plausible.

### Reading and page turns

- Fixed (#38): a turn past the end no longer forgets the half view, so back from the last page shows it again.
- Fixed (#39): a page the file counts but lacks is found when the reader renders it, and the score ends before it, so a setlist moves on.
- Fixed (#40): a sampled page gets 2 s instead of 10, and the sample stops once a third of the open limit is spent, so one slow page no longer fails the score.
- Written down (#41): one crop from 6 sampled pages, and the risk that it cuts music off another page, is a decision in decisions.md.
- Fixed (#42): a part to render sharp may be as small as a hundredth of the page, so a sliver at the page's edge is no longer drawn as the whole page.
- Fixed (#43): the half-turn line goes to the middle in a box with no height, instead of crashing the reader.

### Annotation

- Fixed (#44): the pen's next stroke starts also while a hand stays on the glass, though the overlay keeps that gesture from the reader.
- Fixed (#45): a stroke lifted just as the page goes (a turn into a half view, a rotation, leaving the reader) is kept from its own points when ink has not handed it on yet.
- Fixed (#46): on the previous version there is no toolbar and no Back handler of its own, so Back goes to the new version.
- Fixed (#47): Show the previous version is offered only when its PDF is on the device, which it isn't after a restore.

### Part suggestions

- Fixed (#48): a Roman numeral followed by a number ("v2") is a version of the file, not a part number.
- Fixed (#49): the learner reads the part number past a key ("Wh in F 2").

### Backup and restore

- Fixed (#50): a PDF swept away during a backup is left out instead of breaking it off. Won't fix: a write that fails part-way still breaks a file I chose to write over, as Android's picker has no replace in one step.
- Fixed (#51): a stroke's id and score key are bounded, and count toward the total a restore reads, so a small packed file can't fill the memory.
- Fixed (#52): a restored Drive folder id, file id or resource key with any character Drive doesn't use refuses the backup.
- Fixed (#53): the chosen backup is opened, and the copies of a backup I didn't restore are removed, off the main thread.
- Fixed (#54): the format is read as soon as the backup's JSON is, before its PDFs, and a newer one is refused there.
- Fixed (#55): when a backup fails, the file the picker made is removed if it is still empty; a backup I chose to write over stays.

### Sync, downloads and import

- Fixed (#56): a part Drive says is over 200 MB is refused before it is asked for, so nothing is downloaded to be thrown away.
- Fixed (#57): a download stopped while its connection closes still removes its whole copy, and data.md says where unfinished downloads go.
- Fixed (#58): the store's folder is written to the disk after a new PDF's rename, and a sync downloads again a part whose row says it is here while its file is not.
- Fixed (#59): Try again during a sync of the same ensembles syncs them again once that sync ends.
- Fixed (#60): a Drive connection is closed when the setlist's 20 s run out, and the piece is skipped as too slow, not as offline.
- Fixed (#61): backing out of Google's consent screen keeps the line to sign in.
- Fixed (#62): folders that can't be read are counted; the old folder is then not imported and its offer stays, and a folder import into an ensemble says some folders weren't read.
- Fixed (#63): a file Drive refuses during a sync is logged with Drive's answer.
- Fixed (#64): a Replace import changes only the file's version, so a change made to it while the import ran stays.
- Fixed (#65): a share is copied and handed to the question in the app's scope, and an import from the ensemble's screen goes on when I leave it; a turn of the tablet loses neither.
- Fixed (#66): Back on "Import into" lets the copies go, as Cancel does.
- Fixed (#67): a share Android can't read no longer crashes Volti; the import screen says the shared file couldn't be read.

### Screens and lifecycle

- `ui/EnsemblesScreen.kt:201`, `ui/PartsScreen.kt:189`, `ui/HomeScreen.kt:263-264`: ON_STOP also fires on rotation (configChanges is only locale|layoutDirection). `left()` then cancels the sync and a part being opened, clears asShown, and marks the ensemble as looked at.
- Fixed (#69): the folder to import into is saved as the picker opens, so an answer after Android ended Volti lands where I was.
- `ui/EnsemblesScreen.kt:617-620`: the review is closed after process death.
- `ui/PartsScreen.kt:142`: a part I've just ticked is hidden from Your parts.
- `ui/SettingsScreen.kt:354-355`: name and instrument drafts are lost on Back (quality.md: "Back never discards work").
- `setlist/SetlistScreens.kt:262`: the dragged row flickers (cosmetic).
- `ui/SettingsScreen.kt:135`, `:279`: "Nothing learned yet" flashes before the words load (cosmetic).

### Tests

- `app/src/androidTest/java/nl/imreboersma/volti/annotate/AnnotationViewModelTest.kt:174-177`, `:195-200`: the MarkWrites gate isn't released in a `finally`. A failing test leaves the queue parked, every later `flush()` hangs, and `scripts/ci-local.sh` has no timeout, so the pre-push hook hangs instead of naming the test.
- `app/src/androidTest/java/nl/imreboersma/volti/setlist/SetlistPlayTest.kt:115`, `:161`: half-page turns are switched off and never restored; five sibling tests restore it. `AnnotationViewModelTest.kt:164` resets the pen to black, not to what it was. `drive/ImportTest.kt:86-92` leaves marks and PDFs behind. On the tablet's kept debug install this changes my own settings.
- `app/src/androidTest/java/nl/imreboersma/volti/ui/ReaderViewModelTest.kt:246`: `Thread.sleep(50)`.

### Not verified

These came up but weren't checked, mostly accessibility and project rules: dialog buttons at 3.75:1 contrast (`ui/theme/Theme.kt:40`), an unreachable custom action (`ui/HomeScreen.kt:321`), bidi in names (`ui/components/Names.kt:13`), Role.Checkbox on chips (`ui/SettingsScreen.kt:419`), the Back label (`ui/ReaderScreen.kt:210`), a surrogate pair split in the ensemble badge (`ui/components/EnsembleBadge.kt:30`), "Synced X ago" not updating (`ui/HomeScreen.kt:437`), no migration tests for versions 14 and 15 (`db/VoltiDatabase.kt:345`, data.md), components without previews (`ui/components/Rows.kt:275`, `:294`), and `.githooks/pre-push:8-9` letting a push through as "only Markdown" when `git diff` fails.

## Notes

- Severity: all 15 are marked important. With the whole codebase as the target there is no diff to call anything pre-existing against.
- Cut order: crashes and lost data first, then wrong page turns and wrong behaviour, then messages and battery. Project-rule findings lost to correctness ones.
