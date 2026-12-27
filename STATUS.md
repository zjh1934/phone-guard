# STATUS · 工程状态

更新时间：2026-12-27（Asia/Shanghai）
当前阶段：**第十二轮：固定音频三条与轮换、形象视频位、CI 截图撞图核实 —— 本轮收工**
本轮交付物：**Release `v0.1.10` 已发布 —— https://github.com/zjh1934/phone-guard/releases/tag/v0.1.10 ，APK 直链 https://github.com/zjh1934/phone-guard/releases/download/v0.1.10/phone-guard-v0.1.10.apk**（`phone-guard-v0.1.10.apk`，2,771,007 字节）
上一轮收工：**v0.1.9 已发布验收通过** —— https://github.com/zjh1934/phone-guard/releases/tag/v0.1.9 ，run 52055900782 三 job 全绿，五页截图（含拦截页）挂载；第十一轮 STATUS 回填提交 `1243f22`。

## 本轮三件事落点

### 1. 拦截页预置固定音频三条 + 播放逻辑与轮换

- `InterceptMedia.FIXED_LINES` 写死三条固定台词条目：`line_01/02/03.mp3` + `intercept_line_1/2/3` + `lineId=rest-reminder-01/02/03`，与 `docs/INTERCEPT_MEDIA.md` 媒体包格式 `anshou.media.v1` 的 `fixed.lines[]` 一一对齐。
- `selectLine(context)`：每次拦截按 1→2→3→1 推进轮换，游标存设备私有 `SharedPreferences(intercept_media).line_index`，写守护日志「台词轮换：第 N 条（lineId），共 3 条」；`InterceptActivity.onCreate` 只推进一次，台词文字与音频播放共用同一条目。
- `resolveAudio(context, line)`：个性化缓存同名文件（`filesDir/media/audio/`）> 固定层预置（`assets/media/fixed/`，`AssetManager.openFd` 支持 `AssetFileDescriptor` 直接喂 `MediaPlayer`；资产被压缩时回退复制到私有缓存按路径播放）> null。`playLineAudio(context, line)` 播放完成/出错自动释放播放器，fd 用完即关；**无可用音频则静默**（不发声、不报错、不打扰），台词文字照常显示。
- **音频文件由总工稍后经仓库下发**：本轮新增 `app/src/main/assets/media/fixed/README.md` 写死四个文件名与约定，**不放二进制音频素材**；文件一进该目录即自动生效。三条台词文本本身是固定层预置、随 APK 打包。
- `audioState()` / `layerSummary()` 给出人话状态「缓存已就绪 / 固定层预置 / 暂无文件，静默」与「形象：… · 台词：第 N 条 · 音频：…」，显示在拦截页媒体层摘要并供验收核对。

### 2. 拦截页形象区接视频播放（预置视频位，无视频显示图）

- 固定层预置视频位 `assets/media/fixed/linlin_portrait.mp4`（文件稍后经仓库下发）；`fixedVideo()` 复制到 `filesDir/media/fixed/` 供 `VideoView.setVideoPath()` 播放（VideoView 不能直接读 assets），已复制且非空则复用。
- `stageVideo(context)` 选层：**个性化视频下发（`filesDir/media/video/`）> 固定层预置视频 > 固定层图**；`stageLayer()` 扩为 `personalized_video_delivery` / `fixed_video` / `fixed` 三段。
- `InterceptActivity.bindMediaLayers(line, stage)`：有视频则隐藏图、`VideoView` 循环播放并按层显示提示（`intercept_stage_video` / `intercept_stage_fixed_video`）；`setOnErrorListener` 与启动 `runCatching` 失败均回退到固定层图 + 写守护日志。无视频显示 `ic_linlin_placeholder` 图与「视频素材待下发」提示。`onDestroy` 释放播放器与 `stopPlayback()`。

### 3. 核实 v0.1.9 五页截图 + force-stop 后重截

- 沙盒侧核实：从 Release API 读到 v0.1.9 五张 PNG 的名称与字节数，`intercept`（191,503）与 `mine`（251,513）不再同为 250,279 字节；**下载端点（browser_download_url 与 API asset 端点）在本沙盒均被出站策略 403 拒绝**，画面哈希无法由沙盒直接复核，故把核实放到 CI runner 上做。
- CI 新增 `Verify v0.1.9 five-page screenshots are distinct` 步骤：`gh release download v0.1.9` 取五张附件 → 逐张 `sha256sum` → 断言 `intercept != mine`，并把两串哈希写成 `::notice::` 供 API 查询；撞图即让截图 job 失败。
- `scripts/capture_screenshots.sh`：截拦截页前 `am force-stop` 清 task，**截完再 force-stop 重截一次**（两次覆盖同一文件），落实「force-stop 后重截」；末尾新增五图完整性自检：五张均非空、逐张打印 sha256、断言本版 `intercept` 与 `mine` 哈希不同，相同即 `exit 1`，不把重复画面挂到 Release 附件。

