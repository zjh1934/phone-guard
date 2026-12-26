# CODEMAP · 代码结构地图

与 `STATUS.md` 同轮维护。**代码结构发生变化，必须同步更新本文件。**

## 顶层

```
phone-guard/
├── README.md                      项目简介（中文名琳守）、架构分层、工程纪律、构建与下载方式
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
    ├── AndroidManifest.xml         GuardApp + MainActivity + 自适应图标 + ShizukuProvider
    │                              + FileProvider + 无障碍服务 + 设备管理员接收器
    │                              + PACKAGE_USAGE_STATS 权限声明
    ├── java/com/zjh1934/phoneguard/
    │   ├── GuardApp.kt            应用入口：崩溃日志接管、应用启动守护日志、14 天窗口清理
    │   ├── MainActivity.kt        四页签导航、chip 筛选、真实状态刷新、引导、底部抽屉、
    │   │                          名单勾选、指令记录列表、日志导出、我的页四行点击
    │   ├── LocalLog.kt            本地日志：指令/守护/崩溃三层、按天分文件、14 天环形保留、导出文本
    │   ├── EntertainmentApps.kt   内置娱乐包名表 + 勾选名单持久化（SharedPreferences）+ 已安装应用查询
    │   ├── UsageStatsReader.kt    UsageStats 今日娱乐时长统计与格式化
    │   ├── SelfCheck.kt           四项真实状态读取（Shizuku/无障碍/UsageStats/设备管理员）
    │   ├── GuardAccessibilityService.kt  无障碍服务（空实现，仅供状态检测）
    │   └── GuardDeviceAdminReceiver.kt   设备管理员接收器（空实现，仅供状态检测）
    └── res/
        ├── layout/
        │   ├── activity_main.xml  顶部标题 + 右上圆形按钮、SwipeRefreshLayout、白胶囊底栏
        │   │                      （正式图标 + 文字，浅蓝选中）、蓝色圆形锁键、
        │   │                      动作抽屉 / 锁机层 include
        │   ├── page_status.xml     大状态卡一句人话 + chip 组 + 四项能力行（图标块/状态点/
        │   │                      状态胶囊/引导键）+ 今日娱乐时长 + 当前模式（日常）
        │   ├── page_control.xml   chip 组 + 分组白卡（娱乐应用名单增删）+ 规则分组
        │   ├── page_instructions.xml 分组白卡 + 本地指令日志记录列表 + 空状态
        │   ├── page_mine.xml      分组白卡列表四行（通道/规则包/日志导出/关于），均可点
        │   ├── view_action_sheet.xml 底部抽屉：立即锁机 / 申请解锁 / 专注模式
        │   └── view_lock_overlay.xml 全屏锁机界面：解锁条件 + 剩余时间 + 申请解锁入口
        ├── drawable/
        │   ├── ic_launcher_foreground.xml / ic_launcher_background.xml
        │   │                      Logo 自适应图标前景（盾牌+心+锁孔）/ 蓝色背景，108dp 网格
        │   ├── ic_fab_lock.xml    主操作键内白色锁矢量
        │   ├── ic_tab_status.xml / ic_tab_control.xml / ic_tab_instructions.xml / ic_tab_mine.xml
        │   │                      正式页签矢量：盾牌 / 锁 / 纸飞机 / 人像
        │   ├── bg_card.xml        白卡片圆角 24dp
        │   ├── bg_capsule.xml     白色胶囊底栏
        │   ├── bg_tab_selected.xml 选中项浅蓝胶囊底
        │   ├── bg_small_button.xml 小引导键 / 小入口键
        │   ├── bg_fab.xml         蓝色圆形主操作键
        │   ├── bg_chip.xml / bg_chip_selected.xml chip 未选中 / 选中（蓝边浅蓝底）
        │   ├── bg_circle_button.xml / bg_icon_block.xml / bg_sheet.xml
        │   │                      右上圆形按钮 / 行内小圆角图标块 / 抽屉上圆角
        │   ├── bg_status_pill_ready.xml / bg_status_pill_pending.xml / bg_status_pill_hint.xml
        │   │                      绿=正常 / 橙=待处理 / 灰=提示 状态胶囊
        │   ├── ic_capability.xml / ic_more.xml / ic_chevron.xml  自绘辅助矢量
        │   └── dot_ready.xml / dot_pending.xml / dot_error.xml  绿/橙/红状态点
        ├── mipmap-anydpi-v26/ic_launcher.xml / ic_launcher_round.xml
        │                      自适应启动图标（前景 + 背景）
        ├── mipmap/ic_launcher.png / ic_launcher_round.png
        │                      默认密度 PNG，用代码按矢量设计渲染，小尺寸可辨认
        ├── xml/
        │   ├── file_paths.xml     FileProvider 分享路径（cache-path: export/）
        │   ├── accessibility_service_config.xml  无障碍服务自检配置
        │   └── device_admin_policies.xml         设备管理员策略声明
        └── values/
            ├── colors.xml         蓝色主题、浅色底、白卡片、状态色与文字色
            ├── dimens.xml         圆角 24dp、字号 17/15/13sp、图标块与圆形键尺寸
            ├── strings.xml        全量人话文案（app_name=琳守）
            └── styles.xml         Theme.PhoneGuard（AppCompat DayNight NoActionBar）
```

