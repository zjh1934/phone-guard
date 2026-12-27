# STATUS · 工程状态

更新时间：2026-12-27（Asia/Shanghai）
当前阶段：**第十七轮（M17）：客户端通道对齐已上线服务端 —— 本轮收工，停下等总工验收，不自开下一轮**
本轮交付物：**`v0.1.18` 已发布** —— https://github.com/zjh1934/phone-guard/releases/tag/v0.1.18 ，APK 直链 https://github.com/zjh1934/phone-guard/releases/download/v0.1.18/phone-guard-v0.1.18.apk （`phone-guard-v0.1.18.apk`，3,237,710 字节；Release 2026-12-27T09:57:06Z 发布，非 draft）
最终 CI run：**https://github.com/zjh1934/phone-guard/actions/runs/52090975365**（CI **#60**，`[release]` 修复提交 `60b9c32` 触发）：`Build debug APK`（job 161069456781）、`Signed release APK + GitHub Release`（job 161069855938）、`Emulator screenshots (four pages + intercept)`（job 161070805257）**三 job 全 success**。
上一轮收工：**v0.1.17 已发布** —— https://github.com/zjh1934/phone-guard/releases/tag/v0.1.17 ，CI #55 / run 52082145434 三 job 全绿；总工审查修复 `5220397` 仍在版本链内。

## M17 三件事逐项结论

### 1. 客户端通道地址对齐线上服务端，密钥沿用注入方式不进仓库

- `ChannelConfig.DEFAULT_BASE_URL` 直接对齐总工已部署的 `https://anshou-relay.1934074843.workers.dev`（地址不是密钥，可写进仓库）；`url()` 改为「设备侧 `upload_url` 优先、未配置回落默认基址」；三个端点路径常量（`PATH_INSTRUCTIONS` / `PATH_MANIFEST` / `PATH_PACKAGE`）与 Worker 路由一一对应不变，签名头口径（`X-Anshou-Signature = Base64(HmacSHA256(签名体, 密钥))`，GET=完整 URL 字符串 / POST=JSON body 原文）与 `X-Anshou-Schema` 逐端点取值不变。
- **签名密钥注入做法（不写进公开仓库）**：`app/build.gradle.kts` 从环境变量 `ANSHOU_UPLOAD_SIGN_KEY` 或本地 `local.properties` 读取，生成 `BuildConfig.UPLOAD_SIGN_KEY`；`local.properties` 已被 `.gitignore` 的 `/local.properties` 排除，CI 侧可用同名 Actions Secret / 环境变量注入。`ChannelConfig.signKey()` 优先读设备私有 `SharedPreferences(channel_config).upload_sign_key`（「我的 → 签名密钥」可覆盖），否则回退构建注入值；密钥本值不进仓库、不进日志、不进界面回显、不进回传 JSON 与任何 Release 说明。
- `configured()` 收紧为「https 地址 + 密钥可用」两者齐备；密钥未注入时保持**未就绪降级**：跳过联网并写守护日志，不报错、不崩、不误报、不降级为不验签通过。`status()`、`hot_update_no_channel` 与 `ChannelPull` / `HttpsUploader` 的跳过文案同步改为人话「通道未就绪（地址或签名密钥未注入）」。设备侧「我的 → 回传地址」仍可覆盖基址（覆盖值只存设备私有配置）。

### 2. 文档与 STATUS 如实记录本次实测与下发结果（由总工完成）

- **总工琳琳已在服务端与公网侧亲自实测**：服务端部署于 `https://anshou-relay.1934074843.workers.dev`，`REPORT_SIGN_KEY` 已注入；**清单（manifest）拉取、包体（pack）拉取、指令（instructions）拉取、回传（report）上报四路全通，均带签名验证通过**；**第一份媒体包已下发到 KV 并线上验过一致**。KV 已在 Cloudflare 仪表板绑定 `anshou-packs`（Git 构建沿用仪表板绑定）。
- **此前沙盒侧访问失败的原因**：本地脚本请求特征被边缘节点拦截，**与服务无关**；外部实测今后由总工负责，沙盒 / 客户端侧不再自行向线上地址发测试请求。本节结论由总工下发，**非沙盒侧复测**，不编造任何请求 / 响应数字。
- 记录位置：`docs/SERVER_DEPLOY.md` §7（线上部署与实测结论）、`docs/ARCHITECTURE.md` §1.2、`docs/HOT_UPDATE.md` §3/§6、`docs/RELEASE_NOTES.md`（v0.1.18 正文）、`README.md` 轮次表、`CODEMAP.md` v0.1.18 结构变化章节与本文件。

