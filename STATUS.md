# STATUS · 工程状态

更新时间：2026-12-27（Asia/Shanghai）
当前阶段：**第十一轮：测试审查岗 28 项问题，先修 5 项高优先级 —— 本轮收工**
本轮交付物：**Release `v0.1.9` 已发布 —— https://github.com/zjh1934/phone-guard/releases/tag/v0.1.9 ，APK 直链 https://github.com/zjh1934/phone-guard/releases/download/v0.1.9/phone-guard-v0.1.9.apk**（`phone-guard-v0.1.9.apk`，2,763,425 字节）
上一轮收工：**v0.1.8 已发布验收通过** —— https://github.com/zjh1934/phone-guard/releases/tag/v0.1.8 ，run 52054502139 三 job 全绿，五页截图（含拦截页）挂载；第十轮 STATUS 回填提交 `c535623`。

## 本轮五件事落点（测试审查岗高优先级）

### 1. 手动回传导出改异步线程

- `ReportExporter.exportAndShare(context, onResult)` 改为异步：后台 `Thread` 跑 `exportOnly()`（`LocalLog.trim` → `buildJson` → 写 `cacheDir/export/` → `writeToDownloads` → `HttpsUploader.submit`），`Handler(Looper.getMainLooper())` 回主线程发 `ACTION_SEND` chooser 并回调 `ExportResult?`；异常写守护日志、回调 null。UI 线程不再做清单扫描、文件 IO 与网络。
- `SettingsDetailActivity` 的 `ACTION_REPORT` 改为回调式：先 `showResult("正在后台生成…")`，完成后按结果给「已生成」或「生成失败」，并加 `isFinishing/isDestroyed` 守卫。`exportScheduled()` 定时路径不变，仍在 `ReportReceiver` 后台线程落盘。

### 2. 特权口令本地规则收紧（公开校验规则可被猜中）

- 旧 `verify(input)` 是「前缀字符码和 mod 10 末位校验位」，规则与示例编码都写在公开文档里，任何人可构造可用编码。改为 `verify(context, input)`：
  - 格式 `[A-Z0-9]{12,24}`，**末 4 位为强校验段**，前缀 8–20 位；
  - `deviceSalt(context)`：`SecureRandom` 32 字节，首次生成后只存 `SharedPreferences(privilege_pass).device_salt`，不进仓库/日志/界面；
  - `strongCheck()` = `HmacSHA256(salt, 前缀)` 前 4 字节映射到 36 进制 alphabet；比较用 `MessageDigest.isEqual` 常量时间；
  - `issueLocalCode(context, 前缀)` 为端侧签发入口，供设备内自检与后续通道对接，仓库不落任何真实编码。
- **服务端签发预留**：`PasscodeRule` 保留 `serverSigned` 并新增 `signatureKeyId`；新增 `SERVER_SIGNATURE_ALGORITHM=SHA256withRSA` 与 `verifyServerIssued(payload, signature)`，本轮固定返回「通道未接入」，不参与判定、不因缺签名降级放行。
- 调用点同步：`MainActivity.showPasscodeDialog`、`SettingsDetailActivity`、`PasscodeVault.parseLine/use/verifyCode` 全部传 `context`；`PasscodeVault` 简写判定改为 `verifyCode(context, head[0]).accepted`，导入编码统一大写。`docs/PASSCODE_VAULT.md` 与 `docs/examples/passcodes-v0.1.7.txt` 改为纯格式示意（旧编码在新版导入全部计入「不符」），公网文档不再含可推导可用编码的规则或值。

### 3. 状态页管控模式读真实值不写死

- `MainActivity.refreshTodayUsage()` 增加 `currentMode` 按 `GuardRules.read().mode` 渲染 `mode_focus` / `mode_daily`；`showTodayGuard()` 里 `today_guard_body` 改为 `%3$s` 模式参数并传 `GuardRules.modeLabel(...)`，不再写死「日常」。