## 内置娱乐应用包名表

`EntertainmentApps.kt` 的 `BUILT_IN` 是本轮内置的常见娱乐应用包名表，**只有包名、无外部素材**，来源为各应用公开的包名常识，用于 UsageStats 统计口径；用户从已安装应用勾选的名单存于 `SharedPreferences(entertainment_apps)`，两者取并集为 `effective()` 统计口径。后续如需扩充只改 `BUILT_IN` 与用户名单，不动统计逻辑。

| 包名 | 应用 | 包名 | 应用 |
|---|---|---|---|
| `com.ss.android.ugc.aweme` | 抖音 | `com.ss.android.ugc.aweme.lite` | 抖音极速版 |
| `com.smile.gifmaker` | 快手 | `com.kuaishou.nebula` | 快手极速版 |
| `tv.danmaku.bili` | 哔哩哔哩 | `com.google.android.youtube` | YouTube |
| `com.qiyi.video` | 爱奇艺 | `com.tencent.qqlive` | 腾讯视频 |
| `com.youku.phone` | 优酷 | `com.mgtv.mobile` | 芒果 TV |
| `com.sina.weibo` | 微博 | `com.xingin.xhs` | 小红书 |
| `com.zhihu.android` | 知乎 | `com.tencent.mm` | 微信 |
| `com.tencent.mobileqq` | QQ | `com.netflix.mediaclient` | Netflix |
| `com.tencent.tmgp.pubgmhd` | 和平精英 | `com.tencent.tmgp.sgame` | 王者荣耀 |
| `com.miHoYo.Yuanshen` | 原神 | `com.supercell.clashofclans` | 部落冲突 |

统计实现：`UsageStatsReader.todayEntertainmentMinutes()` 用 `UsageStatsManager.queryUsageStats(INTERVAL_DAILY, 今日0点, 当前)` 累加命中包名 `totalTimeInForeground`，换算为分钟；使用前先由 `SelfCheck.read()` 确认使用情况访问已授权，未授权时状态页显示「需要开启使用情况访问」。

## 依赖与借鉴来源（新增依赖逐条注明来源与用途）

