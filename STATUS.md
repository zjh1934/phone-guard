# STATUS · 工程状态

更新时间：2026-12-27（Asia/Shanghai）
当前阶段：**第十五轮：第 25 项实测收口 + 媒体包下发客户端完整 + 通道客户端预埋 —— 本轮收工，停下等总工验收**
本轮交付物：**`v0.1.16` 已发布** —— https://github.com/zjh1934/phone-guard/releases/tag/v0.1.16 ，APK 直链 https://github.com/zjh1934/phone-guard/releases/download/v0.1.16/phone-guard-v0.1.16.apk （3,237,582 字节）
CI run：**https://github.com/zjh1934/phone-guard/actions/runs/52076896996** （`[release]` 提交 `a5973a9` 触发，三 job 全 success）
发版提交链：`f86f055`（M15 主体）→ `a5973a9`（修 CI 编译错）；**含总工审查修复 `5220397`**（已是最新不误报回滚攻击、回滚保留回滚链），该提交此前未进任何 Release，本轮已带上。
上一轮收工：**v0.1.15 已发布** —— https://github.com/zjh1934/phone-guard/releases/tag/v0.1.15 ，run 52070819805 三 job 全绿。

## 本轮三件事逐项结果

### 1. 第 25 项收口：自启动 / 后台保活真实读数 —— 读不到，保持降级

- **先调研再定案**：按派单先查 Shizuku / 系统授权口径在 REDMI K80（HyperOS）上能否真实读到自启动与后台保活状态，借鉴 Shizuku 官方 API、小米开发者平台文档与成熟开源方案（XXPermissions、App Manager、AppOps、MIUI-autostart、Thanox、Canta、awesome-shizuku），不手搓私有读数。调研报告落 `/data/workspace/shizuku_autostart_research.md`（沙盒外置，不进仓库），结论写入 `docs/PERMISSIONS.md` §五。
- **结论**：小米公开面只有 `miui.intent.action.OP_AUTO_START` 跳转入口，没有状态查询 API；Shizuku 以 ADB 启动只把身份提升到 shell（UID 2000），不自动获得 `miui.permission.READ_AND_WIRTE_PERMISSION_MANAGER` 私有权限；HyperOS 3 权限管理服务 1.9.2 已把「保持自启动」迁到 `PermissionConfigSharePref` / 云端白名单，旧 `suggestAccept` 位不再被消费；最近任务锁无公开状态 API。**Shizuku 可用也不能普遍真实读取小米自启动、省电档位与最近任务锁**，只能读到特权身份与 AOSP 相邻状态。
- **因此保持降级**：不撤「我已开好」确认态、不伪造读数、不把确认态冒充系统读数；权限页第 8 项仍按「HyperOS 路径引导 + 用户确认」计，卡上明写「系统不提供读取这个开关的接口」，`SharedPreferences(permission_hub).autostart_confirmed` 语义不变。
- **落地**：新增 `AutostartProbe.kt` 与权限页「接口实测」键（逐项结果写守护日志，只作诊断、不改确认态）；`PermissionHub` / `PermissionHubActivity` / `strings.xml` 补实测文案；`scripts/probe_autostart.sh` 在 CI 官方模拟器逐条试接口并输出 `::notice::item25`；`docs/PERMISSIONS.md` §五写清逐项依据与来源清单。

#### 第 25 项实测结论：试了哪些接口、结果是什么

