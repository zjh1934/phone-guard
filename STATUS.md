# STATUS · 工程状态

更新时间：2026-12-27（Asia/Shanghai）
当前阶段：**第十四轮续跑：权限全要集中页 + 测试审查岗剩余 23 项分级修复 —— 本轮收工，停下等总工验收**
本轮交付物：**`v0.1.15` 已发布** —— https://github.com/zjh1934/phone-guard/releases/tag/v0.1.15 ，APK 直链 https://github.com/zjh1934/phone-guard/releases/download/v0.1.15/phone-guard-v0.1.15.apk （3,223,302 字节）
CI run：**https://github.com/zjh1934/phone-guard/actions/runs/52070819805** （`[release]` 提交 `3719e4e` 触发）
上一轮收工：**v0.1.14 已发布** —— https://github.com/zjh1934/phone-guard/releases/tag/v0.1.14 ，run 52064219941 三 job 全绿、五页截图两两哈希不同。

## 本轮做了什么

### 1. 权限全要集中页：九项一页收口（按顺序先做）

- 核对旧权限态：状态页「四项能力」只有 Shizuku / 无障碍 / 使用情况访问 / 设备管理员，规则页只有一句悬浮窗提示，**九项从未集中在一页逐项要齐**。
- 新增「我的 → 权限全要」独立二级页（`PermissionHub.kt` / `PermissionHubActivity.kt` / `activity_permission_hub.xml`）：九项 = 无障碍服务、使用情况访问、设备管理员、通知、悬浮窗（显示在其他应用上层）、精确闹钟、忽略电池优化、自启动/后台保活引导、查询已装应用；每项 = 真实状态胶囊「已开 / 未开 / 待确认」+ 一句人话用途 + 按 **REDMI K80（HyperOS）实际路径**写的找法 + 「去开启」直达对应系统设置页。
- **回来自动刷新**：`PermissionHubActivity.onResume` 与 `MainActivity.onResume` 现场重读系统状态；「我的」页权限行副标题同步「N / 9 项已开」；九项全开时总览显示「全部开齐」并切换人话说明，整页绿胶囊完成态。
- 状态全部由平台 API 实读：`Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES` + 进程内服务实例、`AppOpsManager.OPSTR_GET_USAGE_STATS`、`DevicePolicyManager.isAdminActive`、`POST_NOTIFICATIONS` / `NotificationManagerCompat`、`Settings.canDrawOverlays`、`AlarmManager.canScheduleExactAlarms`、`PowerManager.isIgnoringBatteryOptimizations`、`QUERY_ALL_PACKAGES` 授权 + `getInstalledApplications(0)` 实读校验；Manifest 新增 `POST_NOTIFICATIONS` 与 `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`。
- **交互口径借鉴成熟开源 / 官方方案，不手搓**：Android 官方「请求特殊权限」（intent 跳系统设置 + `onResume` 复检，`ACTION_REQUEST_SCHEDULE_EXACT_ALARM` 官方示例）、「请求运行时权限 / 应用权限最佳做法」（Android 13+ 通知先弹系统授权框，拒绝后优雅降级并允许去设置页）、[getActivity/XXPermissions](https://github.com/getActivity/XXPermissions)（Apache-2.0，国产 ROM 入口差异、候选 intent 逐级回落到 `ACTION_APPLICATION_DETAILS_SETTINGS`）、AndroidX `NotificationManagerCompat`、小米官方「后台自动启动」支持页与 HyperOS 后台保活清单。全文见 `docs/PERMISSIONS.md`。
- **自启动/后台保活**：HyperOS 无三方应用可读的系统开关 API，本页按「HyperOS 路径引导 + 用户确认」计入，卡上明写「系统不提供读取这个开关的接口，开好后请点『我已开好』确认」，确认态存设备私有 `SharedPreferences(permission_hub)`，**不把确认态冒充系统读数**。缺权限时按既有逻辑优雅降级，不阻塞使用。
- 界面沿用 UI-SPEC：白胶囊底栏、大圆角白卡、36dp 图标块、状态胶囊、`bg_small_button` 小键、顶部圆形返回；文案人话，不做全宽大按钮、不做主动锁机动作。

### 2. 测试审查岗剩余 23 项分级修复

- 分级口径（按派单）：**会崩 / 会漏拦 / 数据错 = 高；体验与边界 = 中；文案与小瑕疵 = 低**。28 项清单中 01–05 已在 v0.1.9 修完（口令强校验、主线程回投、固定 00:05 精确闹钟、真实管控模式、自动识别排除通道），本轮处理其余 **06–28 共 23 项**：高 10 / 中 10 / 低 3；**已修 22 项、未修 1 项**（逐项结果见下表）。
- 全部借鉴成熟开源 / 平台现有 API 口径（OkHttp/Okio 流式 I/O、Android 官方 Loading Large Bitmaps、官方特殊权限与运行时权限工作流、XXPermissions 回落、平台 `SimpleDateFormat` 局部实例与串行化写入），不手搓奇怪流程，未新增第三方依赖。

### 23 项分级表与逐项修复结果

| 编号 | 级别 | 问题 | 结果 | 落点 / 未修原因与留待 |
|---|---|---|---|---|
| 06 | 高 | 每个窗口事件 `queryIntentActivities` 解析默认桌面，IPC 拖慢判定且有漏拦风险 | **已修** | `GuardEngine.homePackages()` 60 秒进程内缓存；新增 `refreshHomePackages()` 由 `onServiceConnected` 预热 |
| 07 | 高 | 今日时长读取走 `SelfCheck.read()`，触发 Shizuku binder ping 与存活状态写入（事件链路副作用） | **已修** | `UsageStatsReader` 改调无副作用的 `SelfCheck.usageStatsGranted()`；三个 SelfCheck 状态函数改 public 复用 |
| 08 | 高 | `GuardRules.todayMinutes()` 的 30 秒缓存不缓存 null，权限未开时每事件重扫 `UsageEvents` | **已修** | 缓存含 null 结果，`save()` 仍照常清缓存 |
| 09 | 高 | `verifyStage()` 对清单文件 `readBytes()` 整文件进内存，媒体包大视频会 OOM | **已修** | 新增 `sha256Hex(File)`（Okio `HashingSource` 流式），清单校验改流式摘要 |
| 10 | 高 | 包体 `httpGet()` 返回 `ByteArray`，整个 zip 进内存 | **已修** | 新增 `httpGetToFile()` 流式落盘 `download.zip`；`applyZip/applyLocalZip/readZipEntry/unzipStage` 改文件源，共用同一验签解压状态机 |
| 11 | 高 | 应用清单 digest 用含生成时间戳的 `report.hashCode()`，每次刷新都判定变化、日志刷屏并重复写待回传文件 | **已修** | `stableDigest()` 只由已装清单 / 自动识别结果 / 排除名单决定 |
| 12 | 高 | `LocalLog` 单例 `SimpleDateFormat` 非线程安全 + 多线程 `appendText` 无锁 | **已修** | 格式局部创建、写操作 `synchronized(writeLock)` 串行化 |
| 13 | 高 | `PasscodeVault` / `ReportExporter` 单例 `SimpleDateFormat` 并发时间文案错乱 | **已修** | 改为每次局部创建 `dateFmt()` / `timeFmt()` / `stampFmt()` / `isoTmp()` |
| 14 | 高 | 回滚生效失败仍删除 `staging-rollback`，现场丢失难排查 | **已修** | 仅在生效成功时删除；失败保留现场并写守护日志 |
| 15 | 高 | 口令导入异常原因把整行原文回显（可能是口令文本，违反凭据不回显） | **已修** | 只写行号与「格式或防伪编码不符（原文不回显）」 |
| 16 | 中 | `ACTION_USAGE_ACCESS_SETTINGS` 用 `Uri.fromParts` 不定位本应用 | **已修** | 改 `package:<包名>`，跳不通回落全局使用情况访问页；`open()` 返回是否成功 |
| 17 | 中 | OkHttp `callTimeout` 20 秒对大媒体包不足 | **已修** | 总时长 3 分钟，连接/单次读超时仍 10 秒 |
| 18 | 中 | 回传导出后台完成后 Activity 已结束仍弹系统分享 chooser | **已修** | 主线程回调先判 `isFinishing/isDestroyed`，文件生成与分享结果口径分开 |
| 19 | 中 | `buildReport()` 循环内反复读 `exclusions()` SharedPreferences | **已修** | 循环外只读一次 |
| 20 | 中 | 拦截页媒体包形象图 `decodeFile` 不采样，大图 OOM 风险 | **已修** | `decodeSampled()` 按官方 Loading Large Bitmaps 口径 `inSampleSize` 采样；解码失败保留固定层占位图 |
| 21 | 中 | 压缩 assets 音频每次拦截重复复制到 cache | **已修** | `resolveAudio()` 已有非空缓存直接复用 |
| 22 | 中 | 部分定制 ROM 无目标权限页时跳设置页抛异常、成死键 | **已修** | `intentsFor()` 候选列表 + `resolveActivity` 逐个尝试 + 应用详情页兜底 + 人话失败提示 |
| 23 | 中 | 回传 JSON `usage_permission_granted` 由 `minutes != null` 推断，权限已开但读取失败会误报 | **已修** | 改读 `SelfCheck.usageStatsGranted(context)` 真实状态 |
| 24 | 中 | `LocalLog.summary()` 的「最近 20 条」是按层拼接后的尾部，不是全局最近 | **已修** | 按行首时间戳跨层排序后 `takeLast(recentLimit)` |
| 25 | 中 | 自启动/后台保活真实系统开关读数 | **未修（按降级实现）** | **原因**：HyperOS 无三方应用公开读取接口，需系统签名/特权通道；若伪造读数会造成数据错，违反分级口径。**本轮降级**：权限页按 HyperOS 路径人话引导 +「我已开好」用户确认态，卡上明写系统不给读，确认态不冒充系统读数。**留待**：总工下发 Shizuku / 系统授权口径的轮次（M15 起），届时改为真实读数并撤掉确认态 |
| 26 | 低 | 拦截页 / strings 注释写「固定层预置三条台词 / 1→2→3」 | **已修** | 订正为六条 `1→6→1` |
| 27 | 低 | 规则页悬浮窗缺失提示仍指「去我的页开启无障碍」旧路径 | **已修** | 改指「我的 → 权限全要」一页开齐 |
| 28 | 低 | 「我的」页缺权限集中入口与状态副标题 | **已修** | 新增 `mineRowPermissions` 行与 `updatePermissionRow()` 按真实状态渲染 |

### 3. 文档与结构同步

- 新增 `docs/PERMISSIONS.md`（九项状态来源、官方/XXPermissions 交互口径、HyperOS 人话路径、硬约束）；`docs/UI_SPEC.md` 补权限集中页落点；`docs/RELEASE_NOTES.md` 改为 v0.1.15 正文与真机验证清单；`CODEMAP.md` 同步源码树、依赖与借鉴来源、v0.1.15 结构变化；`README.md` 里程碑、`docs/ARCHITECTURE.md` 审查岗现状同步；`app/build.gradle.kts` 默认 `versionName=0.1.15`。

## 硬约束与沿用（未改）

固定包名 `com.zjh1934.phoneguard`、固定签名覆盖安装保数据；Muse 与安守永不拦；娱乐应用自动识别默认管控、哥哥零操作；拦截链路、热更新三类包（规则 / 媒体 / 台词）、口令匣、守护日志、抽查截图、00:05 闹钟、指令包验签、UI-SPEC 界面语言全部保持；凭据与签名材料不进仓库不回显；用户界面只做查看与申请。

## keystore 备份方式（不写口令本身）

- keystore 文件仅在沙盒外置路径 `/data/workspace/release.keystore`，口令与别名信息在沙盒外置文件 `/data/workspace/.release_signing`；二者**均未进入仓库、未回显**，且被 `.gitignore` 规则再次挡住。
- CI 侧备份即四个 Actions Secrets（`RELEASE_KEYSTORE_BASE64`、`RELEASE_KEYSTORE_PASSWORD`、`RELEASE_KEY_ALIAS`、`RELEASE_KEY_PASSWORD`）；Secret 为只写不可读，值不在任何日志、artifact 或 Release 说明里。
- 长期备份要求：由用户/总工把 keystore 文件做**离线冷备**（加密 U 盘或密码管理器附件），并把 store 口令、key 口令、别名**分开保管**、不与 keystore 放同一处；需要重建 CI 时从备份重新写入四个 Secrets 即可。密钥丢失或换 keystore 即无法覆盖安装升级。
- 公开的证书 SHA-256 指纹见 `docs/SIGNING.md`；指令包/热更新包的签名私钥仅沙盒外置，APK 内置的是**验签公钥**；回传与热更新 HMAC 密钥、口令设备 salt、口令匣数据、媒体缓存与 `filesDir/hotupdate/` 只存设备私有配置 / 应用私有目录，不回显、不进仓库、不进日志导出与回传 JSON。

## 已验证（本轮）

- **CI 实跑**：`[release]` 提交 `3719e4e` 推送 → run **52070819805 三 job 全 success**：`build-debug-apk`（新增 Kotlin 代码通过 Gradle/Kotlin 编译，debug artifact 3,682,371 字节）、`release`（签名 Secrets 校验、keystore 还原、`assembleRelease`、`apksigner verify`、同签名同包名比对、从 `v0.1.14` 递增 `v0.1.15` 打 tag、创建 Release 并上传签名 APK 3,223,302 字节）、`emulator-screenshots`。
- **模拟器与截图**：`emulator-screenshots` job 完成 v0.1.9 撞图核实、官方 `android-35;google_apis;x86_64` 镜像启动、Release APK 下载安装、`wait_home()` 就绪探测、四页切页与 `screencap`、拦截页 force-stop 重截、**五图两两哈希不同断言通过**，artifact `phone-guard-v0.1.15-screenshots`（994,165 字节）与五张 Release 附件挂载：status 305,009 / control 169,402 / instructions 132,126 / mine 254,862 / intercept 190,233 字节。五张 sha256 notice 各不相同（status `72cd661a…`、control `539425a0…`、instructions `22c87219…`、mine `684b74cb…`、intercept `0c08984b…`）。这证明官方模拟器内可安装启动本版签名 APK、四页渲染与拦截页拉起链路，**不等于**真机权限页逐项行为与覆盖安装保数据已验证。
- **静态**：XML 良构、`@string` / `R.id` / `R.string` 引用一致性检查通过；代码中未出现凭据、密钥、口令明文与签名材料；`.gitignore` 防护沿用。
- **沿用已验证**：v0.1.14 及之前各版已发布；v0.1.6 哥哥实测抖音已被强制拦截关闭、拦截链路真机已通；v0.1.14 run 52064219941 三 job 全绿与五页截图两两不同。

## 未验证（本轮）

- **真机待验**：权限集中页九项在 REDMI K80（HyperOS）真机逐项「去开启」路径、返回自动刷新、全绿完成态；通知系统授权框与拒绝后回落；九项状态的真机读数；覆盖安装 v0.1.14 保数据（不卸载、不清数据，含日志 / 口令匣 / 豁免 / `filesDir/hotupdate/`）；热更新真机下载/验签/回滚与大媒体包不 OOM；清单见 v0.1.15 Release 正文。
- **截图画面内容未由我在沙盒复核**：Release 附件下载端点在本沙盒被出站策略拒绝，只从 API 读到文件名、字节大小与 CI notice 里的 sha256；第三方视角由总工在 Release 附件验收。五图两两哈希不同已由 CI 断言。
- **未修与通道类**：第 25 项自启动真实系统读数按降级实现（原因与留待轮次见上表）；服务端三个热更新端点、可导入的已签发示例 zip、自动定时拉取、TUF 完整角色分工与门限签名、URL 多镜像回退、三类包跨包事务、听本中继网络闭环、服务端签发口令验签、真实 HTTPS 回传闭环均未接入；地址缺失不降级为不验签通过。
- **已知边界**：`queryEvents` 官方事件历史窗口限制；部分定制 ROM 对后台启动 Activity 与无障碍服务保活有限制；`QUERY_ALL_PACKAGES` 在部分 ROM 隐私管控下影响自动识别覆盖度；`SCHEDULE_EXACT_ALARM` 被撤销时退回固定窗口；Actions v4 系 Node 20 弃用告警仍在，仅告警。

## 下一步（等总工验收，不自行开下一轮）

1. 真机按 v0.1.15 Release 正文清单逐项验证，重点权限集中页九项直达与回页刷新、全绿完成态、覆盖安装保数据；总工从 Release 附件做五页截图第三方视角验收。
2. 总工下发通道地址与已签发示例包后，验收三类包真实下发闭环；可把自动定时拉取接到既有固定 00:05 闹钟。
3. 第 25 项（自启动真实读数）留待总工下发 Shizuku / 系统授权口径的轮次（M15 起）处理；其余审查项本轮已结清。
4. 接听本中继个性化音频下发、服务端签发验签与云端口令下发、HTTPS 真实上报闭环。
5. 任何结构变化同步 `CODEMAP.md`，每轮收工更新本文件。
