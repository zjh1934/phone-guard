# STATUS · 工程状态

更新时间：2026-12-27（Asia/Shanghai）
当前阶段：**第十七轮（M17）：客户端通道对齐已上线服务端 —— 发版进行中，最终 CI 与 Release 地址在收工回填提交补齐**
上一轮收工：**v0.1.17 已发布** —— https://github.com/zjh1934/phone-guard/releases/tag/v0.1.17 ，APK 直链 https://github.com/zjh1934/phone-guard/releases/download/v0.1.17/phone-guard-v0.1.17.apk （3,237,530 字节），CI #55 / run 52082145434 三 job 全绿；总工审查修复 `5220397` 仍在版本链内。

## M17 三件事逐项结论

### 1. 客户端通道地址对齐线上服务端，密钥沿用注入方式不进仓库

- `ChannelConfig.DEFAULT_BASE_URL` 直接对齐总工已部署的 `https://anshou-relay.1934074843.workers.dev`（地址不是密钥，可写进仓库）；`url()` 改为「设备侧 `upload_url` 优先、未配置回落默认基址」；三个端点路径常量（`PATH_INSTRUCTIONS` / `PATH_MANIFEST` / `PATH_PACKAGE`）与 Worker 路由一一对应不变，签名头口径（`X-Anshou-Signature = Base64(HmacSHA256(签名体, 密钥))`，GET=完整 URL 字符串 / POST=JSON body 原文）与 `X-Anshou-Schema` 逐端点取值不变。
- **签名密钥注入做法（不写进公开仓库）**：`app/build.gradle.kts` 从环境变量 `ANSHOU_UPLOAD_SIGN_KEY` 或本地 `local.properties` 读取，生成 `BuildConfig.UPLOAD_SIGN_KEY`；`local.properties` 已被 `.gitignore` 的 `/local.properties` 排除，CI 侧可用同名 Actions Secret / 环境变量注入。`ChannelConfig.signKey()` 优先读设备私有 `SharedPreferences(channel_config).upload_sign_key`（「我的 → 签名密钥」可覆盖），否则回退构建注入值；密钥本值不进仓库、不进日志、不进界面回显、不进回传 JSON 与任何 Release 说明。
- `configured()` 收紧为「https 地址 + 密钥可用」两者齐备；密钥未注入时保持**未就绪降级**：跳过联网并写守护日志，不报错、不崩、不误报、不降级为不验签通过。`status()` 与 `hot_update_no_channel` 文案同步改为人话「通道未就绪（地址或签名密钥未注入）」。设备侧「我的 → 回传地址」仍可覆盖基址（覆盖值只存设备私有配置）。

### 2. 文档与 STATUS 如实记录本次实测与下发结果（由总工完成）

- **总工琳琳已在服务端与公网侧亲自实测**：服务端部署于 `https://anshou-relay.1934074843.workers.dev`，`REPORT_SIGN_KEY` 已注入；**清单（manifest）拉取、包体（pack）拉取、指令（instructions）拉取、回传（report）上报四路全通，均带签名验证通过**；**第一份媒体包已下发到 KV 并线上验过一致**。KV 已在 Cloudflare 仪表板绑定 `anshou-packs`（Git 构建沿用仪表板绑定）。
- **此前沙盒侧访问失败的原因**：本地脚本请求特征被边缘节点拦截，**与服务无关**；外部实测今后由总工负责，沙盒 / 客户端侧不再自行向线上地址发测试请求。本节结论由总工下发，**非沙盒侧复测**，不编造任何请求 / 响应数字。
- 记录位置：`docs/SERVER_DEPLOY.md` §7（线上部署与实测结论）、`docs/ARCHITECTURE.md` §1.2、`docs/HOT_UPDATE.md` §3/§6、`docs/RELEASE_NOTES.md`（v0.1.18 正文）、`README.md` 轮次表、`CODEMAP.md` v0.1.18 结构变化章节与本文件。

### 3. 发版 v0.1.18、CI 全绿、五页截图回挂

本条在收工回填提交里以真实工具输出补齐：最终 CI run 编号与各 job 结论、Release 地址与 APK 直链、五页截图逐张字节与 sha256、已验证 / 未验证分层。发版提交带 `[release]`，版本号由 CI 从 `v0.1.17` 递增为 `v0.1.18`；`docs/RELEASE_NOTES.md` 已写 v0.1.18 正文与真机验证清单。

## 硬约束与沿用（未改）

