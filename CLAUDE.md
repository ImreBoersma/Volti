# Volti

Volti is a sheet music reader for Android tablets. The musician uses it on a music stand in rehearsals and concerts. It is offline and fast, and it uses little battery. It is written in Kotlin, with Jetpack Compose, Room and DataStore. The `minSdk` is 34. Volti works on every Android device from API 34 up, tablet or phone, in any window size.

`plan.md` contains the priorities (security, speed, battery). It also contains the way of working for milestones, steps, bugs and feedback. [docs/decisions.md](docs/decisions.md) is the decision log, with the oldest entry first. The milestones, steps, bugs and feedback are GitHub [milestones](https://github.com/ImreBoersma/Volti/milestones) and [issues](https://github.com/ImreBoersma/Volti/issues) (`gh`). Before you change something, read the priorities, the current milestone and the decisions for that milestone.

## Guidelines

Follow these guidelines for every change:

- [docs/guidelines/messages.md](docs/guidelines/messages.md): error and warning messages, and logging.
- [docs/guidelines/android.md](docs/guidelines/android.md): window sizes, system bars, Back, keyboard and pedal input, accessibility, settings.
- [docs/guidelines/quality.md](docs/guidelines/quality.md): lifecycle, performance, dependencies, permissions, privacy and backup.
- [docs/guidelines/data.md](docs/guidelines/data.md): what Volti keeps where, marks, schema changes and migrations, the PDF store.
- [docs/guidelines/words.md](docs/guidelines/words.md): which word means what, buttons, empty lists, translatable text.
- [docs/guidelines/testing.md](docs/guidelines/testing.md): what gets a test and where, UI tests, how to measure speed.
- [docs/guidelines/ux-laws.md](docs/guidelines/ux-laws.md): the Laws of UX that apply to a reader on a music stand, as rules.
- [docs/guidelines/code.md](docs/guidelines/code.md): how we write Kotlin and Compose (architecture, components, state and coroutines, errors, tests). It comes from Agent Rules Builder, with changes.
- [docs/guidelines/writing.md](docs/guidelines/writing.md): how we write the docs and the code comments, in ASD-STE100 Simplified Technical English.

Each guideline ends with a "Not yet following this" list. When a change fixes an item on that list, remove the item. When you know that a change adds an item, add the item to the list.

Known bugs and gaps are GitHub issues with the label `bug` and one of the labels `data loss`, `wrong` or `gap`. Feedback from rehearsals is also a GitHub issue, with the label `feedback`. The section "Way of working" in `plan.md` shows how to write these issues. The repository and its issues are public. Do not write the names of orchestras, people, concerts or parts in them.

## Code

- `nl.imreboersma.volti` has these packages:
   - `ui/`: the screens and the ViewModels.
   - `ui/components/`: the components that make every screen (part row, list rows, chips, search field, status label and line, icons, spacing). Each component has `@ComponentPreviews`. The reader, `annotate/` and `setlist/` keep their own components, and these components also have previews. The code leads the design. `scripts/component-shots.sh` renders every preview to `design/components/` for the design system.
   - `render/`: renders PDFs in an isolated process.
   - `drive/`: the sync with Google Drive.
   - `db/`: Room.
   - `data/`: DataStore and the access to the folder.
   - `annotate/`: annotations.
- PDFs are untrusted input. Only `PdfRenderService` (`:pdf`, `isolatedProcess`) parses PDFs. Catch everything that it throws and change it into a `Problem`, never a crash.
- A comment says why, from the musician's side. In a comment, "I" is the musician: `/** The suggested parts are all ticked. I untick the parts that are not mine. */`.
- Add a new permission, background work or decorative animation only after a decision about it is in `docs/decisions.md`.

## Build and test

```sh
./gradlew test lintDebug detekt             # unit tests, lint, static analysis and formatting, as on CI
./gradlew detekt --auto-correct             # format with ktlint (and fix what detekt can)
./gradlew connectedMinifiedAndroidTest      # instrumented tests on a device, against the minified build
./gradlew connectedDebugAndroidTest -Pvolti.testBuildType=debug   # quicker local run
scripts/trace-test-references.sh            # after a test starts to use new app code (NoSuchMethodError in the minified run)
scripts/ci-local.sh                         # before every push: CI's checks, then the instrumented tests on an API 34 tablet emulator
```

The pre-push hook runs `scripts/ci-local.sh` before every push. Run `scripts/install-hooks.sh` once for each clone to install the hook. A push of only Markdown skips the hook. When `.github/workflows/ci.yml` changes, change the script in the same way. CI runs only the checks (unit tests, lint, detekt). The instrumented tests run in the hook.

A step is done when its push passed the pre-push hook, with the instrumented tests. The GitHub Actions `check` job must also pass on the commit of the step. A commit of only Markdown runs neither of the two, so there is nothing to wait for. When a newer push cancels a run, the newer run counts in its place.

A run that fails means that the step is not done. Then do these steps:

1. Find the cause.
2. Fix it.
3. Push.
4. Wait for the next run.

Check the "Done when" of a milestone on the emulator. Where possible, check it in an instrumented test.

## Commits

Write the commit message as one line in lower case, with a conventional prefix. The line says what changed for the musician, for example `feat: annotate scores with a pen or a finger` or `fix: a shorter sync status: Synced 4 min ago`. Do not add `Co-Authored-By` or other Claude attribution.

Put one change in each commit, directly on `main`. When a change generates files, put them in the same commit, for example a Room schema JSON or `test-references.keep`.

A pushed commit is final. Do not use `--amend`, rebase or force push on `main`. To correct a mistake, make a new commit.

Do not put secrets or signing keys in a commit. `local.properties` and keystores stay ignored.