### 3. 发版 v0.1.18、CI 全绿、五页截图回挂

- 发版提交链：`e2bb8d8`（`[release]` M17 主体）→ `60b9c32`（`[release]` 修复提交，最终发版头）；tag `v0.1.18` 由 CI 从 `v0.1.17` 递增，`softprops/action-gh-release@v2` 以 `docs/RELEASE_NOTES.md` 为正文发布。
- **CI #59 插曲（已修，不跳过）**：`e2bb8d8` 首发触发 run **52090541321（#59）**，`Build debug APK` 失败，check-run 注解为 `ScriptCompilationException`：`app/build.gradle.kts` 第 9 行 `java.util.Properties()` 的 `Unresolved reference: util`、第 11 行 `load` 未解析，另有 `Elvis operator` 警告；后两 job 按依赖跳过、未发版未打 tag。修复提交 `60b9c32` 加显式 `import java.util.Properties`、收紧 Elvis 表达式并对注入值做字符串转义后复跑，**#60 三 job 全绿并正常发版**。
- **#60 各 job 结论**：`Build debug APK` success（`Assemble debug APK`、`Worker contract self-test`、`Upload debug APK artifact` 均 success；debug artifact 3,696,294 字节）；`Signed release APK + GitHub Release` success（签名 Secrets 校验、keystore 还原、`assembleRelease`、`apksigner verify`、同签名同包名比对、tag 递增与 Release 上传）；`Emulator screenshots` success（官方 android-35 google_apis x86_64 模拟器装本版 APK、四页切页 + 拦截页 force-stop 重截、五图完整性自检、v0.1.9 撞图核实、第 25 项探针、五图挂 Release 附件）。截图 artifact `phone-guard-v0.1.18-screenshots` 1,005,554 字节。

## 五页模拟器截图（逐张真实哈希，挂 v0.1.18 Release 附件）

| 附件 | 字节 | sha256 |
|---|---|---|
| `anshou-v0.1.18-status.png` | 307,266 | `c64f28e69834edc3ecd2d0355ad5f40b3edce407aab0c87761be1031f82d1854` |
| `anshou-v0.1.18-control.png` | 168,986 | `f0699b8365842abe1504193fe2f37a925b7d17a0c2497a8e54f60b3865c4d2ec` |
| `anshou-v0.1.18-instructions.png` | 131,244 | `02c4914e465d0d17d9526b271a29a309926910fead10ca5ba636c158b9afbf9d` |
| `anshou-v0.1.18-mine.png` | 261,391 | `8fce9172290188fae3e50b66a0cbb023d02c57bb61dcda3bfad8404e433d5bb1` |
| `anshou-v0.1.18-intercept.png` | 193,387 | `2ae0566592ab21d0049e9f6d40ca35694b73003cf8a3dfd55b664ae23f841ec2` |

五张哈希**两两不同**，来自 CI check-run notice；资产字节与地址来自 Release API。`v0.1.9 intercept=08bb66bf…dc577a`、`mine=0717b3f5…43378` 的撞图核实步骤亦通过。

## 文档与结构同步

`CODEMAP.md` 已同步：app 树 `ChannelConfig.kt` 行改为 v0.1.18 口径、关键约定补通道密钥注入条、默认 `versionName=0.1.18` 与 Gradle 对齐、新增 `## v0.1.18 结构变化（客户端通道对齐已上线服务端 / M17）` 章节。`docs/SERVER_DEPLOY.md` §7、`docs/ARCHITECTURE.md` §1.2、`docs/HOT_UPDATE.md` §3/§6、`docs/RELEASE_NOTES.md`、`README.md` 轮次表、本文件全部回填总工实测结论并注明由总工完成。

