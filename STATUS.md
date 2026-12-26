# STATUS · 工程状态

更新时间：2026-12-27（Asia/Shanghai）
当前阶段：**发版链路 + 固定发布签名 + FluxDown 规格四页签 UI —— 本轮收工**
本轮交付物：**Release `v0.1.1` 已发布，签名 APK 只从 Releases 页下载；界面按 FluxDown 界面语言同构落地**

## 做了什么

- **发版链路**：CI 新增 `release` job，收工提交带 `[release]` 时自动按已有 `v0.*` tag 递增（首个 `v0.1.0`，本轮 `v0.1.1`，之后补丁位 +1）、打 tag、创建 GitHub Release 并上传 `phone-guard-vX.Y.Z.apk`；正文取 `docs/RELEASE_NOTES.md`，含本版变化与真机验证清单。普通 push 只构不复发版；`concurrency` 串行化同分支运行避免抢 tag。用户不再依赖 Actions artifact 下包。
- **本轮 Release**：https://github.com/zjh1934/phone-guard/releases/tag/v0.1.1 ，资产 `phone-guard-v0.1.1.apk`（2,626,078 字节），**APK 直链** https://github.com/zjh1934/phone-guard/releases/download/v0.1.1/phone-guard-v0.1.1.apk 。成功 CI run：**https://github.com/zjh1934/phone-guard/actions/runs/51979130421** （两个 job 全 success，tag `v0.1.1` 已建）；首个 Release run 51977790895 发布 `v0.1.0`。
- **固定发布签名**：发布 keystore 由 CI Secrets 注入 runner 临时目录完成签名，仓库内无任何签名文件与口令；CI 用同一 keystore 出 `versionCode=1/2` 两版，比对证书 SHA-256 与包名，静态验证「同签名同包名」这一覆盖安装保数据的前提。公开证书指纹与核验命令记在 `docs/SIGNING.md`。
- **UI 按 FluxDown 界面语言同构落地**（蓝色主题）：白色悬浮胶囊底栏四页签（图标 + 文字，选中浅蓝胶囊底）+ 右下独立蓝色圆形主操作键与胶囊分离；24dp 大圆角白卡、行内左侧小圆角图标块、右侧状态胶囊（绿=正常/橙=待处理/灰=提示，异常红字）；顶部大标题左对齐 + 右上圆形图标按钮；状态页顶部大状态卡突出核心状态一句人话、分段筛选 chip 组（选中蓝边浅蓝底）真实过滤四项能力行、四项能力仍为真实状态读取（名称+状态点+状态胶囊+未就绪小引导键）+ 今日娱乐时长占位 + 当前模式；管控/指令/我的三页按同构做结构占位（chip 组、搜索框、分组白卡列表「标题+副标题+右箭头」）但导航真实可切；弹窗统一底部抽屉式（主操作动作、指令日志、添加应用）；字号 17/15/13sp，不堆图标、不放大标题、不做全宽大按钮。
- **状态刷新与引导**：下拉刷新 + `onResume` 自动复检 + Shizuku 三个监听器；四个引导键一步直达系统设置页，返回自动复检。
- **借鉴来源已入 `CODEMAP.md`**：FluxDown 仅作界面语言视觉参照（未引入其代码/依赖/素材，图标为自绘矢量或文字块）；`softprops/action-gh-release@v2`（MIT）、AndroidX SwipeRefreshLayout（Apache-2.0）、Shizuku-API 官方 demo 与 AOSP/官方设备管理写法。`README.md`、`CODEMAP.md`、`docs/RELEASE_NOTES.md`、`.gitignore` 同步。

## keystore 备份方式（不写口令本身）

- keystore 文件仅在沙盒外置路径 `/data/workspace/release.keystore`，口令与别名信息在沙盒外置文件 `/data/workspace/.release_signing`；二者**均未进入仓库、未回显**，且被 `.gitignore` 规则再次挡住。
- CI 侧备份即四个 Actions Secrets（`RELEASE_KEYSTORE_BASE64`、`RELEASE_KEYSTORE_PASSWORD`、`RELEASE_KEY_ALIAS`、`RELEASE_KEY_PASSWORD`）；Secret 为只写不可读，值不在任何日志、artifact 或 Release 说明里。
- 长期备份要求：由用户/总工把 keystore 文件做**离线冷备**（加密 U 盘或密码管理器附件），并把 store 口令、key 口令、别名**分开保管**、不与 keystore 放同一处；需要重建 CI 时从备份重新写入四个 Secrets 即可。密钥丢失或换 keystore 即无法覆盖安装升级（系统会视为新应用，数据不可续用）。
- 公开的证书 SHA-256 指纹见 `docs/SIGNING.md`，用于比对而不属于机密；核验方式也写在该文件。

## 验证到哪层

- **静态**：XML 良构、`@string`/`@dimen`/`@drawable`/`@color`/`R.id` 引用一致性、Kotlin 与 Gradle 配置逐项核对；`CODEMAP.md` 与实际结构、依赖来源对齐；仓库内凭据与签名材料零命中；按总工要求用代码绘制 UI 效果图自检（浅色底/24dp 白卡/胶囊/圆形主操作键/状态胶囊比例与配色），未等用户截图。
- **CI / 发版**：run 51979130421 两 job 全 success —— 签名 Secrets 校验、keystore 还原、`assembleRelease`、`apksigner verify`、同签名同包名比对、tag 创建、Release 发布与 APK 资产上传；debug artifact `phone-guard-debug-apk` 亦产出。历史失败已修：run 51977005610（`Keystore file not found`，`40fc954` 统一 runner 临时路径）、run 51977387217（`package name differs`，`6047957` 改用 `aapt2 dump packagename`）。
- **真机待验**：从 Releases 下载安装、四项状态与引导键返回复检、四页签切换、chip 筛选与底部抽屉、FluxDown 视觉细节、**覆盖安装保数据（不卸载、不清数据）**；清单在 `docs/RELEASE_NOTES.md` 及 v0.1.1 Release 正文。沙盒无 Android SDK 35 / JDK 17 且构建域名不可达，CI 只做静态与构建层验证。

## 卡在哪

- 真机验证未做；「同签名同包名」是覆盖安装前提的证明，不等于真机数据保全已验证。
- Release APK 直链在本沙盒访问被出站策略拒绝（`release-assets.githubusercontent.com` 403），**未从沙盒下载 APK 复核字节**；直链取自 GitHub Release API 的 `browser_download_url`，资产大小以 API 为准。
- 管控 / 指令 / 我的三页为结构占位（名单增删、日志弹窗仅本地临时状态；时段规则、锁机开关、日志导出等未接入），主操作键与锁机界面为 UI 状态占位，无真实管控逻辑。
- 通道（Workers 中继、邮件兜底、ntfy 唤醒、私有仓归档）、指令签名与规则包验签回滚仍为规划态；CI 日志正文下载端点被出站策略拒绝（沿用 check-run annotations 诊断）；Actions v4 系 Node 20 弃用告警仍在，仅告警。

## 下一步

1. 真机按 v0.1.1 Release 正文清单逐项验证，重点是 FluxDown 视觉细节与**覆盖安装保数据**（下一版用同一 keystore、不卸载、不清数据）。
2. 每轮收工继续以 `[release]` 提交发版，版本自动递增为 `v0.1.2` 起；用户只从 Releases 页下包。
3. 待总工放行后续轮次，推进签名体系与规则包验签回滚、端侧四大能力真实接入与通道；任何结构变化同步 `CODEMAP.md`，每轮收工更新本文件。