| 接口 / 方案 | 结果 | 能否当小米自启动读数 |
|---|---|---|
| Shizuku 官方 `pingBinder()` / `getUid()` / `checkSelfPermission()` / `isPreV11()` | 能读 Binder 存活与身份：ADB 启动 shell UID 2000，root 为 0；`checkSelfPermission` 只表示客户端是否被 Shizuku 授权 | 否。UID 2000 不自动获得小米 signatureOrSystem 私有权限 |
| `ShizukuBinderWrapper` + `SystemServiceHelper.getSystemService("package")` | 官方能力是以 shell/root 身份做远程 Binder 调用（demo 示例 `grantRuntimePermission`） | 否。Shizuku SDK 无官方封装 `dumpsys`/`cmd` 执行，也不提供厂商开关读数 |
| UserService / rish 里执行 `dumpsys` / `cmd` / `content` | 可执行（shell/root 身份），但 `dumpsys` 是诊断输出、格式不保证兼容 | 否。只证明 AOSP/包状态，不能证明小米 UI 开关 |
| `content://com.lbe.security.miui.permmgr` 私有 provider（旧 `suggestAccept` 位 / `1<<14`） | 受 `miui.permission.READ_AND_WIRTE_PERMISSION_MANAGER` 保护；HyperOS 3 新调度器不再消费 `suggestAccept` | 否。shell 通常被拒；root 读到的只是遗留位，跨版本失真 |
| `AutoStartProvider` / `miui.securitycenter.provider` | 未找到 AOSP、小米公开文档或成熟 Shizuku 项目将其作为受支持 API 的证据 | 否。不据此拼装 `Settings.Secure` 键 |
| `PowerManager.isIgnoringBatteryOptimizations()` | **能读**：AOSP Doze 电池优化白名单（本页第 7 项在用） | 否。不等价于小米「省电无限制」档位 |
| `AppOpsManager` 的 `RUN_IN_BACKGROUND` / `RUN_ANY_IN_BACKGROUND` 与 `cmd appops get <pkg>` | **能读**：AOSP 后台运行限制；公开 SDK stubs 不含 `@hide` 的 `OPSTR_*`，客户端用 AOSP 官方 op 字符串调 `checkOpNoThrow(String,uid,pkg)` | 否。不是安全中心自启动开关镜像；`OPSTR_BOOT_COMPLETED` 非可移植授权位 |
| `getAppStandbyBucket()` / `dumpsys deviceidle whitelist` / `dumpsys package` | **能读**：待机分桶、Doze 白名单、清单接收器与包状态 | 否。瞬时/诊断状态，不证明省电档位或任务锁 |
| 最近任务锁（防一键清理） | **无公开状态 API**，小米支持页只给用途与设置路径 | 否。screen pinning 回调不是该锁 |
| 小米官方 `miui.intent.action.OP_AUTO_START` / 自启动管理页 | 只是**跳转入口**，跳成功不代表用户已切换，也不提供 `isEnabled` | 否。仅用于「去开启」 |

**CI 实测依据**（`emulator-screenshots` job 注解可见 5 条 `item25` notice）：`getprop ro.miui.ui.version.name` 为空（非 MIUI/HyperOS）；`pm list packages` 未见 `com.miui.securitycenter` / `com.lbe.security.miui.permmgr`；`content query` 私有 provider 报 `Could not find provider: com.lbe.security.miui.permmgr`；`cmd appops get RUN_IN_BACKGROUND` 为 `No operations. Default mode: allow`；环境标注为 AOSP `android-35;google_apis;x86_64` 模拟器。**该镜像非 HyperOS，只作接口存在性/权限边界依据，不冒充 REDMI K80 真机读数**；真机结论以总工实测与小米/Shizuku 官方资料为准。脚本其余探针项同样以 `::notice::item25` 输出，但 CI 日志正文在本沙盒被出站策略 403 拒绝，未逐行复核。

### 2. 媒体下发客户端收口 —— 完整，沿用 M13 状态机，不另起一套

- **全链路**：`checkMedia()` / `checkAndApply(MEDIA)` → manifest 验签 → 按 `package_sha256` 取包 → `httpGetToFile()` 流式落盘 `download.zip` → 核包体 sha256 → `applyZip()` 同一 Chromium 状态机（Unzip → Verify → Install → Effect → Finish）→ `applyMedia()` 生效 → 失败 `finishFailure()` 回滚 → `ping-back errorcat=<阶段码>` 守护日志。
- **生效动作**：`applyMedia()` 逐项核对 active 目录六条台词音频、形象图/视频，写「台词音频 N/6、形象图/视频有无、共 M 个文件」守护日志与结果；目录无有效文件即 `EFFECT` 失败并 `rollback()`。
- **失败保留现场**：`preserveScene()` 在 `finishFailure()` 与下载摘要不符两处，清暂存前归档 `reason.txt`（type/version/stage/时间戳/文件清单）、包内 `manifest.json`、`package.sha256` 与包体副本到 `filesDir/hotupdate/<type>/failed-<version>-<时间戳>/`，只留一份、>32MB 只记摘要；不再静默删坏包。
- **地址可配置、默认未配置、不降级为不验签通过**：配置集中在 `ChannelConfig`，`checkAndApply()` / `checkAll()` / `checkMedia()` 先查 `configured()`（只认 https://）；缺地址给人话「通道地址未配置（待总工下发），暂不能热更新（本地版本不变，不降级为不验签通过）」并写守护日志，不联网、本地版本不变；`HotUpdate.status()` 通道行用 `ChannelConfig.status()` 显示未配置态。服务端地址（Cloudflare 待哥哥注册）本轮不假装已打通。
- **可本地导入的已签发示例媒体包**：`docs/examples/anshou-media-v0.1.16.zip`（六条短静音 mp3 + 形象 png + 形象 mp4，本工程自产素材，4,387 字节）、`.zip.sha256`、`anshou-media-v0.1.16.manifest.json`（端点形态，含真实 `package_sha256` 与独立签名）；「我的 → 导入媒体包」经 SAF 走 `importMediaZip()` → `applyLocalZip(Uri)` 64KB 流式落盘 → 同一状态机。`scripts/build_sample_media_pack.py --key` 私钥只在沙盒外置、不进仓库不回显；`scripts/verify_sample_media_pack.py` 已按 `verifyStage()` 同口径复核：**RSA/SHA256 验签、schema/type/version/有效期、files[] 8 项逐项 sha256+size、Zip Slip、sidecar 摘要、端点形态 manifest 验签全部 OK**，包体 sha256 `2a766b2e…`。包内 manifest 的 `package_sha256` 为空串（本地导入不校验该字段，完整性由签名 + files[] 保证），与网络路径端点形态 manifest 不混用，口径见 `docs/HOT_UPDATE.md` §6。

