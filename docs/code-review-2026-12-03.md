# Code review: the whole codebase, 3 December 2026

Reviewed at `16e6464`. The code is the same as at `a7bf30d`: the commits since then change docs and one comment in `render/PdfRenderService.kt`. Paths are relative to `app/src/main/java/nl/imreboersma/volti/` unless they start with `app/`.

How it was done: six finders read the code from different angles (line by line, removed behaviour, across files, Kotlin and Compose pitfalls, wrappers, the project's own rules). One verifier checked each candidate against the code and the libraries' sources, and a last sweep looked for anything missed. Everything below was confirmed by reading the code unless it says "plausible". Nothing was run on a device or emulator. Each issue is on GitHub (#23 to #78); a fixed one is down to one sentence here.

## The 15 that matter most

### 1. A long number in a file name crashes the ensemble, every time it opens

`data/PartNumbers.kt:43` (numbersIn). The same `toInt()` is in `data/PartFeatures.kt:100` (partNumbers), `data/PartNumbers.kt:54` (ordinalBefore) and `data/PartMatch.kt:94` (parseInstrument).

A digit run above 2147483647 next to the instrument in a Drive file name throws NumberFormatException. It is thrown inside `EnsemblesViewModel.suggestions` (stateIn) and `PartLearning.models` (shareIn), and nothing catches it.

Scenario: the librarian adds `Hoorn_1_20231205143022.pdf` to the Drive folder. After the next sync Volti crashes whenever I open that ensemble, and Settings crashes once the file is decided, until someone renames it on Drive.

Fix: `toIntOrNull()` in all four places; a number that doesn't fit is no part number.

### 2. Writing with the pen in a half view turns the page

`ui/ReaderScreen.kt:142`, with `annotate/AnnotationOverlay.kt:175`.

A half view composes no InkInput, so a pen stroke reaches the reader's `detectTapGestures`. Without `onLongPress` it has no touch slop and no time limit, so every stroke ends in `onTap` at the lift: right half forward, left half back. This goes against "a pen writes and a finger turns pages" (decisions.md, milestone 4).

Scenario: half-page turns on, mid-piece in a half view, I write a fingering with the S Pen on the right half. No ink appears and the page turns forward, hiding the end of the page I'm playing.

Fix: only a finger tap turns the page. Skip Stylus and Eraser pointers, and moves past touch slop, in the reader's tap detector.

### 3. A jump set on a score I came back to is spent the moment I set it

`ui/ReaderViewModel.kt:150`, with `:139`.

`spendJumps` is meant for the jumps that were there when the score opened from its end. The list before loading is empty, the same as "no jumps", so in a score without jumps the flag stays set until the first jump I add, which is then spent at once. Separately, `SAVED_SPENT` is written only in `showCurrent` (`:419-426`), not after `spendAll`.

Scenario: in a setlist I turn back from piece 3 into the end of piece 2, which has no jumps. In rehearsal I add a D.C. on its last page and play from the top. At the last page the turn goes on to piece 3 instead of back to the start. After a process death, a D.C. that `spendAll` spent comes back.

Fix: decide `spendJumps` once on the first list loaded from the database (null until then), and save `SAVED_SPENT` right after `spendAll`.

### 4. Back to the top through a half view keeps the repeats already taken

`ui/PageTurns.kt:114-121` (backToHalf). Regression from `dbf908d`.

`back()` clears `spent` when it reaches page 0. `backToHalf` can land on page 0 too and never clears it, so the next play-through skips every repeat, D.S. and D.C. already taken.

Scenario: half-page turns on. After the D.C. I'm on page 1 again when the conductor says "from the top". Two taps back take me through the half view to page 0, but the D.C. is still spent: at the end the turn goes on instead of jumping back.

Fix: clear `spent` in `backToHalf` when it lands on page 0, as `back()` does.

### 5. A year or date after a dash makes a part everyone's, or runs out of memory

`data/PartNumbers.kt:26`.

After a dash, `parts += previous..numbers.first()` reads whatever number follows as the end of a range. `Hoorn 1 - 1812 Ouverture` becomes parts 1 to 1812 and is suggested to every horn player. `Hoorn 1 - II Andante` becomes parts 1 and 2. `Hoorn 1 - 20240312` builds a set of 20 million boxed Ints and dies with OutOfMemoryError in the suggestions flow.

Fix: take a dash range only when its end is above its start and a plausible part number (say at most 20); otherwise stop reading parts at the dash.

### 6. In a setlist, turning back while the next piece loads opens the previous piece

`setlist/SetlistPlayer.kt:172`.

A turn the other way cancels the pending search, as the comment says ("stay in this piece after all"), but there is no `return`, so `go()` carries on and finds the piece in the other direction.

Scenario: a one-page piece in a setlist, so page 0 is both start and end. I turn forward at the end, the next piece takes a few seconds to download, and I tap back to stay. Volti opens the previous piece.

Fix: after `going?.cancel()`, clear the Opening line and return, as `turned()` does.

### 7. Restoring a backup brings back an older imported version and deletes the newer one

Fixed (#29): a restore keeps the version of an imported part that is on the device and takes only what I decided from the backup.

### 8. On a full tablet, ordinary changes crash Volti

`data/Writes.kt:19`. Same in `annotate/PenColors.kt:50`, `drive/Syncer.kt:268` (looked, run on every ON_STOP of an ensemble), `setlist/SetlistViewModels.kt:55` and `:174-176` (awaiting a failed `Writes.async`) and `ui/EnsemblesViewModel.kt:86` (catches only SQLiteConstraintException). A corrupt preferences file crashes every start the same way: `data/FolderStore.kt:19` has no corruptionHandler and `ui/HomeScreen.kt:157` no catch.

None of these scopes has a CoroutineExceptionHandler, and the app installs no global one, so SQLiteFullException or a DataStore IOException kills the process. MarkWrites shows the same failure as a message.

Scenario: storage is full of videos. I rename a part, add a setlist or flip a setting, and Volti crashes. If I leave an ensemble as the screen times out, it crashes in the background and I wake the tablet to a cold start.

Fix: catch and report these as MarkWrites does: a handler on the Writes and Syncer scopes, try/catch around the awaits and `dao.add`, and a `ReplaceFileCorruptionHandler` on the DataStore.

### 9. A touch the system cancels is kept as a mark

`annotate/AnnotationOverlay.kt:330`.

Compose delivers ACTION_CANCEL as a release at the last position. `follow()` treats any unpressed change as a lift, so `lift()` finishes the ink stroke or places the dragged symbol or jump end.

Scenario: annotating, my hand touches the glass first and is taken as the drawing finger. When the S Pen lands, Android cancels the touch stream (palm rejection does the same) and the smudge is saved as a stroke. In the other order the pen's own stroke is cut short there.

Fix: recognise the cancel (it arrives already consumed, so check before `keepFromReader` consumes the changes) and cancel the stroke and the drag instead of lifting.

### 10. One turned-down suggestion stops all suggestions for that instrument

`data/PartLearner.kt:115`, with `:97-103`.

The prior pulls with a fixed 0.02 against a gradient averaged over the decisions, so one decision outweighs the rules. And MATCH is kept only when some decision has it, so if my first decisions are parts the rules missed, every rule match scores 0.12. Both break the file's own promise: "only moves away from them with evidence".

Scenario: in a new ensemble the first review suggests only the conductor's `Mars - Hoorn.pdf` and I untick it. From then on `Danse - Hoorn 1` scores 0.18, under the 0.5 needed, and no horn part is suggested in any ensemble until I've marked several by hand.

Fix: give the prior the weight of a few decisions (sum the gradient and add `K * (w - prior)` with K around 3), and always keep MATCH.

### 11. Marks that fail to save are lost without a word when I write outside Annotate

Fixed (#33): marks that can't be saved are said at the bottom of the reader also when the pen writes without Annotate.

### 12. Rotating the tablet ticks every suggestion in the review again

`ui/EnsemblesScreen.kt:865`. Same cause in `setlist/SetlistScreens.kt:112` (the New setlist dialog) and `ui/FileMenu.kt:32` (the rename text).

The `scores` and `setlists` slots are composed at different positions in the expanded and compact layouts (`ui/EnsemblesScreen.kt:395-414`, `:722`, `:771`, `:806`). The Tab S7 FE is about 1280 dp wide in landscape and 800 dp in portrait, so rotation switches layout and rememberSaveable state inside the slots isn't restored.

Scenario: in landscape I untick three wrong suggestions, turn the tablet to portrait and confirm. All are ticked again, so the three parts become mine, download, and teach the learner the wrong lesson. A half-typed setlist name or rename is lost the same way.

Fix: hoist that state above the layout switch, or keep it in a SaveableStateHolder keyed independently of the layout.

### 13. A part in two ensembles can change without a notice, and its old version is deleted

Fixed (#35): a part never opened in one ensemble takes the version I saw through the other as the one before, so the change is said and the old version kept.

### 14. A full tablet is reported as no connection

`drive/Syncer.kt:304`.

DownloadRejected (NoSpace, TooLarge, NotAPdf, WrongChecksum) is an IOException, so `fetch` maps it to `DriveProblem.Unreachable`. data.md:65 says NoSpace is shown to the musician.

Scenario: with less free space than the part plus 100 MB, I open a part and read "Couldn't reach Google Drive to download this part." A setlist says there's no connection. I check the Wi-Fi instead of freeing space.

Fix: catch DownloadRejected before IOException and give each Rejection its own message.

### 15. Parts I mark as mine all download at once and keep going while I read

`drive/Syncer.kt:368-370` (fetchMine).

Each `fetchMine` is its own coroutine in Syncer's scope, which is never cancelled, and it transfers outside `storeLock`. Each download checks free space for itself only, so together they can eat the 100 MB kept free. A sync that starts meanwhile downloads the same file again.

Scenario: 300 MB free, I confirm four 60 MB parts. All four pass the space check and leave 60 MB. I open a part straight away and the downloads carry on beside the reader, against "downloads still pause while reading" (decisions.md, milestone 9) and "Sync runs only while the app is open" (quality.md).

Fix: run them one at a time through the sync's queue, reserve space across downloads, and pause them while the reader is open.

## Also found, cut from the top 15

All confirmed unless marked plausible.

### Reading and page turns

- `ui/PageTurns.kt:77`: `completed` is cleared before a forward turn fails, so the next back from the last page skips the half view.
- `render/IsolatedRenderer.kt:87-88`: the page count from `/Count` isn't checked. Turns past the real end show "Can't show page N", and a setlist never moves on.
- `ui/ReaderViewModel.kt:200`, `:225`, `:451`: with crop on (the default), one sampled page that hangs past the 10 s watchdog fails the whole score as too slow.
- `ui/ReaderViewModel.kt:240`, `:466`: the crop comes from 6 sampled pages and cuts content on the other pages without a sign. One crop per score is deliberate; this risk isn't written down.
- `data/Margins.kt:86`, applied at `render/PdfRenderService.kt:98`: a sharp part under 0.1 of the page becomes WHOLE, so a whole-page miniature is drawn over zoomed music (cosmetic).
- `ui/HalfTurnLine.kt:63`, `:83` (plausible, unlikely): `a7bf30d` dropped the empty-range guard, so a zero-height box makes `coerceIn` throw.

### Annotation

- `annotate/AnnotationOverlay.kt:298-303`, `:343-349`: with a hand down first, `claimed` is never reset, so the pen's second stroke does nothing until the hand lifts. On the S7 FE the stylus usually cancels the touch stream first, so this order may be rare there.
- `annotate/AnnotationOverlay.kt:216-226` (plausible): a stroke whose handoff hasn't arrived when InkInput leaves composition (a pedal turn into a half view, rotation, leaving the reader) is never stored. GitHub issue #5 (marks appear only after Done) hints the window is wider on the tablet.
- `annotate/AnnotationToolbar.kt:127`, `:143`: on the previous version the toolbar shows and its BackHandler traps Back and Esc.
- `annotate/AnnotationViewModel.kt:221` with `backup/Backups.kt:397`: after a restore, Compare opens a file that isn't there ("Can't open this part").

### Part suggestions

- `data/PartNumbers.kt:46`: roman "v" reads as 5, so `Hoorn 1 v2` is parts 1, 2 and 5.
- `data/PartFeatures.kt:65`: only the word right after the instrument is read, so in `Wh in F 1` to `Wh in F 4` the part number is missed.

### Backup and restore

- `backup/Backups.kt:69`, `:86`: a PDF removed during a backup throws mid-zip. Written over an earlier backup ("wt"), that backup is destroyed. Regression from `7e99da1`.
- `backup/BackupStrokes.kt:42-43`: `readUTF` strings aren't bounded, so a crafted 531 kB strokes.bin asks for 524 MB and crashes the restore.
- `backup/BackupFormat.kt:174`, `:189`: restored Drive ids are only length-checked. They reach the Drive query unescaped (`drive/DriveApi.kt:37`), and a newline in a resource key leaves the ensemble unreachable for good.
- `ui/BackupSection.kt:73`: `openInputStream` runs on the main thread (an ANR with a cloud provider), and `discard()` too.
- `backup/Backups.kt:142-147`: the format version is checked only after every entry is read.
- After TooLarge the empty .volti the picker created is left behind (cosmetic).

### Sync, downloads and import

- `drive/LocalCopy.kt:183`: a part over 200 MB is downloaded in full and thrown away at every sync.
- `drive/Syncer.kt:421-428`: a cancel after the transfer leaks the temp copy (up to 200 MB) for at least 24 hours. data.md:63 ("and every unfinished download") is stale.
- `drive/LocalCopy.kt:227-229` (plausible): no directory fsync after the rename. After a power loss a row can point at a missing file, and nothing fetches it again.
- `drive/Syncer.kt:176-178`: `force` is ignored while a sync runs, so Try again does nothing.
- `setlist/SetlistPlayer.kt:87-89` with `drive/DriveApi.kt:68-72`: the 20 s reach timeout isn't kept, and the skip blames the connection.
- `drive/Syncer.kt:255-257` (plausible, minor): the consent line is cleared when a sync is cancelled.
- `data/ScoreLister.kt:141`, `:165` with `drive/Syncer.kt:721`: a subfolder that fails to list is skipped silently, and the old-folder offer is withdrawn.
- `drive/Syncer.kt:562-564`: DriveException isn't logged (messages.md).
- `drive/Syncer.kt:678`, `:690-691`: a Replace import writes a stale copy of the row over changes made meanwhile (unlikely).
- `ui/EnsemblesViewModel.kt:287-290` and `MainActivity.kt:160`, `:233-234`: an import or share whose copy is still running is dropped silently when I leave the screen or rotate.
- `MainActivity.kt:359-362`: Back on "Import into" keeps the copied batch.
- `MainActivity.kt:201`: a malformed share from another app (BadParcelableException) crashes Volti.

### Screens and lifecycle

- `ui/EnsemblesScreen.kt:201`, `ui/PartsScreen.kt:189`, `ui/HomeScreen.kt:263-264`: ON_STOP also fires on rotation (configChanges is only locale|layoutDirection). `left()` then cancels the sync and a part being opened, clears asShown, and marks the ensemble as looked at.
- `ui/EnsemblesScreen.kt:189`, `:191`: a picker result after process death imports into the ensemble's top, not the folder I was in.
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
