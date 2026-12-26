# STATUS · 工程状态

更新时间：2026-12-27（Asia/Shanghai）
当前阶段：**第六轮：安守命名纠正、FluxDown 蓝球交互、相对锁业务、特权口令、首页高频化、抽查截图预留 —— 本轮收工**
本轮交付物：**Release `v0.1.4` 已发布 —— https://github.com/zjh1934/phone-guard/releases/tag/v0.1.4 ，APK 直链 https://github.com/zjh1934/phone-guard/releases/download/v0.1.4/phone-guard-v0.1.4.apk**

## 做了什么

- **发版链路本轮实跑**：收工提交带 `[release]` → CI 成功 → 从已有 `v0.*` tag 自动递增（`v0.1.3` → `v0.1.4`）、打 tag、创建 GitHub Release 并上传 `phone-guard-v0.1.4.apk`（2,647,834 字节）；成功 CI run **https://github.com/zjh1934/phone-guard/actions/runs/51984727044** （两个 job 全 success）；正文取 `docs/RELEASE_NOTES.md`。用户只从 Releases 页下包。
- **中文名纠正为『安守』**：桌面显示名（`app_name`）、关于页（`mineAboutValue` 显示「安守 v0.1.4」）、README 标题、日志导出标题与文件名、Logo 注释、文档全部同步；上一轮中文名作废；包名 `com.zjh1934.phoneguard` 与英文仓名 `phone-guard` 不变。
- **主操作蓝球照 FluxDown 交互**：`activity_main.xml` 底栏改为「白胶囊（权重 1）+ 右侧蓝色圆球」同排容器，孤立浮起的加号键删除；点按=申请解锁入口（人话说明 + 指令层日志），长按=`PopupWindow.showAsDropDown` 负 y 偏移在圆球上方「上行弹出」三项菜单（申请解锁 / 输入特权口令 / 查看今日守护）。用户界面只做查看与申请，主动锁机动作字样全仓清零。
- **相对锁业务落地**：`GuardAccessibilityService` 监听 `TYPE_WINDOW_STATE_CHANGED` 取包名 → `GuardEngine.shouldIntercept` 判定（娱乐名单 `effective()` 命中 + 不在永不拦截白名单 + 不在豁免期）→ `GLOBAL_ACTION_HOME` 回桌面 → `FLAG_ACTIVITY_NEW_TASK` 拉起 `InterceptActivity`（安守提示页：人话说明 + 被拦应用 + 剩余时长 + 申请解锁 + 特权口令）。Muse 包名前缀（`com.facebook.stella`/`com.facebook.muse`，查不到用白名单机制兜底）、安守自身、系统桌面（动态解析 `CATEGORY_HOME`）、电话、短信、系统关键窗口永不拦截；同包名 1500ms 节流；拦截事件写守护层日志。Manifest 增 `SYSTEM_ALERT_WINDOW` 用于 Android 10+ 后台拉起提示页。
- **特权口令**：`PrivilegePass` 本地规则（`PasscodeRule` 的 `format`/`validFrom`/`validUntil`/`serverSigned`/`source` 字段预留，服务端下发验签下轮接通道）；`verify()` 校验 8–16 位字母数字格式 + 末位校验位 + 有效期字段，通过=临时豁免 30 分钟（`SharedPreferences(privilege_pass).exempt_until`）并记守护日志，豁免期内不拦截。我的页「特权口令」行、长按菜单、拦截页三处均可输入；「查看今日守护」显示今日时长/当前模式/豁免剩余分钟。仓库不落任何口令明文或散列、不回显。
- **首页高频化**：状态页只留守护状态一句人话、今日娱乐时长、当前模式、申请解锁入口、四项能力行；分段筛选 chip 组与刷新提示移出首页，`MainActivity` 对应筛选逻辑删除，四项能力行全量展示。
- **抽查截图预留**：`accessibility_service_config.xml` 开放 `canTakeScreenshot`（API 30+）与 `canRetrieveWindowContent`；`GuardAccessibilityService.captureScreenshot()` 用官方 `takeScreenshot` + `ScreenshotResult` + `Bitmap.wrapHardwareBuffer` 生成 PNG 存 `filesDir/screenshots/`，成功/失败/不可用均写守护日志；我的页「守护抽查」行手动触发并给人话提示；自动抽查与回传下轮接通道。
- 借鉴来源已入 `CODEMAP.md`：开源锁机应用 Lockout（`TYPE_WINDOW_STATE_CHANGED` → 纯函数判定 → 回桌面 → BlockActivity、零轮询）、开源应用锁 AppLock（Kotlin + Compose，全屏提示页覆盖前台目标、阻断事件日志）、Touch Blocker（事件驱动包名集合判定、SharedPreferences StringSet 名单）、Android 官方 `takeScreenshot` / `ScreenshotResult` / `canTakeScreenshot` 文档；仅借鉴机制，未引入其代码、依赖或素材。`README.md`、`CODEMAP.md`、`docs/ARCHITECTURE.md`、`docs/RELEASE_NOTES.md` 同步。

