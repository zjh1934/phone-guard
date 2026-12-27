# STATUS · 工程状态

更新时间：2026-12-27（Asia/Shanghai）
当前阶段：**第十三轮续作：热更新底层借鉴成熟开源方案重写（不手搓）+ CI 截图自检加固 —— 本轮收工**
本轮交付物：**同轮发三版，最终交付 `v0.1.14` 已发布 —— https://github.com/zjh1934/phone-guard/releases/tag/v0.1.14 ，APK 直链 https://github.com/zjh1934/phone-guard/releases/download/v0.1.14/phone-guard-v0.1.14.apk**（3,200,962 字节，五页截图附件与 Actions artifact 齐全）
上一轮收工：**v0.1.11 已发布** —— https://github.com/zjh1934/phone-guard/releases/tag/v0.1.11 ，run 52060318983 三 job 全绿；该版 CI 四页附件出现同图（四张 266,581 字节）。本轮 v0.1.12 已发布 —— https://github.com/zjh1934/phone-guard/releases/tag/v0.1.12 ，run 52062267831 前两 job 成功、截图 job 因主界面未就绪判失败（自检按设计拦下重复画面）。

## 本轮做了什么：从手搓改为借鉴成熟开源方案

### 1. TUF（CNCF，The Update Framework）—— 元数据与签名口径

