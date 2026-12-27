# STATUS · 工程状态

更新时间：2026-12-27（Asia/Shanghai）
当前阶段：**第十三轮：热更新底层完善 —— 三类包统一流水线、六条台词与媒体包、规则包管名单/阈值/模式 —— 本轮收工**
本轮交付物：**Release `v0.1.11`（收工提交带 `[release]` 后由 CI 发布；Release 页、APK 直链、成功 run 与资产字节待回填）**
上一轮收工：**v0.1.10 已发布** —— https://github.com/zjh1934/phone-guard/releases/tag/v0.1.10 ，run 52057899028 三 job 全绿，五页截图（含拦截页）挂载；第十二轮 STATUS 回填提交 `b12f9a2`。

## 本轮五件事落点

### 1. 三类包统一热更新：下载→验签→解压→切换→失败回滚，版本号与清单

- 新增 `HotUpdate.kt`：`PackType` 三类（`RULES/rules/anshou.rules.v1`、`MEDIA/media/anshou.media.v1`、`DIALOGUE/dialogue/anshou.dialogue.v1`）；manifest 信封 `schema/type/version/issuedAt/ttlHours/package_sha256/files[]/payload/signature/key_id`。
- **下载**：`checkAndApply()` GET `{base}/hotupdate/manifest/{type}`（带 HMAC `X-Anshou-Signature` 与 `X-Anshou-Schema: anshou.hotupdate.v1`）→ 验签 → `version <= activeVersion` 跳过 → GET `{base}/hotupdate/package/{sha256}` → 核 `package_sha256`。地址来自「我的 → 回传地址」，空或非 https 不联网、版本不变。
- **验签**：包内 `manifest.json` 的 `canonical()` 规范化串（schema|type|version|issuedAt|ttlHours|package_sha256|files 按名排序|payload 键排序|key_id），`SHA256withRSA` 用 APK 内置公钥 `assets/anshou_public_key.pem`（与指令包同一信任根），另核 `issuedAt`/`ttlHours` 有效期与版本单调；失败即丢弃，绝不把未验签包切到 active。
- **解压**：`ZipInputStream` 写 `staging-<version>/`，禁 `..` / 绝对路径 / 目录穿越；`files[]` 逐文件核 sha256 与 size。
- **切换**：`active → previous`、`staging → active` 目录重命名；写 `SharedPreferences(hot_update)` 的 `version_<type>` / `prev_version_<type>`；随后 `applyEffects()` 生效。
- **失败回滚**：任一步抛错 → 删 staging、必要时 previous 恢复 active、写 `error_<type>` 与守护层日志；**生效动作失败也调 `rollback()`** 换回 previous 并重新应用上一版效果。`rollback()` 可手动调用；`applyLocalZip()` 为离线导入验收入口。`HotUpdate.status()` 给三类包版本号、文件数与上次失败原因的人话清单。

### 2. 台词音频六条、形象图/视频走媒体包热更新

- `InterceptMedia.FIXED_LINES` 从三条扩为**六条**（`line_01..06.mp3` + `intercept_line_1..6` + `rest-reminder-01..06`），`selectLine()` 轮换 1→6→1，`InterceptActivity.onCreate` 只推进一次，台词文字与音频共用同一条目。
- `HotUpdate.activeMediaFile(context, name)` 读 `filesDir/hotupdate/media/active/`；`resolveAudio()` = 媒体包同名 > 个性化缓存同名 > 固定层 assets > 静默；台词文字 `HotUpdate.activeDialogueTexts()`（台词包 `dialogue.json` 六句，缺条目回落固定层）。
- 形象区 `stageVideo()` = 媒体包 `linlin_portrait.mp4` > 个性化下发 > 固定层预置视频 > 固定层图；`hotPortraitImage()` 取媒体包 `linlin_portrait.png/.jpg` 用 `BitmapFactory.decodeFile` 覆盖 `ic_linlin_placeholder`；视频出错回退到图并写守护日志。**不发版即可换六条音频、形象图与视频**；无视频显示图、无音频静默。

### 3. 管控名单、阈值、模式走规则包热更新

- `applyRules()` 读 active 的 `rules.json`，字段白名单与范围：`mode`（DAILY/FOCUS）、`daily_limit_minutes`（1–1440）、`focus_start_hour`/`focus_end_hour`（0–23）、`intercept_enabled`、`entertainment_replace/add/remove`、`exclude_packages`；写入 `GuardRules.save()`（source `rules-pack-v<version>`）、`EntertainmentApps.save()`（补充调整名单）与 `InstalledAppCatalog.applyExclusionList()`（排除通道）。缺失或越界字段沿用本地值，不因脏数据清空规则；内置表与自动识别结果仍是默认管控基线。

