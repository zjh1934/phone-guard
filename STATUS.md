# STATUS · 工程状态

更新时间：2026-12-27（Asia/Shanghai）
当前阶段：**第十轮：设置二级页 + 拦截页重构骨架 + 媒体三层与台词音频 —— 本轮收工**
本轮交付物：**Release `v0.1.8` 已发布 —— https://github.com/zjh1934/phone-guard/releases/tag/v0.1.8 ，APK 直链 https://github.com/zjh1934/phone-guard/releases/download/v0.1.8/phone-guard-v0.1.8.apk**（`phone-guard-v0.1.8.apk`，2,757,421 字节）

## 本轮三件事落点

### 1. 设置页改二级页面

- 新增 `SettingsDetailActivity.kt` + `activity_settings_detail.xml`：「我的」页每项通过 `MainActivity.openSetting(key)` 带 `EXTRA_KEY` 进入本页的独立实例，顶部左上圆形返回箭头（`detailBack` → `finish()`），**不再用底部弹出卡片**。
- 十项 key：`channel` / `rule` / `log` / `passcode` / `screenshot` / `report` / `command` / `channel_config` / `test_intercept` / `about`；口令匣 `mineRowVault` 本身已是带返回的独立二级页，直接进 `PasscodeVaultActivity`。
- 页内形态按 `Kind` 分发：信息类（通道状态 / 规则包版本 / 关于）直接在白卡写人话说明；输入类（特权口令 / 回传地址）在 `detailExtra` 内嵌 `EditText` + 小键保存，已有地址/密钥不回显；操作类（日志导出 / 回传导出 / 导入指令包 / 守护抽查 / 测试拦截）点小键执行并在 `detailResult` 就地给人话结果。24dp 白卡、36dp 图标块、状态胶囊、17/15/13sp 与既有行同构。
- 原来挂在 `MainActivity` 的 `exportLogs()` / `importCommandPacket()` / `onActivityResult()` / `showChannelConfigDialog()` 已迁入二级页；`showPasscodeDialog()`（长按菜单仍用）、`showInfoSheet()`（申请解锁 / 查看今日守护仍用）、`makeBottomSheet()` 保留在 `MainActivity`，**与「我的」页各项解耦**。

### 2. 拦截页重构骨架与三层媒体

- `activity_intercept.xml` 重写：全屏 `interceptStage`（`weight=1`，24dp 白卡底）含 `interceptPortrait` 固定层预置矢量 / `interceptVideo` 个性化视频位（`VideoView`） / `interceptStageHint` 人话提示；下方台词文字区（`interceptLine` 预置一句人话 + 被拦应用 / 拦截原因 / 剩余时长 / `interceptMediaState` 媒体层摘要）；底部三枚小键「申请解锁 / 打开口令匣 / 知道了」，非全宽大按钮。
- 新增 `ic_linlin_placeholder.xml`：蓝白配色圆形底 + 简化人像轮廓 + 心形小标（与安守 Logo 呼应），**固定层预置占位图**，正式素材下轮下发。
- `InterceptMedia.kt`：三层标识 `fixed` / `personalized_audio_cache` / `personalized_video_delivery`；目录 `filesDir/media/audio/`、`filesDir/media/video/`；`cachedAudio()` / `deliveredVideo()` 按扩展名取第一份可用文件；`stageLayer()` 视频下发优先否则回固定层；`layerSummary()` 生成人话摘要；`dialogueText()` 本轮返回预置台词。
- `InterceptActivity.kt` 重写：`bindMediaLayers()` 有个性化视频则 `VideoView` 循环播放并隐藏占位图，播放失败自动回固定层并写守护日志；无视频保持固定层预置。三按键：申请解锁写指令层日志 + 人话提示，打开口令匣进独立页，知道了关闭；`onDestroy()` 释放播放器与 `VideoView`。
- `docs/INTERCEPT_MEDIA.md` 写清媒体包格式 `anshou.media.v1`（`schema/version/issuedAt/ttlHours/portrait/audio/video/signature` 字段，音频 `channel=tingben-relay` 走听本中继，视频独立 `keyId`）与下发接口（`GET {base}/media/manifest`、`GET {base}/media/file/{sha256}`、签名头 `X-Anshou-Signature`、校验顺序 schema/version → 有效期 → RSA 验签 → 逐文件 sha256 → 落盘 → 更新版本 → 失败回滚上一版）。`MediaDelivery`（同文件对象）留 `manifestUrl()` / `fileUrl()` / `status()` 接口，本轮**不联网闭环**。

### 3. 台词音频播放

- `InterceptMedia.playLineAudio(context)`：用官方 `MediaPlayer` 对 `cachedAudio()` 结果 `setDataSource → prepare → start`，完成/出错自动 `releasePlayer()`；拦截页 `onCreate` 调用一次。
- **无缓存音频时静默**：不播放任何声音、不弹提示、不报错，仅写一条守护层日志「无个性化音频缓存，台词静默」；播放失败同样静默并留日志，不影响拦截页查看与申请。

