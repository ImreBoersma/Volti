# Volti

Volti is a sheet music reader for Android tablets, for use on a music stand in rehearsals and concerts. It works offline and fast, and it uses little battery. It reads scores from a folder on the device or from Google Drive, and I can annotate them with a pen or a finger.

Volti is written in Kotlin, with Jetpack Compose, Room and DataStore, for Android 14 (API 34) and later. See [plan.md](plan.md) for the priorities and the way of working, and [docs/decisions.md](docs/decisions.md) for the decisions.

## Licence

Volti is licensed under the [Apache License 2.0](LICENSE). Copyright 2026 Imre Boersma.

## Packages and sources

The versions are in [gradle/libs.versions.toml](gradle/libs.versions.toml). `./gradlew :app:dependencies` shows the packages that these bring in.

### In the app

| Package | What Volti uses it for | Licence | Source |
|---|---|---|---|
| AndroidX Core, Activity, Lifecycle, Navigation | the app, its screens and its ViewModels | Apache-2.0 | [androidx/androidx](https://github.com/androidx/androidx) |
| Jetpack Compose (UI, Material 3) | every screen | Apache-2.0 | [androidx/androidx](https://github.com/androidx/androidx) |
| Room | the database | Apache-2.0 | [androidx/androidx](https://github.com/androidx/androidx) |
| DataStore | the settings | Apache-2.0 | [androidx/androidx](https://github.com/androidx/androidx) |
| Ink (authoring, rendering, brush, strokes, geometry, storage) | annotations with a pen or a finger | Apache-2.0 | [androidx/androidx](https://github.com/androidx/androidx) |
| Kotlin standard library | the language | Apache-2.0 | [JetBrains/kotlin](https://github.com/JetBrains/kotlin) |
| kotlinx.coroutines | work off the main thread | Apache-2.0 | [Kotlin/kotlinx.coroutines](https://github.com/Kotlin/kotlinx.coroutines) |
| kotlinx.serialization | backups and Drive responses | Apache-2.0 | [Kotlin/kotlinx.serialization](https://github.com/Kotlin/kotlinx.serialization) |
| ONNX Runtime | runs the OCR models | MIT | [microsoft/onnxruntime](https://github.com/microsoft/onnxruntime) |
| PaddleOCR PP-OCRv5 models (mobile detection, Latin recognition) | reads the first page of a scan | Apache-2.0 | [PaddlePaddle/PaddleOCR](https://github.com/PaddlePaddle/PaddleOCR), [docs/ocr-models.md](docs/ocr-models.md) |
| Material Symbols (paths copied into `VoltiIcons`) | the icons | Apache-2.0 | [google/material-design-icons](https://github.com/google/material-design-icons) |
| Google Play services Auth | sign-in to Google Drive | [Android SDK terms](https://developer.android.com/studio/terms), not open source | [Google Play services setup](https://developers.google.com/android/guides/setup) |

The PDFs are drawn by the platform's `PdfRenderer` (PDFium, part of Android), which is not in the APK.

### To build and test

| Package | What Volti uses it for | Licence | Source |
|---|---|---|---|
| Gradle | the build | Apache-2.0 | [gradle/gradle](https://github.com/gradle/gradle) |
| Android Gradle Plugin | the Android build | Apache-2.0 | [platform/tools/base](https://android.googlesource.com/platform/tools/base) |
| Kotlin Compose and serialization compiler plugins | the build | Apache-2.0 | [JetBrains/kotlin](https://github.com/JetBrains/kotlin) |
| KSP | Room's code generation | Apache-2.0 | [google/ksp](https://github.com/google/ksp) |
| detekt | static analysis | Apache-2.0 | [detekt/detekt](https://github.com/detekt/detekt) |
| ktlint (through detekt) | formatting | MIT | [pinterest/ktlint](https://github.com/pinterest/ktlint) |
| JUnit 4 | unit tests | EPL-1.0 | [junit-team/junit4](https://github.com/junit-team/junit4) |
| AndroidX Test, Espresso, Compose UI Test, Room Testing | instrumented tests | Apache-2.0 | [android/android-test](https://github.com/android/android-test), [androidx/androidx](https://github.com/androidx/androidx) |
| Compose UI Tooling | previews and component shots | Apache-2.0 | [androidx/androidx](https://github.com/androidx/androidx) |
| Paddle2ONNX | converted the OCR models once (not in the build) | Apache-2.0 | [PaddlePaddle/Paddle2ONNX](https://github.com/PaddlePaddle/Paddle2ONNX) |
