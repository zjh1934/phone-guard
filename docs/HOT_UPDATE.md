# 安守 统一热更新：包格式与下发接口（v0.1.11）

规则包 / 媒体包 / 台词包共用一条流水线：**下载 → 验签 → 解压 → 切换 → 失败回滚**，版本号单调、逐文件清单核对。端侧实现在 `HotUpdate.kt`；本文件写清三类包的格式、版本号、清单、下发接口与校验顺序。**服务端端点由总工后续下发通道地址后接入**，地址未下发时端侧不联网、本地版本不变。

## 1. 三类包与版本号

| 类型 | type / schema | 管什么 | 包内文件（清单） |
|---|---|---|---|
| 规则包 | `rules` / `anshou.rules.v1` | 管控名单、阈值、模式、专注时段、拦截开关、自动识别排除通道 | `manifest.json` + `rules.json` |
| 媒体包 | `media` / `anshou.media.v1` | 六条台词音频、形象图、形象视频，**不发版也能换** | `manifest.json` + `line_01.mp3`…`line_06.mp3` + `linlin_portrait.png`（或 `.jpg`）+ `linlin_portrait.mp4`（文件可缺，缺则降级） |
| 台词包 | `dialogue` / `anshou.dialogue.v1` | 六条台词文字 | `manifest.json` + `dialogue.json` |

- `version` 为**整数单调递增**，端侧只接受 `> 当前 activeVersion` 的包；等于或小于当前版本直接拒绝（不下载包体）。
- `issuedAt`（毫秒时间戳）+ `ttlHours` 决定有效期；过期包不落盘、不切换。
- `files[]` 为**逐文件清单**：`name` / `sha256`（64 hex）/ `size`（字节，0 表示不校验大小）。端侧解压后逐项核对 sha256 与大小，任一不符即整包丢弃回滚。
- `package_sha256` 是 zip 包体本身的 sha256，下载完先核包体再解压。
- 端侧状态存设备私有 `SharedPreferences(hot_update)`：`version_<type>`、`prev_version_<type>`、`error_<type>`；目录 `filesDir/hotupdate/<type>/{active, previous, staging-<version>}`。`active` 为当前版，`previous` 为可回滚上一版。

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

签名规范化串（字段顺序写死，与 JSON 排版无关，`|` 分隔）：

```
schema|type|version|issuedAt|ttlHours|package_sha256|files|payload|key_id
```

- `files`：按 `name` 升序，每项 `name:sha256:size`，逗号连接。
- `payload`：键按字典序升序，每项 `key=value`（值统一 `toString()`），逗号连接。
- 验签算法 `SHA256withRSA`，验签公钥随 APK 内置于 `assets/anshou_public_key.pem`（X.509 SubjectPublicKeyInfo），**与指令包同一信任根**；签名私钥不进客户端与公开仓。`key_id` 参与签名串，便于后续换钥。
- `payload` 只是对包内容的冗余摘要（便于服务端审计），端侧**实际生效以包内文件为准**，不直接执行 payload。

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

## 3. 下发接口

基址来自「我的 → 回传地址」配置（`HttpsUploader.url()`，只认 `https://`，总工后续下发），与回传上报同源：

| 端点 | 方法 | 请求头 | 响应 |
|---|---|---|---|
| `{base}/hotupdate/manifest/{type}` | GET | `X-Anshou-Signature`，`X-Anshou-Schema: anshou.hotupdate.v1` | 上节的 manifest JSON（含 `version` 与 `files[]`） |
| `{base}/hotupdate/package/{sha256}` | GET | 同上 | zip 二进制流，`sha256` 与 manifest 的 `package_sha256` 一致 |

