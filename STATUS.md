# STATUS · 工程状态

更新时间：2026-12-27（Asia/Shanghai）
当前阶段：**第五轮：琳守命名与 Logo、正式图标、今日娱乐时长、本地日志系统 —— 本轮收工**
本轮交付物：**Release `v0.1.3` 已发布 —— https://github.com/zjh1934/phone-guard/releases/tag/v0.1.3 ，APK 直链 https://github.com/zjh1934/phone-guard/releases/download/v0.1.3/phone-guard-v0.1.3.apk**

## 做了什么

- **发版链路本轮实跑**：收工提交带 `[release]` → CI 成功 → 从已有 `v0.*` tag 自动递增（`v0.1.2` → `v0.1.3`）、打 tag、创建 GitHub Release 并上传 `phone-guard-v0.1.3.apk`（2,639,662 字节）；成功 CI run **https://github.com/zjh1934/phone-guard/actions/runs/51982656927** （两个 job 全 success）；正文取 `docs/RELEASE_NOTES.md`。用户只从 Releases 页下包。
- **中文名『琳守』**：桌面显示名（`app_name`）、关于页（`mineAboutValue` 显示「琳守 v0.1.3」）、README 标题同步；包名 `com.zjh1934.phoneguard` 与英文仓名 `phone-guard` 不变。
- **Logo 与启动图标**：圆角盾牌轮廓内嵌一颗心、心尖化作锁孔，蓝白配色；矢量自适应图标前景/背景（`ic_launcher_foreground.xml` / `ic_launcher_background.xml`）+ `mipmap-anydpi-v26` 自适应图标 + 默认密度 PNG，全部用代码绘制；192/96/48px 效果图自检小尺寸可辨认。
- **正式页签图标**：状态=盾牌、管控=锁、指令=纸飞机、我的=人像，自绘线性矢量，不再使用几何图形图标；主操作键蓝底白锁图标。
- **界面语言清理**：清除全应用旧版状态类措辞（含文案、注释与文档），未接入功能改用人话状态（「通道未连接」「暂无规则包」「暂无指令记录」「需要开启使用情况访问」）；移除四页顶部搜索框与不再使用的搜索/日志抽屉资源。
- **主操作键语义写死**：蓝色圆形键内放锁图标，点击弹出底部抽屉「立即锁机 / 申请解锁 / 专注模式」；本轮只做 UI 与点击反馈（Toast + 指令层日志 + 锁机界面），管控业务下一轮接入。
- **今日娱乐时长真实化**：`UsageStatsReader` 用 `UsageStatsManager.queryUsageStats(INTERVAL_DAILY, 今日0点, 当前)` 累加娱乐类应用 `totalTimeInForeground`；内置 20 个常见娱乐应用包名表（`EntertainmentApps.BUILT_IN`，完整清单与口径写在 `CODEMAP.md`）；当前管控模式显示「日常」。
- **本地日志系统落地**：`LocalLog` 指令 / 守护 / 崩溃三层写入 `filesDir/logs/`，按天分文件、环形保留 14 天（`GuardApp` 启动与导出前清理）；守护层记录权限状态变化与应用启动，崩溃层由 `GuardApp` 未捕获异常处理器写入；「我的 - 日志导出」合并三层文本到 `cacheDir/export/`，经 AndroidX `FileProvider` + `ACTION_SEND` 一键分享 txt。
- **三页真实交互**：管控页从已安装应用列表勾选娱乐应用、用 `SharedPreferences` 本地持久化、可增删；指令页读取本地指令日志显示记录列表，无记录时人话空状态；我的页四行（通道状态 / 规则包版本 / 日志导出 / 关于）真实可点。
- 借鉴来源已入 `CODEMAP.md`：AndroidX `core-ktx`（Apache-2.0，FileProvider）、Android 官方 `UsageStatsManager` / `FileProvider` / 崩溃处理器写法、既有 Shizuku / AOSP / 官方设备管理写法；FluxDown 仅作界面语言视觉参照。`README.md`、`CODEMAP.md`、`docs/ARCHITECTURE.md`、`docs/RELEASE_NOTES.md` 同步。

