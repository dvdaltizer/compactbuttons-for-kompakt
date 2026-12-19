import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// To sign releases with your own key, put its passwords in keystore.properties beside it. Git ignores both.
val signing = Properties().apply {
    rootProject.file("keystore.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
}

android {
    namespace = "app.kompaktkeys"
    compileSdk = 35
    defaultConfig {
        applicationId = "app.kompaktkeys"
        minSdk = 28
        targetSdk = 34
        versionCode = 49
        versionName = "1.2.2"
    }
    // Signed with the author's own key when it's present (it isn't in the repository); otherwise with the debug key.
    val keystore = rootProject.file("buttons.keystore")
    signingConfigs {
        create("release") {
            storeFile = keystore
            storePassword = signing.getProperty("storePassword")
            keyAlias = "keys"
            keyPassword = signing.getProperty("keyPassword")
        }
    }
    buildTypes {
        release {
            // R8 takes the app's code to a fraction of its size, and Compose relies on its inlining for speed.
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName(if (signing.isEmpty) "debug" else "release")
        }
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions {
        jvmTarget = "17"
        freeCompilerArgs += listOf("-opt-in=androidx.compose.material3.ExperimentalMaterial3Api")
    }
    buildFeatures { compose = true }
    testOptions { unitTests.isReturnDefaultValues = true; unitTests.isIncludeAndroidResources = true }
    packaging { resources { excludes += listOf("/META-INF/{AL2.0,LGPL2.1}", "META-INF/versions/9/OSGI-INF/MANIFEST.MF") } }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.10.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.core:core-ktx:1.13.1")
    // Mudita Mindful Design: E Ink components, Lato, black and white.
    implementation("com.mudita:MMD:1.0.2")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    // Talking to CompactCast through its media session (the same Media3 version CompactCast uses).
    implementation("androidx.media3:media3-session:1.5.1")
    // About › Buy me a coffee's code, drawn on the phone (the same version CompactClock uses).
    implementation("com.google.zxing:core:3.5.3")
    testImplementation("junit:junit:4.13.2")
    // Rendering the screens at the Kompakt's size in tests (nothing here ships in the app).
    testImplementation("org.robolectric:robolectric:4.13")
    testImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
