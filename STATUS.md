# STATUS · 工程状态

更新时间：2026-12-27（Asia/Shanghai）
当前阶段：**第七轮：底栏同排修正、今日时长口径、改名查漏、娱乐名单自动化、CI 模拟器截图 —— 本轮收工**
本轮交付物：**Release `v0.1.5` 已发布 —— https://github.com/zjh1934/phone-guard/releases/tag/v0.1.5 ，APK 直链 https://github.com/zjh1934/phone-guard/releases/download/v0.1.5/phone-guard-v0.1.5.apk**（`phone-guard-v0.1.5.apk`，2,650,622 字节）

## 今日娱乐时长口径（写死，代码与文档一致）

- **统计窗口**：`begin = 今日本地时间 0 点 00:00:00.000`（`Calendar` 置 HOUR_OF_DAY/MINUTE/SECOND/MILLISECOND 为 0），`end = System.currentTimeMillis()`，**只统计 [begin, end] 内**，不含昨日、不含未来。
- **数据源**：Android 官方 `UsageStatsManager.queryEvents(begin, end)` 逐事件；**不再用** `queryUsageStats(INTERVAL_DAILY, ...)` 的 `UsageStats.totalTimeInForeground`。
- **为什么改**：`queryUsageStats` 返回的是系统按日历日切分的统计桶，`UsageStats.getFirstTimeStamp()/getLastTimeStamp()` 才是桶的真实边界；只要桶与查询窗口相交就会返回，`totalTimeInForeground` 覆盖整桶。因此与今日窗口相交的**昨日桶 / 跨日桶**时长被一并计入，真机出现「上午 10 点显示 5 小时 36 分」的跨日累计。官方 `queryAppUsageDuration` 文档亦说明按日历日对齐聚合且可能含展开的区间桶，故桶级聚合值不适合做「今日到现在」的精确口径。
- **事件合并逻辑**：`UsageEvents.Event` 的 `ACTIVITY_RESUMED`(=1，旧 `MOVE_TO_FOREGROUND`) 记前台起点，`ACTIVITY_PAUSED`(=2，旧 `MOVE_TO_BACKGROUND`) 记终点，按包名配对、`终点 - 起点` 累加；同一包多 Activity 连续 resume 只记第一个起点（`containsKey` 去重），避免重叠区重复计时；所有事件时间戳 `coerceIn(begin, end)`；窗口末端仍在前台的包按 `end` 收尾。API 26–28 上常量值 1/2 与旧 `MOVE_TO_*` 相同，行为一致。
- **目标包名**：`EntertainmentApps.effective(context)` = 内置表 ∪ 自动识别 ∪ 用户补充；未命中包名的事件跳过。
- **单位与展示**：总毫秒 `/ 60000` 向下取分钟；`format()` 输出「X 分钟」或「X 小时 Y 分钟」；未授予使用情况访问时显示「需要开启使用情况访问」；刷新时机为 `onCreate` / `onResume` / 下拉刷新 / 权限状态刷新。
- **已知边界**：`queryEvents` 只保留系统设定的事件历史窗口，长时间未开机或系统清理事件后，窗口内早段计时可能偏小；这是官方事件 API 的数据保留边界，不是跨日累计。

## 做了什么