固定包名 `com.zjh1934.phoneguard`、固定签名覆盖安装保数据；Muse 与安守永不拦；娱乐应用自动识别默认管控、哥哥零操作；拦截链路（相对锁 + 六条台词轮换 + 形象视频位）、权限全要集中页九项、热更新三类包（TUF Canonical JSON + Chromium 状态机 + Omaha 三段式 + OkHttp/Okio + AtomicFile + Zip Slip 防护）、口令匣、守护日志、抽查截图、指令包验签、UI-SPEC 界面语言、00:05 固定闹钟、Worker 契约自检与五页模拟器截图哈希断言全部保持；凭据与签名材料不进仓库不回显；用户界面只做查看与申请。

## keystore 与密钥备份口径（不写口令本身）

- keystore 文件仅在沙盒外置路径 `/data/workspace/release.keystore`，口令与别名信息在沙盒外置 `/data/workspace/.release_signing`；二者均未进入仓库、未回显，且被 `.gitignore` 挡住。
- CI 侧备份即四个 Actions Secrets（`RELEASE_KEYSTORE_BASE64`、`RELEASE_KEYSTORE_PASSWORD`、`RELEASE_KEY_ALIAS`、`RELEASE_KEY_PASSWORD`），只写不可读；重建 CI 时重新写入即可，密钥丢失或换 keystore 即无法覆盖安装升级。
- 通道密钥：服务端 `REPORT_SIGN_KEY` 由总工 `wrangler secret put` 注入；客户端 `BuildConfig.UPLOAD_SIGN_KEY` 由 `ANSHOU_UPLOAD_SIGN_KEY` 环境变量或本地 `local.properties` 构建注入，设备侧覆盖值只存 `SharedPreferences(channel_config)`。**密钥本值不进仓库、不进日志、不进界面回显、不进回传 JSON 与任何 Release 说明**。

## 已验证（本轮，发版前）

- 静态检查实测通过：XML 良构、`@string` / `R.string` / `R.id` 引用一致性、workflow YAML 可解析、`scripts/capture_screenshots.sh` 与 `scripts/probe_autostart.sh` 通过 `bash -n`；`server/worker/scripts/contract_test.mjs` 直接运行仍为 **12 项断言、四场景（正常 / 验签失败 / 版本未变 / 包缺失）全绿**。
- 全仓与暂存扫描确认：密钥本值零命中、未回显；`node_modules/`、`local.properties`、签名材料未进仓库。默认 `versionName=0.1.18` 与 `app/build.gradle.kts`、`CODEMAP.md` 一致。
- **总工侧实测（非沙盒复测）**：四路带签名验证全通、第一份媒体包下发并线上核对一致，见 §2。

## 未验证（本轮）

- 真机：覆盖安装 v0.1.17 保数据、注入同值密钥后的「已配置」态与四类端点真机闭环、未注入密钥构建的「通道未就绪」降级、00:05 闹钟拉取与 HTTPS 回传上报、媒体包生效（六条台词轮换与形象视频位）；清单见 v0.1.18 Release 正文。
- 五页截图画面内容：Release 附件下载端点在本沙盒被出站策略 403 拒绝，只核到文件名、字节数与 CI notice 哈希，画面由总工从附件做第三方视角验收。
- 外部实测按总工定案由总工负责，沙盒侧不自行向线上地址发测试请求；服务端 KV 写入与端到端请求数字由总工提供结论，本文件不编造。
- 未接入：邮件兜底与 ntfy 真实账号、GitHub 私有仓归档、第 25 项真机回读口径（Shizuku / 系统授权）、TUF 完整角色与门限签名、URL 多镜像回退、三类包跨包事务、听本中继网络闭环、服务端签发口令验签、`InstructionChannel` 响应体解析与规则落地。
- 已知边界：`queryEvents` 历史窗口、部分 ROM 后台启动与无障碍保活限制、`QUERY_ALL_PACKAGES` 隐私管控影响识别覆盖度、`SCHEDULE_EXACT_ALARM` 被撤销时退回固定窗口、Actions v4 系 Node 20 弃用与 `setup-java@v4` 迁移提示（仅告警）；本沙盒 npm registry 被出站策略 403 拒绝，wrangler 本地 `dev`/`deploy` 不可执行。

## 下一步（等总工验收，不自行开下一轮）

1. 总工从 v0.1.18 Release 附件做五页截图第三方视角验收；真机按 Release 正文清单逐项验证，重点覆盖安装保数据与密钥注入 / 未注入两态。
2. 第 25 项真机回读、私仓归档、邮件兜底与 ntfy 真实接入，等总工下发口径与权限后按轮次处理。
3. 任何结构变化同步 `CODEMAP.md`，每轮收工更新本文件。
