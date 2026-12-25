// Step 2B: scan a paper receipt, read it, pre-fill the expense form and link it to a Google Pay draft.
plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kotlin.multiplatform.library)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.kotlin.serialization)
}

kotlin {
    android {
        namespace = "app.tillroll.scan"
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
    }

    sourceSets {
        commonMain.dependencies {
            // api: the scan screen's public functions take domain types and Compose types from :shared.
            api(project(":shared"))
        }
        androidMain.dependencies {
            // Bundled Latin model: works offline from the first scan, no Play download (ADR 0020).
            implementation(libs.mlkit.text.recognition)
            implementation(libs.mlkit.document.scanner)
            implementation(libs.androidx.activity.compose)
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
        }
        // The Z2 gate checks a confirmed scan against the 2C category learner (ADR 0160).
        getByName("androidHostTest").dependencies {
            implementation(project(":spending"))
        }
    }
}

// Full assertion messages and the receipt-set counts in the CI log. The real set prints counts only, never receipt
// text: the log of this public repository is public (ReceiptSetTest).
tasks.withType<Test>().configureEach {
    testLogging {
        events("failed")
        showStandardStreams = true
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}
