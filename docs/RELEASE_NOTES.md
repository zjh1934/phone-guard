# 安守 发版说明

本文件是 CI 自动发布 Release 的说明正文；版本号由 CI 从 `v0.1.0` 起按补丁位递增，与 Release tag 对齐。

## 本版变化（v0.1.5）

- **底栏同排修正（FluxDown）**：白胶囊 `layout_width=0dp` + `layout_weight=1` 占满剩余宽度，蓝色圆球作为同一行右侧子项（`gravity=center_vertical`、与胶囊同为 6dp elevation）；删除孤立浮起 FAB 遗留的 100dp 底边距尺寸。点按=申请解锁，长按=在圆球上方「上行弹出」三项菜单（申请解锁 / 输入特权口令 / 查看今日守护），`PopupWindow.showAsDropDown` 负 y 偏移实现。
- **今日娱乐时长口径修正**：旧实现 `queryUsageStats(INTERVAL_DAILY, 今日0点, now)` 累加桶级 `totalTimeInForeground`，桶边界由系统日历日切分，与窗口相交的昨日/跨日桶时长会被计入，出现「上午 10 点显示 5 小时 36 分」。改为官方 `queryEvents(begin, end)` 逐事件合并：硬窗口 `[今日本地 0 点 00:00:00.000, 当前时刻]`，事件时间戳 clamp 到窗口，`ACTIVITY_RESUMED` / `ACTIVITY_PAUSED` 按包名配对相加，末尾仍在前台的包计到「当前」；只累加 `EntertainmentApps.effective()` 命中的包，分钟向下取整。完整口径写进 `STATUS.md`。
- **改名查漏**：`<application>` 与 `.MainActivity` 的 `android:label` 均显式指向 `@string/app_name`（安守），覆盖桌面显示名、系统应用名单/最近任务、关于页、日志导出标题与文件名；`GuardApp` 启动时把 PackageManager 实际解析出的应用显示名写入守护层日志，可用日志导出核对。包名 `com.zjh1934.phoneguard` 与英文仓名不变。
- **娱乐名单自动化（哥哥定案）**：内置 20 个常见娱乐包名表默认生效拦截，不再等用户勾选；`InstalledAppCatalog` 自动检测已安装应用，按 Android 官方 `ApplicationInfo.category` 的游戏 / 视频 / 社交三类 + 包名与应用名关键词兜底分类，自动识别结果与全量清单存 `filesDir/catalog/installed-apps.txt` 并写守护层日志；`CatalogChannel.submit()` 为回传接口预留，通道未连接时把清单存为 `catalog/pending-upload.txt` 待回传。用户勾选页降为「补充调整」，`effective() = 内置表 ∪ 自动识别 ∪ 用户补充`。Muse、安守自身、桌面、电话、短信、系统设置永不拦截。Manifest 增 `QUERY_ALL_PACKAGES` 与 `<queries>` 保证 Android 11+ 可枚举已装应用。
- **CI 模拟器四页截图**：发版流水线新增 `emulator-screenshots` job —— ubuntu runner 放开 `/dev/kvm`，官方 `system-images;android-35;google_apis;x86_64` 镜像 + `pixel_5` 启动，装 Release APK 后用 `uiautomator dump` 定位页签并 `screencap` 截状态 / 管控 / 指令 / 我的四页，文件名 `anshou-<版本>-<页>.png`；同时上传 Actions artifact 与 Release 附件。借鉴 `reactivecircus/android-emulator-runner`（MIT）与 Android 官方 emulator/adb/uiautomator，来源见 `CODEMAP.md`。
- **沿用能力**：相对锁拦截与永不拦截白名单、特权口令本地规则与 30 分钟豁免、首页高频布局、抽查截图、三层本地日志与 14 天环形保留、日志导出分享、指令记录列表；自动发版、固定发布签名与同签名同包名验证不变。

## 真机验证清单（安装本 APK 后逐项确认）

1. 从本 Release 的 Assets 下载 `phone-guard-v0.1.5.apk` 并安装成功；**覆盖安装 v0.1.4，不卸载、不清数据**，确认娱乐名单补充调整项、日志与豁免状态等本地数据保留。
2. 桌面显示名、系统应用名单 / 最近任务、关于页、日志导出均显示「安守」；守护层日志导出里有「应用显示名：安守」记录。
3. 白胶囊占满整行剩余宽度，蓝色圆球紧贴右侧且与胶囊同一水平线（无浮在底栏上方的圆球）；点按弹出申请解锁说明，长按在圆球上方弹出三项菜单。
4. 上午任意时刻查看状态页「今日娱乐时长」，数值不超过「0 点到当前」的实际使用时长，不再出现跨日累计；授予使用情况访问后打开娱乐应用若干分钟，数值按事件合并口径增长。
5. 不勾选任何应用，直接打开内置表 / 自动识别为游戏、视频、社交娱乐类的应用，仍被守护拦截并拉起安守提示页；管控页显示「内置 20 项 + 自动识别 N 项已默认管控」，「补充调整」只作额外增删。
6. Muse 应用（如 `com.facebook.stella`）、安守自身、系统桌面、电话、短信、系统设置打开时均不被拦截；日志导出的守护层可见自动应用清单与拦截记录。
7. 其余沿用能力：特权口令 30 分钟豁免、首页高频布局、守护抽查截图、指令记录列表、日志导出分享 txt、下拉刷新与一步到位引导。
8. 用 `apksigner verify --print-certs` 比对 v0.1.4 与 v0.1.5 证书 SHA-256 与 `docs/SIGNING.md` 记录一致（同签名同包名前提）。
9. 在本 Release 的 Assets 或对应 Actions artifact 中可见四张带版本号的页面截图（状态 / 管控 / 指令 / 我的），作为第三方视角验收材料。

> 服务端下发的口令验签、清单/抽查自动回传、指令通道与规则包验签回滚尚未接入；本 APK 的用户界面只做查看与申请。
