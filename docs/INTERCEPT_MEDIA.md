# 安守 拦截页媒体包格式与下发接口（v0.1.8 骨架 / v0.1.10 轮换 / v0.1.11 热更新）

拦截页：**全屏琳琳形象区 + 台词文字区 + 三按键**（申请解锁 / 打开口令匣 / 知道了）。媒体分层与六条台词的播放逻辑、轮换、降级已落地；**统一热更新格式、版本号、清单与下发接口以 `docs/HOT_UPDATE.md` 为准**（本文件保留媒体层语义与文件名约定）。音频/视频二进制文件可由媒体包热更新下发，不发版也能换；也可由总工经仓库放到 `app/src/main/assets/media/fixed/` 随 APK 预置。

## 1. 分层与优先级

| 层 | 标识 | 落点 | 当前状态 |
|---|---|---|---|
| 固定层预置 | `fixed` / `fixed_video` | APK 内 `res/drawable/ic_linlin_placeholder.xml`、`res/values/strings.xml` 的 `intercept_line_1..6`、**`app/src/main/assets/media/fixed/`** 的六条音频与一条视频下发位 | 已落地逻辑：六条台词与音频槽位按 1→6→1 轮换；有固定层视频播视频，无视频显示固定层图；音频文件缺失静默 |
| **媒体包热更新（v0.1.11）** | `media_pack` | `filesDir/hotupdate/media/active/`（下载→验签→解压→切换，失败回滚 `previous`） | **已落地**：六条音频 `line_01..06.mp3`、形象图 `linlin_portrait.png`（或 `.jpg`）、形象视频 `linlin_portrait.mp4` 同名覆盖，无需发版 |
| 个性化音频缓存 | `personalized_audio_cache` | `filesDir/media/audio/`，扩展名 `.mp3/.m4a/.aac/.ogg/.wav` | 已落地：听本中继下发预留，同名文件低于媒体包、高于固定层 |
| 个性化视频下发 | `personalized_video_delivery` | `filesDir/media/video/`，扩展名 `.mp4/.webm/.3gp` | 已落地：有文件则由 `VideoView` 覆盖形象区并循环播放；失败自动回固定层图 |

**选层顺序**：形象区 `媒体包视频 > 个性化视频下发 > 固定层预置视频 > 固定层预置图`；台词音频 `媒体包同名 > 个性化缓存同名 > 固定层预置 > 静默`；台词文字 `台词包六条 > 固定层 intercept_line_N`。无视频显示图、无音频静默、无台词包用固定层文字；任一层缺失都不影响拦截页的查看与申请。

**固定层预留位**（`app/src/main/assets/media/fixed/`，文件名写死，见同目录 `README.md`）：

| 文件名 | 用途 | 对应代码 |
|---|---|---|
| `line_01.mp3` … `line_06.mp3` | 六条台词音频（`rest-reminder-01..06`） | `InterceptMedia.FIXED_LINES[0..5]` |
| `linlin_portrait.mp4` | 固定层预置形象视频 | `InterceptMedia.FIXED_VIDEO_FILE` |

媒体包同名文件（见 `docs/HOT_UPDATE.md` §2.3）在 `filesDir/hotupdate/media/active/` 里，优先级更高；台词轮换游标存设备私有 `SharedPreferences(intercept_media)`，每次拦截 `selectLine()` 推进一次，台词文字与音频共用同一条目。页面下方 `intercept_media_state` 显示「形象层 · 台词第 N 条 · 音频状态」人话摘要；各层事件写守护层日志。

端侧落点：`InterceptMedia.kt`（六条 `FIXED_LINES`、`selectLine()`、`dialogueText()`、`audioState()`、`stageVideo()`、`hotPortraitImage()`、`playLineAudio()`、`releasePlayer()`、`layerSummary()`）、`HotUpdate.kt`（媒体包文件读取与流水线）、`InterceptActivity.kt`（一次轮换 + 形象区绑定与失败回退）、`activity_intercept.xml`。

## 2. 媒体包 `anshou.media.v1`

