# CODEMAP · 代码结构地图

与 `STATUS.md` 同轮维护。**代码结构发生变化，必须同步更新本文件。**

## 顶层

```
phone-guard/
├── README.md                      项目简介、架构分层、工程纪律、构建与下载方式
├── STATUS.md                      每轮收工状态：做了什么/验证到哪层/卡在哪/下一步
├── CODEMAP.md                     本文件
├── docs/ARCHITECTURE.md           详细架构、签名规范、链路与里程碑
├── docs/RELEASE_NOTES.md          CI 发版时使用的 Release 正文（本版变化 + 真机验证清单）
├── docs/SIGNING.md                公开证书指纹、Secrets 名称、覆盖安装核验命令
├── .gitignore                     Android/Gradle 忽略项 + 签名材料防护
├── .github/workflows/android-ci.yml  CI：debug APK + 签名 release APK + 自动 Release（两个 job）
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
├── build.gradle.kts               applicationId / SDK 版本 / buildConfig / 条件式发布签名 / 依赖
└── src/main/
    ├── AndroidManifest.xml         MainActivity + ShizukuProvider + 无障碍服务 + 设备管理员接收器
    │                              + PACKAGE_USAGE_STATS 权限声明
    ├── java/com/zjh1934/phoneguard/
    │   ├── MainActivity.kt        四页签导航、chip 筛选、真实状态刷新、引导、底部抽屉与锁机层
    │   ├── SelfCheck.kt           四项真实状态读取（Shizuku/无障碍/UsageStats/设备管理员）
    │   ├── GuardAccessibilityService.kt  无障碍服务占位（空实现，仅供状态检测）
    │   └── GuardDeviceAdminReceiver.kt   设备管理员接收器占位（空实现，仅供状态检测）
    └── res/
        ├── layout/
        │   ├── activity_main.xml  顶部标题 + 右上圆形按钮、SwipeRefreshLayout、白胶囊底栏
        │   │                      （四页签图标+文字，选中浅蓝胶囊底）、蓝色圆形主操作键、
        │   │                      动作抽屉 / 日志抽屉 / 锁机层 include
        │   ├── page_status.xml     大状态卡一句人话 + chip 组 + 四项能力行（图标块/状态点/
        │   │                      状态胶囊/引导键）+ 今日娱乐时长 + 当前模式
        │   ├── page_control.xml   chip 组 + 搜索框 + 分组白卡列表 + 名单增删（结构占位）
        │   ├── page_instructions.xml 搜索框 + 分组白卡列表 + 点开日志入口（结构占位）
        │   ├── page_mine.xml      设置类搜索框 + 分组白卡列表（标题+副标题+右箭头，占位）
        │   ├── view_action_sheet.xml 底部抽屉式动作弹窗（立即锁机/申请解锁/重新自检）
        │   ├── view_log_sheet.xml 底部抽屉式指令日志弹窗（结构占位）
        │   └── view_lock_overlay.xml 全屏锁机界面：解锁条件 + 剩余时间 + 申请解锁入口（占位）
        ├── drawable/
        │   ├── bg_card.xml        白卡片圆角 24dp
        │   ├── bg_capsule.xml     白色胶囊底栏
        │   ├── bg_tab_selected.xml 选中项浅蓝胶囊底
        │   ├── bg_small_button.xml 小引导键 / 小入口键
        │   ├── bg_fab.xml         蓝色圆形主操作键
        │   ├── bg_chip.xml / bg_chip_selected.xml chip 未选中 / 选中（蓝边浅蓝底）
        │   ├── bg_circle_button.xml / bg_icon_block.xml / bg_search.xml / bg_sheet.xml
        │   │                      右上圆形按钮 / 行内小圆角图标块 / 搜索框 / 抽屉上圆角
        │   ├── bg_status_pill_ready.xml / bg_status_pill_pending.xml / bg_status_pill_hint.xml
        │   │                      绿=正常 / 橙=待处理 / 灰=提示 状态胶囊
        │   ├── ic_tab_status.xml / ic_tab_control.xml / ic_tab_instructions.xml / ic_tab_mine.xml
        │   │                      四页签自绘矢量图标（不引入图标库）
        │   ├── ic_capability.xml / ic_add.xml / ic_more.xml / ic_search.xml / ic_chevron.xml
        │   │                      图标块 / 主操作键 / 圆形按钮 / 搜索 / 右箭头自绘矢量
        │   └── dot_ready.xml / dot_pending.xml / dot_error.xml  绿/橙/红状态点
        └── values/
            ├── colors.xml         蓝色主题、浅色底、白卡片、状态色与文字色
            ├── dimens.xml         圆角 24dp、字号 17/15/13sp、图标块与圆形键尺寸
            ├── strings.xml        全量人话文案与占位说明
            └── styles.xml         Theme.PhoneGuard（AppCompat DayNight NoActionBar）
```

