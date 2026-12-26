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
├── build.gradle.kts               applicationId / SDK 版本 / buildConfig / 依赖（见下）
└── src/main/
    ├── AndroidManifest.xml         MainActivity + ShizukuProvider + 无障碍服务 + 设备管理员接收器
    │                              + PACKAGE_USAGE_STATS 权限声明
    ├── java/com/zjh1934/phoneguard/
    │   ├── MainActivity.kt        自检页：真实状态文本、四个引导按钮、Shizuku 监听器与授权
    │   ├── SelfCheck.kt           四项真实状态读取（Shizuku/无障碍/UsageStats/设备管理员）
    │   ├── GuardAccessibilityService.kt  无障碍服务占位（空实现，仅供状态检测）
    │   └── GuardDeviceAdminReceiver.kt   设备管理员接收器占位（空实现，仅供状态检测）
    └── res/
        ├── layout/activity_main.xml   ScrollView + 自检文本 TextView + 4 个引导 Button
        ├── values/
        │   ├── strings.xml           app_name / 按钮与引导文案
        │   └── styles.xml            Theme.PhoneGuard（AppCompat NoActionBar）
        └── xml/
            ├── accessibility_service_config.xml  无障碍服务最小配置占位
            └── device_admin_policies.xml         设备管理员空策略集占位
```

## 依赖与借鉴来源（本轮新增依赖全部注明来源与用途）

| 依赖 | 来源 | 用途 |
|---|---|---|
| `dev.rikka.shizuku:api:13.1.5` | [RikkaApps/Shizuku-API](https://github.com/RikkaApps/Shizuku-API)，Maven Central，MIT | `Shizuku.pingBinder()` 服务状态、`isPreV11()`、`checkSelfPermission()`、`requestPermission()`、binder 生命周期监听器 |
| `dev.rikka.shizuku:provider:13.1.5` | 同上（官方要求支持 Shizuku 时必加） | 提供 `rikka.shizuku.ShizukuProvider`，Shizuku server 经此送入 binder；AAR 清单自动合并 `API_V23` 权限与 `V3_SUPPORT` 元数据 |
| `androidx.appcompat:appcompat:1.7.0`（原有） | AndroidX | `AppCompatActivity` 宿主 |

**借鉴的开源/官方写法（未引入额外依赖）**

- Shizuku 权限检查与监听器注册/注销：[Shizuku-API README Guide](https://github.com/RikkaApps/Shizuku-API#guide) 与 `demo/.../DemoActivity.java`（`checkPermission(code)`、`addBinderReceivedListenerSticky`、`addBinderDeadListener`、`addRequestPermissionResultListener`）；`ShizukuProvider` 声明取自官方 demo 的 `AndroidManifest.xml`。
- 无障碍是否开启：AOSP `packages/SettingsLib/.../AccessibilityUtils.java#getEnabledServicesFromSettings` 与通行 `isAccessibilityServiceEnabled` 写法（读 `Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES`，按 `ComponentName` 匹配）。
- UsageStats 权限：`AppOpsManager.checkOpNoThrow(OPSTR_GET_USAGE_STATS, ...)` 通行开源写法（对照 AOSP `UsageStatsService#hasPermission` 的 MODE_DEFAULT 回落语义）。
- 设备管理员：Android 官方「通过设备管理政策增强安全性」`isAdminActive` + `ACTION_ADD_DEVICE_ADMIN`/`EXTRA_ADD_EXPLANATION`，以及 AOSP `samples/DataWiper/MyAdmin.java`。

## 关键约定

- 包名固定 `com.zjh1934.phoneguard`，后续不得变更（覆盖安装保数据的前提）。
- `compileSdk 35` / `minSdk 26` / `targetSdk 35`；JDK 17；Gradle 8.9。
- **本轮只做端侧自检真实化，不碰通道**：无指令下发/验签/规则包/中继/归档逻辑；无障碍服务与设备管理员接收器均为空实现占位，无障碍配置不读取窗口内容、不执行手势，设备管理员策略集为空。
- 状态刷新：`onResume()` 重读（从设置页返回）+ Shizuku 三个监听器回调；UI 保持简单占位风格，视觉规格等总工下发。
- 引导落点：无障碍 → `Settings.ACTION_ACCESSIBILITY_SETTINGS`；UsageStats → `Settings.ACTION_USAGE_ACCESS_SETTINGS`；设备管理员 → `DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN`；**Shizuku 无对应系统设置页**，服务未运行则拉起/获取 Shizuku 管理器，已运行未授权则按官方示例一步 `requestPermission`。
- 产物路径：`app/build/outputs/apk/debug/app-debug.apk`（CI artifact 名 `phone-guard-debug-apk`）。

## CI 链路

`push/PR → main` 或 `workflow_dispatch` → `actions/checkout@v4` → `actions/setup-java@v4`(17) → 接受 licenses + runner 预置 `sdkmanager` 装 platform 35 / build-tools 34+35 → `gradle/actions/setup-gradle@v4`(读 wrapper) → `bash ./gradlew --no-daemon --stacktrace assembleDebug`（`set -o pipefail` + `tee build.log`，不依赖 wrapper 脚本执行位）→ 成功上传 `phone-guard-debug-apk`；失败上传 `ci-build-log` 并把关键错误行转成 check-run annotations（供日志正文不可读时诊断）。

## 后续结构预留（尚未建立，建立时更新本文件）

`core/signing`、`core/rules`、`guard/shizuku`、`guard/accessibility`、`guard/usagestats`、`guard/deviceadmin`、`relay/workers`、`fallback/mail`、`wake/ntfy`、`archive/github`、`docs/adr/`。
