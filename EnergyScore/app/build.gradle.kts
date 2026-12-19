plugins {
    id("com.android.application")
    kotlin("android")
}

android {
    namespace = "com.adrian.energyscore"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.adrian.energyscore"
        minSdk = 33 // Wear OS 4+
        targetSdk = 34 // keeps legacy BODY_SENSORS permissions (Wear OS 6 health permissions not needed)
        versionCode = 1
        versionName = "1.0"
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
    implementation(project(":model"))
    implementation(fileTree("libs") { include("*.aar") }) // Samsung Health Sensor SDK (download needs a Samsung login)
    implementation("androidx.health:health-services-client:1.1.0-alpha05")
    implementation("androidx.wear.watchface:watchface-complications-data-source-ktx:1.2.1")
    implementation("androidx.wear.tiles:tiles:1.5.0")
    implementation("androidx.wear.protolayout:protolayout:1.3.0")
    implementation("com.google.guava:guava:33.3.1-android") // ListenableFuture from Health Services
}
