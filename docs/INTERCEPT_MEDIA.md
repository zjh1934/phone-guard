# 安守 拦截页媒体包格式与下发接口（v0.1.8 骨架 / v0.1.10 固定层台词轮换与视频位）

拦截页骨架：**全屏琳琳形象区 + 台词文字区 + 三按键**（申请解锁 / 打开口令匣 / 知道了）。媒体分三层，固定层三条台词音频与形象视频的播放逻辑、轮换与降级已在 v0.1.10 接通；**音频/视频文件由总工稍后经仓库下发**，网络下发接口仍只在 `docs` 与代码中预留。

## 1. 三层媒体

| 层 | 标识 | 落点 | 当前状态 |
|---|---|---|---|
| 固定层预置 | `fixed` / `fixed_video` | APK 内 `res/drawable/ic_linlin_placeholder.xml`（蓝色圆形底 + 简化人像轮廓）、`res/values/strings.xml` 的 `intercept_line_1/2/3`（三条台词）、**`app/src/main/assets/media/fixed/`** 的三条音频与一条视频下发位 | **已落地逻辑**：三条台词与音频槽位按 1→2→3→1 轮换；有固定层视频播视频，无视频显示固定层图；音频文件缺失静默。文件由总工经仓库下发，本轮不放二进制素材 |
| 个性化音频缓存 | `personalized_audio_cache` | `filesDir/media/audio/`，扩展名 `.mp3/.m4a/.aac/.ogg/.wav` | **已落地**：与固定层**同名文件优先于固定层音频**；音频经**听本中继**下发，网络闭环下轮接 |
| 个性化视频下发 | `personalized_video_delivery` | `filesDir/media/video/`，扩展名 `.mp4/.webm/.3gp` | **已落地**：有文件则由 `VideoView` 覆盖形象区并循环播放；播放失败自动回固定层图并写守护日志。下发、验签、回滚下轮接 |

**固定层预留位**（`app/src/main/assets/media/fixed/`，文件名写死，见同目录 `README.md`）：

| 文件名 | 用途 | 对应代码 |
|---|---|---|
| `line_01.mp3` | 第 1 条台词音频（`rest-reminder-01`） | `InterceptMedia.FIXED_LINES[0]` |
| `line_02.mp3` | 第 2 条台词音频（`rest-reminder-02`） | `InterceptMedia.FIXED_LINES[1]` |
| `line_03.mp3` | 第 3 条台词音频（`rest-reminder-03`） | `InterceptMedia.FIXED_LINES[2]` |
| `linlin_portrait.mp4` | 固定层预置形象视频 | `InterceptMedia.FIXED_VIDEO_FILE` |

选层顺序：形象区 `个性化视频下发 > 固定层预置视频 > 固定层预置图`；台词音频 `个性化缓存同名文件 > 固定层预置 > 静默`。每次拦截 `selectLine()` 推进一次轮换（游标存设备私有 `SharedPreferences(intercept_media)`），台词文字与音频共用同一条目；**文件未下发时台词照常显示、音频静默**，不报错、不发声。页面下方一行人话摘要（`intercept_media_state`）说明形象层、台词序号与音频状态；各层事件写守护层日志。

端侧落点：`InterceptMedia.kt`（三条清单 `FIXED_LINES`、`selectLine()`、`dialogueText()`、`audioState()`、`stageVideo()`、`stageLayer()`、`playLineAudio()`、`releasePlayer()`、`layerSummary()`；`MediaDelivery` 对象留接口）、`InterceptActivity.kt`（台词轮换只推进一次、`bindMediaLayers()` 形象区绑定与失败回退）、`activity_intercept.xml`（`interceptStage` / `interceptPortrait` / `interceptVideo` / `interceptStageHint`）。

## 2. 媒体包格式 `anshou.media.v1`

一个媒体包 = 一份 **manifest JSON** + 若干媒体文件；manifest 与文件都按内容摘要（`sha256`）寻址，便于缓存去重。`fixed` 段声明固定层三条台词与视频位（**经仓库下发**，不走网络 manifest 覆盖）；`audio` / `video` 段为个性化下发预留。示范（示例摘要为占位，不是真实素材）：

```json
{
  "schema": "anshou.media.v1",
  "version": 1,
  "issuedAt": 1730000000000,
  "ttlHours": 168,
  "fixed": {
    "channel": "repo-asset",
    "assetDir": "assets/media/fixed/",
    "lines": [
      { "lineId": "rest-reminder-01", "audio": "line_01.mp3", "dialogueText": "先歇一会儿吧，别一直刷了，去干点别的也很好。" },
      { "lineId": "rest-reminder-02", "audio": "line_02.mp3", "dialogueText": "已经刷挺久啦，站起来动一动，喝口水再回来。" },
      { "lineId": "rest-reminder-03", "audio": "line_03.mp3", "dialogueText": "今天给自己留点时间，先把该做的事做完吧。" }
    ],
    "portraitVideo": "linlin_portrait.mp4",
    "portraitImage": "ic_linlin_placeholder"
  },
  "audio": {
    "file": "rest-reminder-01.mp3",
    "sha256": "<64 hex>",
    "mime": "audio/mpeg",
    "durationMs": 4200,
    "channel": "tingben-relay"
  },
  "video": {
    "file": "linlin-rest-01.mp4",
    "sha256": "<64 hex>",
    "mime": "video/mp4",
    "width": 720,
    "height": 1280
  },
  "signature": {
    "algorithm": "SHA256withRSA",
    "value": "<base64>",
    "keyId": "media-signing-01"
  }
}
```

