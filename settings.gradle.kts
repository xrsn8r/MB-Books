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

rootProject.name = "MaterialBoxBooks"
include(":app")
// What Mihon extensions expect to find in the app (mihon/README.md).
include(":mihon")
// A made-up extension for tests.
include(":testext")
