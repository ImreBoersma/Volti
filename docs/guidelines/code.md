# Code

How Kotlin and Compose are written in Volti. The base is what Agent Rules Builder generates for this stack (agentrulegen.com, 2026-12-01: Kotlin, Android Jetpack, Mobile, Mixed patterns, Mixed error handling, Result types, OOP design patterns, Kotlin Defaults, Kotlin Coding Conventions, ktlint + detekt, Unit, Integration and E2E testing, Performance Guidelines, Battery & Performance, Kotlinx Serialization, GitHub Actions Security, Incremental Development, Agent Safety & Boundaries, Verification Before Done, Code Review Patterns; all options and why in [agent-rules-options.md](../agent-rules-options.md)), kept where it fits a small offline app with one module, made concrete for Volti, and left out where Volti decided otherwise ("Left out of the generated rules" below). Where a generic rule and this file disagree, this file wins; where this file and the code disagree, fix one of them.

The other guidelines say what the app does (messages, words, data, quality, testing, Android); this one says how the code is shaped. Each rule is here because it is followed, or listed under "Not yet following this" at the end.

## Stack

Kotlin 2.4, Android Gradle Plugin 9.5, `minSdk` 34, detekt 2.0 with ktlint. Jetpack Compose (BOM) with Material 3, Navigation Compose with type-safe routes, Room 2.8 (KSP), DataStore Preferences, kotlinx.serialization, kotlinx.coroutines, `androidx.ink`, the platform `PdfRenderer` in an isolated process. Tests: JUnit 4, Compose UI tests, AndroidX Test. No dependency injection framework, no mocking library, no RxJava, no XML layouts.

## Architecture

- **One module, packages by feature:** `ui/` screens and ViewModels, `ui/components/` the pieces every screen is built from, `render/` PDF rendering, `drive/` Google Drive and the PDF store, `db/` Room, `data/` pure logic and DataStore, `annotate/` marks, `setlist/` setlists. A feature's screens, ViewModels and tables stay in its package; the reader only offers slots (`overlay`, `controls`, `onEdge`).
- **Pure logic in `data/`, as plain functions:** matching parts, natural order, search, browsing a folder, learning parts. No Android types there, so a unit test covers it on the Mac. A screen's decisions belong there, not in a composable.
- **ViewModels own state, screens draw it.** A ViewModel exposes `StateFlow`s and plain functions (`open`, `setQuery`, `rename`); a screen collects them with `collectAsStateWithLifecycle()` and calls the functions. No business logic in a composable beyond what to show.
- **Process-wide work in a singleton with its own scope**, reached by `get(context)` (`Syncer`, `PartLearning`, `VoltiDatabase`, `MarkWrites`): work that must outlive a screen (a download, a mark being saved) never runs in `viewModelScope`.
- **No dependency injection framework.** Constructors take what they need; a test builds the real thing (`Room.inMemoryDatabaseBuilder`, a `PdfStore` on a temporary folder). Add one only with a decision in `plan.md`.
- **Untrusted input stays behind a wall:** PDFs are parsed only in `PdfRenderService` (`:pdf`, `isolatedProcess`); whatever it throws becomes a `Problem`, never a crash (quality.md).

## Kotlin

