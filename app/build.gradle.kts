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

    // Shizuku 官方 API（RikkaApps/Shizuku-API，Maven Central，MIT）
    // api：Shizuku/Sui binder 状态、版本与权限检查；provider：官方要求的 ShizukuProvider 支持
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")
}
