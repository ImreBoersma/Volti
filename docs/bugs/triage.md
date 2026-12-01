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

## 2. The CI emulator's renderer can crash in an annotation test

- **Severity:** gap
- **Status:** seen four times, each time in `DrawFrameTask::run()+78` (fault address `0x5c20`, once `0x5b58`): 2026-11-30 (run 46397959043); 2026-12-01 runs 46665881094, 46672697172 (with the emulator on `-gpu guest`, so the GPU mode isn't it) and 46674480927 (back on the default). Three of that day's five runs: no longer a rare flake
- **Where:** `AnnotationInputTest` (`aHandRestingWhileThePenWritesMovesNothing` twice, `aHandThatLandsAfterThePenAndLiftsLast` once), on GitHub's API 34 x86_64 emulator with software rendering; never in another test class
- **What happens:** the app's RenderThread dies with SIGSEGV in `libhwui` (`DrawFrameTask::run`), the platform's own renderer, 0.6 to 3 s after the test finished and its activity is pausing, right after a stroke was stored; the instrumented job fails. Nothing of Volti's is on the stack, and it never happened on the Pixel emulator or the tablet.
- **To reproduce:** not on this Mac (arm64): 12 runs of `AnnotationInputTest`, 40 strokes each followed at once by leaving the reader, and 30 each followed by closing the activity, crashed nothing. CI's x86_64 emulator can't run here.
- **Fix direction:** since 2026-12-01 `AnnotationInputTest` leaves the reader and lets ink settle before its activity closes. If CI stays green, that confirms the teardown race in ink's front-buffer renderer (ink 1.0.0, graphics-core 1.0.4) and leaves one question for the tablet: write a stroke, then press Home or Back at once, ten times; a crash there is a bug for musicians, to fix in `InkInput` (let the live layer finish before it is released). If CI still crashes, measure on a throwaway pull request whose CI runs only the annotation tests.
- **Found in:** CI

## 3. Placing a symbol with a finger lands it off sideways on an Android 17 tablet emulator

- **Severity:** gap
- **Status:** reproduced on the Pixel Tablet emulator (Android 17), every run; passes on the API 34 tablet emulator (the pre-push hook's and CI's)
- **Where:** `AnnotationInputTest.aSymbolFollowsTheTouchAndLandsAboveAFinger`, from commit 8960a2b (symbols dragged into place)
- **What happens:** the pen's symbol and the finger's should land at the same x, where each lifted; the finger's lands about 26 page units to the side.
- **To reproduce:** `ANDROID_SERIAL=<an Android 17 tablet emulator> ./gradlew connectedDebugAndroidTest -Pvolti.testBuildType=debug -Pandroid.testInstrumentationRunnerArguments.class=nl.imreboersma.volti.annotate.AnnotationInputTest#aSymbolFollowsTheTouchAndLandsAboveAFinger`
- **Fix direction:** log the positions the finger's last move and its lift carry on Android 17; resampled moves may differ from the lift there.
- **Found in:** testing on the emulator, 2026-12-01
