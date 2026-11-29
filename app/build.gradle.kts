plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    signingConfigs {
        create("migrationRelease") {
            val keyFile = System.getenv("ANDROID_KEYSTORE_FILE")
            if (!keyFile.isNullOrBlank()) {
                storeFile = file(keyFile)
                storePassword = System.getenv("ANDROID_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("ANDROID_KEY_ALIAS")
                keyPassword = System.getenv("ANDROID_KEY_PASSWORD")
            }
        }
    }

    namespace = "com.psurvival.worker"
    compileSdk = 35

    defaultConfig {
        // Keep the legacy installation untouched; this package can coexist beside it.
        applicationId = "com.psurvival.worker.migrated"
        minSdk = 26
        targetSdk = 35
        versionCode = 3
        versionName = "1.0.2-migration-ocr"
    }

    buildTypes {
        getByName("release") {
            signingConfig = signingConfigs.getByName("migrationRelease")
            isMinifyEnabled = false
        }
    }

    buildTypes {\n        getByName("release") {\n            signingConfig = signingConfigs.getByName("migrationRelease")\n            isMinifyEnabled = false\n        }\n    }\n\n    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }
}