### 3. 通道客户端预埋 —— 骨架已挂 00:05，不假装服务端闭环

- **配置集中一处**：`ChannelConfig.kt` 为唯一收口处（可配置地址、设备私有签名密钥、签名头常量、四个端点拼接、`configured()` / `status()`、默认未配置态）；`HttpsUploader` 与 `HotUpdate` 改读它（旧 `KEY_URL` / `KEY_SIGN_KEY` 常量保留别名），地址与密钥不进仓库、不进日志、不回显、不进回传 JSON。
- **指令通道骨架**：`InstructionChannel` 按可配置地址预埋 OkHttp GET 与 HMAC 签名头（与热更新同一 TLS/超时/禁重定向口径），**只记响应码与守护日志，不解析响应体、不写规则、不改本地状态**。
- **自动定时拉取接到既有固定 00:05 闹钟**：`ReportReceiver` 在 `exportScheduled()` 后调 `ChannelPull.onDailyAlarm()`（指令拉取 + `HotUpdate.checkAll()` 三类包检查），随后照常 `ReportScheduler.schedule()` 重排下一固定时刻；地址未配置时跳过并写守护日志，不报错、不崩、不降级为不验签通过。真实 HTTPS 闭环等总工下发地址后再验。

### 4. 文档与结构同步

`docs/PERMISSIONS.md` §五（第 25 项实测结论）、`docs/HOT_UPDATE.md` §6（媒体包客户端收口）、`docs/RELEASE_NOTES.md`（v0.1.16 正文与真机清单）、`CODEMAP.md`（源码树、十二项设置 key、十四行我的页、默认 `versionName=0.1.16`、CI job3 探针、v0.1.16 结构变化章节）、`strings.xml` / `page_mine.xml` / `SettingsDetailActivity` / `MainActivity` 同步；`.gitignore` 补 Python 缓存与私钥防护。

## 硬约束与沿用（未改）

固定包名 `com.zjh1934.phoneguard`、固定签名覆盖安装保数据；Muse 与安守永不拦；娱乐应用自动识别默认管控、哥哥零操作；拦截链路、热更新三类包（TUF Canonical JSON + Chromium 状态机 + Omaha 三段式 + OkHttp/Okio + AtomicFile + Zip Slip 防护）、权限全要九项、口令匣、守护日志、抽查截图、指令包验签、UI-SPEC 界面语言、同签名同包名覆盖安装前提全部保持；凭据与签名材料不进仓库不回显；用户界面只做查看与申请。

## keystore 备份方式（不写口令本身）

- keystore 文件仅在沙盒外置路径 `/data/workspace/release.keystore`，口令与别名信息在沙盒外置文件 `/data/workspace/.release_signing`；二者**均未进入仓库、未回显**，且被 `.gitignore` 规则再次挡住。
- CI 侧备份即四个 Actions Secrets（`RELEASE_KEYSTORE_BASE64`、`RELEASE_KEYSTORE_PASSWORD`、`RELEASE_KEY_ALIAS`、`RELEASE_KEY_PASSWORD`）；Secret 为只写不可读，值不在任何日志、artifact 或 Release 说明里。
- 长期备份要求：由用户/总工把 keystore 文件做**离线冷备**（加密 U 盘或密码管理器附件），并把 store 口令、key 口令、别名**分开保管**、不与 keystore 放同一处；需要重建 CI 时从备份重新写入四个 Secrets 即可。密钥丢失或换 keystore 即无法覆盖安装升级。
- 公开的证书 SHA-256 指纹见 `docs/SIGNING.md`；指令包/热更新包的签名私钥仅沙盒外置（`/data/workspace/.command_private_key.pem`），APK 内置的是**验签公钥**；回传与热更新 HMAC 密钥、口令设备 salt、口令匣数据、媒体缓存与 `filesDir/hotupdate/` 只存设备私有配置 / 应用私有目录，不回显、不进仓库、不进日志导出与回传 JSON。

## 已验证（本轮）

