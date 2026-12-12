plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("app.cash.paparazzi")
}

android {
    namespace = "es.davidparamo.zaptv"
    compileSdk = 34
    buildToolsVersion = "34.0.0"

    defaultConfig {
        applicationId = "es.davidparamo.zaptv"
        minSdk = 28
        targetSdk = 34
        versionCode = 48
        versionName = "0.9.2.1"
        // Sin código nativo: no hace falta abiFilters (el aparato es armeabi-v7a).
    }

    signingConfigs {
        create("zaptv") {
            storeFile = file("../keys/zaptv-debug.jks")
            storePassword = "zaptv-debug"
            keyAlias = "zaptv"
            keyPassword = "zaptv-debug"
        }
    }

    buildTypes {
        // R8 en el APK que se instala (debug): quita el código no usado de Media3/Kotlin, sin ofuscar (proguard-rules.pro).
        debug {
            signingConfig = signingConfigs.getByName("zaptv")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("zaptv")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    lint { abortOnError = false }
    buildFeatures {
        aidl = true
    }
}

// Media3 (ExoPlayer) solo para los canales OTT (DASH/HLS/SS + Widevine), con la lógica del addon plugin.video.orange.spain.
// Se fija 1.4.1: es la última compatible con compileSdk 34 / AGP 8.5. Sin analítica ni telemetría.
dependencies {
    val media3 = "1.4.1"
    implementation("androidx.media3:media3-exoplayer:$media3")
    implementation("androidx.media3:media3-exoplayer-dash:$media3")
    implementation("androidx.media3:media3-exoplayer-hls:$media3")
    implementation("androidx.media3:media3-exoplayer-smoothstreaming:$media3")
    // API ocultas (SurfaceControl/SurfaceView.setCornerRadius) para recortar el vídeo del PiP: LSPosed HiddenApiBypass 4.3 (Apache-2.0)
    implementation(files("libs/hiddenapibypass-4.3.aar"))
    testImplementation("junit:junit:4.13.2")
}
