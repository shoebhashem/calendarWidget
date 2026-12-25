rootProject.name = "CalendarWidget"

pluginManagement {
    repositories {
        google()
        // Google's mirror of Maven Central. Central itself often answers 429 to shared build servers.
        maven("https://maven-central.storage-download.googleapis.com/maven2/")
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        // Google's mirror of Maven Central. Central itself often answers 429 to shared build servers.
        maven("https://maven-central.storage-download.googleapis.com/maven2/")
        mavenCentral()
    }
}

include(":shared")
include(":androidApp")
