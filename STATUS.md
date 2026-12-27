# STATUS · 工程状态

更新时间：2026-12-27（Asia/Shanghai）
当前阶段：**第九轮：口令匣、指令页人话卡片、守护服务存活自检 —— 本轮收工**
本轮交付物：**Release `v0.1.7` 已发布 —— https://github.com/zjh1934/phone-guard/releases/tag/v0.1.7 ，APK 直链 https://github.com/zjh1934/phone-guard/releases/download/v0.1.7/phone-guard-v0.1.7.apk**（`phone-guard-v0.1.7.apk`，2,741,925 字节）

## 本轮三件事落点

### 1. 口令匣

- 新页面 `PasscodeVaultActivity` + `activity_passcode_vault.xml`，入口在「我的」页「口令匣」行（副标题动态显示未使用张数与临期张数）。
- 口令文本格式**前面明写权限 + 时长，后面防伪编码**：`范围·时长·防伪编码|有效期=…|获得原因=…`，范围 `全局` / `娱乐` / `单应用:<包名>`，时长 1–1440 分钟，防伪编码 8–16 位字母数字且末位为本地校验位（前面字符 `code` 和 `% 10`）。格式与验收见 `docs/PASSCODE_VAULT.md`，示例文本 `docs/examples/passcodes-v0.1.7.txt`（演示编码，非真实下发口令）。
- 数据层 `PasscodeVault` 存设备私有 `SharedPreferences(passcode_vault)` 的 JSON 数组：`importText()` 逐行导入与去重/校验、`refreshStates()` 到期自动归档、`unused()` / `archive()` / `expiringSoon()`（3 天窗口）、`use()` 验防伪编码 → 按范围时长豁免 → 归档 → 写指令层日志。状态串 `UNUSED/USED/EXPIRED` 只在数据层，界面显示中文「可使用 / 已使用 / 已过期」。
- 页面：未使用卡片列（图标块 + 「全局·60分钟」主标题 + 范围/有效期/获得原因/防伪编码 + 绿胶囊 + 一键使用）、「已用与过期」归档 chip（保留获得原因与使用/到期时间）、临过期提醒卡（橙胶囊「尽快使用」+ 张数与第一张人话标题）、导入底部抽屉（多行粘贴或 `ACTION_OPEN_DOCUMENT` 文件导入）。**本地先支持导入口令文本入匣，云端下发下轮接**。
- `PrivilegePass` 新增 `grantFor()` / `verifyCode()` / `isExemptFor()` / `exemptScope()` / `exemptPackage()` / `scopeLabel()`：口令匣按卡上范围与时长豁免，单应用范围只放行该包名；`GuardEngine.shouldIntercept()` 改用范围感知豁免，`GuardRules.interceptAllowed()` 不再重复判断豁免，`evaluate()` 的人话原因带上豁免范围。手动输入特权口令旧入口仍是 30 分钟全局豁免。当前拦截链路只拦娱乐名单内应用，因此「全局」与「娱乐」在拦截行为上等价，单应用范围另有逐包判定。

### 2. 指令页美化

- 新增 `InstructionFeed`：解析 `时间 [instruction] 内容` 裸日志，按已知语义翻成中文「做了什么 / 结果 / 短标签 / 色调 / 图标字」，同类（同一动作 + 结果）**合并计数**，最新在前，最多 30 组；`humanize()` 剥离 `[instruction]` 等英文标记与内部键名，界面不再出现英文标记裸日志。
- `MainActivity.renderInstructionList()` 改为 `instructionCard()`：24dp 白卡内 36dp 图标块 + 15sp 主标题（同类显示「申请解锁 · 共 3 次」）+ 13sp「时间：…」+ 13sp「结果：…」+ 状态胶囊。表头改「时间 / 做了什么 / 结果 · 同类合并」，空状态改人话。

### 3. 守护服务存活自检

