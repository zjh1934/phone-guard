# CODEMAP · 代码结构地图

与 `STATUS.md` 同轮维护。**代码结构发生变化，必须同步更新本文件。**

## 顶层

```
phone-guard/
├── README.md                      项目简介（中文名安守）、架构分层、工程纪律、构建与下载方式
├── STATUS.md                      每轮收工状态：做了什么/验证到哪层/卡在哪/下一步
├── CODEMAP.md                     本文件
├── docs/ARCHITECTURE.md           详细架构、签名规范、链路与里程碑
├── docs/RELEASE_NOTES.md          CI 发版时使用的 Release 正文（本版变化 + 真机验证清单）
├── docs/UI_SPEC.md                界面规格：24dp 卡片 / 图标块 / 状态胶囊 / 间距字号 / 禁止项
├── docs/IA-DRAFT.md              信息架构定稿 v2（含 v2.1 修订）：根本定位、全局结构、四页定案、蓝球定案、拦截页全屏视频、落地顺序
├── docs/IA-DETAIL.md             二级 / 三级页逐页设计：口令匣、特权口令、权限全要、关于、应用详情、今日守护小结、首次引导、拦截页三角圆钮
├── docs/ia-preview.html           IA 各页 HTML 预览 + R20 设计还原对照基准（规格表 / 差异清单 / 卡顿测量口径）
├── docs/R20-DESIGN-DIFF.md       R20 差异清单、卡顿根因证据链、测量方法与回执模板
├── docs/MUSE_CONTROL.md          R21 Muse 控制面：RekanBridge 借鉴清单、加密链路、L3 程序、端点、边界
├── docs/HANDOVER-TO-YUANBAO.md    R20 交接简报（分工、铁律、本轮任务与边界）
├── docs/COMMAND_PACKET.md         签名指令包格式、规范化签名串、端侧处理顺序
├── docs/PASSCODE_VAULT.md         口令匣文本格式、范围/时长、HMAC 强校验段、页面行为与验收
├── docs/INTERCEPT_MEDIA.md        拦截页媒体分层、六条台词与视频位、媒体包同名覆盖与下发接口
├── docs/HOT_UPDATE.md            三类包统一热更新：借鉴开源方案（§0）/包格式/版本号/清单/Canonical JSON/下发端点/回滚
├── docs/SERVER_DEPLOY.md         v0.1.17 Worker 部署：/config /pack /report 契约映射、变量名（不写真值）、部署步骤、自检与 CI 接入
├── docs/CHANNEL_PROTOCOL.md      v0.1.17 邮件兜底 / ntfy 唤醒接口预埋：预留字段、状态口径、不接真实账号
├── docs/PERMISSIONS.md           权限全要集中页（v0.1.15）：九项状态来源、官方/XXPermissions 交互口径、HyperOS 人话路径
├── docs/PERMISSIONS.md §五       第 25 项接口实测结论（v0.1.16）：Shizuku/AOSP/小米私有接口逐一核验、降级口径与来源
├── docs/examples/command-packet-v0.1.6.json  可导入验收的示例指令包（真实 RSA 签名）
├── docs/examples/passcodes-v0.1.7.txt        口令匣文本格式示意（旧公开校验位演示编码已失效，v0.1.9 不可导入）
├── docs/examples/anshou-media-v0.1.16.zip    可本地导入的已签发示例媒体包（六条音频 + 形象图/视频，自产素材）
├── docs/examples/anshou-media-v0.1.16.zip.sha256 / .manifest.json  包体摘要与端点形态 manifest（含真实 package_sha256）
├── docs/SIGNING.md                公开证书指纹、Secrets 名称、覆盖安装核验命令
├── .gitignore                     Android/Gradle 忽略项 + 签名材料/Python 缓存/私钥防护
├── .github/workflows/android-ci.yml  CI：debug APK + Worker 契约自检 + 签名 release APK + 自动 Release + v0.1.9 截图撞图核实 + KVM 模拟器五页截图 + 第 25 项接口实测（三个 job）
├── scripts/capture_screenshots.sh CI 模拟器内装 APK、切四页、force-stop 重截拦截页、五图 sha256 自检
├── scripts/build_sample_media_pack.py  生成示例媒体包（私钥经 --key 外置传入，不进仓库）
├── scripts/verify_sample_media_pack.py 以 verifyStage() 同口径离线复核示例包签名/清单/Zip Slip/摘要
├── scripts/probe_autostart.sh        第 25 项 CI 接口实测：在官方模拟器逐条试接口并输出 item25 notice
├── tools/muse_ctl.py               R21 守护方 CLI：pair / status / program / raw，端到端密文
├── examples/muse-program.json      R21 封闭原语守卫程序示例
├── server/worker/                  v0.1.17 Cloudflare Worker 中继（零运行时依赖的官方模块 Worker 范式）
│   ├── src/index.js               createApp().fetch 入口：通道 HMAC/schema 校验、manifest / pack / 指令 / report / 兜底预埋路由
│   ├── wrangler.toml              name/main/compatibility_date、PACKS 绑定占位 id、secret 名称注释（不写真值）
│   ├── package.json               仅 wrangler 为 devDependency；npm test = node scripts/contract_test.mjs
│   └── scripts/contract_test.mjs  四场景契约自检（正常 / 验签失败 / 版本未变 / 包缺失），用仓库真件与 Node 内置模块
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
    ├── AndroidManifest.xml         GuardApp + MainActivity(android:label) + InterceptActivity + PasscodeVaultActivity
    │                              + SettingsDetailActivity + 自适应图标
    │                              + ShizukuProvider + FileProvider + 无障碍服务 + ReportReceiver + 设备管理员接收器
    │                              + PACKAGE_USAGE_STATS / SYSTEM_ALERT_WINDOW / QUERY_ALL_PACKAGES / INTERNET
    │                              + SCHEDULE_EXACT_ALARM + POST_NOTIFICATIONS
    │                              + REQUEST_IGNORE_BATTERY_OPTIMIZATIONS + <queries>
    │                              + PermissionHubActivity（v0.1.15 权限集中页）
    ├── assets/anshou_public_key.pem  指令包 RSA 验签公钥（PEM / X.509 SubjectPublicKeyInfo；私钥不入库）
    ├── assets/media/fixed/README.md  固定层三条台词音频与形象视频的仓库下发位（文件名约定，本轮无二进制素材）
    ├── java/com/zjh1934/phoneguard/
    │   ├── GuardApp.kt            应用入口：崩溃日志接管、启动日志与显示名核对、自动清单刷新、定时回传注册、
    │   │                          ServiceLiveness.onAppStart 版本标记、14 天窗口清理
    │   ├── MainActivity.kt        四页签导航、真实状态刷新、引导、蓝球点按/长按上行菜单、规则页渲染、
    │   │                          名单图标行与搜索、指令页人话卡片、服务存活卡、我的页各行跳二级页、
    │   │                          EXTRA_CI_PREVIEW_INTERCEPT（CI 截图由应用内拉起非导出拦截页）
    │   ├── SettingsDetailActivity.kt 设置二级页：十二项 key 分发信息/输入/操作形态（含热更新检查与媒体包导入），带返回，不用底部卡片
    │   ├── ChannelConfig.kt      通道配置唯一收口处（v0.1.16 建立，v0.1.18 对齐线上）：DEFAULT_BASE_URL 默认基址/签名头常量/端点拼接/构建注入密钥回退/未就绪降级
    │   ├── ChannelPull.kt        指令通道骨架 InstructionChannel（OkHttp GET 只记响应码）+ ChannelPull.onDailyAlarm()（00:05 接指令拉取与三类包检查）
    │   ├── AutostartProbe.kt     第 25 项接口实测探针：Shizuku 官方 API 身份、AOSP 相邻状态、content 私有 provider 试探，写守护日志仅作诊断
    │   ├── PermissionHub.kt      权限集中页状态层（v0.1.15）：九项 Key/Item、真实状态读取、HyperOS 人话引导、
    │   │                          自启动用户确认态、intentsFor() 候选设置页与 appDetailsIntent() 兜底
    │   ├── PermissionHubActivity.kt 权限全要独立二级页：总览卡 + 九张状态卡动态生成、去开启/系统通知授权框、
    │   │                          onResume 复检、全部开齐整页绿色完成态
    │   ├── PasscodeVaultActivity.kt 口令匣页：未使用卡列 / 归档 / 临期提醒 / 导入文本 / 一键使用
    │   ├── PasscodeVault.kt       口令匣数据层：导入解析与强校验段校验、到期归档、临期、范围化使用
    │   ├── InstructionFeed.kt     指令层裸日志 → 中文「时间/做了什么/结果」卡片 + 同类合并计数
    │   ├── ServiceLiveness.kt     服务存活自检：版本标记、连接/断开时间戳、重新绑定判定
    │   ├── GuardAccessibilityService.kt  无障碍前台监测（显式 serviceInfo 收窄事件 → 规则判定 → 回桌面
    │   │                          → 拉起提示页）+ isAlive() + ServiceLiveness 登记 + takeScreenshot + simulateIntercept
    │   ├── GuardEngine.kt         相对锁判定：白名单 → 范围感知豁免 → 娱乐名单命中 → GuardRules 规则层
    │   ├── GuardRules.kt          规则层：模式/阈值/专注时段/开关、evaluate 人话决策（带豁免范围）、指令包更新
    │   ├── HotUpdate.kt           统一热更新（v0.1.12 借鉴开源方案重写）：TUF 口径 manifest 与 Canonical JSON
    │   │                          签名串 / OkHttp 下载 / Okio 流式解压与 HashingSource 摘要 / AtomicFile 状态 /
    │   │                          Chromium 状态机 Unzip→Verify→Install→Finish / StageError 错误码 /
    │   │                          Zip Slip canonicalPath 校验 / Omaha 三段式与 ping-back 日志 /
    │   │                          三类包生效动作（v0.1.16 含 applyMedia）/ status 版本清单 / checkAll / checkMedia
    │   │                          / rollback / applyLocalZip(Uri) / importMediaZip / preserveScene 失败现场
    │   ├── InterceptMedia.kt      拦截页媒体分层（v0.1.11）：FIXED_LINES 六条台词音频清单、selectLine 1→6→1 轮换、
    │   │                          按条目音频解析（媒体包 > 缓存同名 > 固定层 assets > 静默）、台词包文字覆盖、
    │   │                          媒体包形象图/视频优先、固定视频位复制、stageVideo 选层、playLineAudio 播放/释放、
    │   │                          audioState/layerSummary 人话摘要；MediaDelivery 留听本中继端点接口
    │   ├── InterceptActivity.kt   安守拦截页：一次轮换 + 全屏形象区（媒体包视频 / 个性化下发 / 固定层视频 /
    │   │                          媒体包形象图 / 固定层图，播放失败回图）+ 台词文字区 + 三按键 + 台词音频播放
    │   ├── PrivilegePass.kt       口令本地强校验（salt + HMAC 4 位段）+ 服务端签发预留 +
    │   │                          issueLocalCode / grantFor 范围时长豁免 / isExemptFor 逐包豁免
    │   ├── LocalLog.kt            本地日志：三层按天分文件、14 天环形保留、导出文本、summary() 摘要
    │   ├── EntertainmentApps.kt   内置娱乐包名表 + 补充调整名单持久化 + 已安装应用查询 + effective() 并集
    │   ├── InstalledAppCatalog.kt 自动应用清单：扫描已装应用、分类识别、排除通道、本地落盘、守护日志、回传预留
    │   │                          （同文件内 CatalogChannel.submit() 为通道回传接口预留）
    │   ├── UsageStatsReader.kt    今日娱乐时长：queryEvents 事件合并、硬窗口 [今日0点, 当前] 与格式化
    │   ├── ReportExporter.kt      回传 JSON：清单 + 今日时长 + 日志摘要、异步系统分享、下载目录「安守回传」、定时导出
    │   ├── ChannelUpload.kt       HttpsUploader（v0.1.16 起读 ChannelConfig）/ ReportScheduler（固定 00:05 精确闹钟）/
    │   │                          ReportReceiver（exportScheduled 后调 ChannelPull.onDailyAlarm 再重排闹钟）
    │   ├── CommandPacket.kt       指令包：RSA-SHA256 验签、nonce/seq/时间戳重放防护、更新规则与名单
    │   ├── SelfCheck.kt           四项真实状态读取（Shizuku/无障碍/UsageStats/设备管理员）
    │   │                          + accessibilityServiceAlive / rebindRequired 存活快照
    │   └── GuardDeviceAdminReceiver.kt   设备管理员接收器（空实现，仅供状态检测）
    └── res/
        ├── layout/
        │   ├── activity_main.xml  顶部标题 + 右上圆形按钮、SwipeRefreshLayout、底栏同排：
        │   │                      白胶囊（正式图标 + 文字，浅蓝选中）+ 右侧蓝色圆球
        │   ├── activity_settings_detail.xml 设置二级页：返回 + 标题、图标块卡片、动态输入区/执行小键/结果文字
        │   ├── activity_permission_hub.xml 权限全要页：返回 + 总览白卡（图标块/人话/状态胶囊）+ 九卡容器 permList + 底部说明
        │   ├── activity_intercept.xml 拦截页：全屏形象区（固定层图 + VideoView 视频位 + 提示）、台词文字区、三按键
        │   ├── activity_passcode_vault.xml 口令匣页：返回/导入、临期提醒卡、chip 组、口令卡片列、底部格式提示
        │   ├── page_status.xml     首页高频：守护状态一句人话 + 拦截状态副标题 + 守护服务存活卡 + 四项能力行 +
        │   │                      今日娱乐时长/当前模式/申请解锁入口（无 chip 组）
        │   ├── page_control.xml   chip 组 + 应用白卡（自动识别摘要 + 搜索框 + 卡片化名单增删）
        │   │                      + 规则白卡（当前是否拦截/为什么 + 模式/阈值/时段/开关 + 触发条件/悬浮窗提示）
        │   ├── page_instructions.xml 分组白卡 + 人话指令卡片列（时间/做了什么/结果/同类计数）+ 空状态
        │   ├── page_mine.xml      分组白卡列表十四行（权限全要/导入媒体包/通道/规则包/日志导出/特权口令/口令匣/守护抽查/回传导出/
        │   │                      导入指令包/回传地址/测试拦截/热更新检查/关于），权限行副标题 minePermissionValue 动态
        │   └── view_action_menu.xml 长按蓝球在上方「上行弹出」的三项选择菜单
        ├── drawable/
        │   ├── ic_launcher_foreground.xml / ic_launcher_background.xml
        │   │                      安守 Logo 自适应图标前景（盾牌+心+锁孔）/ 蓝色背景，108dp 网格
        │   ├── ic_linlin_placeholder.xml 固定层预置的琳琳形象占位矢量（蓝色圆形底 + 简化人像 + 心形小标），素材下轮替换
        │   ├── ic_fab_lock.xml    蓝球内白色锁矢量
        │   ├── ic_tab_status.xml / ic_tab_control.xml / ic_tab_instructions.xml / ic_tab_mine.xml
        │   │                      正式页签矢量：盾牌 / 锁 / 纸飞机 / 人像
        │   ├── bg_card.xml        白卡片圆角 24dp
        │   ├── bg_capsule.xml     白色胶囊底栏
        │   ├── bg_tab_selected.xml 选中项浅蓝胶囊底
        │   ├── bg_small_button.xml 小引导键 / 小入口键
        │   ├── bg_fab.xml         蓝色圆球
        │   ├── bg_chip.xml / bg_chip_selected.xml chip 未选中 / 选中（蓝边浅蓝底）
        │   ├── bg_circle_button.xml / bg_icon_block.xml / bg_sheet.xml
        │   │                      右上圆形按钮 / 行内小圆角图标块 / 抽屉上圆角
        │   ├── bg_search.xml / bg_row_card.xml  搜索框圆角灰底 / 应用行 12dp 圆角描边卡片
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
        │   ├── accessibility_service_config.xml  无障碍配置（typeAllMask + canRetrieveWindowContent
        │   │                      + canTakeScreenshot，截图能力 API 30+）
        │   └── device_admin_policies.xml         设备管理员策略声明
        └── values/
            ├── colors.xml         蓝色主题、浅色底、白卡片、状态色与文字色
            ├── dimens.xml         圆角 24dp、字号 17/15/13sp、图标块与圆形键尺寸
            ├── strings.xml        全量人话文案（app_name=安守）
            └── styles.xml         Theme.PhoneGuard（AppCompat DayNight NoActionBar）
```

