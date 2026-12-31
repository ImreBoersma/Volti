# Decisions

What was decided for Volti, and why, oldest first. What was built for each milestone, and what is still to do is on GitHub: [milestones](https://github.com/ImreBoersma/Volti/milestones?state=all) and [issues](https://github.com/ImreBoersma/Volti/issues). Priorities and the way of working are in [plan.md](../plan.md). The full write-ups up to milestone 12 (measurements, review fixes, what was checked where) are in the plan as of commit `953ac46`: `git show 953ac46:plan.md`.

A new decision goes at the end, under the milestone or the date it was made, with its reason. A decision that replaces an earlier one says so, and the earlier one gets a line pointing to it; neither is deleted.

## Milestone 1: a reader for one folder (2026-11-25)

- One folder granted through the system picker, read-only and persisted; no storage permission.
- The platform renderer, not a bundled PDF parser: `PdfRendererPreV` on Android 14, `PdfRenderer` on 15 and up. Confirmed 2026-11-25: the tablet's firmware patch is 2025-06-01 (no longer patched), but the MediaProvider module with `PdfRendererPreV` and its own PDFium is on the 2026-Play train.
- The Jetpack `androidx.pdf` library is not used: a viewer on top of the same module, so no security gain, and its UI doesn't fit three-bitmap page turns.
- Three bitmaps (previous, current, next); a dropped bitmap is reused only 50 ms after the screen stopped showing it.
- The release build is minified and resource-shrunk, `-dontobfuscate`, debug logs stripped, no backup or device transfer.

## Milestone 2: a better library and reader (2026-11-25)

- PDFium runs in an isolated service (`isolatedProcess`, no permissions); the app checks every answer it gets. A crashing PDF leaves the app and other scores working.
- A watchdog stops the renderer after 10 s in one call, and when one call grows its memory by more than 300 MB: `form-bomb.pdf` grows PDFium by about 500 MB a second and took CI's emulator down. Measured on the tablet: a normal score about 120 MB, a 20,000 x 20,000 image 137 MB; `form-bomb.pdf` is stopped after 324 MB, without a native crash.
- Instrumented tests run against a `minified` build type, so R8 problems show in tests.
- Remembering the page per score: out of scope (was step 2).

## Milestone 3: ensembles from Google Drive (2026-11-26)

- Network, changed 2026-11-25 from "no network permission": only Google's Drive API over HTTPS, only to download, only while the app is open. The reader never needs the network.
- Volti pulls Drive folders itself, read-only (`drive.readonly` through Play services' Authorisation API; Volti stores no token). It never writes to a folder.
- The library's top level is ensembles: a shared folder plus what I play in it. I mark my parts; matching only suggests.
- Everything Volti adds (my parts, names, marks, setlists) hangs off the Drive file id.
- Downloaded PDFs are as untrusted as local ones; sync only while the library or an ensemble shows; scores live in the app's storage, so everything works offline.
- Published "In production" without verification, so sign-ins don't run out after 7 days.

## Milestone 4: annotations (2026-11-26)

- No backup for now (replaced by milestone 13). A pen writes, and a finger turns pages; on a device without a pen, an Annotate button makes a finger draw. Jetpack `androidx.ink`.
- Structure: everything in `annotate/`, with its own ViewModel and tables; the reader only says where the page is (one overlay per page). Page to screen is one pure function; marks are stored in whole-page coordinates, so a crop, a half turn, or a zoom-in or out never moves them. A score's identity is decided once when it opens. A review counts annotation logic outside `annotate/` as a finding.

## Milestone 5: setlists (2026-11-27)

Per ensemble (replaced after the first concert), made by hand, dragged into order; past the last page straight into the next piece; no extras (breaks, notes, repeats). Setlists live in `setlist/`; the reader only hears that a turn hits an end.

## Milestone 6: one library (2026-11-27)

An imported PDF is a copy in the app's storage and an ensemble file like any other; an ensemble may have no Drive folder; three ways in (picker, Share, and Open with, a whole folder); the old folder library goes.

## Milestone 7: display names (2026-11-27)

One text field in my own convention, pre-filled with the cleaned file name; renamed from the ensemble and from a setlist; every file can have one, kept per file id. The Drive name stays.

## Milestone 8: annotating, closer (2026-11-27)

Zoom only while annotating; six named colours, shown only while choosing; the last colour is the default, no setting. The annotation layer has the zoom-in and zoom-out; the reader knows "shown enlarged" as a plain value because rendering is its job.

## Milestone 9: downloads in the background (2026-11-27)

The spinner means "checking Google Drive" only; sheets show their download; downloads still pause while reading.

## Milestone 10: Volti in Dutch (2026-11-28)

One word per thing, the musician's word ([words.md](guidelines/words.md)); Android's per-app language, also set from Volti's Settings; Dutch terms partij, stuk, setlist, aantekeningen, with "je". Tests are always run in English.

## Milestone 11: search across ensembles (2026-11-28)

A search button on the library opens its own screen; it finds every part in every ensemble, also ones not on the device, mine first, each naming its ensemble (whose name counts as a folder in the search). The same screen without a search is "Your parts": my parts from every ensemble, by name. It doesn't sync: that stays the library's and an ensemble's. A part I tick or untick there keeps its place until I leave, so a slip is undone where it happened.

## Milestone 12: learning my parts (2026-11-28)

Machine learning on the device, from my own decisions only: a small logistic regression in plain Kotlin, no new library, no network. It learns per instrument family across all ensembles, starts out as the rules, and moves away from them only with evidence (a word counts once it is in two of my decisions); words in parts I turn down stop suggestions. What it learned shows in Settings, each word with Forget.

Cold start measured 2026-11-29 on the tablet, release build of milestone 12 (updated in place, keeping the tablet's data), six runs after the first: first frame 210–238 ms, 'library' fully drawn 225–253 ms.

## After the first concert (2026-11-30)

- Setlists are their own thing (replaces milestone 5's "per ensemble"): a setlist holds parts from any ensemble, shows in the library and in every ensemble it uses (or was made in), and stays when an ensemble goes (database version 11). Adding pieces lists my parts from every ensemble, the one it was made in first, with a search.
- A part not on the device shows a cloud and is faded, not only greyer.
- One file as a piece instead of a part: out of scope; finding my part among a band's is what Volti is for.
- The next milestones come from the comparison with MobileSheets and IMSLP ([comparison.md](comparison.md)), in order: jumps, text and a highlighter, two pages in landscape, sharing a setlist.

## After the rehearsal (2026-12-01)

- The annotation toolbar is icons, its words for TalkBack and on a long press; the "part changed" notice keeps its words. (TalkBack is no longer a reason: see No work only for TalkBack, 2026-12-21. The words stay for the long press and the tests.)
- The pen's pressure sets the weight of its line, a finger draws evenly: ink 1.0.0's stock pen only reacts above 80% pressure, so the pen's whole range is mapped into that band (light to hard about 1 to 1.5 times), no custom brush on an alpha build of ink.
- A symbol follows the finger or pen and lands where it lifts: above a finger (56 dp), at the pen's tip.

## Static analysis (2026-12-01)

`detekt` with `ktlint` inside, a build-time dependency only: `dev.detekt` 2.0.0-alpha.6 and its ktlint wrapper, the line built on Kotlin 2.4 (1.23 is built on 2.0). An alpha, so pinned exactly and updated through Renovate with CI as the check. Formatting follows `.editorconfig`. Enforced in CI's `check` job and before every push; rules in [code.md](guidelines/code.md).

2026-12-02: no baseline any more, every finding fails the build. Findings where the code is right are suppressed where they are, with why. Three rules set to match the guidelines: a Room DAO's queries don't count as too many functions, a class is counted by its public functions, early returns at the top of a function don't count as extra returns.

## CI without an emulator (2026-12-01)

GitHub Actions runs unit tests, lint and detekt; the instrumented tests run before every push, in the pre-push hook (`scripts/ci-local.sh`), and no longer on CI. One developer, the hook already ran them on an API 34 tablet emulator, and CI's x86_64 software-rendered one took 12 to 15 minutes and crashed in ink's renderer on most runs where no other device did (a clue for issue #5). The hook's emulator renders on the Mac's GPU (`-gpu host`): with a software renderer it crashed in libhwui as the reader went during a pen stroke, in 3 runs of 7, and on the GPU in none of 12 (2026-12-08, #98). detekt's findings go to code scanning beside lint's.

## After the comparison (2026-12-01)

100 MB kept free on top of a PDF's size, not 500 MB: on top of Android's own low-storage reserve, which the free space Volti measures already leaves out. 500 MB refused 53 PDFs of 17 kB with 453 MB free, where MobileSheets and IMSLP took them. A 'share of the device' instead would be stricter on a big tablet (2% of 64 GB is 1.3 GB). Rule in [quality.md](guidelines/quality.md).

## Material Symbols (2026-12-02)

Every icon is a Material Symbol (Outlined), its path copied into `VoltiIcons`, no icon library: weight 400 in the app's screens, 600 for the reader's corner buttons and annotation toolbar, read at arm's length. This replaces the toolbar's hand-drawn glyphs; Back and Annotate are symbols too. The musical symbols stay drawn: Material has none.

## Milestone 13: backing up what I made (2026-12-02)

A file I save and open myself through the system picker; no new permission or scope, nothing automatic. It carries everything I made: marks, my parts and the suggestions I turned down, display names, setlists, ensembles with their colour, what Volti learned (the words I told it to forget included), and the reading switches and last pen colour. This ends milestone 4's "no backup for now".

- The file is a `.volti` zip: one JSON file with a format version, plus the PDFs of imported parts, which aren't in Drive. PDFs from Drive aren't in it: they come from Drive again.
- `Back up` and `Restore` in a `Backup` section of Settings.
- Restoring merges into what is on the tablet; where both have the same thing, the backup wins. An ensemble is the same one when it reads the same Drive folder; one with only imported parts, when it has the same name.
- A file from a newer format version is refused with a message, never half read.
- A backup is untrusted input, with limits (data.md). One that Restore would refuse for its size isn't written; I'm told it is too large instead (2026-12-03).
- Not compressed further or written as protobuf (2026-12-03): the zip already compresses the JSON, the strokes are ink's own bytes, and the PDFs don't shrink.

## After the second rehearsal (2026-12-03)

- The corner buttons (Back, Annotate) stay, faint (40%), and act at the first tap; they no longer hide after 3 seconds.
- Zoom in and 'Whole page' leave the annotation toolbar: two fingers zoom (android.md).
- The pen's colour is the way back to the pen from a symbol or the rubber; Symbols tapped again is the pen too.
- The line of a half turn is dragged per page: held, then dragged up or down between two systems (held first, so a tap that slides a little mid-music still turns). Kept by the page and the page above it, as how far down the page, so a rotation or a crop keeps it between the same systems; with the marks, and in the backup (format 3). On the page and between 15% and 85% of the screen; without one, the middle. Not on the previous version.
- Composer, arranger or artist per part, read from the PDF, and a name format chosen in Settings: a later milestone.

## Milestone 14: jumps for D.S., D.C. and repeats (2026-12-03)

Stored alongside the part, like its marks, and in the backup.

- A jump is set in annotating, with a Jump stamp among the symbols: placed at the D.S. (or D.C., repeat, To Coda), then the target tapped, on the same page or another. Both ends are drawn on the page as a numbered arrow (→1 at the jump, 1 at the target), and the rubber removes the pair.
- Once per playthrough: the first turn from the page with the jump goes to its target; then the jump is spent and turns go on as usual. Spent jumps come back when the part is opened again, or at its first page.
- With half-page turns, a jump turn is a half-turn too: the target's top half over the end of this page, then the target whole.
- A back turn right after a jump undoes it: the page with the jump again, and the jump can be taken again.
- While setting where a jump goes, the panel's Previous page and Next page turn past every jump: a finger draws while annotating.
- A jump to its own page (a repeat within it) is drawn but turns nothing; a score come back to from the next one in a setlist starts with its jumps taken, so a turn from its end goes on.
- The toolbar's Move up / Move down button is gone: the toolbar stays at the bottom; two fingers zoom to reach the last staff.

## Working with GitHub (2026-12-03)

- Bugs, feedback from rehearsals, and tablet checks are GitHub issues; milestones are GitHub milestones with an issue per step. `docs/bugs/triage.md` is gone; [plan.md](../plan.md) keeps the priorities and the way of working, this files the decisions.
- The repository stays public, so are its issues: no orchestra, people, concert, or part names in them.
- No Linear, Jira or ADO: another service holding project data, for nothing Issues don't do at this size. New issues go onto the shared Projects board on their own (`board.yml`).
- The Agent Rules Builder's other options, each gone through with the musician: what fits is in [code.md](guidelines/code.md) and the other guidelines, or followed already in Volti's own words; "Production Readiness" is the milestone "Later: ready for others". Not taken: Clean or Modular Architecture (layers and modules would be ceremony in one small module), the generic planning and agent-workflow options (the per-step questions, plan.md, and Claude Code's memory cover them), and Analyse (it would upload CLAUDE.md to the site: no project text to an outside service). The list of every option, as decided, is in git: `git show 7bef840:docs/agent-rules-options.md`.
- No test coverage reports, also reconsidered the same day: most tests are instrumented, so a useful report needs its own debug run on the emulator besides the hook's minified one. What gets a test is decided by what a musician relies on (testing.md). If wanted later: AGP's built-in JaCoCo, unit and instrumented merged, on demand, no target.

## No tablet check (2026-12-04)

- Volti has to work on every Android device from API 34 up, not on one tablet: no reference device, no `tablet check` label or issues. A milestone's "Done when" is checked on the emulator like the rest, in an instrumented test where it can be; the open tablet checks of M3 to M14 are closed. Speed is still measured on a real device, since an emulator's numbers mean nothing.

## Simplified Technical English (2026-12-04)

- The docs and the code comments use the writing rules of ASD-STE100 Simplified Technical English, in [writing.md](guidelines/writing.md). We do not use its full dictionary. The terms in words.md and the names in the code are technical names, which STE permits.
- We changed `CLAUDE.md`, `plan.md` and `docs/guidelines/` to STE now. The old entries in this file, the comparison and the code review are records, so they stay as they are.
- We changed all code comments to STE in one commit, on the musician's request, on the same day. Only the comments changed. A script compared the code without comments with the code before the change.
- The text in the app does not use STE. The terms in words.md, for example "ensemble" and "part", are not in the STE dictionary.

## One crop for each score (2026-12-04)

- The reader crops a score once, from a sample of 6 pages: the first page, the last page and 4 pages between them. The crop is the union of their content areas, with 2% added on each side. It cuts no more than 15% from a side. One crop keeps the size and the position of the music the same on every page, and lets each page reuse the bitmap of the page before it.
- Risk: a page that is not in the sample can have music or text outside the crop, for example a wide last system, a footnote or a page number. The reader cuts it off and does not show a sign. We accept this risk, because a crop that changes from page to page moves the music while I play. When a part loses music, I set "Crop margins" to off in Settings. (Code review, issue #41.)

## Milestone 15: text and a highlighter (2026-12-08)

Two more tools beside the pen, rubber and stamps; no layers. Both are marks like the others: stored alongside the part by its score key, so they stay on a new version, and in the backup.

- Text: with the Text tool, a tap opens the keyboard with a one-line field at that place. Done, or a tap somewhere else, places the text. It is in the pen's colour, at one size in page units (about the height of a dynamic marking), so it scales with the page and the zoom, like a stamp.
- With the Text tool, a tap on a text opens it again to change it. A long press and a drag moves it. The rubber removes it, like a stamp.
- Highlighter: one translucent yellow, no choice of colour on the stand. It draws under the music (multiply), so the notes stay black. The rubber removes it, like a pen stroke.
- While I draw a highlight, ink's live layer cannot multiply with the page, so the notes under it show yellow-tinted until I lift. Then it goes under the music. Accepted: the tint lasts only for the stroke. No schema change: a highlight is a stroke with the half-transparent yellow; data.md has the rule.
- A text is a row of `annotation_symbol` with the name `Text` and its text in a new column (schema 16), so it goes with its score, the rubber and the backup like a stamp. Backup format 4: a Volti of format 3 would keep a text without its text. While I type, the keys are the text's, not the page turns; after it, the reader has the focus again for the pedal. A turn away from the page, or leaving the reader, places what I typed.

## Milestone 16: two pages in landscape (2026-12-04)

- The reader shows two pages side by side when the window is wider than tall and at least 480 dp high (Android's medium height). A tablet on its side and a large split-screen window get two pages; a phone on its side stays at one page. A switch in the reader settings turns it off. Two pages give fewer turns on a tablet on its side.
- A turn moves on two pages: 1-2, then 3-4, as a book on the stand. One page at a time would move the music sideways at each turn.
- With half-page turns on, the left page turns first, then the right: while I read page 2 on the right, a turn puts page 3 on the left, and the next turn puts page 4 on the right. I always see what comes next. For a moment the pages are out of order (3 | 2).
- Back always shows the whole pair before, with no half steps: back is for finding my place again.
- A jump puts its target page on the left, with the page after it on the right. The pairs then go on from there (3-4, 5-6).
- Pen, rubber, stamps and jumps work on both pages, as on one page: no change of mode in a rehearsal.
- In a setlist, a piece that ends on a left page has an empty right page. Each piece starts on a new pair: a clear break between pieces.
- The two pages have the same height, as much as the width lets them. A wider page (a landscape page in a portrait part) gets more of the width.
- A jump to a page that already shows beside it (a repeat from the right page back to the left page) is no turn: I play it in view, and the next turn goes on to the next pair. A press that changes nothing would make the turn after it late. (Review of #93.)
- When I zoom in to annotate, the two pages zoom as one wide sheet, and I can draw on both while zoomed.
- The half-turn line that I drag is for one page only. With two pages, the left page is the half turn, so the line does not show.
- In a half turn with two pages (3 | 2), nothing marks the new page. The order of the pages is the cue, and the music stays clear. (Step questions, 2026-12-04.)
- At an odd end with half turns, 5 | 4 is followed by 5 with an empty right page, as without half turns.
- While I set a jump, the turns to find its target move a pair, as other turns do. I tap the target on either page.
- In a half turn, the next page never covers the page I still read. When a jump goes from the left page, or from the last page alone, its target shows on the right first, then the pair from the target. (Review of #94.)
- With two pages, a mark goes on the page under the pen. The surround beside the pages and a page that Volti could not render take no marks. (Review of #96.)

## Milestone 17: sharing a setlist

A shared setlist carries piece names, not my files. The receiver's Volti suggests their own part for each piece from the instrument they play (asked when it doesn't know), and they confirm. Open: how it travels, and what a piece name is (folder, display name).

Decided on 2026-12-22:

- A setlist travels as a small file through Share: WhatsApp, mail or Nearby Share. The receiver taps it, and Volti opens it. It needs no network of Volti's own and no new permission, and it uses the Share and Open with that Volti already has for PDFs. Volti still never writes to a Drive folder.
- The file has the name of the setlist and, for each piece in order, its title, composer and arranger, as my list shows them. Volti keeps an artist as the composer. It has no PDFs and no names of my files. A part belongs to the orchestra that bought it, or to the player who imported it, and its licence is for that player. Volti does not pass sheet music on.
- Anyone with Volti can open it. A player of the same orchestra has the parts already, through the orchestra's Drive folder, and Volti suggests their own part for each piece. A piece that the receiver does not have stays in the setlist as its title, until they have a part for it.
- A piece is found by its title, then by its composer: not by a folder or a file name, because orchestras keep their folders in different ways (a folder for each piece, one folder, or a folder for each instrument). The title is compared without capitals, accents and punctuation.

Decided on 2026-12-22, for opening a shared setlist (#137, #138):

- Open with and Share also take `application/json` and `application/octet-stream`. Chat and mail apps often hand a file over as "some file", without its type. So Volti is in the list for more files than before. Volti reads the start of each file: a shared setlist opens as a setlist, and any other file goes to the import, which refuses a file that is not a PDF, with a message. This is the door in quality.md: it only opens a setlist to confirm or imports a PDF, and never deletes or changes anything without me.
- My parts that I marked as mine come first. When none of them has the title, Volti looks in all parts of all ensembles. When more than one part has the title (and the composer, when the file has one), I pick one. I confirm the whole setlist once.
- A piece that I have no part for stays in the setlist, in its place, as its title (#138). The setlist screen shows it as not in my parts. When I later have a part with its title, I tap the piece and pick the part. The player skips a piece without a part, as it skips a part that is gone.
- The new setlist belongs to the ensemble that most of its parts come from. It also shows in every other ensemble that it holds parts from, as every setlist does.

## Milestone 18: composer, arranger or artist (2026-12-07)

- What Volti reads from the PDF only fills in Rename. I check the name and save it. Volti does not change a name without me, because a wrong guess in the library or a setlist is hard to see.
- Volti reads the composer, the arranger or the artist, the title and the part from the first page. Each one that Volti does not find comes from the cleaned file name, as before.
- Settings has a fixed list of name formats, for example Composer - Title - Part, Title - Part and Title (Composer) - Part. A list needs no typing on a music stand, and it cannot give a bad name.
- Only `PdfRenderService` reads the text of a PDF, because a PDF is untrusted. It uses `getTextContents()` of the platform `PdfRenderer` (SDK extension 13 on API 34), so there is no new dependency for this.
- A scan has no text, so Volti reads it with OCR. The OCR is Tesseract4Android (Apache-2.0), with the English and the Dutch data in the APK (about 15 MB). It runs only on the device and only when I open Rename. It does not use the network. We did not use ML Kit, because it sends usage metrics to Google, and Volti uses the network only for Google Drive. OCR is the last step of the milestone. Replaced on 2026-12-08 by PaddleOCR, see below.
- The Composer place in the name has the composer only, also when the page shows an arranger: the name stays short, and it sorts by composer. When the page has no composer, the artist or the arranger takes the place (2026-12-08, #102).
- The formats are Composer - Title - Part (the default, as the hint of Rename already shows), Title - Part and Title (Composer) - Part. Settings has them in their own card under Language, each shown with an example name, because a name format is not about reading (2026-12-08, #103).
- Rename suggests a name only for a part without a name of my own; a name I chose stays as it is. A Drive part that is not on the device downloads first, as when I open it, and the field fills when the first page is read, unless I typed first. Without a title on the page, the cleaned file name stays. Without a part, the part comes from the last piece of the file name if it names an instrument (2026-12-08, #104).
- The OCR for scans is PaddleOCR (PP-OCR mobile models, Apache-2.0) on ONNX Runtime (`onnxruntime-android`, Microsoft, Maven Central), not Tesseract. On the first page of four scanned parts from rehearsals, Tesseract missed two of the four titles and joined the columns of the header into one line. PaddleOCR found every title and gives each name its own line, with its height, as the parser needs. Tesseract4Android is only on JitPack. The cost is a larger APK (about 16 MB of models and the runtime, we thought; measured, see below) and more code of our own: the preparation of the image and the decoding. It still runs only on the device, only when I open Rename, and without the network (2026-12-08, #105).
- The APK has the native code of ONNX Runtime for `arm64-v8a` only: every device from API 34 up that Volti is for, and the emulators on an ARM Mac, are 64-bit ARM. The OCR runs in the isolated process of `PdfRenderService`, under its watchdog, so a crash or a hang in native code stops that process only, and its memory goes when Rename is done. It reads only the top of the drawn first page; the PDF itself never changes (2026-12-08, #105).
- Measured on the minified build: the APK grows from 6.6 MB to 55 MB (about 28 MB to download). The native library of ONNX Runtime is 36 MB, and the two models are 12 MB. An emulator reads the top of a scanned page in about 0.3 s, the first load of the models included; the renderer process grows by about 160 MB, inside the watchdog's 300 MB. ONNX Runtime's own telemetry (a content provider that starts with the app, and the `ACCESS_NETWORK_STATE` permission) is removed in the manifest and switched off in code. (The permission came back for #122, see M23. The telemetry stays off.) Accepted for now; #106 tries a smaller runtime before milestone 20 (2026-12-08, #105).

## Swipes in the reader (2026-12-08)

- A tap turns by the half where I tap, also when it slides less than 48 dp. A longer swipe turns only when it is mostly sideways, by its direction: to the left is the next page, to the right the previous page. A swipe down or up does not turn, and nor does a swipe that starts in the system gesture insets: there it shows the bars or goes Back. Before, every lift turned by where the finger lifted, so a swipe down for the status bar turned the page (#108).

## A diagnostic log on the device (2026-12-08)

- #5 (marks show only after Annotate) happens at rehearsals and not here, and the tablet's logcat forgets within hours. So Volti writes its warnings, its errors and a trace of annotating to `volti.log`: Annotate on and off, each stroke's start (pen or finger, page) and lift, when ink hands it over, when a page draws another number of strokes, and when ink's view comes and goes. Each line has the time to the millisecond.
- Pulled with adb only; no button in Settings and no share. The file is in Volti's folder in `Android/data`, so it works also on the minified build, which is not debuggable: `adb pull /sdcard/Android/data/<application id>/files/volti.log`. Two files of at most 512 KB, written on one thread of its own. No permission, nothing leaves the device.

## Out of scope

- IMSLP catalogue browsing.
- On-device optical music recognition.
- Remembering the page per score (2026-11-25, milestone 2).
- Layers of marks: musicians don't use them (MobileSheets forum, 2025).
- One tablet turning pages for the band's other tablets.
- One file as a piece instead of a part (2026-11-30).

## One notation for the part in Rename (2026-12-09)

- Rename's suggestion writes the part as key, instrument, part numbers: "F Horn 1", "B♭ Clarinet 2", "E♭ Alto Saxophone", "Trumpet 1/2". The instrument is in Volti's language, whatever the page says ("F Hoorn 1", "E♭ Altsaxofoon" in Dutch). A flat has its sign. An instrument without a key on the page gets none. (#111)
- The part stays as written when the notation cannot say all of it: no instrument, percussion (Timpani are not Drums), a doubling ("Flute 1 & Piccolo"), a voice away from the instrument ("Trombone 3 (Bass)"), two keys ("Horn in F/Eb"), a key that the rules do not read (Clarinet in A, Horn in E), or another word ("Horn 1 solo"). A wrong rewrite would mislead me more than the page's own words. Many parts in a row are a range: "Horn 1-8".
- Known risk: a stray letter that OCR reads after the number ("Horn 1 (c)") becomes a key. It cannot be told apart from "Hoorn 1 (F)".
- Under the field, Rename says where the name comes from: "From the first page", "From the file name", or "Read from the scan: check it". The scan line is the ochre label of "Changed", because OCR can read a wrong letter and red is for errors only. The line describes the field, not the read: when the part word comes from the file name, it still says "From the first page", and a read that failed or took too long says "From the file name". The line goes when I type. (#112)

## How Rename reads a scan (2026-12-11)

- Measured first: `scripts/ocr-bench.sh` on 31 scanned first pages of the musician's own parts, which stay on the Mac (#113). The OCR read nearly every title; the parser lost them. Stamps of the library, of the orchestra and of a scan app ("KOPIEREN VERBODEN", "Musidesk") were as large as the title or larger, and became the title or the composer.
- The parser drops lines with known stamp words. The title is the largest line in the middle of the top that is not a part and has a word in it; a title at the side counts only on an engraved PDF. On a scan, a single word in capitals at the right is a place on a stamp, not a composer, and a full name comes first. A flat that OCR read as "$" is a flat. The fields that the parser found right went from 83 to 103 of 124.
- What is left is mostly the OCR (a title that it did not read, a wrong letter) and typing errors in the expected names. Engraved PDFs keep their rules where a scan's rule would cost them: "MOZART" is still a composer there.
- Rename learns, on the device only, from the names I save for scans (#114, #115). Only the title and the composer teach. A title that I replace with something else was the wrong line, such as a stamp: Rename leaves that line out from then on. A title or a composer that I change a little ("J0HN SM1TH" to "John Smith") is a correction, made on the next scan that has the same line; when I type back what OCR read, the correction goes. A field that I make shorter or longer ("Bizet" for "Georges Bizet"), a piece that I remove, and the part teach nothing: that is how I want this one name, and a part number is right for one part only. It learns only when I save in Rename, so there is no background work. Settings shows what it learned, and I can forget each item. It is in DataStore and in the backup, because I decided it.
- Not by how often a line repeats. On 20 pieces of my own, a line on three or more pieces was a stamp, but also a composer of three of them and a part ("F Horn 1"). Volti would have left that composer out of every name without a word (2026-12-11).
- No shared model that is trained online. It would send scans, or the names and stamps on them, to a server, and Volti uses the network only for Google Drive. It needs a server to run, and the OCR model already reads nearly every title: most misses were the parser. The rules ship in the app instead, and the milestone "Later: shared learning" keeps the idea (2026-12-11).

## Settings in sections (2026-12-11)

- Settings is a list of five sections: Reading, Appearance, Ensembles, Learning and Backup. One long page had grown to hold the reader, the names, every ensemble, two lists of what Volti learned and the backup, so I scrolled past most of it to find one switch.
- A list and a page, not tabs. It is the pattern of the settings of Android, so I know it. Five tabs do not fit a phone. In a wide window the list stays beside the page, the second exception to one pane in android.md. No new library: the width class comes from `LocalWindowInfo`, as for the setlists (#116).

## M23: settings and a toolbar my way (2026-12-11)

- The musician asked for more settings and a toolbar to change. The steps: a score in white on black (#117), the place of the annotation toolbar (#118), its tools shown, hidden and in my order (#119), my own pen colours and favourite symbols (#120), page turns that a stray tap does not make (#121), and downloads only on Wi-Fi (#122). The inverted score comes first: on a dark stage it matters most.
- The tools get an order of my own, not only show and hide, because the musician asked for it. Up and down buttons in Settings, not drag and drop: I set it once, and buttons work with TalkBack and a keyboard. (TalkBack is no longer a reason: see No work only for TalkBack, 2026-12-21. The keyboard still is.)
- Colours and symbols come from Volti's named sets, not a colour picker (ux-laws.md, Hick's law).
- Not a setting for how often Volti syncs: it syncs only when I open or pull the library, never in the background (plan.md, battery). Not a brightness or a font size: they follow the system (android.md, Settings).
- White on black (#117) is a switch in Reading, apart from the dark theme of the system: a dark app does not always want black paper. The notes are Volti's cream on its ink, one fixed tint: the musician chose it from previews of white, warm white, cream, light yellow and amber on one of their own scans. Only the lightness turns around, in a shader on the GPU over the pages and the marks: a red mark stays red, lighter, and the highlighter goes dim. The renderer and the bitmaps do not change.
- Measured 2026-12-11 on the tablet, minified build, a two-page score, 16 turns a run at the pace I read (`dumpsys gfxinfo`, one frame a turn), five runs each: off, frames 19–21 ms at the 50th percentile and 23–28 ms at the 90th; on, 23–26 ms and 26–32 ms. The shader costs about 4 ms a frame. Every turn is still one frame, with no blank frame.
- The toolbar for marks (#118) can be at the bottom, the left or the right, in a new section Marks (Aantekeningen) in Settings. Not at the top: the back and annotate buttons are there, and on a phone the camera. At a side it is a column along the edge, and the choices of colour and symbol open beside it, towards the music. The side is a side of the screen: when I turn the tablet, the toolbar stays at the left or the right. The setting goes into the backup.
- The tools of the toolbar (#119) are a list in Settings > Marks: a switch and an up and a down button for each tool, and a button for the standard toolbar. Every tool can be hidden, also the pen, because the musician asked for it. Done cannot: it is the way out, and it is always last. Without the pen, annotating starts with the first tool that I kept, and a second tap on a tool keeps it, in place of going back to the pen. Symbols as the first tool starts with the symbol that I stamped last, and a tap on Symbols opens and closes the choice. Without the pen there is no choice of colour (the colours open from the pen): the symbols and texts keep the colour that I chose last. They are stored as one text with my order and a minus for a hidden tool, so a tool that a newer Volti adds shows at the end and a tool that this Volti does not know is left out.
- The pen colours and the symbols (#120) are chips in Settings > Marks, from Volti's own colours and symbols (no colour picker). A tap shows or hides one. A drag of the handle of a chip puts it in another place, because the musician asked for drag and drop here. TalkBack moves a chip with the actions Move earlier and Move later. (Replaced: see No work only for TalkBack, 2026-12-21.) The jump is one of the symbols. At least one colour and one symbol stay: the last one does not go off. To have no symbols at all, I hide the Symbols button (#119). When I hide the colour of the pen, the pen takes the first colour that I keep. A mark in a hidden colour keeps its colour, because a mark stores it as ARGB.
- Where a tap turns the page (#121) is a choice in Settings > Reading: anywhere on a half (as before, the standard), only in a strip of 120 dp (about 2 cm) at each side, or no tap. A strip in dp, not a share of the width: with two pages side by side, a fifth of the width would be 40% of a page, on the notes. On a narrow phone the strip is a quarter of the width at most. A swipe and the pedal always turn, so that I can turn without a pedal too. The reader shows no marks for the strips: nothing on top of the music. Annotate keeps its own touches.
- Downloads only on Wi-Fi (#122) is a switch in Settings > Ensembles, off as standard. It needs the permission `ACCESS_NETWORK_STATE`, a normal permission that Android gives without a question. Volti uses it only to know if the network is metered (mobile data, or the hotspot of a phone): that is what Android itself uses for large downloads. The manifest removed it before, because ONNX Runtime asks for it only for its telemetry; that telemetry stays off in code. On a metered network the list still syncs, and the parts wait: the sync line says how many. A part that I open says that it waits for Wi-Fi. A second tap downloads that one part on mobile data, so nothing large goes over mobile data without a tap. A setlist skips a piece that waits, and says why. When the network that Volti uses stops costing data and reaches the internet (not a Wi-Fi with a login page), the sync of the ensembles that I see starts again. While I read, or while Volti is not on the screen, the next sync does it, also if one ran a moment ago. The same when I turn the switch off. Android does not start Volti for this: no background work. A sync checks before each part, so when I leave the Wi-Fi of the hall, the rest waits.

## M24: find a piece at a glance and switch to another in the reader (2026-12-11)

- The musician asked for three things: names of parts that start at the left, the title of the piece as the large text with the composer or arranger and the instrument under it, and a list in the reader to go to another piece. The steps: #125, #126 and #127. M24 comes after M23.
- Volti keeps the title, composer, arranger and instrument of a part apart (#126), not only one name. Only then the arranger can show, and a name that I typed in my own way does not break into wrong pieces when the list draws it. A name from before, and a file name, is split by the name format each time the list shows it, and is not stored in pieces until I rename the part. A name that does not fit stays whole as the title. Rename has four fields, and only the title must have text. Volti also keeps the name on one line, made by the name format, so search, the order of the list and the setlist find a part as before. Under the title is one line: `Bizet · arr. Smith · Hoorn 1`. The line on one line has no arranger when there is a composer, so search also looks in the arranger. Rename does not save while the title is empty: "Use the file name" is the way back.
- The list in the reader (#127) holds only my parts in the ensemble, not every PDF: an ensemble can have hundreds of parts for other instruments. From a setlist it holds the pieces of the setlist, in their order. It opens from the title at the top, next to Back. The title is faint, as Back is: Back does not hide in stage mode either, so the title stays too, but it hides while I annotate. A part from "My parts" lists my parts in its own ensemble. The piece that I choose takes the place of the open one, so Back goes to the list, as after the next piece of a setlist. A part that is not here downloads from the list, with the same rules as in the list of parts (Wi-Fi only, a second tap). When I close the list, a download that has not ended does not open its piece later, in the middle of my playing. The list holds the same parts as the list of my parts, also one that was removed from Drive. Without another part to go to, the title has no arrow and no tap. The pedal turns the page also while the list is open, and closes it.
- The cloud of a part that is not here (#125) is a small icon in the line of its name, as large as the text, not a column of its own. The names of the parts that are here start at the left edge. Only the first line of a name with a cloud moves; a second line starts at the left again. A part that is not here stays faded too, so it does not show by the cloud alone.

## No work only for TalkBack (2026-12-21)

- Volti does no work only for TalkBack, because the musician asked for it. A blind musician reads braille music or plays from memory: both hands are on the instrument, and a PDF on a screen is of no use to them, with or without TalkBack. About 300,000 people in the Netherlands have a visual impairment. Of them, about 76,000 are blind (Dedicon, World Braille Day 2025). The low-vision musician is the larger group, and the one who reads from a tablet. For them Volti keeps text in sp, contrast, touch targets and white on black.
- Labels on controls stay, and so does a second route for each gesture: the instrumented tests find controls by them, the toolbar shows them on a long press, and a keyboard, Switch Access and Voice Access use them too. They cost almost nothing.
- This replaces TalkBack as a reason in the entries on the annotation toolbar (After the rehearsal, 2026-12-01) and on the order of the tools (#119), and the TalkBack actions of the chips (#120). The chips of Settings > Marks lose Move earlier, Move later and their position. The custom actions that are already in the reader, the setlists and the toolbar settings stay until a change touches them; then they go.

## The name of a part at the largest font (2026-12-22)

- On a narrow list at a large font, the "Your part" chip of a part shows only its check: filled when the part is mine, an outline when not (#133). The musician chose this over chips in a line under the name. With the words, the chips took nearly all the room of the name, and the title showed one letter. The chip keeps "Your part" as its label.
- The limit is the room of the list, not the font scale alone: the chip shows its words when the list is 300 dp or wider at font scale 1. So a phone (a list of about 336 dp) shows only the check from font scale 1.15, and a tablet shows the words also at the largest font. With only the check, the title of a part can take three lines in place of two: a title of two words next to "Changed" needs them at font scale 2.0.
- Accepted: an outline with a check is "not mine", so the check alone does not say it; filled or outlined does. And the empty list of my parts still says "tap “Your part”", while a large font on a phone shows only the check there.

## The time and the battery in the reader (2026-12-22)

- On stage the system bars are hidden, so the musician does not see the time or the battery. The reader shows them small and faint, centred under the row of Back and the title, for example "14:05 · 82%", in the 12 or 24 hour format of the system (#107). The musician chose the top centre. Under the row, and not in it, because in a narrow window the title reaches the centre.
- It is on by default, with a switch in Settings > Reading. The switch is in the backup. TalkBack reads it as text, as it reads any text; no work for it (2026-12-21).
- A device that gives no battery value shows only the time.
- No new permission and no background work: the reader reads the time and the battery again at each full minute, only while it shows. The battery is the capacity that `BatteryManager` gives, not a receiver for each change.
- The place under the row of Back and the title is replaced: see "The time and the battery at the very top" (2026-12-30).

## The capitals of a name from a scan (2026-12-22)

- OCR keeps the capitals of the print, and many prints have the title or the composer in capitals. Rename gives a title and a name read from a scan the capitals of a title: "DANSE MACABRE" becomes "Danse Macabre", "LUDWIG VAN BEETHOVEN" becomes "Ludwig van Beethoven" (#113). Short words (de, van, the, of, des, von…) are in lower case except as the first word. Roman numerals up to 39 and catalogue letters (BWV, KV) stay in capitals.
- Only a line that OCR read all in capitals or all in lower case changes. A line in mixed case stays as the print has it, because there the capitals are usually right: "McCartney". The musician chose this over a change of each line.
- When I change only the capitals of what Rename shows ("John Mccartney" to "John McCartney"), Rename learns it as a correction, as it learns a misread letter. A line that I type all in capitals or all in lower case teaches nothing, because Rename shows it with the capitals of a title anyway.
- Accepted: "JOHN MCCARTNEY" in capitals becomes "John Mccartney" until I correct it once. The part (the instrument) and the artist keep what OCR read, because a band often has its name in capitals ("ABBA"). The text of a PDF that is not a scan keeps its capitals.

## A stamp over the composer on a scan (2026-12-22)

- The stamp of the orchestra that bought a part can cover the composer or the arranger, and then OCR reads the stamp in the name (#113). Before OCR reads the top of a scan, Volti makes coloured ink white: a pixel whose red, green and blue differ by more than 60 of 255. The print is black, and a stamp is often red, blue or green. Black under the stamp stays black.
- OCR can find a name and the stamp just under it as one block of two lines, and then it reads neither. When OCR is not sure of a block that is less wide than 8 times its height, it cuts the block at the row with the least ink in its middle third, and reads each half.
- Measured on the musician's 31 scans (`scripts/ocr-bench.sh`): 103 of 124 fields exact before, 107 after, and no scan worse. A threshold from 35 to 60 gives the same score. A threshold of 90 is worse.
- Not done: a grey stamp that touches the black print. Making light grey white fixed one scan and made three others worse. Accepted: text printed in colour is not there for OCR. Then Rename shows the file name, as for a part that OCR cannot read.

## The part of a flexible band (2026-12-22)

- Music for a flexible band says the number of the part ("PART 2 Bb"). The line under it lists the instruments that can play it (#113). Rename takes a short line "Part", "Partie" or "Stimme" with a number at the side of the page as the part. This line comes before a line that names an instrument. A "Part I" in the middle, under the title, is a part of the work and does not count.
- OCR reads the 1 of "PART 1" as a small i or l. Rename makes it a 1.
- Measured with `scripts/ocr-bench.sh --parse` on the musician's scans: 114 of 124 fields exact before, 116 after, no scan worse.

## A lifted stroke that ink does not hand over (2026-12-30)

- On the reference tablet in portrait, ink can keep a lifted stroke until something draws the screen again (#5). Then the mark is not there. Volti draws ink's view again when the pen lifts.
- When ink still has the stroke 1 s after the pen lifts, and I do not write another stroke, Volti saves the stroke itself. Then the stroke is not only in memory.
- There is no automated test: the fault shows only on that tablet.

## No Save button for an ensemble (2026-12-30)

- The name and the instrument of an ensemble save when I leave the field, leave Settings or go to another app. There is no Save button: it said that nothing was saved before a tap, and that was not true (#141). An emptied field gets its old text back.

## The time and the battery at the very top (2026-12-30)

- The line under the row of Back and the title showed in the music. The musician wants it at the very top of the screen, still centred, with a margin of 4 dp. A cutout or a status bar that shows moves it down.
- Accepted: at a large font, or without a top inset, the line and the row can overlap, and a long title in a narrow window then covers part of the line.

## A tap beside a name dialogue (2026-12-30)

- A tap outside does not close a dialogue after the musician changed something in it (#142): Rename and the name of a setlist (typed text), Add pieces (ticks and search) and the suggested parts (unticked parts). On a music stand such a tap happens easily, and it threw the change away. Before a change, a tap outside closes the dialogue, as before.
- Back and Cancel still close it, with no question (android.md: Back never asks "are you sure?"). What is in a dialogue and not yet saved is not yet the work that quality.md keeps: Back may discard it.

## M19: the system-by-system view (2026-12-30)

The answers to the questions at the start of the milestone:

- The view solves two things: the notes are too small, and a page turn comes at a bad moment. It shows fewer lines of music at a time, larger, across the width of the screen, and it moves on by lines. In a part for one instrument, a system is one staff with what is written around it.
- It works in landscape and in portrait.
- One press of the pedal shows the next screenful. The last line of the screen before is at the top again, so the musician keeps the place. Not one line per press (many presses), and not half a screen. The change is instant, with no scrolling movement (android.md).
- Volti finds the lines on the device, and the musician can correct them. Not without a correction (a scan can be poor), and not only by hand (work for each new piece).
- A page where Volti finds no lines shows whole, as without the view.
- A button in the reader, next to Annotate, turns the view on and off. Volti remembers it for each part. Not a setting under Reading for all parts: some parts have small notes and others do not.
- DataStore keeps which parts show in the view. It is not in the backup, as the other reader settings. After a restore, the musician turns the view on again.
- Until [#145](https://github.com/ImreBoersma/Volti/issues/145), the view shows no marks and no `Annotate`. Until [#146](https://github.com/ImreBoersma/Volti/issues/146), a turn in the view does not follow a jump. The view does not use half-page turns or two pages: it already moves on by part of a page.

Marks in the view ([#145](https://github.com/ImreBoersma/Volti/issues/145)):

- Two fingers zoom in when I annotate, as on a page. Not without zoom: a note head in a line is still small for a pen.
- The toolbar can cover the lowest line. The lines do not move when annotation starts. To reach that line, the musician turns a screenful (the line comes back at the top) or puts the toolbar at a side.
- A mark outside every line shows too. The first line of a page stretches up, and the last one down, to hold the marks there. It can then show smaller. The lines do not change while the musician annotates, only at `Done`.
- A stroke or symbol in the view stays on the lines of its page: it stops at the edge of the first and the last line on screen. Else it can land where I do not see it, or below the music of the page before.

Jumps in the view ([#146](https://github.com/ImreBoersma/Volti/issues/146)):

- A screen ends at a line with a jump that the next turn takes, with empty space below it. The next screen starts at the target line. Not a full screen: the musician then reads past the jump.
- A jump to another line of the same page counts too: the view can show it. A jump is taken once, as on a page, and Back right after it returns.

Correcting the lines ([#147](https://github.com/ImreBoersma/Volti/issues/147), 2026-12-30):

- On the whole page, not in the line view: I see each border between its staves, also one that is off screen there. The page shows without the crop.
- A button of its own next to `Annotate`, only in the line view.
- Drag a border to move it, tap the page to add one, tap the cross to remove it. `Find the lines again` drops my borders for that page.
- A border holds for one version of the file (its md5). A new version shows the lines as Volti finds them, because a new scan lies elsewhere. The rows of the old version stay and are only ignored, so the borders come back when the file goes back to that version.

## Marks while I correct the lines (#148, 2026-12-31)

The page where I correct the lines shows my marks, so that I can put a border where it cuts none. They are only to look at: the pen writes nothing there, and a tap still adds a border.
