plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.psurvival.worker"
    compileSdk = 35

    defaultConfig {
        // Keep the legacy installation untouched; this package can coexist beside it.
        applicationId = "com.psurvival.worker.migrated"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "1.0.0-migration"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }
}
