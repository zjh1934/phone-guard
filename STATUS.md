# STATUS · 工程状态

更新时间：2026-12-27（Asia/Shanghai）
当前阶段：**第八轮：拦截规则落地、名单图标与搜索、UI-SPEC 打磨、回传导出、指令包下行 —— 本轮收工**
本轮交付物：**Release `v0.1.6` 已发布 —— https://github.com/zjh1934/phone-guard/releases/tag/v0.1.6 ，APK 直链 https://github.com/zjh1934/phone-guard/releases/download/v0.1.6/phone-guard-v0.1.6.apk**（`phone-guard-v0.1.6.apk`，2,698,521 字节）

## 拦截未触发：根因与写死的触发条件

真机 v0.1.5「四项全绿、自动识别 20 项生效、打开抖音不拦」，查清为**业务空档 + 技术阻断**两层：

- **业务根因**：旧 `GuardEngine.shouldIntercept` 只有「娱乐名单命中」一个裸条件；界面上的「日常」只是静态字符串 `mode_daily`，**工程里从未存在模式 / 阈值 / 专注时段对象**，即「拦截触发条件是什么」此前根本没被定义。哥哥问的「日常模式是否默认只统计不拦截」正好命中的就是这层空缺。
- **技术根因**：① Android 10+ 从无障碍服务后台 `startActivity` 拉起提示页需要 `SYSTEM_ALERT_WINDOW`（「显示在其他应用上层」），该权限**不在 `SelfCheck` 的四项能力里**，「四项全绿」不代表已授予；② 旧代码用 `runCatching { startActivity(intent) }` 静默吞掉失败，日志里查不到任何线索；③ `onServiceConnected` 完全依赖 XML 的 `typeAllMask`，未在连接时显式配置 `serviceInfo`，部分 ROM 合并事件类型后窗口事件不稳定；④ 节流变量 `lastPackage` 在判定前被所有窗口事件覆写，事件风暴下命中事件可能被同包名的非命中事件挡掉。

**本版写死的规则（`GuardRules`）**：

| 项 | 值 |
|---|---|
| 日常模式 `DAILY` | **默认只统计不拦截** |
| 触发条件（满足任一） | 今日娱乐累计 ≥ `dailyLimitMinutes`（默认 **60 分钟**）；或当前处于专注时段 `focusStartHour..focusEndHour`（默认 **22:00–07:00**，支持跨夜） |
| 专注模式 `FOCUS` | 娱乐应用一打开就拦 |
| 始终优先 | 特权口令 30 分钟豁免、`isNeverIntercept` 白名单（Muse / 安守自身 / 桌面 / 电话 / 短信 / 系统设置） |
| 拦截总开关 | `interceptEnabled`，关掉后只统计不拦 |
| 触发源 | 本地默认规则；或验签通过的指令包下发更新 |

判定链：`isNeverIntercept` → `PrivilegePass.isExempt` → `EntertainmentApps.effective()` 命中 → `GuardRules.interceptAllowed()`。规则页「规则」chip 与状态卡副标题都用人话写清**当前是否拦截、为什么**（`GuardRules.evaluate().reason` 逐情况生成，含阈值差额、专注时段、豁免、权限缺失）。技术侧同步修掉：`serviceInfo` 显式收窄为 `TYPE_WINDOW_STATE_CHANGED`（保留 XML 的截图/窗口能力）、节流只在命中后记录、拉起失败写守护日志、规则页提示悬浮窗授权状态、新增「测试拦截」自检入口。

**真机补充（哥哥实测，本轮收工前）**：抖音已被强制拦截关闭，**拦截链路真机已通**；开发阶段默认只统计不拦的规则保持，哥哥已关无障碍服务先不拦。规则页新增验收结论行写清这三点，并按 `SelfCheck.accessibilityEnabled` 在「当前已关无障碍服务，先不拦 / 无障碍服务已开启，按上述条件拦截」之间切换。即：链路真实性不再存疑，但阈值 / 专注时段 / 专注模式三类条件分支尚未逐一真机复验。

## 今日娱乐时长口径（沿用 v0.1.5，未改动）

