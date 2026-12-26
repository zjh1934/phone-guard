# STATUS · 工程状态

更新时间：2026-12-27（Asia/Shanghai）
当前阶段：**FluxDown 界面语言四页同构补齐 + 自动发版 / 固定发布签名沿用 —— 本轮收工**
本轮交付物：**Release `v0.1.2` 已发布，四页同构补全后的签名 APK 可从 Releases 页下载**

## 做了什么

- **补齐四页同构（本轮唯一实质改动）**：逐点复核总工补充的 FluxDown 规格时发现，v0.1.1 的状态页与动作抽屉每行有左侧小圆角图标块，但管控 / 指令 / 我的三页的分组白卡列表行只有「标题 + 副标题 + 右箭头」，与「四页按此同构落地」有偏差。本版给三页共 8 行列表行补上同款小圆角图标块（浅蓝底单字标识：应/时/锁/令/通/规/志/我），使四页卡片行语言一致：左侧图标块 → 标题 + 副标题 → 右侧（状态胶囊 / 去开启小键 / 右箭头 / 添加小键）。图标块与右箭头用文字块 / 字符实现，不引入图标库。
- **指令页日志入口改为非全宽小键**，贴合总原则「不做全宽大按钮」；点开仍是底部抽屉式弹窗。
- **规格逐点核验结论**：白色悬浮胶囊底栏四页签（图标 + 文字，选中浅蓝胶囊底）、右下独立蓝色圆形主操作键与胶囊分离、24dp 大圆角白卡、行内图标块 + 右侧状态胶囊（绿=正常 / 橙=待处理 / 灰=提示，异常红）、顶部大标题左对齐 + 右上圆形图标按钮、状态页大状态卡一句人话、分段筛选 chip 组选中蓝边浅蓝底、弹窗底部抽屉式、设置类搜索框 + 分组白卡列表（标题 + 副标题 + 右箭头）、蓝色主题与 17/15/13sp 字号 —— 全部落地；四页导航、chip 过滤、状态刷新与一步引导均为前版已有能力，未改动。
- **效果图自检**：按要求用代码（PIL 绘制四屏拼图）画效果图核对同构与配色，未等用户截图；效果图仅为沙盒自检材料，**不计入交付物**。
- **发版链路本轮实跑**：收工提交带 `[release]` → CI 成功 → 从已有 `v0.*` tag 自动递增（`v0.1.1` → `v0.1.2`）、打 tag、创建 GitHub Release 并上传 `phone-guard-v0.1.2.apk`；正文取 `docs/RELEASE_NOTES.md`，写明本版变化与 11 项真机验证清单。普通 push 只构不复发版，`concurrency` 串行化同分支运行避免抢 tag。用户只从 Releases 页下包。
- **本轮 Release**：https://github.com/zjh1934/phone-guard/releases/tag/v0.1.2 ，资产 `phone-guard-v0.1.2.apk`（2,626,438 字节），**APK 直链** https://github.com/zjh1934/phone-guard/releases/download/v0.1.2/phone-guard-v0.1.2.apk 。成功发版 CI run：**https://github.com/zjh1934/phone-guard/actions/runs/51980450166** （两个 job 全 success，tag `v0.1.2` 已建）。
- **固定发布签名沿用**：RSA 2048 / JKS 发布 keystore 仅以四个 CI Secrets 名称注入，CI 在 runner 临时目录还原，仓库内无任何签名文件与口令；公开证书指纹与核验命令在 `docs/SIGNING.md`。CI 用同一 keystore 出 `versionCode=1/2` 两版，比对证书 SHA-256 与包名，静态验证「同签名同包名」这一覆盖安装保数据的前提。
- 借鉴来源已在 `CODEMAP.md` 注明：**FluxDown**（仅作界面语言视觉参照，未引入其代码、依赖或素材）、AndroidX SwipeRefreshLayout（Apache-2.0）、`softprops/action-gh-release@v2`（MIT），以及 Shizuku 官方 demo / AOSP / 官方设备管理写法；页签与行内图标为自绘矢量或文字块。`README.md`、`CODEMAP.md`、`docs/RELEASE_NOTES.md` 同步。

## keystore 备份方式（不写口令本身）

