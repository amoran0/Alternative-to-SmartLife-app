plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.home.lights"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.home.lights"
        minSdk = 26
        targetSdk = 35
        versionCode = 6
        versionName = "2.2"
        resourceConfigurations += listOf("en", "es")
    }
    buildFeatures { compose = true }
    // Keep the app small: drop the libraries' other languages and the metadata that nothing reads at run time
    dependenciesInfo { includeInApk = false }
    packaging { resources.excludes += listOf("kotlin/**", "META-INF/**", "DebugProbesKt.bin", "kotlin-tooling-metadata.json") }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            signingConfig = signingConfigs.getByName("debug") // Sideloaded app: use your own key to publish it
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.activity:activity-compose:1.9.3")
    // Scrolling widgets on every Android version
    implementation("androidx.core:core-remoteviews:1.1.0")
    testImplementation("junit:junit:4.13.2")
}
