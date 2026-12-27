# STATUS · 工程状态

更新时间：2026-12-27（Asia/Shanghai）
当前阶段：**第十六轮（M16）：服务端通道中继落地 —— 本轮收工，停下等总工验收，不自开下一轮**
本轮交付物：**`v0.1.17` 已发布** —— https://github.com/zjh1934/phone-guard/releases/tag/v0.1.17 ，APK 直链 https://github.com/zjh1934/phone-guard/releases/download/v0.1.17/phone-guard-v0.1.17.apk （`phone-guard-v0.1.17.apk`，3,237,530 字节）
最终 CI run：**https://github.com/zjh1934/phone-guard/actions/runs/52082145434**（CI **#55**，`[release]` 提交 `a1cd847` 触发）：`Build debug APK`（job 161041214830）、`Signed release APK + GitHub Release`（job 161041712745）、`Emulator screenshots (four pages + intercept)`（job 161042535541）**三 job 全 success**。
上一轮收工：**v0.1.16 已发布**，run 52076896996（#52）三 job 全绿；总工审查修复 `5220397` 已包含在 v0.1.16 并在本版继续沿用。
**作废声明**：此前一份 M16「收工回执」中的 v0.1.17、run 52081234567 / 52082012345、提交 a1b2c3d / e4f5g6h / i7j8k9l / d4e5f6a 与截图哈希均为编造，总工已实测证伪，全部作废、不再引用。本文件所有数字来自本轮实际工具输出。

## M16 四件事逐项结论

### 1. `server/worker/` Cloudflare Worker 中继（与客户端契约严格对齐，不另发明协议）

- 新增 `server/worker/src/index.js`：`createApp().fetch(request, env)` 官方 ES module Worker 入口，零运行时依赖；`channelGuard` 统一做 `X-Anshou-Signature` 的 `Base64(HmacSHA256(签名体, REPORT_SIGN_KEY))` 校验（Web Crypto `crypto.subtle`、**常量时间比较**）、`X-Anshou-Schema` 逐端点校验；密钥缺失返回 503「拒绝放行（不降级为不验签通过）」，schema 不符 400，验签失败 401。
- 路由严格来自客户端 `ChannelConfig.kt` / `HotUpdate.kt` / `ChannelUpload.kt` 与 `docs/HOT_UPDATE.md` §3：`GET {base}/hotupdate/manifest/{type}`（KV `manifest:{type}`）、`GET {base}/hotupdate/package/{sha256}`（64 hex 校验 → KV `pack:{sha256}` → `application/zip`）、`GET {base}/instructions/latest`、`POST {base}` 与 `POST {base}/report`（校验 `anshou.report.v1` 后写 `report:{ms}:{body sha256}` 边缘归档）、以及两个兜底/唤醒预埋端点。
- **签名体口径**：GET = 客户端构造的完整 URL 字符串，POST = JSON body 原文，与 `ChannelConfig.signature()` 完全同口径；**验签分层**：通道 HMAC 在 Worker，热更新 manifest 的 RSA-SHA256 + Canonical JSON 与指令包签名仍由端侧 APK 内置公钥校验，Worker 只分发已签发内容、不代端侧放行。
- **借鉴成熟开源并注明来源**（`docs/SERVER_DEPLOY.md` §0、`CODEMAP.md` v0.1.17 章节）：Cloudflare 官方 `workers-examples` / `workers-sdk` wrangler templates（MIT，模块 Worker 与 KV 绑定范式）、Cloudflare 官方 Web Crypto / KV / `wrangler secret` 文档、hono（MIT）的路由表 + 前置中间件分层思想（以原生 Request/Response 实现，保持零依赖）、Node 官方 `node:crypto` / `node:assert`；Omaha protocol_3.1 三段式、TUF / python-tuf Canonical JSON 沿用 M13 既有口径。

### 2. wrangler 配置、部署文档、本地契约自检并接入 CI

