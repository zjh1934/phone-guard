# STATUS · 工程状态

更新时间：2026-12-27（Asia/Shanghai）
当前阶段：**第十六轮：服务端通道中继（Cloudflare Worker）落地 —— 本轮收工，停下等总工验收，不自开下一轮**
本轮交付物：**`v0.1.17` 已发布** —— https://github.com/zjh1934/phone-guard/releases/tag/v0.1.17 ，APK 直链 https://github.com/zjh1934/phone-guard/releases/download/v0.1.17/phone-guard-v0.1.17.apk （3,237,530 字节）
最终 CI run：**https://github.com/zjh1934/phone-guard/actions/runs/52082145434**（CI **#55**，`[release]` 提交 `a1cd847` 触发，**三 job 全 success**）
上一轮收工：v0.1.16（`a5973a9`），M15 三件事与第 25 项结论已由总工验收通过；`5220397` 仍在版本链内。

## 本轮四件事逐项结论（M16）

### 1. server/worker/ Cloudflare Worker 中继，与客户端契约及签名规则严格对齐

- 先读 `ChannelConfig.kt` / `HotUpdate.kt` / `ChannelUpload.kt` / `ChannelPull.kt` 与 `docs/HOT_UPDATE.md` §5、`docs/COMMAND_PACKET.md`，按既有契约实现，**不发明新路径**：`/config` 对应 `{base}/hotupdate/manifest/{rules,media,dialogue}` 与 `{base}/instructions/latest`，`/pack` 对应 `{base}/hotupdate/package/{sha256}`，`/report` 对应 POST `{base}`（另留 `/report` 别名）。映射表见 `docs/SERVER_DEPLOY.md` §1。
- 签名规则逐一对齐：`X-Anshou-Signature = Base64(HmacSHA256(签名体, REPORT_SIGN_KEY))`，GET 签名体为客户端构造的完整 URL 字符串、POST 为 JSON body 原文；`X-Anshou-Schema` 按端点分别为 `anshou.hotupdate.v1` / `anshou.instruction.v1` / `anshou.report.v1`；Worker 用 `crypto.subtle` 复算并常量时间比较，密钥未配置返回 503「拒绝放行（不降级为不验签通过）」。
- 验签分层不变：通道层 HMAC 在 Worker；热更新 manifest 的 `SHA256withRSA` + Canonical JSON 验签仍在端侧（APK 内置 `assets/anshou_public_key.pem`），Worker 只分发已签发内容、不代端侧放行；指令包签名同理留端侧。
- 借鉴来源（注明、不手搓协议/签名/网络层）：Cloudflare 官方 `workers-examples` / `wrangler` templates（MIT）的 ES module Worker 入口与 KV 绑定、官方 Web Crypto HMAC/SHA-256 与 `wrangler secret` 文档口径、Chromium Omaha protocol_3.1 三段式、TUF/python-tuf Canonical JSON、Node 官方 `node:crypto`/`node:assert`。**采用零运行时依赖的官方模块 Worker 范式**：本地半成品原依赖 hono，但本沙盒 npm registry 被出站策略 403 拒绝且 `node_modules` 不完整，故改为官方入口，使契约自检、CI 与边缘运行共用同一份 `createApp().fetch()` 代码，自检不依赖任何第三方包。

### 2. wrangler 配置、部署文档、四场景契约自检并接入 CI

- `server/worker/wrangler.toml`：`name` / `main` / `compatibility_date`、`PACKS` KV 绑定占位 id、secret 名称注释；**环境变量只写名称不写真实值**（`REPORT_SIGN_KEY` / `MAIL_WEBHOOK_URL` / `NTFY_TOPIC`），KV id 由部署者本地填入、不进仓库。
- `docs/SERVER_DEPLOY.md`：借鉴来源表、契约映射表、变量名与 KV 键口径、部署步骤、可复现自检命令与实测输出、CI 接入说明；`docs/CHANNEL_PROTOCOL.md` 写邮件兜底 / ntfy 预埋字段与状态口径。
- `server/worker/scripts/contract_test.mjs` 用仓库真件（已签发示例 manifest / zip / APK 内置公钥）与 Node 内置模块复现端侧验签；本地 `npm test` 实测 **12 项断言、四场景全绿**：
  - 正常：manifest 200（`anshou.media.v1` version=1）、端侧 RSA 验签通过、按 sha256 取包 200（zip 4387 字节、摘要一致）、指令骨架 200、POST /report 200 且写边缘归档；
  - 验签失败：GET/POST 错误 HMAC 头 → 401、manifest 签名坏 → 端侧拒收且不发 package 请求；
  - 版本未变：`activeVersion=1` 等于 manifest version=1 → 跳过包体下载、本地版本不变（不写错误日志，5220397 口径）；
  - 包缺失：全零摘要 → 404、非法摘要 → 400、schema 不符 → 400。