- `X-Anshou-Signature` = `HmacSHA256(请求 URL, upload_sign_key)` 的 Base64；密钥只存设备私有 `SharedPreferences(channel_config).upload_sign_key`，不进仓库、日志、界面与回传 JSON。
- 端侧入口：`HotUpdate.checkAndApply(context, type)`（单类）、`HotUpdate.checkAll(context)`（三类依次）、`HotUpdate.applyLocalZip(context, type, bytes)`（离线导入验收）、`HotUpdate.rollback(context, type)`（显式回滚）、`HotUpdate.status(context)`（版本号与清单人话摘要）。「我的 → 热更新检查」在后台线程调用 `checkAll`，结果回主线程显示。

## 4. 流水线与失败回滚（写死顺序）

1. **下载**：GET manifest → 解析并验签 → `version <= activeVersion` 则跳过 → GET 包体 → 核 `package_sha256`。
2. **验签**：读包内 `manifest.json`，核 `schema`/`type`/`version`/`issuedAt`/`ttlHours`/`key_id`/`files`/`payload` 的规范化串，用内置 RSA 公钥 `SHA256withRSA` 验签；失败即丢弃，**绝不把未验签包切到 active**。
3. **解压**：`ZipInputStream` 逐条目写入 `staging-<version>/`；禁止 `..`、绝对路径、目录穿越；`files[]` 逐项核对 sha256 与 size。
4. **切换**：`active` → `previous`（旧 previous 先删），`staging` → `active`，用目录重命名完成原子切换；写 `version_<type>` / `prev_version_<type>`，然后跑该类包的**生效动作**（规则写 `GuardRules`/`EntertainmentApps`/排除通道，台词与媒体只做读取校验）。
5. **失败回滚**：上述任一步抛错 → 删 `staging`，若 active 已丢失则用 previous 恢复，失败原因写 `error_<type>` 与守护层日志；**生效动作失败也调用 `rollback()` 把 active/previous 换回并重新应用上一版效果**。`rollback()` 可手动调用，把当前版移出、previous 恢复为 active、重新生效。

所有阶段事件写守护层日志（含「验签·解压·清单·切换通过，上一版可回滚」与失败原因），可在「我的 → 日志导出」与回传 JSON 的日志摘要里看到。

## 5. 本轮范围与验收

**已做**：统一流水线（下载/验签/解压/切换/回滚）、版本号单调与三类包清单核对、规则包生效动作、台词包六条文字覆盖、媒体包六条音频与形象图/视频同名覆盖、版本号与清单人话状态页、「我的 → 热更新检查」后台触发、本地 zip 导入验收入口、包内信任根与指令包统一、完整文档与 CODEMAP 同步。

**未做**：服务端三个端点（通道地址待总工下发）、真实包体签发的示例 zip（签名私钥不进仓库）、自动定时拉取（当前为手动 / 后续接 ntfy 唤醒）、媒体包 manifest RSA 验签之外的服务端 HMAC 头强校验强制开关、规则包验签回滚后的跨包依赖事务（三类包各自独立回滚）。

验收建议：
1. 「我的 → 规则包版本」与「热更新检查」页显示三类包版本与文件清单；地址未配置时点「检查并更新」应给「通道地址未下发，暂不能热更新（本地版本不变）」，界面不卡顿。
2. 通道地址下发后，构造 `version=1` 的媒体包（六条 mp3 + png + mp4）、台词包（六句）、规则包（阈值/模式/名单）：依次检查更新，拦截页六条台词轮换、媒体层摘要写「媒体包已就绪 / 媒体包视频」，管控页阈值与名单同步变化。
3. 故意改坏包内任一文件的 sha256、把 `version` 改回 1、或替换签名字节：三类包都应被拒，守护日志写失败原因，`active` 版本与界面不变（**失败回滚**）；把规则包 `rules.json` 写坏触发「生效失败，已回滚到 vN」。
4. 再发 `version=2` 正常包 → 生效后调用 `rollback()` 或手动恢复，确认 `previous` 的旧版效果重新生效。
5. 覆盖安装 v0.1.10 后，`filesDir/hotupdate/` 下的 active/previous 与版本号应保留（不卸载、不清数据）。