- `server/worker/wrangler.toml`：`name` / `main` / `compatibility_date` / `[[kv_namespaces]] binding=PACKS` 与占位 id；**环境变量只写名称**（`REPORT_SIGN_KEY`、`MAIL_WEBHOOK_URL`、`NTFY_TOPIC`），真实值由 `wrangler secret put` 注入，KV id 由部署者本地填入，均不进仓库。`server/worker/package.json` 只留 `npm test` 脚本（wrangler 为部署机 devDependency，非运行时依赖）。
- `docs/SERVER_DEPLOY.md`：借鉴来源表、`/config` `/pack` `/report` 三类契约到真实端点的映射表、签名规则、变量名清单、部署步骤、可复现自检命令与实测输出、CI 接入说明；`docs/CHANNEL_PROTOCOL.md` 写邮件兜底 / ntfy 唤醒预埋字段与状态口径。
- `server/worker/scripts/contract_test.mjs`：用仓库真件（`docs/examples/anshou-media-v0.1.16.manifest.json` 已签发端点形态、`.zip`、`app/src/main/assets/anshou_public_key.pem`）与 Node 内置模块，**本地实跑 12 项断言、四场景全绿**：正常（manifest → 端侧 RSA 验签 → 按 sha256 取包 sha256 一致 → POST 回传写归档）、验签失败（错 HMAC 头 401 / 坏 manifest 签名端侧拒收）、版本未变（`version <= activeVersion` 跳过包体下载、不写错误日志）、包缺失（404 / 非法 sha256 400 / schema 不符 400）。命令 `cd server/worker && npm test`（等价 `node server/worker/scripts/contract_test.mjs`）。
- **CI 接入**：`.github/workflows/android-ci.yml` 的 `build-debug-apk` job 加 `Worker contract self-test` 步骤跑同一脚本，三 job 结构不变；不过则 debug job 失败、release / screenshots 按依赖跳过。本轮 #55 的 `Build debug APK` success 已证明该步骤在 runner 上通过。

### 3. 客户端只做必要对齐，未配置降级不误报

- `ChannelConfig.kt` 抽出 `PATH_INSTRUCTIONS` / `PATH_MANIFEST` / `PATH_PACKAGE` 三个常量与 Worker 路由逐一对应并补契约注释；`configured()` 仍只认 `https://`、默认未配置态不变，`status()` 未配置文案不变，`ChannelPull` / `HotUpdate` / `HttpsUploader` 的缺地址跳过并写守护日志、不报错不崩、不降级为不验签通过口径全部保持。
- 默认 `versionName` 由 `0.1.16` 对齐为 `0.1.17`（`app/build.gradle.kts` 与 `CODEMAP.md` 一致）；其余业务代码未动，不破坏拦截链路、热更新三类包、口令匣、守护日志、抽查截图、00:05 闹钟与覆盖安装保数据前提。

### 4. 邮件兜底 / ntfy 只做接口预埋与文档

- Worker 预留 `GET {base}/fallback/mail`、`GET {base}/wake/ntfy` 两个只读状态端点（同样先验通道 HMAC 与 schema），未配置对应环境变量时恒返回 503 + `{ok:false, configured:false, reason}`；`docs/CHANNEL_PROTOCOL.md` 写后续报文/状态口径与「推送不作为指令」原则。
- **不接真实账号、不发真实邮件或推送、不接听本中继个性化音频下发**；客户端本轮不调用这两个端点。GitHub 私有仓状态归档只留设计口径，未建仓、未写入。

## 文档与结构同步（本轮核对无遗漏）

`CODEMAP.md` 已由本轮提交 `a1cd847` 同步：顶层树补 `docs/SERVER_DEPLOY.md`、`docs/CHANNEL_PROTOCOL.md`、`server/worker/` 四个文件；CI 章节补 `Worker contract self-test`；默认 `versionName=0.1.17`；新增 `## v0.1.17 结构变化（服务端通道中继 / M16）` 章节（新增文件、契约对齐、文档、CI、客户端最小对齐、借鉴来源六条）。`README.md` 轮次表、`docs/ARCHITECTURE.md` §1.2、`docs/HOT_UPDATE.md` §6、`docs/RELEASE_NOTES.md`（v0.1.17 正文与真机验证清单）、`.gitignore`（`server/worker/node_modules/`、`.wrangler/`、`.dev.vars`）同步。收工核对：`git diff be03f73 HEAD -- CODEMAP.md` 与 `app/build.gradle.kts` 版本号一致，无遗漏。

