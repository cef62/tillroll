rootProject.name = "tillroll"

pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

include(":shared", ":data", ":security", ":spending", ":capture", ":reminders", ":updater", ":scan", ":backup", ":tripexport", ":androidApp")