- 旧 `SelfCheck.accessibilityEnabled()` 只读 `Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES` 开关字符串；覆盖安装后系统可能保留开关却未重新绑定服务进程，此时拦截不会触发。
- 新增 `ServiceLiveness`：版本标记（对比 `BuildConfig.VERSION_NAME` 置 `rebind_pending`）、连接/断开时间戳、`noteAlive()` 在观察到服务真在跑时清标记、`needsRebind()` = 服务不在跑且（版本刚变 或 开关已开）。`GuardApp.onCreate` 调 `onAppStart()`；`GuardAccessibilityService` 暴露 `isAlive()`（进程内 `instance != null`），connected/destroyed 登记时间戳。
- `SelfCheckState` 增 `accessibilityServiceAlive` / `rebindRequired`；`MainActivity.refresh()` 的 capabilityFlags 里无障碍一项改为 `enabled && alive`，四项能力行的副标题区分「开关已开，服务已连接 / 开关已开，但服务未连接 / 开关未开」。
- 状态页新增「守护服务存活」卡：图标块 + 人话状态 + 状态胶囊 + 「去重新绑定」小键（跳 `ACTION_ACCESSIBILITY_SETTINGS`）+ 橙色覆盖安装提示行「刚覆盖安装新版，请到系统设置把安守的无障碍服务关掉再打开一次，重新绑定守护服务」。`describe()` 日志同步加「服务=在跑/未连接」。

## 做了什么

- **发版链路本轮实跑**：收工提交带 `[release]` → CI 三 job 全 success（run **https://github.com/zjh1934/phone-guard/actions/runs/52052375130**）→ 从 `v0.1.6` 递增 `v0.1.7`、打 tag、创建 Release 并上传签名 APK（2,741,925 字节）；Release 附件另含四页截图 `anshou-v0.1.7-{status,control,instructions,mine}.png`（302,410 / 169,496 / 132,222 / 251,604 字节），Actions artifact `phone-guard-v0.1.7-screenshots`（807,676 字节）。正文取 `docs/RELEASE_NOTES.md`。用户只从 Releases 页下包。
- 新增 Kotlin：`PasscodeVault.kt`、`PasscodeVaultActivity.kt`、`InstructionFeed.kt`、`ServiceLiveness.kt`；改动 `PrivilegePass.kt`、`GuardEngine.kt`、`GuardRules.kt`、`GuardAccessibilityService.kt`、`GuardApp.kt`、`SelfCheck.kt`、`MainActivity.kt`。
- 新增布局与资源：`activity_passcode_vault.xml`、状态页存活卡、我的页「口令匣」行、指令页表头/空状态文案、48 条新 string；Manifest 声明 `PasscodeVaultActivity`（`exported=false`）；`build.gradle.kts` 默认 `versionName=0.1.7`。
- 新增文档 `docs/PASSCODE_VAULT.md` 与示例 `docs/examples/passcodes-v0.1.7.txt`；`README.md`、`CODEMAP.md`、`docs/ARCHITECTURE.md`、`docs/UI_SPEC.md`、`docs/RELEASE_NOTES.md` 同步。
- 借鉴来源补入 `CODEMAP.md`：Android 官方 `AccessibilityService` 连接生命周期、`Settings.Secure` 与进程内实例区分、`ACTION_OPEN_DOCUMENT`/`contentResolver`、`SharedPreferences` + 平台 `org.json` 持久化；均为机制借鉴，未引入新依赖或素材。

## keystore 备份方式（不写口令本身）

- keystore 文件仅在沙盒外置路径 `/data/workspace/release.keystore`，口令与别名信息在沙盒外置文件 `/data/workspace/.release_signing`；二者**均未进入仓库、未回显**，且被 `.gitignore` 规则再次挡住。
- CI 侧备份即四个 Actions Secrets（`RELEASE_KEYSTORE_BASE64`、`RELEASE_KEYSTORE_PASSWORD`、`RELEASE_KEY_ALIAS`、`RELEASE_KEY_PASSWORD`）；Secret 为只写不可读，值不在任何日志、artifact 或 Release 说明里。
- 长期备份要求：由用户/总工把 keystore 文件做**离线冷备**（加密 U 盘或密码管理器附件），并把 store 口令、key 口令、别名**分开保管**、不与 keystore 放同一处；需要重建 CI 时从备份重新写入四个 Secrets 即可。密钥丢失或换 keystore 即无法覆盖安装升级（系统会视为新应用，数据不可续用）。
- 公开的证书 SHA-256 指纹见 `docs/SIGNING.md`，用于比对而不属于机密；核验方式也写在该文件。
- 指令包签名私钥仅沙盒外置 `/data/workspace/.command_private_key.pem`；回传签名密钥只存设备私有配置；口令匣数据只存设备私有 `passcode_vault`，**不进日志导出、不进回传 JSON、不进仓库**。三者均不回显。

## 已验证（本轮）

