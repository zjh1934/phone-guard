# 安守 发版说明

本文件是 CI 自动发布 Release 的说明正文；版本号由 CI 从 `v0.1.0` 起按补丁位递增，与 Release tag 对齐。

## 本版变化（v0.1.16）—— 第 25 项实测收口 + 媒体包下发客户端完整 + 通道客户端预埋

本版带上总工审查修复提交 `5220397`（热更新已是最新不再误报回滚攻击、回滚保留回滚链）。

### 1. 第 25 项收口：自启动 / 后台保活真实读数（结论：读不到，保持降级）

- 先调研 Shizuku / 系统授权口径在 REDMI K80（HyperOS）上能否真实读到自启动与后台保活状态，借鉴 Shizuku 官方 API、小米开发者文档与成熟开源方案（XXPermissions、App Manager、AppOps、MIUI-autostart、awesome-shizuku 等），不手搓私有读数。
- **结论**：小米公开面只有 `miui.intent.action.OP_AUTO_START` 跳转入口，没有状态查询 API；Shizuku 以 ADB 启动只把身份提升到 shell（UID 2000），不自动获得 `miui.permission.READ_AND_WIRTE_PERMISSION_MANAGER` 私有权限；HyperOS 3 权限管理服务已把「保持自启动」迁到内部白名单，旧 `suggestAccept` 位不再被消费。Shizuku 可用也只能读到特权身份与 AOSP 相邻状态（Doze 白名单、AppOps、精确闹钟、standby bucket），**不能普遍真实读取小米自启动、省电档位与最近任务锁**。逐项实测依据见 `docs/PERMISSIONS.md` §五与 `STATUS.md`。
- 因此**保持降级、不撤「我已开好」确认态、不伪造读数**：权限页第 8 项仍按「HyperOS 路径引导 + 用户确认」计，卡上明写「系统不提供读取这个开关的接口」，确认态不冒充系统读数。
- 新增 `AutostartProbe.kt` 与权限页「接口实测」键：用 Shizuku 官方 `pingBinder()` / `getUid()` / `checkSelfPermission()` / `isPreV11()`、AOSP `AppOpsManager` / `PowerManager`、官方 `content` 命令试探私有 provider，逐项结果写守护层日志并在卡上给结论；**探针只作诊断，不改变确认态**。CI 另跑 `scripts/probe_autostart.sh` 在官方 android-35 google_apis 模拟器采集接口存在性/权限边界证据（该镜像非 HyperOS，不冒充真机读数）。

### 2. 媒体包下发客户端完整（沿用 M13 状态机，不另起一套）

- 媒体包链路在客户端做完整：`checkMedia()` → manifest 验签 → 按 sha256 取包 → **OkHttp 流式落盘** `download.zip` → 核包体摘要 → `applyZip()` 同一 Chromium 状态机（Unzip → Verify → Install → Effect → Finish）→ `applyMedia()` 生效 → 失败 `finishFailure()` 回滚 → `ping-back errorcat=<阶段码>` 守护日志。
- `applyMedia()` 真实生效动作：核对 active 目录六条台词音频、形象图/视频，写「台词音频 N/6、形象图/视频有无、共 M 个文件」守护日志；目录无有效文件即触发 `EFFECT` 失败与回滚。
- `preserveScene()` 失败保留现场：归档 `reason.txt`、包内 manifest、`package.sha256` 与包体副本到 `failed-<version>-<时间戳>/`，只留一份，>32MB 只记摘要；不再静默删掉坏包。
- **地址可配置、默认未配置、不降级为不验签通过**：配置集中在 `ChannelConfig`，缺地址时「热更新检查 / 规则包版本 / 通道状态」明确显示「未配置（地址待总工下发）」并写守护日志，不联网、本地版本不变。
- **可本地导入的已签发示例媒体包**：`docs/examples/anshou-media-v0.1.16.zip`（六条短静音 mp3 + 形象 png + 形象 mp4）、`.zip.sha256` 与端点形态 `anshou-media-v0.1.16.manifest.json`；「我的 → 导入媒体包」经 SAF 选 zip 走 `importMediaZip()` 流式落盘 + 同一状态机。签名用 APK 内置公钥同根的私钥，**私钥只在沙盒外置、不进仓库不回显**；`scripts/verify_sample_media_pack.py` 已按 `verifyStage()` 同口径复核验签、有效期、版本、逐文件 sha256/size、Zip Slip 与摘要。

