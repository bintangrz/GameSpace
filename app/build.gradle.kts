plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "id.gamespace"
    compileSdk = 34

    defaultConfig {
        applicationId = "id.gamespace"
        minSdk = 26
        targetSdk = 34
        versionCode = 2
        versionName = "1.1"
    }

    // Kunci debug TETAP (ada di repo) supaya semua build punya tanda tangan yang sama.
    // Tanpa ini, tiap build di GitHub Actions memakai kunci baru dan tidak bisa menimpa
    // versi lama, serta salinan system (modul KSU) bentrok dengan salinan /data.
    signingConfigs {
        getByName("debug") {
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            // Ditandatangani dengan debug key supaya APK release langsung bisa dipasang.
            signingConfig = signingConfigs.getByName("debug")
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

// Sengaja tanpa dependency: semua UI dibuat dari View bawaan Android.
