# 权限全要集中页 · v0.1.15

「我的 → 权限全要」把安守运行所需的九项权限收口到一页逐项要齐：每项显示真实状态（已开 / 未开）、一句人话说明、按 REDMI K80（HyperOS）实际路径写的找法，以及「去开启」直达对应系统设置页；从设置页回来自动复检；九项全开时总览卡与九张卡整页显示绿色完成态。

## 一、交互口径：借鉴成熟开源 / 官方方案，不手搓

| 来源 | 本工程落点 |
|---|---|
| Android 官方「请求特殊权限」（Special app accesses） | 特殊权限没有系统授权对话框：用 intent 跳系统设置页，暂停应用；用户回来后在 `onResume()` 检查结果；未授予时优雅降级而不是阻塞使用。官方示例即 `ACTION_REQUEST_SCHEDULE_EXACT_ALARM` + `AlarmManager.canScheduleExactAlarms()` |
| Android 官方「请求运行时权限」/「应用权限最佳做法」 | 通知（`POST_NOTIFICATIONS`，Android 13+）在具体需要时先弹系统授权框；拒绝后给出「可再去系统设置页开」的人话提示，不反复骚扰 |
| [getActivity/XXPermissions](https://github.com/getActivity/XXPermissions)（Apache-2.0） | 国产 ROM 的权限页入口有差异：悬浮窗在 HyperOS 上可能跳到应用权限总页而不是单项开关；永久拒绝 / 跳不通时回落到应用详情页；从设置页返回再复检。`PermissionHub.intentsFor()` 给每项一组候选 intent，按顺序 `resolveActivity` 后尝试，末位固定回落 `ACTION_APPLICATION_DETAILS_SETTINGS` |
| AndroidX `NotificationManagerCompat.areNotificationsEnabled()`（Apache-2.0） | 低版本通知开关的真实状态读取；Android 13+ 直接查 `POST_NOTIFICATIONS` 授权 |
| 小米官方支持页「后台自动启动」（设置 → 应用 → 权限 → 后台自动启动）与 HyperOS 后台保活清单 | 自启动 / 省电策略「无限制」/ 最近任务锁定的人话引导；见 `docs/PERMISSIONS.md` 第三节 |
| Android 官方 `Settings.canDrawOverlays` / `PowerManager.isIgnoringBatteryOptimizations` / `AlarmManager.canScheduleExactAlarms` / `AppOpsManager.OPSTR_GET_USAGE_STATS` | 悬浮窗、电池、精确闹钟、使用情况访问的真实状态读取，全部用平台现有 API，不猜、不缓存上次结果 |

## 二、九项与状态来源

| # | 权限 | 状态来源 | 「去开启」目标 |
|---|---|---|---|
| 1 | 无障碍服务 | `Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES` 匹配本组件 **且** 进程内服务实例在跑 | `ACTION_ACCESSIBILITY_SETTINGS` |
| 2 | 使用情况访问 | `AppOpsManager.checkOpNoThrow(OPSTR_GET_USAGE_STATS)`，`MODE_DEFAULT` 回落权限声明 | `ACTION_USAGE_ACCESS_SETTINGS` + `package:<包名>` |
| 3 | 设备管理员 | `DevicePolicyManager.isAdminActive()` | `ACTION_ADD_DEVICE_ADMIN`（带 `EXTRA_ADD_EXPLANATION`） |
| 4 | 通知 | Android 13+ `POST_NOTIFICATIONS`；低版本 `NotificationManagerCompat.areNotificationsEnabled()` | 先系统 `requestPermissions`，拒绝后 `ACTION_APP_NOTIFICATION_SETTINGS` |
| 5 | 悬浮窗（显示在其他应用上层） | `Settings.canDrawOverlays()` | `ACTION_MANAGE_OVERLAY_PERMISSION` + `package:` |
| 6 | 精确闹钟 | `AlarmManager.canScheduleExactAlarms()`（API 31+） | `ACTION_REQUEST_SCHEDULE_EXACT_ALARM` + `package:` |
| 7 | 忽略电池优化 | `PowerManager.isIgnoringBatteryOptimizations()` | `ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`，回落电池优化白名单页、应用详情页 |
| 8 | 自启动 / 后台保活 | **无公开读取接口** → 用户确认态（`SharedPreferences(permission_hub).autostart_confirmed`） | 应用详情页 + 卡上 HyperOS 路径引导 +「我已开好」/「取消确认」 |
| 9 | 查询已装应用 | `QUERY_ALL_PACKAGES` 授权 + `getInstalledApplications(0)` 实读校验 | 应用详情页 → 权限 → 已安装应用列表 |

第 8 项是平台限制：HyperOS 的自启动开关与省电策略没有三方应用可读的系统 API（需系统签名/特权通道）。本页按「引导 + 用户确认」计入，卡上明写「系统不提供读取这个开关的接口，开好后请点『我已开好』确认」，**不把确认态冒充系统读数**，也不因此把整页写成未开齐就不让用——缺权限时安守按既有逻辑优雅降级（精确闹钟退回 10 分钟窗口、使用情况访问读不到时只统计不按阈值拦等）。

状态只在 `PermissionHubActivity.onCreate/onResume` 与 `MainActivity.onResume` 现场读取，不缓存、不回显任何凭据或签名材料；Manifest 新增 `POST_NOTIFICATIONS` 与 `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` 声明，其余沿用既有声明。

## 三、REDMI K80 / HyperOS 人话路径（写在每张卡上）

- **无障碍**：设置 → 更多设置 → 无障碍 → 已下载的服务 → 安守 → 开启；开关开着但服务没连上，关掉再开一次重新绑定。
- **使用情况访问**：设置 → 应用设置 → 授权管理 → 特殊权限 → 使用情况访问 → 安守 → 允许。
- **设备管理员**：设置 → 更多设置 → 设备管理 → 设备管理器 → 安守 → 激活（仅用于自检读取激活状态，不启用管控策略）。
- **通知**：设置 → 通知管理 → 安守 → 允许通知。
- **悬浮窗**：设置 → 应用设置 → 授权管理 → 特殊权限 → 显示在其他应用上层 → 安守 → 允许；HyperOS 有时先落到应用权限总页，再点这一项。
- **精确闹钟**：设置 → 应用设置 → 授权管理 → 特殊权限 → 闹钟和提醒 → 安守 → 允许。
- **忽略电池优化**：设置 → 应用设置 → 应用管理 → 安守 → 省电策略 → 无限制。
- **自启动 / 后台保活**：设置 → 应用设置 → 授权管理 → 自启动管理 → 安守 → 允许自启动；再到应用管理 → 安守 → 省电策略 → 无限制；最近任务里长按安守卡片点「锁定」。
- **查询已装应用**：设置 → 应用设置 → 应用管理 → 安守 → 权限 → 已安装应用列表 → 允许。

## 四、界面与硬约束

沿用 `docs/UI_SPEC.md`：白卡片 `bg_card`（24dp 圆角）、36dp 图标块 `bg_icon_block`、状态胶囊 `bg_status_pill_ready/pending/hint`、`bg_small_button` 小键、顶部圆形返回；总览卡显示「还差 N 项 / 全部开齐」，九张卡各含标题、13sp 人话引导、状态胶囊与操作键。全绿完成态时总览文案与底部说明同步切换。

不破坏既有功能：拦截链路、热更新三类包、口令匣、守护日志、抽查截图、00:05 闹钟全部保持；固定包名 `com.zjh1934.phoneguard`、固定签名覆盖安装保数据不变；Muse 与安守永不拦、娱乐应用自动识别默认管控、哥哥零操作不变；凭据与签名材料不进仓库不回显。
