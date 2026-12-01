# Agent Rules Builder: every option, and what fits Volti

Agent Rules Builder (agentrulegen.com) puts together rules for coding agents from a community library. This lists every option its builder offers (read 2026-12-01), which ones Volti's code guideline ([guidelines/code.md](guidelines/code.md)) already uses, and for the rest whether they would help and why.

Since 2026-12-01 code.md also takes in ktlint + detekt (set up in the build), Integration and E2E Testing, Performance Guidelines, Result types, OOP design patterns, GitHub Actions Security, Incremental Development, Agent Safety & Boundaries, Verification Before Done and Code Review Patterns, each adapted, with what it leaves out listed there.

Legend: **Used**: in code.md. **Add**: would help; why given. **Partly**: some rules worth taking, the rest not. **No**: doesn't apply, or goes against a decision in `plan.md` or CLAUDE.md.

The choices that made code.md, as a link: [builder](https://www.agentrulegen.com/builder?language=kotlin&framework=android&projectType=mobile&codingStyle=mixed&naming=camelCase&errorHandling=mixed&options=style_guide%3A%3Akotlin%3A%3Akotlin-defaults%2Cstyle_guide%3A%3Akotlin%3A%3Akotlin-conventions%2Cerror_handling%3A%3A_universal%3A%3Amixed%2Cperformance%3A%3A_universal%3A%3Amobile-battery-perf%2Clibrary%3A%3Akotlin%3A%3Akotlinx-serialization%2Ctesting%3A%3A_universal%3A%3Aunit-testing).

## Recommended additions, in short

1. **ktlint + detekt** (Software Dev, Linter): the one gap code.md names. Formatting and code smells checked by CI instead of by review. Needs a decision in `plan.md` (a new build dependency).
2. **Permissions & Privacy** and **Security Guidelines** (Best Practices, Security): Volti's whole security story is a small reach and untrusted PDFs; rules that keep agents from adding a permission, a network call or a log of a file name are worth having in writing.
3. **Offline-First & Sync** (Best Practices, Architecture: Mobile): what Volti is. The Drive sync, the store, "works in aeroplane mode".
4. **GitHub Actions: Security, Caching & Workflow Optimization** (DevOps): CI is GitHub Actions; pinned actions are done, caching is half done.
5. **Verification Before Done, Agent Safety & Boundaries, Incremental Development, Code Review Patterns** (Workflow & AI): they say in general what CLAUDE.md and the memory already ask (CI green before done, own files only, emulator not the phone, a review per step).
6. **E2E Testing, Integration Testing** (Software Dev, Testing): Volti's instrumented tests are exactly these; rules on keeping them stable (wait for state, find by text, clean up) match lessons learned this month.

## Software Dev

### Language

| Option | Status | Why |
|---|---|---|
| **Kotlin** | Used | The app's only language. |
| JavaScript, TypeScript, Python, Go, Rust, Java, C#, Ruby, PHP, Swift, SQL, C, C++, and 26 more | No | Not in the app. Shell/Bash is used for `scripts/`, but they are short; not worth its own rules. |

### Runtime

| Option | Status | Why |
|---|---|---|
| Kotlin/Native, Kotlin/JS | No | Volti runs on the JVM on Android. |

### Framework

| Option | Status | Why |
|---|---|---|
| **Android Jetpack** | Used | Compose, ViewModel, Navigation, Room, DataStore. Its Hilt rules are left out (code.md). |
| Compose Multiplatform, Kotlin Multiplatform | No | Android only. Would matter only if an iPad version were planned. |
| Ktor, Spring Boot | No | Server frameworks; Volti has no server. |

### Project type, style, error handling, verbosity

| Option | Status | Why |
|---|---|---|
| **Mobile** (project type) | Used | Brought in "Mobile Architecture". |
| Web App, API, CLI, Library | No | |
| **Mixed** (coding style) | Used | Classes for state, plain functions for logic: how `data/` and the ViewModels are split. |
| Functional, OOP | No | Each alone fits only half the code. |
| **Mixed** (error handling) | Used | Typed problems for expected failures, exceptions for the unexpected. |
| Try/Catch, Result Types | No | Mixed covers both. |
| **Balanced** (verbosity) | Used | Concise drops the reasons; Detailed repeats what CLAUDE.md says. |

### Style guide

| Option | Status | Why |
|---|---|---|
| **Kotlin Defaults**, **Kotlin Coding Conventions** (JetBrains) | Used | |

### Linter / formatter

| Option | Status | Why |
|---|---|---|
| ktlint + detekt | **Add** | No formatter or static analysis runs now; conventions are kept by review only. ktlint makes formatting a non-question, detekt catches complexity and smells (long functions, deep nesting) before review. A new dependency: decide in `plan.md` first. |

### Testing

| Option | Status | Why |
|---|---|---|
| **Unit Testing** | Used | Its "mock everything" and "a test per function" are left out (code.md). |
| E2E Testing | **Add** | Volti's Compose UI tests drive whole screens on an emulator: rules on waiting for state rather than sleeping, finding by text or description, and cleaning up only one's own data match what went wrong this month (a test assuming an empty library, a fixed `Thread.sleep`). |
| Integration Testing | **Add** | Room migrations, the Drive store and imports are tested against a real database and files; rules for that level fit. |
| Test Coverage & CI | Partly | CI runs every test; coverage numbers aren't measured. Take the CI rules, skip coverage targets: testing.md decides what gets a test by what a musician relies on, not by a percentage. |
| JUnit 5 | No | Android instrumented tests run on JUnit 4; two frameworks in one module costs more than it brings. |
| Kotlin Testing (JUnit 5, MockK, Kotest) | No | No mocking library by choice (code.md). |

### Performance

| Option | Status | Why |
|---|---|---|
| **Battery & Performance** | Used | Its push, GPS and WorkManager rules are left out (code.md). |
| Performance Guidelines | Partly | General rules (measure before optimising, avoid work on the main thread) fit; web-oriented ones don't. Volti's own budgets are in `plan.md` and testing.md. |

### Libraries

| Option | Status | Why |
|---|---|---|
| **Kotlinx Serialization** | Used | Routes, import batches, setlist skips. |
| Koin | No | No dependency injection framework, by choice. |

## Cloud & Infra

| Option | Status | Why |
|---|---|---|
| Amazon Web Services (CDK, Lambda, API Gateway, S3, ECS, DynamoDB, SQS/SNS, Step Functions, IAM, secrets, deployment, naming, error handling) | No | No server, no cloud of its own. |
| Microsoft Azure (Functions, App Services, naming, Cosmos DB, identity, Entra ID) | No | |
| Google Cloud Platform (Functions, Run, IAM, project hierarchy, Firestore, BigQuery, service accounts) | No | Volti only uses Google's Drive API with the musician's own sign-in, and one Cloud project for the OAuth client. Nothing to deploy there. |
| Terraform (state, modules, secrets, security, style, testing, TFLint) | No | No infrastructure as code. |
| Kubernetes (pods, resources, security, deployment, Helm, probes) | No | |

## DevOps

| Option | Status | Why |
|---|---|---|
| GitHub Actions: Security | **Add** | CI already pins every action by commit and has read-only permissions; rules keep it that way when an agent edits `ci.yml`. |
| GitHub Actions: Caching & Workflow Optimization, CI/CD Pipeline Optimization | **Add** | The instrumented job takes about 6.5 minutes; the emulator snapshot was tried and taken out again (triage.md). Rules on caching are directly useful there. |
| GitHub Actions: Workflows, Workflow Conventions, Error Handling | Partly | Conventions for job names and failure reports; Volti's `ci.yml` and `ci-local.sh` already mirror each other, which matters more than general conventions. |
| Docker, Jenkins, GitLab CI/CD, CircleCI, Azure DevOps Pipelines, Bitbucket Pipelines, Argo CD | No | Not used. |

## Best Practices

### Architecture

| Option | Status | Why |
|---|---|---|
| **Mobile Architecture** | Used | Came with project type Mobile. Its deep-link rule is left out. |
| Offline-First & Sync | **Add** | Volti's core: everything readable offline, Drive synced only while the library shows, downloads taken into the store only when complete. Rules on conflict-free sync and on never losing local data fit how `Syncer` and the store are built. |
| Clean Architecture | Partly | Pure logic in `data/` and ViewModels between it and the screens already follows the idea; full layers (use cases, repositories, mappers) would be ceremony in one small module. |
| Modular Architecture | Partly | One Gradle module by choice; the package rules (annotate/, setlist/ separate, the reader offers slots) are the modular part worth keeping. |
| Production Readiness | Partly | Worth reading before Volti goes to anyone else (a real release key, signing, a privacy note); the server-side parts (health checks, observability) don't apply. |
| Design Patterns, System Architecture, Fundamentals | Partly | General; useful only where they don't add layers. |
| Deep Linking | No | Volti opens from Share and Open with only. |
| Smart Contract, Embedded Systems, Desktop, Game Development Architecture | No | |

### Documentation, security, error handling

| Option | Status | Why |
|---|---|---|
| Minimal (documentation) | Partly | Fits "comments say why"; Volti adds the musician's voice, which no generic rule has. |
| Security Guidelines | **Add** | Untrusted PDFs, OAuth tokens never stored, no network beyond Drive: worth having agents check every change against. |
| Permissions & Privacy | **Add** | No storage or network permission beyond what is decided, no backup, no names in logs (quality.md, messages.md): exactly the area where an agent adding "just one permission" does damage. |
| Try/Catch, Result Types, **Mixed** | Used (Mixed) | |

## Workflow & AI

### Agent workflow

| Option | Status | Why |
|---|---|---|
| Verification Before Done | **Add** | Volti's rule: a step is done when GitHub CI passes on its commit. |
| Agent Safety & Boundaries | **Add** | Other sessions edit the repo: stage only own files, never `git add -A`; tests on the emulator, not on the phone with real data; ask before anything that deletes. |
| Incremental Development | **Add** | Steps and milestones in `plan.md`, one commit per change. |
| Plan Mode Default, Planning, Planning & Task Execution, Agentic Planning | Partly | Questions before each step are asked already (memory); a written plan per step would add little to `plan.md`. |
| Subagent Strategy | Partly | A separate review agent per step is the practice; the rest (fan-out) is rarely needed in one small app. |
| Test-Driven Development | Partly | A bug fix starts with a failing test (testing.md); new features don't have to be test-first. |
| Self-Improvement Loop, Task Management, Core Principles, Workflow Orchestration, Demand Elegance, Autonomous Bug Fixing | Partly | Generic; "autonomous bug fixing" must still reproduce first and stay within these guidelines. |

### Context management

| Option | Status | Why |
|---|---|---|
| Rules & Context Files | **Add** | CLAUDE.md, the guidelines and `plan.md` are Volti's context; rules on keeping them current (the "Not yet following this" lists) fit. |
| Memory Bank Pattern, Context Management | Partly | Claude Code's memory already does this. |

### Project management

| Option | Status | Why |
|---|---|---|
| Code Review Patterns | **Add** | A review per step, the three most serious findings, all fixed. |
| Task Decomposition | Partly | `plan.md` milestones and steps. |
| Linear Integration, Jira / ADO Integration | No | No issue tracker; `plan.md` and `docs/bugs/triage.md` are it. |

## User Custom, Import, Analyze

| Option | Status | Why |
|---|---|---|
| User Custom | Used, in effect | Volti's own rules live in the repository's guidelines, not on the site. |
| Import | No | Would load an existing rules file into the builder; nothing to gain, the guidelines are the source. |
| Analyze | Partly | The site can analyse a rules file; worth a one-off run on CLAUDE.md to spot gaps. |

## Rule categories in the generated file

The builder's "Additional rules" add single rules by category: Code Style, Error Handling, Testing, Security, Performance, Documentation, Git Conventions, Agent Workflow, Context & Memory, Project Management (and Deployment, Infrastructure once Cloud & Infra or DevOps is opened). Worth picking from: **Git Conventions** (Volti uses conventional commit prefixes and one line for the musician), **Security**, and **Documentation**. Deployment and Infrastructure don't apply.
