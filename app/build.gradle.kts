// The Compose BOM is declared again for androidTest, a separate classpath that needs it for its own versions.
// The test manifest is declared one time for each build type that the tests can run against.
@file:Suppress("AvoidDuplicateDependencies")

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.androidx.room)
    alias(libs.plugins.detekt)
}

room {
    // Kept in git: each new version's schema is what a migration is written and tested against.
    schemaDirectory("$projectDir/schemas")
}

android {
    namespace = "nl.imreboersma.volti"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "nl.imreboersma.volti"
        minSdk = 34
        targetSdk = 37
        versionCode = 1
        versionName = "1.0"

        // Ours. The tests read English in every device language.
        testInstrumentationRunner = "nl.imreboersma.volti.VoltiTestRunner"

        // Only 64-bit ARM: every device from API 34 that Volti is for. ONNX Runtime's other ABIs are about 40 MB.
        // ChromeOS on x86_64 is left out on purpose until milestone 20 decides it with the APK size (#106).
        ndk {
            //noinspection ChromeOsAbiSupport
            abiFilters += "arm64-v8a"
        }
    }

    buildTypes {
        // Separate app ID, so debug builds and tests never touch the folder grant of the rehearsal build.
        debug {
            applicationIdSuffix = ".debug"
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            // Project rules, if we ever need them, go in src/main/keepRules/. AGP finds them there.
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
        // The instrumented tests run against this. R8 runs as in release, so a missing keep rule fails a test, not
        // a rehearsal. It has the app ID and signing of debug, so it uses the folder grant of debug on the tablet. Not
        // debuggable, because R8 only optimises (merges, inlines, strips Log.d) a build that is not, as in release.
        // Keep rules for what only the tests use are in src/minified/keepRules/, from scripts/trace-test-references.sh.
        create("minified") {
            initWith(getByName("debug"))
            isDebuggable = false
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            testProguardFiles("src/androidTest/test-rules.pro")
            matchingFallbacks += "debug"
        }
    }
    // Minified by default, also on CI. For a quicker local run: -Pvolti.testBuildType=debug (connectedDebugAndroidTest).
    testBuildType = providers.gradleProperty("volti.testBuildType").getOrElse("minified")
    // The native libraries (AndroidX, ONNX Runtime) are already stripped. Without an NDK, AGP would only warn that it
    // cannot strip them again.
    packaging {
        jniLibs {
            keepDebugSymbols += "**/*.so"
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        aidl = true
        buildConfig = true
    }
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.core.ktx)
    implementation(libs.onnxruntime.android)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.room.runtime)
    ksp(libs.androidx.room.compiler)
    implementation(libs.play.services.auth)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.androidx.ink.authoring)
    implementation(libs.androidx.ink.rendering)
    implementation(libs.androidx.ink.brush)
    implementation(libs.androidx.ink.strokes)
    implementation(libs.androidx.ink.geometry)
    implementation(libs.androidx.ink.storage)

    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.room.testing)
    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    // The Compose tests need its test activity in the build they run against, which is the minified one.
    "minifiedImplementation"(libs.androidx.compose.ui.test.manifest)
}

// Static analysis and formatting (docs/guidelines/code.md): detekt's own rules on top of its defaults, and ktlint's
// rules through its wrapper. Every finding fails the build. There is no baseline. A finding kept on purpose gets a
// suppression where it is, with the reason.
detekt {
    buildUponDefaultConfig = true
    config.setFrom(rootProject.file("config/detekt/detekt.yml"))
    // Paths in the reports start at the root of the repository, because code scanning needs them so.
    basePath = rootProject.layout.projectDirectory
    source.setFrom("src/main/java", "src/test/java", "src/androidTest/java")
}

// ktlint reads .editorconfig. A change there (a column width, a rule) must run the check again, not use the cache.
tasks.withType<dev.detekt.gradle.Detekt>().configureEach {
    inputs.file(rootProject.file(".editorconfig")).withPathSensitivity(PathSensitivity.RELATIVE)
}

dependencies {
    detektPlugins(libs.detekt.ktlint.wrapper)
}
