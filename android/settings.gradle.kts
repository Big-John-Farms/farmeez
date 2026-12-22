pluginManagement {
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}

plugins {
    // Auto-provision JDK toolchains (system JRE has no javac — JRE-only OpenJDK install)
    id("org.gradle.toolchains.foojay-resolver-convention") version "0.8.0"
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "Farmeez Go"
include(":app", ":core-model", ":sync-core")

// Optional local extension modules, when present.
if (file("local-extensions.gradle.kts").exists()) {
    apply(from = "local-extensions.gradle.kts")
}
