# R21 · Muse 控制面（元宝主开发）

更新：2026-12-27。目标：让 **Muse 能按守卫程序控制这台手机**，但把「怎么才能动手机」这件事做成硬闸门，而不是把安守变成一个裸远程控制壳。

## 0. 借鉴来源与许可

本项目大量轮子来自 **rootremon/RekanBridge**（`https://github.com/rootremon/RekanBridge`，MIT License）。实测其链路可跑通、且中继同为 Cloudflare Workers，与安守 `anshou-relay.1934074843.workers.dev` 同构，因此按「能扒的轮子直接扒、不符合安守边界的收紧」处理。

RekanBridge 版权与 MIT 许可声明随其仓库 `LICENSE`；本文件记录**实际借鉴的部件与改动**，便于回溯：

| RekanBridge 部件 | 安守对应 | 改动 |
|---|---|---|
| `android/.../Crypto.kt`（HKDF-SHA256 / AES-256-GCM / verifier） | `MuseCrypto.kt` | info 串改为 `anshou-muse-v1-*`，配对码前缀 `AM1.`；纯 JVM |
| `Session.kt` / `Guard` | `MuseSession.kt` / `MuseGuard` | 硬阻断改为金融/设置/安守/Muse/锁屏；敏感词改中英双语；会话闸门查熄屏与锁屏 |
| `Dedup.kt` / `DedupPolicy` | `CommandDedup.kt` | 口径不变，缓存落 `filesDir/muse_dedup.tsv` |
| `ShellGuard.kt` | `MuseShellGuard.kt` | 凭据模式改安守的 key 名与包名 |
| `ProgramParser.kt` / `GuardedRunner` / `LoopDetector` | `GuardedProgram.kt` | 原语收紧为 9 个封闭低风险 op；步数 40→20；守卫只留 5 类 |
| `ShortcutEngine.kt` / ShortcutRegistry | `ShortcutRegistry.kt` | 砍掉 binder recipe、app_component、geo、mailto 之外的高风险项；参数严格字符白名单 |
| `ConfirmActivity.kt` / ConfirmGate | `MuseConfirmActivity.kt` | 中文人话 + 安守 24dp 白卡；60 秒无回答按拒绝 |
| `A11yKeeper.kt` | `A11yKeeper.kt` | 只写回安守自己那条无障碍服务，退避 5s→10min |
| `relay/src/index.js`（命令/结果队列、TTL、verifier 鉴权） | `server/worker/src/index.js` 的 `/muse/*` | 用已有 KV + `expirationTtl`，不引入 Durable Object；单用户队列上限 20 |
| `cli/rb3.py`（配对、密文信封、同 cmd_id 重试） | `tools/muse_ctl.py` | 只保留 pair / status / program / raw，Python + cryptography |

**R22 补搬（哥哥定案：操作手机就是核心）**：`Executor.kt`（30+ 命令类型）、`Batch.kt`/`BatchParser.kt`（批次与取消）、`SkillStore.kt`/`SkillEngine`（技能存回放）、`OcrEngine.kt`（OCR 行与模板）、`V3Logic.kt`/`Refs.kt`（守卫、ref、屏幕指纹）、`BridgeAccessibilityService` 的手势/节点/截图/树能力 → `MuseExecutor.kt` + `GuardAccessibilityService` 扩展，命令口径对齐 `docs/protocol.md`。详见 §5。

**R23 补搬（终极目标：Muse 是伸在手机里动手的一只手）**：`IPrivileged.aidl`/`PrivilegedService.kt`/`ShizukuBridge.kt` → `IMusePrivileged.aidl`/`MusePrivilegedService.kt`/`MusePrivileged.kt`；`SkillStore.saveTrajectory`+`SkillEngine.replay` → `skill_compile`；指令包规则段落地口径 → `rules_*`/`apps_*` 命令；`Executor.executeShell` 闸门顺序照搬。见 §5.1。

**仍未接**：`WsClient.kt`/`Cbor.kt` 的 WebSocket+CBOR 双通道、ML Kit OCR 与模板样本库、`BinderEngine`  recipes。原因见 §5.1，不是产品边界收紧。

## 1. 链路