## 做了什么

- **发版链路本轮实跑**：收工提交带 `[release]` → CI 三 job 全 success（run **https://github.com/zjh1934/phone-guard/actions/runs/52054502139**）→ 从 `v0.1.7` 递增 `v0.1.8`、打 tag、创建 Release 并上传签名 APK（2,757,421 字节）；Release 附件另含五页截图 `anshou-v0.1.8-{status,control,instructions,mine,intercept}.png`（300,570 / 168,215 / 129,936 / 250,279 / 250,279 字节），Actions artifact `phone-guard-v0.1.8-screenshots`（1,040,313 字节）。正文取 `docs/RELEASE_NOTES.md`。用户只从 Releases 页下包。
- 新增 Kotlin：`SettingsDetailActivity.kt`、`InterceptMedia.kt`（含 `MediaDelivery` 对象）；重写 `InterceptActivity.kt`。
- 新增布局与资源：`activity_settings_detail.xml`、重写 `activity_intercept.xml`、`ic_linlin_placeholder.xml`、约 28 条新 string；删除迁移后不再使用的 `channel_config_title` 与旧拦截页文案 `intercept_body` / `intercept_passcode`。
- `MainActivity` 改我的页十行跳二级页、加 CI 预览入口 `EXTRA_CI_PREVIEW_INTERCEPT`（由 exported 主界面在应用内部拉起非导出拦截页，仅供截图），清理迁移后不用的 import 与函数；`AndroidManifest.xml` 声明 `SettingsDetailActivity`（`exported=false`）；`build.gradle.kts` 默认 `versionName=0.1.8`。
- CI：`scripts/capture_screenshots.sh` 在四页后新增第五张 `anshou-v0.1.8-intercept.png`；workflow 的 `emulator-screenshots` job 名与截图步骤注释同步（artifact 与 Release 上传通配符自动带上五张）。
- 新增文档 `docs/INTERCEPT_MEDIA.md`；`README.md`、`CODEMAP.md`、`docs/ARCHITECTURE.md`、`docs/UI_SPEC.md`、`docs/RELEASE_NOTES.md` 同步。
- 借鉴来源补入 `CODEMAP.md`：Android 官方 `MediaPlayer` / `VideoView` 播放与生命周期、`ACTION_OPEN_DOCUMENT`/`ContentResolver`（SAF）、`Activity` 返回栈与 `finish()` 二级页导航、`SharedPreferences` 与平台 `org.json`；均为机制借鉴，未引入新依赖或素材。

## keystore 备份方式（不写口令本身）

- keystore 文件仅在沙盒外置路径 `/data/workspace/release.keystore`，口令与别名信息在沙盒外置文件 `/data/workspace/.release_signing`；二者**均未进入仓库、未回显**，且被 `.gitignore` 规则再次挡住。
- CI 侧备份即四个 Actions Secrets（`RELEASE_KEYSTORE_BASE64`、`RELEASE_KEYSTORE_PASSWORD`、`RELEASE_KEY_ALIAS`、`RELEASE_KEY_PASSWORD`）；Secret 为只写不可读，值不在任何日志、artifact 或 Release 说明里。
- 长期备份要求：由用户/总工把 keystore 文件做**离线冷备**（加密 U 盘或密码管理器附件），并把 store 口令、key 口令、别名**分开保管**、不与 keystore 放同一处；需要重建 CI 时从备份重新写入四个 Secrets 即可。密钥丢失或换 keystore 即无法覆盖安装升级（系统会视为新应用，数据不可续用）。
- 公开的证书 SHA-256 指纹见 `docs/SIGNING.md`，用于比对而不属于机密；核验方式也写在该文件。
- 指令包签名私钥仅沙盒外置 `/data/workspace/.command_private_key.pem`；回传签名密钥只存设备私有配置；口令匣数据只存设备私有 `passcode_vault`；媒体缓存只存 `filesDir/media/`。以上均不回显、不进仓库、不进日志导出与回传 JSON。

## 已验证（本轮）