- **The Kotlin coding conventions** (kotlinlang.org), four-space indents, lines up to 120 characters: ktlint formats to them (Formatting and static analysis, below).
- **Naming:** `camelCase` for functions and properties, `PascalCase` for classes, `UPPER_CASE` for constants.
- **`val` over `var`, immutable collections over mutable ones**, data classes for values (`PartIn`, `PieceKey`, `Signals`). A `var` is local, or state with a reason in its comment.
- **Expression bodies for single-expression functions**; `when` instead of `if`/`else` chains.
- **Plain functions for stateless transformations** (`data/`), classes for state with a lifecycle (ViewModels, `Syncer`, `PdfStore`); `map`, `filter`, `groupBy` over loops that mutate a list.
- **Extension functions** for behaviour on types Volti doesn't own (`Modifier.zoomToAnnotate`, `DrawScope.drawSymbol`), over utility classes.
- **Composition over inheritance:** a class holds what it uses (`PartOpener` in two ViewModels) instead of a shared base class.
- **`object` for a stateless singleton** (`VoltiIcons`, `Space`, `MarkWrites`), a companion `get(context)` for one that needs a `Context`.
- **`require()` for arguments, `check()` for state**, where a wrong value is a programming error, not input.
- **Scope functions (`let`, `apply`, `also`, `run`) at most two deep**; past that, name the value.
- **Sealed interfaces for what can be one of several things** (`EnsembleView`, `DriveProblem`, `ReaderState`, `Line`), with an exhaustive `when` and no `else` branch, so a new case is a compile error where it matters.
- **Null means "not there", said in the comment** ("null until the first download"). No `!!` outside tests; `?.let`, `?:` and early returns instead.
- **Small, named functions over clever expressions.** A name says what it is for the musician (`suggested`, `stampPoint`, `commonWords`), not how it works.
- **`internal` for what only this module's tests need**; `private` by default.
- **Constants with their unit in the name or the comment** (`RESYNC_AFTER_MS`, `FINGER_LIFT = 56.dp`, "about a centimetre").
- **kotlinx.serialization for everything stored or passed as text:** navigation routes, import batches, setlist skips. `@Serializable` data classes, serializers generated at compile time; sealed classes for one of several shapes. No hand-built JSON, no Gson or Moshi.

## Comments

