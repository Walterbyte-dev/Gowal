
plugins {
    id("com.android.application")
}

val uploadStoreFile = providers.gradleProperty("GOWAL_UPLOAD_STORE_FILE").orNull
val uploadStorePassword = providers.gradleProperty("GOWAL_UPLOAD_STORE_PASSWORD").orNull
val uploadKeyAlias = providers.gradleProperty("GOWAL_UPLOAD_KEY_ALIAS").orNull
val uploadKeyPassword = providers.gradleProperty("GOWAL_UPLOAD_KEY_PASSWORD").orNull
val hasReleaseSigning = listOf(
    uploadStoreFile,
    uploadStorePassword,
    uploadKeyAlias,
    uploadKeyPassword
).all { !it.isNullOrBlank() }

android {
    namespace = "com.gowal.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.gowal.app.parallel"
        minSdk = 26
        targetSdk = 35
        versionCode = 5
        versionName = "1.2.2"
        buildConfigField("String", "DEFAULT_SIGNALING_URL", "\"wss://replace-with-your-server.example/ws\"")
    }

    buildFeatures {
        buildConfig = true
    }

    signingConfigs {
        create("playUpload") {
            if (hasReleaseSigning) {
                storeFile = file(uploadStoreFile!!)
                storePassword = uploadStorePassword
                keyAlias = uploadKeyAlias
                keyPassword = uploadKeyPassword
            }
        }
    }

    buildTypes {
        getByName("release") {
            isMinifyEnabled = false
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("playUpload")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

tasks.configureEach {
    if (name == "bundleRelease" || name == "assembleRelease") {
        doFirst {
            check(hasReleaseSigning) {
                "Configure GOWAL_UPLOAD_STORE_FILE, GOWAL_UPLOAD_STORE_PASSWORD, GOWAL_UPLOAD_KEY_ALIAS, and GOWAL_UPLOAD_KEY_PASSWORD in ~/.gradle/gradle.properties before building a release."
            }
        }
    }
}

dependencies {
    implementation("io.getstream:stream-webrtc-android:1.1.1")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("androidx.activity:activity:1.9.3")
    implementation("com.google.zxing:core:3.5.3")
}
