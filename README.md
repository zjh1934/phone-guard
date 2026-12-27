# 安守 · 手机自律管控系统

原生 Kotlin 守护 App（Shizuku + 无障碍 + UsageStats + 设备管理员）+ Cloudflare Workers 实时指令中继 + 邮件兜底 + ntfy 唤醒 + GitHub 私有仓状态归档。

> 中文名：**安守**；包名 `com.zjh1934.phoneguard` 与英文仓名 `phone-guard` 不变。
> 当前阶段：**拦截页固定音频三条与轮换、形象视频位、CI 截图撞图核实**。指令通道未连接，本地功能可正常使用。
> 公众号/外部渠道不参与本工程；状态以仓库内 `STATUS.md` 为准。
>
> **下载 APK：只从 [Releases](https://github.com/zjh1934/phone-guard/releases) 页取最新版本的 `phone-guard-vX.Y.Z.apk`**，不用 Actions artifact。

## 架构分层

| 层 | 职责 |
|---|---|
| 端侧守护 App | Kotlin 原生，Shizuku 提权、无障碍前台监测与抽查截图、UsageStats 采集、设备管理员防卸载；四页签界面 |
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

## 本轮交付（v0.1.10）

- **拦截页预置固定音频三条 + 播放逻辑与轮换**：`InterceptMedia.FIXED_LINES` 写死三条台词与音频槽位，媒体包格式 `anshou.media.v1` 的 `fixed.lines[]` 按 `docs/INTERCEPT_MEDIA.md` 对齐；每次拦截 **1→2→3→1** 轮换台词与音频条目（游标存设备私有配置）。音频解析：个性化缓存同名 > 固定层预置 > 静默；`MediaPlayer` 播放完成/出错自动释放。**音频文件由总工稍后经仓库下发**到 `app/src/main/assets/media/fixed/`，本轮不放二进制素材，台词照常显示、音频静默，文件一到位即生效。
- **形象区接视频播放**：新增固定层预置视频位 `linlin_portrait.mp4`（同样稍后经仓库下发），复制到私有目录由 `VideoView` 循环播放；选层 **个性化视频下发 > 固定层预置视频 > 固定层图**，无视频显示图，播放出错自动回退并写守护日志。
- **CI 截图撞图核实与重截**：workflow 新增一步下载 v0.1.9 五页附件做 sha256 比对，断言 `intercept != mine`；截图脚本 `force-stop` 后**重截一次**拦截页，末尾打印五张图哈希并断言本版两图不撞，撞图即让 job 失败。
- **沿用**：设置二级页、琳琳形象区 + 台词 + 三按键、三层媒体、口令匣与 HMAC 强校验、指令页人话卡片、守护服务存活自检、拦截规则层、名单图标与搜索、自动识别排除通道、异步回传导出、固定 00:05 闹钟、UI-SPEC、签名指令包导入、抽查截图、三层本地日志、同签名同包名覆盖安装前提；中文名「安守」与包名不变。
- 规划/状态文档：`README.md`、`STATUS.md`、`CODEMAP.md`、`docs/ARCHITECTURE.md`、`docs/UI_SPEC.md`、`docs/COMMAND_PACKET.md`、`docs/PASSCODE_VAULT.md`、`docs/INTERCEPT_MEDIA.md`、`docs/RELEASE_NOTES.md`（Release 正文）、`docs/SIGNING.md`（公开证书指纹与核验）。

本地构建（需 Android SDK 35 与 JDK 17）：

```bash
./gradlew assembleDebug
# 产物：app/build/outputs/apk/debug/app-debug.apk
```

CI 每次 push 到 `main` 自动执行，artifact 名 `phone-guard-debug-apk`。

## 里程碑

- M1+M2 起步：规划与仓库骨架、CI 打 debug APK。
- M2 深化：端侧自检真实化（四项真实状态 + 一步到位引导）。
- 发版链路：自动发版、固定发布签名与同签名同包名验证、四页签 UI 落地。
- 第五轮：正式图标、今日娱乐时长真实化、本地日志系统与三页真实交互（v0.1.3）。
- 第六轮：安守命名纠正、FluxDown 蓝球交互、相对锁业务、特权口令、首页高频化与抽查截图预留（v0.1.4）。
- 第七轮：底栏同排修正、今日时长事件口径、改名查漏、娱乐名单自动化、CI 模拟器四页截图（v0.1.5）。
- 第八轮：拦截规则层、名单图标与搜索、UI-SPEC 打磨、回传导出、指令包下行（v0.1.6）。
- 第九轮：口令匣、指令页人话卡片、守护服务存活自检（v0.1.7）。
- 第十轮：设置二级页、拦截页重构骨架、三层媒体与台词音频、CI 截图含拦截页（v0.1.8）。
- 第十一轮：测试审查岗高优先级 5 项修复（v0.1.9）。
- **本轮**：固定音频三条与轮换、形象视频位、CI 截图撞图核实（v0.1.10）。
- 后续：固定签名覆盖安装保数据的真机验证 → 签名体系与规则包验签回滚、服务端口令下发 → 清单/抽查自动回传与 Workers 中继/邮件兜底 + ntfy 唤醒 → 私有仓归档。
