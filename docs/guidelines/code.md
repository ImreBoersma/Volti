# Code

This guideline says how we write Kotlin and Compose in Volti.

The base is the output of Agent Rules Builder for this stack (agentrulegen.com, 2026-12-01). We selected these options:

- Kotlin, Android Jetpack, Mobile
- Mixed patterns, Mixed error handling, Result types, OOP design patterns
- Kotlin Defaults, Kotlin Coding Conventions, ktlint + detekt
- Unit, Integration and E2E testing
- Performance Guidelines, Battery & Performance
- Kotlinx Serialization
- GitHub Actions Security
- Incremental Development, Agent Safety & Boundaries, Verification Before Done, Code Review Patterns

The decision about the other options is in [decisions.md](../decisions.md), Working with GitHub.

We keep a generated rule where it fits a small offline app with one module, and we make it concrete for Volti. We remove a generated rule where Volti made a different decision. If a generic rule and this file do not agree, this file wins. If this file and the code do not agree, fix one of them.

The other guidelines say what the app does (messages, words, data, quality, testing, Android). This guideline says what shape the code has. The code follows each rule in this file. If the code does not follow a rule, the rule is also in "Not yet following this" at the end.

## Stack

Volti uses:

- Kotlin 2.4, Android Gradle Plugin 9.5 and `minSdk` 34.
- detekt 2.0 with ktlint.
- Jetpack Compose (BOM) with Material 3.
- Navigation Compose with type-safe routes.
- Room 2.8 (KSP).
- DataStore Preferences.
- `kotlinx.serialization` and `kotlinx.coroutines`.
- `androidx.ink`.
- The platform `PdfRenderer` in an isolated process.

The tests use JUnit 4, Compose UI tests and AndroidX Test.

Volti does not use:

- a dependency injection framework
- a mocking library
- RxJava
- XML layouts.

## Architecture

- **One module, packages by feature.** Volti has these packages:
  - `ui/` has the screens and ViewModels.
  - `ui/components/` has the pieces that we build every screen from.
  - `render/` renders PDFs. It is the only code that parses a PDF.
  - `drive/` has Google Drive and the PDF store.
  - `db/` has Room.
  - `data/` has pure logic, DataStore and folder access.
  - `annotate/` has marks.
  - `setlist/` has setlists.

  The screens, ViewModels and tables of a feature stay in its package. The reader only offers slots (`overlay`, `controls`, `onEdge`).
- **Pure logic in `data/`, as plain functions.** This logic includes:
  - the logic that matches parts
  - natural order
  - search
  - the logic that browses a folder
  - part learning.

  This logic takes no Android types. Thus a unit test on the Mac covers it. The stores next to it (DataStore, the folder I picked) take Android types. The shape of the score document (`ScoreDocument`, a `Bitmap` for each page) also takes Android types. The decisions of a screen go in `data/`, not in a composable.
- **ViewModels own state, screens draw it.** A ViewModel exposes `StateFlow`s and plain functions (`open`, `setQuery`, `rename`). A screen collects them with `collectAsStateWithLifecycle()` and calls the functions. Do not put business logic in a composable. A composable only decides what to show.
- **Process-wide work in a singleton with its own scope.** Code gets the singleton with `get(context)` (`Syncer`, `PartLearning`, `VoltiDatabase`, `MarkWrites`). Some work must continue after the screen is gone, for example a download or the save of a mark. This work never runs in `viewModelScope`.
- **No dependency injection framework.** A constructor takes what it needs. A test builds the real object (`Room.inMemoryDatabaseBuilder`, a `PdfStore` on a temporary folder). Add a framework only with a decision in `docs/decisions.md`.
- **Untrusted input stays behind a wall.** Only `PdfRenderService` (`:pdf`, `isolatedProcess`) parses PDFs. All that it throws becomes a `Problem`, never a crash (quality.md).

## Kotlin

