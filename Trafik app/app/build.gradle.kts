plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

android {
    namespace = "lt.trafik.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "lt.trafik.app"
        minSdk = 29          // Android 10 or later (scope: Android only)
        targetSdk = 35
        versionCode = 1
        versionName = "0.1"

        // ---- INTEGRATION SWITCHES -------------------------------------------------------
        // USE_FAKE_API is set per flavor below. Override the others with -P, e.g. -PfakeLocation=false.
        // Backend address: 10.0.2.2 is the computer running the emulator. For a phone use -PapiBaseUrl=http://<computer IP>:8080/v1
        buildConfigField("String", "API_BASE_URL", "\"${providers.gradleProperty("apiBaseUrl").getOrElse("http://10.0.2.2:8080/v1")}\"")
        buildConfigField("boolean", "USE_FAKE_LOCATION", providers.gradleProperty("fakeLocation").getOrElse("true"))   // true = always "Vilnius cathedral"
        buildConfigField("boolean", "USE_FAKE_RIDE", "false")      // true = simulated ride; false = real in-ride engine
        // ---- MAP ------------------------------------------------------------------------
        // true = real MapLibre map, false = offline grey placeholder.
        buildConfigField("boolean", "USE_REAL_MAP", "true")
        // Tile source. OpenFreeMap "positron" = free, no API key, light grey (matches the wireframes).
        // Public service "as is": team must confirm the terms, or self-host (spec 4.5.5, scope doc week 1).
        buildConfigField("String", "MAP_STYLE_URL", "\"https://tiles.openfreemap.org/styles/positron\"")
        // ---- TIER SWITCHES (cut rule: drop Tier 3 first, then Tier 2) ---------------------
        buildConfigField("boolean", "TIER2", "true")
        buildConfigField("boolean", "TIER3", "false")
    }

    // live = real backend; demo = sample data and the recorded ride. Both can be installed side by side.
    flavorDimensions += "data"
    productFlavors {
        create("live") {
            dimension = "data"
            isDefault = true
            buildConfigField("boolean", "USE_FAKE_API", "false")
        }
        create("demo") {
            dimension = "data"
            applicationIdSuffix = ".demo"
            buildConfigField("boolean", "USE_FAKE_API", "true")
        }
    }

    buildFeatures { compose = true; buildConfig = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.10.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    debugImplementation("androidx.compose.ui:ui-tooling")

    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.navigation:navigation-compose:2.8.3")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
    implementation("org.jetbrains.kotlinx:kotlinx-datetime:0.6.1")


    // Map (MapLibre Native). If 11.5.2 is not found, use 11.5.1.
    implementation("org.maplibre.gl:android-sdk:11.5.2")
}