只统计 `[今日本地 0 点 00:00:00.000, System.currentTimeMillis()]`；用官方 `queryEvents` 逐事件合并 `ACTIVITY_RESUMED`/`ACTIVITY_PAUSED`（时间戳 `coerceIn`、同包连续 resume 去重、末尾计到当前），不再用 `queryUsageStats(INTERVAL_DAILY, …)` 的跨日桶级 `totalTimeInForeground`；只累加 `EntertainmentApps.effective()` 命中包，毫秒 `/60000` 向下取分钟。本版 `GuardRules.todayMinutes()` 以 30 秒缓存复用该值，避免每个窗口事件重复读 UsageEvents。已知边界：官方事件历史有保留窗口，系统清理事件后早段计时可能偏小。

## 做了什么

- **发版链路本轮实跑**：收工提交带 `[release]` → CI 三 job 全 success（run **https://github.com/zjh1934/phone-guard/actions/runs/52049646841**）→ 从 `v0.1.5` 递增 `v0.1.6`、打 tag、创建 Release 并上传签名 APK（2,698,521 字节）；Release 附件另含四页截图 `anshou-v0.1.6-{status,control,instructions,mine}.png`（245,231 / 169,188 / 102,870 / 236,877 字节），Actions artifact `phone-guard-v0.1.6-screenshots`（706,204 字节）。正文取 `docs/RELEASE_NOTES.md`。用户只从 Releases 页下包。
- **规则层与拦截链路**：新增 `GuardRules.kt`（`State`/`Decision`/`evaluate`/`interceptAllowed`/`applyCommand`/重放无关的规则更新），`GuardEngine.shouldIntercept` 接入规则层；`GuardAccessibilityService` 显式配置 `serviceInfo`、修节流、失败留日志、新增 `simulateIntercept()` 与 `canDrawOverlays()`；`InterceptActivity` 支持 `EXTRA_TEST` / `EXTRA_REASON`，自检页显示「测试拦截 · 提示页自检」与拦截原因。我的页「测试拦截」行仅验收用，点后模拟 `com.ss.android.ugc.aweme` 命中并走同一条「回桌面 → 拉起提示页」链路。
- **名单图标与搜索**：`MainActivity.pickerRow()` / `managedRow()` / `appIconView()` 用 `PackageManager.getApplicationIcon` 抓图标（统一 36dp，失败退回单字图标块），行内为图标 + 名称 + 包名小字 + CheckBox / 移除小键，包在 `bg_row_card` 卡片里；管控页 `controlSearch` 与弹窗内搜索框均按应用名/包名即时过滤，空结果人话提示。
- **UI-SPEC 打磨**：新增 `docs/UI_SPEC.md` 写死 24dp 圆角白卡、36dp 图标块、状态胶囊、17/15/13sp 字号、16/12/10dp 间距与禁止项；新增 `bg_search` / `bg_row_card`；管控页规则组重写为「当前是否拦截 + 一句人话原因 + 状态胶囊 + 模式/阈值/专注/开关四行 + 触发条件 + 悬浮窗提示」的卡片化页面，状态卡补一行人话拦截状态，我的页四个新增行沿用同款图标块 + 标题/副标题 + 箭头。首页高频结构未破坏（仍为状态卡、四项能力卡、今日/模式卡）。
- **回传导出**：新增 `ReportExporter.kt` 生成 `anshou.report.v1` JSON（`installed_apps` 全量清单含分类与是否默认管控、`today_usage_minutes` 与可读文本、`guard_log_summary` 三层行数与最近 20 条、`rules` 模式/阈值/专注/开关/当前是否拦截与原因）；一键 `exportAndShare()` 经 FileProvider 系统分享，并写下载目录 **「安守回传」**（API 29+ `MediaStore.Downloads.RELATIVE_PATH=Download/安守回传`，低版本公共目录，失败回退应用专属外部目录）；`ReportScheduler` + `ReportReceiver` 每日定时 `exportScheduled()` 落盘，不弹界面。
- **HTTPS 上报预留**：`HttpsUploader` 地址可配置（`channel_config.upload_url`，「回传地址」行只接受 https://，已配置时只显示「已配置（地址不回显）」），`X-Anshou-Signature` 为 HMAC-SHA256(body, 密钥) Base64，密钥 `upload_sign_key` 仅存设备私有配置、不进仓库不进日志不回显；地址未配置或非 https 时固定跳过上报并记守护日志。Manifest 增 `INTERNET` 权限与 `ReportReceiver` 声明，`GuardApp.onCreate` 注册每日闹钟。
- **指令下行预留**：新增 `CommandPacket.kt` —— `SHA256withRSA` 验签内置公钥 `assets/anshou_public_key.pem`（PEM / X.509 SubjectPublicKeyInfo），规范化签名串字段顺序写死、nonce 去重（留 100 条）、seq 单调、时间戳 ±365 天窗口（离线导入放宽，接实时通道后由总工收紧）；验签通过才按字段白名单更新 `GuardRules` 与补充调整名单，写指令层日志。格式见 `docs/COMMAND_PACKET.md`，示例包 `docs/examples/command-packet-v0.1.6.json` 由沙盒外置私钥真实签名并自校验通过，**私钥未进仓库、未回显**；我的页「导入指令包」用 `ACTION_OPEN_DOCUMENT` 选文件、结果 Toast 与规则页/指令页即时刷新。
- 借鉴来源补入 `CODEMAP.md`：Android 官方 `AccessibilityServiceInfo` / `getServiceInfo`、`Settings.canDrawOverlays`、`MediaStore.Downloads` / `FileProvider` / `ACTION_OPEN_DOCUMENT`、`java.security.Signature` / `X509EncodedKeySpec`、`AlarmManager` / `PendingIntent`、`HttpURLConnection` / `HmacSHA256`、`org.json`；均为机制借鉴，未引入新依赖或素材。`README.md`、`CODEMAP.md`、`docs/ARCHITECTURE.md`、`docs/RELEASE_NOTES.md` 同步。