### 4. docs 写清包格式与下发接口

- 新增 `docs/HOT_UPDATE.md`：三类包格式、版本号单调、`files[]` 清单、规范化签名串、两个 GET 端点与签名头、五步流水线与失败回滚、生效动作、状态页与验收清单；`docs/INTERCEPT_MEDIA.md` 对齐六条与媒体包同名覆盖；`docs/COMMAND_PACKET.md` 加两套格式共用信任根但互不混用的交叉说明；`docs/ARCHITECTURE.md` 加统一热更新条目并改风险边界；`CODEMAP.md`、`README.md`、`docs/UI_SPEC.md`、`docs/RELEASE_NOTES.md` 与本文件同步。

### 5. 我的页热更新检查与 CI 截图

- 我的页新增第十二行「热更新检查」，`SettingsDetailActivity` 加 `KEY_HOT_UPDATE` / `Kind.ACTION_HOT_UPDATE`；点「检查并更新」在后台 `Thread` 跑 `HotUpdate.checkAll()`（三类包依次），`runOnUiThread` 回填结果并带 `isFinishing/isDestroyed` 守卫；「规则包版本」页拼接 `HotUpdate.status()` 显示版本号与文件清单。
- CI 截图链路沿用：v0.1.9 五页撞图核实、`force-stop` 后重截拦截页、五图 sha256 自检（非空、`intercept != mine`）、artifact 与 Release 附件挂载。本版截图 run 与资产字节待回填。

## 做了什么

- 新增 `HotUpdate.kt`（约 490 行手写）；改 `InterceptMedia.kt`（六条清单、媒体包/台词包优先、形象图）、`InterceptActivity.kt`（媒体包视频层提示与形象图覆盖）、`SettingsDetailActivity.kt`、`MainActivity.kt`（行表）、`page_mine.xml`（新行）、`strings.xml`（六条台词 + 热更新文案）、`app/build.gradle.kts` 默认 `versionName=0.1.11`。
- 文档：`docs/HOT_UPDATE.md`（新）、`docs/INTERCEPT_MEDIA.md`（重写）、`docs/COMMAND_PACKET.md`、`docs/ARCHITECTURE.md`、`docs/UI_SPEC.md`、`docs/RELEASE_NOTES.md`、`README.md`、`CODEMAP.md`、`STATUS.md`。
- 借鉴来源补入 `CODEMAP.md`：JDK `ZipInputStream`/`ZipEntry`、`MessageDigest("SHA-256")`、`Signature("SHA256withRSA")` + `KeyFactory`/`X509EncodedKeySpec`、Android 官方 `HttpURLConnection`、`BitmapFactory.decodeFile`、平台自带 `org.json`；均为平台/JDK 现有 API，未引入新依赖或素材。

## keystore 备份方式（不写口令本身）

- keystore 文件仅在沙盒外置路径 `/data/workspace/release.keystore`，口令与别名信息在沙盒外置文件 `/data/workspace/.release_signing`；二者**均未进入仓库、未回显**，且被 `.gitignore` 规则再次挡住。
- CI 侧备份即四个 Actions Secrets（`RELEASE_KEYSTORE_BASE64`、`RELEASE_KEYSTORE_PASSWORD`、`RELEASE_KEY_ALIAS`、`RELEASE_KEY_PASSWORD`）；Secret 为只写不可读，值不在任何日志、artifact 或 Release 说明里。
- 长期备份要求：由用户/总工把 keystore 文件做**离线冷备**（加密 U 盘或密码管理器附件），并把 store 口令、key 口令、别名**分开保管**、不与 keystore 放同一处；需要重建 CI 时从备份重新写入四个 Secrets 即可。密钥丢失或换 keystore 即无法覆盖安装升级（系统会视为新应用，数据不可续用）。
- 公开的证书 SHA-256 指纹见 `docs/SIGNING.md`，用于比对而不属于机密；核验方式也写在该文件。
- 指令包/热更新包的签名私钥仅沙盒外置 `/data/workspace/.command_private_key.pem`（APK 内置的是**验签公钥**）；回传与热更新 HMAC 密钥只存设备私有配置；口令设备 salt 只存 `SharedPreferences(privilege_pass)`；口令匣数据只存 `passcode_vault`；媒体缓存、固定视频复制件与 `filesDir/hotupdate/` 的 active/previous 只存应用私有目录。以上均不回显、不进仓库、不进日志导出与回传 JSON。

