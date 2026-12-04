plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val targetAbi = providers.gradleProperty("targetAbi").orNull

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

    buildFeatures {
        buildConfig = true
    }

    defaultConfig {
        // Preserve the parallel installation and require an in-place upgrade of this package only.
        applicationId = "com.psurvival.worker.migrated"
        minSdk = 26
        targetSdk = 35
        versionCode = 15
        versionName = "1.0.14-pns-sentinel"
        if (!targetAbi.isNullOrBlank()) {
            ndk {
                abiFilters.add(targetAbi)
            }
        }
        buildConfigField("String", "SUPABASE_URL", "\"https://xevqbgjtxuveeqaiacvm.supabase.co\"")
        buildConfigField("String", "SUPABASE_PUBLISHABLE_KEY", "\"sb_publishable_SJMrOazzL4h91DQ2nQaeaQ_FRyGSP7Y\"")
    }

    buildTypes {
        getByName("release") {
            signingConfig = signingConfigs.getByName("migrationRelease")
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

dependencies {
    implementation("cz.adaptech.tesseract4android:tesseract4android:4.9.0")
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.21.1")
    // QuickBird documents 4.5.3.0 as the fixed artifact; 4.5.3 has Android native-load failures.
    implementation("com.quickbirdstudios:opencv:4.5.3.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