- 借鉴 [TUF 规范](https://theupdateframework.io/specification/latest) / [中文规范](https://theupdateframework.cn/specification/latest) / [安全性文档](https://theupdateframework.cn/docs/security/)：签名元数据、`version` 单调防**回滚攻击**、`expires` 防**冻结/快进攻击**、targets 元数据 `hashes`+`length` 清单、信任根不依赖外部 PKI、对元数据做 **Canonical JSON** 确定性序列化后签名。
- 落点：manifest 对应 TUF signed 元数据，`files[]`（sha256+size）对应 targets 的 TARGETPATH/HASHES/LENGTH，`key_id` 对应 KEYID，`issuedAt+ttlHours` 对应 expires；`HotUpdate.canonicalJson()` 按规范做键排序、无空白、拒绝浮点、字符串只转义反斜杠与引号（与 python-tuf `CanonicalJSONSerializer` 同口径），**替代 v0.1.11 自搓的 `|` 分隔签名串**；`status()` 末尾标注「信任根：APK 内置公钥，不依赖外部 PKI（TUF 口径）」。服务端签发工具需按 `docs/HOT_UPDATE.md` §2.0 生成签名串，与旧串不兼容。

### 2. Chromium Component Updater / CRX3 / Omaha protocol_3.1（BSD-3）—— 状态机与会话

- 借鉴 [component_unpacker.h](https://chromium.googlesource.com/chromium/src/+/main/chrome/browser/component_updater/component_unpacker.h) 与 [crx3.proto](https://chromium.googlesource.com/chromium/src/+/main/components/crx_file/crx3.proto)：`Verify → Unzip → Install → Finish`，任一步出错跳过后续直接 Finish、错误码枚举、签名容器 = 头部公钥证明 + zip 归档。落点：`unzipStage()` / `verifyStage()` / 切换 / `finishFailure()` 状态机与 `StageError`。
- 借鉴 [Omaha protocol_3.1](https://chromium.googlesource.com/chromium/src/+/main/docs/updater/protocol_3_1.md)：Update Check → Download(s) → Ping-back 三段式，hash/size 不符算下载错误、ping-back 按事件/错误分类回报。落点：`checkAndApply()` 先取 manifest 再按 sha256 取包，`stageFail()` / `finishFailure()` 写 `ping-back errorcat=<阶段码>` 守护日志（错误码 `MANIFEST/SIGNATURE/ROLLBACK/FROZEN/DOWNLOAD_HASH/UNZIP_PATH/UNZIP/INSTALL/EFFECT/IO`）。

### 3. OkHttp 4.12.0 / Okio 3.6.0（square，Apache-2.0）—— 真实引入依赖替代手写网络与 I/O

- `app/build.gradle.kts` 新增 `implementation("com.squareup.okhttp3:okhttp:4.12.0")`；传递依赖 Okio 3.6.0；**本工程唯一新增第三方依赖**，来源与许可入 `CODEMAP.md` 依赖表。
- 落点：`httpGet()` 用 `OkHttpClient` + `Request` + `execute().use`，10s 连接/读超时、禁重定向（避免签名头转发到第三方域），替代手写 `HttpURLConnection`；`unzipStage()` 用 Okio `source()/sink()/buffer()` 流式拷贝；`sha256Hex()` 用 `HashingSource.sha256().hash.hex()` 做包体与清单摘要。只借鉴成熟库能力，未引入其源码或素材。

### 4. AndroidX AtomicFile（AOSP/Apache-2.0）—— 版本状态原子提交

- 借鉴 [AtomicFile](https://developer.android.com/reference/android/util/AtomicFile) 的 `startWrite()` 写 `.new` → `finishWrite()` sync 后原子 rename → `failWrite()` 丢弃语义。
- 落点：`filesDir/hotupdate/state.json` 整份 JSON 原子提交三类包各自的 `version`/`prev_version`/`error`，**替代 v0.1.11 手写 SharedPreferences 多键半提交**；首次运行从旧 `SharedPreferences(hot_update)` 迁移一次，保证**覆盖安装保数据**；切换失败天然回到上一份已提交状态。

### 5. Snyk Zip Slip 修复 —— 解压落点校验

- 借鉴 [Snyk Zip Slip](https://snyk.io/research/zip-slip/)（2018-06-05）与 [奇安信 Android 移动安全·ZipSlip 路径遍历](https://mdr.skyeye.qianxin.com/forum/share/4882)：`getCanonicalPath()` 校验最终落点必须在目标目录内，拒绝 `../` 与绝对路径；Android 14 `ZipInputStream` 内置检测之外显式兜底。
- 落点：`unzipStage()` 用 `canonicalPath.startsWith(destRoot + File.separator)` 叠加显式 `..`/绝对路径拒绝，违规抛 `UNZIP_PATH` 阶段错误。

### 6. CI 截图加固与链路修复（补 v0.1.11 四页撞图、v0.1.12 截图 job 失败）

- `scripts/capture_screenshots.sh`：启动前 `am force-stop` 清场、启动态页签层级诊断 notice、单页与上一张同图时最多三次重试（`LAST_HASH` 全局游标）、五图**两两哈希不同**严格断言并把逐张 sha256 写成 `::notice::`，重复画面直接让截图 job 失败。workflow 原有 v0.1.9 撞图核实与 `force-stop` 后重截拦截页沿用。
- **v0.1.13 链路修复与诊断**：v0.1.12 的 check-run 注解显示启动态被 `package="android"` 的系统级窗口盖住、四个页签文字全缺，坐标点击全部无效，导致「管控 多次重试后仍与上一张同图」而截图 job 判失败——**自检按设计拦下了重复画面，没有把坏图挂上 Release**；这也解释了 v0.1.11 的四页同图根因。新增 `wait_home()`：轮询探测四个页签文字，缺失时按返回键消系统对话框、复检、必要时重启应用（最多 12 次），每次重启后复检；拦截页预览入口同样探测「申请解锁」特征文字；失败时把现场截图与 `window.xml` 写入 `diagnostics/`。workflow 增 `Upload launch diagnostics on failure` 步骤，截图 artifact 改 `if: always()` 保留部分产物。v0.1.13 的诊断注解给出真因：窗口文字为 `Pixel Launcher isn't responding` / `Close app` / `Wait`，返回键消不掉 ANR 对话框；**v0.1.14 增 `tap_window_text()` 按层级文字定位按钮中心并点击（Close app 优先、Wait 次之），`dismiss_system_dialog()` 在 `wait_home()` 与拦截页探测里复用**，五图两两不同断言不放松。

## 做了什么

- 重写 `HotUpdate.kt`（679 行）：TUF Canonical JSON 签名串、OkHttp 下载、Okio 流式解压与 HashingSource 摘要、AtomicFile 状态、Chromium 状态机、StageError 错误码、Zip Slip canonicalPath 校验、Omaha 三段式与 ping-back 日志；对外接口（三类包清单、六条台词与媒体包、规则包生效动作、status/checkAll/rollback/applyLocalZip）保持不变。
- `app/build.gradle.kts` 新增 OkHttp 依赖、默认 `versionName=0.1.12`；`scripts/capture_screenshots.sh` 加固；`docs/RELEASE_NOTES.md` 改为 v0.1.12 正文。
- 文档：`docs/HOT_UPDATE.md` 新增 §0「借鉴的成熟开源方案」、Canonical JSON 签名口径、AtomicFile 状态、Omaha 三段式与验收清单；`CODEMAP.md` 补依赖行、借鉴来源、源码树与流水线口径；`README.md`、`docs/ARCHITECTURE.md`、`docs/UI_SPEC.md` 与本文件同步。

## 三类包与业务口径（沿用，未改）

- 规则包 `anshou.rules.v1` / 媒体包 `anshou.media.v1` / 台词包 `anshou.dialogue.v1` 共用 **下载 → 验签 → 解压 → 切换 → 失败回滚**，版本号单调、逐文件清单核对；`{base}/hotupdate/manifest/{type}` 与 `{base}/hotupdate/package/{sha256}` 两端点、签名头 `X-Anshou-Signature`，格式全文见 `docs/HOT_UPDATE.md`。
- 台词音频六条、形象图/视频走媒体包热更新同名覆盖，不发版也能换；管控名单、阈值、模式走规则包热更新；「我的 → 热更新检查」后台触发三类包，「规则包版本」页显示版本号与清单。

## keystore 备份方式（不写口令本身）

- keystore 文件仅在沙盒外置路径 `/data/workspace/release.keystore`，口令与别名信息在沙盒外置文件 `/data/workspace/.release_signing`；二者**均未进入仓库、未回显**，且被 `.gitignore` 规则再次挡住。
- CI 侧备份即四个 Actions Secrets（`RELEASE_KEYSTORE_BASE64`、`RELEASE_KEYSTORE_PASSWORD`、`RELEASE_KEY_ALIAS`、`RELEASE_KEY_PASSWORD`）；Secret 为只写不可读，值不在任何日志、artifact 或 Release 说明里。
- 长期备份要求：由用户/总工把 keystore 文件做**离线冷备**（加密 U 盘或密码管理器附件），并把 store 口令、key 口令、别名**分开保管**、不与 keystore 放同一处；需要重建 CI 时从备份重新写入四个 Secrets 即可。密钥丢失或换 keystore 即无法覆盖安装升级（系统会视为新应用，数据不可续用）。
- 公开的证书 SHA-256 指纹见 `docs/SIGNING.md`，用于比对而不属于机密；核验方式也写在该文件。
- 指令包/热更新包的签名私钥仅沙盒外置 `/data/workspace/.command_private_key.pem`（APK 内置的是**验签公钥**）；回传与热更新 HMAC 密钥只存设备私有配置；口令设备 salt 只存 `SharedPreferences(privilege_pass)`；口令匣数据只存 `passcode_vault`；媒体缓存、固定视频复制件、`filesDir/hotupdate/` 的 active/previous 与 `state.json` 只存应用私有目录。以上均不回显、不进仓库、不进日志导出与回传 JSON。

## 已验证（本轮）

- **静态**：XML 良构、`@string`/`@dimen`/`@drawable`/`@color`/`@mipmap`/`@xml`/`R.id` 引用一致性、无未用文案与尺寸、`capture_screenshots.sh` 通过 `bash -n`、workflow YAML 可解析；旧 `|` 分隔签名串、手写 `HttpURLConnection`、旧 SharedPreferences 多键版本状态在 `HotUpdate.kt` 零命中。
- **仓库纪律**：凭据与签名材料零命中、未回显；旧名、「立即锁机」等主动锁机**界面文案**、旧版状态类措辞零命中；界面文案无「占位 / 结构占位 / 规划态」字样。收工后工作区干净。
- **上游真机已验证（沿用）**：v0.1.7 / v0.1.8 / v0.1.9 已发版验收通过；v0.1.10 / v0.1.11 / v0.1.12 / v0.1.13 已发布；v0.1.5 四项全绿、蓝球同排、自动识别 20 项、申请解锁弹窗；v0.1.6 哥哥实测抖音已被强制拦截关闭、拦截链路真机已通，开发期默认只统计不拦规则保持，已关无障碍服务先不拦。
- **CI / 发版实跑**：收工提交 `fc9cbee` 带 `[release]` → **run https://github.com/zjh1934/phone-guard/actions/runs/52064219941 三 job 全 success**；从 `v0.1.13` 递增 `v0.1.14`、打 tag、创建 Release 并上传签名 APK（3,200,962 字节）；debug artifact 3,665,728 字节；签名 Secrets 校验、keystore 还原、`assembleRelease`、`apksigner verify`、同签名同包名比对（notice `package base=[com.zjh1934.phoneguard] next=[com.zjh1934.phoneguard]`）全部通过，**重写后的 `HotUpdate.kt` 与 OkHttp/Okio 依赖全部通过 CI 编译与打包**。
- **CI 模拟器与截图自检**：`emulator-screenshots` job 完成 v0.1.9 撞图核实、官方 `android-35;google_apis;x86_64` 镜像启动、Release APK 下载安装、`wait_home()` 就绪探测、四页切页与 `screencap`、拦截页 force-stop 重截、五图**两两哈希不同**断言通过、artifact `phone-guard-v0.1.14-screenshots`（993,888 字节）与五张 Release 附件挂载：status 300,126 / control 168,950 / instructions 131,158 / mine 260,667 / intercept 190,325 字节。五张哈希 notice 各不相同（status `a3976798…`、control `e11dd89a…`、instructions `b859627a…`、mine `1343fc22…`、intercept `eea956db…`），**补上 v0.1.11 四页同图与 v0.1.12/v0.1.13 截图 job 失败**。这证明官方模拟器内可安装启动本版签名 APK、四页渲染与拦截页拉起链路，**不等于**真机热更新行为与覆盖安装保数据已验证。

## 未验证（本轮）

- **真机待验**：OkHttp/Okio 依赖在真机上的下载与解压、Canonical JSON 签名串与服务端签发工具配合、AtomicFile 状态迁移（覆盖安装保数据）、六条台词轮换、媒体包/台词包/规则包热更新与失败回滚、`../` 路径条目与过期包被拒、**覆盖安装 v0.1.13 保数据（不卸载、不清数据，含 `filesDir/hotupdate/`）**；清单在 `docs/RELEASE_NOTES.md` 及 v0.1.14 Release 正文。
- **截图画面未由我在沙盒复核**：Release 附件与 Actions artifact 下载端点在本沙盒被出站策略 403 拒绝，只从 API 读到文件名、字节大小与 CI notice 里的 sha256；同时 APK 直链也未能从沙盒下载复核字节，以 Release API 为准；第三方视角由总工在 Release 附件验收。五图两两哈希不同已由 CI 断言，画面内容仍建议总工看一眼。
- **媒体与通道类**：服务端三个热更新端点（通道地址待总工下发）、可导入的已签发示例 zip（签名私钥不进仓库）、TUF 完整角色分工（root/snapshot/timestamp/targets 与门限签名，当前是单 manifest 简化版）、URL 多镜像回退、自动定时拉取、听本中继网络闭环、个性化台词覆盖、服务端签发验签与云端口令下发、真实 HTTPS 回传闭环均未接入；端侧流水线已完整落地，地址缺失不降级为不验签通过；三类包各自独立回滚，不构成跨包事务。
- **审查岗其余项**：28 项里第十一轮只修 5 项高优先级，本轮未继续修其余 23 项；未做的不写成已实现。
- **已知边界**：`queryEvents` 官方事件历史窗口限制；部分定制 ROM 对后台启动 Activity 与无障碍服务保活有限制；`QUERY_ALL_PACKAGES` 在部分 ROM 隐私管控下影响自动识别覆盖度；`SCHEDULE_EXACT_ALARM` 在用户撤销精确闹钟权限时退回固定窗口；Actions v4 系 Node 20 弃用告警仍在，仅告警。

## 下一步

1. 真机按 v0.1.14 Release 正文清单逐项验证，重点借鉴方案重写后的下载/验签/回滚、截图五图两两不同与覆盖安装保数据；总工从 Release 附件的五页截图做第三方视角验收。
2. 总工下发通道地址与已签发示例包后，验收 `{base}/hotupdate/manifest/{type}` 与 `{base}/hotupdate/package/{sha256}` 真实下发闭环；可把自动定时拉取接到既有固定 00:05 闹钟或 ntfy 唤醒链路。
3. 按测试审查岗剩余 23 项继续分级修复，优先级由总工定；每轮收工继续以 `[release]` 提交发版，版本自动递增为 `v0.1.15` 起；用户只从 Releases 页下包。
4. 接听本中继个性化音频下发、服务端签发验签与云端口令下发、HTTPS 真实上报闭环。
5. 任何结构变化同步 `CODEMAP.md`，每轮收工更新本文件。
