// Spike 1C: throwaway comparison of Room 3 and SQLDelight on SQLCipher, a Keystore-wrapped data key and the
// ADR 0006 export layout. Kept as its own module so it never ships in the app; see ADR 0040.
plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kotlin.multiplatform.library)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.sqldelight)
}

kotlin {
    android {
        namespace = "app.tillroll.spike.storage"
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
        withHostTest {}
        // Device tests prove SQLCipher, the Keystore and DocumentFile on a real Android runtime
        // (CI emulator via scripts/spike-1c-device.sh, or the owner's phone over adb).
        withDeviceTest {
            instrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        }
    }

    sourceSets {
        commonMain.dependencies {
            implementation(libs.room3.runtime)
            implementation(libs.kotlinx.coroutines.core)
            implementation(libs.kotlinx.serialization.json)
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
            implementation(libs.kotlinx.coroutines.test)
        }
        androidMain.dependencies {
            implementation(libs.sqldelight.android.driver)
            implementation(libs.sqlcipher.android)
            implementation(libs.androidx.sqlite)
            implementation(libs.androidx.documentfile)
        }
        getByName("androidDeviceTest").dependencies {
            implementation(libs.kotlin.test)
            implementation(libs.kotlinx.coroutines.test)
            implementation(libs.androidx.test.runner)
            implementation(libs.androidx.test.ext.junit)
        }
    }
}

dependencies {
    add("kspAndroid", libs.room3.compiler)
}

sqldelight {
    databases {
        create("SqlDelightDb") {
            packageName.set("app.tillroll.spike.storage.sqldelight")
        }
    }
}

// Generated Room and SQLDelight sources are not ours to format.
ktlint {
    filter {
        exclude { it.file.path.contains("/build/") }
    }
}