## 做了什么

- **发版链路本轮实跑**：收工提交带 `[release]` → CI 三 job 全 success（run **https://github.com/zjh1934/phone-guard/actions/runs/52057899028**）→ 从 `v0.1.9` 递增 `v0.1.10`、打 tag、创建 Release 并上传签名 APK（2,771,007 字节）；Release 附件另含五页截图 `anshou-v0.1.10-{status,control,instructions,mine,intercept}.png`（301,241 / 168,637 / 130,606 / 250,061 / 61,431 字节），Actions artifact `phone-guard-v0.1.10-screenshots`（851,047 字节）。正文取 `docs/RELEASE_NOTES.md`。用户只从 Releases 页下包。
- 重写 `InterceptMedia.kt`（三条清单、轮换、按条目音频解析、固定视频位、选层、播放、摘要）；重写 `InterceptActivity.kt`（一次轮换 + 视频位绑定与回退）；新增 `app/src/main/assets/media/fixed/README.md`。
- `strings.xml` 用三条 `intercept_line_1/2/3` 取代旧 `intercept_linlin_line`，新增 `intercept_stage_fixed_video`，改 `intercept_stage_hint`；`activity_intercept.xml` 默认台词与注释同步；`build.gradle.kts` 默认 `versionName=0.1.10`。
- CI：workflow 加 v0.1.9 撞图核实步骤；截图脚本加 force-stop 重截与五图哈希自检。
- 文档：`docs/INTERCEPT_MEDIA.md`、`docs/RELEASE_NOTES.md`、`README.md`、`CODEMAP.md`、`docs/ARCHITECTURE.md`、`docs/UI_SPEC.md` 与本文件同步。
- 借鉴来源补入 `CODEMAP.md`：Android 官方 `AssetManager.list/openFd/open` 与 `AssetFileDescriptor`、`MediaPlayer.setDataSource(FileDescriptor, offset, length)`、`VideoView.setOnErrorListener`、GitHub CLI `gh release download` 与 `sha256sum`；均为平台/工具现有 API，未引入新依赖或素材。

## keystore 备份方式（不写口令本身）

- keystore 文件仅在沙盒外置路径 `/data/workspace/release.keystore`，口令与别名信息在沙盒外置文件 `/data/workspace/.release_signing`；二者**均未进入仓库、未回显**，且被 `.gitignore` 规则再次挡住。
- CI 侧备份即四个 Actions Secrets（`RELEASE_KEYSTORE_BASE64`、`RELEASE_KEYSTORE_PASSWORD`、`RELEASE_KEY_ALIAS`、`RELEASE_KEY_PASSWORD`）；Secret 为只写不可读，值不在任何日志、artifact 或 Release 说明里。
- 长期备份要求：由用户/总工把 keystore 文件做**离线冷备**（加密 U 盘或密码管理器附件），并把 store 口令、key 口令、别名**分开保管**、不与 keystore 放同一处；需要重建 CI 时从备份重新写入四个 Secrets 即可。密钥丢失或换 keystore 即无法覆盖安装升级（系统会视为新应用，数据不可续用）。
- 公开的证书 SHA-256 指纹见 `docs/SIGNING.md`，用于比对而不属于机密；核验方式也写在该文件。
- 指令包签名私钥仅沙盒外置 `/data/workspace/.command_private_key.pem`；回传签名密钥只存设备私有配置；口令设备 salt 只存 `SharedPreferences(privilege_pass)`；口令匣数据只存 `passcode_vault`；媒体缓存只存 `filesDir/media/`。以上均不回显、不进仓库、不进日志导出与回传 JSON。

## 已验证（本轮）

