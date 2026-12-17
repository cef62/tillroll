// Step 2A: Google Pay capture logic, platform-free (ADR 0080). The Android listener lives in :androidApp.
plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kotlin.multiplatform.library)
    alias(libs.plugins.kotlin.serialization)
}

kotlin {
    android {
        namespace = "app.tillroll.capture"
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
        minSdk =
            libs.versions.minSdk
                .get()
                .toInt()
        // Tests read the bundled rules file from rules/, so they run on the JVM as Android host tests.
        withHostTest {}
    }

    sourceSets {
        commonMain.dependencies {
            implementation(project(":shared"))
        }
        getByName("androidHostTest").dependencies {
            implementation(libs.kotlin.test)
        }
    }
}
