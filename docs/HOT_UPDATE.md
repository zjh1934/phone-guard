# 安守 统一热更新：包格式与下发接口（v0.1.12 借鉴成熟开源方案重写）

规则包 / 媒体包 / 台词包共用一条流水线：**下载 → 验签 → 解压 → 切换 → 失败回滚**，版本号单调、逐文件清单核对。端侧实现在 `HotUpdate.kt`；本文件写清三类包的格式、版本号、清单、下发接口与校验顺序，以及**借鉴了哪些成熟开源方案、各自落在哪一层**。**服务端端点由总工后续下发通道地址后接入**，地址未下发时端侧不联网、本地版本不变。

## 0. 借鉴的成熟开源方案（不手搓协议、网络层与文件事务）

| 方案 | 来源 / 许可 | 借鉴的机制 | 本工程落点 |
|---|---|---|---|
| **The Update Framework（TUF）** | [CNCF TUF 规范](https://theupdateframework.io/specification/latest) 与 [中文规范](https://theupdateframework.cn/specification/latest)、[安全性文档](https://theupdateframework.cn/docs/security/)；参考实现 python-tuf | 签名元数据；`version` 单调防**回滚攻击**；`expires` 防**冻结/快进攻击**；targets 元数据的 `hashes`+`length` 清单；信任根不依赖外部 PKI；对元数据做 **Canonical JSON** 确定性序列化后签名；客户端保存已信任版本状态 | manifest 对应 TUF signed 元数据：`files[]`（sha256+size）对应 targets 的 TARGETPATH/HASHES/LENGTH，`key_id` 对应 KEYID，`issuedAt+ttlHours` 对应 expires；`HotUpdate.canonicalJson()` 按规范做键排序、无空白、拒绝浮点、字符串只转义反斜杠与引号 |
| **Chromium Component Updater / ComponentUnpacker / CRX3** | [component_unpacker.h](https://chromium.googlesource.com/chromium/src/+/main/chrome/browser/component_updater/component_unpacker.h)、[crx3.proto](https://chromium.googlesource.com/chromium/src/+/main/components/crx_file/crx3.proto)，BSD-3 | `Verify → Unzip → Install → Finish`，任一步出错跳过后续直接 Finish；错误码枚举；CRX3 = 头部公钥证明 + zip 归档，验签覆盖归档内容；公钥 X.509 SubjectPublicKeyInfo | `HotUpdate` 的 `unzipStage / verifyStage / install（切换）/ finishFailure` 状态机、`StageError` 错误码、manifest 内置签名 + 包体 sha256 + 逐文件清单、内置 RSA 验签公钥 |
| **Omaha protocol_3.1（Chromium 更新协议）** | [protocol_3_1.md](https://chromium.googlesource.com/chromium/src/+/main/docs/updater/protocol_3_1.md) | 三段式会话 Update Check → Download(s) → Ping-back；下载 GET 可用任意 HTTP 实现；**hash 或 size 不符算下载错误**、可回退下一 URL；ping-back 按事件/错误分类回报 | `checkAndApply()` 先取 manifest 再按 sha256 取包，`DOWNLOAD_HASH` 错误即拒；`stageFail()` / `finishFailure()` 写 `ping-back errorcat=<阶段>` 守护日志 |
| **OkHttp 4.12.0** | [square/okhttp](https://github.com/square/okhttp/tree/parent-4.12.0)，Apache-2.0；传递依赖 **Okio 3.6.0**（[square/okio](https://github.com/square/okio)，Apache-2.0） | 成熟 TLS、连接池、超时、响应体；Okio 的 `Source`/`Sink`/`BufferedSource`/`HashingSource` 流式 I/O 与摘要 | **真实引入依赖**，替换手写 `HttpURLConnection`：`httpGet()` 用 `OkHttpClient` + `Request` + `execute().use`，禁重定向避免签名头转发到第三方域；`unzipStage()` 用 Okio `source()/sink()/buffer()` 拷贝；`sha256Hex()` 用 `HashingSource.sha256().hash.hex()` |
| **androidx.core.util.AtomicFile** | AndroidX core / AOSP [AtomicFile](https://developer.android.com/reference/android/util/AtomicFile)，Apache-2.0 | `startWrite()` 写 `.new` 临时文件 → `finishWrite()` sync 后原子 rename → `failWrite()` 丢弃；自动兼容旧 `.bak` 备份；调用方负责互斥 | 版本状态 `filesDir/hotupdate/state.json` 整份 JSON 原子提交，替换手写 SharedPreferences 多键半提交；切换失败天然回到上一份已提交状态；首次运行从旧 `SharedPreferences(hot_update)` 迁移，保证覆盖安装保数据 |
| **Snyk「Zip Slip」披露与修复** | [Snyk Zip Slip](https://snyk.io/research/zip-slip/)（2018-06-05）、奇安信 [Android 移动安全·ZipSlip 路径遍历](https://mdr.skyeye.qianxin.com/forum/share/4882)；Android 14 `ZipInputStream` 内置检测 | 解压逐条目用 **`getCanonicalPath()`** 校验最终落点必须在目标目录内，拒绝 `../` 与绝对路径；不能只做字符串拼接 | `unzipStage()` 用 `canonicalPath.startsWith(destRoot + File.separator)` 兜底，叠加显式 `..`/绝对路径拒绝 |

> 只借鉴规范与成熟库能力，**未引入上述项目的源码、素材或私有密钥**；OkHttp/Okio 是本工程唯一新增第三方依赖，来源与许可同步写入 `CODEMAP.md` 依赖表。

## 1. 三类包与版本号

| 类型 | type / schema | 管什么 | 包内文件（清单） |
|---|---|---|---|
| 规则包 | `rules` / `anshou.rules.v1` | 管控名单、阈值、模式、专注时段、拦截开关、自动识别排除通道 | `manifest.json` + `rules.json` |
| 媒体包 | `media` / `anshou.media.v1` | 六条台词音频、形象图、形象视频，**不发版也能换** | `manifest.json` + `line_01.mp3`…`line_06.mp3` + `linlin_portrait.png`（或 `.jpg`）+ `linlin_portrait.mp4`（文件可缺，缺则降级） |
| 台词包 | `dialogue` / `anshou.dialogue.v1` | 六条台词文字 | `manifest.json` + `dialogue.json` |

- `version` 为**整数单调递增**（TUF 防回滚口径），端侧只接受 `> 当前 activeVersion` 的包；等于或小于当前版本直接拒绝（不下载包体）。
- `issuedAt`（毫秒时间戳）+ `ttlHours` 决定有效期（TUF `expires` 防冻结口径）；过期包不落盘、不切换。
- `files[]` 为**逐文件清单**（TUF targets 口径）：`name` / `sha256`（64 hex）/ `size`（字节，0 表示不校验大小）。端侧解压后逐项核对 sha256 与大小，任一不符即整包丢弃回滚；错误码 `DOWNLOAD_HASH`。
- `package_sha256` 是 zip 包体本身的 sha256（Okio `HashingSource.sha256` 计算），下载完先核包体再解压。
- 端侧状态：`filesDir/hotupdate/state.json`（`androidx.core.util.AtomicFile` 原子提交），内容为三类包各自的 `version` / `prev_version` / `error`；目录 `filesDir/hotupdate/<type>/{active, previous, staging-<version>}`。`active` 为当前版，`previous` 为可回滚上一版。v0.1.11 的 `SharedPreferences(hot_update)` 在首次运行时迁移一次，**覆盖安装保数据**。

## 2. manifest 格式（三类包共用信封）

`manifest.json` 同时放在包内根目录、并由 `{base}/hotupdate/manifest/{type}` 端点返回（供端侧先判断版本再决定要不要下载包体）。示例（**签名为占位，不是可用包**）：

```json
{
  "schema": "anshou.rules.v1",
  "type": "rules",
  "version": 7,
  "issuedAt": 1730000000000,
  "ttlHours": 168,
  "package_sha256": "<zip 包体 64 hex>",
  "files": [
    { "name": "rules.json", "sha256": "<64 hex>", "size": 412 }
  ],
  "payload": {
    "mode": "DAILY",
    "daily_limit_minutes": 60
  },
  "signature": "<base64 SHA256withRSA 签名>",
  "key_id": "hotupdate-signing-01"
}
```

### 2.0 签名串：TUF 口径的 Canonical JSON

签名覆盖上面除 `signature` 外的 **signed 元数据对象**的 Canonical JSON（v0.1.12 起，与 python-tuf `CanonicalJSONSerializer` / TUF 规范 §4.2 同一确定性序列化口径）：

- 对象键按码点升序、无空白；字符串只转义反斜杠与引号；整数/布尔/null 原样；**拒绝浮点数**。
- `files` 数组内条目按 `name` 升序（清单顺序不参与签名歧义）；`payload` 内对象同样递归排序。
- 参与签名的字段固定为：`schema` / `type` / `version` / `issuedAt` / `ttlHours` / `package_sha256` / `files` / `payload` / `key_id`。
- 验签算法 `SHA256withRSA`，验签公钥随 APK 内置于 `assets/anshou_public_key.pem`（X.509 SubjectPublicKeyInfo，对应 TUF root 信任根、**不依赖外部 PKI**），与指令包同一信任根；签名私钥不进客户端与公开仓。`key_id` 参与签名串（对应 TUF KEYID），便于后续换钥。
- `payload` 只是对包内容的冗余摘要（便于服务端审计），端侧**实际生效以包内文件为准**，不直接执行 payload。

> 服务端签发工具需按 §2.0 生成签名串，与 v0.1.11 的 `|` 分隔串不兼容；`version` 单调与 Canonical JSON 一起构成回滚/冻结/混搭攻击防护。

### 2.1 规则包 rules.json

```json
{
  "mode": "DAILY",
  "daily_limit_minutes": 60,
  "focus_start_hour": 22,
  "focus_end_hour": 7,
  "intercept_enabled": true,
  "entertainment_replace": ["com.example.game"],
  "entertainment_add": ["com.example.video"],
  "entertainment_remove": ["com.example.old"],
  "exclude_packages": ["com.example.wallpaper"]
}
```

字段白名单与范围：`mode` 仅 `DAILY`/`FOCUS`；`daily_limit_minutes` 1–1440；`focus_*` 0–23；`intercept_enabled` 布尔；三个名单字段为字符串数组（`entertainment_replace` 整体替换补充调整名单，随后按 add→remove 顺序叠加）；`exclude_packages` 交给 `InstalledAppCatalog.applyExclusionList()` 作为自动识别排除通道。缺失或越界字段一律沿用本地值，**不因脏数据清空规则**。内置表与自动识别结果仍是默认管控基线（见 `CODEMAP.md`）。应用后 `GuardRules.State.source` 记为 `rules-pack-v<version>`。

### 2.2 台词包 dialogue.json

```json
{ "lines": ["第一句", "第二句", "第三句", "第四句", "第五句", "第六句"] }
```

最多取 6 条、非空；不足 6 条时其余序号回落到固定层 `intercept_line_N`。台词文字与音频按同一轮换序号配对（`InterceptMedia.selectLine()` 1→6→1）。

### 2.3 媒体包文件命名（写死，同名覆盖）

| 文件名 | 作用 | 覆盖谁 |
|---|---|---|
| `line_01.mp3` … `line_06.mp3` | 六条台词音频 | 覆盖 `filesDir/media/audio/` 缓存与 `assets/media/fixed/` 固定层同名文件 |
| `linlin_portrait.png` / `.jpg` | 形象图 | 覆盖 `ic_linlin_placeholder`（仅在无视频时显示） |
| `linlin_portrait.mp4` | 形象视频 | 覆盖 `filesDir/media/video/` 个性化视频与固定层预置视频 |

媒体优先级（高→低）：**媒体包 active → 个性化缓存 → 固定层预置 → 静默 / 图**。文件缺失不影响拦截页查看与申请；台词照常显示、音频静默、无视频显示图。媒体包与台词包互不阻塞，可分别发版、分别回滚。

## 3. 下发接口（Omaha 三段式会话）

基址来自「我的 → 回传地址」配置（v0.1.16 起集中在 `ChannelConfig`，只认 `https://`；v0.1.18 起默认对齐总工已上线的 `ChannelConfig.DEFAULT_BASE_URL`，签名密钥走构建注入），与回传上报同源：

| 端点 | 方法 | 请求头 | 响应 |
|---|---|---|---|
| `{base}/hotupdate/manifest/{type}` | GET | `X-Anshou-Signature`，`X-Anshou-Schema: anshou.hotupdate.v1` | §2 的 manifest JSON（含 `version` 与 `files[]`） |
| `{base}/hotupdate/package/{sha256}` | GET | 同上 | zip 二进制流，`sha256` 与 manifest 的 `package_sha256` 一致 |

- `X-Anshou-Signature` = `HmacSHA256(请求 URL, upload_sign_key)` 的 Base64；密钥只存设备私有 `SharedPreferences(channel_config).upload_sign_key`，不进仓库、日志、界面与回传 JSON。
- 下载由 **OkHttp 4.12.0** 执行（禁重定向，避免签名头转发到第三方域）；失败按 Omaha 口径算下载错误，守护日志写 `ping-back errorcat=<阶段码>`。
- 端侧入口：`HotUpdate.checkAndApply(context, type)`（单类）、`HotUpdate.checkAll(context)`（三类依次）、`HotUpdate.applyLocalZip(context, type, bytes)`（离线导入验收）、`HotUpdate.rollback(context, type)`（显式回滚）、`HotUpdate.status(context)`（版本号与清单人话摘要）。「我的 → 热更新检查」在后台线程调用 `checkAll`，结果回主线程显示。

## 4. 流水线与失败回滚（Chromium ComponentUnpacker 状态机）

1. **Update Check / Download**（Omaha）：OkHttp GET manifest → 解析并验签 → `version <= activeVersion` 则跳过（防回滚）→ GET 包体 → 核 `package_sha256`；hash/size 不符属 `DOWNLOAD_HASH` 下载错误。
2. **Unzip**：Okio 流式逐条目写入 `staging-<version>/`；Zip Slip 修复用 `canonicalPath` 校验落点，拒绝 `..`、绝对路径、目录穿越。
3. **Verify**（TUF 口径）：读包内 `manifest.json`，核 `schema`/`type`/`version`/`issuedAt`/`ttlHours`/`key_id`/`files`/`payload` 的 Canonical JSON 规范化串，用内置 RSA 公钥 `SHA256withRSA` 验签；再核有效期（防冻结）、版本单调（防回滚）、`files[]` 逐文件 sha256 与 size。失败即丢弃，**绝不把未验签包切到 active**。
4. **Install / Effect**：`active` → `previous`（旧 previous 先删），`staging` → `active`，用目录重命名完成切换；`state.json` 由 `AtomicFile` 原子提交 `version`/`prev_version`/`error`；然后跑该类包的**生效动作**（规则写 `GuardRules`/`EntertainmentApps`/排除通道，台词与媒体只做读取校验）。
5. **Finish / 失败回滚**：上述任一步抛错 → 删 `staging`，若 active 已丢失则用 previous 恢复，失败原因按 `StageError`（`MANIFEST`/`SIGNATURE`/`ROLLBACK`/`FROZEN`/`DOWNLOAD_HASH`/`UNZIP_PATH`/`UNZIP`/`INSTALL`/`EFFECT`/`IO`）写守护层日志与 `state.json.error`；**生效动作失败也调用 `rollback()`** 把 active/previous 换回并重新应用上一版效果。`rollback()` 可手动调用。

所有阶段事件写守护层日志（含「验签·解压·清单·切换通过，上一版可回滚」与失败原因），可在「我的 → 日志导出」与回传 JSON 的日志摘要里看到。

## 5. 本轮范围与验收

**已做**：统一流水线（下载/验签/解压/切换/回滚）、版本号单调与三类包清单核对、规则包生效动作、台词包六条文字覆盖、媒体包六条音频与形象图/视频同名覆盖、版本号与清单人话状态页、「我的 → 热更新检查」后台触发、本地 zip 导入验收入口、包内信任根与指令包统一；v0.1.12 另落地**借鉴成熟开源方案**：TUF 元数据/Canonical JSON 口径、Chromium 状态机与错误码、Omaha 三段式会话、OkHttp/Okio 真实依赖、AtomicFile 原子状态、Zip Slip canonicalPath 防护；CI 五页截图加固（启动清场、同图重试、两两哈希不同断言）。

验收建议：
1. 「我的 → 规则包版本」与「热更新检查」页显示三类包版本与文件清单（末尾标注信任根为 APK 内置公钥）；地址未配置时点「检查并更新」应给「通道地址未下发，暂不能热更新（本地版本不变）」，界面不卡顿。
2. 通道地址下发后，构造 `version=1` 的媒体包（六条 mp3 + png + mp4）、台词包（六句）、规则包（阈值/模式/名单）：依次检查更新，拦截页六条台词轮换、媒体层摘要写「媒体包已就绪 / 媒体包视频」，管控页阈值与名单同步变化。
3. 故意改坏包内任一文件的 sha256、把 `version` 改回 1、替换签名字节、构造 `../` 路径条目或过期包：三类包都应被拒，守护日志写 `ping-back errorcat=<阶段码>`，`active` 版本与界面不变（**失败回滚**）；把规则包 `rules.json` 写坏触发「生效失败，已回滚到 vN」。
4. 再发 `version=2` 正常包 → 生效后调用 `rollback()` 或手动恢复，确认 `previous` 的旧版效果重新生效。
5. 覆盖安装 v0.1.11 后，旧 `SharedPreferences(hot_update)` 版本号应迁移进 `state.json`，`filesDir/hotupdate/` 下的 active/previous 与版本保留（不卸载、不清数据）。
6. 检查 Release 五张带版本号截图的 sha256 两两不同（CI 脚本末尾断言），总工从附件做第三方视角验收。

## 6. v0.1.16 媒体包下发客户端收口（沿用同一状态机，不另起一套）

**客户端全链路已完整**：`checkMedia()` / `checkAndApply(MEDIA)` → manifest 验签 → 按 `package_sha256` 取包 → `httpGetToFile()` 流式落盘 `download.zip` → 核包体 sha256 → `applyZip()` 同一 Chromium 状态机（Unzip → Verify → Install → Effect → Finish）→ `applyMedia()` 生效动作 → 失败 `finishFailure()` 回滚并 `preserveScene()` 留现场 → 全程 `ping-back errorcat=<阶段码>` 守护日志。`rollback()` 保留回滚链（5220397）。

- **生效动作 `applyMedia()`**：切换后逐项核对 active 目录里 `line_01..06.mp3`、`linlin_portrait.png/.jpg`、`linlin_portrait.mp4`，写「台词音频 N/6、形象图/视频有无、共 M 个文件」守护日志与结果文案；目录无有效文件即视为生效失败，由 `applyZip` 统一触发 `rollback()` 与 `EFFECT` 错误码。媒体文件由 `InterceptMedia` 按同名覆盖规则读取，不拷贝、不改 APK 内置素材。
- **失败保留现场 `preserveScene()`**：`finishFailure()` 与下载摘要不符两处，在清暂存前把 `reason.txt`（type/version/stage/时间戳/文件清单）、包内 `manifest.json`、`package.sha256` 与包体副本归档到 `filesDir/hotupdate/<type>/failed-<version>-<时间戳>/`，只留一份；包体 >32MB 只记摘要不复制，避免媒体包撑爆私有目录。守护日志写 `失败现场已保留在 …`。
- **地址可配置、默认未配置**：配置集中在 `ChannelConfig.kt`（`upload_url` / `upload_sign_key` 与四个端点拼接）。`checkAndApply()` / `checkAll()` 先查 `configured()`（只认 https://）；缺地址给「通道地址未配置（待总工下发），暂不能热更新（本地版本不变，不降级为不验签通过）」，写守护日志、不联网、本地版本不变。`HotUpdate.status()` 的通道行直接用 `ChannelConfig.status()` 显示未配置态。
- **本地导入验收**：「我的 → 导入媒体包」经 SAF 选 zip → `HotUpdate.importMediaZip()` → `applyLocalZip(Uri)` 流式落盘（64KB 缓冲，媒体包几十 MB 不进内存）→ 同一 `applyZip` 状态机。新增 `docs/examples/anshou-media-v0.1.16.zip`（六条短静音 mp3 + 形象 png + 形象 mp4，本工程自产素材）、`.zip.sha256` 与 `anshou-media-v0.1.16.manifest.json`（端点形态，含真实 `package_sha256` 与独立签名）。签名私钥只在沙盒外置路径，经 `scripts/build_sample_media_pack.py --key` 传入，**不进仓库、不回显**；`scripts/verify_sample_media_pack.py` 用与 `verifyStage()` 同口径的 Canonical JSON 复核 RSA 验签、有效期、版本、逐文件 sha256/size、Zip Slip 与 sidecar 摘要。
- **包内 manifest 的 `package_sha256` 为空串**：本地导入入口不校验该字段，完整性由签名 + `files[]` 保证；网络路径的 `package_sha256` 来自 `{base}/hotupdate/manifest/{type}` 返回的**端点形态 manifest**，既是 `/hotupdate/package/{sha256}` 的寻址摘要，也是下载后 `sha256Hex(zip)` 的比对值。两者不混用，避免「包内 manifest 含自身容器摘要」的自指矛盾。服务端端点待总工下发地址后接入，本轮不假装已打通。

**v0.1.17 服务端代码落地**：`server/worker/src/index.js` 已按本节端点表实现三个服务端契约（`/config` 的 manifest 与指令、`/pack` 的包体、`/report` 的回传），通道 HMAC、schema 头与签名体口径与客户端逐一对齐，映射表和自检见 `docs/SERVER_DEPLOY.md`；`build-debug-apk` job 新增 Worker 契约自检，四场景（正常 / 验签失败 / 版本未变 / 包缺失）防漂移。

**v0.1.18 上线与实测（由总工完成）**：服务端已部署上线、`REPORT_SIGN_KEY` 已注入；总工实测清单 / 包体 / 指令 / 上报四路均带签名验证通过，第一份媒体包已下发 KV 并线上核对一致。客户端默认基址对齐该地址、密钥走构建注入（不进仓库）；密钥未注入时 `configured()` 为 false，端侧保持未就绪降级、跳过并写守护日志，**沙盒侧不自行向线上地址复测**。逐项见 `docs/SERVER_DEPLOY.md` §7。

**仍未做**：TUF 完整角色分工与门限签名、URL 多镜像回退、三类包跨包事务（各自独立回滚）、听本中继网络闭环、沙盒侧端到端复测（按总工定案由总工负责外部实测）。自动定时拉取的**客户端骨架**已在 v0.1.16 接到 00:05 闹钟（`ChannelPull.onDailyAlarm()`），通道未就绪时只写守护日志并跳过。
