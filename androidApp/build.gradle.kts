// AGP 9: Kotlin is built in, so no org.jetbrains.kotlin.android plugin. KMP and the application plugin
// cannot share a module, hence this separate app module on top of :shared.
plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.roborazzi)
}

// Release version comes from the tag: release.yml passes -Ptillroll.version=1.2.3 (ADR 0070).
// versionCode must only grow, or Android refuses the update: major * 1_000_000 + minor * 1_000 + patch.
val appVersion = providers.gradleProperty("tillroll.version").getOrElse("0.0.1")
val versionParts =
    // No leading zeros: v0.01.0 and v0.1.0 would share a versionCode.
    Regex("""(0|[1-9]\d{0,2})\.(0|[1-9]\d{0,2})\.(0|[1-9]\d{0,2})""")
        .matchEntire(appVersion)
        ?.groupValues
        ?.drop(1)
        ?.map(String::toInt)
        ?: error("tillroll.version must be MAJOR.MINOR.PATCH, got '$appVersion'")

// Self-updater source (ADR 0140): the repository's releases. scripts/self-update-check.sh builds against a local
// server instead (http://10.0.2.2:8765/), which is the only case that allows cleartext traffic.
val updateBaseUrl =
    providers.gradleProperty("tillroll.updateBaseUrl").getOrElse("https://github.com/cef62/tillroll/releases/")

// Keys never live in the repository (ADR 0070): CI writes them from secrets and passes their paths here.
fun env(name: String): String? = providers.environmentVariable(name).orNull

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
        versionCode = versionParts[0] * 1_000_000 + versionParts[1] * 1_000 + versionParts[2]
        versionName = appVersion
        buildConfigField("String", "UPDATE_BASE_URL", "\"$updateBaseUrl\"")
        manifestPlaceholders["cleartext"] = updateBaseUrl.startsWith("http://").toString()
        // Device tests in src/androidTest (step 2A capture, ADR 0080), run by the capture-device workflow.
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    // rules/rules.json ships as the asset rules.json: the Wallet rules (ADR 0080); step 3B adds its refresh.
    sourceSets.getByName("main") {
        assets.directories += rootProject.file("rules").path
    }

    signingConfigs {
        env("TILLROLL_RELEASE_KEYSTORE")?.let { path ->
            create("release") {
                storeFile = file(path)
                // PKCS12 keystores (scripts/make-signing-keys.sh) use one password for the store and the key.
                storePassword = env("TILLROLL_RELEASE_KEYSTORE_PASSWORD")
                keyPassword = env("TILLROLL_RELEASE_KEYSTORE_PASSWORD")
                keyAlias = "tillroll"
            }
        }
        // Fixed debug key, so a newer CI debug build installs over an older one (ADR 0071).
        // Without it (local builds, forks) AGP's per-machine debug key is used.
        env("TILLROLL_DEBUG_KEYSTORE")?.let { path ->
            getByName("debug") {
                storeFile = file(path)
                storePassword = "android"
                keyPassword = "android"
                keyAlias = "androiddebugkey"
            }
        }
    }

    buildTypes {
        // Debug and release install side by side; debug data never mixes with real data (ADR 0071).
        debug {
            applicationIdSuffix = ".debug"
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            // Unsigned when no release key is present: only release.yml builds installable release APKs.
            signingConfig = signingConfigs.findByName("release")
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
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
    implementation(project(":scan"))
    implementation(project(":data"))
    implementation(project(":capture"))
    implementation(project(":updater"))
    implementation(project(":security"))
    implementation(project(":reminders"))
    implementation(project(":spending"))
    implementation(project(":backup"))
    implementation(project(":tripexport"))
    implementation(libs.androidx.activity.compose)
    // Spike 1B scan screen (src/debug): not in release builds. It reads photos through ML Kit directly.
    debugImplementation(libs.kotlinx.serialization.json)
    debugImplementation(libs.mlkit.text.recognition)
    debugImplementation(libs.mlkit.document.scanner)
    // Reminder reboot check (src/debug, ADR 0130): queues a check directly.
    debugImplementation(libs.androidx.work.runtime)

    // UI tests live in src/testDebug: the Compose test activity comes from the debug-only test manifest.
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
    testImplementation(libs.roborazzi.accessibility.check)
    testImplementation(libs.androidx.compose.ui.test.junit4)

    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.kotlin.test)
    // The 2Z gate drives the real app's screens (AppGateDeviceTest).
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
}
