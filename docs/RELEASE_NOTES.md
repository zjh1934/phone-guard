# 安守 发版说明

本文件是 CI 自动发布 Release 的说明正文；版本号由 CI 从 `v0.1.0` 起按补丁位递增，与 Release tag 对齐。

## 本版变化（v0.1.18）—— 客户端通道对齐已上线服务端（M17）

v0.1.17 及之前各版成果全部沿用；总工审查修复 `5220397` 仍在版本链内。

### 1. 通道地址对齐线上服务端

- `ChannelConfig.DEFAULT_BASE_URL` 直接对齐总工已部署的 `https://anshou-relay.1934074843.workers.dev`；`url()` 仍是「设备侧配置优先，未配置回落默认基址」，端点拼接常量（`/hotupdate/manifest/`、`/hotupdate/package/`、`/instructions/latest`）与 Worker 路由一一对应不变。
- 地址不是密钥，可写进仓库；**签名密钥不写进仓库**（见第 2 条）。

### 2. 签名密钥构建注入（不进仓库）

- `app/build.gradle.kts` 从环境变量 `ANSHOU_UPLOAD_SIGN_KEY` 或本地 `local.properties` 读取密钥，生成 `BuildConfig.UPLOAD_SIGN_KEY`；`local.properties` 已被 `.gitignore` 的 `/local.properties` 排除，CI 侧可用同名 Actions Secret / 环境变量注入。
- `ChannelConfig.signKey()` 优先读设备私有 `SharedPreferences(channel_config).upload_sign_key`（「我的 → 签名密钥」可覆盖），否则回退 `BuildConfig.UPLOAD_SIGN_KEY`。
- `configured()` 收紧为「https 地址 + 密钥可用」两者齐备；密钥未注入时保持**未就绪降级**：跳过联网、写守护日志，不报错、不崩、不误报、不降级为不验签通过。`status()` 与 `hot_update_no_channel` 文案同步改为人话「通道未就绪（地址或签名密钥未注入）」。
- 签名头口径不变：`X-Anshou-Signature = Base64(HmacSHA256(签名体, 密钥))`，GET 签名体为完整 URL 字符串、POST 为 JSON body 原文；密钥本值不进日志、不回显、不进回传 JSON 与任何 Release 说明。

### 3. 线上实测与下发结果（由总工完成，如实记录）

- 总工亲自在公网侧实测：**清单拉取、包体拉取、指令拉取、上报四路全通，均带签名验证通过**；**第一份媒体包已下发到服务器并线上验过一致**。
- 此前沙盒侧访问失败系本地脚本请求特征被边缘节点拦截，**与服务无关**；外部实测今后由总工负责，沙盒/客户端侧不再自行向线上地址发测试请求。
- 逐项记录见 `docs/SERVER_DEPLOY.md` §7、`docs/ARCHITECTURE.md` §1.2、`docs/HOT_UPDATE.md` §6 与 `STATUS.md`。

### 4. 沿用与硬约束

固定包名 `com.zjh1934.phoneguard`、固定签名覆盖安装保数据；Muse 与安守永不拦；娱乐应用自动识别默认管控、哥哥零操作；拦截链路（相对锁 + 六条台词轮换 + 形象视频位）、权限全要集中页九项、热更新三类包（TUF Canonical JSON + Chromium 状态机 + Omaha 三段式 + OkHttp/Okio + AtomicFile + Zip Slip 防护）、口令匣、守护日志、抽查截图、指令包验签、UI-SPEC 界面语言、00:05 固定闹钟、Worker 契约自检与五页模拟器截图哈希断言全部保持；凭据与签名材料不进仓库不回显；用户界面只做查看与申请。

## 真机验证清单（本版待验，总工配合）

1. 从 Releases 页下载本版 APK，覆盖安装 v0.1.17（不卸载、不清数据），确认日志 / 口令匣 / 豁免 / 媒体缓存 / `filesDir/hotupdate/` / 权限确认态全部保留。
2. 注入同值密钥后（本地 `local.properties` 或 CI 环境变量 `ANSHOU_UPLOAD_SIGN_KEY` 重新构建），验「热更新检查 / 规则包版本 / 通道状态」显示已配置；未注入密钥的构建应显示「通道未就绪」、不联网、本地版本不变。
3. 总工侧四路实测结论已给出；真机侧验 00:05 闹钟拉取、HTTPS 回传上报与媒体包生效（六条台词轮换、形象视频位）。
4. 邮件兜底与 ntfy 预埋端点仍未接真实账号；第 25 项真机回读与私仓归档仍需总工提供口径与权限。