- keystore 文件仅在沙盒外置路径 `/data/workspace/release.keystore`，口令与别名信息在沙盒外置文件 `/data/workspace/.release_signing`；二者**均未进入仓库、未回显**，且被 `.gitignore` 规则再次挡住。
- CI 侧备份即上述四个 Actions Secrets（`RELEASE_KEYSTORE_BASE64`、`RELEASE_KEYSTORE_PASSWORD`、`RELEASE_KEY_ALIAS`、`RELEASE_KEY_PASSWORD`）；Secret 为只写不可读，值不在任何日志、artifact 或 Release 说明里。
- 长期备份要求：由用户/总工把 keystore 文件做**离线冷备**（加密 U 盘或密码管理器附件），并把 store 口令、key 口令、别名**分开保管**、不与 keystore 放同一处；需要重建 CI 时从备份重新写入四个 Secrets 即可。密钥丢失或换 keystore 即无法覆盖安装升级（系统会视为新应用，数据不可续用）。
- 公开的证书 SHA-256 指纹见 `docs/SIGNING.md`，用于比对而不属于机密；核验方式也写在该文件。

## 验证到哪层

- **静态**：XML 良构、`@string`/`@dimen`/`@drawable`/`@color`/`R.id`/`@layout` 引用一致性、Kotlin 与 Gradle 配置逐项核对；`CODEMAP.md` 与实际结构、依赖来源对齐；仓库内凭据与签名材料零命中；四页同构要素计数（图标块 / 状态胶囊 / chip / 搜索框 / 右箭头）逐项比对；代码绘制四页效果图自检配色与比例。
- **CI（本轮成功）**：run 51980450166 两个 job 全部 success —— debug `assembleDebug` + artifact（`phone-guard-debug-apk`，2,967,323 字节）；release job 完成签名 Secrets 校验、keystore 还原、版本计算 `v0.1.2`、`assembleRelease`、`apksigner verify`、同签名同包名比对、tag 创建、Release 发布与 APK 资产上传（2,626,438 字节）。本轮无失败 run；v0.1.0 阶段的两次失败（`Keystore file not found`、`package name differs`）已修复并记录。
- **真机待验**：从 Releases 下载安装、四项状态与小引导键返回复检、四页签与 chip 切换、底部抽屉与主操作键、全屏锁机界面、下拉刷新、**覆盖安装保数据（不卸载、不清数据）**、四页列表行图标块视觉一致性；完整清单在 `docs/RELEASE_NOTES.md` 及 v0.1.2 Release 正文。沙盒无 Android SDK 35 / JDK 17 且构建域名不可达，CI 只证明编译与打包，不证明运行时状态正确。

## 卡在哪

- 真机验证未做，沙盒无 Android SDK 35 / JDK 17；「同签名同包名」是覆盖安装前提的证明，不等于真机数据保全已验证。
- Release APK 直链在本沙盒访问被出站策略拒绝（`release-assets.githubusercontent.com` 403），**未从沙盒下载 APK 复核字节**；直链取自 GitHub Release API 的 `browser_download_url`，资产大小与发布记录以 API 为准。
- 管控 / 指令 / 我的三页按要点为结构占位（名单增删、chip 分组切换、日志弹窗仅本地临时状态；搜索框未接过滤逻辑；时段规则、锁机开关、日志导出等未接入），主操作键与锁机界面为 UI 状态占位，无真实管控逻辑。
- 通道（Workers 中继、邮件兜底、ntfy 唤醒、私有仓归档）、指令签名与规则包验签回滚仍为规划态；CI 日志正文下载端点被出站策略拒绝（沿用 check-run annotations 诊断）；Actions v4 系 Node 20 弃用告警仍在，仅告警。

## 下一步

1. 真机按 v0.1.2 Release 正文清单逐项验证，重点是**覆盖安装保数据**（下一版用同一 keystore、不卸载、不清数据）与四页同构视觉。
2. 每轮收工继续以 `[release]` 提交发版，版本自动递增为 `v0.1.3` 起；用户只从 Releases 页下包。
3. 待总工放行后续轮次，推进签名体系与规则包验签回滚、端侧四大能力真实接入与通道；任何结构变化同步 `CODEMAP.md`，每轮收工更新本文件。
