import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// 通道签名密钥（v0.1.18 起）：只从 CI 环境变量或本地 local.properties 读取，绝不写进仓库代码。
// local.properties 已被 .gitignore 的 /local.properties 排除；CI 侧可注入同名 Actions Secret/环境变量。
// 读取后生成 BuildConfig.UPLOAD_SIGN_KEY 供 ChannelConfig 回退使用；未注入时为空串，客户端按未配置降级。
val localProperties = Properties().apply {
    val f = rootProject.file("local.properties")
    if (f.isFile) f.inputStream().use { load(it) }
}
val uploadSignKey = System.getenv("ANSHOU_UPLOAD_SIGN_KEY")?.takeIf { it.isNotBlank() }
    ?: (localProperties.getProperty("ANSHOU_UPLOAD_SIGN_KEY") as String?)?.takeIf { it.isNotBlank() }
    ?: ""

// 签名材料只由 CI Secrets 注入；本地无环境变量时不挂签名，保证 assembleRelease 仍可构建
val releaseKeystoreFile = System.getenv("RELEASE_KEYSTORE_FILE")?.takeIf { it.isNotBlank() }
val releaseSigningReady = listOf(
    "RELEASE_KEYSTORE_PASSWORD",
    "RELEASE_KEY_ALIAS",
    "RELEASE_KEY_PASSWORD",
).all { !System.getenv(it).isNullOrBlank() } && releaseKeystoreFile != null

android {
    namespace = "com.zjh1934.phoneguard"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.zjh1934.phoneguard"
        minSdk = 26
        targetSdk = 35
        // 覆盖安装保数据验证时由 CI 传入不同 versionCode；发版 versionName 与 Release tag 对齐
        versionCode = (project.findProperty("releaseVersionCode") as String?)?.toIntOrNull() ?: 1
        versionName = (project.findProperty("releaseVersionName") as String?) ?: "0.2.2"
        // 只注入值、不注入来源；密钥本体不写进仓库、不进日志、不回显
        val escapedSignKey = uploadSignKey.replace("\\", "\\\\").replace("\"", "\\\"")
        buildConfigField("String", "UPLOAD_SIGN_KEY", "\"$escapedSignKey\"")
    }

    buildFeatures {
        buildConfig = true
        aidl = true // R23：Muse 特权 shell 通道的 IMusePrivileged.aidl
    }

    signingConfigs {
        if (releaseSigningReady) {
            create("release") {
                storeFile = file(releaseKeystoreFile!!)
                storePassword = System.getenv("RELEASE_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("RELEASE_KEY_ALIAS")
                keyPassword = System.getenv("RELEASE_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        debug {
            isDebuggable = true
        }
        release {
            isMinifyEnabled = false
            if (releaseSigningReady) {
                signingConfig = signingConfigs.getByName("release")
            }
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

    // AndroidX core-ktx（Apache-2.0）：FileProvider 分享日志导出文本文件
    implementation("androidx.core:core-ktx:1.13.1")

    // AndroidX SwipeRefreshLayout（Apache-2.0）：规格要求的下拉刷新
    implementation("androidx.swiperefreshlayout:swiperefreshlayout:1.1.0")

    // AndroidX RecyclerView（Apache-2.0）：R20 管控宫格回收结构，只 layout 可见格
    implementation("androidx.recyclerview:recyclerview:1.3.2")

    // OkHttp 4.12.0（square/okhttp，Apache-2.0；传递依赖 Okio 3.6.0 同为 Apache-2.0）：
    // 统一热更新的 HTTPS 下载、超时、连接池与响应体流式读取，替代手写 HttpURLConnection。
    // 借鉴成熟开源客户端而非自搓网络层，来源与用法见 docs/HOT_UPDATE.md 与 CODEMAP.md。
    implementation("com.squareup.okhttp3:okhttp:4.12.0")

    // Shizuku 官方 API（RikkaApps/Shizuku-API，Maven Central，MIT）
    // api：Shizuku/Sui binder 状态、版本与权限检查；provider：官方要求的 ShizukuProvider 支持
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")
}