- CI 接入：`.github/workflows/android-ci.yml` 的 `build-debug-apk` job 加 `Worker contract self-test` 步骤（`node server/worker/scripts/contract_test.mjs`），**三 job 结构不变**；CI #55 实测该步骤 `completed / success`，自检不过则 release / screenshots job 按依赖跳过，防契约漂移。

### 3. 客户端只做必要对齐，未配置地址保持降级不误报

`ChannelConfig.kt` 把三个端点路径抽成 `PATH_INSTRUCTIONS` / `PATH_MANIFEST` / `PATH_PACKAGE` 常量与 Worker 路由逐一对应，并补契约映射注释；**行为不变**：`configured()` 只认 https、默认未配置、缺地址时跳过并写守护日志，不报错、不崩、不降级为不验签通过。真实 HTTPS 闭环等总工下发 Cloudflare 地址后再验。

### 4. 邮件兜底 / ntfy 只预埋接口与文档，不接真实账号

Worker 预留 `GET {base}/fallback/mail` 与 `GET {base}/wake/ntfy` 两个只读状态端点（同样先验通道 HMAC 与 schema），未配置对应环境变量时恒返回 503 + `ok=false` / `configured=false` + 人话原因；`docs/CHANNEL_PROTOCOL.md` 写清预留字段、后续报文签名与「推送不作为指令」口径。**本轮不接真实账号、不发真实邮件或推送、不接听本中继音频下发**；GitHub 私有仓状态归档需总工配合与权限，按纪律停下报告，不绕过。

## 最终 CI #55 各 job 结论（run 52082145434）

| job | 结论 | 关键步骤 |
|---|---|---|
| `Build debug APK` | **success** | `Assemble debug APK` success；`Worker contract self-test` success（四场景 12 项断言）；debug artifact 3,696,031 字节 |
| `Signed release APK + GitHub Release` | **success** | 签名 Secrets 校验、keystore 还原、`assembleRelease`、`apksigner verify`、同签名同包名比对、从 v0.1.16 递增 `v0.1.17` 打 tag、创建 Release 上传签名 APK 3,237,530 字节 |
| `Emulator screenshots (four pages + intercept)` | **success** | 官方 android-35 google_apis x86_64 模拟器装本版 APK、四页切页 + 拦截页 force-stop 重截、五图完整性自检、v0.1.9 撞图核实、五图挂 Release 附件 |

## 五页模拟器截图（逐张真实哈希，挂 v0.1.17 Release 附件）

| 附件 | 字节 | sha256 |
|---|---|---|
| `anshou-v0.1.17-status.png` | 307,763 | `3e0b3f995f12b22ca027eaa0779d6dcd8d5b3f6b69f0bf6692c80bdfe0736416` |
| `anshou-v0.1.17-control.png` | 169,373 | `3813aa6a19d4275c2b858ab96ee07044c7d743a59e8f6181221037546d29fdf8` |
| `anshou-v0.1.17-instructions.png` | 132,002 | `6f73f33d5a81ca9058a067fdcd31f9a4c808ab2f40ecbbbca9001edbc5dcfdaa` |
| `anshou-v0.1.17-mine.png` | 266,377 | `f5f3b27df368071dfaea9eeeb76a7c2b4db3d4c5e7e6bbac852585206be3223a` |
| `anshou-v0.1.17-intercept.png` | 194,428 | `ee381270b482ad85e102868e8a63288915496f72dc75cc99958a84b14ee4bf39` |

五张哈希**两两不同**，截图 artifact `phone-guard-v0.1.17-screenshots` 1,012,659 字节；哈希值来自 CI check-run notice，资产字节与地址来自 Release API。

## 文档与结构同步

`CODEMAP.md` 已同步：顶层树补 `docs/SERVER_DEPLOY.md`、`docs/CHANNEL_PROTOCOL.md`、`server/worker/` 四个文件；CI 描述补 Worker 契约自检；`v0.1.17 结构变化` 章节；默认 `versionName=0.1.17` 与 `app/build.gradle.kts` 对齐。`docs/HOT_UPDATE.md` §6 的「仍未做」改为「服务端代码已落地、地址待下发、闭环未验」；`docs/ARCHITECTURE.md` §1.2、`README.md` 轮次表、`docs/RELEASE_NOTES.md`（v0.1.17 正文与真机清单）同步；`.gitignore` 挡住 `server/worker/node_modules/`、`.wrangler/`、`.dev.vars`，暂存扫描确认依赖目录与凭据零入库。

## 硬约束与沿用（未改）

固定包名 `com.zjh1934.phoneguard`、固定签名覆盖安装保数据；Muse 与安守永不拦；娱乐应用自动识别默认管控、哥哥零操作；拦截链路（相对锁 + 六条台词轮换 + 形象视频位）、权限全要集中页九项、热更新三类包（TUF Canonical JSON + Chromium 状态机 + Omaha 三段式 + OkHttp/Okio + AtomicFile + Zip Slip 防护）、口令匣、守护日志、抽查截图、指令包验签、UI-SPEC 界面语言、00:05 固定闹钟、五页模拟器截图哈希断言全部保持；凭据与签名材料不进仓库不回显；用户界面只做查看与申请。

