// Step 2C: categories that learn from shop names, monthly limits, and the month dashboard. Its own module so the
// parallel Phase 2 lanes do not edit the same files; the app shell wires its screens in (step 2Z).
plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kotlin.multiplatform.library)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.compose.multiplatform)
}

kotlin {
    android {
        namespace = "app.tillroll.spending"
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
        // Runs commonTest on the JVM as Android host tests, part of `check`.
        withHostTest {}
    }

    sourceSets {
        commonMain.dependencies {
            // api: the screens take domain types (Money, Category, Budget) and Compose types.
            api(project(":shared"))
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
            implementation(libs.kotlinx.coroutines.test)
        }
    }
}
