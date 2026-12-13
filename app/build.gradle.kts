plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "id.monarch.launcherapi"
    compileSdk = 34

    defaultConfig {
        applicationId = "id.monarch.launcherapi"
        minSdk = 26
        targetSdk = 34
        versionCode = 1
        versionName = "1.0"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}

// Sengaja tanpa dependensi eksternal: UI pakai framework Android,
// server HTTP pakai ServerSocket sendiri, JSON pakai org.json bawaan.
dependencies {
}
