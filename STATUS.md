# STATUS · 工程状态

更新时间：2026-12-27（Asia/Shanghai）
当前阶段：**第十五轮：第 25 项实测收口 + 媒体包下发客户端完整 + 通道客户端预埋 —— 本轮收工，停下等总工验收，不自开下一轮**
本轮交付物：**`v0.1.16` 已发布** —— https://github.com/zjh1934/phone-guard/releases/tag/v0.1.16 ，APK 直链 https://github.com/zjh1934/phone-guard/releases/download/v0.1.16/phone-guard-v0.1.16.apk （3,237,582 字节，五页截图附件齐全）
最终 CI run：**https://github.com/zjh1934/phone-guard/actions/runs/52076896996**（CI **#52**，`[release]` 修复提交 `a5973a9` 触发，三 job 全 success）
上一轮收工：**v0.1.15 已发布** —— https://github.com/zjh1934/phone-guard/releases/tag/v0.1.15 ，run 52070819805 三 job 全绿、五页截图两两哈希不同。
**带上总工审查修复 `5220397`**：`f86f055` 提交信息已注明 includes 5220397；`git merge-base --is-ancestor` 实测 `5220397` 是 `f86f055` 与发版头 `a5973a9` 的祖先，即「已是最新不再误报回滚攻击」与「回滚保留回滚链」两处修复**确实包含在 v0.1.16 中**。

## 本轮三件事逐项结果

### 1. 第 25 项收口：自启动 / 后台保活真实读数 —— 读不到，保持降级，不伪造

- **调研口径**：借鉴 Shizuku 官方 API（RikkaApps/Shizuku-API v13）、小米开发者平台「自启动」说明与 HyperOS 自启动原则、Android 官方 AppOps/后台优化文档、getActivity/XXPermissions、MuntashirAkon/AppManager、RikkaApps/AppOps、Vendetta26/MIUI-autostart、awesome-shizuku 等成熟开源方案与官方资料，不手搓私有读数。逐项依据与来源见 `docs/PERMISSIONS.md` §五。
- **实测结论：真实读数读不到**。小米公开面只有 `miui.intent.action.OP_AUTO_START` 跳转入口，没有状态查询 API；`com.lbe.security.miui.permmgr` 私有 provider 受 `miui.permission.READ_AND_WIRTE_PERMISSION_MANAGER`（signatureOrSystem）保护，HyperOS 3 权限管理服务已把「保持自启动」迁到 `PermissionConfigSharePref` / 云端白名单，旧 `suggestAccept` 位不再消费；Shizuku 以 ADB 启动只是 shell UID 2000，不自动获得该私有权限，root 身份读到的也只是版本定制的私有实现，不构成稳定 API；最近任务锁无公开状态 API。Shizuku 可用也只能读到**身份与 AOSP 相邻状态**（`PowerManager.isIgnoringBatteryOptimizations()`、`AppOpsManager` 的 RUN_IN_BACKGROUND / RUN_ANY_IN_BACKGROUND、`cmd appops get`、standby bucket、`dumpsys deviceidle whitelist` / `dumpsys package`、精确闹钟授权），这些**不等价于**小米自启动、「省电无限制」档位或最近任务锁。
- **试过哪些接口、结果是什么**：新增 `AutostartProbe.kt` 用 `Shizuku.pingBinder()` / `getUid()` / `checkSelfPermission()` / `isPreV11()` 判身份，用 AOSP `AppOpsManager` / `PowerManager` 读相邻状态，用 AOSP 官方 `content` 命令试探私有 provider；逐项结果写守护层日志，结论在权限页「接口实测」键显示。**探针只作诊断，不改 `permission_hub.autostart_confirmed`，不产生任何开关读数**。CI 另跑 `scripts/probe_autostart.sh` 在官方 android-35 google_apis x86_64 模拟器逐条试接口，#52 的 `item25` notice 实测输出：`getprop ro.miui.ui.version.name` 空（非 MIUI/HyperOS）、无小米安全中心/权限管理组件、`content query` 报 `Could not find provider: com.lbe.security.miui.permmgr`、`cmd appops get RUN_IN_BACKGROUND` 返回 `Default mode: allow`。**该镜像是 AOSP 而非 HyperOS，只作接口存在性/权限边界依据，不冒充 REDMI K80 真机读数**。
- **因此按约定保持降级**：不撤「我已开好」确认态、不伪造读数、不把确认态冒充系统读数。权限页第 8 项仍为「待确认 → 我已开好 / 取消确认」，卡上明写「系统不提供读取这个开关的接口」，`perm_foot_hint` 同步说明；总览「还差 N 项」仍按确认态计。留待后续：若总工下发 Shizuku / 系统授权口径并有已验证 ROM 适配表，再改为真实读数并撤掉确认态，本轮不写「已修」。