### 4. 自动识别关键词加排除通道

- `InstalledAppCatalog` 新增 `EXCLUDE_KEYWORDS`（壁纸/图库/相机/编辑器/录屏/清理/下载器等中英文易误伤词），解决 `video`/`live`/`music`/`game` 宽关键词把工具类误判为娱乐应用。
- 新增设备私有持久化排除名单：`exclusions()` / `addExclusion()` / `removeExclusion()` / `applyExclusionList()`（后者为服务端/指令包下发接口预留，本轮不联网）；判定顺序 = 白名单 → 排除通道 → 内置表 → 分类与关键词兜底。
- `buildReport()` 头部写排除通道数量，被排除应用标「已排除」；`refresh()` 守护日志同步排除数。

### 5. 每日导出闹钟不顺延

- `ReportScheduler` 取消 `setInexactRepeating`（系统合并窗口会顺延，且「当前 + 1 天」注册逐日漂移）：`cancel` 旧闹钟 → `nextTriggerAt()` 算**次日固定 00:05** → `setExactAndAllowWhileIdle`；API 31+ 用 `canScheduleExactAlarms()` 检查，不可用时退回固定 10 分钟 `setWindow`（不跨天顺延）。`AndroidManifest.xml` 新增 `SCHEDULE_EXACT_ALARM` 声明；`ReportReceiver` 触发后仍重排下一固定时刻。
- **CI 截图入口加固**：`scripts/capture_screenshots.sh` 截第五张拦截页前先 `am force-stop`，避免 `am start --ez ci_preview_intercept true` 复用「我的」页 task 产生重复画面（第十轮 `intercept.png` 与 `mine.png` 同为 250,279 字节的疑点）。

## 做了什么

- **发版链路本轮实跑**：收工提交带 `[release]` → CI 三 job 全 success（run **https://github.com/zjh1934/phone-guard/actions/runs/52055900782**）→ 从 `v0.1.8` 递增 `v0.1.9`、打 tag、创建 Release 并上传签名 APK（2,763,425 字节）；Release 附件另含五页截图 `anshou-v0.1.9-{status,control,instructions,mine,intercept}.png`（301,854 / 169,117 / 131,511 / 251,513 / 191,503 字节），Actions artifact `phone-guard-v0.1.9-screenshots`（988,530 字节）。正文取 `docs/RELEASE_NOTES.md`。用户只从 Releases 页下包。
- 改动 Kotlin：`ReportExporter.kt`、`PrivilegePass.kt`、`PasscodeVault.kt`、`MainActivity.kt`、`InstalledAppCatalog.kt`、`ChannelUpload.kt`、`SettingsDetailActivity.kt`；`AndroidManifest.xml` 加精确闹钟权限；`strings.xml` 加 2 条导出结果文案、改 `today_guard_body` 参数；`build.gradle.kts` 默认 `versionName=0.1.9`；截图脚本加固。
- 文档：`docs/PASSCODE_VAULT.md`、`docs/examples/passcodes-v0.1.7.txt`、`docs/RELEASE_NOTES.md`、`README.md`、`CODEMAP.md`、`docs/ARCHITECTURE.md`、`docs/UI_SPEC.md` 与本文件同步。
- 借鉴来源补入 `CODEMAP.md`：Android 官方 `Handler`/`Looper` 主线程回投、`AlarmManager.canScheduleExactAlarms()`/`setExactAndAllowWhileIdle`/`setWindow`/`cancel`、`SCHEDULE_EXACT_ALARM`，JDK `Mac(HmacSHA256)` / `SecureRandom` / `MessageDigest.isEqual` 常量时间比较；均为平台/JDK 现有 API，未引入新依赖或素材。

## keystore 备份方式（不写口令本身）

