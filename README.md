# 安守 · 手机自律管控系统

原生 Kotlin 守护 App（Shizuku + 无障碍 + UsageStats + 设备管理员）+ Cloudflare Workers 实时指令中继 + 邮件兜底 + ntfy 唤醒 + GitHub 私有仓状态归档。

> 中文名：**安守**；包名 `com.zjh1934.phoneguard` 与英文仓名 `phone-guard` 不变。
> **R27 成品已交付（v0.1.38 口径）**：拦截总开关默认关且旧装自动收回、事件层不误伤硬闸、拦截页只在打开受管应用那一刻出现且离开即关、名单来源与单独放行可改、拦截页放入真能播的预置视频；CI 五页截图本轮真的打开看过。详见 `STATUS.md` 与 `docs/RELEASE_NOTES.md`。
> **后续开发计划：`docs/后续开发计划书.md`**——哥哥定案：先止血与验收可信、名单判定透明、拦截与解锁电路闭合、拦截页媒体到位，再回到 Muse 远程控制；只定目标与红线，不规定实现方式。
> 当前阶段：**R26 真机三修（元宝主开发）**——修掉确认弹窗 `@Synchronized`+`latch.await` 死锁（"点不动"真因）、轮询改自适应退避与熄屏退线程（"后台发烫"）、会话页加配对码/CLI 指令/自检结果一键复制，见 `docs/MUSE_CONTROL.md` §5.4 与 `STATUS.md`。
> 上阶段：**R25 线上部署验证与链路闭合（元宝主开发）**——Muse 完成了 Worker 部署那步；新增真实线上端到端自检与 CI job 实测确认 `/muse/*` 已上线、注册→下发密文命令→轮询→结果回传全链路闭合，并修掉 Cloudflare KV 最终一致性（约 32s 传播）导致 CLI 默认等待过短的真问题。现在手机开会话 + CLI `pair`/`act` 即可让 Muse 操作手机，详见 `docs/MUSE_CONTROL.md` §5.3 与 `STATUS.md`。
> 上阶段：**R24 链路打通与假按钮接通（元宝主开发）**——修掉 Muse 网络动作被无关签名密钥门槛静默跳过的断链根因，注册/链路自检/刷新都有可见回显，「我的 → 守护工具」9 个功能入口接通；线上 Worker 的 `/muse/*` 部署是唯一剩余缺口，CI 部署 job 与 `server/worker/deploy.sh` 已备好，缺 `CLOUDFLARE_API_TOKEN`。详见 `docs/MUSE_CONTROL.md` §5.2 与 `STATUS.md`。
> 上阶段：**R23 终极目标推进（元宝主开发，哥哥定案）**——Muse 是伸在手机里动手的一只手：随便操控手机、随便拦截娱乐应用、写脚本执行自动化任务。命令面已开放（手势/节点/输入/截图/OCR/批次/技能编译回放），本轮补上规则与名单控制命令、Shizuku 特权 shell 通道（AIDL UserService），并修真机交互（管控页宫格滑不动、权限页授权跳不过去、新增软件授权项）。端到端密文 + 会话闸门 + at-most-once 去重 + 手机确认 + 审计保留，见 `docs/MUSE_CONTROL.md`。Worker 的 Muse 端点部署与真机联调直接跟哥哥对接。状态以 `STATUS.md` 为准。
> 公众号/外部渠道不参与本工程；状态以仓库内 `STATUS.md` 为准。
>
> **下载 APK：只从 [Releases](https://github.com/zjh1934/phone-guard/releases) 页取最新版本的 `phone-guard-vX.Y.Z.apk`**，不用 Actions artifact。

## 架构分层

| 层 | 职责 |
|---|---|
| 端侧守护 App | Kotlin 原生，Shizuku 提权、无障碍前台监测与抽查截图、UsageStats 采集、设备管理员防卸载；四页签界面 |
| 实时指令中继 | Cloudflare Workers 下发指令，全链路签名校验，规则包热更新（验签 → 应用 → 失败回滚） |
| 热更新四层与指令包 | L0 冻结壳（APK）/ L1 规则策略 / L2 内容（媒体、台词、留言）/ L3 签名动作编排（白名单小步脚本，不下发可执行代码）；指令包 v2 一包五段（rules / message / passcodes / unlock_decision / actions），RSA-SHA256 验签、逐段落地互不阻塞、落地回执上报 |
| 邮件兜底 | 中继不可达时以邮件通道承载指令与状态回报 |
| **ntfy 唤醒** | 端侧休眠/实时通道不可达时经 ntfy 推送拉起 App，唤醒后主动取指令；唤醒报文同样验签，不作为绕过校验的后门 |
| **Muse 控制面（R23）** | 用户主动开会话才轮询；配对码 HKDF 派生 `encKey` / `verifier`，命令与结果 AES-256-GCM 端到端密文经 Worker `/muse/*` 队列（中继只见 `{iv,ct}`）；端上 `MuseExecutor` 承接 RekanBridge 的开放操作面（手势/节点/输入/截图/OCR/批次/技能编译回放）+ 规则/名单控制（`rules_*`/`apps_*`）+ Shizuku 特权 shell 通道（AIDL UserService）；cmd_id at-most-once、敏感动作手机确认、自保硬阻断；守护方 CLI `tools/muse_ctl.py act`。详见 `docs/MUSE_CONTROL.md` |
| 状态归档 | GitHub 私有仓归档运行状态与规则版本，便于审计与复盘 |

详见 [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md)。

## 工程纪律（不可协商）

1. **只用混元4专家模式**。
2. **一轮一个明确交付物**；**落盘进 GitHub 仓库才算数，沙盒里的文件不算交付**。
3. **改码手写，不用脚本批量改**。
4. **每轮收工更新仓库 `STATUS.md`**：做了什么、验证到哪层、卡在哪、下一步。
5. **代码结构变化同步更新 `CODEMAP.md`**。
6. **指令全签名**；**规则包热更新验签 + 回滚**。
7. **构建走 GitHub Actions CI**；**固定包名 + 固定签名覆盖安装保数据**。
8. 遇到需要 token 或权限的地方**停下来报告，不猜、不绕**。

## 本轮交付（v0.1.12）—— 热更新底层借鉴成熟开源方案重写

- **不手搓，借鉴成熟开源方案**：**TUF 规范**（CNCF，签名元数据 / 版本单调防回滚 / expires 防冻结 / targets 的 hashes+length / 信任根不依赖外部 PKI / Canonical JSON 签名串）、**Chromium Component Updater + CRX3**（BSD-3，`Verify→Unzip→Install→Finish` 状态机与错误码、签名容器 + zip 归档）、**Omaha protocol_3.1**（Update Check→Download→Ping-back、hash/size 不符算下载错误）、**OkHttp 4.12.0 / Okio 3.6.0**（Apache-2.0，本工程唯一新增第三方依赖，负责 HTTPS 下载与流式 I/O/摘要）、**AndroidX AtomicFile**（AOSP/Apache-2.0，版本状态原子提交）、**Snyk Zip Slip 修复**（canonicalPath 落点校验）。来源、许可与各层落点全文见 `docs/HOT_UPDATE.md` §0 与 `CODEMAP.md`。
- **三类包统一热更新**：规则包 `anshou.rules.v1` / 媒体包 `anshou.media.v1` / 台词包 `anshou.dialogue.v1` 共用 **下载 → 验签 → 解压 → 切换 → 失败回滚**；版本号单调、`files[]` 逐文件 sha256 清单、`package_sha256` 包体核对、`SHA256withRSA` 验签（与指令包同一内置公钥信任根）、zip 解压禁路径穿越、`active/previous` 目录切换，任一步或生效动作失败都自动回滚上一版。
- **六条台词与媒体包**：固定台词扩为六条（轮换 1→6→1）；媒体包同名覆盖 `line_01..06.mp3`、`linlin_portrait.png/.jpg`、`linlin_portrait.mp4`，台词包覆盖六条文字 —— **不发版也能换**；无视频显示固定层图，无音频静默。
- **规则包管名单/阈值/模式**：`rules.json` 字段白名单写入 `GuardRules`、`EntertainmentApps` 与自动识别排除通道，越界/缺失字段沿用本地值，不因脏数据清空规则。
- **我的页新增「热更新检查」**：后台线程依次检查三类包，「规则包版本」与「热更新检查」二级页显示版本号、文件清单与上次失败原因；地址未下发时给「通道地址未下发，暂不能热更新（本地版本不变）」。
- **文档**：`docs/HOT_UPDATE.md` 新增「借鉴的成熟开源方案」章节、Canonical JSON 签名口径、AtomicFile 状态与 Omaha 三段式，包格式/版本号/清单/下发端点/回滚齐全；`docs/INTERCEPT_MEDIA.md`、`docs/COMMAND_PACKET.md`、`docs/ARCHITECTURE.md`、`CODEMAP.md`、`STATUS.md`、`docs/RELEASE_NOTES.md` 同步。
- **沿用**：设置二级页、五页 CI 截图与撞图自检、琳琳形象区 + 台词 + 三按键、口令匣与 HMAC 强校验、指令页人话卡片、守护服务存活自检、拦截规则层、名单图标与搜索、自动识别排除通道、异步回传导出、固定 00:05 闹钟、UI-SPEC、签名指令包导入、抽查截图、三层本地日志、同签名同包名覆盖安装前提；中文名「安守」与包名不变。
- 规划/状态文档：`README.md`、`STATUS.md`、`CODEMAP.md`、`docs/ARCHITECTURE.md`、`docs/UI_SPEC.md`、`docs/ia-preview.html`（R20 对照基准）、`docs/R20-DESIGN-DIFF.md`（差异清单与卡顿测量口径）、`docs/MUSE_CONTROL.md`（R21 借鉴清单、加密链路、L3 程序、端点、边界与验收）、`docs/HANDOVER-TO-YUANBAO.md`（R20 交接简报）、`docs/COMMAND_PACKET.md`、`docs/PASSCODE_VAULT.md`、`docs/INTERCEPT_MEDIA.md`、`docs/HOT_UPDATE.md`（热更新包格式与下发接口）、`docs/RELEASE_NOTES.md`（Release 正文）、`docs/SIGNING.md`（公开证书指纹与核验）。

本地构建（需 Android SDK 35 与 JDK 17）：

```bash
./gradlew assembleDebug
# 产物：app/build/outputs/apk/debug/app-debug.apk
```

CI 每次 push 到 `main` 自动执行，artifact 名 `phone-guard-debug-apk`。

## 里程碑

- M1+M2 起步：规划与仓库骨架、CI 打 debug APK。
- M2 深化：端侧自检真实化（四项真实状态 + 一步到位引导）。
- 发版链路：自动发版、固定发布签名与同签名同包名验证、四页签 UI 落地。
- 第五轮：正式图标、今日娱乐时长真实化、本地日志系统与三页真实交互（v0.1.3）。
- 第六轮：安守命名纠正、FluxDown 蓝球交互、相对锁业务、特权口令、首页高频化与抽查截图预留（v0.1.4）。
- 第七轮：底栏同排修正、今日时长事件口径、改名查漏、娱乐名单自动化、CI 模拟器四页截图（v0.1.5）。
- 第八轮：拦截规则层、名单图标与搜索、UI-SPEC 打磨、回传导出、指令包下行（v0.1.6）。
- 第九轮：口令匣、指令页人话卡片、守护服务存活自检（v0.1.7）。
- 第十轮：设置二级页、拦截页重构骨架、三层媒体与台词音频、CI 截图含拦截页（v0.1.8）。
- 第十一轮：测试审查岗高优先级 5 项修复（v0.1.9）。
- 第十二轮：固定音频三条与轮换、形象视频位、CI 截图撞图核实（v0.1.10）。
- 第十三轮：三类包统一热更新与六条台词、媒体包、规则包（v0.1.11）。
- 第十四轮（热身）：热更新底层借鉴成熟开源方案重写 + CI 截图自检加固（v0.1.12 / v0.1.14 收口）。
- 第十四轮续跑：权限全要集中页（九项一页收口、HyperOS 人话引导、回来刷新、全绿完成态）+ 测试审查岗剩余 23 项分级修复（v0.1.15）。
- 第十五轮：第 25 项实测收口（读不到、保持降级）、媒体包下发客户端全链路、通道客户端预埋（v0.1.16）。
- 第十六轮：`server/worker/` Cloudflare Worker 中继落地，与客户端 `/config` `/pack` `/report` 契约及签名规则严格对齐；wrangler 配置与部署文档、本地契约自检四场景并接入 CI；客户端最小对齐；邮件兜底 / ntfy 只预埋接口与文档（v0.1.17）。
- **第十七轮**：服务端已上线并由总工实测四路全通、第一份媒体包下发线上验一致；客户端 `ChannelConfig.DEFAULT_BASE_URL` 对齐线上地址、签名密钥走构建注入不进仓库，未注入时保持未就绪降级；文档与 STATUS 如实记录总工实测结论（v0.1.18）。
- **第十八轮**：信息架构 v2.2 样式定稿、首页瘦身、管控宫格真抓数据、我的页两组、四处居中弹窗、震动与动画、目录回传契约核对（v0.1.19）。
- **第十九轮**：拦截页全屏视频 + 三角圆钮（E）、蓝球定案（G）——单击快照上报 + 回弹 + 「已告诉琳琳」浮层、长按扇形三键、呼吸待机、未读粉点、今日守护小结页（v0.1.20 首发；v0.1.21 修复拦截页渐变 drawable 崩溃）。
- **第二十轮（R20）**：设计还原四页对照预览稿（状态页顺序 / 34sp 大数字 / 守护日记时间行 / 居中申请解锁 / 删顶部标题栏 / 蓝球「守」字）+ 管控页卡顿根因修复（4 列 RecyclerView 回收、备数据 10 分钟节流、切页改属性动画）；预览稿补规格表与差异清单（v0.1.26，元宝主开发）。
- **第二十一轮（R21）**：借鉴 `rootremon/RekanBridge`（MIT）落地 Muse 控制面——会话闸门、端到端加密中继、封闭原语守卫程序、去重与审计、手机确认、无障碍自愈、守护方 CLI，CI 加密中继契约自检 9 项通过；收口期定位并修复「我的」页新增行漏写 `layout_height` 引发的启动崩溃，最终可用版 v0.1.32 三 job 全绿、五页截图齐全（元宝主开发）。
- **第二十二轮（R22）**：哥哥定案「Muse 操作手机就是核心」，推翻 R21 封闭原语收紧，按 RekanBridge 语义开放命令面（手势/节点/输入/截图/OCR/批次/技能回放）+ CLI `act`，闸门保留（v0.1.33，元宝主开发）。
- **第二十三轮（R23）**：哥哥定案终极目标「Muse 是伸在手机里动手的一只手」；补规则/名单控制、技能编译回放、Shizuku 特权 shell 通道（AIDL UserService），硬阻断收窄到自保底线；修管控页宫格滑不动与权限页授权死键，新增软件授权项（v0.1.34，元宝主开发）。
- **第二十四轮（R24）**：修 Muse 通道断链根因（解绑 `ChannelConfig.configured`）、注册与链路自检可回显、守护工具 9 个入口接通、CI 部署 job 与 Worker 一键部署脚本（v0.1.35，元宝主开发）。
- **第二十五轮（R25）**：Muse 完成线上 Worker 部署；新增真实线上端到端自检与 CI job 验证 `/muse/*` 链路闭合，量化 Cloudflare KV 传播约 32s，CLI 等待窗口统一 120s（v0.1.36，元宝主开发）。
- **第二十六轮（R26）**：真机反馈三修——确认弹窗死锁、轮询退避省电、配对码/CLI/自检结果一键复制（v0.1.37，元宝主开发）。
- **第二十七轮（R27）**：成品——默认不误伤（总开关默认关 + 旧装迁移 + 事件硬闸）、名单来源与单独放行、管控页口径与总开关、拦截页离开即关、预置可播视频素材、CI 截图实看（v0.1.38，元宝主开发）。
- 后续：Muse 真机端到端联调；如需消除半分钟级延迟，部署 Durable Object 强一致队列 → 固定签名覆盖安装保数据的真机验证 → 签名体系与规则包验签回滚、服务端口令下发 → 清单/抽查自动回传与邮件兜底 + ntfy 唤醒 → 私有仓归档。
