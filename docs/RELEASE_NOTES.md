# 安守 发版说明

本文件是 CI 自动发布 Release 的说明正文；版本号由 CI 从 `v0.1.0` 起按补丁位递增，与 Release tag 对齐。

## 本版变化（v0.1.14）—— 热更新底层借鉴成熟开源方案重写 + CI 截图链路修复

- **不手搓：借鉴成熟开源方案重写热更新底层**（`HotUpdate.kt`）：
  - **The Update Framework（TUF，CNCF 规范）**：签名元数据、`version` 单调防回滚攻击、`issuedAt+ttlHours` 防冻结/快进攻击、`files[]` 的 sha256+size 对应 targets 元数据的 HASHES/LENGTH、`key_id` 对应 KEYID、信任根内置公钥不依赖外部 PKI；签名串由 v0.1.11 的 `|` 分隔串改为 **Canonical JSON**（键排序、无空白、拒绝浮点，与 python-tuf `CanonicalJSONSerializer` 同口径）。
  - **Chromium Component Updater / ComponentUnpacker / CRX3（BSD-3）**：`Unzip → Verify → Install → Finish` 状态机，任一步失败跳过后续直接 Finish，`StageError` 错误码分类；签名容器与 zip 归档、验签覆盖归档内容的思路简化为 manifest 内置签名 + 包体 sha256 + 逐文件清单。
  - **Omaha protocol_3.1**：Update Check → Download → Ping-back 三段式会话，hash/size 不符算下载错误，守护日志写 `ping-back errorcat=<阶段码>`。
  - **OkHttp 4.12.0 / Okio 3.6.0（square，Apache-2.0，本工程唯一新增第三方依赖）**：替代手写 `HttpURLConnection`，负责 HTTPS 下载、超时/连接池、禁重定向（避免签名头转发到第三方域）、流式解压 I/O 与 `HashingSource.sha256` 摘要计算。
  - **androidx.core.util.AtomicFile（AndroidX/AOSP，Apache-2.0）**：版本状态 `filesDir/hotupdate/state.json` 整份 JSON 原子提交（`startWrite/finishWrite/failWrite`），替代手写多键半提交；首次运行从 v0.1.11 的 `SharedPreferences(hot_update)` 迁移一次，**覆盖安装保数据**。
  - **Snyk「Zip Slip」披露与修复**：解压逐条目用 `canonicalPath.startsWith(destRoot)` 校验落点，叠加显式 `..`/绝对路径拒绝，Android 14 的 ZipInputStream 内置检测之外再兜底。
  - 来源、许可与各层落点全文见 `docs/HOT_UPDATE.md` §0 与 `CODEMAP.md` 依赖表；只借鉴规范与成熟库能力，未引入上述项目源码或素材。