- **The Kotlin coding conventions** (kotlinlang.org). Use indents of four spaces and lines of a maximum of 120 characters. ktlint formats the code to these conventions (see Formatting and static analysis, below).
- **Naming:**
  - `camelCase` for functions and properties.
  - `PascalCase` for classes.
  - `UPPER_CASE` for constants.
  - American spelling, as Android and Compose have it: `color`, `VoltiColor`, `setColor`. Comments and the text in the app stay in British English ([writing.md](writing.md)). A stored name keeps its spelling. The Room column `colour` and the backup field `colour` stay. Use `@ColumnInfo(name = …)` or `@SerialName`. A change needs a migration and a new backup format (#132).
- **`val` over `var`, immutable collections over mutable ones.** Use data classes for values (`PartIn`, `PieceKey`, `Signals`). A `var` is local, or it is state with a reason in its comment.
- **Expression bodies for single-expression functions.** Use `when`, not chains of `if`/`else`.
- **Plain functions for stateless transformations** (`data/`). Use classes for state with a lifecycle (ViewModels, `Syncer`, `PdfStore`). Use `map`, `filter` and `groupBy`, not loops that change a list.
- **Extension functions** for behaviour on types that Volti does not own (`Modifier.zoomToAnnotate`, `DrawScope.drawSymbol`). Use an extension function, not a utility class.
- **Composition over inheritance.** A class holds what it uses (`PartOpener` in three ViewModels). It does not use a shared base class.
- **`object` for a stateless singleton** (`VoltiIcons`, `Space`, `MarkWrites`). Use a companion `get(context)` for a singleton that needs a `Context`.
- **`require()` for arguments, `check()` for state.** Use them where a wrong value is a programming error, not input.
- **Scope functions (`let`, `apply`, `also`, `run`) at most two deep.** If you need more levels, give the value a name.
- **Sealed interfaces for what can be one of several things** (`EnsembleView`, `DriveProblem`, `ReaderState`, `Line`). Use an exhaustive `when` with no `else` branch. Then a new case causes a compile error where it matters.
- **Null means "not there", said in the comment** ("null until the first download"). Do not use `!!` outside tests. Use `?.let`, `?:` and early returns.
- **Small, named functions over clever expressions.** A name says what the function is for the musician (`suggested`, `stampPoint`, `commonWords`). It does not say how the function works.
- **`internal` for what only this module's tests need.** Use `private` by default.
- **Constants with their unit in the name or the comment** (`RESYNC_AFTER_MS`, `FINGER_LIFT = 56.dp`, "about a centimetre").
- **kotlinx.serialization for everything stored or passed as text.** This includes navigation routes, import batches and setlist skips. Use `@Serializable` data classes, and generate the serializers at compile time. Use sealed classes for one of several shapes. Do not build JSON by hand, and do not use Gson or Moshi.

## Comments

- **Say why, from the musician's side, with "I" as the musician.** An example is `/** The suggested parts are all ticked. I untick the parts that are not mine. */` (CLAUDE.md, writing.md). The code itself says what the code does.
- **KDoc on every public and internal declaration** if its name does not say everything. Use `[links]` to the names that it relates to.
- **A workaround names what it works around** ("A row without height isn't where the list starts").

## Compose

- **Screens are built from `ui/components/`.** These are the components:
  - `PartRow`
  - `ListItemRow`
  - `SectionHeading`
  - `StatusLabel`
  - `SearchField`
  - `MineOrAllChips`
  - `StatusLine`
  - `AppBackButton`
  - `MoreMenu`.

  If you use a pattern two times, make it a component in `ui/components/`, with `@ComponentPreviews`. The design system shows these components (`scripts/component-shots.sh`). The pieces of the reader, `annotate/` and `setlist/` stay in their packages, and they have previews too.
- **Every component has `@ComponentPreviews`.** The previews are light, dark and font scale 2.0. They show the states that are important (downloaded or not, mine, new, a long name). A preview is the check that large text does not cut off any content.
- **Colours, type and shapes from `MaterialTheme`** (and `LocalReaderColors` in the reader). Get spacing from `Space` and icons from `VoltiIcons`. Do not put a colour literal in a screen. Put a new colour in `ui/theme/Color.kt`, with its contrast in the two themes.
- **Text from `stringResource`**, never a literal (words.md).
- **State hoisted.** A component takes values and callbacks (`checked`, `onChange`). Only state that is only for the UI lives in the component:
  - `remember` for an open menu
  - `rememberSaveable` for what survives a rotation
  - the text that I typed in a dialogue.
- **`Modifier` as the first optional parameter.** Pass it to the root, so that a caller can pad it, focus it or give it a test tag.
- **Semantics as drawn:**
  - A drawn icon has a `contentDescription`.
  - A toggle has a role and a state.
  - A heading has `heading()`.
  - A touch target is a minimum of 48 dp (`TouchTarget`).
- **Side effects in effects.** Use `LaunchedEffect`, and `DisposableEffect` for something to release. The key of an effect is the value that must restart it. Use `LifecycleEventEffect` for start and stop.
- **Lists.** Use `LazyColumn` with stable `key`s. The key of a part is its ensemble and its file id, because one Drive file can be in two ensembles.
- **No animation for decoration** (CLAUDE.md, quality.md).

## Coroutines and state

- **`StateFlow` out of a ViewModel, built with `stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), initial)`.** The work stops five seconds after the screen is gone. The work continues through a rotation.
- **Room and DataStore through `Flow`s and `suspend` functions.** Never block the main thread (data.md). Use `runBlocking` only in tests.
- **Dispatchers named where work happens:**
  - `Dispatchers.IO` for files and providers.
  - `Dispatchers.Default` for computation. Examples are the part-learner when it learns, and a list that Volti builds from every part (a sync changes the parts at each download).
  - A single-threaded dispatcher for the renderer.
- **Cancellation is passed on.** Catch `CancellationException` first and rethrow it, before a broad `catch (e: Exception)`.
- **A broad catch only at a boundary** (the provider of another app, Google Drive, a PDF). Turn what it catches into a typed problem, and the screen gives the problem its words (messages.md). The typed problems are `DriveProblem`, `Rejection`, `Problem` and `MarkProblem`. Expected failures are values (sealed types, or null with a reason). Exceptions are for the unexpected. Never use exceptions for control flow.
- **Never swallow silently.** Log with `Log.w("Volti", …)` and the operation that failed. Do not log the user's names or file names. Log where a problem becomes its type, not at every step on the way.
- **Main thread under a frame.** Keep the parse, the file work and the render off the main thread. Measure before you optimise, and measure again after. The budgets are in `plan.md`, and testing.md says how to measure.

## Data

- **Room entities are plain data classes. DAOs hold the queries. A change that must happen together is one `@Transaction`** (data.md). A schema change is a new version with an `AutoMigration` and a migration test. A version is final after a build with it has run anywhere.
- **Keys say what they belong to.** Examples are `file:<id>` and `local:<md5>` (`fileKey()`, `localKey()`). Never build a key as a bare string in place.
- **DataStore for settings only.** This includes switches, and the words that part learning forgets. Do not put in DataStore anything that must change together with a row.

## Testing

testing.md says what gets a test. These are the rules for the code:

- **JUnit 4** (`org.junit.Test`). Use `assertEquals` and `assertTrue` with a message that says what the test expected. Kotlin's `assert()` is a no-op on Android.
- **No mocks.** Use real objects on test data:
  - an in-memory Room
  - a temporary folder
  - a PDF made with `PdfDocument`.

  If a seam needs a fake, it is a sign that the logic belongs in `data/`.
- **One behaviour per test, Arrange-Act-Assert.** A test is fast and deterministic. Put the edge cases (empty, null, a boundary, a hostile name or a hostile PDF) next to the ordinary case.
- **Test names say the behaviour of the musician** (`aPartIUntickStaysWhereItIsUntilILeave`).
- **A bug fix starts with a test that fails for that bug.** After that test, write the fix (testing.md).
- **Tests are independent.** A test does not rely on the data or the order of another test. A test removes only what it made. It finds what it checks with a search or a scroll. It does not assume an empty library.
- **Real dependencies for integration tests:**
  - Room with its migrations (`MigrationTestHelper`)
  - the PDF store on files
  - PDFs made in the test.

  Test each migration from the version before it.
- **UI tests find by text, content description, or role** (`onNodeWithText`, `hasContentDescription`), as a user reads them. They never find by position. They wait for a state (`waitUntil`), and they do not sleep. Investigate a flaky test. Do not retry it.
- **On a failure, the instrumented run keeps what the screen showed.** It keeps the focus, a screenshot and the log (`ci-local.sh`).
- **`runBlocking<Unit>` for a test or `@After` that returns a value otherwise.** JUnit needs `void`.
- **Instrumented tests run against the minified build.** After a test uses new app code, run `scripts/trace-test-references.sh`.

## Formatting and static analysis

- **detekt with ktlint inside** (`dev.detekt`, its ktlint wrapper). One Gradle task, `./gradlew detekt`, runs them, in CI and before every push. Formatting follows `.editorconfig` (ktlint's `intellij_idea` style, the official Kotlin style). detekt's own rules run on top of its defaults. The only exceptions are the exceptions for Compose, in `config/detekt/detekt.yml`.
- **`./gradlew detekt --auto-correct` formats.** Run it before you commit. Put formatting changes in a separate commit. Never mix them with logic.
- **Everything must pass.** There is no baseline (2026-12-02). Fix a finding. If you keep a finding on purpose, suppress it where it is.
- **A finding kept on purpose is suppressed where it is, with why.** An example is `@Suppress("MagicNumber") // A glyph's coordinates: the drawing itself.`

## Build and dependencies

- **Versions in `gradle/libs.versions.toml`**, never in a build file. Renovate proposes updates, and CI checks them.
- **A new dependency, permission, or background work needs a decision in `docs/decisions.md` first** (CLAUDE.md, quality.md).
- **Warnings are read.** Lint runs on every build in CI (`lintDebug`). Its findings go to code scanning.
- **GitHub Actions:**
  - Pin every action by its full commit SHA.
  - Make the token read-only (`permissions: { contents: read }`).
  - Allow one run per branch at a time (`concurrency`).
  - Put no secrets in workflow files.
  - Never use `pull_request_target` with the code of a pull request.
  - Renovate proposes action updates.

## Way of working

This section says how we make changes. The Way of working in `plan.md` and CLAUDE.md also apply.

- **Small steps, each working.** Do one feature at a time. After each commit, the app builds and its tests pass. If something breaks, go back to the last state that worked. Do not add fixes on top.
- **When you debug, one change at a time.** Reproduce a bug before you fix it.
- **Refactoring apart from features.** First do the refactor, and make sure that its tests pass. Then do the feature. If you are not sure of the effect of a refactor, first write a test that pins the current behaviour.
- **Done is proven.** Run the tests and look at the result. GitHub CI must be green on the commit (CLAUDE.md).
- **Careful with what isn't yours:**
  - Read a file before you change it.
  - Other sessions work in this repository, so stage only your own files.
  - Do nothing destructive (delete data, force-push, wipe a device) before you ask.
  - After three failed tries, stop and ask.
- **Reviewed.** For each step, a separate review names the most serious issues. Fix all of them.

## Not yet following this

Nothing known.