- **静态**：XML 良构、`@string`/`@dimen`/`@drawable`/`@color`/`@mipmap`/`@xml`/`R.id` 引用一致性、无未用文案与尺寸、`capture_screenshots.sh` 通过 `bash -n`、workflow YAML 可解析；旧 `intercept_linlin_line` 引用、旧 `playLineAudio(context)` / `dialogueText(context)` / `cachedAudio()` 单参调用全仓零命中。
- **仓库纪律**：凭据与签名材料零命中、未回显；旧名、「立即锁机」等主动锁机**界面文案**、旧版状态类措辞零命中（文档里仅作为禁止项说明出现）；界面文案无「占位 / 结构占位 / 规划态」字样。收工后工作区干净。
- **v0.1.9 五页截图撞图核实（已落地，CI 全量 sha256）**：workflow 的 `Verify v0.1.9 five-page screenshots are distinct` 步骤 success，下载五张附件逐张 `sha256sum` 并断言通过；check-run notice 记录 `intercept=08bb66bf…dc577a`、`mine=0717b3f5…43378`，**两者哈希不同，确认不撞图**。沙盒侧另从 Release API 读到 v0.1.9 五张名称与字节数（`intercept` 191,503 / `mine` 251,513，不再同为 250,279 字节），与 CI 结论一致。
- **上游真机已验证（沿用）**：v0.1.7 / v0.1.8 / v0.1.9 已发版验收通过；v0.1.5 四项全绿、蓝球同排、自动识别 20 项、申请解锁弹窗；v0.1.6 哥哥实测抖音已被强制拦截关闭、拦截链路真机已通，开发期默认只统计不拦规则保持，已关无障碍服务先不拦。
- **CI / 发版**：run 52057899028 三个 job 全部 success —— debug `assembleDebug` + artifact（3,095,806 字节）；release job 完成签名 Secrets 校验、keystore 还原、版本计算 `v0.1.10`、`assembleRelease`、`apksigner verify`、同签名同包名比对（notice `package base=[com.zjh1934.phoneguard] next=[com.zjh1934.phoneguard]`）、tag 创建、Release 发布与 APK 资产上传（2,771,007 字节）。**重写后的 `InterceptMedia.kt` / `InterceptActivity.kt` 与三条台词、固定视频位全部通过 CI 编译与打包**；签名与包名未动，覆盖安装保数据前提不变。本轮无失败 run。
- **CI 模拟器与截图自检**：带 KVM 的 `emulator-screenshots` job 完成 v0.1.9 撞图核实、官方 `android-35;google_apis;x86_64` 镜像启动、Release APK 下载安装、MainActivity 启动、四页 `uiautomator` 切页与 `screencap`、**`am force-stop` 后重截拦截页一次**、脚本末尾五图哈希自检（均非空、`intercept != mine`）、artifact 上传（851,047 字节）与 `gh release upload` 附件挂载，五张图均带版本号。这证明官方模拟器内可安装启动本版签名 APK、四页渲染与拦截页拉起链路，**不等于**真机条件分支、三条台词轮换观感、音频/视频文件下发后行为与覆盖安装保数据已验证。

## 未验证（本轮）

- **真机待验**：三条台词轮换显示与静默、音频文件下发后按条播放与缓存同名优先、固定层形象视频播放与失败回退、媒体层人话摘要、**覆盖安装 v0.1.9 保数据（不卸载、不清数据）**；清单在 `docs/RELEASE_NOTES.md` 及 v0.1.10 Release 正文。
- **截图画面未由我在沙盒复核**：Release 附件与 Actions artifact 下载端点在本沙盒被出站策略 403 拒绝（`browser_download_url` 与 API asset 端点均 403），只从 API 读到文件名与字节大小；同时 APK 直链也未能从沙盒下载复核字节，以 Release API 为准；第三方视角由总工在 Release 附件验收。撞图核实已由 CI runner 的 sha256 比对完成（结论见「已验证」），但**本版 `anshou-v0.1.10-intercept.png` 仅 61,431 字节，比 v0.1.9 的 191,503 明显更小**（与 `mine` 250,061 哈希不同、自检通过）；可能是固定层图 + 短台词的简单画面压缩率更高，也可能是 force-stop 重截后停在了不同状态，画面内容仍建议总工看一眼确认形象区与三按键完整。
- **媒体与通道类**：三条固定音频与形象视频的二进制文件（总工稍后经仓库下发）、听本中继网络闭环、manifest RSA 验签与回滚、个性化台词覆盖、服务端签发验签、云端口令下发、规则包验签回滚、真实 HTTPS 回传闭环均未接入；`verifyServerIssued()` 与 `MediaDelivery.status()` 只返回人话状态；媒体包 `signature` 本轮不校验。
- **审查岗其余项**：28 项里第十一轮只修 5 项高优先级，本轮未继续修其余 23 项；未做的不写成已实现。
- **已知边界**：`queryEvents` 官方事件历史窗口限制；部分定制 ROM 对后台启动 Activity 与无障碍服务保活有限制；`QUERY_ALL_PACKAGES` 在部分 ROM 隐私管控下影响自动识别覆盖度；`SCHEDULE_EXACT_ALARM` 在用户撤销精确闹钟权限时退回固定窗口；Actions v4 系 Node 20 弃用告警仍在，仅告警。

## 下一步

1. 真机按 v0.1.10 Release 正文清单逐项验证，重点三条台词轮换与静默、形象区无视频显示图、覆盖安装保数据；总工从 Release 附件的五页截图做第三方视角验收。
2. 总工把三条固定音频与形象视频经仓库下发到 `app/src/main/assets/media/fixed/`，下轮发版即可验证播放与视频覆盖（本轮播放逻辑已先接通）。
3. 按测试审查岗剩余 23 项继续分级修复，优先级由总工定；每轮收工继续以 `[release]` 提交发版，版本自动递增为 `v0.1.11` 起；用户只从 Releases 页下包。
4. 接听本中继下发、`anshou.media.v1` manifest 验签与失败回滚、个性化台词覆盖；接服务端签发验签与云端口令下发、规则包验签回滚、HTTPS 真实上报闭环。
5. 任何结构变化同步 `CODEMAP.md`，每轮收工更新本文件。