- **Say why, from the musician's side, with "I" as the musician:** `/** The suggested parts, all ticked: I untick what isn't mine. */` (CLAUDE.md). What the code does is in the code.
- **KDoc on every public and internal declaration** whose name doesn't say it all; `[links]` to the names it relates to.
- **A workaround names what it works around** ("A row without height isn't where the list starts").

## Compose

- **Screens are built from `ui/components/`**: `PartRow`, `ListItemRow`, `SectionHeading`, `StatusLabel`, `SearchField`, `MineOrAllChips`, `StatusLine`, `AppBackButton`, `MoreMenu`. A pattern used twice becomes a component there, with `@ComponentPreviews`; the design system shows those (`scripts/component-shots.sh`). Reader, `annotate/` and `setlist/` pieces stay in their packages, previewed too.
- **Every component has `@ComponentPreviews`**: light, dark and font scale 2.0, with the states that matter (downloaded or not, mine, new, a long name). A preview is the check that nothing is cut off at large text.
- **Colours, type and shapes from `MaterialTheme`** (and `LocalReaderColors` in the reader), spacing from `Space`, icons from `VoltiIcons`. No colour literal in a screen; a new colour goes in `ui/theme/Color.kt` with its contrast in both themes.
- **Text from `stringResource`**, never a literal (words.md).
- **State hoisted:** a component takes values and callbacks (`checked`, `onChange`); only UI-only state lives in it (`remember` for an open menu, `rememberSaveable` for what survives rotation, a dialogue's typed text).
- **`Modifier` as the first optional parameter**, passed to the root, so a caller can pad, focus or test-tag it.
- **Semantics as drawn:** a drawn icon has a `contentDescription`; a toggle has a role and state; a heading is `heading()`; touch targets at least 48 dp (`TouchTarget`).
- **Side effects in effects:** `LaunchedEffect` (and `DisposableEffect` for something to release), keyed by what should restart them; `LifecycleEventEffect` for start and stop.
- **Lists:** `LazyColumn` with stable `key`s (a part's key is its ensemble and file id: one Drive file can be in two ensembles).
- **No animation for decoration** (CLAUDE.md, quality.md).

## Coroutines and state

- **`StateFlow` out of a ViewModel, built with `stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), initial)`**: work stops when the screen has been gone five seconds, and survives a rotation.
- **Room and DataStore through `Flow`s and `suspend` functions**; never blocking on the main thread (data.md). `runBlocking` only in tests.
- **Dispatchers named where work happens:** `Dispatchers.IO` for files and providers, `Dispatchers.Default` for computing (training the part learner), a single-threaded dispatcher for the renderer.
- **Cancellation is passed on:** catch `CancellationException` first and rethrow it before a broad `catch (e: Exception)`.
- **A broad catch only at a boundary** (another app's provider, Google Drive, a PDF), turned into a typed problem that the screen words (messages.md): `DriveProblem`, `Rejection`, `Problem`, `MarkProblem`. Expected failures are values (sealed types or null with a reason), exceptions are for the unexpected; never exceptions for control flow.
- **Never swallow silently:** log with `Log.w("Volti", …)` and the operation it was, without the user's names or file names; log where a problem is turned into its type, not at every step on the way.
- **Main thread under a frame:** parsing, files and rendering off it; measure before optimising (the budgets in `plan.md`, how to measure in testing.md), and again after.

## Data

- **Room entities are plain data classes; DAOs hold the queries; a change that must happen together is one `@Transaction`** (data.md). A schema change is a new version with an `AutoMigration` and a migration test; a version is final once a build with it has run anywhere.
- **Keys say what they belong to:** `file:<id>`, `local:<md5>` (`fileKey()`, `localKey()`), never a bare string built in place.
- **DataStore for settings only**: switches, and words forgotten by part learning; nothing that must change with a row.

## Testing

What gets a test is in testing.md. For the code:

- **JUnit 4** (`org.junit.Test`), `assertEquals`/`assertTrue` with a message saying what was expected; Kotlin's `assert()` is a no-op on Android.
- **No mocks:** real objects on test data (an in-memory Room, a temporary folder, a PDF made with `PdfDocument`). A seam that needs a fake is a sign the logic belongs in `data/`.
- **One behaviour per test, Arrange-Act-Assert**, fast and deterministic; edge cases (empty, null, a boundary, a hostile name or PDF) next to the ordinary case.
- **Test names say the behaviour for the musician** (`aPartIUntickStaysWhereItIsUntilILeave`).
- **A bug fix starts with a test that fails for that bug**, then the fix (testing.md).
- **Tests are independent:** none relies on another's data or order; a test cleans up only what it made, and finds what it checks by searching or scrolling, not by assuming an empty library.
- **Real dependencies for integration tests:** Room with its migrations (`MigrationTestHelper`), the PDF store on files, PDFs made in the test; migrations are tested from the version before.
- **UI tests find by text, content description or role** (`onNodeWithText`, `hasContentDescription`), as TalkBack would, never by position; they wait for a state (`waitUntil`) rather than sleeping. A flaky test is investigated, not retried.
- **On a failure, CI keeps what the screen showed:** focus, a screenshot and the log (`ci.yml`, `ci-local.sh`).
- **`runBlocking<Unit>` for a test or `@After` that returns a value otherwise**: JUnit wants `void`.
- **Instrumented tests run against the minified build**; after a test uses new app code, `scripts/trace-test-references.sh`.

## Formatting and static analysis

- **detekt with ktlint inside** (`dev.detekt`, its ktlint wrapper): one Gradle task, `./gradlew detekt`, in CI and before every push. Formatting follows `.editorconfig` (ktlint's `intellij_idea` style, the official Kotlin style); detekt's own rules run on top of its defaults, with only Compose's exceptions in `config/detekt/detekt.yml`.
- **`./gradlew detekt --auto-correct` formats**; run it before committing. Formatting changes go in a commit of their own, never mixed with logic.
- **Anything new must pass.** What was there when detekt came in is in `config/detekt/baseline.xml`; fixing one of those means deleting its `<ID>` line from the baseline by hand. `./gradlew detektBaseline` rewrites the whole file from every current finding, new ones too: only after a clean `./gradlew detekt`, with its diff read. Never add to the baseline to get past a finding, and never a formatting finding (ktlint's): those are fixed.
- **A finding kept on purpose is suppressed where it is, with why:** `@Suppress("MagicNumber") // A glyph's coordinates: the drawing itself.`