## keystore 备份方式（不写口令本身）

- keystore 文件仅在沙盒外置路径 `/data/workspace/release.keystore`，口令与别名信息在沙盒外置文件 `/data/workspace/.release_signing`；二者**均未进入仓库、未回显**，且被 `.gitignore` 规则再次挡住。
- CI 侧备份即四个 Actions Secrets（`RELEASE_KEYSTORE_BASE64`、`RELEASE_KEYSTORE_PASSWORD`、`RELEASE_KEY_ALIAS`、`RELEASE_KEY_PASSWORD`）；Secret 为只写不可读，值不在任何日志、artifact 或 Release 说明里。
- 长期备份要求：由用户/总工把 keystore 文件做**离线冷备**（加密 U 盘或密码管理器附件），并把 store 口令、key 口令、别名**分开保管**、不与 keystore 放同一处；需要重建 CI 时从备份重新写入四个 Secrets 即可。密钥丢失或换 keystore 即无法覆盖安装升级（系统会视为新应用，数据不可续用）。
- 公开的证书 SHA-256 指纹见 `docs/SIGNING.md`，用于比对而不属于机密；核验方式也写在该文件。

## 验证到哪层

- **静态**：XML 良构、`@string`/`@dimen`/`@drawable`/`@color`/`@mipmap`/`@xml`/`R.id` 引用一致性、Kotlin 与 Gradle 配置逐项核对；`CODEMAP.md` 与实际结构、白名单/口令规则、借鉴来源对齐；仓库内凭据与签名材料零命中；旧版中文名及其英文转写、主动锁机动作字样、旧版状态类措辞全仓零命中；用代码渲染的 Logo 与正式图标效果图在 192/96/48px 自检小尺寸可辨认。
- **CI / 发版**：run 51984727044 两个 job 全部 success —— debug `assembleDebug` + artifact（`phone-guard-debug-apk`，2,995,653 字节）；release job 完成签名 Secrets 校验、keystore 还原、版本计算 `v0.1.4`、`assembleRelease`、`apksigner verify`、同签名同包名比对、tag 创建、Release 发布与 APK 资产上传（2,647,834 字节）。本轮无失败 run；新接入的 `takeScreenshot` / `PopupWindow` / 无障碍拦截等代码均通过 CI 编译与打包。
- **真机待验**：桌面显示名与 Logo、底栏同排蓝球点按/长按菜单、无孤立加号键与主动锁机动作字样、娱乐名单拦截与白名单永不拦截、特权口令 30 分钟豁免、首页高频布局、守护抽查截图文件与日志、覆盖安装保数据（不卸载、不清数据）；清单在 `docs/RELEASE_NOTES.md` 及 v0.1.4 Release 正文。沙盒无 Android SDK 35 / JDK 17，CI 只证明编译与打包。

## 卡在哪

- 真机验证未做（总工已首装验收前版骨架，本轮相对锁与截图依赖无障碍服务、使用情况访问与「显示在其他应用上层」三项真机授权）；「同签名同包名」是覆盖安装前提的证明，不等于真机数据保全已验证。
- Release APK 直链在本沙盒访问被出站策略拒绝（`release-assets.githubusercontent.com` 403），**未从沙盒下载 APK 复核字节**；直链取自 GitHub Release API 的 `browser_download_url`，资产大小与发布记录以 API 为准。
- 服务端下发口令验签、自动抽查回传、指令通道、规则包验签回滚尚未接入；本轮用户界面只做查看与申请，拦截由守护侧无障碍服务完成。
- 部分定制 ROM 对后台启动 Activity 与无障碍服务保活有限制，拦截时效性依赖真机白名单/电池优化设置；CI 日志正文下载端点被出站策略拒绝（沿用 check-run annotations 诊断）；Actions v4 系 Node 20 弃用告警仍在，仅告警。

## 下一步

1. 真机按 v0.1.4 Release 正文清单逐项验证，重点是相对锁拦截与白名单、特权口令豁免、抽查截图文件与覆盖安装保数据。
2. 下一轮接通道：服务端下发口令验签规则、自动抽查截图回传、指令签名与规则包验签回滚。
3. 每轮收工继续以 `[release]` 提交发版，版本自动递增为 `v0.1.5` 起；用户只从 Releases 页下包。
4. 待总工放行后续轮次，推进签名体系、端侧四大能力深度接入与通道；任何结构变化同步 `CODEMAP.md`，每轮收工更新本文件。
