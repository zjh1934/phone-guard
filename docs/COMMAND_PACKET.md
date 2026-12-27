# 安守 签名指令包格式（v0.1.6 起，v0.2.0 扩 v2 并接通网络下发）

两种到达方式共用同一验签落地口径：**本地文件导入**（我的页「导入指令包」选 `.json`）与**网络拉取**（指令通道 `GET /instructions/latest`，v0.2.0 起端侧解析响应体并落地）。v1 格式见 §1–5；v2（一包多段）见 §6。

> v0.1.11 起另有**统一热更新**通道（`docs/HOT_UPDATE.md`）：规则包 / 媒体包 / 台词包走下载→验签→解压→切换→失败回滚，与本文的指令包是两套独立格式；两者共用 APK 内置 RSA 验签公钥 `assets/anshou_public_key.pem` 这一信任根，但签名串、版本号口径与端点互不相同。
> **信任根换代（v0.2.0）**：原 root-01 私钥遗失，v0.2.0 起换 root-02 密钥对：新公钥随壳替换 `assets/anshou_public_key.pem`，热更新 manifest 的 `key_id` 同步改为 `anshou-root-02`；root-01 签发的旧包（含 v0.1.6 示例指令包与 v0.1.16 示例媒体包）在新壳上验签不再通过，示例包已用 root-02 重新签发。

## 1. 包结构

```json
{
  "version": 1,
  "nonce": "每条指令唯一的随机串",
  "timestamp": 1798340820349,
  "seq": 1,
  "payload": {
    "mode": "DAILY",
    "daily_limit_minutes": 45,
    "focus_start_hour": 22,
    "focus_end_hour": 7,
    "intercept_enabled": true,
    "entertainment_add": ["com.example.demo"],
    "entertainment_remove": []
  },
  "signature": "base64(RSA-SHA256 签名)"
}
```

| 字段 | 类型 | 说明 |
|---|---|---|
| `version` | int | 固定 `1`，其他值直接拒绝 |
| `nonce` | string | 唯一随机串，端侧去重（最多留 100 条） |
| `timestamp` | long | 毫秒时间戳，须落在当前时间 ±365 天内（离线导入场景放宽；接实时通道后由总工下发收紧） |
| `seq` | long | 单调递增，小于等于上次已应用 seq 即拒绝 |
| `payload` | object | 见下表；**所有字段可选**，缺省沿用本地值 |
| `signature` | string | Base64 的 `SHA256withRSA` 签名，签名串见第 2 节 |

### payload 字段白名单

| 字段 | 取值 | 作用 |
|---|---|---|
| `mode` | `DAILY` / `FOCUS` | 日常（只统计，达阈值/进专注时段才拦）/ 专注（娱乐应用一打开就拦） |
| `daily_limit_minutes` | 1–1440 | 今日娱乐累计阈值，达到即进入拦截态 |
| `focus_start_hour` / `focus_end_hour` | 0–23 | 专注时段，start>end 表示跨夜（默认 22–7） |
| `intercept_enabled` | bool | 拦截总开关；关掉后只统计不拦 |
| `entertainment_add` / `entertainment_remove` | 包名数组 | 增删**补充调整**名单；内置表与自动识别结果不受指令包删改 |

## 2. 规范化签名串（canonical）

字段顺序写死、与 JSON 排版/缩进/键顺序无关，用 `|` 连接；缺失字段为空串，两个名单数组排序后逗号连接：

```
1|nonce|timestamp|seq|mode|daily_limit_minutes|focus_start_hour|focus_end_hour|intercept_enabled|entertainment_add(sorted,comma)|entertainment_remove(sorted,comma)
```

示例包对应串：

```
1|anshou-example-packet-0001|1798340820349|1|DAILY|45|22|7|true|com.example.demo|
```

签名算法：`SHA256withRSA`（PKCS#1 v1.5），对 canonical 的 UTF-8 字节签名后 Base64（无换行）填入 `signature`。
验签公钥随包内置于 `app/src/main/assets/anshou_public_key.pem`（PEM / X.509 SubjectPublicKeyInfo）；**签名私钥不进入客户端与公开仓**，只在守护方离线保管，符合 `docs/ARCHITECTURE.md`「信任根与密钥」。

## 3. 端侧处理顺序（写死）

1. 解析 JSON，校验 `version / nonce / timestamp / seq / signature` 齐备；
2. 用内置公钥验签 canonical；**验签失败即丢弃**，写指令层日志，不改任何规则；
3. 重放防护：时间戳窗口 → `seq` 单调 → `nonce` 去重（验签通过后才推进 seq/nonce 状态）；
4. 按字段白名单更新 `GuardRules`（模式 / 阈值 / 专注时段 / 开关），再增删 `EntertainmentApps.selected()`；
5. 指令层日志记「导入签名指令包：验签通过并执行 · seq=…」与名单增删条数。

## 4. 规则如何生效

