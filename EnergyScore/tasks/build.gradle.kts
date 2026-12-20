import java.util.Properties

plugins {
    id("com.android.application")
    kotlin("android")
    kotlin("plugin.compose")
}

// Google OAuth client, kept out of git: tasks.clientId and tasks.clientSecret in local.properties
val local = Properties().apply {
    rootProject.file("local.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
}

android {
    namespace = "com.adrian.watchtasks"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.adrian.watchtasks"
        minSdk = 33 // Wear OS 4+
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"
        buildConfigField("String", "CLIENT_ID", "\"${local.getProperty("tasks.clientId", "").trim()}\"")
        buildConfigField("String", "CLIENT_SECRET", "\"${local.getProperty("tasks.clientSecret", "").trim()}\"")
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
    buildTypes {
        release { signingConfig = signingConfigs.getByName("debug") }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

dependencies {
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.wear.compose:compose-material3:1.5.6")
    implementation("androidx.wear.compose:compose-navigation:1.5.6")
    implementation("androidx.wear:wear-input:1.2.0") // keyboard / voice input
    implementation("androidx.wear:wear-phone-interactions:1.1.1") // Google sign-in on the paired phone
    testImplementation(kotlin("test-junit"))
    testImplementation("org.json:json:20240303") // Android's own org.json is stubbed in unit tests
}