```
Muse / 守护方 CLI (tools/muse_ctl.py)        安守 App (MuseChannel.kt)         Cloudflare Worker (同一个 relay)
  配对码 AM1.<device_id>.<token>      ← 手机页面显示一次     |
  encKey / verifier = HKDF(token)                        | 只存 verifier + 密文
  {iv, ct} = AES-256-GCM(encKey, 命令明文)  ── POST /muse/cmd ──→ KV(60s TTL)
                                         ← GET /muse/poll ── 取密文、解密、去重、执行
  收到结果密文并解开  ←── GET /muse/result ── POST /muse/result ── KV(120s TTL)，命令此时才出队
```

- 中继**只见密文**：`muse:cmd:<id>:<cmd_id>` 存的是 `{cmd_id, iv, ct}`，`muse:result:*` 存 `{iv, ct}`；没有任何端点接收 token 或明文。
- verifier 与 encKey 用不同 HKDF info 派生，泄露 verifier 不能解密；鉴权头 `X-Anshou-Muse-Auth = HMAC-SHA256(verifier, "<device_id>.<ts>")` 十六进制，服务端拒绝 ±120s 时钟偏移。
- 命令 60s、结果 120s 过期，队列上限 20；命令在「结果到达」才出队，配合端上 `CommandDedup` 达成 **at-most-once**（重投同 cmd_id 回存结果，绝不重复动手机）。

## 2. 会话闸门（安全默认）

只有用户在「我的 → Muse 控制会话」主动点「打开控制会话」，`MuseChannel.startLoop()` 才以 4 秒间隔轮询；会话只活在进程内存，进程死即失效。以下任一立即结束：熄屏、锁屏、30 分钟无命令、点「停止会话」、重新生成配对码。会话结束轮询线程立刻退出，**不常驻后台、不额外耗电**。

硬阻断（`MuseGuard.isBlocked`）：金融/钱包类包名子串、`com.android.settings`、安守自身、Muse 自身、锁屏。名单写死在 APK 里，签名指令包也改不了；命中返回 `blocked_app`。密码/PIN/OTP 字段永不代填（`looksLikePasswordField`）。

敏感动作（闹钟/计时器 `skip_ui=true` 等）走 `MuseConfirmGate`：手机弹「只准这一次 / 这个会话都准 / 不要」，60 秒无回答按拒绝；拒绝结果要进去重缓存，避免重投再弹一次窗。

## 3. L3 封闭原语程序

命令明文形态（CLI 发什么，端上就解析什么）：

```json
{
  "id": "c<epoch_ms>-<rand>", "ts": 1766850000, "type": "program",
  "max_ms": 60000, "shot_on_fail": "crop", "record": true,
  "steps": [
    {"do": "assert_pkg", "pkg": "com.android.deskclock", "expect": {"pkg": "com.android.deskclock"}},
    {"do": "show_message", "text": "早点休息，别熬太晚。", "expect_after": {"absent_text": "错误"}},
    {"do": "wait", "ms": 800},
    {"do": "snap"}
  ]
}
```

- 原语白名单 9 个：`assert_pkg` `assert_text` `absent_text` `wait` `show_message` `set_brightness` `shortcut` `key_back` `snap`。**新增原语必须发 APK**（L0 冻结壳口径），不下发表达式、变量、跳转、循环、可执行代码。
- 上限：20 步、总时长 60s（硬上限 120s）、`wait.ms ≤ 8000`、`set_brightness.value ∈ [0,1]`、`on_fail` 只允许 `stop`。
- 每步顺序：循环检测 → 等就绪（会话/前台包闸门）→ `expect` 守卫 → **动作** → 稳定 150ms → `expect_after` 守卫 → 记轨迹。守卫在动作之前求值，失败即停，返回 `guard_failed` + 失败步号 + 屏幕指纹 + 已执行步数。
- 守卫 5 类，恰好一个键：`pkg` / `text` / `absent_text` / `fp` / `fp_fuzzy{sids,min}`（Jaccard ≥0.9）。屏幕内容一律是**不可信数据**，只作守卫求值，绝不解释为指令。
- `LoopDetector` 拦「同一屏幕指纹 + 同一动作」重复 → `stuck`。
- 屏幕指纹 `fp` = SHA256(包名 + 排序后文本集) 前 16 位；`sids` 为逐文本哈希前 8 位。数据来自 `GuardAccessibilityService` 的事件驱动前台包缓存与只读 `rootInActiveWindow` 文本遍历，不做轮询、不截图外传。
- 结果含 `fp_start` / `fp_end` / `step_ms` / `steps_executed` / `trajectory`，为审计与后续技能回放留料（本轮未做技能编译回放）。