### 2. 媒体下发客户端收口 —— 全链路完整，沿用 M13 状态机，不另起一套

- `checkMedia()` / `checkAndApply(MEDIA)`：manifest 验签 → 按 `package_sha256` 取包 → `httpGetToFile()` **流式落盘** `download.zip` → 核包体 sha256 → `applyZip()` 同一 Chromium 状态机（Unzip → Verify → Install → Effect → Finish）→ `applyMedia()` 生效 → 失败 `finishFailure()` 回滚 → 全程 `ping-back errorcat=<阶段码>` 守护日志；`rollback()` 保留回滚链（5220397）。
- `applyMedia()` 真实生效动作：核对 active 目录 `line_01..06.mp3`、`linlin_portrait.png/.jpg`、`linlin_portrait.mp4`，写「台词音频 N/6、形象图/视频有无、共 M 个文件」守护日志与结果文案；目录无有效文件即触发 `EFFECT` 失败与回滚。
- `preserveScene()` **失败保留现场**：`finishFailure()` 与下载摘要不符两处，在清暂存前归档 `reason.txt`、包内 manifest、`package.sha256` 与包体副本到 `filesDir/hotupdate/<type>/failed-<version>-<时间戳>/`，只留一份，包体 >32MB 只记摘要；不再静默删掉坏包。
- **地址可配置、默认未配置、不降级为不验签通过**：`ChannelConfig.kt` 集中地址与端点拼接，`checkAndApply()` / `checkAll()` 先查 `configured()`（只认 https://），缺地址明确给「通道地址未配置（待总工下发），暂不能热更新（本地版本不变，不降级为不验签通过）」并写守护日志；`HotUpdate.status()` 通道行用 `ChannelConfig.status()` 显示未配置态。
- **可本地导入的已签发示例媒体包**：`docs/examples/anshou-media-v0.1.16.zip`（六条短静音 mp3 + 形象 png + 形象 mp4，本工程自产素材）+ `.zip.sha256` + 端点形态 `anshou-media-v0.1.16.manifest.json`；「我的 → 导入媒体包」经 SAF 选 zip → `importMediaZip()` → `applyLocalZip(Uri)` 64KB 流式落盘 → 同一 `applyZip` 状态机（媒体包几十 MB 不进内存）。签名私钥只经 `scripts/build_sample_media_pack.py --key` 从沙盒外置路径传入，**不进仓库、不回显**；`scripts/verify_sample_media_pack.py` 已按与 `verifyStage()` 同口径的 Canonical JSON 复核 RSA 验签、有效期、版本、逐文件 sha256/size、Zip Slip 与 sidecar 摘要，全部通过。包内 manifest 的 `package_sha256` 为空串（本地导入不校验该字段），网络路径的真实摘要来自 manifest 端点，两者不混用。
- 服务端地址还没下发（Cloudflare 待哥哥注册），**客户端全链路已完整，服务端闭环本轮不假装已打通**。

### 3. 通道客户端预埋 —— 配置集中、默认未配置、00:05 闹钟拉取，真实闭环等 Cloudflare 地址

- `ChannelConfig.kt` 为配置唯一收口处：可配置地址 `upload_url`、设备私有签名密钥 `upload_sign_key`、签名头/schema 常量、四个端点拼接、`configured()` / `status()`；默认未配置态，地址与密钥不进仓库、不进日志、不进界面回显、不进回传 JSON。`HttpsUploader` 与 `HotUpdate` 改读 `ChannelConfig`（旧 `KEY_URL` / `KEY_SIGN_KEY` 保留别名）。
- `InstructionChannel` / `ChannelPull`（`ChannelPull.kt`）为指令通道客户端骨架：按可配置地址预埋 OkHttp GET 与 HMAC 签名头，**只记响应码与守护日志，不解析响应体、不写规则、不改本地状态**；沿用 OkHttp 4.12.0 与热更新同一 TLS/超时/禁重定向口径。
- **自动定时拉取接到既有固定 00:05 闹钟**：`ReportReceiver` 在 `exportScheduled()` 后调 `ChannelPull.onDailyAlarm()`（指令拉取 + `HotUpdate.checkAll()` 三类包检查），再照常重排下一固定时刻；地址未配置时跳过并写守护日志，不报错、不崩、不降级为不验签通过。
- **真实 HTTPS 上报与指令闭环等总工下发 Cloudflare 地址后再验**，本轮不假装服务端已打通。

### CI 插曲（已修，不跳过）