## 内置娱乐应用包名表

`EntertainmentApps.kt` 的 `BUILT_IN` 是内置的常见娱乐应用包名表，**只有包名、无外部素材**，来源为各应用公开的包名常识。**哥哥定案（v0.1.5）：内置表默认生效拦截，不许用户手动勾选才生效**；用户勾选页降为「补充调整」，名单存于 `SharedPreferences(entertainment_apps)`；自动识别结果存于 `SharedPreferences(installed_app_catalog)`。三者并集为 `effective()`，相对锁判定与今日娱乐时长统计共用该口径。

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

统计实现（v0.1.5 修正）：`UsageStatsReader.todayEntertainmentMinutes()` 用官方 `UsageStatsManager.queryEvents(begin, end)`，硬窗口 `begin=今日本地 0 点`、`end=当前`；`ACTIVITY_RESUMED`/`ACTIVITY_PAUSED` 按包名配对合并前台区间，事件时间戳 `coerceIn(begin, end)`，末尾仍在前台的包计到 `end`，只累加 `effective()` 命中的包，总毫秒 `/60000` 向下取分钟。不再使用 `queryUsageStats(INTERVAL_DAILY, ...)` 的桶级 `totalTimeInForeground`（桶边界由系统日历日切分，与窗口相交的昨日/跨日桶会被计入，导致上午 10 点显示 5 小时 36 分）。使用前先由 `SelfCheck.read()` 确认使用情况访问已授权，未授权时状态页显示「需要开启使用情况访问」。完整口径见 `STATUS.md`「今日娱乐时长口径」。

## 自动应用清单与回传预留

`InstalledAppCatalog.kt`：

- `scan()` 用 `PackageManager.getInstalledApplications(0)` 枚举已装应用，输出 `Entry(pkg, label, category)`；`categoryName()` 依官方 `ApplicationInfo.category`（API 26+）映射游戏/视频/社交/音频等中文标签。Manifest 声明 `QUERY_ALL_PACKAGES` 与 `<queries>`（LAUNCHER / HOME），保证 Android 11+ 包可见性下能完整枚举。
- `autoDetected()` 判定娱乐类（v0.1.9 修复）：顺序 = `GuardEngine.isNeverIntercept` 白名单 → **排除通道** → `BUILT_IN` 直接纳入 → 内置排除关键词 → `CATEGORY_GAME`/`CATEGORY_VIDEO`/`CATEGORY_SOCIAL` 三类与包名/应用名关键词兜底（`KEYWORDS`）。
- **排除通道**：`EXCLUDE_KEYWORDS`（壁纸/图库/相机/编辑器/录屏/清理等中英文易误伤词，解决 `video`/`live`/`music`/`game` 宽关键词误判）+ 设备私有持久化名单 `exclusions()` / `addExclusion()` / `removeExclusion()` / `applyExclusionList()`（服务端/指令包下发接口预留，本轮不联网）；`buildReport()` 头部写排除数，被排除应用标「已排除」，`refresh()` 日志同步排除数。
- `refresh()` 在 `GuardApp.onCreate` 与 `MainActivity.onCreate/onResume` 调用：把自动识别结果写入 `SharedPreferences(installed_app_catalog)`，全量清单（包名/应用名/分类/是否默认管控）写 `filesDir/catalog/installed-apps.txt`，清单变化才写守护层日志（digest 去重）；同时调用 `CatalogChannel.submit(context, report)`。
- **回传接口预留**：`CatalogChannel.submit()` 当前固定返回 `false`，把清单存为 `filesDir/catalog/pending-upload.txt` 并记「通道未连接，应用清单已存本地待回传」守护日志；下轮接通道时替换此实现，不改 `effective()` 与统计逻辑。
- 用户勾选页「补充调整」只增减 `selected()`，不影响 `BUILT_IN` 与自动识别的默认管控；管控页 `controlAutoSummary` 显示「内置 20 项 + 自动识别 N 项已默认管控」。

## 相对锁：永不拦截白名单与豁免机制

`GuardEngine.kt`：

- `shouldIntercept(context, pkg)` = `!isNeverIntercept` ∧ `!PrivilegePass.isExemptFor(context, pkg)` ∧ `pkg in EntertainmentApps.effective(context)` ∧ `GuardRules.interceptAllowed(context)`；**日常模式默认只统计不拦**，达阈值 / 进专注时段 / 专注模式才进入拦截态；v0.1.7 起豁免按口令范围逐包判定（单应用范围只放行该包名，`GuardRules` 不再重复判断豁免）。完整触发条件见下节与 `STATUS.md`。
- `isNeverIntercept` 依次判定：安守自身（`context.packageName`）→ Muse 包名前缀（`com.facebook.stella`、`com.facebook.muse` 及 `.子包`，查不到完整名单即由前缀 + 白名单机制兜底；`com.facebook.stella` 为 Meta AI/Muse 的 Android 包名）→ `SYSTEM_WHITELIST`（电话 `com.android.dialer`/`com.google.android.dialer`/`com.android.phone` 等、短信 `com.google.android.apps.messaging`/`com.android.mms` 等、常见桌面、`com.android.systemui`/权限控制器/`com.android.settings`）→ 动态解析的当前默认桌面（`ACTION_MAIN` + `CATEGORY_HOME`）。
- `GuardAccessibilityService` 只处理 `TYPE_WINDOW_STATE_CHANGED` 取包名，命中后 `performGlobalAction(GLOBAL_ACTION_HOME)` 再以 `FLAG_ACTIVITY_NEW_TASK | FLAG_ACTIVITY_CLEAR_TOP` 拉起 `InterceptActivity`（传 `EXTRA_PACKAGE`）；同包名 1500ms 节流；拦截事件写守护层日志。
- `SYSTEM_ALERT_WINDOW` 权限用于 Android 10+ 从无障碍服务后台拉起提示页（AppLock / Lockout 同样要求），需用户在系统设置授予。
- 豁免期内不产生拦截；拦截页的「剩余时长」在无豁免时显示「暂无额度设置」，豁免时显示剩余分钟。

## 特权口令：本地强校验与服务端签发预留（v0.1.9 收紧）

`PrivilegePass.kt`：

- **旧规则已废**：`[A-Za-z0-9]{8,16}` + 末位「字符码和 mod 10」校验位，规则与示例编码公开可猜；测试审查岗高优先级项，本轮收紧。
- `LOCAL_RULE` 现为 `[A-Z0-9]{12,24}`（前缀 8–20 位 + **4 位强校验段**）、`validFrom=0`、`validUntil=Long.MAX_VALUE`、`serverSigned=false`、`source=local-strong-hmac`；`PasscodeRule` 另加 `signatureKeyId`，`SERVER_SIGNATURE_ALGORITHM=SHA256withRSA` 与 `verifyServerIssued(payload, signature)` 为**服务端签发验签预留**（本轮固定返回未接入，不参与判定、不降级放行）。
- `verify(context, input)` = 格式 → `strongCheck()`（`HmacSHA256(deviceSalt, 前缀)` 前 4 位映射 36 进制 alphabet）与 `MessageDigest.isEqual` 常量时间比较 → 有效期字段；「口令正确」= 通过本地强校验。`deviceSalt` 由 `SecureRandom` 首次生成，只存 `SharedPreferences(privilege_pass).device_salt`，**仓库不落任何口令明文、salt 或散列**，不回显。
- `issueLocalCode(context, 前缀)` 为端侧签发入口（设备内自检 / 后续通道对接）；`verifyCode(context, code)` 供 `PasscodeVault` 导入与一键使用。历史示例文本 `docs/examples/passcodes-v0.1.7.txt` 改为纯格式示意，旧编码在新版导入全部计入「不符」。
- 通过 → `grant()` 写入 `exempt_until = now + 30min` 并写守护日志；`grantFor()` 按范围/时长豁免、`isExemptFor()` 逐包豁免、`remainingMinutes()` 供拦截判定与「查看今日守护」读取。
- 输入入口：我的页「特权口令」→ 设置二级页内输入、长按蓝球菜单「输入特权口令」弹窗；两处均走同一个 `verify(context, …)` → `grant` 路径。v0.1.8 起拦截页改为「打开口令匣」，不再直接输入特权口令。