错误码：`session_inactive` `screen_off` `a11y_off` `blocked_app` `denied_by_user` `guard_failed` `stuck` `timeout` `invalid_program` `unknown_type` `internal` `shortcut_unknown`。瞬态拒绝（会话/熄屏/无障碍）不进去重缓存，重投时重新判定；执行过的（含 `denied_by_user`）一律缓存。

## 4. 中继端点（`server/worker/src/index.js`）

`X-Anshou-Schema: anshou.muse.v1`；不走 `REPORT_SIGN_KEY` 的通道 HMAC，改用配对 verifier 鉴权。

| 方法 | 路径 | 谁调 | 说明 |
|---|---|---|---|
| POST | `/muse/register` | 手机 | 注册 `verifier_b64`；用自带 verifier 自证 |
| POST | `/muse/cmd` | CLI | 存 `{cmd_id,iv,ct}`，60s TTL；同 id 返回 `dedup:true` |
| GET | `/muse/poll?device_id=` | 手机 | 取最早一条密文命令，不删；更新 `last_seen` |
| POST | `/muse/result` | 手机 | 存结果密文 120s TTL，命令此时出队 |
| GET | `/muse/result?device_id=&cmd_id=` | CLI | 取结果密文或 `null` |
| GET | `/muse/status?device_id=` | 双方 | `paired` / `pending_cmds` / `last_seen` |

`server/worker/scripts/muse_contract_test.mjs` 用 Node 内置 crypto 跑 9 项断言：注册、verifier 鉴权不符、时钟偏移、KV 只有密文无明文、poll 密文可解、同 id 重投 dedup、结果到达才出队、结果密文可解、队列清空。CI debug job 已接入该自检。

## 5. R22 方向修正：开放操作面（哥哥定案）

R21 收口时把 RekanBridge 的执行面砍成 9 个封闭原语，是**主开发自己加的收紧**，不是产品要求。哥哥明确：「Muse 操作手机」就是核心，RekanBridge 的现成轮子要直接用。R22 起按此定案：

- **命令面全开**：`MuseExecutor.kt` 承接 `Executor.kt` / `Batch.kt` / `SkillStore.kt` / `SkillEngine` / `OcrEngine` / `V3Logic.kt` 的语义，命令类型与参数口径对齐其 `docs/protocol.md`；`program` 的带守卫编排保留为可选用法，不再是唯一入口。
- **界面**：「我的 → Muse 控制会话」仍是开关会话 / 看配对码 / 看审计的二级页；操作由守护方 CLI / 上层工具下发，不在手机界面上做遥控器（避免自己拦自己）。
- **仍保留的闸门**（这些不是"只读限制"）：用户主动开会话、熄屏/锁屏/空闲即停、端到端密文、cmd_id at-most-once、自保硬阻断、敏感动作手机确认、shell 拒绝清单、轨迹与错误码审计。
- **R23 再修正**：金融/钱包/`com.android.settings` 整类硬阻断也是主开发自作主张的过度收紧，与「随便操控手机」冲突，已收窄为只保自保底线（安守自身、Muse 自身、锁屏界面）；敏感文字仍触发手机确认。

## 5.1 R23 · 终极目标推进（哥哥定案）

> 这软件的终极目标：Muse 是伸在手机里动手的一只手，能随便操控手机、随便拦截娱乐应用，写个脚本过来就能执行自动化任务。

- **① 随便拦截娱乐应用**：`rules_get` / `rules_set` / `apps_add` / `apps_remove`，复用指令包 v2 规则段的落地口径（`GuardRules.applyCommand` + `EntertainmentApps.save`）——模式、阈值、专注时段、拦截开关、娱乐名单增删，Muse 一条命令即刻生效，写指令层日志（内容不记）。
- **② 写脚本执行自动化任务**：`batch` 轨迹现在带每步原始参数，新增 `skill_compile` 把一次任务编成技能，`skill_replay` 回放；配合 `batch_cancel`、200 步 / 120s 上限、`muse_trajectory.json` 落盘，形成「执行 → 编译 → 回放」闭环。
- **③ Shizuku 特权通道已接**：`IMusePrivileged.aidl` + `MusePrivilegedService`（借鉴 RekanBridge `PrivilegedService.runShell`）+ `MusePrivileged`（UserService 绑定），`shell*` 六类真能执行。五道闸门：会话页「特权命令」开关 → `MuseShellGuard` 拒绝清单 → Shizuku 就绪 → 手机逐命令确认 → UserService 执行；权限页新增「软件授权（Shizuku）」项给出真实授权入口。
- **④ 真机交互修复**：管控页 RecyclerView 的垂直手势不再被 `SwipeRefreshLayout`/`ScrollView` 吃掉（下拉刷新只在状态页启用 + 宫格请求父链不拦截）；权限页去掉 `resolveActivity` 硬门槛，国产 ROM 特殊权限页能真正跳过去。
- **仍未接**（如实，不是边界收紧）：`ocr` 用无障碍节点文本+坐标，ML Kit 版与 NCC 模板样本库可替换；`WsClient.kt`/`Cbor.kt` 的 WebSocket+CBOR 双通道未替换现有 Worker 队列；`BinderEngine` 的 binder recipes 未单独搬（shell 通道已覆盖其用途）。
- Worker 的 `/muse/*` 服务端部署与端到端真机联调**直接跟哥哥对接**，不再等派单。
- 指令包 v2、root-02 信任根、热更新三类包契约字段一个未改；R20 的 RecyclerView 宫格与白屏修复成果原样保留。