- `f86f055` 首发触发 CI **#51**（run 52076642179）在 `Build debug APK` 失败：check-run 注解显示 `AutostartProbe.kt:67/68` 的 `AppOpsManager.OPSTR_RUN_IN_BACKGROUND` / `OPSTR_RUN_ANY_IN_BACKGROUND` 为 @hide 常量，公开 SDK stubs 不暴露，Kotlin 报 `Unresolved reference` 连带类型推断失败；后两 job 按依赖跳过。
- 修复提交 `a5973a9`（`[release]`）：改用 AOSP 官方 op 字符串 `android:run_in_background` / `android:run_any_in_background` 传给 `checkOpNoThrow(String, uid, pkg)`（Android 后台优化文档 `cmd appops set <pkg> RUN_IN_BACKGROUND ignore` 口径），不改探针语义、不降级。推送后 CI **#52** 三 job 全绿并正常发版。

## 文档与结构同步（本轮核对无遗漏）

- `CODEMAP.md`：顶层树补 `docs/PERMISSIONS.md §五`、`docs/examples/anshou-media-v0.1.16.*`、四个 scripts；app 树补 `ChannelConfig.kt` / `ChannelPull.kt` / `AutostartProbe.kt`、`HotUpdate.kt` 新入口、`ChannelUpload.kt` 的 `ReportReceiver` 挂接、`activity_permission_hub.xml`、`page_mine.xml` 十四行；正文补 `HttpsUploader` 新口径、通道骨架与定时拉取、十二项 key 的 `ACTION_MEDIA_IMPORT`、CI 截图 job 的 `probe_autostart.sh`、`v0.1.16 结构变化` 章节（含带上 5220397）；默认 `versionName=0.1.16` 与 `app/build.gradle.kts` 对齐。
- 新增 `docs/PERMISSIONS.md` §五（第 25 项实测结论、接口逐一核验表、来源清单）、`docs/HOT_UPDATE.md` §6（媒体包客户端收口、失败现场、地址口径、示例包）；`docs/RELEASE_NOTES.md` 改为 v0.1.16 正文与真机验证清单；`docs/UI_SPEC.md`、`README.md` 里程碑、`strings.xml` 新文案、`page_mine.xml` 导入媒体包行同步。

## 硬约束与沿用（未改）

固定包名 `com.zjh1934.phoneguard`、固定签名覆盖安装保数据；Muse 与安守永不拦；娱乐应用自动识别默认管控、哥哥零操作；拦截链路（相对锁 + 六条台词轮换 + 形象视频位）、权限全要集中页九项、热更新三类包、口令匣与 HMAC 强校验、指令页人话卡片、守护服务存活自检、自动识别排除通道、异步回传导出、固定 00:05 闹钟、抽查截图、三层本地日志、UI-SPEC 界面语言、五页模拟器截图与哈希断言、签名指令包导入全部保持；凭据与签名材料不进仓库不回显；用户界面只做查看与申请。

## keystore 备份方式（不写口令本身）

- keystore 文件仅在沙盒外置路径 `/data/workspace/release.keystore`，口令与别名信息在沙盒外置文件 `/data/workspace/.release_signing`；二者**均未进入仓库、未回显**，且被 `.gitignore` 规则再次挡住。
- CI 侧备份即四个 Actions Secrets（`RELEASE_KEYSTORE_BASE64`、`RELEASE_KEYSTORE_PASSWORD`、`RELEASE_KEY_ALIAS`、`RELEASE_KEY_PASSWORD`）；Secret 为只写不可读，值不在任何日志、artifact 或 Release 说明里。
- 长期备份要求：由用户/总工把 keystore 文件做**离线冷备**（加密 U 盘或密码管理器附件），并把 store 口令、key 口令、别名**分开保管**、不与 keystore 放同一处；需要重建 CI 时从备份重新写入四个 Secrets 即可。密钥丢失或换 keystore 即无法覆盖安装升级。
- 公开的证书 SHA-256 指纹见 `docs/SIGNING.md`；指令包/热更新包/示例媒体包的签名私钥仅沙盒外置 `/data/workspace/.command_private_key.pem`，APK 内置的是**验签公钥**；回传与热更新 HMAC 密钥、口令设备 salt、口令匣数据、媒体缓存与 `filesDir/hotupdate/` 只存设备私有配置 / 应用私有目录，不回显、不进仓库、不进日志导出与回传 JSON。

## 已验证（本轮）

