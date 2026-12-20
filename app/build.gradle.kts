plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "it.alby.clashplanner"
    compileSdk = 36
    buildToolsVersion = "36.0.0"
    defaultConfig {
        applicationId = "it.alby.clashplanner"
        minSdk = 33 // USE_EXACT_ALARM esiste da Android 13
        targetSdk = 36
        versionCode = 12
        versionName = "0.8.0"
    }
    buildTypes {
        // Firma di debug: APK personale, mai pubblicato. Per aggiornarlo serve compilare dallo stesso PC.
        release { signingConfig = signingConfigs.getByName("debug") }
    }
    buildFeatures { compose = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin { compilerOptions { jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17 } }

dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.09.00"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.11.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20250517") // nei test JVM l'org.json di Android è solo uno stub
}
