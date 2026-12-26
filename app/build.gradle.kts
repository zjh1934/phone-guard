plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.zjh1934.phoneguard"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.zjh1934.phoneguard"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0-m1m2"
    }

    buildFeatures {
        buildConfig = true
    }

    buildTypes {
        debug {
            isDebuggable = true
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
    implementation("androidx.appcompat:appcompat:1.7.0")
}
