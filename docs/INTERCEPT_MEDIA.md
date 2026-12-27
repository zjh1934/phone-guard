# 安守 拦截页媒体包格式与下发接口（v0.1.8）

拦截页骨架：**全屏琳琳形象区 + 台词文字区 + 三按键**（申请解锁 / 打开口令匣 / 知道了）。媒体分三层，本轮只落骨架、目录约定、选层与台词音频播放；**琳琳形象素材与个性化媒体包下轮下发**，网络下发接口本轮只在 `docs` 与代码中预留。

## 1. 三层媒体

| 层 | 标识 | 落点 | 本轮状态 |
|---|---|---|---|
| 固定层预置 | `fixed` | APK 内 `res/drawable/ic_linlin_placeholder.xml`（蓝色圆形底 + 简化人像轮廓占位图）、`R.string.intercept_linlin_line`（默认台词） | **已落地**：无网可用，永不被下发覆盖；素材下轮替换 |
| 个性化音频缓存 | `personalized_audio_cache` | `filesDir/media/audio/`，扩展名 `.mp3/.m4a/.aac/.ogg/.wav` | **已落地目录与播放**：拦截时按文件名取第一份可用音频用 `MediaPlayer` 播放；**无缓存音频则静默**（不发声、不报错、不打扰）。音频经**听本中继**下发，网络闭环下轮接 |
| 个性化视频下发 | `personalized_video_delivery` | `filesDir/media/video/`，扩展名 `.mp4/.webm/.3gp` | **已落地视频位**：有文件则由 `VideoView` 覆盖形象区并循环播放；播放失败自动回固定层预置并写守护日志。下发、验签、回滚下轮接 |

选层顺序：形象区 `个性化视频下发 > 固定层预置`；台词音频 `个性化音频缓存 > 静默`。页面下方一行人话摘要（`intercept_media_state`）说明当前媒体层，便于验收核对；各层事件写守护层日志。

端侧落点：`InterceptMedia.kt`（目录、选层、`playLineAudio()`、`releasePlayer()`、`layerSummary()`）、`MediaDelivery.kt` 同文件对象（接口预留）、`InterceptActivity.bindMediaLayers()`（形象区绑定、视频失败回退）、`activity_intercept.xml`（`interceptStage` / `interceptPortrait` / `interceptVideo` / `interceptStageHint`）。

## 2. 媒体包格式 `anshou.media.v1`

一个媒体包 = 一份 **manifest JSON** + 若干媒体文件；manifest 与文件都按内容摘要（`sha256`）寻址，便于缓存去重。示范（示例摘要为占位，不是真实素材）：

```json
{
  "schema": "anshou.media.v1",
  "version": 1,
  "issuedAt": 1730000000000,
  "ttlHours": 168,
  "portrait": {
    "lineId": "rest-reminder-01",
    "dialogueText": "先歇一会儿吧，别一直刷了，去干点别的也很好。"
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
- `portrait.dialogueText` 覆盖固定层台词（`InterceptMedia.dialogueText()` 下轮改为读 manifest，当前返回预置字符串）。
- `audio.channel` 写 `tingben-relay`：**个性化音频走听本中继下发**，落到 `filesDir/media/audio/` 缓存；台词音频播放只认本地缓存，不联网取。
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

**本轮已做**：占位形象矢量、默认台词、三层目录与选层、视频位与失败回退、台词音频 `MediaPlayer` 播放/自动释放/无音频静默、媒体层人话摘要与守护日志、CI 模拟器拦截页截图（`anshou-v0.1.8-intercept.png`）。

**本轮未做**：琳琳形象正式素材、个性化音频与视频文件、听本中继网络下发、manifest 验签与回滚、个性化台词覆盖、VIP/回执类业务；界面按键仍只做查看与申请。

验收建议：
1. 装本版 APK，触发一次拦截（或用「我的 → 测试拦截」）：形象区显示占位图与「固定层预置」提示，台词为预置一句人话，页面下方媒体层摘要写「形象：固定层预置 · 台词音频：暂无缓存，静默」。
2. 三个小键：申请解锁提交申请并写指令层日志；打开口令匣进入独立页；知道了关闭拦截页。
3. 手动把一份 `.mp3` 放进 `filesDir/media/audio/`（需 root/设备文件访问）后再次拦截：台词音频应播放，媒体层摘要变「缓存已就绪」，守护日志有播放记录；删除音频后再次拦截应恢复静默且无报错。
4. 检查 v0.1.8 Release 附件与 Actions artifact 中的五张截图（状态 / 管控 / 指令 / 我的 / 拦截）。
