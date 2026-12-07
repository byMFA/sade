plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "dev.sade.wear"
    compileSdk = 35
    defaultConfig {
        applicationId = "dev.sade.app"
        minSdk = 30
        targetSdk = 35
        versionCode = 18
        versionName = "0.9.2"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildTypes {
        release {
            isDebuggable = false
            isMinifyEnabled = false
            // The phone and existing private installations use this same certificate.
            signingConfig = signingConfigs.getByName("debug")
        }
    }
}

dependencies {
    implementation(project(":core"))
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("com.google.android.gms:play-services-wearable:19.0.0")
    implementation("androidx.wear.tiles:tiles:1.6.2")
    implementation("androidx.wear:wear-phone-interactions:1.0.0")
    implementation("androidx.wear.protolayout:protolayout:1.4.2")
    implementation("androidx.concurrent:concurrent-futures:1.3.0")
}