## keystore 备份方式（不写口令本身）

- keystore 文件仅在沙盒外置路径 `/data/workspace/release.keystore`，口令与别名信息在沙盒外置文件 `/data/workspace/.release_signing`；二者**均未进入仓库、未回显**，且被 `.gitignore` 挡住。
- CI 侧备份即四个 Actions Secrets（`RELEASE_KEYSTORE_BASE64`、`RELEASE_KEYSTORE_PASSWORD`、`RELEASE_KEY_ALIAS`、`RELEASE_KEY_PASSWORD`），只写不可读，值不在日志、artifact 或 Release 说明里。
- 长期备份要求：由用户/总工把 keystore 做**离线冷备**（加密 U 盘或密码管理器附件），store 口令、key 口令、别名**分开保管**；重建 CI 时重新写入四个 Secrets。密钥丢失或换 keystore 即无法覆盖安装升级。
- 公开证书 SHA-256 指纹见 `docs/SIGNING.md`；指令包/热更新包/示例媒体包的签名私钥仅沙盒外置 `/data/workspace/.command_private_key.pem`，APK 内置验签公钥；Worker 的 `REPORT_SIGN_KEY` 等 secret 只列名称，值由部署者注入、不进仓库。

## 已验证（本轮）

- **CI 实跑**：run **52082145434（#55）三 job 全 success**，各 job 结论与上表一致；发版提交 `a1cd847` 带 `[release]`，tag 由 CI 从 v0.1.16 递增到 `v0.1.17`。
- **本地契约自检**：`cd server/worker && npm test` 实测 12 项断言、四场景（正常 / 验签失败 / 版本未变 / 包缺失）全绿；CI 同名步骤亦 success。
- **静态与纪律**：XML 良构、`@string` / `R.id` / `R.string` 引用一致性、workflow YAML、`bash -n` 全通过；`git diff --cached` 扫描确认 `node_modules` 零暂存、凭据与签名材料零命中、未回显。
- **Release 与资产**：v0.1.17 非 draft、APK 与五张截图附件齐全，字节与哈希见上文表格；沿用 M15 及更早各版已验收成果。

## 未验证（本轮）

- **真机 / 真实服务端**：Cloudflare 地址待哥哥注册 / 总工下发，`wrangler deploy` 与真实 HTTPS 上报 / 指令闭环、端到端三类包下发、00:05 闹钟真实拉取均未验；客户端保持未配置降级。清单见 v0.1.17 Release 正文。
- **覆盖安装保数据**：v0.1.16 → v0.1.17 真机覆盖安装待验（CI 只做同签名同包名静态比对）。
- **截图画面内容**：Release 附件下载端点在本沙盒被出站策略 403 拒绝，只从 API 读到文件名、字节数与 CI notice 的 sha256；画面由总工从附件做第三方视角验收。
- **需账号/权限停下报告项**：Cloudflare 账号与域名、KV namespace 创建与 secret 注入、邮件兜底真实账号、ntfy 真实 topic、GitHub 私有仓归档权限、第 25 项真机回读口径（Shizuku / 系统授权）——均按纪律停下报告，不绕过、不伪造读数。
- **架构未接入项**：TUF 完整角色分工与门限签名、URL 多镜像回退、三类包跨包事务、听本中继网络闭环、服务端签发口令验签、`InstructionChannel` 响应体解析与规则落地（当前只记响应码）。
- **已知边界**：`queryEvents` 历史窗口；部分 ROM 后台启动与无障碍保活限制；`QUERY_ALL_PACKAGES` 隐私管控影响识别覆盖度；`SCHEDULE_EXACT_ALARM` 被撤销时退回固定窗口；Actions v4 系 Node 20 弃用告警与 `setup-java@v4` 迁移提示（仅告警）。本沙盒 npm registry 被出站策略 403 拒绝，故 wrangler 本地 `dev` / `deploy` 不可执行，契约自检改为零依赖 Node 内置模块方案。

## 下一步（等总工验收，不自行开下一轮）

1. 总工从 Release 附件做五页截图第三方视角验收；真机按 v0.1.17 Release 正文清单逐项验证，重点覆盖安装保数据与地址未配置降级。
2. 哥哥注册 Cloudflare、总工下发 `{base}` 地址与同值密钥后，按 `docs/SERVER_DEPLOY.md` §3 部署并验收真实 `/config`、`/pack`、`/report` 闭环、指令拉取与 HTTPS 上报；四类异常响应码对照契约自检结果。
3. 需账号/权限的第 25 项真机回读、私仓归档、邮件兜底与 ntfy 真实接入，等总工下发口径后按轮次处理。
4. 任何结构变化同步 `CODEMAP.md`，每轮收工更新本文件。
