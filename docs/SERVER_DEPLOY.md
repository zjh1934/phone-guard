# Cloudflare Worker 中继部署与契约映射（v0.1.17）

本文件是 M16 服务端通道的部署说明与契约对照表。**环境变量、KV namespace id、密钥一律只写名称，不写真实值**；真实值由部署者用 `wrangler secret put` / 本地配置注入，不进公开仓库、不进日志、不进 Release 说明。

## 0. 借鉴来源与落点（不手搓协议）

| 方案 | 许可 / 来源 | 本工程落点 |
|---|---|---|
| Cloudflare 官方 `workers-examples` / `wrangler` templates | MIT，[cloudflare/workers-examples](https://github.com/cloudflare/workers-examples)、[cloudflare/workers-sdk](https://github.com/cloudflare/workers-sdk) | ES module Worker 入口 `export default { fetch(request, env, ctx) }`、`wrangler.toml` 结构与 KV 绑定写法 |
| Cloudflare 官方 Web Crypto / KV / `wrangler secret` 文档 | [developers.cloudflare.com](https://developers.cloudflare.com) | `crypto.subtle` 的 HMAC-SHA256 与 SHA-256、`PACKS.get(key, 'text'|'arrayBuffer')`、`secret put` 注入口径 |
| Chromium Omaha protocol_3.1 | BSD 口径，见 `docs/HOT_UPDATE.md` §0 | Update Check（manifest）→ Download（按 sha256 取包）→ Ping-back（端侧守护日志）三段式 |
| TUF 规范 / python-tuf Canonical JSON | CNCF 规范，见 `docs/HOT_UPDATE.md` §0 | manifest 九字段签名串、版本单调防回滚、逐文件 sha256+size 清单（端侧验签） |
| Node 官方 `node:crypto` / `node:assert` | Node.js 内置 | `scripts/contract_test.mjs` 的端侧 RSA 验签复现与断言，无需第三方运行时依赖 |

Worker 代码位于 `server/worker/src/index.js`，**零运行时依赖**：契约自检、CI 与边缘运行使用同一份 `createApp().fetch(Request, env)` 入口，不需要 npm 安装第三方包即可跑自检（本沙盒 npm registry 被出站策略拒绝，故采用官方模块 Worker 范式而非第三方路由框架）。

## 1. 契约映射（客户端既有端点 → Worker 路由）

派单里的 `/config`、`/pack`、`/report` 是三类契约的简称，实际路径严格按客户端代码与 `docs/HOT_UPDATE.md` §5，Worker 不发明新路径：

| 契约 | 客户端来源 | 实际端点 | 方法 | 签名体 | `X-Anshou-Schema` | Worker 处理 |
|---|---|---|---|---|---|---|
| `/config`（manifest） | `ChannelConfig.hotUpdateManifestUrl(base, type)` / `HotUpdate.checkAndApply()` | `{base}/hotupdate/manifest/{rules,media,dialogue}` | GET | **完整 URL 字符串** | `anshou.hotupdate.v1` | 从 KV `manifest:{type}` 取已签发 manifest 原文，只分发不验签（验签在端侧） |
| `/config`（指令） | `ChannelConfig.instructionEndpoint()` / `InstructionChannel.pull()` | `{base}/instructions/latest` | GET | 完整 URL 字符串 | `anshou.instruction.v1` | 从 KV `instructions/latest` 取内容；未下发时返回 `{"schema":"anshou.instruction.v1","seq":0,"instructions":[]}` |
| `/pack` | `ChannelConfig.hotUpdatePackageUrl(base, sha256)` / `HotUpdate.checkAndApply()` | `{base}/hotupdate/package/{sha256}` | GET | 完整 URL 字符串 | `anshou.hotupdate.v1` | 校验 64 位十六进制 → KV `pack:{sha256}` → `application/zip`，摘要与 manifest 一致 |
| `/report` | `HttpsUploader.submit()` → `ChannelConfig.reportEndpoint()`（配置的地址本身），另留 `/report` 别名 | `{base}` 或 `{base}/report` | POST | **JSON body 原文** | `anshou.report.v1` | 校验 HMAC 与 `schema`，写边缘归档键 `report:{时间戳}:{body 的 sha256}`，回 `{ok, schema, sha256}` |
| 邮件兜底预埋 | 接口预留，客户端本轮不调用 | `{base}/fallback/mail` | GET | 完整 URL 字符串 | `anshou.hotupdate.v1` | 恒返回 503 + `configured: false`，真实账号待总工下发 |
| ntfy 唤醒预埋 | 接口预留，客户端本轮不调用 | `{base}/wake/ntfy` | GET | 完整 URL 字符串 | `anshou.hotupdate.v1` | 恒返回 503 + `configured: false`，真实 topic 待总工下发 |

**签名规则**：`X-Anshou-Signature = Base64(HmacSHA256(签名体, REPORT_SIGN_KEY))`，与 `ChannelConfig.signature()` 完全同口径；GET 签名体是客户端构造的完整 URL 字符串，POST 是请求 body 原文。Worker 用 `crypto.subtle` 复算并**常量时间比较**，密钥未配置时返回 503「拒绝放行（不降级为不验签通过）」，schema 不符返回 400，验签失败返回 401。

**验签分层**：通道层 HMAC 由 Worker 校验；热更新 manifest 的 RSA 签名（`SHA256withRSA` + Canonical JSON + APK 内置 `assets/anshou_public_key.pem`）由端侧 `HotUpdate.verifySignature()` / `verifyStage()` 校验，Worker 只分发已签发内容，不代端侧放行。`docs/COMMAND_PACKET.md` 的指令包签名同理留在端侧。

## 2. 环境变量与绑定（只列名称）

| 名称 | 类型 | 用途 | 注入方式 |
|---|---|---|---|
| `REPORT_SIGN_KEY` | secret | 通道 HMAC 密钥，与客户端 `channel_config.upload_sign_key` 同值 | `wrangler secret put REPORT_SIGN_KEY` |
| `PACKS` | KV namespace binding | manifest / 包体 / 指令 / 回传归档的键空间 | `wrangler kv:namespace create PACKS` 后把 id 本地填入 `wrangler.toml`（不进仓库） |
| `MAIL_WEBHOOK_URL` | secret（预埋） | 邮件兜底接口，本轮未接真实账号 | `wrangler secret put MAIL_WEBHOOK_URL` |
| `NTFY_TOPIC` | secret（预埋） | ntfy 唤醒 topic，本轮未接真实账号 | `wrangler secret put NTFY_TOPIC` |

KV 键名口径：`manifest:{type}`（text）、`pack:{sha256小写}`（arrayBuffer/zip）、`instructions/latest`（text）、`report:{毫秒时间戳}:{body sha256}`（text）。

## 3. 部署步骤（给总工 / 部署者，本轮不执行真实账号操作）

1. 哥哥注册 Cloudflare 并开通 Workers + Workers KV；由总工下发最终 `{base}` 地址。
2. 在 `server/worker/` 下安装部署工具：`npm install`（仅部署机需要；CI 与本地契约自检不依赖它）。
3. `wrangler kv:namespace create PACKS`，把生成的 id 本地填入 `wrangler.toml` 的 `id`（**不要提交真实 id**）。
4. `wrangler secret put REPORT_SIGN_KEY` 等按上表注入；客户端「我的 → 回传地址」配 `{base}`，`upload_sign_key` 配同值密钥。
5. 用 `wrangler kv:key put --binding=PACKS "manifest:media" --path=<已签发 manifest.json>` 与 `"pack:{sha256}" --path=<zip>` 下发内容；已签发示例见 `docs/examples/anshou-media-v0.1.16.manifest.json` 与 `.zip`。
6. `wrangler deploy`；用 `wrangler tail` 观察边缘日志。
7. 端侧在「热更新检查」与 00:05 闹钟触发时验证真实闭环；**本轮未验真实 HTTPS 闭环**，地址未下发前客户端保持未配置降级。

需要账号、域名或权限的环节（Cloudflare 注册、KV 创建、secret 注入、私仓归档）按纪律**停下报告，不绕过**。

## 4. 本地契约自检（可复现命令与实测结果）

命令（无需 npm 安装第三方包、无需 Cloudflare 账号）：

```bash
cd server/worker
npm test          # 等价于 node scripts/contract_test.mjs
```

数据来源全是仓库真件：`docs/examples/anshou-media-v0.1.16.manifest.json`（已签发端点形态）、`docs/examples/anshou-media-v0.1.16.zip`、`app/src/main/assets/anshou_public_key.pem`（APK 内置信任根）；签名头用 Node `createHmac('sha256', KEY)`，Canonical JSON 与 `HotUpdate.canonical()` / `scripts/verify_sample_media_pack.py` 同口径。

实测输出（本轮本地执行，12 项断言，四场景全绿）：

```
== 场景 1：正常（manifest → 端侧验签 → 按 sha256 取包 → 回传上报） ==
OK  GET {base}/hotupdate/manifest/media → 200，schema=anshou.media.v1 version=1
OK  端侧 SHA256withRSA 验签通过（Canonical JSON 与内置公钥同根）
OK  GET {base}/hotupdate/package/2a766b2e520b91c1bd36c0dbce98be7383143ebff28c7c08234acba96d572e73 → 200，zip 4387 字节，sha256 与 manifest 一致
OK  GET {base}/instructions/latest → 200（anshou.instruction.v1 骨架，端侧只记响应码）
OK  POST {base}（/report 契约）→ 200，HMAC(body) 通过并写边缘归档
== 场景 2：验签失败 ==
OK  GET manifest 带错误 X-Anshou-Signature → 401，不降级为不验签通过
OK  POST /report 带错误 HMAC 头 → 401
OK  manifest 签名坏：端侧 SHA256withRSA 拒收、不发 package 请求，Worker 不擅自放行
== 场景 3：版本未变 ==
OK  activeVersion=1 等于 manifest version=1 → 跳过包体下载、本地版本不变
== 场景 4：包缺失 ==
OK  GET {base}/hotupdate/package/000…000 → 404，包缺失不返回 zip
OK  非法 sha256 路径 → 400，不查 KV
OK  X-Anshou-Schema 不符 → 400
契约自检通过：12 项断言，四场景（正常 / 验签失败 / 版本未变 / 包缺失）全绿
```

## 5. CI 接入

`.github/workflows/android-ci.yml` 的 `build-debug-apk` job 末尾有一步 **Worker contract self-test**：

```yaml
- name: Worker contract self-test
  run: node server/worker/scripts/contract_test.mjs
```

ubuntu runner 自带 Node，且自检只用 Node 内置模块与仓库内真件，不访问 npm registry、不需要 Cloudflare 账号。`[release]` 提交触发发版时同一步骤先跑，契约自检不过则 debug job 失败、release / screenshots job 按依赖跳过，防止服务端契约与客户端漂移。保持原有三 job 结构不变。

## 6. 邮件兜底 / ntfy 唤醒接口预埋

字段、状态与端侧后续接入口径见 `docs/CHANNEL_PROTOCOL.md`。本轮 Worker 只预留两个只读状态端点与三个环境变量名，**不接真实账号、不发真实邮件或推送、不接听本中继音频下发**；架构中的位置见 `docs/ARCHITECTURE.md` §1.3 / §1.5。

## 7. 线上部署与实测结论（v0.1.18，由总工完成）

本节结论由总工琳琳在服务端与公网侧亲自实测后下发，**非沙盒侧复测**；客户端与文档只做如实记录，不编造请求/响应数字。

- **服务端已部署上线**：基址 `https://anshou-relay.1934074843.workers.dev`；`REPORT_SIGN_KEY` 已在服务端注入（值经 `wrangler secret put` 写入，不进仓库、不进日志、不回显），与客户端 `upload_sign_key` 同值口径。
- **通道四路全通**：清单（manifest）拉取、包体（pack）拉取、指令（instructions）拉取、回传（report）上报，**均带签名验证通过**。
- **第一份媒体包已下发到服务器并线上验过一致**：总工已在 KV 下发并核对线上包体摘要一致；本轮未在沙盒侧重做 KV 写入与端到端请求。
- **此前沙盒侧访问失败的原因**：本地脚本请求特征被边缘节点拦截，**与服务无关**；外部实测今后由总工负责，沙盒/客户端侧不再自行向线上地址发测试请求。
- **客户端对齐（v0.1.18）**：`ChannelConfig.DEFAULT_BASE_URL` 直接对齐上述基址；签名密钥走构建注入——`app/build.gradle.kts` 读环境变量 `ANSHOU_UPLOAD_SIGN_KEY` 或本地 `local.properties`（被 `.gitignore` 排除）生成 `BuildConfig.UPLOAD_SIGN_KEY`，`ChannelConfig.signKey()` 在设备侧无覆盖值时回退读取。密钥未注入时 `configured()` 为 false，跳过联网并写守护日志，不误报、不降级为不验签通过。设备侧「我的 → 回传地址 / 签名密钥」仍可覆盖。