- **静态**：XML 良构、`@string`/`@dimen`/`@drawable`/`@color`/`@mipmap`/`@xml`/`R.id` 引用一致性、无未用文案与尺寸、`scripts/capture_screenshots.sh` 通过 `bash -n`、workflow YAML 可解析。
- **仓库纪律**：凭据与签名材料零命中、未回显；旧名、「立即锁机」等主动锁机**界面文案**、旧版状态类措辞零命中（文档里仅作为禁止项说明出现）；界面文案无「占位 / 结构占位 / 规划态」字样（代码注释与 docs 里的「占位图 / 形象位」是本轮总工写死的开发期措辞）。收工后工作区干净。
- **上游真机已验证（沿用）**：v0.1.7 已发版验收通过；v0.1.5 四项全绿、蓝球同排、自动识别 20 项、申请解锁弹窗；v0.1.6 哥哥实测抖音已被强制拦截关闭、拦截链路真机已通，开发期默认只统计不拦规则保持，已关无障碍服务先不拦。
- **CI / 发版**：run 52054502139 三个 job 全部 success —— debug `assembleDebug` + artifact（3,083,163 字节）；release job 完成签名 Secrets 校验、keystore 还原、版本计算 `v0.1.8`、`assembleRelease`、`apksigner verify`、同签名同包名比对、tag 创建、Release 发布与 APK 资产上传（2,757,421 字节）。CI 签名 Secrets 校验、keystore 还原、`apksigner verify`、同签名同包名比对沿用不变（**覆盖安装保数据前提**，未改动签名与包名）。本轮无失败 run；`SettingsDetailActivity` / `InterceptMedia` / 重写后的 `InterceptActivity` 与 `activity_intercept.xml`、媒体三层与台词音频、CI 预览入口均通过 CI 编译与打包。
- **CI 模拟器**：带 KVM 的 `emulator-screenshots` job 完成官方 `android-35;google_apis;x86_64` 镜像启动、Release APK 下载安装、MainActivity 启动、四页 `uiautomator` 切页与 `screencap`、`ci_preview_intercept` 入口截图、artifact 上传（1,040,313 字节）与 `gh release upload` 附件挂载，五张图均带版本号且非空白小文件。这证明官方模拟器内可安装启动本版签名 APK 与四页渲染，**不等于**真机条件分支、设置二级页逐项、媒体下发与台词音频已验证。

## 未验证（本轮）

- **真机待验**：十项设置二级页逐项进入/返回/输入保存/动作反馈、口令匣从拦截页打开、拦截页三按键、无音频静默与手动放音频后的播放、视频下发覆盖形象区与失败回退、**覆盖安装 v0.1.7 保数据（不卸载、不清数据）**；清单在 `docs/RELEASE_NOTES.md` 及 v0.1.8 Release 正文。
- **截图画面未由我在沙盒复核**：Release 附件与 Actions artifact 下载端点在本沙盒被出站策略 403 拒绝，只从 API 读到文件名与字节大小；同时 APK 直链也未能从沙盒下载复核字节，以 Release API 为准；第三方视角由总工在 Release 附件验收。
- **本轮截图疑点**：`anshou-v0.1.8-intercept.png` 与 `anshou-v0.1.8-mine.png` 均为 250,279 字节，疑似 `am start --ez ci_preview_intercept true` 复用了既有的「我的」页 task、未真正拉起非导出拦截页，两张可能是同一画面。只依据 Release API 的字节数无法确认画面内容，需总工在附件里复核；下一轮截图脚本先 `am force-stop` 再启动以保证预览入口生效。
- **媒体与通道类**：琳琳形象正式素材、个性化音频/视频文件、听本中继网络下发、manifest RSA 验签与回滚、个性化台词覆盖未接入；`MediaDelivery.status()` 只返回人话状态；媒体包 `signature` 字段本轮不校验。云端口令下发、服务端下发口令验签、规则包验签回滚、真实 HTTPS 回传闭环同样未接入。
- **已知边界**：`queryEvents` 官方事件历史窗口限制；部分定制 ROM 对后台启动 Activity 与无障碍服务保活有限制；`QUERY_ALL_PACKAGES` 在部分 ROM 隐私管控下影响自动识别覆盖度；`AlarmManager` 非精确重复闹钟到期时间可能漂移；Actions v4 系 Node 20 弃用告警仍在，仅告警。

## 下一步

0. **第十一轮（总工已下达，接着做）**：测试审查岗 28 项问题先修 5 项高优先级 —— 手动回传导出改异步线程、特权口令本地规则收紧（公开校验规则可被猜中 → 服务端签发预留 + 本地强校验）、状态页管控模式读真实值不写死、自动识别关键词加排除通道、每日导出闹钟不顺延；顺带加固 CI 拦截页截图入口。
1. 真机按 v0.1.8 Release 正文清单逐项验证，重点设置二级页、拦截页骨架与静默/音频播放、覆盖安装保数据；总工从 Release 附件的五页截图做第三方视角验收。
2. 下发琳琳形象正式素材与个性化音频/视频媒体包，接听本中继下发、`anshou.media.v1` manifest 验签与失败回滚、个性化台词覆盖。
3. 接云端口令下发与服务端验签，收紧指令包时间戳窗口，接服务端下发口令验签与规则包验签回滚、HTTPS 真实上报闭环。
4. 每轮收工继续以 `[release]` 提交发版，版本自动递增为 `v0.1.9` 起；用户只从 Releases 页下包。任何结构变化同步 `CODEMAP.md`，每轮收工更新本文件。
