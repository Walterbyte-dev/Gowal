
plugins {
    id("com.android.application")
}

android {
    namespace = "com.visionpartage.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.visionpartage.app.parallel"
        minSdk = 26
        targetSdk = 35
        versionCode = 4
        versionName = "1.2.1"
        buildConfigField("String", "DEFAULT_SIGNALING_URL", "\"wss://replace-with-your-server.example/ws\"")
    }

    buildFeatures {
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation("io.getstream:stream-webrtc-android:1.1.1")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("androidx.activity:activity:1.9.3")
}
