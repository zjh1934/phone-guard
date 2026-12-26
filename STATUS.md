# STATUS · 工程状态

更新时间：2026-12-27（Asia/Shanghai）
当前阶段：**FluxDown 界面语言四页同构落地 + 自动发版 / 固定发布签名沿用 —— 本轮收工**
本轮交付物：**Release `v0.1.1` 已发布，FluxDown 同构界面的签名 APK 可从 Releases 页下载**

## 做了什么

- **发版链路本轮实跑**：收工提交带 `[release]` → CI 成功 → 从已有 `v0.*` tag 自动递增（本轮 `v0.1.0` → `v0.1.1`）、打 tag、创建 GitHub Release 并上传 `phone-guard-v0.1.1.apk`；正文取 `docs/RELEASE_NOTES.md`，写明本版变化与真机验证清单。普通 push 只构不复发版，`concurrency` 串行化同分支运行避免抢 tag。以后每轮收工都发 Release，**用户只从 Releases 页下包**。
- **本轮 Release**：https://github.com/zjh1934/phone-guard/releases/tag/v0.1.1 ，资产 `phone-guard-v0.1.1.apk`（2,626,078 字节），**APK 直链** https://github.com/zjh1934/phone-guard/releases/download/v0.1.1/phone-guard-v0.1.1.apk 。成功发版 CI run：**https://github.com/zjh1934/phone-guard/actions/runs/51979130421** （`Build debug APK` 与 `Signed release APK + GitHub Release` 两个 job 全 success，tag `v0.1.1` 已建）。
- **固定发布签名沿用 v0.1.0 链路**：RSA 2048 / JKS 发布 keystore，仅以四个 CI Secrets 名称注入（`RELEASE_KEYSTORE_BASE64`、`RELEASE_KEYSTORE_PASSWORD`、`RELEASE_KEY_ALIAS`、`RELEASE_KEY_PASSWORD`），CI 在 runner 临时目录还原，仓库内无任何签名文件与口令；公开证书指纹与核验命令在 `docs/SIGNING.md`。CI 用同一 keystore 出两个 `versionCode` 的 release APK，`apksigner verify --print-certs` 与 `aapt2 dump packagename` 证明「同签名同包名」，即覆盖安装保数据的前提。
- **UI 按总工补充的 FluxDown 界面语言同构落地**：白色悬浮胶囊底栏四页签（图标 + 文字，选中浅蓝胶囊底）+ 右下独立蓝色圆形主操作键与胶囊分离；大圆角白卡片 24dp、行内左侧小圆角图标块、右侧状态胶囊（绿=正常 / 橙=待处理 / 灰=提示，异常红点/红字）；顶部大标题左对齐 + 右上圆形图标按钮；状态页顶部大状态卡突出核心状态一句人话、分段筛选 chip 组（选中蓝边浅蓝底）真实过滤四项能力行；弹窗统一底部抽屉式（主操作动作抽屉、指令日志抽屉、添加应用贴底圆角弹窗）；管控 / 指令 / 我的三页为设置类同构占位（搜索框 + 分组白卡列表：标题 + 副标题 + 右箭头），导航真实可切。蓝色主题、浅色底、字号 17/15/13sp，不堆图标、不放大标题、不做全宽大按钮。
- **状态页能力不变**：四项真实状态读取（Shizuku 服务/授权、无障碍、UsageStats、设备管理员）与未就绪一步到位引导键保留；下拉刷新 + `onResume` 重读 + Shizuku 三个监听器回调。
- **效果图自检**：按仓库实际颜色/尺寸用代码（HTML/CSS + 无头浏览器渲染）画了两张界面效果图并逐项核对规格，未等用户截图；效果图仅为沙盒自检材料，**不计入交付物**。
- 借鉴来源已在 `CODEMAP.md` 注明：**FluxDown**（用户提供的界面语言参照物，仅作视觉同构，**未引入其代码、依赖或素材**）、AndroidX SwipeRefreshLayout（Apache-2.0）、`softprops/action-gh-release@v2`（MIT），以及既有 Shizuku 官方 demo / AOSP / 官方设备管理写法；页签与行内图标为自绘矢量或文字块，无图标库。`README.md`、`CODEMAP.md`、`docs/RELEASE_NOTES.md` 同步。