- keystore 文件仅在沙盒外置路径 `/data/workspace/release.keystore`，口令与别名信息在沙盒外置文件 `/data/workspace/.release_signing`；二者**均未进入仓库、未回显**，且被 `.gitignore` 规则再次挡住。
- CI 侧备份即四个 Actions Secrets（`RELEASE_KEYSTORE_BASE64`、`RELEASE_KEYSTORE_PASSWORD`、`RELEASE_KEY_ALIAS`、`RELEASE_KEY_PASSWORD`）；Secret 为只写不可读，值不在任何日志、artifact 或 Release 说明里。
- 长期备份要求：由用户/总工把 keystore 文件做**离线冷备**（加密 U 盘或密码管理器附件），并把 store 口令、key 口令、别名**分开保管**、不与 keystore 放同一处；需要重建 CI 时从备份重新写入四个 Secrets 即可。密钥丢失或换 keystore 即无法覆盖安装升级（系统会视为新应用，数据不可续用）。
- 公开的证书 SHA-256 指纹见 `docs/SIGNING.md`，用于比对而不属于机密；核验方式也写在该文件。
- 指令包签名私钥仅沙盒外置 `/data/workspace/.command_private_key.pem`；回传签名密钥只存设备私有配置；**口令设备 salt** 只存 `SharedPreferences(privilege_pass)`；口令匣数据只存 `passcode_vault`；媒体缓存只存 `filesDir/media/`。以上均不回显、不进仓库、不进日志导出与回传 JSON。

## 已验证（本轮）

- **静态**：XML 良构、`@string`/`@dimen`/`@drawable`/`@color`/`@mipmap`/`@xml`/`R.id` 引用一致性、无未用文案与尺寸、`scripts/capture_screenshots.sh` 通过 `bash -n`、workflow YAML 可解析；口令旧调用签名残留、旧闹钟写法、旧同步导出调用全仓零命中（仅文档里作为修复说明出现）。
- **仓库纪律**：凭据与签名材料零命中、未回显；旧名、「立即锁机」等主动锁机**界面文案**、旧版状态类措辞零命中（文档里仅作为禁止项说明出现）；界面文案无「占位 / 结构占位 / 规划态」字样。收工后工作区干净。
- **上游真机已验证（沿用）**：v0.1.7 已发版验收通过；v0.1.8 已发版验收通过；v0.1.5 四项全绿、蓝球同排、自动识别 20 项、申请解锁弹窗；v0.1.6 哥哥实测抖音已被强制拦截关闭、拦截链路真机已通，开发期默认只统计不拦规则保持，已关无障碍服务先不拦。
- **5 项高优先级修复逐项确认落地**：① 异步导出（`ReportExporter` 的 `Thread` + `Handler(Looper.getMainLooper())` + `onResult`，二级页回调式结果）；② 口令强校验（`PrivilegePass` 的 `HmacSHA256` + `SecureRandom` salt + `MessageDigest.isEqual` 常量时间比较 + `signatureKeyId` / `verifyServerIssued()` 服务端签发预留 + `issueLocalCode()`；源码里旧的 `sumOf { it.code }` 公开校验位算法已零命中）；③ 状态页模式真实值（`refreshTodayUsage()` 按 `GuardRules.read().mode` 渲染 `currentMode`，`showTodayGuard()` 传 `modeLabel` 给 `%3$s`）；④ 排除通道（`EXCLUDE_KEYWORDS` + `exclusions` / `add` / `remove` / `applyExclusionList` + 清单「已排除」标注）；⑤ 固定时刻闹钟（`cancel` 旧闹钟 → `nextTriggerAt` 次日 00:05 → `setExactAndAllowWhileIdle`，`setWindow` 回退，`SCHEDULE_EXACT_ALARM` 声明，源码无 `setInexactRepeating` 调用）。外加 CI 截图入口 `am force-stop` 加固。逐项核验脚本无「未落地」项，且全部通过 CI 编译与打包。
- **CI / 发版**：run 52055900782 三个 job 全部 success —— debug `assembleDebug` + artifact（3,088,889 字节）；release job 完成签名 Secrets 校验、keystore 还原、版本计算 `v0.1.9`、`assembleRelease`、`apksigner verify`、同签名同包名比对、tag 创建、Release 发布与 APK 资产上传（2,763,425 字节）。CI 签名 Secrets 校验、keystore 还原、`apksigner verify`、同签名同包名比对沿用不变（**覆盖安装保数据前提**，未改动签名与包名）。本轮无失败 run。
- **CI 模拟器**：带 KVM 的 `emulator-screenshots` job 完成官方 `android-35;google_apis;x86_64` 镜像启动、Release APK 下载安装、MainActivity 启动、四页 `uiautomator` 切页与 `screencap`、`am force-stop` 后 `ci_preview_intercept` 入口截图、artifact 上传（988,530 字节）与 `gh release upload` 附件挂载，五张图均带版本号且非空白小文件。**第十轮截图疑点从 API 数据看已消除**：`anshou-v0.1.9-intercept.png`（191,503 字节）与 `anshou-v0.1.9-mine.png`（251,513 字节）不再同为 250,279 字节。这证明官方模拟器内可安装启动本版签名 APK 与四页渲染，**不等于**真机条件分支、5 项修复的实际行为与覆盖安装保数据已验证。