媒体包是 `docs/HOT_UPDATE.md` 三类包之一，manifest 信封（`schema` / `type=media` / `version` / `issuedAt` / `ttlHours` / `package_sha256` / `files[]` / `payload` / `signature` / `key_id`）与规范化签名串、zip 包体、逐文件 sha256 清单、版本单调与失败回滚均按该文档执行。

`payload` 可带媒体语义摘要（示例，签名与摘要均为占位）：

```json
{
  "schema": "anshou.media.v1",
  "type": "media",
  "version": 3,
  "payload": {
    "lineIds": ["rest-reminder-01", "rest-reminder-02", "rest-reminder-03",
                "rest-reminder-04", "rest-reminder-05", "rest-reminder-06"],
    "portraitImage": "linlin_portrait.png",
    "portraitVideo": "linlin_portrait.mp4"
  },
  "files": [
    { "name": "line_01.mp3", "sha256": "<64 hex>", "size": 42000 },
    { "name": "linlin_portrait.png", "sha256": "<64 hex>", "size": 88000 },
    { "name": "linlin_portrait.mp4", "sha256": "<64 hex>", "size": 1200000 }
  ]
}
```

- 端侧**实际生效以包内文件为准**，`payload` 只作审计摘要；`files[]` 逐项核对 sha256 与 size，缺文件不报错（降级到下一层）。
- 签名 `SHA256withRSA` 用 APK 内置公钥 `assets/anshou_public_key.pem`（与指令包同一信任根），私钥不进客户端与公开仓。
- `version` 单调递增、只接受比 `activeVersion` 大的包；切换失败或生效失败自动回滚到 `previous`。

## 3. 下发接口

基址来自「我的 → 回传地址」配置（只认 https://，总工后续下发），与回传上报同源：

| 端点 | 方法 | 说明 |
|---|---|---|
| `{base}/hotupdate/manifest/media` | GET | 取媒体包 manifest（版本号 + 文件清单 + `package_sha256`） |
| `{base}/hotupdate/package/{sha256}` | GET | 按内容摘要取 zip 包体 |

请求头 `X-Anshou-Signature` = `HmacSHA256(URL, upload_sign_key)` 的 Base64，另有 `X-Anshou-Schema: anshou.hotupdate.v1`；密钥只存设备私有配置。端侧入口 `HotUpdate.checkAndApply(context, PackType.MEDIA)` / `HotUpdate.applyLocalZip()` / `HotUpdate.rollback()`；「我的 → 热更新检查」统一触发三类包。旧 `MediaDelivery` 对象保留 `{base}/media/manifest` 与 `{base}/media/file/{sha256}` 作为听本中继个性化音频的**接口预留**，不与热更新通道混用。

## 4. 本轮范围与验收

**v0.1.11 已做**：媒体包六条台词音频与形象图/视频的同名覆盖、版本号与清单、验签解压切换回滚、媒体层摘要与守护日志、台词包六条文字覆盖、规则包名单/阈值/模式生效、CI 五页截图与撞图自检延续。

**未做**：媒体包二进制示例 zip（签名私钥不进仓库）、服务端端点（地址待下发）、听本中继网络闭环、个性化台词以外的 VIP/回执类业务；界面按键仍只做查看与申请。

验收建议：
1. 装本版 APK，连触发六次拦截（或「我的 → 测试拦截」）：台词文字依次显示六条人话，媒体层摘要依次写「台词：第 1…6 条 · 音频：暂无文件，静默」；形象区显示固定层图与「视频素材待下发」提示，全程静默、无报错。
2. 「我的 → 规则包版本 / 热更新检查」显示三类包版本与文件清单；地址未下发时检查更新给「通道地址未下发，暂不能热更新（本地版本不变）」。
3. 通道地址下发后，依次下发台词包（六句）、媒体包（六条 mp3 + png/mp4）、规则包（阈值/模式/名单）：拦截页轮换文字与音频、形象区视频、管控页阈值与名单应同步变化，无需发版。
4. 故意改坏包内文件 sha256、`version` 回退、替换签名：包应被拒，`active` 版本与界面不变，守护日志写失败原因（**失败回滚**）；`HotUpdate.rollback()` 可手动恢复到上一版。
5. 三个小键：申请解锁提交申请并写指令层日志；打开口令匣进入独立页；知道了关闭拦截页。