## 拦截规则层与测试拦截（v0.1.6）

`GuardRules.kt`：

- `State` = 模式（`DAILY`/`FOCUS`）、`dailyLimitMinutes`（默认 60）、`focusStartHour`/`focusEndHour`（默认 22/7，支持跨夜）、`interceptEnabled`、`source`；存 `SharedPreferences(guard_rules)`，可被验签指令包 `applyCommand()` 按字段白名单更新。
- `evaluate()` 产出 `Decision(intercepting, reason, mode, todayMinutes, limitMinutes, inFocusWindow, exempt, usageUnknown)`；`explain()` 按开关/豁免/专注模式/专注时段/权限缺失/达阈值/未达阈值逐情况生成**一句人话**，规则页与状态卡副标题直接展示。`todayMinutes()` 复用 `UsageStatsReader` 并做 30 秒缓存。
- 判定顺序：开关 → 豁免 → 专注模式/专注时段 → 今日累计 ≥ 阈值；`interceptAllowed()` 只做规则层放行，名单与白名单由 `GuardEngine` 负责。
- 技术侧修复：`GuardAccessibilityService.onServiceConnected` 在 XML 能力基础上显式设置 `serviceInfo.eventTypes=TYPE_WINDOW_STATE_CHANGED`；节流变量只在命中后记录（`lastInterceptPackage`/`lastInterceptAt`）；`startActivity` 失败写守护日志并提示 `SYSTEM_ALERT_WINDOW`；`canDrawOverlays()` 供规则页提示。
- **测试拦截**：我的页「测试拦截」→ `GuardAccessibilityService.simulateIntercept()` 模拟 `com.ss.android.ugc.aweme` 命中，走「回桌面 → 拉起提示页」同一链路，`InterceptActivity` 读 `EXTRA_TEST` 显示自检标题、`EXTRA_REASON` 显示拦截原因，成功/失败都写守护日志。仅验收用。
- **真机验收结论行**（规则页 `controlRulesVerified`）：哥哥实测抖音已被强制拦截关闭、拦截链路真机已通；开发阶段默认只统计不拦规则保持；`MainActivity.renderRules()` 按 `SelfCheck.accessibilityEnabled` 在「当前已关无障碍服务，先不拦 / 无障碍服务已开启，按上述条件拦截」间切换人话。

## 回传导出与 HTTPS 上报预留

`ReportExporter.kt` / `ChannelUpload.kt`：

- `buildJson()` 用 Android 平台自带 `org.json` 生成 `anshou.report.v1`：`installed_apps`（包名/应用名/分类/是否默认管控）、`installed_count` / `default_managed_count`、`today_usage_minutes` 与可读文本、`guard_log_summary`（`LocalLog.summary()` 三层行数 + 最近 20 条）、`rules`（模式/阈值/专注/开关/当前是否拦截与原因/豁免到期/规则来源）。
- `exportAndShare(context, onResult)`（v0.1.9 修复，我的页「回传导出」）：后台 `Thread` 跑 `exportOnly()`（`trim` → `buildJson` → 写 `cacheDir/export/anshou-report-<时间>.json` → `writeToDownloads()` 写下载目录 **「安守回传」**（API 29+ `MediaStore.Downloads.RELATIVE_PATH`，低版本公共目录，失败回退 `getExternalFilesDir`）→ `HttpsUploader.submit`），`Handler(Looper.getMainLooper())` 回主线程发 FileProvider `ACTION_SEND` chooser 与结果回调；UI 线程不做 IO/网络，二级页显示「生成中 / 已生成 / 失败」。
- `exportScheduled()` + `ReportScheduler` + `ReportReceiver`（`android:exported=false`，后台线程落盘）实现定时导出，`GuardApp.onCreate` 注册；定时路径不弹界面。**v0.1.9 修复**：`ReportScheduler` 取消 `setInexactRepeating`（会顺延漂移），`cancel` 旧闹钟 → `nextTriggerAt()` 次日固定 00:05 → `setExactAndAllowWhileIdle`；API 31+ `canScheduleExactAlarms()` 不可用时 `setWindow` 固定 10 分钟窗口；Manifest 加 `SCHEDULE_EXACT_ALARM`；触发后重排下一固定时刻。
- `HttpsUploader`（v0.1.16）：配置读 `ChannelConfig`（`channel_config.upload_url`，只接受 https://，默认未配置、地址不回显）；`X-Anshou-Signature` = `HmacSHA256(body, upload_sign_key)` 的 Base64，`X-Anshou-Schema` 标 schema；地址未配置/非 https 固定跳过并记守护日志。签名密钥仅存设备私有配置，不进仓库、不进日志、不回显。
- **通道骨架与定时拉取（v0.1.16）**：`ChannelConfig` 为唯一收口处（地址/密钥/签名头/四个端点拼接/`configured()`/`status()`）；`InstructionChannel` 按可配置地址预埋 GET 与 HMAC 头，只记响应码与守护日志，不解析响应体、不写规则、不假装服务端闭环；`ChannelPull.onDailyAlarm()` 由 `ReportReceiver`（既有固定 00:05 闹钟）调用，依次跑指令拉取与 `HotUpdate.checkAll()`，地址未配置时跳过并写守护日志，不报错不崩、不降级为不验签通过。

## 指令包下行预留

`CommandPacket.kt` + `docs/COMMAND_PACKET.md`：

- 包格式：`version=1` / `nonce` / `timestamp` / `seq` / `payload` / `signature`；payload 可选字段 `mode` / `daily_limit_minutes` / `focus_start_hour` / `focus_end_hour` / `intercept_enabled` / `entertainment_add` / `entertainment_remove`。
- 规范化签名串字段顺序写死、与 JSON 排版无关；`SHA256withRSA` 验签内置公钥 `assets/anshou_public_key.pem`；验签通过后才做时间戳窗口（±365 天）、seq 单调、nonce 去重（留 100 条），再 `GuardRules.applyCommand()` 与 `EntertainmentApps.save()`；拒绝不改任何规则，结果写指令层日志。
- 我的页「导入指令包」用 `ACTION_OPEN_DOCUMENT` + `onActivityResult` 读文件，Toast 反馈并刷新规则页/指令页/名单/今日时长。
- 示例包 `docs/examples/command-packet-v0.1.6.json` 由沙盒外置私钥真实签名、内置公钥自校验通过；**签名私钥不进入客户端与公开仓**。

## 设置二级页与拦截页媒体分层（v0.1.8 骨架 / v0.1.10 轮换 / v0.1.11 热更新）

- **二级页**：`MainActivity.openSetting(key)` → `SettingsDetailActivity`（`EXTRA_KEY`，`exported=false`，左上返回 `finish()`）。十二项 key 与 `Kind`（INFO / PASSCODE / CHANNEL_CONFIG / ACTION_*，含 `ACTION_HOT_UPDATE` / `ACTION_MEDIA_IMPORT`）集中在 `specOf()`；「导入媒体包」经 SAF 选 zip，后台走 `HotUpdate.importMediaZip()` 流式落盘与统一状态机；信息直接写在白卡、输入在 `detailExtra` 内嵌、操作点 `detailAction` 小键并在 `detailResult` 给人话结果。「规则包版本」与「热更新检查」页拼接 `HotUpdate.status()` 显示三类包版本与文件清单；热更新检查在后台 `Thread` 跑 `checkAll()` 后 `runOnUiThread` 回填。**我的页各项不再用底部弹出卡片。**
- **拦截页骨架**：`interceptStage`（固定层图 / `VideoView` 视频位 / 人话提示）→ 台词文字区（`interceptLine` 轮换台词 + 被拦应用 / 原因 / 剩余时长 / `interceptMediaState` 媒体层摘要）→ 三枚小键（申请解锁 / 打开口令匣 / 知道了）。
- **媒体分层**：`InterceptMedia` 的 `fixed` / `fixed_video` / `media_pack` / `personalized_audio_cache` / `personalized_video_delivery`；目录 `assets/media/fixed/`（固定层仓库下发位）、`filesDir/hotupdate/media/active/`（媒体包热更新同名覆盖）、`filesDir/media/audio`、`filesDir/media/video`、`filesDir/media/fixed`（固定视频复制位）。
- **六条台词与轮换（v0.1.11）**：`FIXED_LINES` 六条 `line_01..06.mp3` + `intercept_line_1..6` + `lineId=rest-reminder-01..06`；`selectLine()` 按 1→6→1 推进（游标存 `SharedPreferences(intercept_media).line_index`），`InterceptActivity.onCreate` 只推进一次，台词与音频共用同一条目。`dialogueText()` 取 `HotUpdate.activeDialogueTexts()` 台词包六句，缺条目回落固定层；`resolveAudio()` = 媒体包同名 > 个性化缓存同名 > 固定层 assets（`AssetFileDescriptor` 直喂 `MediaPlayer`，压缩资产回退复制）> 静默；`playLineAudio(context, line)` 完成/出错自动释放、fd 用完即关。
- **形象图/视频（v0.1.11）**：`stageVideo()` 选层 = 媒体包视频（`linlin_portrait.mp4`）> 个性化视频下发 > 固定层预置视频（`assets/media/fixed/linlin_portrait.mp4` 复制到私有目录）> 固定层图；`hotPortraitImage()` 取媒体包 `linlin_portrait.png/.jpg` 覆盖 `ic_linlin_placeholder`；`setOnErrorListener` 与启动失败回退到图并写守护日志。`audioState()` / `layerSummary()` 给「形象层 · 台词第 N 条 · 音频状态」人话摘要。`MediaDelivery` 仍只留听本中继端点接口，不与热更新通道混用。
- **CI 截图入口**：`MainActivity.EXTRA_CI_PREVIEW_INTERCEPT`，adb 启动 exported 主界面后由应用内部拉起非导出拦截页；`scripts/capture_screenshots.sh` 先 `am force-stop` 再**重截一次**，末尾做五图哈希自检（非空、逐张 sha256、`intercept != mine`），workflow 另下载 v0.1.9 五页附件做同样核实。仅验收用，不对外暴露组件导出。

## 统一热更新（v0.1.11 落地 / v0.1.12 借鉴成熟开源方案重写）

**v0.1.12 起不再手搓底层**：借鉴 TUF 规范（签名元数据/版本单调/Canonical JSON/targets 清单）、Chromium Component Updater 状态机与 CRX3 签名容器、Omaha protocol_3.1 三段式与 ping-back 错误码，真实引入 OkHttp 4.12.0 / Okio 3.6.0（Apache-2.0）做下载与 I/O，用 AndroidX `AtomicFile` 做版本状态原子提交，按 Snyk Zip Slip 修复用 canonicalPath 校验解压落点。各层来源与落点全文见 `docs/HOT_UPDATE.md` §0，`CODEMAP.md` 依赖表与借鉴来源逐条注明许可。

`HotUpdate.kt` + `docs/HOT_UPDATE.md`：