## 未验证（本轮）

- **真机待验**：异步导出不卡 UI 与结果反馈、旧公开校验位编码被拒 / 端侧签发编码可导入与使用、状态页与今日守护模式随指令包切换、排除通道命中与清单「已排除」标注、固定时刻闹钟两日不漂移、**覆盖安装 v0.1.8 保数据（不卸载、不清数据）**；清单在 `docs/RELEASE_NOTES.md` 及 v0.1.9 Release 正文。
- **截图画面未由我在沙盒复核**：Release 附件与 Actions artifact 下载端点在本沙盒被出站策略 403 拒绝，只从 API 读到文件名与字节大小；同时 APK 直链也未能从沙盒下载复核字节，以 Release API 为准；第三方视角由总工在 Release 附件验收。两图字节大小已不同，仅能说明不再是同一文件，**画面内容仍需总工在附件里看一眼确认拦截页真正弹出**。
- **媒体与通道类**：服务端签发验签、云端口令下发、规则包验签回滚、琳琳形象正式素材与个性化音频/视频下发、听本中继网络闭环、manifest RSA 验签与回滚、个性化台词覆盖、真实 HTTPS 回传闭环均未接入；`verifyServerIssued()` 与 `MediaDelivery.status()` 只返回人话状态；媒体包 `signature` 本轮不校验。
- **审查岗其余项**：28 项里本轮只修 5 项高优先级，其余 23 项留待后续轮次；未做的不写成已实现。
- **已知边界**：`queryEvents` 官方事件历史窗口限制；部分定制 ROM 对后台启动 Activity 与无障碍服务保活有限制；`QUERY_ALL_PACKAGES` 在部分 ROM 隐私管控下影响自动识别覆盖度；`SCHEDULE_EXACT_ALARM` 在用户撤销精确闹钟权限时退回固定窗口；Actions v4 系 Node 20 弃用告警仍在，仅告警。

## 下一步

1. 真机按 v0.1.9 Release 正文清单逐项验证，重点 5 项高优先级修复、覆盖安装保数据；总工从 Release 附件的五页截图做第三方视角验收（含拦截页画面复核）。
2. 按测试审查岗剩余 23 项继续分级修复，优先级由总工定；每轮收工继续以 `[release]` 提交发版，版本自动递增为 `v0.1.10` 起；用户只从 Releases 页下包。
3. 下发琳琳形象正式素材与个性化媒体包，接听本中继下发、`anshou.media.v1` manifest 验签与失败回滚、个性化台词覆盖；接服务端签发验签与云端口令下发、规则包验签回滚、HTTPS 真实上报闭环。
4. 任何结构变化同步 `CODEMAP.md`，每轮收工更新本文件。
