# 安守 拦截页 · 固定层预置媒体预留位

本目录是**固定层预置**的三条台词音频与一条形象视频的仓库下发位（v0.1.10 接播放逻辑与轮换，音频/视频文件由总工稍后经仓库下发）。

| 文件名 | 用途 | 对应代码 |
|---|---|---|
| `line_01.mp3` | 第 1 条固定台词音频（`rest-reminder-01`） | `InterceptMedia.FIXED_LINES[0]` |
| `line_02.mp3` | 第 2 条固定台词音频（`rest-reminder-02`） | `InterceptMedia.FIXED_LINES[1]` |
| `line_03.mp3` | 第 3 条固定台词音频（`rest-reminder-03`） | `InterceptMedia.FIXED_LINES[2]` |
| `linlin_portrait.mp4` | 固定层预置形象视频 | `InterceptMedia.FIXED_VIDEO_FILE` |

约定：
- 文件名固定，不得改名；三条台词文本在 `res/values/strings.xml` 的 `intercept_line_1/2/3`，与音频一一对应。
- 每次拦截按「第 1 → 2 → 3 → 1」轮换台词与音频条目，轮换游标存设备私有 `SharedPreferences(intercept_media)`；**文件缺失时台词文字照常显示、音频静默**，不报错、不发声。
- 个性化音频（听本中继下发）落到 `filesDir/media/audio/`，同名文件优先于本目录的固定层音频；个性化视频下发落到 `filesDir/media/video/`，优先于本目录的固定层视频。
- 媒体包格式 `anshou.media.v1` 与下发接口见 `docs/INTERCEPT_MEDIA.md`；本目录文件随 APK 打包、无网可用，不受任何下发覆盖。
- R27 成品已把仓库 `media/intercept/` 的真素材接进来，随 APK 打包、无网可播：
  `line_01.mp4`（intercept-line1-v3）、`line_02.mp4`（round1-10s）、`line_03.mp4`（round2-10s）、
  `line_04.mp4`（round3-10s）、`line_05.mp4`（round5-5s）按六条台词轮换取用（第 6 条复用第 1 条），
  `linlin_loop.mp4`（锁屏《在呢》）作播完后的循环垫底；`linlin_portrait.mp4` 保留为最终兜底短片。
  均为 768×1344 竖屏 H.264 + AAC-LC，`VideoView` 按应用私有目录路径解码播放（`InterceptMedia.fixedVideo()` 从 assets 复制，按大小判断重拷，APK 升级换素材不被旧缓存盖住）；出错才降级固定层图。
- 层级：媒体包热更新同名文件 > 个性化视频下发 > 固定层预置。换视频走 L2 媒体包，不需要发 APK。
- 台词音频文件仍未提供：文件缺失时台词文字照常、音频静默，不报错不发声；后续可由媒体包热更新同名补齐。
