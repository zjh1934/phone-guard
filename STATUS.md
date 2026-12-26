# STATUS · 工程状态

更新时间：2026-12-27（Asia/Shanghai）
当前阶段：**M2 深化 / 端侧自检真实化（只做端侧，不碰通道）—— 本轮收工**
本轮交付物：**单 Activity 自检页四项真实状态读取 + 一步到位开启引导按钮**

## 做了什么

- 自检页四项由占位改为真实状态读取：Shizuku（服务是否运行 + 是否已授权）、无障碍服务（是否开启）、UsageStats（使用情况访问权限是否授予）、设备管理员（是否激活）；未就绪项显示一步到位引导按钮，就绪项按钮自动隐藏。
- 借鉴开源/官方实现，未手搓轮子：Shizuku 采用官方 `RikkaApps/Shizuku-API` 13.1.5 的 `api` + `provider` 依赖与 `DemoActivity`/README Guide 写法（`pingBinder`、`checkPermission`、`addBinderReceivedListenerSticky`、`addBinderDeadListener`、`addRequestPermissionResultListener`）；其余三项采用 AOSP SettingsLib `AccessibilityUtils`、`AppOpsManager.OPSTR_GET_USAGE_STATS` 通行写法、Android 官方设备管理指南与 AOSP `DataWiper` 示例。来源与用途逐条写入 `CODEMAP.md`。
- 为让状态读取成立，补最小声明：`ShizukuProvider`、`PACKAGE_USAGE_STATS` 权限、无障碍服务占位类 + 最小配置（不读窗口内容、不执行手势）、设备管理员接收器占位类 + 空策略集；均为空实现/最小配置，**不承载任何通道或管控逻辑**。
- 刷新机制：`onResume()` 重读（从系统设置页返回）+ Shizuku 三个监听器回调（onCreate 注册、onDestroy 移除，官方 demo 写法）。
- 引导落点：无障碍 / UsageStats / 设备管理员分别跳 `ACTION_ACCESSIBILITY_SETTINGS`、`ACTION_USAGE_ACCESS_SETTINGS`、`ACTION_ADD_DEVICE_ADMIN`（附 `EXTRA_ADD_EXPLANATION`）；Shizuku 无对应系统设置页，服务未运行拉起/获取 Shizuku 管理器，已运行未授权按官方示例一步 `requestPermission`；跳转统一 `runCatching` 防定制 ROM 缺页崩溃。
- 界面保持简单占位风格（ScrollView + 等宽文本 + 原生 Button），未自行发挥视觉设计；`CODEMAP.md` 随结构变化同步，`README.md` 口径同步。
- CI 增加「失败时把关键错误行转成 check-run annotations」步骤：出站策略拒绝日志正文下载时，仍可从 API 读到构建错误；`CODEMAP.md` 的 CI 链路已同步，业务代码未因此改动。

## 验证到哪层

- **静态**：Kotlin/XML/Gradle 与官方 API 签名逐项核对；XML 良构、`@string` 与 `R.id` 引用一致性、仓库内凭据零命中检查通过；`CODEMAP.md` 与实际结构对齐。
- **CI（成功）**：`addf0e5` → run **51974272657**（https://github.com/zjh1934/phone-guard/actions/runs/51974272657）`completed / success`；`Assemble debug APK` 与 `Upload debug APK artifact` 均 success，产出 `phone-guard-debug-apk`（2,916,137 字节）。该 run 的应用源码与首个代码提交 `09b6ab9` 完全一致（两者差异仅 CI 注解步骤）。本文件收工回填的连续 push 由同一 workflow 再复验。
- **CI（首次失败）**：`09b6ab9` → run 51973983524，`Assemble debug APK` exit code 1，仅上传 `ci-build-log`（4,881 字节）；日志正文与 artifact 下载端点均被出站策略以 `policy_default_denied` 拒绝，**未读到具体报错行**。因两次 run 应用源码完全相同、仅工作流多一个失败注解步骤，判定为偶发（依赖下载/构建缓存类）而非代码缺陷；不作更细归因。
- **真机待验**：四项真实状态的设备侧表现、四个引导按钮跳转、`onResume` 刷新、Shizuku 授权回调均需真机验证；沙盒无 Android SDK 35 / JDK 17 且构建域名不可达，本轮不具备真机条件，CI 只验证编译与打包。

## 卡在哪

- 真机验证未做：Shizuku 需设备已装并启动 Shizuku/Sui，无障碍与 UsageStats 需用户在系统设置页显式授权，设备管理员需用户激活；CI 不能验证运行时状态。
- 首次 CI 失败的具体报错行不可读（出站策略拒绝 blob/results 主机）；已加注解步骤提升后续可诊断性，但不能补回本次日志原文。
- Shizuku 无对应系统设置页，其「一步到位引导」为拉起管理器或官方 API 授权弹窗，与其它三项跳设置页语义不同；部分定制 ROM 设置页缺失时的跳转成功率待真机确认。
- 通道相关（Workers 中继、邮件兜底、ntfy 唤醒、私有仓归档、指令签名与规则包验签回滚）按传令**不碰**，仍为规划态；固定发布签名与覆盖安装保数据未建立，当前仅 debug 构建；Actions v4 系 Node 20 弃用告警仍在（仅告警）。

## 下一步

1. 真机验证四项状态读取与四个引导按钮（含 Shizuku 授权回调、从设置页返回刷新、定制 ROM 缺页表现）。
2. 等待总工下发 UI 设计规格后再动界面；本轮不做视觉调整。
3. 待总工放行通道轮次后，按里程碑推进签名体系、规则包验签回滚与端侧能力接入；首个工程目标仍为固定发布签名与覆盖安装保数据验证。
4. 任何代码结构变化同步 `CODEMAP.md`，每轮收工更新本文件。
