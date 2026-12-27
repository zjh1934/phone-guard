# 安守 发版说明

本文件是 CI 自动发布 Release 的说明正文；版本号由 CI 从 `v0.1.0` 起按补丁位递增，与 Release tag 对齐。

## 本版变化（v0.1.17）—— 服务端通道中继落地（M16）

上一版 v0.1.16 的 M15 成果（第 25 项实测结论、媒体包下发客户端、通道客户端预埋）全部沿用；总工审查修复 `5220397` 仍在版本链内。

### 1. Cloudflare Worker 中继（server/worker/）

- 新增 `server/worker/src/index.js`，按客户端 `ChannelConfig.kt` / `HotUpdate.kt` / `ChannelUpload.kt` 与 `docs/HOT_UPDATE.md` 的既有契约实现，不发明新协议：`{base}/hotupdate/manifest/{type}`、`{base}/hotupdate/package/{sha256}`、`{base}/instructions/latest`、POST `{base}`（`/report` 别名）。
- 通道签名与客户端完全同口径：`X-Anshou-Signature = Base64(HmacSHA256(签名体, REPORT_SIGN_KEY))`，GET 签名体为完整 URL 字符串、POST 为 JSON body 原文，`X-Anshou-Schema` 逐端点校验，常量时间比较；密钥未配置返回 503 不降级为不验签通过。
- 验签分层不变：通道 HMAC 由 Worker 校验，热更新 manifest 的 RSA-SHA256 + Canonical JSON 验签仍在端侧（APK 内置公钥），Worker 只分发已签发内容。
- 借鉴 Cloudflare 官方 `workers-examples` / `wrangler` templates 的 ES module Worker 入口与 Web Crypto / KV 文档口径，采用**零运行时依赖**的官方模块 Worker 范式，使契约自检、CI 与边缘运行共用同一份 `createApp().fetch()` 代码；来源逐条见 `docs/SERVER_DEPLOY.md` §0。

### 2. wrangler 配置、部署文档与 CI 契约自检

- `server/worker/wrangler.toml`：只写名称与占位 KV id，不写任何真实值；`docs/SERVER_DEPLOY.md` 给出契约映射表、环境变量名（`REPORT_SIGN_KEY` / `MAIL_WEBHOOK_URL` / `NTFY_TOPIC`）、KV 键口径、部署步骤与可复现自检命令。
- `server/worker/scripts/contract_test.mjs`：用仓库真件（已签发示例 manifest / zip / APK 内置公钥）与 Node 内置模块复现端侧验签，覆盖**正常、验签失败、版本未变、包缺失**四场景，本地实测 12 项断言全绿。
- CI `build-debug-apk` job 新增 `Worker contract self-test` 步骤，三 job 结构不变；自检不过则发版与截图 job 按依赖跳过，防止服务端契约漂移。

### 3. 客户端最小对齐

`ChannelConfig.kt` 把三个端点路径抽成常量与 Worker 路由逐一对齐，并补契约映射注释；**行为不变**：默认未配置地址、只认 https、缺地址时跳过并写守护日志，不报错、不崩、不降级为不验签通过。真实 HTTPS 闭环等总工下发 Cloudflare 地址后再验。

### 4. 邮件兜底 / ntfy 唤醒接口预埋

Worker 预留 `GET {base}/fallback/mail` 与 `GET {base}/wake/ntfy` 两个只读状态端点，恒返回未配置态；`docs/CHANNEL_PROTOCOL.md` 写清预留字段、后续报文与状态口径。**本轮不接真实账号、不发真实邮件或推送、不接听本中继音频下发**；GitHub 私有仓状态归档需总工配合与权限，按纪律停下报告。

### 5. 沿用与硬约束

固定包名 `com.zjh1934.phoneguard`、固定签名覆盖安装保数据；Muse 与安守永不拦；娱乐应用自动识别默认管控、哥哥零操作；拦截链路（相对锁 + 六条台词轮换 + 形象视频位）、权限全要集中页九项、热更新三类包（TUF Canonical JSON + Chromium 状态机 + Omaha 三段式 + OkHttp/Okio + AtomicFile + Zip Slip 防护）、口令匣、守护日志、抽查截图、指令包验签、UI-SPEC 界面语言、00:05 固定闹钟、五页模拟器截图哈希断言全部保持；凭据与签名材料不进仓库不回显。

## 真机验证清单（本版待验，总工配合）

1. 从 Releases 页下载本版 APK，覆盖安装 v0.1.16（不卸载、不清数据），确认日志 / 口令匣 / 豁免 / 媒体缓存 / `filesDir/hotupdate/` / 权限确认态全部保留。
2. 四页导航、状态页四项能力真实状态、蓝球点按 / 长按菜单、拦截页与六条台词轮换。
3. 「我的 → 热更新检查 / 规则包版本 / 通道状态」在地址未配置时明确显示未配置、不误报、不联网、本地版本不变；00:05 闹钟触发时守护日志写「地址未配置，跳过」且不崩。
4. 总工下发 Cloudflare 地址与同值密钥后：验 `/hotupdate/manifest/{type}` 与 `/hotupdate/package/{sha256}` 真实下发闭环、指令拉取响应码、HTTPS 回传上报与边缘归档；坏签名 / 版本未变 / 包缺失 / schema 不符四类响应码逐项对照契约自检结果。
5. 邮件兜底与 ntfy 预埋端点在未配置时返回 503 与 `configured=false`，不接真实账号。
6. 第 25 项自启动 / 后台保活真机回读与私仓归档仍需总工提供口径与权限，本版未做。