- **CI 实跑**：run **52076896996 三 job 全 success**（提交 `a5973a9` 带 `[release]`）：`build-debug-apk`（新增 Kotlin 全通过 Gradle/Kotlin 编译，debug artifact 3,695,919 字节）、`release`（签名 Secrets 校验、keystore 还原、`assembleRelease`、`apksigner verify`、同签名同包名比对、从 `v0.1.15` 递增 `v0.1.16` 打 tag、创建 Release 上传签名 APK 3,237,582 字节）、`emulator-screenshots`。首轮 run 52076642179 因 `AutostartProbe` 引用了公开 SDK stubs 不含的 `@hide` `OPSTR_*` 常量而编译失败（`Unresolved reference`），已改用 AOSP 官方 op 字符串修复并重发，失败 run 未发版、未打 tag。
- **五页截图核验**：官方 `android-35;google_apis;x86_64` 镜像装本版签名 APK、切四页、拦截页 force-stop 重截；**五图两两哈希不同断言通过**，artifact `phone-guard-v0.1.16-screenshots`（1,008,492 字节）与五张 Release 附件挂载：status 305,612 / control 168,703 / instructions 130,756 / mine 265,952 / intercept 194,013 字节；sha256 notice 各不相同（status `c9ea5163…`、control `a22d9aff…`、instructions `93ead9ed…`、mine `0e3df0ad…`、intercept `ee44b691…`）；v0.1.9 撞图核实步骤亦通过。这证明官方模拟器内可安装启动本版签名 APK、四页渲染与拦截页拉起链路，**不等于**真机权限页九项/媒体包导入/覆盖安装保数据已验证。
- **第 25 项 CI 实测**：截图 job 跑 `scripts/probe_autostart.sh`，注解可见 5 条 `item25` notice（AOSP 镜像无 MIUI 属性、无厂商权限组件、私有 provider 不存在、appops 默认 allow、环境说明），与「读不到、保持降级」结论一致。
- **示例媒体包离线复核**：`scripts/verify_sample_media_pack.py` 与服务端形态 manifest 验签全部通过（见上文三件事第 2 项）。
- **静态**：XML 良构、`@string` / `R.string` / `R.id` 引用一致性、脚本 `bash -n` 与 `py_compile`、workflow YAML 可解析；凭据、密钥、口令明文与签名材料零命中；工作区提交后干净。
- **沿用已验证**：v0.1.15 及之前各版已发布；v0.1.6 哥哥实测抖音已被强制拦截关闭、拦截链路真机已通；v0.1.15 run 52070819805 三 job 全绿与五图两两不同。

## 未验证（本轮）

- **真机待验**：REDMI K80（HyperOS）上权限页第 8 项「接口实测」逐项结论与九项直达/回页刷新/全绿完成态；「导入媒体包」导入示例包后六条台词轮换、媒体层摘要、失败现场 `failed-*/`；覆盖安装 v0.1.15 保数据（不卸载不清数据，含日志 / 口令匣 / 豁免 / 媒体缓存 / `filesDir/hotupdate/`）；00:05 闹钟触发时守护日志「地址未配置，跳过」且不报错；坏包/改签名/`../` 路径/过期包被拒与 `ping-back errorcat`。清单见 v0.1.16 Release 正文。
- **截图画面内容未由我在沙盒复核**：Release 附件与 Actions 日志下载端点在本沙盒被出站策略 403 拒绝，只从 API 读到文件名、字节大小与 check-run 注解里的 sha256 / `item25` notice；第三方视角由总工在 Release 附件验收。五图两两哈希不同已由 CI 断言。
- **未打通项**：服务端三个热更新端点（Cloudflare 地址待哥哥注册 / 总工下发）、真实 HTTPS 上报与指令闭环、TUF 完整角色分工与门限签名、URL 多镜像回退、三类包跨包事务、听本中继网络闭环、服务端签发口令验签；地址缺失不降级为不验签通过，客户端骨架与状态机已完整落地。
- **已知边界**：`queryEvents` 官方事件历史窗口限制；部分定制 ROM 对后台启动 Activity 与无障碍服务保活有限制；`QUERY_ALL_PACKAGES` 在部分 ROM 隐私管控下影响自动识别覆盖度；`SCHEDULE_EXACT_ALARM` 被撤销时退回固定窗口；Actions v4 系 Node 20 弃用告警仍在，仅告警。

## 下一步（等总工验收，不自行开下一轮）

1. 真机按 v0.1.16 Release 正文清单逐项验证，重点第 25 项接口实测结论、示例媒体包导入全链路、覆盖安装保数据、00:05 缺地址跳过；总工从 Release 附件做五页截图第三方视角验收。
2. 总工下发通道地址（Cloudflare 注册后）与已签发示例包后，验收 `{base}/hotupdate/manifest/{type}`、`{base}/hotupdate/package/{sha256}`、指令拉取与 HTTPS 上报真实闭环；`InstructionChannel` 的响应体解析 / 验签 / 规则落地届时接入。
3. 任何结构变化同步 `CODEMAP.md`，每轮收工更新本文件。