字段约定：
- `schema` 固定 `anshou.media.v1`；`version` 单调递增，端侧只接受比当前缓存版本大的包，拒绝或失败时**回滚到上一版**（与规则包验签回滚同一纪律）。
- `issuedAt` / `ttlHours` 决定有效期；过期包不落盘、不播放。
- `fixed.channel` 写 `repo-asset`：三条台词、三条音频与形象视频由**总工经仓库下发**到 `fixed.assetDir`，随 APK 打包、无网可用，不受任何下发覆盖。`fixed.lines[]` 的 `lineId` / `audio` / `dialogueText` 与 `InterceptMedia.FIXED_LINES`、`intercept_line_1/2/3` 一一对应，顺序即轮换顺序。
- `audio.channel` 写 `tingben-relay`：**个性化音频走听本中继下发**，落到 `filesDir/media/audio/` 缓存；台词音频播放只认本地缓存与固定层预置，不联网取。
- `video` 为个性化视频下发，验签后落 `filesDir/media/video/`。
- `signature` 字段本轮**预留**：`SHA256withRSA` 验签公钥/验签与发布私钥的信任根下轮接（与 `docs/COMMAND_PACKET.md` 的指令包签名体系分开，媒体包独立 keyId）。**本轮端侧不校验签名，也不下载任何文件。**

## 3. 下发接口（预留，下轮接）

地址来自「我的 → 回传地址」的配置（`HttpsUploader.url()`，https:// 开头，总工后续下发），与回传上报同源：

| 端点 | 方法 | 说明 |
|---|---|---|
| `{base}/media/manifest` | GET | 取当前媒体包 manifest；请求头带签名头，响应体为 JSON |
| `{base}/media/file/{sha256}` | GET | 按内容摘要取媒体文件，二进制流；端侧校验 sha256 与 manifest 一致才落盘 |

- 签名头：`X-Anshou-Signature`，值与回传上报的 HMAC 签名头同一套约定（`docs/ARCHITECTURE.md` 回传链路）；媒体包自身的 RSA 签名在 manifest 内。
- 端侧接口落点：`MediaDelivery.manifestUrl(base)` / `fileUrl(base, sha256)` / `status(context)`；本轮 `status()` 只返回人话「通道未连接，媒体包待下发」或「通道地址已配置，媒体包下发接口下轮接」。
- 校验顺序（下轮实现，写死口径）：`schema`/`version` → `issuedAt`/`ttlHours` → manifest RSA 验签 → 逐文件 sha256 → 落盘到对应层目录 → 更新当前版本；任一步失败即丢弃并保留上一版，失败原因写守护层日志。
- 固定层预置不受任何下发影响；音频缓存与视频下发互不阻塞，任一层缺失都不影响拦截页的查看与申请。

## 4. 本轮范围与验收

**v0.1.10 已做**：三条固定台词与音频槽位（`FIXED_LINES`）、`selectLine()` 轮换与持久化、按条目的音频解析（缓存同名 > 固定层 assets > 静默）、`MediaPlayer` 播放/自动释放/`AssetFileDescriptor` 关闭、固定层形象视频位（`assets/media/fixed/linlin_portrait.mp4` 复制到私有目录供 `VideoView` 播放）、三层选层与视频 `setOnErrorListener` 失败回退、媒体层人话摘要与守护日志、拦截页台词随轮换显示；CI 模拟器截图 `force-stop` 后重截并做五图哈希自检。

**本轮未做**：三条固定音频与形象视频的**二进制文件**（总工稍后经仓库下发）、听本中继网络下发、manifest 验签与回滚、个性化台词覆盖、VIP/回执类业务；界面按键仍只做查看与申请。

验收建议：
1. 装本版 APK，连触发三次拦截（或用「我的 → 测试拦截」）：台词文字依次显示三条人话，媒体层摘要依次写「台词：第 1/2/3 条 · 音频：暂无文件，静默」；形象区显示固定层预置图与「视频素材待下发」提示，全程静默、无报错。
2. 总工把 `line_01~03.mp3` 放进仓库 `app/src/main/assets/media/fixed/` 再发版：对应拦截应播放该条音频，媒体层摘要变「固定层预置」，守护日志有播放记录；把同名文件放进 `filesDir/media/audio/` 则优先播缓存版。
3. 总工把 `linlin_portrait.mp4` 放进同目录再发版：形象区应循环播放视频、提示变「固定层预置视频」；删除视频或把一份 `.mp4` 放进 `filesDir/media/video/` 可分别验证回退到图 / 个性化视频优先。
4. 三个小键：申请解锁提交申请并写指令层日志；打开口令匣进入独立页；知道了关闭拦截页。
5. CI 截图脚本末尾打印五张图的 sha256，并断言 `intercept` 与 `mine` 哈希不同；workflow 另有一步下载 v0.1.9 五页附件做同样的撞图核实。
