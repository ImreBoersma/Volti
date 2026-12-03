# Volti: plan

A sheet music reader for Android tablets. Offline, fast, low battery use.

This file holds the priorities and the way of working. What was decided and why is in [docs/decisions.md](docs/decisions.md). Milestones, their steps, bugs, feedback and tablet checks are on GitHub: [milestones](https://github.com/ImreBoersma/Volti/milestones), [issues](https://github.com/ImreBoersma/Volti/issues).

## Priorities

**Security.** PDFs are untrusted files parsed by native code. That is the one real attack surface. Everything else is about keeping the app's reach small:

- No network permission. Changed 2026-11-25 for milestone 3 (scores from Google Drive): network only to Google's Drive endpoints, only to download, only while the app is open. The reader never needs the network: scores are always read from the device.
- No storage permission. Access only to the one folder granted through the system picker.
- The platform `PdfRenderer`, not a bundled PDF parser that needs patching by hand.
- No backup of app data. My marks, the one thing on the tablet that can't be downloaded again, go into a file I save myself (milestone 13), never into Android's automatic backup.

**Speed.** Two targets, measured on a release build on the tablet:

- A page turn shows a bitmap that is already rendered. No blank frame.
- Cold start to the library in under one second. Last measured 2026-11-29: library fully drawn in 225-253 ms ([decisions.md](docs/decisions.md), milestone 12).

**Battery.** A page that is not changing costs zero CPU. No animations, no background work. Milestone 3's sync runs only when the library is opened or pulled, never in the background.

## Way of working

### Milestones

A milestone is a GitHub milestone: `Mn: what it gives the musician`, its description saying what it is for and its "Done when", one check on the tablet that shows it works. Ideas not planned yet are milestones named `Later: …`, without a number; one is numbered when it is next.

1. **Start:** questions to the musician on what is still open (memory: questions at the start of each step). The answers go into [decisions.md](docs/decisions.md) under the milestone, with the date and the reason.
2. **Steps:** an issue per step, in the milestone, saying what it does for the musician and how it is checked. A step small enough for one commit.
3. **Done:** when every step's issue is closed, the description gets what was built, and the milestone is closed. Its "Done when" becomes an issue labelled `tablet check`, in the milestone, closed when the musician has checked it on the tablet; it doesn't hold the milestone back.

### Per step

1. Claude writes the code, and checks it on the emulator (since 2026-11-27; the tablet or the phone when asked).
2. Claude writes tests for the step's logic and runs them on the emulator. Unit tests for pure logic, instrumented tests for anything touching Android (DataStore, ContentResolver, `PdfRenderer`). No tests that drive the system folder picker. A bug fix comes with a test that failed before it. See [testing.md](docs/guidelines/testing.md).
3. A separate agent reviews the change and names the most serious issues, without rewrites. It also checks that the tests cover the step and its milestone's "Done when".
4. Claude fixes every issue the review finds, without asking first (since 2026-11-25), and reports what was fixed and how.
5. A decision made while building (from the review, from the musician) goes into [decisions.md](docs/decisions.md).
6. Commit and push to `main`, the commit line ending with `(closes #n)` for the step's issue; the pre-push hook runs CI on the Mac first.
7. Wait for GitHub Actions on that commit. The step is done when its `check` job passes and the push passed the pre-push hook, which runs the instrumented tests; when either fails, find out why, fix it and push again (since 2026-11-28; the instrumented tests left CI on 2026-12-01).

### Bugs and feedback

- **A bug** is an issue labelled `bug` and a severity: `data loss` (something I made is gone), `wrong` (the app does or says the wrong thing), `gap` (a missing test or check, nothing broken yet). It says where it was seen (device, Android version, build), what happens, how to reproduce it, where in the code, and a fix direction once known. Worst first: data loss before anything else.
- **A bug is reproduced before it is fixed**: on a device, or in a test that fails. Its fix is a step like any other, closing the issue; the line it caused under a guideline's "Not yet following this" goes with it.
- **Feedback** from a rehearsal or a concert is an issue per point, labelled `feedback`, as the musician said it. When it is taken up it goes into a milestone (or becomes a step of the current one), and what was decided into decisions.md; when it isn't, the issue is closed with why.
- **Only the tablet can show it**: label `tablet check`, with what to do and what should happen.
- **Public**: the repository and its issues are public. No orchestra, people, concert or part names; describe a score generically ("a part with a D.S. three pages back"). No logs with file names or accounts (messages.md).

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