- **三类包统一热更新不变**：规则包 `anshou.rules.v1` / 媒体包 `anshou.media.v1` / 台词包 `anshou.dialogue.v1` 共用 **下载 → 验签 → 解压 → 切换 → 失败回滚** 流水线；版本号单调、`package_sha256` 包体核对、`files[]` 逐文件 sha256 与大小清单、`SHA256withRSA` 验签用 APK 内置公钥（与指令包同一信任根）、`active → previous` / `staging → active` 目录切换，任一步或生效动作失败都删暂存并恢复 previous，失败原因写 `state.json.error` 与守护层日志。
- **台词音频六条、形象图/视频走媒体包热更新**：六条固定台词（`intercept_line_1..6`、`line_01..06.mp3`、`rest-reminder-01..06`）轮换 1→6→1；媒体包 `filesDir/hotupdate/media/active/` 同名覆盖六条音频、`linlin_portrait.png/.jpg` 形象图与 `linlin_portrait.mp4` 形象视频，**不发版也能换**；台词包 `dialogue.json` 覆盖六条文字。优先级：媒体包 > 个性化缓存 > 固定层预置 > 静默/图。
- **管控名单 / 阈值 / 模式走规则包热更新**：`rules.json` 字段白名单写入 `GuardRules` / `EntertainmentApps` / `InstalledAppCatalog.applyExclusionList()`；缺失或越界字段沿用本地值，不因脏数据清空规则。
- **我的页「热更新检查」与版本清单**：二级页显示三类包版本号、文件数与上次失败原因（末尾标注信任根为 APK 内置公钥）；后台线程依次跑三类包，结果回主线程；地址未下发时给人话「通道地址未下发，暂不能热更新（本地版本不变）」。
- **CI 截图链路修复（v0.1.14，补 v0.1.12/v0.1.13 截图 job 失败）**：v0.1.12 的 check-run 注解显示启动态被 `package="android"` 的系统级窗口盖住、四个页签文字全缺，导致任何坐标点击无效 —— 这正是 v0.1.11 四页同图与 v0.1.12 自检失败的根因。脚本新增 `wait_home()`：轮询探测四个页签文字，缺失时消系统对话框、复检、必要时重启应用，最多 12 次；v0.1.13 的诊断注解定位到真因是 **"Pixel Launcher isn't responding" ANR 对话框（Close app / Wait 按钮）**，返回键无效，v0.1.14 增 `tap_window_text()` / `dismiss_system_dialog()` 按层级文字定位点击 Close app 优先、Wait 次之；拦截页预览入口同样探测「申请解锁」特征文字；失败时把现场截图与 window.xml 写入 `diagnostics/` 并单独上传 artifact，截图 artifact 改 `if: always()` 保留部分产物。五图两两哈希不同的断言不放松。
- **CI 截图加固（v0.1.12 补上一版四页撞图）**：v0.1.11 模拟器四页附件出现同图（四张 266,581 字节），`scripts/capture_screenshots.sh` 加启动前 `am force-stop` 清场、启动态页签层级诊断、单页与上一张同图时最多三次重试、五图**两两哈希不同**的严格断言并把哈希写成 `::notice::`，重复画面直接让截图 job 失败，不再悄悄挂到 Release 附件。
- **文档**：`docs/HOT_UPDATE.md` 新增「借鉴的成熟开源方案」章节与 Canonical JSON 签名口径、AtomicFile 状态与 Omaha 三段式；`CODEMAP.md` 补 OkHttp/Okio 依赖行、借鉴来源与 v0.1.12 结构；`docs/ARCHITECTURE.md`、`README.md`、`docs/UI_SPEC.md`、`STATUS.md` 同步。
- **沿用**：设置二级页、五页截图（状态/管控/指令/我的/拦截共五张带版本号 PNG）、琳琳形象区 + 台词 + 三按键、口令匣与 HMAC 强校验、指令页人话卡片、守护服务存活自检、拦截规则层、名单图标与搜索、自动识别排除通道、异步回传导出、固定 00:05 闹钟、UI-SPEC、签名指令包导入、抽查截图、三层本地日志、同签名同包名覆盖安装前提；中文名「安守」与包名不变。

## 真机验证清单（安装本 APK 后逐项确认）

1. 从本 Release 的 Assets 下载 `phone-guard-v0.1.14.apk`；**覆盖安装 v0.1.13，不卸载、不清数据**，确认补充调整名单、日志、口令匣数据、豁免状态、媒体缓存、轮换游标、`filesDir/hotupdate/` 的 active/previous 与旧 `SharedPreferences(hot_update)` 版本号迁移进 `state.json` 等本地数据保留。
2. 「我的 → 规则包版本」与「我的 → 热更新检查」显示三类包版本号、文件数与上次失败原因；地址未配置时点「检查并更新」给「通道地址未下发，暂不能热更新（本地版本不变）」，界面不卡顿。
3. 连触发六次拦截（或「我的 → 测试拦截」）：台词文字依次显示六条人话，媒体层摘要依次写「台词：第 1…6 条 · 音频：暂无文件，静默」；形象区显示固定层图，全程静默、无报错。
4. 通道地址下发后，依次下发 `version=1` 的台词包（六句）、媒体包（六条 mp3 + png/mp4）、规则包（阈值/模式/名单）：拦截页文字/音频与形象视频、管控页阈值与名单同步变化，无需发版；再发 `version=2` 正常包应生效。
5. 故意改坏包内文件 sha256、把 `version` 改回 1、替换签名字节、构造 `../` 路径条目或过期包：三类包都应被拒，守护日志写 `ping-back errorcat=<阶段码>`，`active` 版本与界面不变；把 `rules.json` 写坏触发「生效失败，已回滚到 vN」；手动 `HotUpdate.rollback()` 可恢复上一版效果。
6. 用 `apksigner verify --print-certs` 比对 v0.1.13 与 v0.1.14 证书 SHA-256 与 `docs/SIGNING.md` 一致（同签名同包名前提）。
7. 本 Release 附件与 Actions artifact 中的五张带版本号页面截图供第三方视角验收；CI 日志里有五张图 sha256 与两两不同断言结论。

> 服务端三个端点（通道地址待总工下发）、可导入的已签发示例 zip（签名私钥不进仓库）、自动定时拉取、TUF 完整角色分工与门限签名、URL 多镜像回退、三类包跨包事务、听本中继网络闭环、服务端签发口令验签、真实 HTTPS 回传闭环尚未接入；端侧流水线已完整落地，地址缺失不降级为不验签通过。本 APK 的用户界面只做查看与申请。测试审查岗其余 23 项问题留待后续轮次。
