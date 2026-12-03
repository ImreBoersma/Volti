# Volti: plan

A sheet music reader for Android tablets. Offline, fast, low battery use.

The finished milestones below are short lists. Their full write-ups (measurements, review fixes, what was checked where) are in the plan as of commit `953ac46`: `git show 953ac46:plan.md`.

## Priorities

**Security.** PDFs are untrusted files parsed by native code. That is the one real attack surface. Everything else is about keeping the app's reach small:

- No network permission. Changed 2026-11-25 for milestone 3 (scores from Google Drive): network only to Google's Drive endpoints, only to download, only while the app is open. The reader never needs the network: scores are always read from the device.
- No storage permission. Access only to the one folder granted through the system picker.
- The platform `PdfRenderer`, not a bundled PDF parser that needs patching by hand.
- No backup of app data. Annotations, the one thing on the tablet that can't be downloaded again, go into a file I save myself (milestone 13), never into Android's automatic backup.

**Speed.** Two targets, measured on a release build on the tablet:

- A page turn shows a bitmap that is already rendered. No blank frame.
- Cold start to the library in under one second.
  Measured 2026-11-29 on the tablet, release build of milestone 12 (updated in place, not fresh: it keeps the tablet's data), six runs after the first: first frame 210-238 ms, library fully drawn 225-253 ms.

**Battery.** A page that is not changing costs zero CPU. No animations, no background work. Milestone 3's sync runs only when the library is opened or pulled, never in the background.

## Done

### Milestone 1: a reader for one folder (2026-11-25)

- One folder granted through the system picker (read-only, persisted), its PDFs listed with one `DocumentsContract` query, filtered on MIME type.
- Type-safe routes; the reader renders with `PdfRendererPreV` on Android 14 (Play-updated MediaProvider), `PdfRenderer` on 15+, at view size, on white, on a single-threaded dispatcher.
- Page turns by tapping the halves, with three bitmaps (previous, current, next); a dropped bitmap is reused only 50 ms after the screen stopped showing it (`onDrawn`, `onPresented`).
- Stage mode in the reader: screen kept on, system bars hidden.
- Hostile and broken input shows a message, never a crash (`HostileInputTest`, files from `make_hostile_pdfs.py`).
- Release build minified and resource-shrunk (27.7 MB to 2.2 MB), `-dontobfuscate`, debug logs stripped, no backup or device transfer at all.

### Milestone 2: a better library and reader (2026-11-25)

- PDFium runs in an isolated service (`isolatedProcess`, no permissions): bitmaps over `SharedMemory`, a watchdog for hangs and runaway memory, the app checks every answer. A crashing PDF leaves the app and other scores working.
- Library: subfolders, real folder names, natural sort; pull to refresh; search across the folder and its subfolders (up to 5,000 entries).
- Reader: white margins cropped (one crop per score), half-page turns, a back button that hides after 3 s, the score's own paper colour around the page.
- Instrumented tests run against a `minified` build type, so R8 problems show up in tests (`scripts/trace-test-references.sh` keeps what tests use).

### Milestone 3: ensembles from Google Drive (2026-11-26)

Decisions:

- Volti pulls Drive folders itself, read-only (`drive.readonly` through Play services' Authorization API; Volti stores no token). It never writes to a folder.
- The library's top level is ensembles: a shared folder plus what I play in it. My parts are marked by me; matching only suggests.
- Everything Volti adds (my parts, names, marks, setlists) hangs off the Drive file id.
- Network rules: only Google's Drive API over HTTPS; downloaded PDFs are as untrusted as local ones; sync only while the library or an ensemble shows; scores live in the app's storage, so everything works offline.
- Published "In production" without verification, so sign-ins don't run out after 7 days.

Built:

- Add an ensemble by its folder link; files in Room, stored by md5 (`files/drive/<md5>.pdf`), a changed file keeps the version I last saw until I open the new one.
- Sync on opening and pulling, with "New" and "Changed", and status lines; limits on downloads (200 MB, starts like a PDF, Drive's md5, 500 MB kept free).
- My parts: marked per file, suggested by instrument names (Dutch, English, abbreviations, part numbers); only my parts and opened files are kept on the device, the rest downloads when opened.
- A settings screen: crop margins, half-page turns, per ensemble its name, instrument and removal.

### Milestone 4: annotations (2026-11-26)

Decisions:

- No backup for now. A pen writes and a finger turns pages; on a device without a pen, an Annotate button makes a finger draw. Jetpack `androidx.ink`.
- Structure: everything in `annotate/`, with its own ViewModel and tables; the reader only says where the page is (one overlay per page). Page to screen is one pure function; marks are stored in whole-page coordinates, so a crop, a half turn or a zoom never moves them. A score's identity is decided once when it opens. A review counts annotation logic outside `annotate/` as a finding.

Built:

- Pen and rubber (by stroke), undo, strokes in page units.
- Music symbols as stamps: breath mark, fermata, glasses, dynamics, accidentals; the toolbar at the bottom, movable to the top.
- A changed score: my marks on the new version, a notice, and the previous version to compare against.

### Milestone 5: setlists (2026-11-27)

Decisions: per ensemble, made by hand, dragged into order; past the last page straight into the next piece; no extras (breaks, notes, repeats). Setlists live in `setlist/`; the reader only hears that a turn hit an end.

Built:

- Setlists per ensemble: pieces from my parts, dragged into order, renamed, deleted.
- Playing a setlist straight through, with a line naming the piece; a piece not on the device is downloaded or skipped with why.
- The setlists in the ensemble's screen: the newest three above the parts, beside them on a wide window.

### Milestone 6: one library (2026-11-27)

Decisions: an imported PDF is a copy in the app's storage and an ensemble file like any other; an ensemble may have no Drive folder; three ways in (picker, Share and Open with, a whole folder); the old folder library goes.

Built:

- Import into an ensemble with the file picker; the same name asks to replace (a new version) or keep both.
- Share and Open with: copied in at once, then I pick the ensemble and folder; one Volti (`singleTask`).
- Import a whole folder; the old granted folder is offered once, marks included.

### Milestone 7: display names (2026-11-27)

Decisions: one text field in my own convention, pre-filled with the cleaned file name; renamed from the ensemble and from a setlist; every file can have one, kept per file id. The Drive name stays.

Built: rename from a file's ⋮ menu; the name shows, sorts and is found everywhere, and stays with the file (its own table, database version 10).

### Milestone 8: annotating, closer (2026-11-27)

Decisions: zoom only while annotating; six named colours, shown only while choosing; the last colour is the default, no setting. The zoom is the annotation layer's; the reader knows "shown enlarged" as a plain value, because rendering is its job.

Built:

- Two fingers zoom up to four times while annotating; not with a pen on the glass.
- Zoomed in, the part on screen is rendered sharp once the fingers rest.
- The pen's colour button opens six named colours; the last one is kept.
- Marks are saved through one ordered queue that outlives the reader; a mark that can't be saved says so.

### Milestone 9: downloads in the background (2026-11-27)

Decisions: the spinner means "checking Google Drive" only; sheets show their download; downloads still pause while reading.

Built:

- A download is copied next to the store and taken in only when complete: opening a file never waits for another's download.
- Every ensemble is checked first, then downloaded; the sheet downloading now turns, the ones to come show an arrow.

### Milestone 10: Volti in Dutch (2026-11-28)

Decisions: one word per thing, the musician's word (see [words.md](docs/guidelines/words.md)); Android's per-app language, also set from Volti's Settings; Dutch terms partij, stuk, setlist, aantekeningen, with "je".

Built:

- Every text from `strings.xml`: whole sentences, plurals, one phrase per device, numbers in the language's format.
- A Dutch translation, and Language in Settings (System, English, Nederlands); tests always run in English.

### Milestone 11: search across ensembles (2026-11-28)

Decisions: a search button on the library opens its own screen; it finds every part in every ensemble, also ones not on the device, mine first, each naming its ensemble (whose name counts as a folder in the search). The same screen without a search is "Your parts": my parts from every ensemble, by name. It doesn't sync: that stays the library's and an ensemble's. A part I tick or untick there keeps its place until I leave, so a slip is undone where it happened.

Built:

- A search icon on the library, and "Your parts" above the ensembles; rows as in an ensemble (download, Your part, Rename, Delete).
- Opening a part is one piece of code for both screens (`PartOpener`), keyed by ensemble and file, since one Drive file can be in two ensembles.

### Milestone 12: learning my parts (2026-11-28)

Decisions: machine learning on the device, from my own decisions only: a small logistic regression in plain Kotlin, no new library, no network. It learns per instrument family across all ensembles, starts out as the rules and moves away from them only with evidence (a word counts once it is in two of my decisions); words in parts I turn down stop suggestions. What it learned shows in Settings, each word with Forget.

Built:

- Every part I mark as mine or turn down trains it again, in milliseconds; the suggestions in an ensemble come from it.
- A file is read as the words in its name and folders, and the rules' signals relative to what I play in that ensemble (so Hoorn 1 here and Hoorn 2 there don't contradict); a word followed by another part number counts against.
- Settings, "What Volti learned": per instrument, the words that suggest a part and those that stop it, each with Forget.

### After the first concert (2026-11-30)

Decisions: setlists are their own thing: a setlist holds parts from any ensemble, shows in the library and in every ensemble it uses (or was made in), and stays when an ensemble goes (database version 11). Adding pieces lists my parts from every ensemble, the one it was made in first, with a search. A part not on the device shows a cloud and is faded, not only greyer.

Built:

- Rename: the suggested name, saved as it is, is kept (it looked unsaved).
- An ensemble opens at its top, setlists in view; inside a folder, the first row goes up.
- The rubber toggles back to the pen; deleting an imported part says plainly that it and its marks go.
- All parts from every ensemble, beside Your parts.

### After the rehearsal (2026-12-01)

Decisions: the annotation toolbar is icons, drawn like Back and Annotate, its words for TalkBack and on a long press; the "part changed" notice keeps its words. The pen's pressure sets the weight of its line, a finger draws evenly: ink 1.0.0's stock pen only reacts above 80% pressure, so the pen's whole range is mapped into that band (light to hard about 1 to 1.5 times), no custom brush on an alpha ink. A symbol follows the finger or pen and lands where it lifts: above a finger (56 dp), at the pen's tip.

Built:

- Icons for symbols (the picked one), rubber, zoom in, whole page, undo, move up or down, and done.
- Pressure for the pen; a finger's line as before.
- Symbols dragged into place.
- Marks showing only after Done on the tablet: issue #5; waits for the tablet.

### Static analysis (2026-12-01)

Decision: detekt with ktlint inside, a build-time dependency only (nothing goes into the app): `dev.detekt` 2.0.0-alpha.6 and its ktlint wrapper, the line built on Kotlin 2.4 (1.23 is built on 2.0). An alpha, so pinned exactly and updated through Renovate with CI as the check. Formatting follows `.editorconfig`; the existing code was formatted once, in its own commit, and what remained went into a baseline. Enforced in CI's `check` job and before every push. Rules in [code.md](docs/guidelines/code.md).

2026-12-02: the baseline is gone, every finding fails the build. The 131 findings it held were fixed, or, where the code is right (a drawn glyph's coordinates, a catch-all at a boundary with another app or the renderer, a PDF written by hand in a test), suppressed where they are, with why. Three rules were set to match the guidelines: a Room DAO's queries don't count as too many functions, a class is counted by its public functions, and early returns at the top of a function (code.md) don't count as extra returns.

### Material Symbols (2026-12-02)

Decision: every icon is a Material Symbol (Outlined), its path copied into `VoltiIcons`, no icon library: weight 400 in the app's screens, 600 for the reader's corner buttons and annotation toolbar, read at arm's length. This replaces the toolbar's hand-drawn glyphs ("drawn like Back and Annotate", after the rehearsal); Back and Annotate are symbols too now. The musical symbols stay drawn: Material has none. To check on the tablet in rehearsal light.

### CI without an emulator (2026-12-01)

Decision: GitHub Actions runs unit tests, lint and detekt; the instrumented tests run before every push, in the pre-push hook (`scripts/ci-local.sh`), and no longer on CI. One developer, the hook already ran them on an API 34 tablet emulator, and CI's x86_64 software-rendered one took 12 to 15 minutes and crashed in ink's renderer on most runs where no other device did (a clue for [triage](docs/bugs/triage.md) 1). detekt's findings go to code scanning beside lint's.

### After the comparison (2026-12-01)

Decision: 100 MB kept free on top of a PDF's size, not 500 MB: on top of Android's own low-storage reserve, which the free space Volti measures already leaves out. 500 MB refused 53 PDFs of 17 kB with 453 MB free, where MobileSheets and IMSLP took them. A share of the device instead would be stricter on a big tablet (2% of 64 GB is 1.3 GB). Rule in [quality.md](docs/guidelines/quality.md).

Built:

- A full device said once on import, with how many PDFs didn't fit.
- A small PDF imported with less than 500 MB free.

### Milestone 13: backing up what I made (2026-12-02)

Decisions: a file I save and open myself through the system picker; no new permission or scope, nothing automatic. It carries everything I made: marks, my parts and the suggestions I turned down, display names, setlists, ensembles with their colour, what Volti learned (the words I told it to forget included), and the reading switches and last pen colour. This ends milestone 4's "no backup for now". Decided 2026-12-02:

- The file is a `.volti` zip: one JSON file with a format version, plus the PDFs of imported parts, which aren't in Drive. PDFs from Drive aren't in it: they come from Drive again.
- `Back up` and `Restore` in a `Backup` section of Settings.
- Restoring merges into what is on the tablet; where both have the same thing, the backup wins. An ensemble is the same one when it reads the same Drive folder; one with only imported parts, when it has the same name.
- A file from a newer format version is refused with a message, never half read.

Built:

- `Back up` writes a `.volti` file through the system picker; `Restore` reads one, says what it holds, and asks before merging it in, in one transaction under the PDF store's lock.
- A backup file is untrusted input: the JSON at most 16 MB, the strokes as records beside it within limits, every field checked before anything is written, every PDF through the import's checks and its md5 matched to its name, nothing written by a name from the zip, a newer format refused whole. A backup that Restore would refuse for its size isn't written: I'm told it is too large instead (2026-12-03).
- From the review: an imported part never lands in a second ensemble; parts gone from Drive come back with their PDF; pieces waiting for a removed ensemble stay in their setlists.
- Tested in `BackupsTest`: everything back on a fresh install, the backup winning where both have the same, the review's three cases, and four files refused. On the emulator: a backup, the app's data cleared, restored, an imported part opened.

### After the second rehearsal (2026-12-03)

Decisions: the corner buttons (Back, Annotate) stay, faint (40%), and act at the first tap; they no longer hide after 3 seconds. Zoom in and Whole page leave the annotation toolbar: two fingers zoom (android.md). The pen's colour is the way back to the pen from a symbol or the rubber; Symbols tapped again is the pen too. A composer, arranger or artist per part, read from the PDF, and a name format chosen in Settings: a later milestone.

Built:

- Scrolling while a sync downloads: the lists of parts (an ensemble's, its suggestions, all parts, a setlist's pieces to add) are built off the main thread. Suggestions for 1,560 parts took 21 to 44 ms on a Mac, at every download.
- Faint corner buttons, one tap.
- Back to the pen from a symbol, by its colour or Symbols again.
- No zoom buttons in the toolbar.
- The line of a half turn, dragged per page (the musician, 2026-12-03: per page, dragged): in a half turn, the line held, then dragged up or down, between two systems. Held first, so a tap that slides a little mid-music still turns (from the review). Kept by the page and the page above it (a page with a D.S. has two half turns from it) in `annotation_half_turn` (database version 15; 14 had it by the page only and only ran in tests), as how far down the page, so a rotation or a crop keeps it between the same systems. It goes with its score like the marks, and into the backup (format 3). On the page and between 15% and 85% of the screen; without one, the middle. TalkBack: the line, where it is, Line up / Line down. Not on the previous version. Tested in `PageFitTest`, `AnnotationViewModelTest`, `BackupsTest` and `HalfTurnLineTest` (on the Fairphone 6 and the API 34 tablet emulator).

## To verify

- ~~On Android 15 and up, `PdfRenderer` is believed to be updated through Google Play system updates.~~ Confirmed 2026-11-25: the tablet's firmware patch is 2025-06-01 (no longer patched), but the MediaProvider module with `PdfRendererPreV` and its own PDFium is on the 2026 Play train. Hence `PdfRendererPreV` on Android 14.
- ~~The Jetpack `androidx.pdf` library.~~ Decided: not used. It is a viewer on top of the same module, so no security gain, and its UI does not fit three-bitmap page turns.
- Use Volti at a rehearsal, and write down what annoyed me (was milestone 2, step 0).
- On the tablet, when I get to it (each milestone's "Done when", in the full write-up):
  - Milestone 3: cold start of the home screen; a Drive score added, marked mine and opened offline.
  - Milestone 4: marks with the S Pen kept across a restart, a crop change, half-page turns and a new version.
  - Milestone 5: a rehearsal's setlist played through; setlists beside the parts in landscape, above them in portrait.
  - Milestone 6: a PDF from Downloads and one shared from Gmail imported; my old folder imported with its marks.
  - Milestone 7: a renamed part shown under its name in a setlist, also after a sync.
  - Milestone 8: a fingering drawn at four times in place at the whole page; sharp at four times; green kept for the next part.
  - Milestone 9: a first sync of a big folder: files open meanwhile, sheets come in one by one.
  - Milestone 10: every screen in Dutch at font scale 2.0. Choices to review: Delete = Verwijderen, Remove = Weghalen, Clear = Wissen; Rename = Hernoemen; "1 partij is waarschijnlijk van jou"; Up to date = Bijgewerkt; Play = Spelen; Undo = Ongedaan maken (long); "Gecontroleerd" for Marks checked; the symbol names (Ademteken, Herstellingsteken, Let op de dirigent, Gum, Kruis, Mol).
  - Milestone 11: a part found from the library's search and opened; my parts from two ensembles in one list.
  - Milestone 12: in a real ensemble, a part named in the orchestra's own way suggested after marking two like it.
  - Milestone 13: my marks, parts, names and setlists from the tablet back on a fresh install after opening the file.

## Next milestones

From the comparison with MobileSheets and IMSLP ([docs/comparison.md](docs/comparison.md)), in this order (2026-11-30). Each starts with questions on what is still open. Each is a [GitHub milestone](https://github.com/ImreBoersma/Volti/milestones) with an issue per step (2026-12-03); the decisions stay here.

### Milestone 14: jumps for D.S., D.C. and repeats

Decisions: stored alongside the part, like its marks, and in the backup. Decided 2026-12-03:

- A jump is set in annotate, with a Jump stamp among the symbols: placed at the D.S. (or D.C., repeat, To Coda), then the target tapped, on the same page or another. Both ends are drawn on the page as a numbered arrow (→1 at the jump, 1 at the target), and the rubber removes the pair.
- Once per play-through: the first turn from the page with the jump goes to its target; then the jump is spent and turns go on as usual. Spent jumps come back when the part is opened again, or at its first page.
- With half-page turns, a jump turn is a half turn too: the target's top half over the end of this page, then the target whole.
- A back turn right after a jump undoes it: the page with the jump again, and the jump can be taken again.
- While setting where a jump goes, the panel's Previous page and Next page turn past every jump: a finger draws while annotating. (Decided while building.)
- A jump to its own page (a repeat within it) is drawn but turns nothing; a score come back to from the next one in a setlist starts with its jumps taken, so a turn from its end goes on. (From the review.)
- The toolbar's Move up / Move down button is gone (the musician, 2026-12-03): the toolbar stays at the bottom; two fingers zoom to reach the last staff.

Built:

- Jump among the symbols; its two ends drawn as an arrow with a number and the number in a ring, in the pen's colour; the rubber takes the pair, undo brings it back.
- `annotation_jump`, database version 13; in the backup, format 2 (an older Volti refuses it instead of leaving the jumps out).
- The reader's turns in `PageTurns`: jumps once per play-through, a back turn undoing one, back to the first page bringing them back; with half turns, the target's top half over the end of the page with the jump.
- Tested in `PageTurnsTest` (the D.S., two jumps on one page, a D.C. that doesn't loop, undo, half turns) and `JumpTest` (set with the pen and taken by turns, whole and half; on the Fairphone 6 and the API 34 tablet emulator).

Done when: at a D.S. three pages back, one turn goes to the segno, and the next turns go on from there.

### Milestone 15: text and a highlighter

Decisions: two more tools beside the pen, rubber and stamps; no layers.

Done when: "2x" typed above a bar and an entry highlighted stay in place on a new version of the part.

### Milestone 16: two pages in landscape

Done when: a tablet held sideways shows two pages side by side, and a turn moves on without a blank frame.

### Milestone 17: sharing a setlist

Decisions: a shared setlist carries piece names, not my files. The receiver's Volti suggests their own part for each piece from the instrument they play (asked when it doesn't know), and they confirm. Open: how it travels, and what a piece name is (folder, display name).

Done when: a setlist made on one device opens on another with that player's own parts, after one confirmation.

## Later milestones (not planned yet)

- Ready for others (2026-12-03): before anyone but me installs Volti, a real release key and Play App Signing, a privacy note (what stays on the tablet, what Drive sees), and what the Agent Rules Builder's Production Readiness asks of a mobile app.
- Composer, arranger or artist (2026-12-03): on each part, recognised from the PDF (its text, where it has one; a scan has none), and a name format for Rename chosen in Settings, e.g. Composer - Title - Part.
- System-by-system view.
- MusicXML as a second document type.
- Sync across my own devices (2026-12-01): marks, parts, names and setlists the same on tablet and phone. Open: how, with no server of Volti's own, no background work and no new Drive scope (Drive's app folder would be one); what happens when the same page is marked on both. Milestone 13's backup file is the hand-carried version of this, and comes first.

## Out of scope

- IMSLP catalogue browsing.
- On-device optical music recognition.
- Remembering the page per score (was milestone 2, step 2).
- Layers of marks: musicians don't use them (MobileSheets forum, 2025).
- One tablet turning pages for the band's other tablets.
- One file as a piece instead of a part (2026-11-30): finding my part among a band's is what Volti is for.

## Reference

The release build is signed with the debug key: good enough for my devices; a real release key is needed before anyone else installs it, and changing the key means uninstalling, which deletes my marks.

```
./gradlew :app:installRelease \
  -Pandroid.injected.signing.store.file=$HOME/.android/debug.keystore \
  -Pandroid.injected.signing.store.password=android \
  -Pandroid.injected.signing.key.alias=androiddebugkey \
  -Pandroid.injected.signing.key.password=android
```

Google Cloud, set up once (project `volti-515911`): the Google Drive API enabled; the OAuth consent screen External and published (no 7-day sign-ins), scope `.../auth/drive.readonly`; two Android OAuth clients, `nl.imreboersma.volti` and `nl.imreboersma.volti.debug`, both with the debug key's SHA-1 `78:BA:25:D0:59:1A:A0:DB:42:A3:E7:2E:C8:80:55:F1:CC:30:EC:19`. A release key needs a third client. No client secret or API key goes into the app.

The tablet: Galaxy Tab S7 FE (SM-T733), Android 14 / API 34, security patch 2025-06-01, Play system update 2026.

## Way of working

Per step:

1. Claude writes the code, and checks it on the emulator (since 2026-11-27; the tablet when asked).
2. Claude writes tests for the step's logic and runs them on the emulator. Unit tests for pure logic, instrumented tests for anything touching Android (DataStore, ContentResolver, `PdfRenderer`). No tests that drive the system folder picker. A bug fix comes with a test that failed before it. See [testing.md](docs/guidelines/testing.md).
3. A separate agent reviews the change and names the three most serious issues, without rewrites. It also checks that the tests cover the step's "Done when".
4. Claude fixes every issue the review finds, without asking first (since 2026-11-25), and reports what was fixed and how.
5. Commit and push to `main`; the pre-push hook runs CI on the Mac first.
6. Wait for GitHub Actions on that commit. The step is done when its `check` job passes and the push passed the pre-push hook, which runs the instrumented tests; when either fails, find out why, fix it and push again (since 2026-11-28; the instrumented tests left CI on 2026-12-01). The "Done when" is checked on the tablet when the musician gets to it.
