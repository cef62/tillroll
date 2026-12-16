// Step 2.0a: the encrypted store behind the :shared repository interfaces (ADR 0040, 0052).
plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kotlin.multiplatform.library)
    alias(libs.plugins.ksp)
    alias(libs.plugins.room3)
}

kotlin {
    android {
        namespace = "app.tillroll.data"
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
        // SQLCipher and the Keystore need a real Android runtime: tests run on an emulator (data-device workflow).
        withDeviceTest {
            instrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        }
    }

    sourceSets {
        commonMain.dependencies {
            implementation(project(":shared"))
            implementation(libs.room3.runtime)
        }
        androidMain.dependencies {
            implementation(libs.sqlcipher.android)
            implementation(libs.androidx.sqlite)
        }
        getByName("androidDeviceTest").dependencies {
            implementation(libs.kotlin.test)
            implementation(libs.androidx.test.runner)
            implementation(libs.androidx.test.ext.junit)
        }
    }
}

dependencies {
    add("kspAndroid", libs.room3.compiler)
}

// Committed: CI fails when the schema changes without a new version (scripts/gate.sh).
room3 {
    schemaDirectory("$projectDir/schemas")
}

// Generated Room sources are not ours to format.
ktlint {
    filter {
        exclude { it.file.path.contains("/build/") }
    }
}