## 硬约束与沿用（未改）

固定包名 `com.zjh1934.phoneguard`、固定签名覆盖安装保数据；Muse 与安守永不拦；娱乐应用自动识别默认管控、哥哥零操作；拦截链路（相对锁 + 六条台词轮换 + 形象视频位）、权限全要集中页九项、热更新三类包（TUF Canonical JSON + Chromium 状态机 + Omaha 三段式 + OkHttp/Okio + AtomicFile + Zip Slip 防护）、口令匣、守护日志、抽查截图、指令包验签、UI-SPEC 界面语言、00:05 固定闹钟、Worker 契约自检与五页模拟器截图哈希断言全部保持；凭据与签名材料不进仓库不回显；用户界面只做查看与申请。

## keystore 与密钥备份口径（不写口令本身）

- keystore 文件仅在沙盒外置路径 `/data/workspace/release.keystore`，口令与别名信息在沙盒外置 `/data/workspace/.release_signing`；二者均未进入仓库、未回显，且被 `.gitignore` 挡住。
- CI 侧备份即四个 Actions Secrets（`RELEASE_KEYSTORE_BASE64`、`RELEASE_KEYSTORE_PASSWORD`、`RELEASE_KEY_ALIAS`、`RELEASE_KEY_PASSWORD`），只写不可读；重建 CI 时重新写入即可，密钥丢失或换 keystore 即无法覆盖安装升级。
- 通道密钥：服务端 `REPORT_SIGN_KEY` 由总工 `wrangler secret put` 注入；客户端 `BuildConfig.UPLOAD_SIGN_KEY` 由 `ANSHOU_UPLOAD_SIGN_KEY` 环境变量或本地 `local.properties` 构建注入，设备侧覆盖值只存 `SharedPreferences(channel_config)`。**密钥本值不进仓库、不进日志、不进界面回显、不进回传 JSON 与任何 Release 说明**。

## 已验证（本轮）

- **CI 实跑**：run **52090975365（#60）三 job 全 success**，各 job 与步骤结论见 §3；#59 编译失败已由 `60b9c32` 修好并复跑全绿，失败期间未发版未打 tag。
- **本地与 CI 契约自检**：`node server/worker/scripts/contract_test.mjs` 本地实跑 **12 项断言、四场景（正常 / 验签失败 / 版本未变 / 包缺失）全绿**；CI `Worker contract self-test` 步骤亦 success。
- **静态与纪律**：XML 良构、`@string` / `R.string` / `R.id` 引用一致性、workflow YAML 可解析、`scripts/capture_screenshots.sh` 与 `scripts/probe_autostart.sh` 通过 `bash -n`；暂存与全仓扫描确认密钥本值零命中、未回显，`node_modules/`、`local.properties`、签名材料未进仓库；默认 `versionName=0.1.18` 与 `CODEMAP.md` 一致。
- **总工侧实测（非沙盒复测）**：四路带签名验证全通、第一份媒体包下发并线上核对一致，见 §2。
- **Release 与资产**：v0.1.18 非 draft、APK 与五张截图附件齐全，字节与哈希见文首与截图表；沿用 v0.1.17 及更早各版已验收成果。

## 未验证（本轮）