## keystore 备份方式（不写口令本身）

- keystore 文件仅在沙盒外置路径 `/data/workspace/release.keystore`，口令与别名信息在沙盒外置文件 `/data/workspace/.release_signing`；二者**均未进入仓库、未回显**，且被 `.gitignore` 规则再次挡住。
- CI 侧备份即四个 Actions Secrets（`RELEASE_KEYSTORE_BASE64`、`RELEASE_KEYSTORE_PASSWORD`、`RELEASE_KEY_ALIAS`、`RELEASE_KEY_PASSWORD`）；Secret 为只写不可读，值不在任何日志、artifact 或 Release 说明里。
- 长期备份要求：由用户/总工把 keystore 文件做**离线冷备**（加密 U 盘或密码管理器附件），并把 store 口令、key 口令、别名**分开保管**、不与 keystore 放同一处；需要重建 CI 时从备份重新写入四个 Secrets 即可。密钥丢失或换 keystore 即无法覆盖安装升级（系统会视为新应用，数据不可续用）。
- 公开的证书 SHA-256 指纹见 `docs/SIGNING.md`，用于比对而不属于机密；核验方式也写在该文件。

## 验证到哪层

- **静态**：XML 良构、`@string`/`@dimen`/`@drawable`/`@color`/`@mipmap`/`@xml`/`R.id` 引用一致性、Kotlin 与 Gradle 配置逐项核对；`CODEMAP.md` 与实际结构、内置包名表、依赖来源对齐；仓库内凭据与签名材料零命中；全仓禁词零命中；用代码渲染 Logo 与五个正式图标的效果图自检配色、形状与小尺寸可辨认。
- **CI / 发版**：run 51982656927 两个 job 全部 success —— debug `assembleDebug` + artifact（`phone-guard-debug-apk`，2,986,133 字节）；release job 完成签名 Secrets 校验、keystore 还原、版本计算 `v0.1.3`、`assembleRelease`、`apksigner verify`、同签名同包名比对、tag 创建、Release 发布与 APK 资产上传（2,639,662 字节）。本轮无失败 run。
- **真机待验**：桌面显示名与 Logo、正式页签图标、无顶部搜索框与人话状态文案、主操作抽屉三项点击反馈、今日娱乐时长真实值、名单勾选持久化、指令记录列表、我的页四行与日志导出分享、**覆盖安装保数据（不卸载、不清数据）**；清单在 `docs/RELEASE_NOTES.md` 及 v0.1.3 Release 正文。沙盒无 Android SDK 35 / JDK 17，CI 只证明编译与打包。

## 卡在哪

- 真机验证未做（总工已首装验收前版骨架，本轮新功能待真机确认）；「同签名同包名」是覆盖安装前提的证明，不等于真机数据保全已验证。
- Release APK 直链在本沙盒访问被出站策略拒绝（`release-assets.githubusercontent.com` 403），**未从沙盒下载 APK 复核字节**；直链取自 GitHub Release API 的 `browser_download_url`，资产大小与发布记录以 API 为准。
- 指令通道、规则包验签回滚与守护管控业务尚未接入；主操作抽屉三项本轮只有 UI 与点击反馈。
- CI 日志正文下载端点被出站策略拒绝（沿用 check-run annotations 诊断）；Actions v4 系 Node 20 弃用告警仍在，仅告警。

## 下一步

1. 真机按 v0.1.3 Release 正文清单逐项验证，重点是今日娱乐时长、名单持久化、日志导出与覆盖安装保数据。
2. 下一轮接入主操作抽屉三项的管控业务（锁机 / 解锁 / 专注模式）。
3. 每轮收工继续以 `[release]` 提交发版，版本自动递增为 `v0.1.4` 起；用户只从 Releases 页下包。
4. 待总工放行后续轮次，推进签名体系与规则包验签回滚、端侧四大能力深度接入与通道；任何结构变化同步 `CODEMAP.md`，每轮收工更新本文件。
