# phone-guard · 手机自律管控系统

原生 Kotlin 守护 App（Shizuku + 无障碍 + UsageStats + 设备管理员）+ Cloudflare Workers 实时指令中继 + 邮件兜底 + ntfy 唤醒 + GitHub 私有仓状态归档。

> 当前阶段：**发版链路 + 固定发布签名 + 四页签 UI 落地**。通道（Workers 中继、邮件兜底、ntfy 唤醒、归档）仍为规划态。
> 公众号/外部渠道不参与本工程；状态以仓库内 `STATUS.md` 为准。
>
> **下载 APK：只从 [Releases](https://github.com/zjh1934/phone-guard/releases) 页取最新版本的 `phone-guard-vX.Y.Z.apk`**，不用 Actions artifact。

## 架构分层

| 层 | 职责 |
|---|---|
| 端侧守护 App | Kotlin 原生，Shizuku 提权、无障碍执行、UsageStats 采集、设备管理员防卸载；单 Activity 自检页 |
| 实时指令中继 | Cloudflare Workers 下发指令，全链路签名校验，规则包热更新（验签 → 应用 → 失败回滚） |
| 邮件兜底 | 中继不可达时以邮件通道承载指令与状态回报 |
| **ntfy 唤醒** | 端侧休眠/实时通道不可达时经 ntfy 推送拉起 App，唤醒后主动取指令；唤醒报文同样验签，不作为绕过校验的后门 |
| 状态归档 | GitHub 私有仓归档运行状态与规则版本，便于审计与复盘 |

详见 [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md)。

## 工程纪律（不可协商）

1. **只用混元4专家模式**。
2. **一轮一个明确交付物**；**落盘进 GitHub 仓库才算数，沙盒里的文件不算交付**。
3. **改码手写，不用脚本批量改**。
4. **每轮收工更新仓库 `STATUS.md`**：做了什么、验证到哪层、卡在哪、下一步。
5. **代码结构变化同步更新 `CODEMAP.md`**。
6. **指令全签名**；**规则包热更新验签 + 回滚**。
7. **构建走 GitHub Actions CI**；**固定包名 + 固定签名覆盖安装保数据**。
8. 遇到需要 token 或权限的地方**停下来报告，不猜、不绕**。

## 本轮骨架

- Android 工程（Kotlin，按 **FluxDown 界面语言**同构落地四页签：白色悬浮胶囊底栏「图标 + 文字」、选中浅蓝胶囊底、右下独立蓝色圆形主操作键、24dp 大圆角白卡、行内图标块 + 状态胶囊（绿/橙/灰）、顶部标题 + 右上圆形按钮、chip 筛选组、底部抽屉式弹窗、设置类搜索框 + 分组白卡列表；蓝色主题、字号 17/15/13sp，不堆图标、不放大标题、不做全宽大按钮。状态页真实读取 Shizuku / 无障碍 / UsageStats / 设备管理员四项状态，未就绪项提供一步到位引导按钮；其余三页结构占位但导航真实可切），Gradle 8.9 / AGP 8.6.1 / Kotlin 2.0.20 / JDK 17 / compileSdk 35 / minSdk 26。
- `.github/workflows/android-ci.yml`：debug 构建上传 artifact；收工提交带 `[release]` 时用 CI Secrets 注入的 keystore 出签名 release APK、比对同签名同包名、自动打 tag 并创建 GitHub Release 上传 APK。
- 规划/状态文档：`README.md`、`STATUS.md`、`CODEMAP.md`、`docs/ARCHITECTURE.md`、`docs/RELEASE_NOTES.md`（Release 正文）、`docs/SIGNING.md`（公开证书指纹与核验）。

本地构建（需 Android SDK 35 与 JDK 17）：

```bash
./gradlew assembleDebug
# 产物：app/build/outputs/apk/debug/app-debug.apk
```

CI 每次 push 到 `main` 自动执行，artifact 名 `phone-guard-debug-apk`。

## 里程碑

- M1+M2 起步：规划与仓库骨架、CI 打 debug APK。
- M2 深化：端侧自检真实化（四项真实状态 + 一步到位引导）。
- **本轮**：自动发版链路、固定发布签名与同签名同包名验证、四页签 UI 落地。
- 后续：固定签名覆盖安装保数据的真机验证 → 签名体系与规则包验签回滚 → Shizuku/无障碍/UsageStats/设备管理员真实接入 → Workers 中继与邮件兜底 + ntfy 唤醒 → 私有仓归档。
