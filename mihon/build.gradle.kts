plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "app.materialbox.books.mihon"
    compileSdk = 37
    compileSdkMinor = 2
    defaultConfig {
        minSdk = 31
        consumerProguardFiles("consumer-rules.pro")
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

// Everything extensions expect to find in the app.
dependencies {
    api(libs.okhttp)
    api(libs.okhttp.brotli)
    api(libs.okhttp.zstd)
    api(libs.kotlinx.datetime)
    api(libs.xmlutil)
    api(libs.jsoup)
    api(libs.rxjava)
    api(libs.injekt)
    api(libs.kotlinx.coroutines.android)
    api(libs.kotlinx.serialization.json)
    api(libs.kotlinx.serialization.json.okio)
    api(libs.kotlinx.serialization.protobuf)
    api(libs.androidx.preference)
    implementation(libs.androidx.core.ktx)
    implementation(libs.quickjs)
}
