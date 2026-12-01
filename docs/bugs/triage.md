# Bug triage

Bugs and gaps that are known but not fixed yet, worst first. A bug is reproduced (on the tablet, or in a test that fails) before it is fixed. Once fixed, the entry goes, and so does its line under "Not yet following this" in the guideline it came from.

Severity: **data loss** (something I made is gone), **wrong** (the app does or says the wrong thing), **gap** (a missing test or check, nothing broken yet).

## 1. On the tablet, marks show only after leaving annotation mode

- **Severity:** wrong
- **Status:** seen 2026-11-30 at a rehearsal on the Galaxy Tab S7 FE (Android 14) with the S Pen; not reproduced on the Pixel Tablet emulator, the Pixel 10 Pro XL emulator or a Fairphone 6 (2026-12-01): there a stroke shows while it is drawn and stays after lifting
- **Where:** `InkInput` in `annotate/AnnotationOverlay.kt`: ink's `InProgressStrokesView` draws a stroke live (front-buffered on real hardware), finished strokes go to the page's `Canvas`
- **What happens:** while annotating, nothing I write shows; when I tap Done, all of it appears.
- **To reproduce:** on the tablet: open a part, Annotate, write with the S Pen and with a finger; watch whether the line follows, and whether it stays after lifting.
- **Fix direction:** reproduce on the tablet first, with a screen recording and `adb logcat` while writing. Suspects: the live layer not shown on Samsung's Android 14 (`InProgressStrokesView`'s front buffer), or the page's `Canvas` not redrawn until Done changes the zoom.
- **Found in:** a rehearsal

## 2. An import on a full device says "not enough space" once per PDF

- **Severity:** wrong
- **Status:** seen 2026-11-30 on the Pixel 10 Pro XL emulator, release build
- **Where:** `notImportedText` in `ui/SyncStatus.kt`, one sentence per rejected PDF; the import goes on trying every PDF after the first `Rejection.NoSpace`
- **What happens:** importing a folder of 53 PDFs with 453 MB free shows 53 red lines, each "… wasn't imported: there isn't enough space on this phone." The screen fills with the same sentence; one would do.
- **To reproduce:** an emulator with less than 500 MB free; an ensemble with Imported files only; Import, A folder, `Download/Testdata/Harmonie Testorkest` (test set from `docs/comparison.md`).
- **Fix direction:** stop at the first `NoSpace` and say it once, with how many PDFs weren't imported (a plural); other rejections stay per PDF, since each names its own file. A unit test on the text for many `NoSpace` rejections.
- **Found in:** the comparison with MobileSheets and IMSLP

## 3. A device with less than 500 MB free can't import even a small PDF

- **Severity:** gap
- **Status:** seen 2026-11-30 on the same emulator; works as `quality.md` says, so changing it is a decision
- **Where:** `KEEP_FREE_BYTES` in `drive/LocalCopy.kt`, checked as size + 500 MB before every copy (line 126) and after it (line 141); the rule is in `docs/guidelines/quality.md`, "One gate for every PDF that comes in"
- **What happens:** with 453 MB free, a 17 kB PDF is refused. MobileSheets and IMSLP imported the same files on the same emulator. On a tablet with a full photo library this reads as Volti being broken.
- **To reproduce:** as in 2.
- **Fix direction:** decide on a smaller margin (for instance 100 MB, or a share of the device's storage) on top of the file's size; update `quality.md` and `plan.md` with it.
- **Found in:** the comparison with MobileSheets and IMSLP

## 4. The CI emulator's renderer can crash in an annotation test

- **Severity:** gap
- **Status:** seen once, 2026-11-30 (run 46397959043, first attempt); the re-run passed
- **Where:** `AnnotationInputTest.aHandRestingWhileThePenWritesMovesNothing`, on GitHub's API 34 x86_64 emulator with software rendering
- **What happens:** the app's RenderThread dies with SIGSEGV in `libhwui` (`DrawFrameTask::run`), the platform's own renderer, while the test injects pen and finger events; the instrumented job fails. Nothing of Volti's is on the stack, and it never happened on the Pixel emulator or the tablet.
- **To reproduce:** not yet; it ran green before and after.
- **Fix direction:** if it comes back, keep the tombstone from the report artefact and try another software GPU mode for the CI emulator in `ci.yml` (`-gpu guest` instead of the runner's default); until then, re-run the failed job once, and look into it if the re-run fails too.
- **Found in:** CI

## 2. Placing a symbol with a finger lands it off sideways on an Android 17 tablet emulator

- **Severity:** gap
- **Status:** reproduced on the Pixel Tablet emulator (Android 17), every run; passes on the API 34 tablet emulator (the pre-push hook's and CI's)
- **Where:** `AnnotationInputTest.aSymbolFollowsTheTouchAndLandsAboveAFinger`, from commit 8960a2b (symbols dragged into place)
- **What happens:** the pen's symbol and the finger's should land at the same x, where each lifted; the finger's lands about 26 page units to the side.
- **To reproduce:** `ANDROID_SERIAL=<an Android 17 tablet emulator> ./gradlew connectedDebugAndroidTest -Pvolti.testBuildType=debug -Pandroid.testInstrumentationRunnerArguments.class=nl.imreboersma.volti.annotate.AnnotationInputTest#aSymbolFollowsTheTouchAndLandsAboveAFinger`
- **Fix direction:** log the positions the finger's last move and its lift carry on Android 17; resampled moves may differ from the lift there.
- **Found in:** testing on the emulator, 2026-12-01
