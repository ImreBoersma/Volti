# Agent Rules Builder: every option, decided

Agent Rules Builder (agentrulegen.com) puts together rules for coding agents from a community library. This lists every option its builder offers (read 2026-12-01) and what Volti does with each, decided with the musician on 2026-12-03.

Legend: **Used**: taken into [guidelines/code.md](guidelines/code.md), adapted. **Used in effect**: Volti follows it already, in its own words, in the file named; the generic text adds nothing. **Later**: not now; where it is planned. **No**: doesn't apply, or goes against a decision in `plan.md` or CLAUDE.md.

The choices that made code.md, as a link: [builder](https://www.agentrulegen.com/builder?language=kotlin&framework=android&projectType=mobile&codingStyle=mixed&naming=camelCase&errorHandling=mixed&options=style_guide%3A%3Akotlin%3A%3Akotlin-defaults%2Cstyle_guide%3A%3Akotlin%3A%3Akotlin-conventions%2Cerror_handling%3A%3A_universal%3A%3Amixed%2Cperformance%3A%3A_universal%3A%3Amobile-battery-perf%2Clibrary%3A%3Akotlin%3A%3Akotlinx-serialization%2Ctesting%3A%3A_universal%3A%3Aunit-testing).

## Used

| Option | Where | Note |
|---|---|---|
| Kotlin, Android Jetpack, Mobile, Mixed (style), Mixed (error handling), Balanced (verbosity) | code.md | Jetpack's Hilt rules left out. |
| Kotlin Defaults, Kotlin Coding Conventions | code.md | |
| ktlint + detekt | code.md, the build | On CI and before every push. |
| Unit, Integration and E2E Testing | code.md, testing.md | Unit testing's "mock everything" and "a test per function" left out. |
| Battery & Performance, Performance Guidelines | code.md, quality.md | Push, GPS, WorkManager and web rules left out; budgets in `plan.md`. |
| Kotlinx Serialization, Result types, OOP design patterns | code.md | |
| Mobile Architecture | code.md | Its deep-link rule left out. |
| GitHub Actions Security | code.md, ci.yml | Actions pinned by commit, read-only permissions. |
| Incremental Development, Agent Safety & Boundaries, Verification Before Done, Code Review Patterns | code.md, CLAUDE.md | |

## Used in effect

| Option | Where |
|---|---|
| Permissions & Privacy | quality.md, Privacy and security: `INTERNET` only, `exported` explicit, no names in logs, backup a deliberate exception. |
| Security Guidelines | quality.md, Input from other apps and Drive: PDFs untrusted and parsed in `:pdf`, copy first, one gate, limits. |
| Offline-First & Sync | data.md, "Everything works in aeroplane mode" (added 2026-12-03), and how the store and sync write. |
| GitHub Actions: Caching & Workflow Optimization | ci.yml: `setup-gradle` caches; the emulator left CI (decisions.md, CI without an emulator), so CI takes about 3.5 minutes. |
| Rules & Context Files | CLAUDE.md, the guidelines and their "Not yet following this", `plan.md`, `decisions.md`. |
| Minimal (documentation) | CLAUDE.md, Code: comments say why, from the musician's side. |
| Subagent Strategy | A review agent per step (memory). |
| Task Decomposition | GitHub milestones with an issue per step (`plan.md`, Way of working). |
| Test-Driven Development | testing.md: a bug fix starts with a failing test; a feature gets its tests in the same step, not necessarily first. |
| Git Conventions (additional rules) | CLAUDE.md, Commits: prefix and one line, one change per commit on `main`, generated files with their change, no rewriting pushed commits, no secrets. Volti's own wording: the builder's single rules only show in its page, not readable outside a browser. |
| User Custom | Volti's own rules live in the repository's guidelines, not on the site. |

## Later

| Option | Where |
|---|---|
| Production Readiness | GitHub milestone "Later: ready for others": release key, Play App Signing, a privacy note. Its server parts (health checks, observability) don't apply. |

## No

| Option | Why |
|---|---|
| Test Coverage & CI | CI runs every check already; testing.md decides what gets a test by what a musician relies on, not by a percentage. |
| GitHub Actions: Workflows, Workflow Conventions, Error Handling | `ci.yml` and `ci-local.sh` mirror each other (CLAUDE.md); that matters more than general conventions. |
| Clean Architecture | Use cases, repositories and mappers would be ceremony in one small module; code.md's Architecture decides. |
| Modular Architecture | One Gradle module by choice; the package boundaries (annotate/, setlist/, the reader's slots) are the modular part. |
| Design Patterns, System Architecture, Fundamentals | General; code.md already says what Volti uses. |
| Planning, Plan Mode Default, Planning & Task Execution, Agentic Planning | Questions at the start of each step (memory) and `plan.md` cover it. |
| Self-Improvement Loop, Task Management, Core Principles, Workflow Orchestration, Demand Elegance, Autonomous Bug Fixing | Generic; bug fixes reproduce first and stay within the guidelines anyway. |
| Memory Bank Pattern, Context Management | Claude Code's memory does this. |
| Analyze | It would mean uploading CLAUDE.md to the site: no project text to an outside service. |
| Additional rule categories other than Git Conventions | Code Style, Error Handling, Testing, Security, Performance, Documentation, Agent Workflow, Context & Memory, Project Management: Volti's guidelines cover each. Deployment, Infrastructure: nothing to deploy. |
| Every other language and runtime (JavaScript, TypeScript, Python, Go, Rust, Java, C#, Swift, Kotlin/Native, Kotlin/JS, and the rest) | Kotlin on Android only. Shell scripts in `scripts/` are too short for rules of their own. |
| Compose Multiplatform, Kotlin Multiplatform, Ktor, Spring Boot | Android only, no server. |
| The other answers to the builder's single choices: Web App, API, CLI, Library (project type); Functional, OOP (style); Try/Catch, Result Types (error handling); Concise, Detailed (verbosity) | One answer per choice: Mobile, Mixed, Mixed, Balanced. Mixed error handling is what the code does: expected failures are sealed types the screen words (`DriveProblem`, `Rejection`, `MarkProblem`), exceptions are caught only at a boundary and turned into one. Try/Catch alone leaves failures untyped; Result Types alone means Kotlin's `Result`/`runCatching`, which also catches `CancellationException` and breaks coroutine cancellation. |
| JUnit 5, Kotlin Testing (MockK, Kotest), Koin | Instrumented tests run on JUnit 4; no mocking library and no DI framework, by choice (code.md). |
| Cloud & Infra: AWS, Azure, GCP, Terraform, Kubernetes | No server, no cloud of its own; Google Cloud only holds the OAuth client for Drive. |
| Docker, Jenkins, GitLab CI/CD, CircleCI, Azure DevOps, Bitbucket Pipelines, Argo CD | CI is GitHub Actions. |
| Deep Linking; Smart Contract, Embedded, Desktop, Game Development Architecture | Volti opens from Share and Open with only. |
| Linear, Jira / ADO Integration | GitHub Issues and milestones instead (2026-12-03, decisions.md): beside the code and CI, closed by a commit, no other service holding project data. New issues go onto the shared Projects board on their own (`board.yml`, from ImreBoersma/projects). |
| Import | The guidelines are the source; nothing to load into the builder. |