## 5.2 R24 · 链路打通与假按钮接通（哥哥反馈：点不动、注册没接通）

**端侧断链根因（已修）**：`MuseChannel` 的 `register` / `pollOnce` / `postResult` 全部误用 `ChannelConfig.configured()` 做门槛，而该函数要求构建注入 `UPLOAD_SIGN_KEY`；CI 上没有该密钥，于是**所有 Muse 网络动作被静默跳过**——点「注册到中继」只显示"通道未就绪"，会话开着也永远收不到命令。Muse 的鉴权靠配对码派生的 verifier（HMAC），与通道签名密钥毫无关系。现改为独立的 `ready(ctx)`（只认 https 地址），并补：

- `probe(ctx)`：真实 GET `/muse/status`，明确区分「中继可达且端点已部署 / 404 未部署 / 403 拒绝 / 网络不可达」。
- `diagnose(ctx)`：人话列出中继、鉴权方式、设备 ID、会话/轮询、屏幕、无障碍、特权通道状态。
- 会话页新增「链路自检」按钮；点「打开控制会话」时注册结果**回显到页面**，不再静默；注册失败也照常开 4 秒轮询，服务端恢复后自动接上。
- 「我的 → 守护工具」新增 9 个真实入口（通道状态 / 规则包版本 / 回传地址 / 热更新检查 / 导入指令包 / 导入媒体包 / 日志导出 / 回传导出 / 守护抽查），这些动作实现早已存在，以前界面没入口，看起来像"冻结页 / 假按钮"。
- 「通道状态」页改为可点的「链路自检」页，其余信息页加「刷新」按钮。

**服务端缺口（唯一剩余，需凭据）**：线上 `https://anshou-relay.1934074843.workers.dev` 仍是旧版 Worker，`/muse/*` 代码一直在仓库 `server/worker/src/index.js` 但没部署上线，所以真机注册与命令队列仍不通。沙盒出口对该域名返回 403 `policy_default_denied`（网络策略拒绝，非 Worker 响应），因此**无法从沙盒验证或部署**。已备好两条一键通路：

1. `server/worker/deploy.sh`：给 `CLOUDFLARE_API_TOKEN` 即自动查/建 KV namespace、生成临时部署配置、`wrangler deploy`、自检 `/muse/status` 不再是 404。
2. CI 新增 `deploy-worker` job：仓库 Secrets 里加同名 `CLOUDFLARE_API_TOKEN`，push 到 main 自动部署；没有 token 时 job 跳过，不影响出包。

部署完成后链路即闭合：手机「打开控制会话」→ register → CLI `pair` → `act` 下发 → 4 秒轮询取密文 → 执行 → 结果密文回队列。App 的「回传地址」设置页可改中继基址，CLI `pair --relay` 可指定同一地址，不写死域名。

## 5.3 R25 · 线上部署已验证，链路闭合（Muse 完成了剩余那步）

哥哥说卡住的 Worker 部署由 Muse 做掉了。没有凭话就信：新增 `server/worker/scripts/relay_e2e_check.mjs`，从 CI runner（与沙盒不同网络出口）用 Node 内置 crypto/fetch 对**真实线上 Worker** 跑完整链路，逐行结果转成 CI annotations 可审计。沙盒出口访问该域名仍是 403 `policy_default_denied`（网络策略），但 CI 出站可达，验证不在沙盒里做。

**实测结论（run 52200644164，随机 device_id，token 不出进程）**

