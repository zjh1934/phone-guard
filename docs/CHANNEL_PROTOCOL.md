# 邮件兜底 / ntfy 唤醒接口预埋（v0.1.17）

架构位置见 `docs/ARCHITECTURE.md` §1.3（邮件兜底通道）与 §1.5（ntfy 唤醒通道）；中继主体契约见 `docs/SERVER_DEPLOY.md`。**本轮只做接口预埋与文档，不接真实账号、不发真实邮件或推送、不接听本中继个性化音频下发。**

## 1. 现状与边界

- Cloudflare 地址待哥哥注册 / 总工下发；客户端 `ChannelConfig` 默认未配置，`configured()` 只认 `https://`，缺地址时跳过并写守护日志，不报错、不崩、不降级为不验签通过。
- Worker `server/worker/src/index.js` 预留两个只读状态端点：`GET {base}/fallback/mail`、`GET {base}/wake/ntfy`，与其他端点一样先验通道 HMAC 与 `X-Anshou-Schema`，未配置对应环境变量时恒返回 503 且 `ok=false`、`configured=false`、人话原因「真实账号待总工下发」。
- 客户端本轮**不调用**这两个端点，也不新增发邮件 / 订阅推送代码；端侧守护链路、拦截链路、热更新三类包、00:05 闹钟均不受影响。

## 2. 预留配置名（只列名称，不写真值）

| 名称 | 注入方式 | 后续用途 |
|---|---|---|
| `MAIL_WEBHOOK_URL` | `wrangler secret put MAIL_WEBHOOK_URL` | 实时中继不可达时承载签名指令与状态回报的邮件通道入口 |
| `NTFY_TOPIC` | `wrangler secret put NTFY_TOPIC` | 端侧休眠 / 实时通道不可达时的唤醒 topic |

两者都不进仓库、不进日志、不进回传 JSON、不进 Release 说明。`wrangler.toml` 只保留名称注释与 KV 绑定占位 id。

## 3. 后续接入的报文与状态口径（预埋字段，本轮不实现）

- **邮件兜底**：报文同样签名（`SHA256withRSA` + Canonical JSON 口径同 `docs/COMMAND_PACKET.md`），中继不可达时由兜底侧承载指令；端侧不把邮件正文直接当指令执行，先走验签与重放防护。
- **ntfy 唤醒**：中继 / 兜底侧发推送拉起 App，App 唤醒后**主动向已验签通道取指令**，推送正文只作提示，不作为指令；唤醒事件与取指令结果纳入状态归档，以区分「未送达」与「已送达未执行」。
- **状态归档**：GitHub 私有仓归档运行状态、规则版本、验签 / 回滚事件与执行结果摘要；私有仓与公开代码仓分离，归档内容不含密钥、不含未脱敏个人数据。需总工提供私有仓与权限，按纪律停下报告，不绕过。
- **响应字段**：两个状态端点返回 `{ ok, configured, reason }`，后续接通真实账号后可扩 `topic`/`lastEvent` 等字段，但 `configured` 与通道 HMAC 校验口径不变。

## 4. 依赖与来源

接口分层与「推送不作为指令」的口径沿用本项目 `docs/ARCHITECTURE.md` 与 `docs/HOT_UPDATE.md` 的既有设计；Worker 侧 Web Crypto / KV / 模块 Worker 写法借鉴 Cloudflare 官方 `workers-examples` 与 `wrangler` 文档（MIT / 官方文档，见 `docs/SERVER_DEPLOY.md` §0）。本轮不引入新的第三方运行时依赖。