## 依赖与借鉴来源（新增依赖逐条注明来源与用途）

| 依赖 / action | 来源 | 用途 |
|---|---|---|
| `androidx.swiperefreshlayout:swiperefreshlayout:1.1.0`（本轮新增） | AndroidX，Apache-2.0 | 规格要求的下拉刷新 |
| `dev.rikka.shizuku:api:13.1.5` | [RikkaApps/Shizuku-API](https://github.com/RikkaApps/Shizuku-API)，Maven Central，MIT | `pingBinder()`、`isPreV11()`、`checkSelfPermission()`、`requestPermission()`、binder 生命周期监听器 |
| `dev.rikka.shizuku:provider:13.1.5` | 同上（官方要求支持 Shizuku 时必加） | `rikka.shizuku.ShizukuProvider`，AAR 清单自动合并 `API_V23` 权限与 `V3_SUPPORT` 元数据 |
| `androidx.appcompat:appcompat:1.7.0` | AndroidX | `AppCompatActivity` 宿主 |
| `softprops/action-gh-release@v2`（本轮新增，CI 侧） | [softprops/action-gh-release](https://github.com/softprops/action-gh-release)，MIT | 创建 GitHub Release 并上传 APK 资源 |
| `actions/checkout@v4` / `actions/setup-java@v4` / `gradle/actions/setup-gradle@v4` / `actions/upload-artifact@v4` | GitHub / Gradle 官方 action | 检出、JDK 17、Gradle 缓存、artifact 上传 |

**借鉴的开源/官方写法（未引入额外依赖）**

- Shizuku 权限检查与监听器注册/注销：[Shizuku-API README Guide](https://github.com/RikkaApps/Shizuku-API#guide) 与 `demo/.../DemoActivity.java`；`ShizukuProvider` 声明取自官方 demo 的 `AndroidManifest.xml`。
- 无障碍是否开启：AOSP SettingsLib `AccessibilityUtils#getEnabledServicesFromSettings`（读 `Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES`，按 `ComponentName` 匹配）。
- UsageStats 权限：`AppOpsManager.checkOpNoThrow(OPSTR_GET_USAGE_STATS, ...)` 通行开源写法（对照 AOSP `UsageStatsService#hasPermission` 的 `MODE_DEFAULT` 回落语义）。
- 设备管理员：Android 官方「通过设备管理政策增强安全性」`isAdminActive` + `ACTION_ADD_DEVICE_ADMIN`/`EXTRA_ADD_EXPLANATION`，以及 AOSP `samples/DataWiper/MyAdmin.java`。
- 界面结构（状态点、胶囊底栏、卡片、下拉刷新）用 Android 原生 View + AndroidX SwipeRefreshLayout 实现，未引入 UI 框架或图标库。
- **界面语言参照：FluxDown**（用户提供的视觉参照物，仅用于同构落地：悬浮胶囊四页签、浅蓝选中、独立蓝色圆形主操作键、24dp 白卡片、图标块 + 状态胶囊、顶部标题 + 右上圆形按钮、chip 组、底部抽屉、设置类搜索框 + 分组白卡列表）。仅作视觉参照，**未引入其代码、依赖或素材**；页签图标与行内图标均为本工程自绘矢量 / 文字块，无外部图标库。

## 关键约定

- 包名固定 `com.zjh1934.phoneguard`，后续不得变更（覆盖安装保数据的前提）。
- `compileSdk 35` / `minSdk 26` / `targetSdk 35`；JDK 17；Gradle 8.9。
- 发布签名：`app/build.gradle.kts` 仅在 `RELEASE_KEYSTORE_FILE` 与三个口令/别名环境变量齐备时挂 `signingConfigs.release`；CI Secrets 在 runner 临时目录还原 keystore，仓库不落签名文件与口令。`versionCode`/`versionName` 可由 `-PreleaseVersionCode` / `-PreleaseVersionName` 注入。
- 视觉规格（FluxDown 界面语言）：蓝色主题 + 浅色底、白卡片圆角 24dp、轻阴影；状态色绿=正常 / 橙=待处理 / 灰=提示、异常红；字号 17/15/13sp；顶部大标题左对齐 + 右上圆形图标按钮；白胶囊底栏悬浮安全区上方、四页签图标 + 文字、选中项浅蓝胶囊底；右下独立蓝色圆形主操作键与底栏分离；大圆角白卡内行左侧小圆角图标块、右侧状态胶囊；分段筛选 chip 组选中蓝边浅蓝底；弹窗底部抽屉式；设置类页面搜索框 + 分组白卡列表（标题 + 副标题 + 右箭头）；不堆图标、不放大标题、不做全宽大按钮。
- 状态刷新：`SwipeRefreshLayout` 下拉刷新 + `onResume()` 重读（从设置页返回）+ Shizuku 三个监听器回调；引导一步直达设置，返回自动复检；状态页 chip 组按就绪/待处理过滤四项能力行。
- 四页卡片行同构：状态页 / 管控页 / 指令页 / 我的页 / 动作抽屉的列表行均为「左侧小圆角图标块（浅蓝底单字）→ 标题 + 副标题 → 右侧（状态胶囊 / 小键 / 右箭头）」；图标块与右箭头用 TextView 文字块 / 字符实现，不引入图标库、不堆图标；指令页日志入口为非全宽小键。
- 引导落点：无障碍 → `ACTION_ACCESSIBILITY_SETTINGS`；UsageStats → `ACTION_USAGE_ACCESS_SETTINGS`；设备管理员 → `ACTION_ADD_DEVICE_ADMIN`；**Shizuku 无对应系统设置页**，服务未运行拉起/获取管理器，已运行未授权按官方示例一步 `requestPermission`。
- 管控 / 指令 / 我的三页为结构占位（导航真实可切）；管控页娱乐应用名单增删与指令页日志弹窗是 `MainActivity` 内的本地临时 UI 状态（不持久化、重启不保留），主操作键与全屏锁机界面为 UI 状态占位，**不含通道、规则包、管控业务逻辑**。

## CI 链路与发版链路

`push/PR → main` 或 `workflow_dispatch`；`permissions: contents: write`（打 tag 与发 Release 需要）；`concurrency: phone-guard-ci-${{ github.ref }}`（`cancel-in-progress: false`，串行化同分支运行，避免两个发版 job 争抢同一版本 tag）。

1. **job `build-debug-apk`**：`actions/checkout@v4` → `setup-java@v4`(17) → 接受 licenses + runner 预置 `sdkmanager` 装 platform 35 / build-tools 34+35 → `setup-gradle@v4` → `bash ./gradlew --no-daemon --stacktrace assembleDebug`（`set -o pipefail` + `tee build.log`）→ 成功上传 `phone-guard-debug-apk`；失败上传 `ci-build-log` 并把关键错误行转成 check-run annotations。
2. **job `release`**（`needs` 上一 job，且**仅 push 且 commit message 含 `[release]`**）：全量 checkout → JDK / SDK / Gradle 同上 → 校验四个签名 Secrets 齐备 → 在 `$RUNNER_TEMP` 还原 keystore → 从已有 `v0.*` tag 计算下一版本号（首个 `v0.1.0`，之后补丁位 +1）→ `assembleRelease`（注入 versionCode/versionName）→ `apksigner verify --print-certs` → 用 `-PreleaseVersionCode=2` 再出一版并比对两版证书 SHA-256 与包名（同签名同包名静态验证）→ 复制为 `phone-guard-vX.Y.Z.apk` → `git tag` + push → `softprops/action-gh-release@v2` 以 `docs/RELEASE_NOTES.md` 为正文上传 APK；失败上传 `ci-release-build-log` + 错误注解。

产物路径：debug `app/build/outputs/apk/debug/app-debug.apk`；release `app/build/outputs/apk/release/app-release.apk`；用户下载入口为 **Releases 页**的 `phone-guard-vX.Y.Z.apk`。

## 后续结构预留（尚未建立，建立时更新本文件）

`core/signing`、`core/rules`、`guard/shizuku`、`guard/accessibility`、`guard/usagestats`、`guard/deviceadmin`、`relay/workers`、`fallback/mail`、`wake/ntfy`、`archive/github`、`docs/adr/`。
