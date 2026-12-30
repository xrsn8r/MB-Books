// A made-up Mihon extension, only for tests: scripts/try-app.py adds it to the real app. It's in no release.
plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "app.materialbox.testext"
    compileSdk = 37
    compileSdkMinor = 2
    defaultConfig {
        applicationId = "app.materialbox.testext"
        minSdk = 31
        targetSdk = 36
        versionCode = 3
        versionName = "1.6.3"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

// Like a real one, it brings nothing of its own: all of this has to be in the app.
dependencies { compileOnly(project(":mihon")) }
configurations.matching { it.name.endsWith("RuntimeClasspath") }.configureEach { exclude(group = "org.jetbrains.kotlin") }
