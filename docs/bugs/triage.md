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

## 2. Ink's live layer crashed the renderer on an x86_64 software-rendered emulator

- **Severity:** gap
- **Status:** seen six times on GitHub's API 34 x86_64 emulator (2026-11-30 and 2026-12-01, most runs that day), never on the Pixel emulators, the API 34 arm64 one before every push, or the tablet. CI no longer runs the instrumented tests since 2026-12-01 (`plan.md`), so this no longer fails a run.
- **Where:** `AnnotationInputTest` only, about when a stroke finishes and ink hands it from its live layer (`InProgressStrokesView`, front-buffered; ink 1.0.0, graphics-core 1.0.4) to the page.
- **What happens:** the app's RenderThread dies with SIGSEGV in `libhwui` (`DrawFrameTask::run()+78`, fault address `0x5c20`). Nothing of Volti's is on the stack. Not tied to the screen closing (it crashed mid-test too), and not to the emulator's GPU mode (`-gpu guest` crashed the same).
- **To reproduce:** only on an x86_64 emulator with software rendering, which a Mac with Apple silicon can't run. Not on the arm64 emulator: 12 runs of `AnnotationInputTest` and 70 strokes followed at once by leaving the reader or closing the activity crashed nothing.
- **Fix direction:** on the tablet, together with 1: write many short strokes quickly with the S Pen and with a finger, and leave the reader right after one. If it crashes there, try `InProgressStrokesView.useHighLatencyRenderHelper = true` (no front buffer, some pen latency), which may fix 1 as well.
- **Found in:** CI

## 3. Placing a symbol with a finger lands it off sideways on an Android 17 tablet emulator

- **Severity:** gap
- **Status:** reproduced on the Pixel Tablet emulator (Android 17), every run; passes on the API 34 tablet emulator (the pre-push hook's and CI's)
- **Where:** `AnnotationInputTest.aSymbolFollowsTheTouchAndLandsAboveAFinger`, from commit 8960a2b (symbols dragged into place)
- **What happens:** the pen's symbol and the finger's should land at the same x, where each lifted; the finger's lands about 26 page units to the side.
- **To reproduce:** `ANDROID_SERIAL=<an Android 17 tablet emulator> ./gradlew connectedDebugAndroidTest -Pvolti.testBuildType=debug -Pandroid.testInstrumentationRunnerArguments.class=nl.imreboersma.volti.annotate.AnnotationInputTest#aSymbolFollowsTheTouchAndLandsAboveAFinger`
- **Fix direction:** log the positions the finger's last move and its lift carry on Android 17; resampled moves may differ from the lift there.
- **Found in:** testing on the emulator, 2026-12-01
