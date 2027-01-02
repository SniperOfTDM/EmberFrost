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

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "EmberfrostCamera"

include(
    ":app",
    ":studio",
    ":core-camera",
    ":core-video",
    ":core-native",
    ":core-gl",
    ":core-ml",
    ":core-storage",
    ":core-field",
    ":core-root"
)