## 已验证（本轮）

- **静态**：XML 良构、`@string`/`@dimen`/`@drawable`/`@color`/`@mipmap`/`@xml`/`R.id` 引用一致性、无未用文案与尺寸、`capture_screenshots.sh` 通过 `bash -n`、workflow YAML 可解析；三条台词旧文案引用、旧 `FIXED_LINES` 三元素清单零命中。
- **仓库纪律**：凭据与签名材料零命中、未回显；旧名、「立即锁机」等主动锁机**界面文案**、旧版状态类措辞零命中（文档里仅作为禁止项说明出现）；界面文案无「占位 / 结构占位 / 规划态」字样。收工后工作区干净。
- **上游真机已验证（沿用）**：v0.1.7 / v0.1.8 / v0.1.9 已发版验收通过；v0.1.10 已发布；v0.1.5 四项全绿、蓝球同排、自动识别 20 项、申请解锁弹窗；v0.1.6 哥哥实测抖音已被强制拦截关闭、拦截链路真机已通，开发期默认只统计不拦规则保持，已关无障碍服务先不拦。
- **CI / 发版 / 模拟器**：收工提交带 `[release]` → CI 三 job、从 `v0.1.10` 递增 `v0.1.11`、打 tag、创建 Release 并上传签名 APK；KVM + 官方 `android-35;google_apis;x86_64` 模拟器装本版 APK 启动、四页切页与拦截页共五张截图（force-stop 重截 + 哈希自检）、artifact 与 Release 附件挂载。run 号、资产字节与直链待回填。

## 未验证（本轮）

- **真机待验**：六条台词轮换显示与静默、媒体包音频/形象图/视频同名覆盖、台词包六句覆盖、规则包阈值/模式/名单生效与越界字段沿用、**失败回滚与显式 rollback**、三类包版本号与清单在二级页显示、**覆盖安装 v0.1.10 保数据（不卸载、不清数据，含 `filesDir/hotupdate/`）**；清单在 `docs/RELEASE_NOTES.md` 及 v0.1.11 Release 正文。
- **截图画面未由我在沙盒复核**：Release 附件与 Actions artifact 下载端点在本沙盒被出站策略 403 拒绝（`browser_download_url` 与 API asset 端点均 403），只从 API 读到文件名与字节大小；同时 APK 直链也未能从沙盒下载复核字节，以 Release API 为准；第三方视角由总工在 Release 附件验收。撞图核实由 CI runner 的 sha256 比对完成，结论回填后仍建议总工看一眼拦截页画面。
- **媒体与通道类**：服务端三个热更新端点（通道地址待总工下发）、可导入的已签发示例 zip（签名私钥不进仓库）、自动定时拉取、听本中继网络闭环、个性化台词覆盖、服务端签发验签与云端口令下发、真实 HTTPS 回传闭环均未接入；端侧流水线已完整落地，地址缺失不降级为不验签通过；三类包各自独立回滚，不构成跨包事务。
- **审查岗其余项**：28 项里第十一轮只修 5 项高优先级，本轮未继续修其余 23 项；未做的不写成已实现。
- **已知边界**：`queryEvents` 官方事件历史窗口限制；部分定制 ROM 对后台启动 Activity 与无障碍服务保活有限制；`QUERY_ALL_PACKAGES` 在部分 ROM 隐私管控下影响自动识别覆盖度；`SCHEDULE_EXACT_ALARM` 在用户撤销精确闹钟权限时退回固定窗口；Actions v4 系 Node 20 弃用告警仍在，仅告警。

## 下一步

1. 真机按 v0.1.11 Release 正文清单逐项验证，重点六条台词轮换、媒体包/台词包/规则包热更新、失败回滚与覆盖安装保数据；总工从 Release 附件的五页截图做第三方视角验收。
2. 总工下发通道地址与已签发示例包后，验收 `{base}/hotupdate/manifest/{type}` 与 `{base}/hotupdate/package/{sha256}` 真实下发闭环；可把自动定时拉取接到既有固定 00:05 闹钟或 ntfy 唤醒链路。
3. 按测试审查岗剩余 23 项继续分级修复，优先级由总工定；每轮收工继续以 `[release]` 提交发版，版本自动递增为 `v0.1.12` 起；用户只从 Releases 页下包。
4. 接听本中继个性化音频下发、服务端签发验签与云端口令下发、HTTPS 真实上报闭环。
5. 任何结构变化同步 `CODEMAP.md`，每轮收工更新本文件。
