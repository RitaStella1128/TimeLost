plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
android {
    namespace = "app.rei.timelost"
    compileSdk = 36
    buildToolsVersion = "36.0.0"
    defaultConfig {
        applicationId = "app.rei.timelost"
        minSdk = 29
        targetSdk = 36
        versionCode = 17
        versionName = "2.6"
    }
    signingConfigs {
        // Pinned debug key shared with SmartReply (cert SHA-256 9fd72301...) so reinstalls update in place.
        create("pinned") {
            storeFile = file("/home/hatch/workspace/smart-reply/tools/debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }
    buildTypes {
        debug { signingConfig = signingConfigs.getByName("pinned") }
        release { isMinifyEnabled = false }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}
