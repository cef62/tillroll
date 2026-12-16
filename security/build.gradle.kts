// Step 2D: the app lock behind the :shared AppLock interface (ADR 0110). Android only: Keystore and BiometricPrompt.
plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kotlin.multiplatform.library)
}

kotlin {
    android {
        namespace = "app.tillroll.security"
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
        // The lock logic and password hashing are plain JVM code: tested on the host (`testAndroidHostTest`).
        withHostTest {}
    }

    sourceSets {
        androidMain.dependencies {
            implementation(project(":shared"))
        }
        getByName("androidHostTest").dependencies {
            implementation(libs.kotlin.test)
        }
    }
}