- **CI 实跑**：最终 run **52076896996（#52）三 job 全 success** —— `build-debug-apk`（新增 Kotlin 代码通过 Gradle/Kotlin 编译，debug artifact 3,695,919 字节）、`release`（签名 Secrets 校验、keystore 还原、`assembleRelease`、`apksigner verify`、同签名同包名比对、从 v0.1.15 递增 `v0.1.16` 打 tag、创建 Release 并上传签名 APK 3,237,582 字节）、`emulator-screenshots`。#51 的编译失败已由 `a5973a9` 修好并复跑全绿。
- **Release 与资产**：v0.1.16 Release 已发布（非 draft），**APK 资产在**（`phone-guard-v0.1.16.apk` 3,237,582 字节，直链见文首）；五张带版本号页面截图已挂载 Release 附件：status 305,612 / control 168,703 / instructions 130,756 / mine 265,952 / intercept 194,013 字节；截图 artifact `phone-guard-v0.1.16-screenshots` 1,008,492 字节。
- **五页截图哈希两两不同**：CI notice 给出 status `c9ea5163…`、control `a22d9aff…`、instructions `93ead9ed…`、mine `0e3df0ad…`、intercept `ee44b691…`，五张互不相同，`intercept != mine` 与五图完整性自检通过，v0.1.9 撞图核实步骤亦通过；第 25 项 `item25` 实测 notice 齐备。
- **静态与纪律**：XML 良构、`@string` / `R.id` / `R.string` 引用一致性检查通过，`bash -n` 与 Python 编译通过；示例媒体包离线复核（RSA 验签、有效期、版本、逐文件 sha256/size、Zip Slip、sidecar 摘要）与端点形态 manifest 验签全部通过；凭据、签名私钥、口令明文零命中且不回显，`.gitignore` 防护沿用；仓库工作区干净。
- **沿用已验证**：v0.1.15 及之前各版已发布；v0.1.6 哥哥实测抖音已被强制拦截关闭、拦截链路真机已通；v0.1.15 权限集中页九项与 23 项分级修复已由总工验收通过。

## 未验证（本轮）

- **真机待验**：REDMI K80（HyperOS）真机点「接口实测」的逐项结论、确认态仍为「待确认 / 我已开好」且不出现伪造读数；「我的 → 导入媒体包」导入示例 zip 后媒体包 v1 生效与台词轮换、坏包/过期包/穿越路径被拒且 `failed-*/` 留现场；地址未配置时热更新检查与 00:05 闹钟跳过写日志；覆盖安装 v0.1.15 保数据（不卸载、不清数据，含日志 / 口令匣 / 豁免 / `filesDir/hotupdate/` / 权限确认态）。清单见 v0.1.16 Release 正文。
- **截图画面内容未由我在沙盒复核**：Release 附件下载端点在本沙盒被出站策略 403 拒绝，只从 API 读到文件名、字节大小与 CI notice 里的 sha256；第三方视角由总工在 Release 附件验收。五图两两哈希不同已由 CI 断言。
- **通道与服务端类**：Cloudflare 地址待哥哥注册 / 总工下发，服务端三个热更新端点、真实 HTTPS 上报与指令闭环、自动定时拉取的真实网络效果都还没验；客户端骨架与端侧流水线已完整落地，地址缺失不降级为不验签通过。TUF 完整角色分工与门限签名、URL 多镜像回退、三类包跨包事务、听本中继网络闭环、服务端签发口令验签尚未接入。
- **第 25 项**：按降级实现保留用户确认态，真实系统读数待总工下发 Shizuku / 系统授权口径与已验证 ROM 适配表的轮次，不写成已修；CI 的 `item25` 探针输出来自 AOSP google_apis 模拟器，不是 HyperOS 真机读数。
- **已知边界**：`queryEvents` 官方事件历史窗口限制；部分定制 ROM 对后台启动 Activity 与无障碍服务保活有限制；`QUERY_ALL_PACKAGES` 在部分 ROM 隐私管控下影响自动识别覆盖度；`SCHEDULE_EXACT_ALARM` 被撤销时退回固定窗口；Actions v4 系 Node 20 弃用告警与 `setup-java@v4` 迁移提示仍在，仅告警。

## 下一步（等总工验收，不自行开下一轮）

1. 真机按 v0.1.16 Release 正文清单逐项验证，重点第 25 项接口实测与确认态口径、示例媒体包本地导入全链路、地址未配置态、覆盖安装保数据；总工从 Release 附件做五页截图第三方视角验收。
2. 哥哥注册 Cloudflare、总工下发通道地址与已签发示例包后，验收 `{base}/hotupdate/manifest/{type}` 与 `{base}/hotupdate/package/{sha256}` 真实下发闭环、指令通道与 HTTPS 上报闭环；自动定时拉取已在 00:05 闹钟侧挂好，直接可验。
3. 第 25 项真实读数留待总工下发 Shizuku / 系统授权口径的轮次处理（需已验证 ROM 适配表），届时撤掉确认态。
4. 接听本中继个性化音频下发、服务端签发验签与云端口令下发、TUF 完整角色与门限签名。
5. 任何结构变化同步 `CODEMAP.md`，每轮收工更新本文件。
