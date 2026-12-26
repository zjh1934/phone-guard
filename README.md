# phone-guard · 手机自律管控系统

原生 Kotlin 守护 App（Shizuku + 无障碍 + UsageStats + 设备管理员）+ Cloudflare Workers 实时指令中继 + 邮件兜底 + ntfy 唤醒 + GitHub 私有仓状态归档。

> 当前阶段：**M2 深化 / 端侧自检真实化**。通道（Workers 中继、邮件兜底、ntfy 唤醒、归档）仍为规划态，**不碰通道**。
> 公众号/外部渠道不参与本工程；状态以仓库内 `STATUS.md` 为准。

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

- Android 工程（Kotlin，单 Activity 自检页真实读取 Shizuku / 无障碍 / UsageStats / 设备管理员四项状态，未就绪项提供一步到位引导按钮，界面保持简单占位风格），Gradle 8.9 / AGP 8.6.1 / Kotlin 2.0.20 / JDK 17 / compileSdk 35 / minSdk 26。
- `.github/workflows/android-ci.yml`：检出 → JDK 17 → runner 预置 `sdkmanager` 装 platform 35 → Gradle → `assembleDebug` → 上传 `app-debug.apk` 为 artifact。
- 四份规划/状态文档：`README.md`、`STATUS.md`、`CODEMAP.md`、`docs/ARCHITECTURE.md`。

本地构建（需 Android SDK 35 与 JDK 17）：

```bash
./gradlew assembleDebug
# 产物：app/build/outputs/apk/debug/app-debug.apk
```

CI 每次 push 到 `main` 自动执行，artifact 名 `phone-guard-debug-apk`。

## 里程碑

- **M1+M2 起步（本轮）**：规划与仓库骨架、CI 打 debug APK。
- 后续：签名体系与规则包验签回滚 → Shizuku/无障碍/UsageStats/设备管理员接入 → Workers 中继与邮件兜底 + ntfy 唤醒 → 私有仓归档 → 固定签名覆盖安装与数据保全验证。