- **真机**：覆盖安装 v0.1.17 保数据、注入同值密钥后的「已配置」态与四类端点真机闭环、未注入密钥构建的「通道未就绪」降级、00:05 闹钟拉取与 HTTPS 回传上报、媒体包生效（六条台词轮换与形象视频位）；清单见 v0.1.18 Release 正文。
- **截图画面内容**：Release 附件下载端点在本沙盒被出站策略 403 拒绝，只核到文件名、字节数与 CI notice 哈希，画面由总工从附件做第三方视角验收。
- **外部实测按总工定案由总工负责**，沙盒侧不自行向线上地址发测试请求；服务端 KV 写入与端到端请求数字由总工提供结论，本文件不编造。
- 未接入：邮件兜底与 ntfy 真实账号、GitHub 私有仓归档、第 25 项真机回读口径（Shizuku / 系统授权）、TUF 完整角色与门限签名、URL 多镜像回退、三类包跨包事务、听本中继网络闭环、服务端签发口令验签、`InstructionChannel` 响应体解析与规则落地。
- 已知边界：`queryEvents` 历史窗口、部分 ROM 后台启动与无障碍保活限制、`QUERY_ALL_PACKAGES` 隐私管控影响识别覆盖度、`SCHEDULE_EXACT_ALARM` 被撤销时退回固定窗口、Actions v4 系 Node 20 弃用与 `setup-java@v4` 迁移提示（仅告警）；本沙盒 npm registry 被出站策略 403 拒绝，wrangler 本地 `dev`/`deploy` 不可执行。

## M18 补充包 1/2：工作口径与 IA 文档核对（本轮唯一交付，未动 UI、未发版）

**工作口径（总工明确，照此执行）**：本端只在自己沙盒改代码，改完必须提交回仓库 `zjh1934/phone-guard` 才算数；验收以仓库、CI、Release 为准，沙盒里说改好不算。

**文档核对实测**：
- 本窗口收到的「IA-DRAFT.md 全文」（含 v2.1 修订）与仓库 `docs/IA-DRAFT.md` **逐字一致**；总工提交 `6ac3b2c`（2026-12-27 19:52:49 +0800）已把 `docs/IA-DRAFT.md`、`docs/IA-DETAIL.md`、`docs/ia-preview.html` 三件套推入 `main`，**「仓库推送通道卡住、文档没同步进仓库」的卡点已自行解除**，无需本端再转存一份旧稿，也不以聊天稿覆盖仓库定稿。
- 补充包 1/2 正文只含 IA-DRAFT 一份全文；`IA-DETAIL.md` 在文档中标注为「另文」，其全文已在仓库 `docs/IA-DETAIL.md`（逐页设计与拦截页三角圆钮定案）。**补充包 2/2 与设计师样式包的聊天版尚未到达**，本轮不据此猜规格。
- `CODEMAP.md` 文档树已同步新增三行（IA-DRAFT / IA-DETAIL / ia-preview），版本号仍为 v0.1.18，结构未变。

**本地沙盒现状（如实报备，不冒充交付）**：工作区有同工程方向的**并行端未提交改动**，共 18 个已跟踪文件修改 + 4 个新文件，内容为设计师定稿 v2.2 色板 / 圆角与间距同步（#F5F7FA / #2563EB / #EFF6FF、胶囊 999dp、卡片 24dp）、居中弹窗底替换底部弹层、Haptic 触觉与 250ms 切页动效、`CatalogReport` 目录回传闭环与 Worker 侧 `catalog_report_check.mjs`。**这些不是本端本轮成果，未提交、未进任何 Release**；IA v2 的结构落地（首页瘦身、管控宫格、我的页删运维项、拦截页三角圆钮、蓝球扇形与单击「喊一声」）在代码中尚未出现，按 IA-DRAFT「落地顺序」需等设计师样式包与总工派单，本轮不提前改、不提交半成品、不发 v0.1.19。

## 下一步（等 2/2 与总工派单，不自行开下一轮）

1. 收补充包 2/2 与设计师样式包 / `ia-preview.html` 验收结论，按 IA-DRAFT 落地顺序执行：样式同步 → 首页按 v2 瘦身 → 管控页改宫格只读 → 我的页删运维项 → 拦截页改全屏视频 + 三角圆钮 → 蓝球定案；与并行端未提交改动合并时逐项对齐，不覆盖其成果。
2. 落地轮收工：`[release]` 发新版 → CI 三 job 全绿、五页截图两两哈希不同并挂 Release → 回填本文件与 `CODEMAP.md`。
3. 沿用 M17 未完事项：真机覆盖安装保数据、密钥注入 / 未注入两态、第 25 项真机回读、私仓归档、邮件兜底与 ntfy 真实接入，等总工下发口径与权限后按轮次处理。
