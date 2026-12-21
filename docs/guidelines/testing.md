# Testing

This document tells what gets a test, where the test goes, and what you check by hand instead. The commands are in `CLAUDE.md`. The steps for each milestone are in `plan.md`, Way of working.

## Where a test goes

**Unit tests (`app/src/test`) for pure Kotlin.** Use them for these subjects:

- wording
- geometry
- parsing
- the copy check
- sorting
- colour contrast.

Do not use anything from Android in a unit test. Code that needs a `Context`, a `Bitmap` or a `ContentResolver` gets an instrumented test. Move pure logic out of a ViewModel or a screen, so that you can test it here (`syncProblemText`, `copyChecked`, `reconcile`).

**Instrumented tests (`app/src/androidTest`) for anything that touches Android.** Use them for these subjects:

- Room
- DataStore
- `ContentResolver`
- `PdfRenderer` in the `:pdf` process
- Compose input
- Back
- keys
- stage mode.

**Instrumented tests run against the minified build**, as before every push. So if R8 removes something that a release needs, a test notices it. When a test starts to use new app code, the test fails there with `NoSuchMethodError`. Then run `scripts/trace-test-references.sh`. Do not add a keep rule by hand. `-Pvolti.testBuildType=debug` is for a quicker run while you write a test. A run with it does not prove that the work is done.

**Never the system folder picker or Google's sign-in.** Tests start from the state after these screens. They use these inputs:

- a granted tree
- URIs that go directly to `Syncer.receive` (`ImportTest`)
- a Drive response as JSON (`DriveFilesTest`).

## What gets a test

**The logic of every step, and its "Done when"**, as far as you can automate it. The review checks that the tests cover it.

**Every bug fix, with a test that failed before the fix.** A new feature gets its tests in the same step, but not necessarily first. We decided this on 2026-12-03.

Write the test first. Run it, and see that it fails for the reason in the bug. Then fix the bug. A check by hand on a device is enough only when you truly cannot automate the test. Examples are:

- pen timing on the real screen
- a Bluetooth pedal
- how a page looks.

In that case, the commit or the issue of the bug says why.

**Every database version**, with a migration test from the exported schema of the previous version (see [data.md](data.md)).

**Every kind of hostile input** gets a file in the corpus (`androidTest/assets/hostile`). `make_hostile_pdfs.py` makes the file. Check in the file together with the script. The file goes through the real ViewModel and renderer (`HostileInputTest`). The test asserts the `Problem` that the file turns into.

**Every `Problem`, `DriveProblem` and `Rejection` has its wording tested** in one place (`SyncStatusTest`). If a new case has no words, the test fails there, not on stage.

## UI tests: behaviour, not looks

**A UI test does what a musician does**, and checks what the musician would notice:

- a page turn by tap, swipe, key, and pedal
- Back at every level
- a dialogue that the test confirms, and a dialogue that the test cancels
- a mark that the test draws, and that is still there after the test leaves the reader.

Find nodes as a user reads them, by text or content description. Never find them only by test tag. A test that finds a button by its label also checks the label.

**No screenshot tests.** Check layout, colours, and text that wraps on the emulator, in these conditions:

- at phone and tablet sizes
- in light and dark
- at font scale 2.0.

See [android.md](android.md). Golden images would need an update with every wording change, and milestone 10 changes most of them.

## Writing a test

**The name is a sentence of what the musician gets.** Examples are `offlineItSaysHowOldTheCopyIs` and `aPedalHeldDownTurnsOnce`. Do not use a name such as `testSync2`.

**Wait for a state, not a time.** Use `waitUntil`, `waitForIdle`, or a latch. Use `Thread.sleep` only in these two cases:

- The test is about time (the watchdog's timeout).
- The test shows that nothing more occurs (`aPedalHeldDownTurnsOnce`).

Add a comment or an assertion message that tells which case it is.

**Each test makes what it needs and leaves nothing behind.** It makes its own database in memory or in a temporary file, and its own folder in the cache. Tests run in any order, on any emulator or device from API 34 up.

**Fixtures are made by a script in the repository**, next to the files that the script made. A test can also make them, if it says how it made them (the ink strokes: `InkFixtureTest`). Then you can make a fixture again and read its intent. Do not add a PDF, ink, or schema file that comes from nowhere.

## Speed, by hand

The budgets are in `plan.md`, Priorities. Measure them by hand, not in a test. Only a real device counts, and CI has none.

**On a real device, release (minified) build, installed fresh**, at least five runs. Write down the range.

- Cold start: use `adb shell am start -W -S nl.imreboersma.volti/.MainActivity` for the first frame. Use the `Fully drawn` line in logcat (`ReportDrawnWhen` in `HomeScreen`) for the library with its list.
- A page turn: measure from the tap to the frame that shows the page. Measure at the pace at which I read, and in a burst. Write down how you measured it, next to the number.

**Recorded in [decisions.md](../decisions.md)**, under the milestone that the measurement belongs to. Write down these items:

- the date
- the device
- the build
- the ranges.

When a milestone changes startup or the reader, measure again. A number that goes over a budget is a bug (an issue with the label `bug`).

## OCR, by hand

`scripts/ocr-bench.sh <folder>` measures how well OCR reads scanned first pages (#113). The folder is outside the repository, because the scans and their names are the musician's own. It has the PDFs and `expected.tsv`: for each PDF, the composer, the title and the part as the page says them. The first run writes `expected.tsv` from what OCR reads; correct it by hand. The script prints each miss and a score. Keep a change to the OCR only when the score goes up and no scan gets worse: the script compares each run with the run before. `OcrBench` is skipped in every other run. Only the musician runs the script on real scans, because its output has the names on them.

## Not yet following this

- 17 instrumented tests (`RotationTest`, `SetlistTest`, `AnnotationInputTest`, `CheckDriveActionTest` and others) use the app's own database, `VoltiDatabase.get`, and remove only what they added.
- `TwoPagesTest`, `SetlistPlayTest`, `AnnotationInputTest` and other reader tests change the app's own reader settings (DataStore), and put them back in `@After`. A run that stops halfway leaves them changed on the device.
- The pre-push hook runs on an API 34 emulator with SDK extension 7, which has no PDF text. There, `PageTextTest.readsTheCreditsOfAnEngravedPart` is skipped. Run `PageTextTest` on an API 35 or later emulator when the text code changes.