## keystore 备份方式（不写口令本身）

- keystore 文件仅在沙盒外置路径 `/data/workspace/release.keystore`，口令与别名信息在沙盒外置文件 `/data/workspace/.release_signing`；二者**均未进入仓库、未回显**，且被 `.gitignore` 规则再次挡住。
- CI 侧备份即四个 Actions Secrets（`RELEASE_KEYSTORE_BASE64`、`RELEASE_KEYSTORE_PASSWORD`、`RELEASE_KEY_ALIAS`、`RELEASE_KEY_PASSWORD`）；Secret 为只写不可读，值不在任何日志、artifact 或 Release 说明里。
- 长期备份要求：由用户/总工把 keystore 文件做**离线冷备**（加密 U 盘或密码管理器附件），并把 store 口令、key 口令、别名**分开保管**、不与 keystore 放同一处；需要重建 CI 时从备份重新写入四个 Secrets 即可。密钥丢失或换 keystore 即无法覆盖安装升级（系统会视为新应用，数据不可续用）。
- 公开的证书 SHA-256 指纹见 `docs/SIGNING.md`，用于比对而不属于机密；核验方式也写在该文件。
- 指令包签名私钥仅沙盒外置 `/data/workspace/.command_private_key.pem`，仓库内只有验签公钥与示例包签名值；回传签名密钥只存设备私有配置。二者均不进仓库、不回显。

## 已验证（本轮）

