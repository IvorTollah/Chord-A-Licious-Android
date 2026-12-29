plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}
android {
    namespace = "nz.co.chordalicious.app"
    compileSdk = 36
    defaultConfig {
        applicationId = "nz.co.chordalicious.app"
        minSdk = 26
        targetSdk = 36
        versionCode = 59
        versionName = "0.9.31"
        buildConfigField("String", "SERVER", "\"https://chordalicious.co.nz\"")
        buildConfigField("String", "VERSION_LABEL", "\"$versionName\"")        // what the app shows when the logo is tapped
    }
    flavorDimensions += "store"
    productFlavors {
        // F-Droid / GitHub build: payment goes through the website (Stripe). No Google libraries.
        create("foss") { dimension = "store"; buildConfigField("boolean", "PLAY", "false") }
        // Google Play build: subscriptions go through Google Play Billing.
        create("play") { dimension = "store"; buildConfigField("boolean", "PLAY", "true") }
    }
    buildFeatures { compose = true; buildConfig = true }
    buildTypes {
        // Test build for trying features before a release: installs NEXT TO the real app (own name, own data). Add -PtestServer=http://192.168.x.x:8010 to point it at a test copy of the server.
        debug {
            applicationIdSuffix = ".test"
            versionNameSuffix = "-test"
            buildConfigField("String", "VERSION_LABEL", "\"${defaultConfig.versionName}-test${project.findProperty("testNum") ?: ""}\"")
            (project.findProperty("testServer") as String?)?.let { buildConfigField("String", "SERVER", "\"$it\"") }
        }
        release { isMinifyEnabled = gradle.startParameter.taskNames.any { it.contains("Play", ignoreCase = true) }; proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro") } }   // R8 is switched on for the Play flavour only (below); the F-Droid build stays plain and reproducible
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
    dependenciesInfo { includeInApk = false; includeInBundle = false }   // F-Droid: no signed dependency blob
}
dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.05.00"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    "playImplementation"("com.android.billingclient:billing-ktx:8.0.0")
    "playImplementation"("com.google.android.gms:play-services-cast-framework:21.5.0")
    "playImplementation"("androidx.mediarouter:mediarouter:1.7.0")
    testImplementation("junit:junit:4.13.2")
}