## Build and dependencies

- **Versions in `gradle/libs.versions.toml`**, never in a build file; Renovate proposes updates, CI checks them.
- **A new dependency, permission or background work needs a decision in `plan.md` first** (CLAUDE.md, quality.md).
- **Warnings are read:** lint runs on every build in CI (`lintDebug`), and its findings go to code scanning.
- **GitHub Actions:** every action pinned by its full commit SHA, the token read-only (`permissions: { contents: read }`), one run per branch at a time (`concurrency`), no secrets in workflow files, never `pull_request_target` with a pull request's code; Renovate proposes action updates.

## Way of working

How changes are made (with `plan.md`'s Way of working and CLAUDE.md):

- **Small steps, each working:** one feature at a time, each commit leaves the app building and its tests passing. Something broke: back to the last working state rather than fixes on top.
- **When debugging, one change at a time**, and a bug reproduced before it is fixed.
- **Refactoring apart from features:** first the refactor with its tests passing, then the feature; a refactor whose effect isn't certain gets a test that pins today's behaviour first.
- **Done is proven:** tests run, the result looked at, and GitHub CI green on the commit (CLAUDE.md).
- **Careful with what isn't yours:** read a file before changing it; other sessions work in this repository, so stage only your own files; nothing destructive (deleting data, force-pushing, wiping a device) without asking; after three failed tries, stop and ask.
- **Reviewed:** a separate review per step names the most serious issues; all of them are fixed.

## Left out of the generated rules

Agent Rules Builder's rules for this stack that Volti doesn't follow, on purpose:

- **Hilt (or Koin) for dependency injection:** one module and a handful of singletons; constructors and `get(context)` do it without a framework (Architecture, above).
- **`LiveData`:** `StateFlow` only.
- **WorkManager, push notifications, scheduled background work:** Volti does no background work and has no server (CLAUDE.md, plan.md's Battery priority); a sync runs only while the library or an ensemble shows.
- **GPS, geofencing, deep links, universal links:** nothing in Volti needs them.
- **"Mock external dependencies":** no mocking library; real objects on test data (Testing, above).
- **"A unit test for every new function":** what gets a test is in testing.md: logic, behaviour a musician relies on, and every bug fix.
- **`Json { ignoreUnknownKeys = true }` for external APIs:** Volti's own JSON is read with the defaults; the one external API (Google Drive) is parsed in `drive/` with its own checks.
- **A centralized error handler:** each problem is worded where it shows (messages.md: a message stays where the problem is).
- **Pagination:** lists are lazy (`LazyColumn`) over what Room returns; a library has thousands of parts at most.
- **Coil and image caching rules:** Volti shows no images from the network; pages are rendered from PDFs at view size.
- **`feature/ui`, `feature/domain`, `feature/data` folders, SOLID layers, Result libraries (Arrow):** one small module with packages by feature and sealed types does the same with less.
- **Pull requests under 400 lines, PR descriptions, CODEOWNERS:** one developer pushing to `main`; the review is per step, and commits stay single-purpose instead.
- **Environment protection, OIDC to a cloud, self-hosted runners, testcontainers, Docker:** nothing is deployed, no cloud, no server to test against.
- **Coverage targets (80%), page objects, visual regression in browsers, multiple environments:** testing.md decides by what a musician relies on; component pictures (`scripts/component-shots.sh`) are the visual check.
- **Connection pooling, compression, CDNs, debouncing input, cold start under two seconds:** for servers and the web; Volti's cold start budget is one second (`plan.md`).

## Not yet following this

- The detekt baseline (`config/detekt/baseline.xml`) holds the findings from before detekt came in: long and complex functions in the big screens and the annotation overlay, broad catches at boundaries, magic numbers in drawn glyphs. Take them out as the code around them changes.
