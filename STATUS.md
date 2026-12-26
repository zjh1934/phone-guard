# STATUS · 工程状态

更新时间：2026-12-27（Asia/Shanghai）
当前阶段：**M2 深化 / 端侧自检真实化（只做端侧，不碰通道）—— 本轮收工**
本轮交付物：**单 Activity 自检页四项真实状态读取 + 一步到位开启引导按钮**

## 做了什么

- 自检页四项由占位改为真实状态读取：Shizuku（服务是否运行 + 是否已授权）、无障碍服务（是否开启）、UsageStats（使用情况访问权限是否授予）、设备管理员（是否激活）；未就绪项显示一步到位引导按钮。
- 借鉴开源/官方实现，未手搓轮子：Shizuku 采用官方 `RikkaApps/Shizuku-API` 13.1.5 的 `api` + `provider` 依赖与 `DemoActivity`/README Guide 写法（`pingBinder`、`checkPermission`、`addBinderReceivedListenerSticky` 等）；其余三项采用 AOSP SettingsLib、AppOpsManager 通行写法、Android 官方设备管理指南与 AOSP DataWiper 示例。来源与用途已逐条写入 `CODEMAP.md`。
- 为让状态读取成立，补最小声明：`ShizukuProvider`、`PACKAGE_USAGE_STATS` 权限、无障碍服务占位类 + 最小配置、设备管理员接收器占位类 + 空策略集；均为空实现/最小配置，**不承载任何通道或管控逻辑**。
- 刷新机制：`onResume()` 重读（从系统设置页返回）+ Shizuku binder 接收/断开与授权结果监听器（onCreate 注册、onDestroy 移除，官方 demo 写法）。
- 引导落点：无障碍 / UsageStats / 设备管理员分别跳 `ACTION_ACCESSIBILITY_SETTINGS`、`ACTION_USAGE_ACCESS_SETTINGS`、`ACTION_ADD_DEVICE_ADMIN`；Shizuku 无对应系统设置页，服务未运行拉起/获取 Shizuku 管理器，已运行未授权按官方示例一步 `requestPermission`。
- 界面保持简单占位风格（ScrollView + 等宽文本 + 原生 Button），未自行发挥视觉设计；`CODEMAP.md` 已随结构变化同步，`README.md` 口径同步。
- CI 增加「失败时把关键错误行转成 check-run annotations」步骤，用于在日志正文不可读时取得可查询的诊断信息；业务代码未因此改动。

## 验证到哪层

- **静态**：Kotlin/XML/Gradle 与官方 API 签名逐项核对；`CODEMAP.md` 与实际文件结构、新增依赖来源用途对齐；仓库内扫描无凭据串。
- **CI（成功）**：功能提交 `09b6ab9` 首跑 run 51973983524 失败（`Assemble debug APK` exit code 1）；随后 `addf0e5` 仅增诊断步骤、业务代码未变，run **51974272657**（https://github.com/zjh1934/phone-guard/actions/runs/51974272657）`completed / success`，`Assemble debug APK` 与 `Upload debug APK artifact` 全 success，产出 `phone-guard-debug-apk` artifact；本文件回填 push 由同一 workflow 再复验。
- **真机待验**：四项真实状态的设备侧表现、四个引导按钮跳转、`onResume` 刷新、Shizuku 授权回调均需在真机验证；沙盒无 Android SDK 35 / JDK 17 且构建域名不可达，本轮不具备真机条件，CI 只证明编译与打包通过，不证明运行时状态正确。

## 卡在哪

- 真机验证未做：Shizuku 需设备已装并启动 Shizuku/Sui，无障碍与 UsageStats 需用户在系统设置页显式授权，设备管理员需用户激活。
- Shizuku 无对应系统设置页，其"一步到位引导"为拉起管理器或官方 API 授权弹窗，与其它三项的跳设置页语义不同。
- 部分定制 ROM 可能缺少目标设置页，引导按钮已做 `runCatching` 防崩溃，但跳转成功率待真机确认。
- 首跑失败的日志正文不可读：CI 日志/artifact 下载端点（`results-receiver.actions.githubusercontent.com` / `productionresultssa*.blob.core.windows.net`）被出站策略以 `policy_default_denied` 拒绝，仅能取到 check-run annotation 的 exit code 1，**根因未确认、不猜测**；同代码复跑成功证明当前版本可构建。
- 通道相关（Workers 中继、邮件兜底、ntfy 唤醒、私有仓归档、指令签名与规则包验签回滚）按传令**不碰**，仍为规划态；固定发布签名与覆盖安装保数据未建立，当前仅 debug 构建。

## 下一步

1. 真机验证四项状态读取与四个引导按钮（含 Shizuku 授权回调与从设置页返回刷新），确认无 ROM 兼容问题。
2. 等待总工下发 UI 设计规格后再动界面；本轮不做视觉调整。
3. 待总工放行通道轮次后，按里程碑推进签名体系、规则包验签回滚与端侧能力接入，每轮同步 `STATUS.md` 与 `CODEMAP.md`。