- **静态**：XML 良构、`@string`/`@dimen`/`@drawable`/`@color`/`@mipmap`/`@xml`/`R.id` 引用一致性、无未用文案与尺寸、Kotlin 与 Gradle 配置逐项核对；`scripts/capture_screenshots.sh` 通过 `bash -n`；示例包签名用内置公钥离线验签通过。
- **仓库纪律**：凭据与签名材料零命中、未回显；旧名、「立即锁机」等主动锁机**界面文案**、旧版状态类措辞零命中（文档里仅作为禁止项说明出现）；工作区干净。
- **上游真机已验证（总工第七轮验收，沿用未改动部分）**：v0.1.5 四项全绿、蓝球同排、自动识别 20 项生效、申请解锁弹窗正常。
- **真机已验证（总工第八轮补充）**：哥哥实测抖音已被强制拦截关闭，**拦截链路真机已通**；开发阶段默认只统计不拦的规则保持，哥哥已关无障碍服务先不拦。规则页验收结论行按此写清，并由 `SelfCheck.accessibilityEnabled` 动态切换人话。
- **CI / 发版**：run 52049646841 三个 job 全部 success —— debug `assembleDebug` + artifact（3,038,562 字节）；release job 完成签名 Secrets 校验、keystore 还原、版本计算 `v0.1.6`、`assembleRelease`、`apksigner verify`、同签名同包名比对、tag 创建、Release 发布与 APK 资产上传（2,698,521 字节）。CI 签名 Secrets 校验、keystore 还原、`apksigner verify`、同签名同包名比对沿用不变（**覆盖安装保数据前提**，未改动签名与包名）。本轮无失败 run；新增的 `GuardRules` / `ReportExporter` / `ChannelUpload` / `CommandPacket` / 图标行与搜索等代码均通过 CI 编译与打包。
- **CI 模拟器**：带 KVM 的 `emulator-screenshots` job 完成官方 `android-35;google_apis;x86_64` 镜像启动、Release APK 下载安装、MainActivity 启动、四页 `uiautomator` 切页与 `screencap`、artifact 上传（706,204 字节）与 `gh release upload` 附件挂载，四张图均带版本号且非空白小文件。这证明官方模拟器内可安装启动本版签名 APK 与四页渲染，**不等于**真机条件分支、拦截行为与数据保全已验证。

## 未验证（本轮）

- **真机待验**：拦截链路已由哥哥实测通过，但**阈值 / 专注时段 / 专注模式三类条件分支尚未逐一真机复验**，悬浮窗授权对提示页的影响、「测试拦截」自检页弹出、规则页人话说明与验收结论行、名单图标与两处搜索框、回传 JSON 写入「安守回传」文件夹与系统分享、示例指令包导入后规则与名单更新、改包字节后验签拒绝、**覆盖安装 v0.1.5 保数据（不卸载、不清数据）**仍待验；清单在 `docs/RELEASE_NOTES.md` 及 v0.1.6 Release 正文。当前哥哥已关无障碍服务，开发期先不拦，不影响上述待验项。沙盒无 Android SDK 35 / JDK 17 与模拟器环境，CI 只证明编译打包、同签名同包名前提及模拟器内可安装启动与四页截图。
- **截图画面未由我在沙盒复核**：Release 附件与 Actions artifact 下载端点在本沙盒被出站策略 403 拒绝，只从 API 读到文件名与字节大小；第三方视角由总工在 Release 附件验收。
- **通道类**：网络下发/回传通道、服务端下发口令验签、清单与抽查自动回传、规则包验签回滚尚未接入；`HttpsUploader` 地址未下发时固定跳过，本轮无真实 HTTPS 上报闭环；指令包只支持本地文件导入。
- **已知边界**：`queryEvents` 官方事件历史窗口限制；部分定制 ROM 对后台启动 Activity 与无障碍服务保活有限制；`QUERY_ALL_PACKAGES` 在部分 ROM 隐私管控下影响自动识别覆盖度；`AlarmManager` 非精确重复闹钟在系统省电策略下到期时间可能漂移。Release APK 直链在本沙盒访问被出站策略拒绝（403），未从沙盒下载 APK 复核字节，资产大小以 Release API 为准；Actions v4 系 Node 20 弃用告警仍在，仅告警。

## 下一步

1. 真机按 v0.1.6 Release 正文清单逐项验证，重点是日常模式触发条件、悬浮窗授权与拦截页、测试拦截、回传 JSON、示例指令包验签执行与覆盖安装保数据；总工从 Release 附件的四页截图做第三方视角验收。
2. 下发通道地址与签名密钥后接 HTTPS 上报闭环，收紧指令包时间戳窗口，接服务端下发口令验签与规则包验签回滚。
3. 每轮收工继续以 `[release]` 提交发版，版本自动递增为 `v0.1.7` 起；用户只从 Releases 页下包。
4. 待总工放行后续轮次，推进签名体系、端侧四大能力深度接入与通道；任何结构变化同步 `CODEMAP.md`，每轮收工更新本文件。