### 3. 通道客户端预埋（不假装服务端已打通）

- `ChannelConfig.kt` 为配置唯一收口处：可配置地址、设备私有签名密钥、签名头常量与四个端点拼接集中一处；默认未配置态，地址与密钥不进仓库、不进日志、不回显、不进回传 JSON。
- `InstructionChannel` / `ChannelPull` 为指令通道客户端骨架：按可配置地址预埋 GET 与 HMAC 签名头，**只记响应码与守护日志，不解析响应体、不写规则**，沿用 OkHttp 与热更新同一网络口径。
- **自动定时拉取接到既有固定 00:05 闹钟**：`ReportReceiver` 在 `exportScheduled()` 后调用 `ChannelPull.onDailyAlarm()`（指令拉取 + 三类包热更新检查），再照常重排下一固定时刻；地址未配置时跳过并写守护日志，不报错、不崩、不降级为不验签通过。真实 HTTPS 闭环等总工下发地址后再验。

### 4. 沿用与硬约束

沿用 v0.1.15 全部能力：权限全要集中页九项、热更新三类包（TUF Canonical JSON + Chromium 状态机 + Omaha 三段式 + OkHttp/Okio + AtomicFile + Zip Slip 防护）、拦截链路与六条台词轮换、口令匣、守护日志、抽查截图、指令包验签、UI-SPEC 界面语言、五页模拟器截图与哈希断言、同签名同包名覆盖安装前提。

固定包名 `com.zjh1934.phoneguard`、固定签名覆盖安装保数据；Muse 与安守永不拦；娱乐应用自动识别默认管控、哥哥零操作；凭据与签名材料不进仓库不回显；用户界面只做查看与申请。

## 真机验证清单（安装本 APK 后逐项确认）

1. 从本 Release 的 Assets 下载 `phone-guard-v0.1.16.apk`；**覆盖安装 v0.1.15，不卸载、不清数据**，确认补充调整名单、日志、口令匣数据、豁免状态、媒体缓存、轮换游标、`filesDir/hotupdate/` 的 active/previous 与 `state.json` 版本号、权限页确认态等本地数据保留。
2. 「我的 → 权限全要」第 8 项点「接口实测」：在 REDMI K80（HyperOS）真机核对 Shizuku 身份、AppOps 与私有 provider 试探的逐项结论；确认仍显示「待确认 / 我已开好」，不出现伪造的「已开」读数；其余八项直达与回页刷新、全绿完成态沿用已验收行为。
3. 「我的 → 导入媒体包」选 `docs/examples/anshou-media-v0.1.16.zip`：应显示导入成功与媒体包 v1、台词音频 6/6、形象图/视频有无；连触发六次拦截看台词轮换与媒体层摘要；再导入一次应提示「版本不高于当前」并保持本地版本不变。
4. 故意改坏包内文件 sha256、替换签名字节、构造 `../` 路径条目或过期包：应被拒且守护日志写 `ping-back errorcat=<阶段码>`，`active` 版本不变；`filesDir/hotupdate/media/failed-*/` 下留有失败现场（reason.txt 等）。
5. 地址未配置时「热更新检查」与「规则包版本」明确显示未配置，点检查不联网、不卡顿、本地版本不变；00:05 闹钟触发时守护日志应有「地址未配置，跳过」且不报错。
6. 用 `apksigner verify --print-certs` 比对 v0.1.15 与 v0.1.16 证书 SHA-256 与 `docs/SIGNING.md` 一致（同签名同包名前提）。
7. 本 Release 附件与 Actions artifact 中的五张带版本号页面截图供第三方视角验收；CI 日志里有五张图 sha256、两两不同断言与第 25 项接口实测 notice。

> 服务端三个端点（Cloudflare 地址待哥哥注册 / 总工下发）、真实 HTTPS 上报与指令闭环、TUF 完整角色分工与门限签名、URL 多镜像回退、三类包跨包事务、听本中继网络闭环尚未接入；端侧流水线与骨架已完整落地，地址缺失不降级为不验签通过。本 APK 的用户界面只做查看与申请。
