// VPN Client v1 — app module.
// Resep: library tunnel resmi WireGuard dari Maven Central
// (com.wireguard.android:tunnel:1.0.20250531, Apache-2.0).
// Library itu sendiri bytecode Java 17, jadi source/target 17 +
// coreLibraryDesugaring (sesuai docs embedding WireGuard resmi) —
// D8 yang mengubahnya ke DEX, jadi tetap jalan di Android 11.
// Tanpa AndroidX, tanpa Compose, tanpa iklan, tanpa tracker.
plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.muse.vpnclient"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.muse.vpnclient"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        // Kotlin DSL: nama propertinya isCoreLibraryDesugaringEnabled
        // (Groovy: coreLibraryDesugaringEnabled). Nama tanpa "is"
        // menyebabkan "Unresolved reference" di Gradle 8.11.1 —
        // itulah penyebab run 47961217807 gagal.
        isCoreLibraryDesugaringEnabled = true
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    implementation("com.wireguard.android:tunnel:1.0.20250531")
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.0.4")
}
