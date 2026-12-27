# 安守 签名指令包格式（v0.1.6 预留）

本轮只支持**本地文件导入**：我的页「导入指令包」→ 系统文件选择器选 `.json` → 端侧验签后执行。网络下发通道未接通，示例包在 `docs/examples/command-packet-v0.1.6.json`。

> v0.1.11 起另有**统一热更新**通道（`docs/HOT_UPDATE.md`）：规则包 / 媒体包 / 台词包走下载→验签→解压→切换→失败回滚，与本文的指令包是两套独立格式；两者共用 APK 内置 RSA 验签公钥 `assets/anshou_public_key.pem` 这一信任根，但签名串、版本号口径与端点互不相同。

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

导入 `docs/examples/command-packet-v0.1.6.json` 后：阈值变为 45 分钟、补充调整名单新增 `com.example.demo`；再到管控页「规则」看当前拦截状态的人话说明，指令页能看到导入记录。示例包签名由沙盒外置私钥生成，私钥未进仓库、未回显。