| 依赖 / action | 来源 | 用途 |
|---|---|---|
| `androidx.core:core-ktx:1.13.1`（本轮新增） | AndroidX，Apache-2.0 | `FileProvider` 生成日志导出 txt 的 content URI 供 `ACTION_SEND` 分享 |
| `androidx.swiperefreshlayout:swiperefreshlayout:1.1.0` | AndroidX，Apache-2.0 | 下拉刷新 |
| `dev.rikka.shizuku:api:13.1.5` | [RikkaApps/Shizuku-API](https://github.com/RikkaApps/Shizuku-API)，Maven Central，MIT | `pingBinder()`、`isPreV11()`、`checkSelfPermission()`、`requestPermission()`、binder 生命周期监听器 |
| `dev.rikka.shizuku:provider:13.1.5` | 同上（官方要求支持 Shizuku 时必加） | `rikka.shizuku.ShizukuProvider`，AAR 清单自动合并 `API_V23` 权限与 `V3_SUPPORT` 元数据 |
| `androidx.appcompat:appcompat:1.7.0` | AndroidX | `AppCompatActivity` 宿主 |
| `softprops/action-gh-release@v2` | [softprops/action-gh-release](https://github.com/softprops/action-gh-release)，MIT | 创建 GitHub Release 并上传 APK 资源 |
| `actions/checkout@v4` / `actions/setup-java@v4` / `gradle/actions/setup-gradle@v4` / `actions/upload-artifact@v4` | GitHub / Gradle 官方 action | 检出、JDK 17、Gradle 缓存、artifact 上传 |

**借鉴的开源/官方写法（未引入额外依赖）**

- Shizuku 权限检查与监听器注册/注销：[Shizuku-API README Guide](https://github.com/RikkaApps/Shizuku-API#guide) 与 `demo/.../DemoActivity.java`；`ShizukuProvider` 声明取自官方 demo 的 `AndroidManifest.xml`。
- 无障碍是否开启：AOSP SettingsLib `AccessibilityUtils#getEnabledServicesFromSettings`（读 `Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES`，按 `ComponentName` 匹配）。
- UsageStats 权限：`AppOpsManager.checkOpNoThrow(OPSTR_GET_USAGE_STATS, ...)` 通行开源写法（对照 AOSP `UsageStatsService#hasPermission` 的 `MODE_DEFAULT` 回落语义）；时长读取用 Android 官方 `UsageStatsManager` API。
- 设备管理员：Android 官方「通过设备管理政策增强安全性」`isAdminActive` + `ACTION_ADD_DEVICE_ADMIN`/`EXTRA_ADD_EXPLANATION`，以及 AOSP `samples/DataWiper/MyAdmin.java`。
- 文件分享：Android 官方 `FileProvider` + `Intent.createChooser(ACTION_SEND)`；`cache-path` 限定在 `cacheDir/export/`。
- 崩溃捕获：`Thread.setDefaultUncaughtExceptionHandler` 通行写法，记录后交回系统默认处理器。
- 界面结构（状态点、胶囊底栏、卡片、下拉刷新）用 Android 原生 View + AndroidX SwipeRefreshLayout 实现，未引入 UI 框架或图标库。
- **界面语言参照：FluxDown**（用户提供的视觉参照物，仅用于同构落地：悬浮胶囊四页签、浅蓝选中、独立蓝色圆形主操作键、24dp 白卡片、图标块 + 状态胶囊、顶部标题 + 右上圆形按钮、chip 组、底部抽屉）。仅作视觉参照，**未引入其代码、依赖或素材**；Logo、页签图标与行内图标均为本工程自绘矢量 / 文字块，无外部图标库。

## 关键约定

- 中文名固定「琳守」（桌面显示名、关于页、README 标题）；包名固定 `com.zjh1934.phoneguard`、英文仓名 `phone-guard`，后续不得变更（覆盖安装保数据的前提）。
- `compileSdk 35` / `minSdk 26` / `targetSdk 35`；JDK 17；Gradle 8.9；默认 `versionName=0.1.3`，关于页读 `BuildConfig.VERSION_NAME`。
- 发布签名：`app/build.gradle.kts` 仅在 `RELEASE_KEYSTORE_FILE` 与三个口令/别名环境变量齐备时挂 `signingConfigs.release`；CI Secrets 在 runner 临时目录还原 keystore，仓库不落签名文件与口令。`versionCode`/`versionName` 可由 `-PreleaseVersionCode` / `-PreleaseVersionName` 注入。
- 视觉规格（FluxDown 界面语言）：蓝色主题 + 浅色底、白卡片圆角 24dp、轻阴影；状态色绿=正常 / 橙=待处理 / 灰=提示、异常红；字号 17/15/13sp；顶部大标题左对齐 + 右上圆形图标按钮；白胶囊底栏悬浮安全区上方、四页签正式图标 + 文字、选中项浅蓝胶囊底；右下独立蓝色圆形锁键与底栏分离；大圆角白卡内行左侧小圆角图标块、右侧状态胶囊；分段筛选 chip 组选中蓝边浅蓝底；弹窗底部抽屉式；不堆图标、不放大标题、不做全宽大按钮。**四页顶部搜索框按本轮写死要求移除。**
- 四页卡片行同构：状态页 / 管控页 / 指令页 / 我的页 / 动作抽屉的列表行均为「左侧小圆角图标块（浅蓝底单字）→ 标题 + 副标题 → 右侧（状态胶囊 / 小键 / 右箭头）」；图标块与右箭头用 TextView 文字块 / 字符实现，不引入图标库、不堆图标。
- 状态刷新：`SwipeRefreshLayout` 下拉刷新 + `onResume()` 重读（从设置页返回）+ Shizuku 三个监听器回调；引导一步直达设置，返回自动复检；状态页 chip 组按就绪/待处理过滤四项能力行。
- 主操作键语义：蓝色圆形键内放锁图标，点击弹出底部抽屉「立即锁机 / 申请解锁 / 专注模式」；本轮只做 UI 与点击反馈（Toast + 指令层日志 + 锁机界面），管控业务后续轮次接入。
- 本地日志：三层写入 `filesDir/logs/`，文件名 `层-yyyy-MM-dd.log`，`LocalLog.trim()` 在应用启动与导出前清理 14 天窗口之外的文件；守护层记录权限状态变化与应用启动，指令层记录主操作抽屉点击反馈，崩溃层由 `GuardApp` 未捕获异常处理器写入；导出合并三层文本到 `cacheDir/export/` 经 FileProvider 分享。
- 引导落点：无障碍 → `ACTION_ACCESSIBILITY_SETTINGS`；UsageStats → `ACTION_USAGE_ACCESS_SETTINGS`；设备管理员 → `ACTION_ADD_DEVICE_ADMIN`；**Shizuku 无对应系统设置页**，服务未运行拉起/获取管理器，已运行未授权按官方示例一步 `requestPermission`。
- 管控 / 指令 / 我的三页本轮为真实本地交互：名单增删与持久化、指令记录列表、四行点击反馈与日志导出；通道、规则包与管控业务仍未接入，界面写人话状态（「通道未连接」「暂无规则包」「暂无指令记录」等），不含「已实现」的误导表述。

## CI 链路与发版链路

`push/PR → main` 或 `workflow_dispatch`；`permissions: contents: write`（打 tag 与发 Release 需要）；`concurrency: phone-guard-ci-${{ github.ref }}`（`cancel-in-progress: false`，串行化同分支运行，避免两个发版 job 争抢同一版本 tag）。

1. **job `build-debug-apk`**：`actions/checkout@v4` → `setup-java@v4`(17) → 接受 licenses + runner 预置 `sdkmanager` 装 platform 35 / build-tools 34+35 → `setup-gradle@v4` → `bash ./gradlew --no-daemon --stacktrace assembleDebug`（`set -o pipefail` + `tee build.log`）→ 成功上传 `phone-guard-debug-apk`；失败上传 `ci-build-log` 并把关键错误行转成 check-run annotations。
2. **job `release`**（`needs` 上一 job，且**仅 push 且 commit message 含 `[release]`**）：全量 checkout → JDK / SDK / Gradle 同上 → 校验四个签名 Secrets 齐备 → 在 `$RUNNER_TEMP` 还原 keystore → 从已有 `v0.*` tag 计算下一版本号（首个 `v0.1.0`，之后补丁位 +1）→ `assembleRelease`（注入 versionCode/versionName）→ `apksigner verify --print-certs` → 用 `-PreleaseVersionCode=2` 再出一版并比对两版证书 SHA-256 与包名（同签名同包名静态验证）→ 复制为 `phone-guard-vX.Y.Z.apk` → `git tag` + push → `softprops/action-gh-release@v2` 以 `docs/RELEASE_NOTES.md` 为正文上传 APK；失败上传 `ci-release-build-log` + 错误注解。

产物路径：debug `app/build/outputs/apk/debug/app-debug.apk`；release `app/build/outputs/apk/release/app-release.apk`；用户下载入口为 **Releases 页**的 `phone-guard-vX.Y.Z.apk`。

## 后续结构预留（尚未建立，建立时更新本文件）

`core/signing`、`core/rules`、`guard/shizuku`、`guard/accessibility`、`guard/usagestats`、`guard/deviceadmin`、`relay/workers`、`fallback/mail`、`wake/ntfy`、`archive/github`、`docs/adr/`。
