// AGP 9: Kotlin is built in, so no org.jetbrains.kotlin.android plugin. KMP and the application plugin
// cannot share a module, hence this separate app module on top of :shared.
plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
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

    buildTypes {
        // Spike 1B only, removed before merge: installs next to the 1A build (app.tillroll), whose 7-day Wallet log an
        // uninstall would wipe.
        debug { applicationIdSuffix = ".scan1b" }
    }

    buildFeatures {
        compose = true
    }
}

dependencies {
    implementation(project(":shared"))
    implementation(libs.androidx.activity.compose)
    // Spike 1B scan screen (src/debug): not in release builds.
    debugImplementation(libs.kotlinx.serialization.json)
    debugImplementation(libs.mlkit.text.recognition)
    debugImplementation(libs.mlkit.document.scanner)
}