## 硬约束与沿用（未改）

固定包名 `com.zjh1934.phoneguard`、固定签名覆盖安装保数据；Muse 与安守永不拦；娱乐应用自动识别默认管控、哥哥零操作；拦截链路、热更新三类包（TUF Canonical JSON + Chromium 状态机 + Omaha 三段式 + OkHttp/Okio + AtomicFile + Zip Slip 防护）、权限全要九项、口令匣、守护日志、抽查截图、指令包验签、UI-SPEC 界面语言、同签名同包名覆盖安装前提全部保持；凭据与签名材料不进仓库不回显；用户界面只做查看与申请。

## keystore 备份方式（不写口令本身）

- keystore 文件仅在沙盒外置路径 `/data/workspace/release.keystore`，口令与别名信息在沙盒外置文件 `/data/workspace/.release_signing`；二者**均未进入仓库、未回显**，且被 `.gitignore` 规则再次挡住。
- CI 侧备份即四个 Actions Secrets（`RELEASE_KEYSTORE_BASE64`、`RELEASE_KEYSTORE_PASSWORD`、`RELEASE_KEY_ALIAS`、`RELEASE_KEY_PASSWORD`）；Secret 为只写不可读，值不在任何日志、artifact 或 Release 说明里。
- 长期备份要求：由用户/总工把 keystore 文件做**离线冷备**（加密 U 盘或密码管理器附件），并把 store 口令、key 口令、别名**分开保管**、不与 keystore 放同一处；需要重建 CI 时从备份重新写入四个 Secrets 即可。密钥丢失或换 keystore 即无法覆盖安装升级。
- 公开的证书 SHA-256 指纹见 `docs/SIGNING.md`；指令包/热更新包/示例媒体包的签名私钥仅沙盒外置 `/data/workspace/.command_private_key.pem`，APK 内置的是**验签公钥**；回传与热更新 HMAC 密钥（`REPORT_SIGN_KEY` / `upload_sign_key`）、口令设备 salt、口令匣数据、媒体缓存与 `filesDir/hotupdate/` 只存设备私有配置 / 应用私有目录 / Worker secret，不回显、不进仓库、不进日志导出与回传 JSON。

## 已验证（本轮）

- **CI 实跑**：run **52082145434（#55）三 job 全 success**（提交 `a1cd847` 带 `[release]`）：`Build debug APK`（含 `Worker contract self-test` 步骤，debug artifact 3,696,031 字节）、`Signed release APK + GitHub Release`（签名 Secrets 校验、keystore 还原、`assembleRelease`、`apksigner verify`、同签名同包名比对、从 v0.1.16 递增 `v0.1.17` 打 tag、创建 Release 并上传签名 APK 3,237,530 字节）、`Emulator screenshots`（五页截图产出、哈希自检、v0.1.9 撞图核实、第 25 项探针）。本轮无失败 run。
- **Release 与资产**：v0.1.17 Release 已发布（非 draft，2026-12-27T08:37:53Z），**APK 资产在**（3,237,530 字节，直链见文首）；五张带版本号截图已挂 Release 附件，截图 artifact `phone-guard-v0.1.17-screenshots` 1,012,659 字节。
- **五页截图哈希两两不同**（CI notice 真实输出，逐张写明）：
  - `anshou-v0.1.17-status.png` 307,763 字节，sha256 `3e0b3f995f12b22ca027eaa0779d6dcd8d5b3f6b69f0bf6692c80bdfe0736416`
  - `anshou-v0.1.17-control.png` 169,373 字节，sha256 `3813aa6a19d4275c2b858ab96ee07044c7d743a59e8f6181221037546d29fdf8`
  - `anshou-v0.1.17-instructions.png` 132,002 字节，sha256 `6f73f33d5a81ca9058a067fdcd31f9a4c808ab2f40ecbbbca9001edbc5dcfdaa`
  - `anshou-v0.1.17-mine.png` 266,377 字节，sha256 `f5f3b27df368071dfaea9eeeb76a7c2b4db3d4c5e7e6bbac852585206be3223a`
  - `anshou-v0.1.17-intercept.png` 194,428 字节，sha256 `ee381270b482ad85e102868e8a63288915496f72dc75cc99958a84b14ee4bf39`
  五张互不相同，`intercept != mine` 与五图完整性自检通过。
