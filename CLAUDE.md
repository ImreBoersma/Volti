# Volti

A sheet music reader for Android tablets, used on a music stand during rehearsals and concerts. Offline, fast, low battery use. Kotlin, Jetpack Compose, Room, DataStore. `minSdk` 34, reference device Galaxy Tab S7 FE (Android 14).

`plan.md` holds the priorities (security, speed, battery) and the way of working: milestones, steps, bugs and feedback. [docs/decisions.md](docs/decisions.md) is the decision log, oldest first. Milestones, steps, bugs, feedback and tablet checks are GitHub [milestones](https://github.com/ImreBoersma/Volti/milestones) and [issues](https://github.com/ImreBoersma/Volti/issues) (`gh`). Read the priorities, the current milestone and its decisions before changing anything.

## Guidelines

Follow these for every change:

- [docs/guidelines/messages.md](docs/guidelines/messages.md): error and warning messages, and logging.
- [docs/guidelines/android.md](docs/guidelines/android.md): window sizes, system bars, Back, keyboard and pedal input, accessibility, settings.
- [docs/guidelines/quality.md](docs/guidelines/quality.md): lifecycle, performance, dependencies, permissions, privacy and backup.
- [docs/guidelines/data.md](docs/guidelines/data.md): what is kept where, marks, schema changes and migrations, the PDF store.
- [docs/guidelines/words.md](docs/guidelines/words.md): which word means what, buttons, empty lists, translatable text.
- [docs/guidelines/testing.md](docs/guidelines/testing.md): what gets a test and where, UI tests, the tablet check, measuring speed.
- [docs/guidelines/ux-laws.md](docs/guidelines/ux-laws.md): the Laws of UX that apply to a reader on a music stand, as rules.
- [docs/guidelines/code.md](docs/guidelines/code.md): how Kotlin and Compose are written: architecture, components, state and coroutines, errors, tests (from Agent Rules Builder, adapted).

Each guideline ends with "Not yet following this". When a change fixes one of those, remove it from the list. When a change knowingly adds one, add it.

Known bugs and gaps (label `bug`, with `data loss`, `wrong` or `gap`), feedback from rehearsals (`feedback`) and what only the tablet can show (`tablet check`) are GitHub issues; how to write them is in `plan.md`, Way of working. The repository is public, so are its issues: no orchestra, people, concert or part names in them.

## Code

- `nl.imreboersma.volti`: `ui/` screens and ViewModels, `ui/components/` the pieces every screen is built from (part row, list rows, chips, search field, status label and line, icons, spacing), each with `@ComponentPreviews`; the reader, `annotate/` and `setlist/` keep theirs, previewed too. The code leads the design: `scripts/component-shots.sh` renders every preview to `design/components/` for the design system.
   `render/` PDF rendering in an isolated process, `drive/` Google Drive sync, `db/` Room, `data/` DataStore and folder access, `annotate/` annotations.
- PDFs are untrusted input. Parsing stays in `PdfRenderService` (`:pdf`, `isolatedProcess`). Catch whatever it throws and turn it into a `Problem`, never a crash.
- Comments say why, from the musician's side ("I" is the musician): `/** The suggested parts, all ticked: I untick what isn't mine. */`.
- No new permissions, no background work, no decorative animation, without a decision in `docs/decisions.md` first.

## Build and test

```sh
./gradlew test lintDebug detekt             # unit tests, lint, static analysis and formatting, as on CI
./gradlew detekt --auto-correct             # format with ktlint (and fix what detekt can)
./gradlew connectedMinifiedAndroidTest      # instrumented tests on a device, against the minified build
./gradlew connectedDebugAndroidTest -Pvolti.testBuildType=debug   # quicker local run
scripts/trace-test-references.sh            # after a test starts using new app code (NoSuchMethodError in the minified run)
scripts/ci-local.sh                         # before every push: CI's checks, then the instrumented tests on an API 34 tablet emulator
```

Every push runs `scripts/ci-local.sh` first through the pre-push hook (`scripts/install-hooks.sh`, once per clone); a push of only Markdown skips it. When `.github/workflows/ci.yml` changes, change the script with it. CI runs only the checks (unit tests, lint, detekt); the instrumented tests run in the hook.

A step is done when its push passed the pre-push hook (instrumented tests included) and GitHub Actions' `check` job passed on its commit. A commit of only Markdown runs neither, so it has nothing to wait for. A run that fails means the step isn't done: find out why, fix it, push, and wait for the next run. A run cancelled by a newer push counts through that newer run. The "Done when" in `plan.md` is checked on the tablet when the musician gets to it; it no longer holds a step back.

## Commits

Conventional prefix, lower case, one line saying what changed for the musician: `feat: annotate scores with a pen or a finger`, `fix: a shorter sync status: Synced 4 min ago`. No `Co-Authored-By` or other Claude attribution.

One change per commit, straight on `main`. Files generated by a change go in its commit: a Room schema JSON, `test-references.keep`. A pushed commit is final: no `--amend`, rebase or force push on `main`; a mistake gets a new commit. No secrets or signing keys in a commit (`local.properties` and keystores stay ignored).