| 步骤 | 结果 |
|---|---|
| POST `/muse/register` | 200，verifier 已存，token 未上传 |
| GET `/muse/status` 鉴权不符 | 401（线上真在验 verifier） |
| POST `/muse/cmd` | 200，请求体只有 `{iv,ct}` 密文 |
| GET `/muse/poll` | **第 9 轮（约 32s）**取到密文，端侧同一 encKey 解开与原文一致 |
| 同 cmd_id 重投 | `dedup=true` |
| POST `/muse/result` → GET `/muse/result` | 200，结果密文可解密，与原文一致 |
| GET `/muse/status` | `pending_cmds` 短暂残留（delete 传播中） |

**关键发现：Cloudflare KV 是最终一致，不是逻辑断链。** 队列 `put` 之后 `list` 立刻读看不到新键（官方传播上限 60s），线上实测约 32s；`delete` 同理，结果已能取回但 status 的 pending 还会残留一会儿。同进程契约自检用的是内存 Map，所以之前没暴露这个延迟。手机端 `MuseChannel` 本来就是 4 秒一轮，天然会等到；真正会翻车的是守护方 CLI：旧的 `--wait` 默认 20/30/40s，光等命令可见就用掉 32s，必然误报"未见结果"。

**本轮据此做的适配（都不需要重新部署 Worker）**
- `tools/muse_ctl.py` 新增 `DEFAULT_WAIT = 120`，`status` / `program` / `act` / `raw` 四个子命令统一；超时提示补上"中继 KV 传播较慢"。
- `relay_e2e_check.mjs` 的 poll 改按手机 4s 轮询口径最多 16 轮（覆盖 60s 上限）并记录第几轮取到；结果读取容忍 20s 传播；末步 pending 只作延迟观测，不把传播延迟误判为链路断裂。
- CI 新增 `relay-e2e` job，每次 push 从真实 Worker 跑一遍，结论落 annotations。

**已知风险与后续优化（需下次重新部署 Worker 才能生效，本轮不动线上代码）**：`MUSE_CMD_TTL=60` 对 32s 实测传播余量偏小，建议提到 300；根治延迟要换 Durable Object 强一致队列（RekanBridge 就是这么做的）或单键队列索引替代 `list`。当前端侧 `CommandDedup` 仍保证动作 at-most-once，重投安全。

**现在可以真跑的链路**：手机「我的 → Muse 控制会话 → 打开控制会话」→ register → 守护方 `./tools/muse_ctl.py pair "AM1.<device_id>.<token>" --relay https://anshou-relay.1934074843.workers.dev` → `act tap '{"x":540,"y":1200}'` → 手机 4s 轮询取密文 → 执行 → 结果密文回队列 → CLI 打印。**下发到执行可能有半分钟级延迟**，属线上 KV 特性，不是命令丢了。

## 5.4 R26 · 真机反馈修复（点不动 / 后台发烫 / 一键复制）

哥哥真机截图：Muse 敏感动作确认弹窗（"想以 shell (UID 2000) 执行：input keyevent 3"），反馈「点不动、后台发烫、配对指令这些东西要能一键复制」。三件都有明确根因，不是玄学。

**① 点不动 = 确认弹窗死锁（真因）**
`MuseConfirmGate.request()` 与 `answer()` 都标了 `@Synchronized`，而 `request` 在持有 `MuseConfirmGate` 监视器时调 `latch.await(60, SECONDS)`。`CountDownLatch.await` 只 park 线程，**不释放 Java 监视器锁**；用户点按钮 → UI 线程进 `answer()` 等锁 → 弹窗僵死整整 60 秒，看起来就是"按钮点不动"，UI 线程卡死也是发烫/卡顿的一部分。修复：去掉两处 `@Synchronized`，靠 `@Volatile` + `AtomicBoolean` 保证"只有第一次回答算数"，`await` 不持任何锁。另：半透明 window 是 modal，点卡片外以前毫无反应也像卡死，现在点弹窗外等价于「不要」，卡片本身吃掉点击避免误拒绝；60 秒超时同样按拒绝。