## keystore 备份方式（不写口令本身）

- keystore 文件仅在沙盒外置路径 `/data/workspace/release.keystore`，口令与别名信息在沙盒外置文件 `/data/workspace/.release_signing`；二者**均未进入仓库、未回显**，且被 `.gitignore` 规则再次挡住。
- CI 侧备份即上述四个 Actions Secrets；Secret 为只写不可读，值不在任何日志、artifact 或 Release 说明里。
- 长期备份要求：由用户/总工把 keystore 文件做**离线冷备**（加密 U 盘或密码管理器附件），并把 store 口令、key 口令、别名**分开保管**、不与 keystore 放同一处；需要重建 CI 时从备份重新写入四个 Secrets 即可。密钥丢失或换 keystore 即无法覆盖安装升级（系统会视为新应用，数据不可续用）。
- 公开的证书 SHA-256 指纹见 `docs/SIGNING.md`，用于比对而不属于机密；核验方式也写在该文件。

## 验证到哪层

- **静态**：XML 良构、`@string`/`@dimen`/`@drawable`/`@color`/`R.id`/`@layout` 引用一致性、Kotlin 与 Gradle 配置逐项核对；`CODEMAP.md` 与实际结构、依赖来源对齐；仓库内凭据与签名材料零命中检查通过（61 个文件扫描）；效果图与规格逐项比对。
- **CI（本轮成功）**：run 51979130421 两个 job 全部 success —— debug `assembleDebug` + artifact；release job 完成签名 Secrets 校验、keystore 还原、版本计算 `v0.1.1`、`assembleRelease`、`apksigner verify`、同签名同包名比对、tag 创建、Release 发布与 APK 资产上传（2,626,078 字节）。本轮无失败 run；此前 v0.1.0 阶段的两次失败（`Keystore file not found`、`package name differs`）已在上轮修复并记录。
- **真机待验**：从 Releases 下载安装、四项状态与小引导键返回复检、四页签与 chip 切换、底部抽屉与主操作键、全屏锁机界面、下拉刷新、**覆盖安装保数据（不卸载、不清数据）**；完整清单在 `docs/RELEASE_NOTES.md` 及 v0.1.1 Release 正文。沙盒无 Android SDK 35 / JDK 17 且构建域名不可达，CI 只证明编译与打包，不证明运行时状态正确。

## 卡在哪

- 真机验证未做，沙盒无 Android SDK 35 / JDK 17；「同签名同包名」是前提证明，不等于真机数据保全已验证。
- Release APK 直链在本沙盒访问被出站策略拒绝（`release-assets.githubusercontent.com` 403），**未从沙盒下载 APK 复核字节**；直链取自 GitHub Release API 的 `browser_download_url`，资产大小与发布记录以 API 为准。
- 管控 / 指令 / 我的三页按要点为结构占位（名单增删、chip 分组切换、日志弹窗仅本地临时状态；搜索框未接过滤逻辑；时段规则、锁机开关、日志导出等未接入），主操作键与锁机界面为 UI 状态占位，无真实管控逻辑。
- 通道（Workers 中继、邮件兜底、ntfy 唤醒、私有仓归档）、指令签名与规则包验签回滚仍为规划态；CI 日志正文下载端点被出站策略拒绝（沿用 check-run annotations 诊断）；Actions v4 系 Node 20 弃用告警仍在，仅告警。

## 下一步

1. 真机按 v0.1.1 Release 正文清单逐项验证，重点是**覆盖安装保数据**（下一版用同一 keystore、不卸载、不清数据），并核对 FluxDown 同构视觉与交互。
2. 每轮收工继续以 `[release]` 提交发版，版本自动递增为 `v0.1.2` 起；用户只从 Releases 页下包。
3. 待总工放行后续轮次，推进签名体系与规则包验签回滚、端侧四大能力真实接入与通道；任何结构变化同步 `CODEMAP.md`，每轮收工更新本文件。