- **发版链路本轮实跑**：收工提交带 `[release]` → CI 三 job 全 success（run **https://github.com/zjh1934/phone-guard/actions/runs/52043901686**）→ 从 `v0.1.4` 递增 `v0.1.5`、打 tag、创建 Release 并上传签名 APK；Release 附件另含四页截图 `anshou-v0.1.5-{status,control,instructions,mine}.png`（223,322 / 160,067 / 102,636 / 160,421 字节），Actions artifact `phone-guard-v0.1.5-screenshots`（597,644 字节）。正文取 `docs/RELEASE_NOTES.md`。用户只从 Releases 页下包。
- **底栏同排修正（FluxDown）**：`activity_main.xml` 保留 `bottomBarRow` 水平容器，`bottomBar` 为 `layout_width=0dp` + `layout_weight=1` 占满剩余宽度，`mainAction` 作为同一行右侧 `ImageButton`（`layout_gravity=center_vertical`、与胶囊同为 6dp elevation、`layout_marginStart=12dp`）；删除孤立浮起 FAB 遗留的 100dp 底边距尺寸与 8dp 高度差。点按=申请解锁入口，长按=`PopupWindow.showAsDropDown` 负 y 偏移在圆球上方「上行弹出」三项菜单（申请解锁 / 输入特权口令 / 查看今日守护）。
- **今日娱乐时长口径修正**：`UsageStatsReader` 由桶级 `queryUsageStats` 改为事件级 `queryEvents` 合并，硬窗口 [今日0点, 当前]，详见上节；根因与合并逻辑写入源码注释、本文件与 `CODEMAP.md`。
- **改名查漏**：`AndroidManifest.xml` 中 `<application>` 与 `.MainActivity` 的 `android:label` 均显式指向 `@string/app_name`（安守），覆盖桌面显示名、系统应用名单/最近任务；关于页读 `app_name + BuildConfig.VERSION_NAME`，日志导出标题「安守 本地日志导出」、文件名 `anshou-log-*.txt`、分享主题「安守本地日志」。`GuardApp` 启动时把 `PackageManager.getApplicationLabel()` 解析出的显示名写入守护层日志供核对。全仓旧中文名零命中，包名 `com.zjh1934.phoneguard` 与英文仓名不变。
- **娱乐名单自动化（哥哥定案）**：新增 `InstalledAppCatalog.kt`（`scan` / `autoDetected` / `refresh` / `buildReport` / `cached`）与 `CatalogChannel.submit()` 回传接口预留。内置 20 个包名表 `BUILT_IN` 默认生效；自动检测已安装应用，按官方 `ApplicationInfo.category` 的游戏 / 视频 / 社交三类 + 包名与应用名关键词兜底分类，系统应用与 `GuardEngine.isNeverIntercept` 白名单排除；自动识别结果存 `SharedPreferences(installed_app_catalog)`，全量清单（包名/应用名/分类/是否默认管控）写 `filesDir/catalog/installed-apps.txt` 并记守护层日志（清单变化才写，避免刷屏）；通道未连接时 `CatalogChannel.submit()` 把清单存为 `catalog/pending-upload.txt` 并返回 false。
- **默认管控口径**：`EntertainmentApps.effective()` = `BUILT_IN ∪ InstalledAppCatalog.cached() ∪ selected()`，拦截判定与今日时长共用；用户勾选页降为「补充调整」（标题、按钮、副标题、空状态文案同步），管控页新增「内置 20 项 + 自动识别 N 项已默认管控」摘要行。`GuardApp.onCreate` 与 `MainActivity.onCreate/onResume` 均刷新自动清单，首装即生效、新装应用后自动更新。Muse 前缀（`com.facebook.stella`/`com.facebook.muse`）、安守自身、动态解析的默认桌面、电话、短信、系统设置 `com.android.settings` 与系统关键窗口永不拦截。Manifest 增 `QUERY_ALL_PACKAGES` 与 `<queries>`（LAUNCHER / HOME），保证 Android 11+ 包可见性下能枚举已装应用。
- **CI 模拟器四页截图**：`android-ci.yml` 新增 `emulator-screenshots` job（`needs: release`，通过 `release.outputs.version` 拿版本）与手写脚本 `scripts/capture_screenshots.sh`。ubuntu runner 放开 `/dev/kvm`，`reactivecircus/android-emulator-runner@v2` 拉起官方 `system-images;android-35;google_apis;x86_64`（`pixel_5`、`disable-animations`），装 Release APK 后 `uiautomator dump` 定位页签文字（y 最大者避开同名顶部标题）、`adb input tap` 切页、`screencap` + `adb pull` 输出 `anshou-<版本>-{status,control,instructions,mine}.png`；同时上传 Actions artifact `phone-guard-<版本>-screenshots` 并用 `gh release upload` 作为 Release 附件。
- 借鉴来源已入 `CODEMAP.md`：`reactivecircus/android-emulator-runner`（MIT）、Android 官方 emulator / system-images / adb / uiautomator / `UsageStatsManager.queryEvents` / `UsageEvents.Event` / `ApplicationInfo.category` 文档，以及既有的 Lockout / AppLock / Touch Blocker 锁机机制；仅借鉴机制，未引入其代码、依赖或素材。`README.md`、`CODEMAP.md`、`docs/ARCHITECTURE.md`、`docs/RELEASE_NOTES.md` 同步。

## keystore 备份方式（不写口令本身）

- keystore 文件仅在沙盒外置路径 `/data/workspace/release.keystore`，口令与别名信息在沙盒外置文件 `/data/workspace/.release_signing`；二者**均未进入仓库、未回显**，且被 `.gitignore` 规则再次挡住。
- CI 侧备份即四个 Actions Secrets（`RELEASE_KEYSTORE_BASE64`、`RELEASE_KEYSTORE_PASSWORD`、`RELEASE_KEY_ALIAS`、`RELEASE_KEY_PASSWORD`）；Secret 为只写不可读，值不在任何日志、artifact 或 Release 说明里。
- 长期备份要求：由用户/总工把 keystore 文件做**离线冷备**（加密 U 盘或密码管理器附件），并把 store 口令、key 口令、别名**分开保管**、不与 keystore 放同一处；需要重建 CI 时从备份重新写入四个 Secrets 即可。密钥丢失或换 keystore 即无法覆盖安装升级（系统会视为新应用，数据不可续用）。
- 公开的证书 SHA-256 指纹见 `docs/SIGNING.md`，用于比对而不属于机密；核验方式也写在该文件。