- **三类包**：`PackType` = `RULES("rules","anshou.rules.v1")` / `MEDIA("media","anshou.media.v1")` / `DIALOGUE("dialogue","anshou.dialogue.v1")`；manifest 信封含 `schema/type/version/issuedAt/ttlHours/package_sha256/files[]/payload/signature/key_id`。`version` 整数单调、`files[]` 为逐文件 `name/sha256/size` 清单。
- **流水线（v0.1.12）**：`checkAndApply()` 按 Omaha 三段式用 OkHttp 下载 `{base}/hotupdate/manifest/{type}` → TUF 口径验签与版本判断 → `{base}/hotupdate/package/{sha256}` 取 zip 并用 Okio `HashingSource.sha256` 核 `package_sha256` → `applyZip()` 按 Chromium 状态机：`unzipStage()`（Okio 流式 + canonicalPath Zip Slip 校验）→ `verifyStage()`（包内 manifest 的 `canonicalJson()` Canonical JSON 串 `SHA256withRSA` 验签，内置公钥 `assets/anshou_public_key.pem` 与指令包同根；有效期、版本单调、`files[]` 逐项 sha256+size）→ Install（`active` 重命名为 `previous`、`staging` 重命名为 `active`）→ `setVersion()` 用 `androidx.core.util.AtomicFile` 原子提交 `state.json`（首次从旧 SharedPreferences 迁移）→ `applyEffects()` → 失败走 `finishFailure()` 并记 `ping-back errorcat=<StageError>` 守护日志。任一步抛错或生效失败：删 staging、必要时用 previous 恢复 active、写 `state.json.error`；`rollback()` 可手动把 previous 换回 active 并重新生效。`applyLocalZip()` 为离线导入验收入口。
- **生效动作**：规则包 `rules.json` 字段白名单 → `GuardRules.save()`（source `rules-pack-v<version>`）、`EntertainmentApps.save()`（replace/add/remove 补充调整名单）、`InstalledAppCatalog.applyExclusionList()`（排除通道）；台词包 `dialogue.json` 六句；媒体包按文件名被 `InterceptMedia` 读取，无需额外写入。内置表与自动识别结果仍是默认管控基线。
- **状态与界面**：`HotUpdate.status()` 输出三类包版本号、文件数、上次失败原因与通道状态；「我的 → 热更新检查」后台跑 `checkAll()`（地址为空/非 https 时直接给「通道地址未下发，暂不能热更新（本地版本不变）」），「规则包版本」页拼接同一状态。三类包各自独立回滚，不构成跨包事务。

## 界面规格

`docs/UI_SPEC.md` 是界面打磨的唯一口径：24dp 圆角白卡、36dp 图标块、状态胶囊、17/15/13sp 字号、16/12/10dp 间距、白胶囊底栏 + 同排蓝球；各页落点与禁止项（裸列表裸文字、「立即锁机」字样、孤立浮起圆球）逐条写死。底部抽屉仅保留给长按菜单的申请解锁 / 今日守护等信息展示与名单补充调整弹窗；**我的页各项改独立二级页**。

## 依赖与借鉴来源（新增依赖逐条注明来源与用途）

