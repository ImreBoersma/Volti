# Volti: plan

Volti is a sheet music reader for Android tablets. It is offline and fast, and it uses little battery.

This file contains the priorities and the way of working. [docs/decisions.md](docs/decisions.md) records the decisions and the reasons for them. The milestones, their steps, the bugs and the feedback are on GitHub, in [milestones](https://github.com/ImreBoersma/Volti/milestones) and [issues](https://github.com/ImreBoersma/Volti/issues).

## Priorities

**Security.** PDFs are untrusted files, and native code parses them. That is the one real attack surface. The other rules keep the reach of the app small:

- No network permission. This rule changed on 2026-11-25 for milestone 3 (scores from Google Drive). Now the app uses the network only to Google's Drive endpoints, only to download, and only while the app is open. The reader never needs the network, because it always reads the scores from the device.
- No storage permission. I give access to only the one folder, through the system picker.
- The platform `PdfRenderer`, not a bundled PDF parser. A bundled parser needs patches by hand.
- No backup of app data. My marks are the one thing on the tablet that I cannot download again. They go into a file that I save myself (milestone 13), never into Android's automatic backup.

**Speed.** There are two targets. Measure them on a release build on a real device:

- A page turn shows a bitmap that is already rendered. There is no blank frame.
- A cold start opens the library in less than one second. The last measurement was on 2026-11-29: the library was fully drawn in 225–253 ms ([decisions.md](docs/decisions.md), milestone 12).

**Battery.** A page that does not change costs zero CPU. No animations and no background work. The sync from milestone 3 runs only when I open or pull the library, never in the background.

## Way of working

### Milestones

A milestone is a GitHub milestone with the title `Mn: what it gives the musician`. Its description says what the milestone is for. The description also gives the "Done when", one check that shows that the milestone works. An idea that has no plan yet is a milestone with the title `Later: …`, without a number. When the idea is the next milestone, it gets a number.

1. **Start:** ask the musician questions about the points that are still open (memory: questions at the start of each step). The answers go into [decisions.md](docs/decisions.md) under the milestone, with the date and the reason.
2. **Steps:** each step is an issue in the milestone. The issue says what the step does for the musician and how to check it. Make each step small enough for one commit.
3. **Done:** the milestone is done when the issue of every step is closed and the "Done when" passes on the emulator. Where possible, the check is an instrumented test. Then add to the description what the milestone built, and close the milestone.

### Per step

0. The Status of an issue follows the work. This is the native status of the issue (the status button at the top of the issue), not the Status column of the Projects board. A new issue starts as `Backlog`. When its milestone becomes the current milestone, Claude sets `Todo`. When Claude starts on the issue (a step, a bug or feedback), it sets `In progress`. When the change waits for a review, Claude sets `In review`. Closing the issue sets `Done`. An issue that will not be done is `Not planned`, and an issue that repeats another issue is `Duplicate` (give the other issue as `duplicateIssueId`). When the work stops before the issue is closed (blocked, or waiting for the musician), the Status goes back to `Todo` with a comment that says why (since 2026-12-08). The command: `gh api graphql -f query='mutation($i:ID!,$s:ID!){setIssueStatus(input:{issueId:$i,statusId:$s}){issue{number}}}' -f i=$(gh issue view <number> --json id --jq .id) -f s=<status id>`, with `IS_kgAC` for `Backlog`, `IS_kgAD` for `Todo`, `IS_kgAE` for `In progress`, `IS_kgAI` for `In review`, `IS_kgAF` for `Done`, `IS_kgAG` for `Not planned` and `IS_kgAH` for `Duplicate`. The Status of the Projects board is not used.
1. Claude writes the code and checks it on the emulator (since 2026-11-27), or on a tablet or a phone when one is available.
2. Claude writes tests for the logic of the step and runs them on the emulator. Use unit tests for pure logic. Use instrumented tests for code that touches Android (DataStore, ContentResolver, `PdfRenderer`). Do not write tests that drive the system folder picker. A bug fix comes with a test that failed before the fix. See [testing.md](docs/guidelines/testing.md).
3. A separate agent reviews the change and names the most serious issues. It does not rewrite the code. It also checks that the tests cover the step and the "Done when" of its milestone.
4. Claude fixes every issue that the review finds, and does not ask first (since 2026-11-25). Then Claude reports what it fixed and how.
5. A decision that comes up during the work (from the review or from the musician) goes into [decisions.md](docs/decisions.md).
6. Commit and push to `main`. End the commit line with `(closes #n)` for the issue of the step. The pre-push hook first runs CI on the Mac.
7. Wait for GitHub Actions on that commit. The step is done when its `check` job passes and the push passed the pre-push hook. The pre-push hook runs the instrumented tests. When one of the two fails, find the cause, fix it and push again (since 2026-11-28). The instrumented tests left CI on 2026-12-01.

### Bugs and feedback

- **A bug** is an issue labelled `bug` and a severity:
   - `data loss`: something that I made is gone.
   - `wrong`: the app does or says the wrong thing.
   - `gap`: a test or a check is not there, but nothing is broken yet.

  Use the Bug Report template (`.github/ISSUE_TEMPLATE/bug_report.md`), also with `gh issue create`: the title starts with `[Bug]: `, and the body has its headings. The issue says these things:
   - where the bug occurred (device, Android version, build)
   - what happens
   - how to reproduce it
   - where in the code it is
   - a direction for the fix, when we know it.

  Fix the worst bug first. Data loss comes before all other bugs.
- **Reproduce a bug before you fix it**, on a device or in a test that fails. The fix is a step like all other steps, and it closes the issue. If the bug caused a line under "Not yet following this" in a guideline, the fix also removes that line.
- **A new feature** that is not a step of a milestone uses the Feature Request template (`.github/ISSUE_TEMPLATE/feature_request.md`), with the label `enhancement`.
- **Feedback** from a rehearsal or a concert is one issue for each point, labelled `feedback`. The issue gives the point as the musician said it. If we accept the point, it goes into a milestone or becomes a step of the current milestone. The decision goes into decisions.md. If we do not accept the point, close the issue and give the reason.
- **Public**: the repository and its issues are public. Do not write the names of orchestras, people, concerts or parts. Describe a score in general terms ("a part with a D.S. three pages back"). Do not add logs with file names or accounts (messages.md).

## Reference

The debug key signs the release build. This is good enough for my devices. Before another person installs the app, the app needs a real release key. A change of key means that I must uninstall the app, and the uninstall deletes my marks.

```
./gradlew :app:installRelease \
  -Pandroid.injected.signing.store.file=$HOME/.android/debug.keystore \
  -Pandroid.injected.signing.store.password=android \
  -Pandroid.injected.signing.key.alias=androiddebugkey \
  -Pandroid.injected.signing.key.password=android
```

Google Cloud has this setup, done once (project `volti-515911`):

- The Google Drive API is enabled.
- The OAuth consent screen is External and published (no 7-day sign-ins), with the scope `.../auth/drive.readonly`.
- There are two Android OAuth clients, `nl.imreboersma.volti` and `nl.imreboersma.volti.debug`. Both have the SHA-1 of the debug key, `78:BA:25:D0:59:1A:A0:DB:42:A3:E7:2E:C8:80:55:F1:CC:30:EC:19`.

A release key needs a third client. Do not put a client secret or an API key into the app.

The tablet:

- Galaxy Tab S7 FE (SM-T733)
- Android 14 / API 34
- security patch 2025-06-01
- Play system update 2026