**② 后台发烫 = 恒定 4 秒 HTTPS + 熄屏不退线程**
旧 `startLoop` 无条件 4s 一轮 HTTP，且循环条件只看 `running && MuseSession.active`，熄屏后线程不退、只是命令层拒绝；线上 KV 传播实测 28–32s，4s 轮询也快不了一个数量级，纯唤醒耗电。现在：
- **自适应退避**：取到命令立刻回 4s 快节奏（连续批次不受影响）；无命令按 4→8→15→30s 退避，上限 `POLL_MAX_INTERVAL_MS=30_000`。
- **熄屏/锁屏立即结束会话并退出线程**（`screenUsable()` 用 `PowerManager.isInteractive` + `KeyguardManager.isKeyguardLocked`），与"熄屏即停"口径一致。
- `A11yKeeper.tick` 最多 60s 一次，不再每轮跑；末轮间隔写守护日志可核对。

**顺带查出的同页 bug**：「这个会话都准」以前只返回 `ALLOW_SESSION` 码，调用方只判断"不是 DENY 就放行"，从没把授权记下来，`MuseSession.isPatternAllowed` 也无人调用 —— 点了之后下一条命令照样弹窗。现在由 `MuseConfirmGate.sessionWideAllowed` 承接本会话免确认，`MuseSession.start()/stop()` 复位，授权不跨会话残留，写守护日志留痕；拒绝清单、特权开关、去重等闸门不变。

**③ 一键复制**
「我的 → Muse 控制会话」配对码卡新增三枚按钮：「复制配对码」「复制 CLI 指令」「复制自检结果」。CLI 指令自动拼成 `./tools/muse_ctl.py pair "<配对码>" --relay <当前通道地址>`，地址取 `ChannelConfig.url()` 不写死域名；自检结果可整段复制贴回来排查。复制内容只进剪贴板，**不写日志、不回显**（沿用配对码口径）。

**验收重点**：弹窗三个按钮点了立刻有反应（含「这个会话都准」后续不再重复弹）、熄屏后轮询线程退出不再发热、复制的 CLI 指令粘到守护方终端能直接配对成功。

## 6. 使用与验收

```bash
# 1) 手机：我的 → Muse 控制会话 → 显示配对码 → 打开控制会话
# 2) 守护方机器：
python3 -m pip install cryptography
./tools/muse_ctl.py pair "AM1.<device_id>.<token>" --relay https://anshou-relay.1934074843.workers.dev
./tools/muse_ctl.py status
./tools/muse_ctl.py act tap '{"x":540,"y":1200}'
./tools/muse_ctl.py act swipe '{"x1":540,"y1":1600,"x2":540,"y2":600}'
./tools/muse_ctl.py act set_text '{"text":"早点休息"}'
./tools/muse_ctl.py act screen_tree '{}'
./tools/muse_ctl.py act batch @examples/muse-batch.json
./tools/muse_ctl.py act skill_compile '{"name":"睡前那一套"}'
./tools/muse_ctl.py act skill_replay '{"name":"睡前那一套"}'
./tools/muse_ctl.py act rules_get '{}'
./tools/muse_ctl.py act rules_set '{"mode":"FOCUS","daily_limit_minutes":45}'
./tools/muse_ctl.py act apps_add '{"packages":["com.ss.android.ugc.aweme"]}'
./tools/muse_ctl.py act shell '{"cmd":"input keyevent 3"}'
./tools/muse_ctl.py program examples/muse-program.json
```

命令面（与 RekanBridge Executor 对齐）：`tap` `long_press` `swipe` `tap_node` `set_text` `key` `open_app` `wait_text` `screen_tree` `snap` `screenshot` `tap_ref` `act` `set_range` `shortcut` `batch` `batch_cancel` `program` `ocr` `template` `skill_list/put/get/delete/replay/compile` `trajectory_last` `rules_get/rules_set` `apps_add/apps_remove`，以及 `shell` `shell_tap` `shell_swipe` `shell_key` `shell_shot` `shell_dump` 六类特权命令。

真机验收清单：① 会话不开时下发命令拿不到结果（命令 60s 过期）；② 开会话后 `status` 能读到前台包与无障碍状态；③ `tap`/`swipe`/`set_text` 真在手机上发生；④ `batch` 返回轨迹与步耗时、`skill_compile`→`skill_replay` 能回放同一套动作；⑤ `rules_set`/`apps_add` 之后娱乐应用真的被拦或放行；⑥ 在「权限全要 → 软件授权」能弹 Shizuku 系统授权框，打开会话页「特权命令」后 `shell` 能执行且每条弹确认；⑦ 熄屏/锁屏/点停止后轮询线程退出；⑧ 同一 cmd_id 重投只回存结果、动作不重复；⑨ 管控页应用列表上下滑得动，权限页「去开启」能跳系统页。