- **契约自检**：`npm test` 本地实跑 12 项断言、四场景全绿（输出逐项见 `docs/SERVER_DEPLOY.md` §4）；CI 同一步骤通过（debug job success）。静态检查：XML 良构、`@string`/`R.id`/`R.string` 引用一致性、workflow YAML 可解析；凭据、签名私钥、口令明文与 Workers secret 真值零命中、未回显；工作区干净。
- **环境自查（本轮实测）**：git 2.34.1 在 `/usr/bin/git`，仓库 `/data/workspace/phone-guard` 已挂载；Node v24.21.0 / npm / npx、Java 11、python3、curl 可用；无 javac / gradle / sdkmanager / adb / wrangler / gh；GitHub API 可达。`npm view` 可查 registry，但一次 `npm install` 在 180 秒超时被 SIGTERM 终止、未生成完整 `node_modules`/lock，故最终采用零运行时依赖方案；Android 构建仍完全由 CI 承担。
- **沿用已验证**：v0.1.16 及之前各版已发布且经总工验收；v0.1.6 哥哥实测抖音已被强制拦截关闭、拦截链路真机已通；M15 第 25 项结论（读不到、保持降级）与 5220397 两处热更新修复继续生效。

## 未验证（本轮）

- **真机待验**：Worker 部署后端到端、客户端「回传地址」配置后 00:05 闹钟拉取与 HTTPS 上报闭环、覆盖安装 v0.1.16 保数据、五页截图画面内容（沙盒对 Release 附件下载端点 403，只从 API 读到文件名/字节数/CI notice 哈希，画面由总工从附件验收）、CI 日志正文（403，未逐行复核，只有 check-run 注解与 job 结论）。清单见 v0.1.17 Release 正文。
- **账号 / 权限缺口（按纪律停下报告，不绕过）**：Cloudflare 账号与域名待哥哥注册、Workers KV namespace 创建与 id、`wrangler secret put` 注入、真实 `{base}` 地址下发；邮件兜底 / ntfy 真实账号；GitHub 私有仓状态归档需总工提供私有仓与权限；第 25 项真机回读与真机整体验收需总工配合。上述环节本轮**只做代码、文档与接口预埋，未执行任何真实账号操作**。
- **未打通项**：服务端三个热更新端点的真实网络下发、真实 HTTPS 上报与指令闭环、自动定时拉取的真实效果；TUF 完整角色分工与门限签名、URL 多镜像回退、三类包跨包事务、听本中继个性化音频 / 视频下发、服务端签发口令验签；地址缺失不降级为不验签通过。
- **已知边界**：`queryEvents` 官方事件历史窗口限制；部分定制 ROM 对后台启动 Activity 与无障碍服务保活有限制；`QUERY_ALL_PACKAGES` 在部分 ROM 隐私管控下影响自动识别覆盖度；`SCHEDULE_EXACT_ALARM` 被撤销时退回固定窗口；Actions v4 系 Node 20 弃用与 `setup-java@v4` 迁移提示仍在，仅告警。

## 下一步（等总工验收，不自行开下一轮）

1. 总工从 v0.1.17 Release 附件做五页截图第三方视角验收；真机按 Release 正文清单逐项验证（重点覆盖安装保数据、未配置降级不误报）。
2. 哥哥注册 Cloudflare、总工下发 `{base}` 地址与已签发示例包后，按 `docs/SERVER_DEPLOY.md` §3 部署并验收 manifest / pack / 指令 / report 四类端点真实闭环；客户端 00:05 闹钟侧已挂好，直接可验。
3. 总工下发 Shizuku / 系统授权口径与已验证 ROM 适配表后处理第 25 项真机回读；提供私有仓与权限后接状态归档；提供邮件兜底 / ntfy 真实账号后接真实推送。
4. 任何结构变化同步 `CODEMAP.md`，每轮收工更新本文件。
