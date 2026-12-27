# 安守 发版说明

本文件是 CI 自动发布 Release 的说明正文；版本号由 CI 从 `v0.1.0` 起按补丁位递增，与 Release tag 对齐。

## 本版变化（v0.1.11）—— 热更新底层完善

- **三类包统一热更新**：新增 `HotUpdate.kt`，规则包 `anshou.rules.v1` / 媒体包 `anshou.media.v1` / 台词包 `anshou.dialogue.v1` 共用一条 **下载 → 验签 → 解压 → 切换 → 失败回滚** 流水线。manifest 版本号单调（只接受高于当前 `activeVersion` 的包）、`package_sha256` 包体核对、`files[]` 逐文件 sha256 与大小清单核对、`issuedAt`/`ttlHours` 有效期、`SHA256withRSA` 验签用 APK 内置公钥（与指令包同一信任根），zip 解压禁 `..`/绝对路径穿越；`active → previous`、`staging → active` 目录切换，**任一步失败或生效动作失败都删暂存、恢复 previous**，失败原因写 `error_<type>` 与守护层日志。端侧状态存设备私有 `SharedPreferences(hot_update)`，目录 `filesDir/hotupdate/<type>/{active, previous}`。
- **台词音频六条、形象图/视频走媒体包热更新**：固定台词从三条扩为**六条**（`intercept_line_1..6`、`line_01..06.mp3`、`rest-reminder-01..06`），轮换 1→6→1；媒体包 `filesDir/hotupdate/media/active/` 同名覆盖六条音频、`linlin_portrait.png/.jpg` 形象图与 `linlin_portrait.mp4` 形象视频，**不发版也能换**。台词包 `dialogue.json` 覆盖六条文字（不足六条回落固定层）。优先级：媒体包 > 个性化缓存 > 固定层预置 > 静默/图；无视频显示固定层图、无音频静默。
- **管控名单 / 阈值 / 模式走规则包热更新**：`rules.json` 字段白名单（`mode`、`daily_limit_minutes`、`focus_*`、`intercept_enabled`、`entertainment_replace/add/remove`、`exclude_packages`）写入 `GuardRules` / `EntertainmentApps` / `InstalledAppCatalog.applyExclusionList()`；缺失或越界字段沿用本地值，不因脏数据清空规则；应用后 `source` 记为 `rules-pack-v<version>`。内置表与自动识别结果仍是默认管控基线。
- **我的页新增「热更新检查」与版本清单**：「规则包版本」与「热更新检查」二级页显示三类包版本号、文件数与上次失败原因；点「检查并更新」在后台线程依次跑三类包，结果回主线程显示。地址未下发时给人话「通道地址未下发，暂不能热更新（本地版本不变）」，不联网、版本不变。
- **文档**：新增 `docs/HOT_UPDATE.md` 写清三类包格式、版本号、清单、规范化签名串、下发端点（`{base}/hotupdate/manifest/{type}` 与 `{base}/hotupdate/package/{sha256}`）、流水线与回滚、验收清单；`docs/INTERCEPT_MEDIA.md` 对齐六条与热更新；`docs/COMMAND_PACKET.md`、`docs/ARCHITECTURE.md`、`CODEMAP.md`、`STATUS.md` 同步。
- **沿用**：设置二级页、五页截图（状态/管控/指令/我的/拦截共五张带版本号 PNG）、force-stop 重截与五图哈希自检、琳琳形象区 + 台词 + 三按键、口令匣与 HMAC 强校验、指令页人话卡片、守护服务存活自检、拦截规则层、名单图标与搜索、自动识别排除通道、异步回传导出、固定 00:05 闹钟、UI-SPEC、签名指令包导入、抽查截图、三层本地日志、同签名同包名覆盖安装前提；中文名「安守」与包名不变。

## 真机验证清单（安装本 APK 后逐项确认）

1. 从本 Release 的 Assets 下载 `phone-guard-v0.1.11.apk`；**覆盖安装 v0.1.10，不卸载、不清数据**，确认补充调整名单、日志、口令匣数据、豁免状态、媒体缓存、轮换游标与 `filesDir/hotupdate/` 下的 active/previous 版本号等本地数据保留。
2. 「我的 → 规则包版本」与「我的 → 热更新检查」显示三类包版本号、文件数与上次失败原因；地址未配置时点「检查并更新」给「通道地址未下发，暂不能热更新（本地版本不变）」，界面不卡顿。
3. 连触发六次拦截（或「我的 → 测试拦截」）：台词文字依次显示六条人话，媒体层摘要依次写「台词：第 1…6 条 · 音频：暂无文件，静默」；形象区显示固定层图，全程静默、无报错。
4. 通道地址下发后，依次下发 `version=1` 的台词包（六句）、媒体包（六条 mp3 + png/mp4）、规则包（阈值/模式/名单）：拦截页文字/音频与形象视频、管控页阈值与名单同步变化，无需发版；再发 `version=2` 正常包应生效。
5. 故意改坏包内文件 sha256、把 `version` 改回 1、替换签名字节或写坏 `rules.json`：三类包都应被拒或生效失败后自动回滚，`active` 版本与界面不变，守护日志写失败原因；手动 `HotUpdate.rollback()` 可恢复上一版效果。
6. 用 `apksigner verify --print-certs` 比对 v0.1.10 与 v0.1.11 证书 SHA-256 与 `docs/SIGNING.md` 一致（同签名同包名前提）。
7. 本 Release 附件与 Actions artifact 中的五张带版本号页面截图供第三方视角验收；CI 日志里有五张图 sha256 与 v0.1.9 撞图核实结论。

> 服务端三个端点（通道地址待总工下发）、可导入的已签发示例 zip（签名私钥不进仓库）、自动定时拉取、听本中继网络闭环、服务端签发口令验签、真实 HTTPS 回传闭环尚未接入；端侧流水线已完整落地，地址缺失不降级为不验签通过。本 APK 的用户界面只做查看与申请。测试审查岗其余 23 项问题留待后续轮次。
