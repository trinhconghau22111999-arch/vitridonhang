plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Số phiên bản tự tăng theo số lần chạy build trên GitHub Actions.
// Mỗi lần sửa code và push, versionCode tăng lên nên APK mới cài đè được APK cũ.
val buildNumber: Int = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()

android {
    namespace = "com.vitriso.app"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.vitriso.app"
        minSdk = 24
        targetSdk = 34
        versionCode = buildNumber
        versionName = "1.0.$buildNumber"
    }

    // Keystore cố định để các bản build sau cài đè lên bản cũ được
    signingConfigs {
        create("fixed") {
            storeFile = file("vitriso.keystore")
            storePassword = "vitriso123"
            keyAlias = "vitriso"
            keyPassword = "vitriso123"
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("fixed")
        }
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("fixed")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.12.0")
    implementation("androidx.appcompat:appcompat:1.6.1")
    implementation("org.osmdroid:osmdroid-android:6.1.18")
    implementation("com.google.android.gms:play-services-location:21.3.0")
    implementation("com.journeyapps:zxing-android-embedded:4.3.0")
    implementation("androidx.camera:camera-core:1.3.4")
    implementation("androidx.camera:camera-camera2:1.3.4")
    implementation("androidx.camera:camera-lifecycle:1.3.4")
    implementation("androidx.camera:camera-view:1.3.4")
}