- **静态**：XML 良构、`@string`/`@dimen`/`@drawable`/`@color`/`@mipmap`/`@xml`/`R.id` 引用一致性、无未用文案与尺寸、`scripts/capture_screenshots.sh` 通过 `bash -n`、workflow YAML 可解析；示例口令文本 5 张卡的防伪编码末位校验位离线计算通过。
- **仓库纪律**：凭据与签名材料零命中、未回显；旧名、「立即锁机」等主动锁机**界面文案**、旧版状态类措辞零命中（文档里仅作为禁止项说明出现）；收工后工作区干净。
- **上游真机已验证（沿用）**：v0.1.5 四项全绿、蓝球同排、自动识别 20 项、申请解锁弹窗；v0.1.6 哥哥实测抖音已被强制拦截关闭、拦截链路真机已通，开发期默认只统计不拦规则保持，已关无障碍服务先不拦。
- **CI / 发版**：run 52052375130 三个 job 全部 success —— debug `assembleDebug` + artifact（3,071,279 字节）；release job 完成签名 Secrets 校验、keystore 还原、版本计算 `v0.1.7`、`assembleRelease`、`apksigner verify`、同签名同包名比对、tag 创建、Release 发布与 APK 资产上传（2,741,925 字节）。CI 签名 Secrets 校验、keystore 还原、`apksigner verify`、同签名同包名比对沿用不变（**覆盖安装保数据前提**，未改动签名与包名）。本轮无失败 run；新增的 `PasscodeVault` / `PasscodeVaultActivity` / `InstructionFeed` / `ServiceLiveness` 与范围化豁免、人话卡片、存活卡等代码均通过 CI 编译与打包。
- **CI 模拟器**：带 KVM 的 `emulator-screenshots` job 完成官方 `android-35;google_apis;x86_64` 镜像启动、Release APK 下载安装、MainActivity 启动、四页 `uiautomator` 切页与 `screencap`、artifact 上传（807,676 字节）与 `gh release upload` 附件挂载，四张图均带版本号且非空白小文件。这证明官方模拟器内可安装启动本版签名 APK 与四页渲染，**不等于**真机条件分支、口令匣全流程、覆盖安装保数据已验证。

## 未验证（本轮）

- **真机待验**：口令匣导入（粘贴 / 文件、重复与防伪编码不符）、一键使用按范围时长豁免、已用与过期归档保留获得原因、临过期提醒与我的页副标题、指令页同类合并与中文卡片、覆盖安装后「守护服务存活」卡与「去重新绑定」提示、**覆盖安装 v0.1.6 保数据（不卸载、不清数据）**；清单在 `docs/RELEASE_NOTES.md` 及 v0.1.7 Release 正文。
- **截图画面未由我在沙盒复核**：Release 附件与 Actions artifact 下载端点在本沙盒被出站策略 403 拒绝，只从 API 读到文件名与字节大小；同时 APK 直链也未能从沙盒下载复核字节，以 Release API 为准；第三方视角由总工在 Release 附件验收。
- **通道类**：云端口令下发、服务端下发口令验签、规则包验签回滚、真实 HTTPS 回传闭环未接入；口令防伪编码当前仅为本地校验位，不是服务端签名；指令包只支持本地文件导入。
- **已知边界**：`queryEvents` 官方事件历史窗口限制；部分定制 ROM 对后台启动 Activity 与无障碍服务保活有限制（本轮正是为此加存活自检）；`QUERY_ALL_PACKAGES` 在部分 ROM 隐私管控下影响自动识别覆盖度；`AlarmManager` 非精确重复闹钟到期时间可能漂移；Actions v4 系 Node 20 弃用告警仍在，仅告警。

## 下一步

1. 真机按 v0.1.7 Release 正文清单逐项验证，重点口令匣全流程、覆盖安装后重新绑定提示与覆盖安装保数据；总工从 Release 附件的四页截图做第三方视角验收。
2. 接云端口令下发与服务端验签，收紧指令包时间戳窗口，接服务端下发口令验签与规则包验签回滚、HTTPS 真实上报闭环。
3. 每轮收工继续以 `[release]` 提交发版，版本自动递增为 `v0.1.8` 起；用户只从 Releases 页下包。
4. 待总工放行后续轮次，推进签名体系、端侧四大能力深度接入与通道；任何结构变化同步 `CODEMAP.md`，每轮收工更新本文件。
5. **第十轮预告（本轮不做，仅记录）**：设置页改为二级页面；拦截页重做为「琳琳形象视频 + 语音」——固定层预置 + 个性化音频走听本中继 + 个性化视频下发。第十轮**先在 `docs/` 里留接口设计**，再动实现；本轮未产生任何第十轮功能代码或设计文档。
