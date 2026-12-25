// Lane T1: trip export (ADR 0170). Templates, exchange rates, CSV and receipt names in common code with host tests;
// the receipt zip, the ECB rate and the screen's state in androidMain. The app shell adds the entry and the share sheet.
// Only the Compose compiler plugin: the Compose Multiplatform plugin adds a resources task that breaks device tests
// (outputDirectory not set) and this module has no resources; Compose libraries come through :shared.
plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kotlin.multiplatform.library)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.compose.compiler)
}

kotlin {
    android {
        namespace = "app.tillroll.tripexport"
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
        // CSV golden files, templates and rates on the JVM.
        withHostTest {}
        // Receipt shrinking needs the real Bitmap codecs (data-device workflow).
        withDeviceTest {
            instrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        }
    }

    sourceSets {
        commonMain.dependencies {
            api(project(":shared"))
        }
        androidMain.dependencies {
            implementation(libs.androidx.activity.compose)
        }
        getByName("androidHostTest").dependencies {
            implementation(libs.kotlin.test)
        }
        getByName("androidDeviceTest").dependencies {
            implementation(libs.kotlin.test)
            implementation(libs.androidx.test.runner)
            implementation(libs.androidx.test.ext.junit)
        }
    }
}
