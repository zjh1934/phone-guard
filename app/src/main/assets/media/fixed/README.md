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
- R27 成品：已放入 `linlin_portrait.mp4`（6 秒竖屏、H.264 Baseline + AAC-LC、中文标题与轻音），随 APK 打包、无网可播；`InterceptMedia.fixedVideo()` 复制到应用私有目录供 `VideoView` 按路径播放，APK 升级换素材按文件大小重拷。播完切循环垫底（有 `linlin_loop.mp4` 则用之，否则主视频循环），形象视频出错才降级为固定层静态图。
- 台词音频文件仍未提供：文件缺失时台词文字照常、音频静默，不报错不发声；后续可由媒体包热更新同名补齐，不需要发 APK。
