# Bug triage

Bugs and gaps that are known but not fixed yet, worst first. A bug is reproduced (on the tablet, or in a test that fails) before it is fixed. Once fixed, the entry goes, and so does its line under "Not yet following this" in the guideline it came from.

Severity: **data loss** (something I made is gone), **wrong** (the app does or says the wrong thing), **gap** (a missing test or check, nothing broken yet).

## 1. The CI emulator's renderer can crash in an annotation test

- **Severity:** gap
- **Status:** seen once, 2026-11-30 (run 46397959043, first attempt); the re-run passed
- **Where:** `AnnotationInputTest.aHandRestingWhileThePenWritesMovesNothing`, on GitHub's API 34 x86_64 emulator with software rendering
- **What happens:** the app's RenderThread dies with SIGSEGV in `libhwui` (`DrawFrameTask::run`), the platform's own renderer, while the test injects pen and finger events; the instrumented job fails. Nothing of Volti's is on the stack, and it never happened on the Pixel emulator or the tablet.
- **To reproduce:** not yet; it ran green before and after.
- **Fix direction:** if it comes back, keep the tombstone from the report artifact and try another software GPU mode for the CI emulator in `ci.yml` (`-gpu guest` instead of the runner's default); until then, re-run the failed job once, and look into it if the re-run fails too.
- **Found in:** CI
