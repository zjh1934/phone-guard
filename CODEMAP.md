# CODEMAP · 代码结构地图

与 `STATUS.md` 同轮维护。**代码结构发生变化，必须同步更新本文件。**

## 顶层

```
phone-guard/
├── README.md                      项目简介、架构分层、工程纪律、构建方式
├── STATUS.md                      每轮收工状态：做了什么/验证到哪层/卡在哪/下一步
├── CODEMAP.md                     本文件
├── docs/ARCHITECTURE.md           详细架构、签名规范、链路与里程碑
├── .gitignore                     Android/Gradle 忽略项
├── .github/workflows/android-ci.yml   CI：debug APK 构建 + artifact 上传
├── settings.gradle.kts             插件仓库、依赖仓库、模块包含（:app）
├── build.gradle.kts                根构建：AGP 8.6.1 / Kotlin 2.0.20（apply false）
├── gradle.properties               Gradle JVM 参数、AndroidX 开关
├── gradle/wrapper/                  Gradle 8.9 wrapper（properties + jar）
├── gradlew / gradlew.bat           官方 wrapper 启动脚本（gradlew 已标记可执行）
└── app/                           唯一 Android 模块
```

## app 模块

```
app/
├── build.gradle.kts               applicationId / SDK 版本 / buildConfig / appcompat
└── src/main/
    ├── AndroidManifest.xml         单 Activity 声明（本轮不声明任何权限）
    ├── java/com/zjh1934/phoneguard/
    │   └── MainActivity.kt        自检页占位：包名、版本、构建类型、四大能力与 ntfy 唤醒接入状态
    └── res/
        ├── layout/activity_main.xml   ScrollView + 自检文本 TextView
        └── values/
            ├── strings.xml           app_name
            └── styles.xml            Theme.PhoneGuard（AppCompat NoActionBar）
```

## 关键约定

- 包名固定 `com.zjh1934.phoneguard`，后续不得变更（覆盖安装保数据的前提）。
- `compileSdk 35` / `minSdk 26` / `targetSdk 35`；JDK 17；Gradle 8.7。
- 本轮 **无任何业务代码、无权限声明、无网络访问、无签名密钥**；自检页仅展示占位状态。
- 产物路径：`app/build/outputs/apk/debug/app-debug.apk`（CI artifact 名 `phone-guard-debug-apk`）。

## CI 链路

`push/PR → main` 或 `workflow_dispatch` → `actions/checkout@v4` → `actions/setup-java@v4`(17) → 接受 licenses + runner 预置 `sdkmanager` 装 platform 35 / build-tools 34+35 → `gradle/actions/setup-gradle@v4`(读 wrapper) → `bash ./gradlew --no-daemon --stacktrace assembleDebug`（`set -o pipefail` + `tee build.log`，不依赖 wrapper 脚本执行位）→ 失败上传 `ci-build-log` / 成功上传 `phone-guard-debug-apk`（`actions/upload-artifact@v4`）。

## 后续结构预留（尚未建立，建立时更新本文件）

`core/signing`、`core/rules`、`guard/shizuku`、`guard/accessibility`、`guard/usagestats`、`guard/deviceadmin`、`relay/workers`、`fallback/mail`、`wake/ntfy`、`archive/github`、`docs/adr/`。
