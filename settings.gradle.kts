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

rootProject.name = "pons-cast"

// protocol: reines Kotlin (JVM), von beiden Apps genutzt und ohne Android testbar.
// update:   Android-Bibliothek für das Auto-Update aus den GitHub-Releases.
// receiver: App für den Android-TV. sender: App für Tablet und Handy.
// dist:     sammelt die APKs und AABs beider Apps für den Gruppen-Workflow (docs/releasing.md).
include(":protocol", ":update", ":receiver", ":sender", ":dist")