## 已验证（本轮）

- **静态**：XML 良构、`@string`/`@dimen`/`@drawable`/`@color`/`@mipmap`/`@xml`/`R.id` 引用一致性、无未使用文案与尺寸、Kotlin 与 Gradle 配置逐项核对；`scripts/capture_screenshots.sh` 通过 `bash -n`，并按 `pixel_5` 1080x2340 推演过 fallback 页签坐标；`CODEMAP.md` 与实际结构、口径、借鉴来源对齐。
- **仓库纪律**：凭据与签名材料零命中、未回显；旧版中文名及其英文转写、主动锁机动作字样、旧版状态类措辞全仓零命中；工作区干净。
- **CI / 发版**：run 52043901686 三个 job 全部 success —— debug `assembleDebug` + artifact（3,002,265 字节）；release job 完成签名 Secrets 校验、keystore 还原、版本计算 `v0.1.5`、`assembleRelease`、`apksigner verify`、同签名同包名比对、tag 创建、Release 发布与 APK 资产上传（2,650,622 字节）；`emulator-screenshots` job 完成 KVM 放行、Release APK 下载、官方 x86_64 模拟器启动、装 APK、四页 `uiautomator` 切页与 `screencap`、artifact 上传、`gh release upload` 附件挂载，四张图均带版本号。本轮无失败 run；新接入的 `queryEvents` 事件合并、自动应用清单、模拟器截图脚本均通过 CI 编译、打包与运行。
- **模拟器内已验证**：官方 API 35 x86_64 镜像上可安装并启动本版签名 APK，四个页签可被 `uiautomator` 定位并点击，四页截图成功产出（非空白小文件）。这不等于真机四项能力、拦截行为与数据保全已验证。
- **上游真机已验证（总工第六轮验收，沿用未改动部分）**：v0.1.4 四项能力全绿通过。

## 未验证（本轮）

- **真机待验**：底栏同排观感与长按上行菜单、今日娱乐时长新口径的实际数值、应用名单/最近任务显示名、自动识别清单与默认拦截、补充调整页、模拟器四页截图内容是否符合第三方视角、**覆盖安装 v0.1.4 保数据（不卸载、不清数据）**；清单在 `docs/RELEASE_NOTES.md` 及 v0.1.5 Release 正文。沙盒无 Android SDK 35 / JDK 17 与模拟器环境，CI 只证明编译打包、同签名同包名前提及（若截图 job 成功）模拟器内可安装启动与四页截图。
- **截图画面未由我在沙盒复核**：Release 附件与 Actions artifact 的下载端点在本沙盒被出站策略 403 拒绝，只从 API 读到文件名与字节大小；四页截图的第三方视角由总工在 Release 附件查看验收。CI 已证明截图流程跑通并产出文件，但没有证明画面内容与视觉规格逐点一致。
- **通道类**：服务端下发口令验签、清单/抽查自动回传、指令通道、规则包验签回滚尚未接入；`CatalogChannel.submit()` 固定返回 false 并本地留存。
- **已知边界**：`queryEvents` 官方事件历史窗口限制；部分定制 ROM 对后台启动 Activity 与无障碍服务保活有限制；`QUERY_ALL_PACKAGES` 在部分 ROM 的隐私管控下可能影响自动识别覆盖度。Release APK 直链在本沙盒访问被出站策略拒绝（403），未从沙盒下载 APK 复核字节，资产大小以 Release API 为准；CI 日志正文下载端点同样受限（沿用 check-run annotations 诊断）；Actions v4 系 Node 20 弃用告警仍在，仅告警。

## 下一步

1. 真机按 v0.1.5 Release 正文清单逐项验证，重点是今日时长新口径、自动识别默认拦截、改名查漏与覆盖安装保数据；总工从 Release 附件的四页截图做第三方视角验收。
2. 下一轮接通道：服务端下发口令验签规则、自动清单/抽查截图回传、指令签名与规则包验签回滚。
3. 每轮收工继续以 `[release]` 提交发版，版本自动递增为 `v0.1.6` 起；用户只从 Releases 页下包。
4. 待总工放行后续轮次，推进签名体系、端侧四大能力深度接入与通道；任何结构变化同步 `CODEMAP.md`，每轮收工更新本文件。
