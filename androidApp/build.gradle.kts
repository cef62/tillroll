// AGP 9: Kotlin is built in, so no org.jetbrains.kotlin.android plugin. KMP and the application plugin
// cannot share a module, hence this separate app module on top of :shared.
plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.roborazzi)
}

android {
    namespace = "app.tillroll.android"
    compileSdk {
        version =
            release(
                libs.versions.compileSdk
                    .get()
                    .toInt(),
            ) {
                minorApiLevel =
                    libs.versions.compileSdkMinor
                        .get()
                        .toInt()
            }
    }

    defaultConfig {
        applicationId = "app.tillroll"
        minSdk =
            libs.versions.minSdk
                .get()
                .toInt()
        targetSdk =
            libs.versions.targetSdk
                .get()
                .toInt()
        versionCode = 1
        versionName = "0.0.1"
    }

    buildFeatures {
        compose = true
    }

    // Screenshot, navigation and accessibility tests run on the JVM with Robolectric (ADR 0061).
    testOptions {
        unitTests.isIncludeAndroidResources = true
    }
}

// Full assertion messages in the CI log: agent sandboxes cannot download the HTML test reports.
tasks.withType<Test>().configureEach {
    testLogging {
        events("failed")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}

dependencies {
    implementation(project(":shared"))
    implementation(libs.androidx.activity.compose)
    // Spike 1B scan screen (src/debug): not in release builds.
    debugImplementation(libs.kotlinx.serialization.json)
    debugImplementation(libs.mlkit.text.recognition)
    debugImplementation(libs.mlkit.document.scanner)

    // UI tests live in src/testDebug: the Compose test activity comes from the debug-only test manifest.
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
    testImplementation(libs.roborazzi.accessibility.check)
    testImplementation(libs.androidx.compose.ui.test.junit4)
}