| 依赖 / action | 来源 | 用途 |
|---|---|---|
| `androidx.core:core-ktx:1.13.1` | AndroidX，Apache-2.0 | `FileProvider` 生成日志导出 txt 的 content URI 供 `ACTION_SEND` 分享 |
| `androidx.swiperefreshlayout:swiperefreshlayout:1.1.0` | AndroidX，Apache-2.0 | 下拉刷新 |
| `com.squareup.okhttp3:okhttp:4.12.0`（v0.1.12 新增） | [square/okhttp](https://github.com/square/okhttp/tree/parent-4.12.0)，Apache-2.0 | 统一热更新的 HTTPS 下载、超时/连接池、禁重定向；替代手写 `HttpURLConnection` |
| `com.squareup.okio:okio:3.6.0`（OkHttp 传递依赖） | [square/okio](https://github.com/square/okio)，Apache-2.0 | `Source`/`Sink`/`BufferedSource` 流式解压 I/O、`HashingSource.sha256` 包体与清单摘要 |
| `dev.rikka.shizuku:api:13.1.5` | [RikkaApps/Shizuku-API](https://github.com/RikkaApps/Shizuku-API)，Maven Central，MIT | `pingBinder()`、`isPreV11()`、`checkSelfPermission()`、`requestPermission()`、binder 生命周期监听器 |
| `dev.rikka.shizuku:provider:13.1.5` | 同上（官方要求支持 Shizuku 时必加） | `rikka.shizuku.ShizukuProvider`，AAR 清单自动合并 `API_V23` 权限与 `V3_SUPPORT` 元数据 |
| `androidx.appcompat:appcompat:1.7.0` | AndroidX | `AppCompatActivity` 宿主 |
| `softprops/action-gh-release@v2` | [softprops/action-gh-release](https://github.com/softprops/action-gh-release)，MIT | 创建 GitHub Release 并上传 APK 资源 |
| `reactivecircus/android-emulator-runner@v2`（本轮新增） | [ReactiveCircus/android-emulator-runner](https://github.com/ReactiveCircus/android-emulator-runner)，MIT | 在 KVM ubuntu runner 上拉起官方 `emulator` + `system-images;android-35;google_apis;x86_64` 并运行截图脚本 |
| `actions/checkout@v4` / `actions/setup-java@v4` / `gradle/actions/setup-gradle@v4` / `actions/upload-artifact@v4` | GitHub / Gradle 官方 action | 检出、JDK 17、Gradle 缓存、artifact 上传 |

**借鉴的开源/官方写法（仅借鉴机制，未引入其代码、依赖或素材）**

- **开源锁机应用「Lockout」**（Android app locker，README *How it works*）：`AccessibilityService` 收到 `TYPE_WINDOW_STATE_CHANGED` 后由纯函数在事件到达瞬间判定锁目标、零轮询，命中即 `GLOBAL_ACTION_HOME` 再拉起 BlockActivity。本工程 `GuardAccessibilityService` + `GuardEngine.shouldIntercept` + `InterceptActivity` 采用同一条链路；名单判定走 SharedPreferences 内存读。
- **开源应用锁「AppLock」**（Kotlin + Jetpack Compose；[GitCode 镜像解析](https://gitcode.com/gh_mirrors/applock1/AppLock) 与 [Gitee 自我约束型 AppLock](https://gitee.com/yaodongh/applock)）：`AppWatchService` 用 `AccessibilityService.TYPE_WINDOW_STATE_CHANGED` 监测前台包名，锁定目标一出现即用自己的全屏 Activity 覆盖；前台窗口变化 + 命中后展示反馈页 + 阻断事件日志。本工程安守提示页与拦截日志按该思路实现。
- **开源「Touch Blocker」**（Flutter + Kotlin 原生）：事件驱动前台检测（`TYPE_WINDOW_STATE_CHANGED`）、包名集合 O(1) 判定、`SharedPreferences` StringSet 名单持久化与 `onServiceConnected` 缓存。本工程名单持久化与事件驱动判定沿用该通行写法。
- Android 官方 `AccessibilityService#takeScreenshot(int, Executor, TakeScreenshotCallback)`、`AccessibilityService.ScreenshotResult#getHardwareBuffer/getColorSpace`、`Bitmap.wrapHardwareBuffer`（API 30+）与 `AccessibilityServiceInfo` 的 `android:canTakeScreenshot` / `CAPABILITY_CAN_TAKE_SCREENSHOT`：用于我的页「守护抽查」手动截图，PNG 写入 `filesDir/screenshots/`；配置见 `accessibility_service_config.xml`。
- Android 官方「Create an accessibility service」指南：`accessibility_service_config.xml` 配置 `canRetrieveWindowContent` 与事件类型；本工程不读取窗口层级、不执行手势。
- Shizuku 权限检查与监听器注册/注销：[Shizuku-API README Guide](https://github.com/RikkaApps/Shizuku-API#guide) 与 `demo/.../DemoActivity.java`；`ShizukuProvider` 声明取自官方 demo 的 `AndroidManifest.xml`。
- 无障碍是否开启：AOSP SettingsLib `AccessibilityUtils#getEnabledServicesFromSettings`（读 `Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES`，按 `ComponentName` 匹配）。
- UsageStats 权限：`AppOpsManager.checkOpNoThrow(OPSTR_GET_USAGE_STATS, ...)` 通行开源写法（对照 AOSP `UsageStatsService#hasPermission` 的 `MODE_DEFAULT` 回落语义）；时长读取用 Android 官方 `UsageStatsManager.queryEvents(long,long)` / `UsageEvents.Event`（`ACTIVITY_RESUMED=1`、`ACTIVITY_PAUSED=2`，与旧 `MOVE_TO_FOREGROUND`/`MOVE_TO_BACKGROUND` 同值）与 `UsageStats`/`queryAppUsageDuration` 官方文档对日历日对齐桶的说明；分类识别用官方 `ApplicationInfo.category` 常量。
- CI 模拟器截图：GitHub 官方 ubuntu runner 的 `/dev/kvm` udev 放行写法、`reactivecircus/android-emulator-runner` README 的 `api-level: 35 / arch: x86_64 / profile: pixel_5 / disable-animations` 配置，配合 Android 官方 `adb install` / `am start` / `uiautomator dump` / `input tap` / `screencap` / `adb pull` 与 `gh release download|upload` 完成四页 + 拦截页共五张截图与附件上传；脚本 `scripts/capture_screenshots.sh` 为本工程手写。
- 拦截链路加固：Android 官方 `AccessibilityService.getServiceInfo/setServiceInfo`、`AccessibilityServiceInfo.eventTypes/notificationTimeout`、`Settings.canDrawOverlays`（后台启动 Activity 的悬浮窗前提），以及 `TYPE_WINDOW_STATE_CHANGED` 事件包名语义；失败留痕与节流写法借鉴 Lockout / AppLock 的阻断事件日志思路。
- 回传导出：Android 官方 `MediaStore.Downloads.RELATIVE_PATH` / `IS_PENDING`（分区存储）、`FileProvider` + `ACTION_SEND`、`AlarmManager.setExactAndAllowWhileIdle` / `setWindow` / `canScheduleExactAlarms()` + `PendingIntent.FLAG_IMMUTABLE`、`HttpURLConnection`、平台自带 `org.json`；签名头用 JDK `Mac.getInstance("HmacSHA256")` 通行写法。
- 指令包：JDK `java.security.Signature` / `KeyFactory` / `X509EncodedKeySpec`（`SHA256withRSA`），非对称签名与验签公钥内置、私钥不入库的约束取自 `docs/ARCHITECTURE.md`「信任根与密钥」；`ACTION_OPEN_DOCUMENT` + `onActivityResult` 为 Android 官方 SAF 导入写法。
- 应用图标与搜索：`PackageManager.getApplicationIcon`、`TextView` 的 `TextUtils.TruncateAt.END` 省略、`androidx.core.widget.doOnTextChanged`（core-ktx）即时过滤；均为平台/AndroidX 现有 API，未引入新依赖。
- 设备管理员：Android 官方「通过设备管理政策增强安全性」`isAdminActive` + `ACTION_ADD_DEVICE_ADMIN`/`EXTRA_ADD_EXPLANATION`，以及 AOSP `samples/DataWiper/MyAdmin.java`。
- 文件分享：Android 官方 `FileProvider` + `Intent.createChooser(ACTION_SEND)`；`cache-path` 限定在 `cacheDir/export/`。
- 崩溃捕获：`Thread.setDefaultUncaughtExceptionHandler` 通行写法，记录后交回系统默认处理器。
- 口令匣（v0.1.7）：Android 官方 `ACTION_OPEN_DOCUMENT` + `ContentResolver.openInputStream`（SAF 文本导入）、`SharedPreferences` + 平台自带 `org.json` 的 JSONArray/JSONObject 持久化、`SimpleDateFormat`/`Calendar` 日期与有效期计算；均为平台现有 API，未引入新依赖或素材。
- 服务存活自检（v0.1.7）：Android 官方 `AccessibilityService` 连接生命周期（`onServiceConnected` / `onDestroy`）与 `Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES` 只反映开关不反映进程内实例的区分；用进程内 `@Volatile instance` 与连接/断开时间戳判断，覆盖安装后的重新绑定提示指向 `ACTION_ACCESSIBILITY_SETTINGS`。
- 设置二级页（v0.1.8）：Android 官方 Activity 返回栈与 `finish()` 的二级页面导航写法、`EditText` 输入类型（`TYPE_TEXT_VARIATION_PASSWORD` / `TYPE_TEXT_VARIATION_URI`）、`ACTION_OPEN_DOCUMENT` + `onActivityResult` SAF 文件选择；均为平台现有 API，未引入导航库或新依赖。
- 拦截页媒体三层（v0.1.8）：Android 官方 `MediaPlayer`（`setDataSource` / `prepare` / `start` / `setOnCompletionListener` / `setOnErrorListener` / `release`）与 `VideoView`（`setVideoPath` / `start` / `setOnCompletionListener` / `stopPlayback`）播放与生命周期写法；媒体包按内容摘要寻址、验签后落盘与失败回滚的口径沿用 `docs/ARCHITECTURE.md` 的签名与回滚纪律。仅借鉴机制，未引入播放器库、图标库或第三方素材。
- 审查岗高优先级修复（v0.1.9）：Android 官方 `Handler` / `Looper.getMainLooper()` 主线程回投、`AlarmManager.canScheduleExactAlarms()` / `setExactAndAllowWhileIdle` / `setWindow` / `cancel` 与 `SCHEDULE_EXACT_ALARM` 权限；JDK `Mac.getInstance("HmacSHA256")`、`SecureRandom`、`MessageDigest.isEqual` 常量时间比较；均为平台/JDK 现有 API，未引入新依赖或素材。
- 固定层台词轮换与视频位（v0.1.10）：Android 官方 `AssetManager.list/openFd/open` 与 `AssetFileDescriptor`、`MediaPlayer.setDataSource(FileDescriptor, offset, length)`、`VideoView.setVideoPath/setOnErrorListener/setOnCompletionListener/stopPlayback`；CI 核实用 GitHub CLI `gh release download` 与 coreutils `sha256sum`。均为平台/工具现有 API，未引入新依赖或素材。
- 统一热更新（v0.1.11）：JDK `java.util.zip.ZipInputStream`/`ZipEntry`、`MessageDigest("SHA-256")`、`Signature.getInstance("SHA256withRSA")` + `KeyFactory`/`X509EncodedKeySpec`（验签写法与 `CommandPacket` 同根）、Android 官方 `HttpURLConnection`、`BitmapFactory.decodeFile`、`org.json` 平台自带解析；包体 sha256 寻址、验签后落盘与失败回滚口径沿用 `docs/ARCHITECTURE.md` 的签名与回滚纪律。均为平台/JDK 现有 API，未引入新依赖或素材。
- **热更新底层借鉴成熟开源方案（v0.1.12，不手搓）**：[TUF 规范](https://theupdateframework.io/specification/latest)（CNCF，签名元数据、version 单调防回滚攻击、expires 防冻结/快进、targets 的 hashes+length、信任根不依赖外部 PKI、Canonical JSON 签名）对应 manifest / `files[]` / `key_id` / `issuedAt+ttlHours` / `HotUpdate.canonicalJson()`；[Chromium `component_unpacker.h`](https://chromium.googlesource.com/chromium/src/+/main/chrome/browser/component_updater/component_unpacker.h) 与 [`crx3.proto`](https://chromium.googlesource.com/chromium/src/+/main/components/crx_file/crx3.proto)（BSD-3）的 `Verify → Unzip → Install → Finish`、任一步失败即 Finish、错误码枚举、签名容器 + zip 归档，对应 `unzipStage`/`verifyStage`/切换/`finishFailure` 与 `StageError`；[Omaha protocol_3.1](https://chromium.googlesource.com/chromium/src/+/main/docs/updater/protocol_3_1.md) 的 Update Check → Download → Ping-back、hash/size 不符算下载错误、ping-back 错误分类，对应 `checkAndApply()` 与 `ping-back errorcat` 守护日志；**真实引入** OkHttp 4.12.0 / Okio 3.6.0（Apache-2.0）做下载、流式 I/O 与摘要（`HashingSource.sha256`）；[AndroidX `AtomicFile`](https://developer.android.com/reference/android/util/AtomicFile)（AOSP/Apache-2.0）的 `startWrite/finishWrite/failWrite` 做 `state.json` 版本状态原子提交（首次从旧 SharedPreferences 迁移，覆盖安装保数据）；[Snyk Zip Slip](https://snyk.io/research/zip-slip/)（2018-06-05）与 [奇安信 Android ZipSlip 章节](https://mdr.skyeye.qianxin.com/forum/share/4882) 的 `getCanonicalPath()` 落点校验、拒绝 `../` 与绝对路径，对应 `unzipStage()` 的 canonicalPath 前缀断言。只借鉴规范与成熟库能力，未引入上述项目源码、素材或私钥；全文见 `docs/HOT_UPDATE.md` §0。
- **CI 截图加固（v0.1.12）**：v0.1.11 四页附件出现同图，`capture_screenshots.sh` 加启动前清场、启动态页签层级诊断 notice、单页同图最多三次重试、五图**两两哈希不同**断言与逐张 `::notice::` 哈希输出；沿用 GitHub CLI `gh release download` 与 coreutils `sha256sum`。
- 界面结构（状态点、胶囊底栏、卡片、下拉刷新）用 Android 原生 View + AndroidX SwipeRefreshLayout 实现，未引入 UI 框架或图标库。
- **界面语言参照：FluxDown**（用户提供的视觉参照物，仅用于同构落地：悬浮胶囊四页签、浅蓝选中、胶囊右侧同排蓝色圆球、点按/长按上行菜单、24dp 白卡片、图标块 + 状态胶囊、顶部标题 + 右上圆形按钮、chip 组、底部抽屉）。仅作视觉参照，**未引入其代码、依赖或素材**；Logo、页签图标与行内图标均为本工程自绘矢量 / 文字块，无外部图标库。

## 关键约定

- 中文名固定「安守」：`<application>` 与 `.MainActivity` 的 `android:label` 均显式指向 `@string/app_name`（桌面显示名、系统应用名单/最近任务），关于页、README 标题、日志导出标题与文件名同步；`GuardApp` 把 `PackageManager.getApplicationLabel()` 解析结果写入守护层日志供查漏。包名固定 `com.zjh1934.phoneguard`、英文仓名 `phone-guard`，后续不得变更（覆盖安装保数据的前提）。
- `compileSdk 35` / `minSdk 26` / `targetSdk 35`；JDK 17；Gradle 8.9；默认 `versionName=0.1.18`，关于页读 `BuildConfig.VERSION_NAME`。截图能力 `takeScreenshot` 要求 API 30+，代码以 `Build.VERSION.SDK_INT` 守卫并给出人话提示。
- 发布签名：`app/build.gradle.kts` 仅在 `RELEASE_KEYSTORE_FILE` 与三个口令/别名环境变量齐备时挂 `signingConfigs.release`；CI Secrets 在 runner 临时目录还原 keystore，仓库不落签名文件与口令。`versionCode`/`versionName` 可由 `-PreleaseVersionCode` / `-PreleaseVersionName` 注入。
- 通道密钥注入（v0.1.18）：`app/build.gradle.kts` 从环境变量 `ANSHOU_UPLOAD_SIGN_KEY` 或本地 `local.properties`（`.gitignore` 排除）读密钥，生成 `BuildConfig.UPLOAD_SIGN_KEY`；`ChannelConfig` 默认基址 `DEFAULT_BASE_URL=https://anshou-relay.1934074843.workers.dev`，`configured()` 要求 https + 密钥齐备，未就绪时跳过联网并写守护日志，不误报、不降级为不验签通过。密钥值不进仓库、不进日志、不回显。
- 视觉规格（FluxDown 界面语言）：蓝色主题 + 浅色底、白卡片圆角 24dp、轻阴影；状态色绿=正常 / 橙=待处理 / 灰=提示、异常红；字号 17/15/13sp；顶部大标题左对齐 + 右上圆形图标按钮；白胶囊底栏悬浮安全区上方、四页签正式图标 + 文字、选中项浅蓝胶囊底；**蓝色圆球与胶囊同排、位于右侧**，与底栏不再分离；大圆角白卡内行左侧小圆角图标块、右侧状态胶囊；不堆图标、不放大标题、不做全宽大按钮。**四页顶部搜索框已移除**；**我的页各项改带返回的独立二级页**，底部抽屉只留给长按菜单信息与名单补充调整弹窗。
- **主操作蓝球语义写死**：`bottomBar` 为 `0dp + weight=1` 占满剩余宽度，`mainAction` 是同一 `bottomBarRow` 水平行的右侧 `ImageButton`（`center_vertical`、与胶囊同为 6dp elevation），不存在悬浮在底栏上方的布局，旧的 100dp 浮起底边距尺寸已删除。点按=申请解锁入口（提交申请说明 + 指令层日志）；长按=在蓝球上方「上行弹出」选择菜单（申请解锁 / 输入特权口令 / 查看今日守护，用 `PopupWindow.showAsDropDown` 负 y 偏移实现）。用户界面只做查看与申请，不含主动锁机动作；锁机是守护方的事。
- **默认管控写死**：`effective()` = 内置表 ∪ 自动识别 ∪ 用户补充，内置表与自动识别（游戏/视频/社交娱乐类）无需勾选即生效；白名单（Muse/安守自身/桌面/电话/短信/系统设置）永不拦截。
- 状态刷新：`SwipeRefreshLayout` 下拉刷新 + `onResume()` 重读 + Shizuku 三个监听器回调；引导一步直达设置，返回自动复检。**状态页 chip 筛选组与刷新提示已移出首页**，四项能力行全量展示。
- 本地日志：三层写入 `filesDir/logs/`，文件名 `层-yyyy-MM-dd.log`，`LocalLog.trim()` 在应用启动与导出前清理 14 天窗口之外的文件；守护层记录权限状态变化、应用启动、拦截事件、口令校验/豁免、抽查截图结果；指令层记录申请解锁；崩溃层由 `GuardApp` 未捕获异常处理器写入；导出合并三层文本到 `cacheDir/export/` 经 FileProvider 分享。
- 引导落点：无障碍 → `ACTION_ACCESSIBILITY_SETTINGS`；UsageStats → `ACTION_USAGE_ACCESS_SETTINGS`（`package:<包名>`）；设备管理员 → `ACTION_ADD_DEVICE_ADMIN`；**Shizuku 无对应系统设置页**，服务未运行拉起/获取管理器，已运行未授权按官方示例一步 `requestPermission`。v0.1.15 起九项权限另在「我的 → 权限全要」集中页逐项引导（`PermissionHub.intentsFor()`），状态页四项能力引导键沿用不变。
- 通道、规则包与服务端下发口令验签、自动抽查回传尚未接入，界面写人话状态（「通道未连接」「暂无规则包」「暂无指令记录」「暂无额度设置」等），不含「已实现」的误导表述。

## CI 链路与发版链路

`push/PR → main` 或 `workflow_dispatch`；`permissions: contents: write`（打 tag 与发 Release 需要）；`concurrency: phone-guard-ci-${{ github.ref }}`（`cancel-in-progress: false`，串行化同分支运行，避免两个发版 job 争抢同一版本 tag）。

1. **job `build-debug-apk`**：`actions/checkout@v4` → `setup-java@v4`(17) → 接受 licenses + runner 预置 `sdkmanager` 装 platform 35 / build-tools 34+35 → `setup-gradle@v4` → `bash ./gradlew --no-daemon --stacktrace assembleDebug`（`set -o pipefail` + `tee build.log`）→ v0.1.17 起新增 `Worker contract self-test`（`node server/worker/scripts/contract_test.mjs`，只用 Node 内置模块与仓库真件，无需 npm registry / Cloudflare 账号，四场景 12 项断言，不过则后续 job 按依赖跳过）→ 成功上传 `phone-guard-debug-apk`；失败上传 `ci-build-log` 并把关键错误行转成 check-run annotations。
2. **job `release`**（`needs` 上一 job，且**仅 push 且 commit message 含 `[release]`**，输出 `version`）：全量 checkout → JDK / SDK / Gradle 同上 → 校验四个签名 Secrets 齐备 → 在 `$RUNNER_TEMP` 还原 keystore → 从已有 `v0.*` tag 计算下一版本号（首个 `v0.1.0`，之后补丁位 +1）→ `assembleRelease`（注入 versionCode/versionName）→ `apksigner verify --print-certs` → 用 `-PreleaseVersionCode=2` 再出一版并比对两版证书 SHA-256 与包名（同签名同包名静态验证）→ 复制为 `phone-guard-vX.Y.Z.apk` → `git tag` + push → `softprops/action-gh-release@v2` 以 `docs/RELEASE_NOTES.md` 为正文上传 APK；失败上传 `ci-release-build-log` + 错误注解。
3. **job `emulator-screenshots`**（`needs: release`、同一 `[release]` 条件、读 `needs.release.outputs.version`）：checkout → JDK 17 → udev 放行 `/dev/kvm` → `gh release download` 取本版 APK → `reactivecircus/android-emulator-runner@v2`（api-level 35 / google_apis / x86_64 / pixel_5 / 关动画）运行 `scripts/capture_screenshots.sh <版本>`：装 APK、启动 MainActivity、`uiautomator dump` 定位四个页签文字（取 y 最大者避开顶部标题）、`input tap` 切页、`screencap` + `adb pull` 输出 `screenshots/anshou-<版本>-{status,control,instructions,mine}.png`（取不到层级时按 `wm size` 与布局 16/24/56/12dp 推算坐标）；再 `am force-stop` 清掉既有 task，以 `am start -n .../.MainActivity --ez ci_preview_intercept true` 经应用内入口拉起非导出拦截页，**force-stop 后重截一次**（v0.1.10），截第五张 `anshou-<版本>-intercept.png`；脚本末尾做五图完整性自检（均非空、逐张 sha256、断言 `intercept != mine`）。job 内另有 `Verify v0.1.9 five-page screenshots are distinct` 步骤下载 v0.1.9 五页附件做 sha256 撞图核实并输出 notice。→ 上传 artifact `phone-guard-<版本>-screenshots` → `gh release upload` 把五张图挂到 Release 附件。v0.1.16 起同一 `script` 在五图自检后另跑 `scripts/probe_autostart.sh`，逐条试第 25 项相关接口并输出 `::notice::item25 …`（AOSP 镜像，只作接口存在性/权限边界依据，不冒充 HyperOS 真机读数）。该 job 在 release 之后独立运行，失败不影响 APK 与 Release。

产物路径：debug `app/build/outputs/apk/debug/app-debug.apk`；release `app/build/outputs/apk/release/app-release.apk`；用户下载入口为 **Releases 页**的 `phone-guard-vX.Y.Z.apk`；四页 + 拦截页共五张截图为同版 Release 附件与 Actions artifact。

## v0.1.15 结构变化（权限集中页 + 审查 23 项分级修复）

- **新增文件**：`PermissionHub.kt`（九项 `Key` / `Item`，真实状态读取、HyperOS 人话引导、自启动确认态、`intentsFor()` 候选设置页与 `appDetailsIntent()` 兜底）、`PermissionHubActivity.kt`（总览卡 + 九张状态卡动态生成、`去开启`、`POST_NOTIFICATIONS` 系统授权框、onResume 复检、全绿完成态）、`activity_permission_hub.xml`、`docs/PERMISSIONS.md`；`page_mine.xml` 增 `mineRowPermissions` 行与 `minePermissionValue` 动态副标题；`MainActivity` 增 `updatePermissionRow()` 并在 `onCreate/onResume` 调用。
- **状态读取公开化**：`SelfCheck.accessibilityEnabled()` / `usageStatsGranted()` / `deviceAdminActive()` 由 private 改 public，供权限页与 `UsageStatsReader` 直接调用（避免走 `SelfCheck.read()` 的 Shizuku binder 副作用）。
- **拦截判定链路**：`GuardEngine.homePackages()` 改 60 秒进程内缓存，新增 `refreshHomePackages()` 由 `GuardAccessibilityService.onServiceConnected` 预热；`GuardRules.todayMinutes()` 缓存含 null；`UsageStatsReader` 改无副作用权限检查。
- **热更新 I/O**：`HotUpdate` 新增 `sha256Hex(File)`、`httpGetToFile()`；`checkAndApply()` 包体流式落盘 `download.zip`；`applyZip()` / `applyLocalZip()` / `readZipEntry()` / `unzipStage()` 参数由 `ByteArray` 改为 `File`（`applyLocalZip` 保留 ByteArray 入口，先写 `local-import.zip` 再复用同一流水线）；`verifyStage()` 清单校验改流式摘要；`callTimeout` 3 分钟；`rollback()` 生效失败保留 `staging-rollback` 现场。
- **日志与数据口径**：`LocalLog` 写操作 `synchronized(writeLock)`、日期格式局部创建、`summary().recent` 按行首时间戳跨层排序；`PasscodeVault` / `ReportExporter` 日期格式局部创建，`PasscodeVault.importText()` 异常原因不回显口令原文；`InstalledAppCatalog` 增 `stableDigest()`、`buildReport()` 循环外读排除名单；`ReportExporter` 分享前判断宿主 Activity 生命周期、`usage_permission_granted` 读真实权限。
- **拦截页与文案**：`InterceptActivity` 增 `decodeSampled()` 按视图面积采样解码形象图（失败保留占位图）、注释订正为六条；`InterceptMedia.resolveAudio()` 复用已复制的压缩 assets 音频缓存；`strings.xml` 增权限集中页文案、订正悬浮窗提示路径与台词注释。
- **借鉴来源补充（仅借鉴机制，未引入新依赖或素材）**：Android 官方「请求特殊权限」「请求运行时权限」「应用权限最佳做法」（`onResume` 复检、优雅降级、`ACTION_REQUEST_SCHEDULE_EXACT_ALARM`）、[getActivity/XXPermissions](https://github.com/getActivity/XXPermissions)（Apache-2.0，国产 ROM 权限页差异与回退应用详情页）、AndroidX `NotificationManagerCompat`、Android 官方 Loading Large Bitmaps（`inSampleSize`）、小米官方「后台自动启动」支持页与 HyperOS 后台保活清单；许可与落点全文见 `docs/PERMISSIONS.md`。

## v0.1.16 结构变化（第 25 项实测收口 + 媒体包下发客户端 + 通道预埋）

- **带上总工审查修复 `5220397`**：`checkAndApply()` 已是最新不再写错误/攻击日志；`rollback()` 的 `setVersion()` 以被换下的 `current` 作为新 `prev_version`，保留回滚链。
- **第 25 项（自启动/后台保活真实读数）**：调研结论为**读不到，保持降级**，不撤「我已开好」确认态、不伪造读数。新增 `AutostartProbe.kt`（Shizuku 官方 API 身份、AOSP AppOps/Doze 相邻状态、`content` 私有 provider 试探，逐项写守护日志仅作诊断）、`PermissionHubActivity` 的「接口实测」键与结果位、`scripts/probe_autostart.sh`（CI 官方模拟器逐条试接口输出 `item25` notice）、`docs/PERMISSIONS.md` §五实测结论与来源清单。确认态 `SharedPreferences(permission_hub).autostart_confirmed` 不变。
- **媒体包下发客户端收口**：`HotUpdate` 新增 `checkMedia()` / `applyLocalZip(Uri)` / `importMediaZip()` / `applyMedia()` / `preserveScene()`；`finishFailure()` 与下载摘要不符两处先留现场再清暂存（归档 `reason.txt`、包内 manifest、`package.sha256` 与包体副本到 `failed-<version>-<时间戳>/`，>32MB 只记摘要）；包体与本地导入均走 `httpGetToFile` / 64KB 流式落盘，再进同一 `applyZip` Chromium 状态机，不另起一套。`SettingsDetailActivity` 增 `KEY_MEDIA_IMPORT` / `ACTION_MEDIA_IMPORT` 与 `REQUEST_CODE_IMPORT_MEDIA`；`page_mine.xml` 增 `mineRowMediaImport`。
- **示例媒体包与脚本**：`docs/examples/anshou-media-v0.1.16.zip`（+ `.zip.sha256`、端点形态 `.manifest.json`）、`scripts/build_sample_media_pack.py`（私钥经 `--key` 外置传入）、`scripts/verify_sample_media_pack.py`（与 `verifyStage()` 同口径 Canonical JSON 复核）。
- **通道配置集中与预埋**：新增 `ChannelConfig.kt`（地址/密钥/签名头常量/四个端点拼接/`configured()`/`status()`，默认未配置）、`ChannelPull.kt`（`InstructionChannel` GET 骨架 + `ChannelPull.onDailyAlarm()`）；`HttpsUploader` 与 `HotUpdate` 改读 `ChannelConfig`（旧 `KEY_URL`/`KEY_SIGN_KEY` 常量保留别名），`ReportReceiver` 在 `exportScheduled()` 后调 `ChannelPull.onDailyAlarm()` 再重排 00:05 闹钟；地址未配置时跳过并写守护日志，不报错不崩、不降级为不验签通过。
- **借鉴来源补充（仅借鉴机制，未引入新依赖或素材）**：Shizuku 官方 `pingBinder()` / `getUid()` / `checkSelfPermission()` / `isPreV11()` 与 `ShizukuBinderWrapper` 身份边界、小米开发者平台「自启动」与 HyperOS 自启动原则、AOSP `AppOpsManager` / `dumpsys` / `content` 命令与 Android 官方后台优化文档、`RikkaApps/AppOps` / `MuntashirAkon/AppManager` / `Thanox` / `Canta` / `awesome-shizuku` / `Vendetta26/MIUI-autostart` 的能力边界核验；OkHttp/Okio 沿用 M13 既有依赖。逐项依据见 `docs/PERMISSIONS.md` §五与 `docs/HOT_UPDATE.md` §6。

## v0.1.17 结构变化（服务端通道中继 / M16）

- **新增 `server/worker/`**：`src/index.js`（`createApp().fetch(request, env)` 官方模块 Worker 入口；channelGuard 的 HMAC/schema/常量时间比较；manifest / pack / 指令 / report 与 `/fallback/mail` `/wake/ntfy` 预埋路由）、`wrangler.toml`、`package.json`、`scripts/contract_test.mjs`。零运行时依赖：本地半成品曾依赖 hono，但本沙盒 npm registry 403 且 node_modules 不完整，故改为 Cloudflare 官方 `workers-examples` / `wrangler` templates 的 ES module Worker 范式，契约自检、CI 与边缘运行共用同一份代码。
- **契约对齐**：端点、签名体（GET=完整 URL 字符串 / POST=JSON body 原文）、`X-Anshou-Signature` 的 `Base64(HmacSHA256)`、`X-Anshou-Schema` 逐端点取值、验签分层（通道 HMAC 在 Worker、manifest 的 RSA-SHA256+Canonical JSON 在端侧）、KV 键名口径全部按 `ChannelConfig.kt` / `HotUpdate.kt` / `ChannelUpload.kt` 与 `docs/HOT_UPDATE.md` §5，映射表见 `docs/SERVER_DEPLOY.md` §1，不发明新路径。
- **文档**：新增 `docs/SERVER_DEPLOY.md`（借鉴来源 §0、契约映射、变量名、部署步骤、可复现自检与实测输出、CI 接入）、`docs/CHANNEL_PROTOCOL.md`（邮件兜底 / ntfy 预埋字段与状态口径）；`docs/HOT_UPDATE.md` §6、`docs/ARCHITECTURE.md` §1.2、`README.md` 轮次表、`docs/RELEASE_NOTES.md` 同步。
- **CI**：`build-debug-apk` job 加 `Worker contract self-test` 步骤，三 job 结构不变；自检覆盖正常 / 验签失败 / 版本未变 / 包缺失四场景。
- **客户端最小对齐**：`ChannelConfig.kt` 抽 `PATH_INSTRUCTIONS` / `PATH_MANIFEST` / `PATH_PACKAGE` 三个常量与 Worker 路由逐一对应并补契约注释，行为不变（默认未配置、只认 https、缺地址跳过且不降级为不验签通过）。
- **借鉴来源补充**（仅借鉴机制与官方范式，未引入新第三方运行时依赖）：Cloudflare 官方 `workers-examples`（MIT）/ `workers-sdk` wrangler templates、Cloudflare 官方 Web Crypto HMAC/SHA-256 与 KV / `wrangler secret` 文档、Node 官方 `node:crypto` / `node:assert`；Omaha / TUF / Canonical JSON 沿用 M13 既有口径。

## v0.1.18 结构变化（客户端通道对齐已上线服务端 / M17）

- **服务端上线与实测由总工完成**：`https://anshou-relay.1934074843.workers.dev` 已部署、`REPORT_SIGN_KEY` 已注入；清单 / 包体 / 指令 / 上报四路均带签名验证通过，第一份媒体包已下发 KV 并线上核对一致。沙盒侧此前访问失败系本地脚本请求特征被边缘节点拦截，与服务无关；外部实测今后由总工负责，沙盒侧不复测。逐项见 `docs/SERVER_DEPLOY.md` §7、`STATUS.md`。
- **客户端地址对齐**：`ChannelConfig.DEFAULT_BASE_URL` 写死线上基址（地址非密钥），`url()` 改为「设备侧 `upload_url` 优先、未配置回落默认基址」；三个端点路径常量与 Worker 路由不变。
- **密钥构建注入、不进仓库**：`app/build.gradle.kts` 读 `ANSHOU_UPLOAD_SIGN_KEY` 环境变量或 `local.properties` 生成 `BuildConfig.UPLOAD_SIGN_KEY`；`ChannelConfig.signKey()` 优先设备私有 `upload_sign_key`、否则回退构建注入值；`configured()` 收紧为 https + 密钥齐备；`status()` 与 `hot_update_no_channel` 文案改「通道未就绪（地址或签名密钥未注入）」。签名头口径、验签分层、热更新状态机、00:05 闹钟均不改。
- **文档同步**：`docs/SERVER_DEPLOY.md` §7、`docs/ARCHITECTURE.md` §1.2、`docs/HOT_UPDATE.md` §3/§6、`docs/RELEASE_NOTES.md`（v0.1.18 正文）、`README.md` 轮次表、`STATUS.md` 全部回填总工实测结论；默认 `versionName=0.1.18` 与 Gradle 对齐。

## v0.1.19 结构变化（信息架构 v2.2 样式与页面落地 / M18）

- **A/F**：`colors.xml` 换设计师色板（#F5F7FA / #2563EB / #EFF6FF，新增 `text_group`）、`dimens.xml` 24dp 卡片 / 999dp 胶囊 / fab 60dp / card_padding 20 / row_padding 12 / 新增 `dialog_card_inset` 与 `touch_min_height`；新增 `bg_dialog_card.xml`，删除 `bg_sheet.xml`、`sheet_radius`、`sheet_scrim`；`MainActivity` 与 `PasscodeVaultActivity` 共四处 `makeBottomSheet` → `makeCenteredDialog`。分组标题统一 `text_group` + 15sp 加粗。
- **B**：`page_status.xml` 重写为顶部守护状态卡 + 今日时长卡 + 琳琳的话卡 + 当前规则只读卡；新增 `LinlinWords.kt`（本地占位 + `applyDownlink()` 下发字段预留）；`MainActivity.refresh()` 删四项能力行与服务自检卡引用，守护状态改 `guard_on_duty` / `guard_resting` 人话。
- **C**：`page_control.xml` 重写为三 chip + 4 列宫格容器；新增 `AppDetailActivity.kt`（含 `AppUsage` 按包 queryEvents 真抓今日/本周时长、`BlockHistory` 读守护日志真文件）、`activity_app_detail.xml`、`bg_lock_badge.xml`；`MainActivity` 的 `renderAppList` / `managedRow` / `showInstalledAppPicker` / `pickerRow` / `renderRules` 删除，改 `renderAppGrid()` / `gridCell()` 与 `gridFilter` 三态筛选；Manifest 注册非导出 `.AppDetailActivity`。
- **D**：`page_mine.xml` 重写为两组四行 + 默认隐藏的测试拦截行；`setupMineRows()` 收缩为四行分发，`SHOW_TEST_INTERCEPT` 代码开关默认 false，`updateChannelConfigRow()` 删除；运维功能保留在 `SettingsDetailActivity` 各 KEY 与自动流程里，只删界面入口。
- **I/H**：新增 `Haptic.kt`（VIBRATE 权限 + 短震/双段震）、`CatalogReport.kt`（00:05 闹钟经 `HttpsUploader` 回传目录与今日时长）、`server/worker/scripts/catalog_report_check.mjs`（CI 契约级核对）；页面切换与菜单 250ms 动画；`ChannelPull.onDailyAlarm()` 先跑 `CatalogReport.submitOnce()`。
- **本轮未落地**：E 拦截页全屏视频 + 三角圆钮、G 蓝球定案（快照上报 / 扇形三键 / 呼吸态 / 今日守护小结页），下一轮派单处理。默认 `versionName=0.1.19` 与 Gradle、`docs/RELEASE_NOTES.md` 对齐。

## v0.1.20 结构变化（拦截页全屏视频 + 三角圆钮、蓝球定案 / M19）

- **E 拦截页**：`activity_intercept.xml` 重写为全屏 `FrameLayout`——`interceptStage`（`bg_card` 24dp 圆角、`ViewOutlineProvider.BACKGROUND` + `clipToOutline`）内 `interceptPortrait` 静态图兜底、`interceptVideo` 铺满 `VideoView`、`bg_gradient_bottom` 底部渐变罩；`interceptSubtitle` 台词字幕浮在底部中央按钮之间、`interceptWaiting` 等回应态。三圆钮 `interceptDismiss`（左上 56dp）/ `interceptOpenVault`（左下 56dp）/ `interceptRequest`（右下 64dp 实心蓝），新增 `bg_glass_circle`、`bg_main_action_circle`、`bg_gradient_bottom`；三键 `clipToOutline` 裁圆。
- **E 播放逻辑**：`InterceptActivity.kt` 重写——`InterceptMedia.selectLine()` 六条轮换、`stageVideo()` 媒体三层、`playLineAudio()` 语音；`bindMediaLayers()` 播完不停帧由 `startLoopVideo()` 切 `linlin_loop.mp4` 无声循环垫底（无素材主视频循环）；`Handler` 60 秒后每 30 秒跑 `subtitleRotate`、任何操作 `respondWithVoice()` 切回带语音版本；`showVaultPicker()` 居中弹窗列未用卡、`useCard()` 一键使用后直接放行；`onDestroy` 清 handler/播放器。点按长按语义逐条按 IA-DETAIL。
- **G 蓝球**：`MainActivity.setupMainAction()` 单击 → `StatusSnapshot.send(KIND_CALL)` + `bounceBall()` 回弹 + `showToldLinlin()` 浮层；长按 → `showFanMenu()`（`view_fan_menu.xml` + `bg_fan_key`，`setStartDelay` 弹性 250ms 展开，三键申请解锁 / 跳口令匣 / 跳今日守护）；`startBreathing()` / `stopBreathing()` 1.6s 呼吸待机；`refreshUnreadDot()` 读 `LinlinWords.unread` 显 `bg_pink_dot` 并轻晃。旧 `showActionMenu` 上行菜单、`showPasscodeDialog` / `showTodayGuard` 死代码删除，旧语义不并存；`statusUnlockEntry` 次级按钮保留申请解锁。
- **G 新增文件**：`StatusSnapshot.kt`（`build()` 组 `/report` 契约 JSON：schema / event / today_usage_minutes / today_usage_text / foreground_app / mode；`send()` 子线程经 `HttpsUploader` 上报、主线程回调；`emergency()` 落本地事件 + 即时上报）、`TodayGuardActivity.kt`（今日时长 / 被拦次数读守护层日志 / 用掉口令读 `PasscodeVault` / 琳琳留言，只读）、`activity_today_guard.xml`、`view_fan_menu.xml`；Manifest 注册非导出 `.TodayGuardActivity`；`activity_main.xml` 增 `unreadDot`。
- **版本与文档**：默认 `versionName=0.1.20` 与 `app/build.gradle.kts`、`docs/RELEASE_NOTES.md`、`STATUS.md` 对齐（v0.1.21 修复版再同步，见下节）。

## v0.1.21 结构变化（M19 拦截页崩溃修复版）

- **修复**：`bg_gradient_bottom.xml` 原以 `<gradient>` 作 drawable 根标签（非法根标签，运行时 inflate 抛异常），改为 `<shape android:shape="rectangle"><gradient .../></shape>`，按 Android 官方 `GradientDrawable` XML 口径。CI #75 模拟器注解「安守 keeps stopping」即由此引起；#78 修复后拦截页探测无崩溃对话框、截到独立画面。
- **文档**：默认 `versionName=0.1.21` 与 `app/build.gradle.kts`、`docs/RELEASE_NOTES.md`（v0.1.21 正文含修复说明）、`STATUS.md` 对齐。

## v0.1.26 结构变化（R20 设计还原 + 管控页卡顿根因修复 / 元宝主开发）

- **状态页设计还原**：`page_status.xml` 按 `docs/ia-preview.html` 状态页重排五段（时长 hero 卡 → 守护状态卡 → 琳琳的话卡 → 当前规则卡 → 居中申请解锁）；新增 `linlinWordsTime` 时间行、`today_mode_hint` / `today_mode_hint_focus` / `linlin_words_time_*` 文案、`text_hero`(34sp) 与 `grid_height` 两个 dimen；`currentMode` 由单独标签+值合并为按 `GuardRules` 真值渲染的一句人话；`guardSummary` / `guardInterceptHint` / `guardPill` 的刷新逻辑与 v0.2.2 文案口径一字未改。
- **主布局**：`activity_main.xml` 删除顶部标题行（`headerTitle` / `headerMore`），`mainAction` 由 `ImageButton`(ic_fab_lock) 改 `TextView`「守」+ `bg_fab` 蓝圆底；`setupNavigation()` 去掉 `titles` 与标题赋值，页签仍由底栏胶囊标识。`unreadDot`、`bottomBarRow`、`pageContainer` 结构不变。
- **管控页回收化**：`page_control.xml` 的 `controlAppGrid` 由 `LinearLayout` 改 `androidx.recyclerview.widget.RecyclerView`（固定高度、`nestedScrollingEnabled=false`）；新增 `item_grid_cell.xml` 单格模板；`MainActivity` 删 `renderAppGrid()` / `gridCell()` / `appIconView()` / `gridBuilt`，改 `setupGrid()` + `bindGrid()` + 嵌套 `GridAdapter`/`CellHolder`（`GridLayoutManager(4)`）；`setupControlChips()` 只 `bindGrid()` 换数据。
- **数据节流与打点**：`loadGridDataAsync(force)` 加 `GRID_REFRESH_INTERVAL_MS`(10min) 节流与包名/时长比对，未变化不 notify；下拉刷新 `force=true`；`onResume` 保留轻量 `bindGrid()`；新增 `androidx.recyclerview:recyclerview:1.3.2` 依赖（Apache-2.0）；守护层日志新增「宫格后台备数据 / 切页首帧」两条耗时打点（`Choreographer.postFrameCallback`）；切页 `AnimationSet` 视图动画改 `ViewPropertyAnimator` alpha 淡入。**v0.2.1 的 GridData / 后台扫描 / 图标预加载 / 时长一次聚合全部保留。**
- **文档**：`docs/ia-preview.html` 增设计语言规格表、五页差异清单、架构分层与卡顿测量口径；新增 `docs/R20-DESIGN-DIFF.md`（差异清单、根因证据链、测量方法、回执模板）；`docs/RELEASE_NOTES.md` 顶部本版正文；`STATUS.md` 收工回填。对照基准与逐项结论以这两份文档为准。

## v0.1.27 结构变化（R21 Muse 控制面 / 元宝主开发）

- **借鉴来源**：`rootremon/RekanBridge`（MIT）的配对 / 端到端加密 / verifier 鉴权 / 命令与结果 TTL / cmd_id 去重 / guarded program / 会话闸门 / 手机确认 / 无障碍自愈 / CLI 模式，逐件对照与收紧记录见 `docs/MUSE_CONTROL.md` §0。**未搬**：自由点击滑动输入、OCR/模板、技能编译回放、WebSocket/CBOR 双通道、Shizuku binder recipe、shell 频道。
- **新增 Kotlin（10 个）**：`MuseCrypto.kt`（HKDF-SHA256 + AES-256-GCM + verifier HMAC，纯 JVM）、`MuseSession.kt`（进程内存会话 + 熄屏/锁屏/30min 空闲闸门 + `MuseGuard` 硬阻断与中英敏感词）、`CommandDedup.kt`（at-most-once，`filesDir/muse_dedup.tsv`）、`MuseShellGuard.kt`（凭据/破坏性/私有数据拒绝清单，本轮不接 shell 频道）、`GuardedProgram.kt`（`L3Program` 9 原语白名单、20 步 / 60s、`GuardEval` 5 类守卫、`LoopDetector`、`GuardedRunner` 轨迹）、`ShortcutRegistry.kt`（固定 Intent 注册表 + 参数字符白名单）、`A11yKeeper.kt`（WRITE_SECURE_SETTINGS 退避写回安守自己那条服务）、`MuseConfirmActivity.kt`（`MuseConfirmGate` + 60s 超时按拒绝）、`MuseSessionActivity.kt`（会话开关 / 配对码 / 审计二级页）、`MuseChannel.kt`（`MusePairing` + 加密队列轮询 / 去重 / 程序执行 / 结果加密回传 / 指令层审计）。
- **既有文件改动**：`GuardAccessibilityService.kt` 加事件驱动 `lastPackage()` / 只读 `screenTexts()` / `globalBack()`；`MainActivity.setupMineRows()` 接 `mineRowMuse`；`page_mine.xml` 加一行；新增 `activity_muse_session.xml`、`item_grid_cell.xml` 同轮沿用；`strings.xml` / `styles.xml` 补 Muse 文案与 `Theme.TransparentConfirm`；`AndroidManifest.xml` 注册两个非导出 Activity。
- **Worker**：`server/worker/src/index.js` 新增 `SCHEMA_MUSE`、`/muse/register|cmd|poll|result|status`、`museAuthenticate()`（verifier 自证 + ±120s 时钟）、KV + `expirationTtl`（命令 60s / 结果 120s / 队列 20）、命令在结果到达才出队；`channelGuard` 对 `/muse/` 分流，不走 `REPORT_SIGN_KEY` 通道 HMAC。新增 `server/worker/scripts/muse_contract_test.mjs`（9 项断言），CI debug job 接入。
- **CLI**：新增 `tools/muse_ctl.py`（Python + cryptography；`pair` / `status` / `program` / `raw`，`.muse_pairing.json` chmod 600）、`examples/muse-program.json`。
- **文档**：`docs/MUSE_CONTROL.md`（来源与 MIT 归属、链路、会话闸门、L3 程序与错误码、端点、边界、验收清单）、`docs/UI_SPEC.md`（会话页与确认页组件）、`docs/ia-preview.html`（R21 分层与轮子对照表）、`docs/RELEASE_NOTES.md` 本版正文、`README.md` 与 `STATUS.md` 回填。
- **边界不变**：只拦娱乐应用；安守与 Muse 永不操作；界面只做查看与申请；指令包 v2 / root-02 / 热更新契约字段一字未改；R20 的 RecyclerView 宫格与 v0.2.1 后台备数据成果原样保留。**Worker 服务端部署与端到端真机联调不在本轮**（代码在仓，待总工派单）。

## v0.1.33 / v0.1.34 结构变化（R22 开放操作面 + R23 终极目标推进 / 元宝主开发）

- **R22 新增**：`MuseExecutor.kt`（承接 RekanBridge `Executor`/`Batch`/`SkillStore`/`SkillEngine`/`OcrEngine`/`V3Logic` 语义的开放命令面，30+ 类型）；`GuardAccessibilityService` companion 补 `dispatchGesture` 同步手势、`findNode`/`clickNode`/`setNodeText`、`buildTree`、`screenshotBitmap`、`globalAction`；`MuseChannel.execute` 去掉「其余一律拒绝」，非 status/program 命令过闸门后交执行面；`tools/muse_ctl.py` 加 `act`；`examples/muse-batch.json`。
- **R23 新增**：`app/src/main/aidl/com/zjh1934/phoneguard/IMusePrivileged.aidl`、`MusePrivilegedService.kt`（`IMusePrivileged.Stub`，ProcessBuilder + 双线程读流 + 超时 + 输出字节上限）、`MusePrivileged.kt`（Shizuku UserService 绑定与复用）、`MuseShellSwitch.kt`（特权命令用户开关）；`app/build.gradle.kts` 开 `aidl = true`。
- **R23 既有改动**：`MuseExecutor` 加 `rules_get/rules_set/apps_add/apps_remove`（复用 `GuardRules.applyCommand` + `EntertainmentApps.save`）、`skill_compile`（轨迹带原始参数后编成技能）、`stringList` 参数白名单，并把 `shell*` 六类接到 UserService；`MuseSession.kt` 的 `MuseGuard.isBlocked` 收窄为自保底线；`CommandDedup.DedupPolicy` 加瞬态码；`MuseSessionActivity` 加「特权命令」开关（`activity_muse_session.xml` 增 `museShellSwitch`）；`PermissionHub` 加 `Key.SHIZUKU` 与多候选 Intent，`PermissionHubActivity` 去 `resolveActivity` 门槛并接 Shizuku 授权框；`MainActivity` 修管控页滑动（下拉刷新只在状态页 + 宫格请求父链不拦截）。
- **文档**：`docs/MUSE_CONTROL.md` §5.1 终极目标推进、§6 完整命令面与验收清单，`docs/RELEASE_NOTES.md` 本版正文，`README.md` 架构表与里程碑，`STATUS.md` 收工回填。

## v0.1.35 结构变化（R24 链路打通 + 界面入口接通 / 元宝主开发）

- **MuseChannel.kt**：新增 `ready(ctx)`（独立于 `ChannelConfig.configured()`，Muse 鉴权靠 verifier，不需 `UPLOAD_SIGN_KEY`）、`probe(ctx)`（真实 GET `/muse/status` 并区分已部署/404/403/不可达）、`diagnose(ctx)`（人话链路状态）；`register` / `pollOnce` / `postResult` 三处门槛全部改用 `ready`。
- **MuseSessionActivity.kt / activity_muse_session.xml**：新增 `museProbe` 按钮与监听；开会话时注册结果回显 `museResult`，注册失败仍启轮询。
- **MainActivity.kt / page_mine.xml**：新增 `mineToolList` 容器与 `setupToolRows()`，动态生成 9 行「守护工具」并逐行 `setOnClickListener` → `SettingsDetailActivity` 对应 KEY。
- **SettingsDetailActivity.kt**：新增 `Kind.ACTION_DIAGNOSE`（`ChannelConfig.status` + `MuseChannel.diagnose/probe`），`KEY_CHANNEL` 改诊断页；INFO 项加「刷新」动作并有结果回显。
- **部署工件**：新增 `server/worker/deploy.sh`；`.github/workflows/android-ci.yml` 新增 `deploy-worker` job（Secrets 有 `CLOUDFLARE_API_TOKEN` 时自动部署 `/muse/*`，无 token 时 step 跳过、不影响出包）。
- **文档**：`docs/MUSE_CONTROL.md` §5.2、`docs/RELEASE_NOTES.md` 本版正文、`STATUS.md`、`README.md`。

## v0.1.36 结构变化（R25 线上部署验证 + CLI 等待口径 / 元宝主开发）

- **新增** `server/worker/scripts/relay_e2e_check.mjs`：纯 Node 内置 crypto/fetch，对真实线上 Worker 跑「register → 鉴权不符 → cmd 密文 → poll 重试 → dedup → result 回传/读取 → status」，HKDF info、auth HMAC、AES-GCM 口径与 `MuseCrypto.kt` 一致；poll 按手机 4s 节律最多 16 轮并记录第几轮取到。
- **CI** `.github/workflows/android-ci.yml` 新增 `relay-e2e` job（GitHub runner 出站可达 workers.dev，沙盒出口被网络策略 403 挡住），输出逐行转 annotations。
- **CLI** `tools/muse_ctl.py` 新增 `DEFAULT_WAIT = 120`，`status`/`program`/`act`/`raw` 四个子命令统一引用；超时提示补「中继 KV 传播较慢」。
- **未改**：`server/worker/src/index.js` 及线上部署版本（无 Cloudflare 凭据，不擅自改线上）；端侧 Kotlin 代码本轮无改动。
- **文档**：`docs/MUSE_CONTROL.md` §5.3、`docs/RELEASE_NOTES.md` 本版正文、`STATUS.md`、`README.md`。

## v0.1.37 结构变化（R26 真机三修 / 元宝主开发）

- **MuseConfirmActivity.kt**：`MuseConfirmGate` 去掉 `request`/`answer` 的 `@Synchronized`（死锁根因：`await` 不释放 Java 监视器），`latch`/`choice` 改 `@Volatile`，靠 `AtomicBoolean answered` 保证第一次回答算数；`root` 加 `isClickable` + 点击外部 = 拒绝，`card.isClickable=true` 防误触。
- **MuseChannel.kt**：新增 `POLL_MAX_INTERVAL_MS=30_000` 与 `screenUsable(ctx)`；`startLoop` 改自适应退避（有命令回 4s，无命令逐级 ×2 封顶 30s）、熄屏/锁屏 break 并 `MuseSession.stop("screen_off")`、`A11yKeeper.tick` 60s 一次、末轮间隔写守护日志。
- **MuseConfirmActivity.kt**：新增 `sessionWideAllowed` + `resetForNewSession()`，`request()` 在会话级授权时直接放行、选中 `ALLOW_SESSION` 时置位并写守护日志；`MuseSession.start()/stop()` 调用复位。
- **MuseSessionActivity.kt / activity_muse_session.xml**：新增 `museCopyCode` / `museCopyCli` / `museCopyResult` 三按钮与 `ClipboardManager` 复制；`cliPairCommand()` 用 `MusePairing.code()` + `ChannelConfig.url()` 拼 CLI 指令，内容不进日志不回显。
- **strings.xml**：补复制按钮、已复制/空内容/剪贴板不可用文案；`docs/MUSE_CONTROL.md` §5.4、RELEASE_NOTES、STATUS、README 同步。
- **未改**：Worker 线上代码、CLI、契约自检与端侧执行面；本轮无需重新部署。

## v0.1.38 结构变化（R27 成品：默认不误伤 / 名单可改 / 拦截页真视频 / 元宝主开发）

- **GuardRules.kt**：`interceptEnabled` 默认 `false`，新增 `KEY_MIGRATED` 一次性迁移与 `setInterceptEnabled()`；`read()` 迁移时写守护日志。
- **EntertainmentApps.kt**：新增 `KEY_ALLOWED` / `explicitAllowed()` / `setExplicitAllowed()` / `sourceOf()`；`effective()` 末尾 `removeAll(explicitAllowed)`，放行优先于内置表/自动识别/我加的。
- **InstalledAppCatalog.kt**：`autoDetected()` 排除显式放行项，刷新不回弹。
- **GuardAccessibilityService.kt**：事件层开关关闭短路 + `pkg == packageName` 硬闸。
- **InterceptActivity.kt**：`onStop()` 离开即 finish，拦截页不留栈。
- **InterceptMedia.kt**：`fixedVideo()` 按 asset 大小判断重拷，APK 升级换素材不再被私有目录旧缓存盖住。
- **MainActivity.kt / page_control.xml**：管控页新增 `controlInterceptSwitch` / `controlScopeNote` / `controlScopeSummary` 与 `setupInterceptSwitch()` / `refreshInterceptSwitch()`（onResume 同步）；宫格 `GridAdapter` 绑定 `cellSource`。
- **AppDetailActivity.kt / activity_app_detail.xml**：新增 `appDetailSource` / `appDetailToggle` 与来源渲染、单独放行切换（永不拦名单隐藏按钮）。
- **item_grid_cell.xml**：新增 `cellSource` 小字。
- **新增素材** `app/src/main/assets/media/fixed/linlin_portrait.mp4`；固定层 README 更新现状说明（台词音频仍缺、静默降级、媒体包可补齐）。
- **未改**：Worker 线上代码、CLI、契约自检、Muse 执行面；无需重新部署 Worker。

## 后续结构预留（尚未建立，建立时更新本文件）

`core/signing`、`core/rules`、`guard/shizuku`、`guard/accessibility`、`guard/usagestats`、`guard/deviceadmin`、`relay/workers`、`fallback/mail`、`wake/ntfy`、`archive/github`、`docs/adr/`。
