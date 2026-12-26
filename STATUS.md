# STATUS · 工程状态

更新时间：2026-12-27（Asia/Shanghai）
当前阶段：**发版链路 + 固定发布签名 + 四页签 UI 落地 —— 本轮收工**
本轮交付物：**CI 自动发 Release（v0.1.0）、签名材料 Secrets 化、总工规格四页签界面**

## 做了什么

- 发版链路：CI 新增 `release` job，收工提交带 `[release]` 时自动按已有 `v0.*` tag 递增版本（首个 `v0.1.0`）、打 tag、创建 GitHub Release 并上传 `phone-guard-vX.Y.Z.apk`；正文取 `docs/RELEASE_NOTES.md`，写明本版变化与真机验证清单。普通 push 只构建不复发版。
- **已发首个 Release**：`v0.1.0`（https://github.com/zjh1934/phone-guard/releases/tag/v0.1.0），签名 APK `phone-guard-v0.1.0.apk`（2,590,578 字节，state `uploaded`），直链 https://github.com/zjh1934/phone-guard/releases/download/v0.1.0/phone-guard-v0.1.0.apk；用户只从 Releases 页下包。
- 固定发布签名：生成 RSA 2048 / JKS 发布 keystore；签名材料仅以四个 CI Secrets 名称注入（`RELEASE_KEYSTORE_BASE64`、`RELEASE_KEYSTORE_PASSWORD`、`RELEASE_KEY_ALIAS`、`RELEASE_KEY_PASSWORD`），CI 在 runner 临时目录还原，仓库内无任何签名文件与口令。公开证书指纹与核验命令记在 `docs/SIGNING.md`。
- 覆盖安装保数据的静态验证：CI 用同一 keystore 分别出 `versionCode=1` 与 `versionCode=2` 的 release APK，用 `apksigner verify --print-certs` 比对证书 SHA-256、用 `aapt2 dump packagename` 比对包名（两版均为 `com.zjh1934.phoneguard`），确认「同签名同包名」；真机覆盖安装待验。
- 四页签界面：白胶囊底栏（状态/管控/指令/我的）+ 右下独立浮起主操作键；状态页为守护在岗一句人话 + 四项能力状态行（名称 + 状态点 + 未就绪小引导键）+ 今日娱乐时长占位 + 当前模式；其余三页结构占位但导航真实可切。主操作键在「立即锁机 / 申请解锁」间随状态切换，全屏锁机界面显示解锁条件与剩余时间占位 + 申请解锁入口。
- 规格细节对齐：管控页娱乐应用名单可增删（仅本页临时状态、不持久化），指令页「点开看日志」弹出结构占位日志；交互与文案仍无业务逻辑。
- 视觉与交互按总工规格：浅色底、白卡片圆角 16dp、轻阴影；就绪绿 / 待处理橙 / 异常红；字号 17/15/13sp；底栏浮于安全区上方、选中项深色胶囊底；不堆图标、不放大标题、不做全宽大按钮；下拉刷新 + `onResume` 自动刷新，引导一步直达设置、返回自动复检。
- CI 加固：新增 `concurrency` 组（`cancel-in-progress: false`）串行化同分支运行，避免并发发版争抢同一 tag；`CODEMAP.md` 已同步。
- 借鉴来源已入 `CODEMAP.md`：AndroidX SwipeRefreshLayout（Apache-2.0）、`softprops/action-gh-release@v2`（MIT），以及既有 Shizuku / AOSP / 官方设备管理写法；界面用原生 View 实现，未引入 UI 框架。
- `README.md`、`CODEMAP.md`、`.gitignore`、Release 说明同步；签名材料防护规则已加入忽略清单。

## keystore 备份方式（不写口令本身）

- keystore 文件仅在沙盒外置路径 `/data/workspace/release.keystore`，口令与别名信息在沙盒外置文件 `/data/workspace/.release_signing`；二者**均未进入仓库、未回显**，且被 `.gitignore` 规则再次挡住。
- CI 侧备份即上述四个 Actions Secrets；Secret 为只写不可读，值不在任何日志、artifact 或 Release 说明里。
- 长期备份要求：由用户/总工把 keystore 文件做**离线冷备**（加密 U 盘或密码管理器附件），并把 store 口令、key 口令、别名**分开保管**、不与 keystore 放同一处；需要重建 CI 时从备份重新写入四个 Secrets 即可。密钥丢失或换 keystore 即无法覆盖安装升级（系统会视为新应用，数据不可续用）。
- 公开的证书 SHA-256 指纹见 `docs/SIGNING.md`，用于比对而不属于机密；核验方式也写在该文件。

## 验证到哪层

- **静态**：XML 良构、`@string`/`@dimen`/`@color`/`@drawable`/`R.id` 引用一致性、Kotlin 与 Gradle 配置逐项核对；`CODEMAP.md` 与实际结构、依赖来源对齐；仓库内凭据与签名材料零命中检查通过；本地 `keytool` 核验 keystore 证书 SHA-256 与 `docs/SIGNING.md` 记录一致。
- **CI / 发版（成功）**：`6047957` → run **51977790895**（https://github.com/zjh1934/phone-guard/actions/runs/51977790895）`completed / success`；两个 job 全绿，`Assemble signed release APK`、`Verify release signing`、`Verify override-install precondition`、`Create version tag`、`Publish GitHub Release` 全部 success，check annotation 显示两版包名一致；Release `v0.1.0` 与 APK asset 已落地。
- **本轮失败与修复（如实记录）**：`8c1a201` / run 51977005610 因 `RELEASE_KEYSTORE_FILE` 与还原路径不一致，`validateSigningRelease` 找不到 keystore → `40fc954` 对齐路径；`92e673b` / run 51977387217 在「同签名同包名」步骤因 `aapt2 dump badging` 解析失败报 `package name differs` → `6047957` 改用 `aapt2 dump packagename` 并加 notice 注解；并发发版导致 run 51977659957 被取消 → 加 `concurrency` 组串行化。
- **真机待验**：从 Releases 下载安装、四项状态与小引导键返回复检、四页签切换、主操作键与锁机全屏界面、下拉刷新、名单增删与日志弹窗、**覆盖安装保数据（不卸载、不清数据）**；清单已写入 `docs/RELEASE_NOTES.md`。

## 卡在哪

- 真机验证未做，沙盒无 Android SDK 35 / JDK 17 且构建域名不可达；CI 只做静态与构建层验证，「同签名同包名」是覆盖安装的前提证明，不等于真机数据保全已验证。
- 管控 / 指令 / 我的三页按要点为结构占位（时段规则、锁机开关、日志导出等未接入），名单增删与日志弹窗为本地临时 UI 状态，主操作键与锁机界面为 UI 状态占位，无真实管控逻辑。
- 通道（Workers 中继、邮件兜底、ntfy 唤醒、私有仓归档）、指令签名与规则包验签回滚仍为规划态。
- CI 日志正文下载端点被出站策略拒绝（沿用 check-run annotations 诊断）；Actions v4 系 Node 20 弃用告警仍在，仅告警。

## 下一步

1. 真机按 `docs/RELEASE_NOTES.md` 清单逐项验证，重点是覆盖安装保数据（与 `docs/SIGNING.md` 证书指纹比对）。
2. 每轮收工继续以 `[release]` 提交发版，版本号自动递增；用户只从 Releases 页下包。
3. 待总工放行后续轮次，推进签名体系与规则包验签回滚、端侧四大能力真实接入与通道；任何结构变化同步 `CODEMAP.md`，每轮收工更新本文件。
