plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// 版本号只认仓库根目录的 VERSION（例如 2.0.1 → versionCode 20001）
val versionText = rootProject.file("VERSION").readText().trim()
val versionNumber = versionText.split('.').map { it.toInt() }.let { it[0] * 10_000 + it[1] * 100 + it[2] }

// 签名与中继地址只从环境变量读（CI Secrets 注入），不写进仓库
val releaseStore = System.getenv("RELEASE_KEYSTORE_FILE")?.takeIf { it.isNotBlank() }
val relayUrl = System.getenv("ANSHOU_RELAY_URL").orEmpty().trim()

android {
    namespace = "com.zjh1934.phoneguard"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.zjh1934.phoneguard"
        minSdk = 30
        targetSdk = 35
        versionCode = versionNumber
        versionName = versionText
        buildConfigField("String", "RELAY_URL", "\"$relayUrl\"")
    }

    buildFeatures {
        aidl = true
        buildConfig = true
    }

    signingConfigs {
        if (releaseStore != null) {
            create("release") {
                storeFile = file(releaseStore)
                storePassword = System.getenv("RELEASE_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("RELEASE_KEY_ALIAS")
                keyPassword = System.getenv("RELEASE_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("release")
        }
    }

    lint {
        checkReleaseBuilds = false
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}

// 拦截页视频直接取素材目录 media/intercept/：往里放新视频，下一版自动带上
val interceptAssets = layout.buildDirectory.dir("generated/interceptAssets")
val copyIntercept = tasks.register<Sync>("copyInterceptVideos") {
    from(rootProject.file("media/intercept")) { include("*.mp4") }
    into(interceptAssets.map { it.dir("intercept") })
}
android.sourceSets.getByName("main").assets.srcDir(interceptAssets)
tasks.named("preBuild") { dependsOn(copyIntercept) }

dependencies {
    // Shizuku（RikkaApps/Shizuku-API，MIT）
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