指令包更新后的规则立即被 `GuardRules.evaluate()` 与 `GuardEngine.shouldIntercept()` 读取：管控页「规则」chip 下会用一句人话写明**当前是否拦截、为什么**；真机拦截仍依赖无障碍服务、`SYSTEM_ALERT_WINDOW` 与使用情况访问三项授权。

## 5. 示例包验收

导入 `docs/examples/command-packet-v0.1.6.json` 后：阈值变为 45 分钟、补充调整名单新增 `com.example.demo`；再到管控页「规则」看当前拦截状态的人话说明，指令页能看到导入记录。示例包签名由沙盒外置私钥生成，私钥未进仓库、未回显（v0.2.0 起为 root-02 重新签发）。

## 6. v2：一包多段（v0.2.0，网络下发主格式）

设计总纲见 `docs/HOT_UPDATE_ROADMAP.md` §3。外层信封与 v1 同形（`version` 改为 `2`），`payload` 由扁平规则字段改为**段对象**，每段可选、缺省跳过：

```json
{
  "version": 2,
  "nonce": "linlin-随机串",
  "timestamp": 1798340820349,
  "seq": 42,
  "payload": {
    "rules": { "mode": "DAILY", "daily_limit_minutes": 60, "entertainment_add": [] },
    "message": { "message_id": "m-001", "kind": "words", "text": "……", "sent_at": "2026-12-27 22:00" },
    "passcodes": ["口令行1", "口令行2"],
    "unlock_decision": { "request_id": "r-001", "approved": true, "minutes": 30, "note": "……" },
    "actions": [ { "type": "open_app", "package": "com.example", "label": "打开示例" } ],
    "wake_after_seconds": 0
  },
  "signature": "base64(RSA-SHA256 签名)"
}
```

### 6.1 段语义与端侧落地

| 段 | 落地 | 失败口径 |
|---|---|---|
| `rules` | 字段与 v1 payload 白名单完全一致 → `GuardRules.applyCommand` + 娱乐名单增删 | 整段失败只记该段 |
| `message` | `LinlinWords.applyDownlink`：写留言、置未读（蓝球粉点）；`kind` ∈ `words`（留言）/ `diary`（守护日记）/ `reply`（回复，同时清「等琳琳回应」态） | text 为空跳过 |
| `passcodes` | 逐行走 `PasscodeVault.importText` 同一解析（格式 + 防伪校验 + 去重），回执报入匣/重复/无效计数 | 防伪不过的行跳过计数 |
| `unlock_decision` | 批准且 minutes>0 → 写放行截止时刻，`GuardRules` 豁免口径与口令匣同级；拒绝 → 存附言供界面展示；两种都清等待态 | — |
| `actions` | L3 脚本编排：本版**只记账进时间线、暂不执行**，等 `ActionRunner` 落地后开启执行 | — |
| `wake_after_seconds` | 本版仅记录，定时拉取节奏不变 | — |

逐段落地互不阻塞；落地完成后经 `/report` 上报一条 `instruction_receipt`（seq + 逐段人话结果）。

### 6.2 v2 规范化签名串（canonical v2）

```
2|nonce|timestamp|seq|rules段|message_id|口令摘要|审批摘要|动作摘要
```

- rules 段 = `mode|daily_limit_minutes|focus_start_hour|focus_end_hour|intercept_enabled|add(sorted,comma)|remove(sorted,comma)`（与 v1 同字段口径，缺省空串；段缺省时整段为空串）
- message_id = `message.message_id`（段缺省为空串）
- 口令摘要 = 口令行排序后以换行连接的 SHA-256 hex（无口令行为空串）
- 审批摘要 = `request_id:approved:minutes`（approved 为 `true`/`false`）
- 动作摘要 = 各步 `type` 按原顺序逗号连接（顺序敏感，不排序）

签发端实现：琳琳沙盒 `~/workspace/anshou-issuer/issue.py`（与端侧 `CommandPacket.canonicalV2` 逐字对齐，改一处必须同改另一处并过示例包自检）。

### 6.3 防重放与时间窗（v2 沿用 v1 机制，窗口分来源）

nonce 去重（100 条）+ seq 单调 + 时间戳窗口：**网络来源 24 小时**、本地文件导入 365 天。验签通过后才推进 seq/nonce 状态。服务端空态占位（`{"schema": "...", "seq": 0, "instructions": []}`，无 `signature` 字段）由端侧识别为「暂无新指令」跳过，不喂验签。

### 6.4 服务端写入面

`PUT /instructions/latest`：只接受 `X-Anshou-Admin: 1` + 以独立管理密钥 `ADMIN_SIGN_KEY` 对**请求 URL** 计算的 HMAC（设备侧 `REPORT_SIGN_KEY` 只有读权限）；Worker 做结构校验后写 KV `instructions/latest`，并向 ntfy 主题发空唤醒信号（只唤醒不传内容，未配置则跳过）。
