# STATUS · 工程状态

更新时间：2026-12-27（Asia/Shanghai）
当前阶段：**R20 主开发接手完成（元宝）：四页设计还原按预览稿改齐 + 管控页卡顿根因级修复（4 列 RecyclerView 回收 + 备数据节流 + 切页属性动画），代码与文档已落盘本地仓库工作树并与 HEAD `2d57e81` 对齐；发版 v0.1.26 待推仓 —— 卡在推仓凭据与本地构建条件（见「本轮卡点」），CI 三 job / Release / 五页截图尚未产生，按工程纪律第 8 条停下来报告，不猜不绕**
上一阶段：**v0.2.2 已发布**（Release v0.1.25，CI #88 三 job 全绿）。哥哥真机反馈：首页与预览稿出入大、切管控页仍卡——总工两轮自研修复未达预期，哥哥定案代码主开发交回元宝，总工转备料/派单/验收。v0.2.1 白屏修复经真机验证已闭环。
上一轮收工：**v0.2.1 白屏修复已发布并经哥哥真机验证打开不再白屏**（Release v0.1.24，CI #87 三 job 全绿）。哥哥真机新反馈两点，本轮 v0.2.2 修：①首页守护卡文案自相矛盾（guard_intercept_hint_on/off 前缀错绑 accessibilityReady 而非 decision.intercepting——「休息中」却说正在拦截时段）；已改绑真实决策。②切到管控页明显卡顿（宫格数百格每次渲染全量重建 View 树 + GONE 页首显集中测量布局）；已加 gridBuilt 复用：数据/筛选不变不重建。再往前：v0.2.0 热更新壳已发布（Release v0.1.23，CI #86 全绿；root-02 + 指令包 v2 + 通道接通 + Worker 写入面）；白屏根因与 v0.2.1 修复细节见 RELEASE_NOTES v0.2.1 条目。**另记哥哥反馈：真机首页与设计预览稿出入大、像早期版本——属设计还原专项，待哥哥拍板后单开一轮（不与本轮修复混发）。**

## 本轮 R20 交付与卡点（元宝主开发，2026-12-27）

### 已完成（代码 + 文档，逐文件手写）

- **设计还原**：`page_status.xml` 按预览稿重排五段（时长 34sp 主题蓝 hero → 守护状态 → 琳琳的话含守护日记时间行 → 当前规则带分隔线 → 居中申请解锁）；`activity_main.xml` 删顶部标题栏、蓝球由锁图标改「守」字球；`MainActivity` 去掉标题同步与旧逐格建 View 函数；`strings.xml` / `dimens.xml` 补配套资源。守护卡 `guardInterceptHint` 的 v0.2.2 真实决策文案逻辑一字未动。
- **卡顿根因重挖**（不沿用上一轮判断）：首显整树 measure/layout/draw、250ms 视图动画每帧 invalidate 整页、每次 `onResume` 无条件重建整棵宫格树、数百图标常驻绘制，四条证据链与逐项改法见 `docs/R20-DESIGN-DIFF.md` §2。实现：宫格改 `RecyclerView` + `GridLayoutManager(4)` + `item_grid_cell.xml` + `GridAdapter`/`CellHolder`；`setupGrid()` / `bindGrid()` 取代 `renderAppGrid()` / `gridCell()` / `gridBuilt`；`loadGridDataAsync(force)` 加 10 分钟节流与数据比对；下拉刷新强制重扫；切页改 `ViewPropertyAnimator`；新增 `androidx.recyclerview:recyclerview:1.3.2`。**v0.2.1 后台备数据结构原样保留，未退回主线程同步调用。**
- **测量打点**：守护层日志新增「宫格后台备数据 Nms · M 个应用」「切页首帧 Nms · 页 X · 应用格 M」（`Choreographer.postFrameCallback`），真机可读；沙盒无真机与模拟器，实测数值照实写测不到。
- **文档完善**：`docs/ia-preview.html` 增设计语言规格表、五页逐项差异清单、架构分层与卡顿测量口径；新增 `docs/R20-DESIGN-DIFF.md`；`docs/RELEASE_NOTES.md` 顶部本版正文与真机验收清单；`CODEMAP.md` 增 v0.1.26 结构变化节；`README.md` 当前阶段、架构分层表、文档清单、里程碑回填。
- **静态检查实测通过**：全部 XML 良构（含新增 `item_grid_cell.xml`）；625 处 `@string/@dimen/@color/@drawable` 引用零缺失；全仓 `R.id/R.string/R.dimen/R.color/R.drawable` 引用零缺失；`MainActivity.kt` 花括号与圆括号配平；预览稿两张表闭合正常；旧符号 `gridBuilt`/`renderAppGrid`/`gridCell`/`appIconView`/`headerTitle`/`headerMore` 仅剩注释中的一次 `gridBuilt` 说明。

### 本轮卡点（如实）

- **推仓凭据**：本地 git 只有 `origin` 的 https 远端，无 GitHub 写权限 token / credential helper；按工程纪律「遇到需要 token 或权限的地方停下来报告，不猜、不绕」，不自行试各种认证路径。
- **本地无法出包**：沙盒仅 JDK 11，无 Android SDK 35；`services.gradle.org` 与 `dl.google.com` 出站 403，Gradle 8.9 wrapper 与 Maven 依赖拉不下来。出包只能走仓库 CI（推仓后 `[release]` 触发三 job）。
- 因此本轮**尚未产生 CI 编号、Release 地址、APK 直链、五页截图结论与真机数据**，回执模板已备在 `docs/R20-DESIGN-DIFF.md` §3，待发版后逐字填真实页面。

### 下一步（拿到凭据即可一轮发版）

1. 推仓：`git push origin main`（发版提交信息带 `[release]`）；CI 按 tag 补丁位递增出 **v0.1.26**、versionCode 自动推导 126。
2. 回填：CI 编号与三 job 结果、Release 地址与 APK 直链（逐字抄真实页面）、五页截图逐张结论、`docs/R20-DESIGN-DIFF.md` §3 回执模板。
3. 哥哥真机按 `docs/RELEASE_NOTES.md` 本版验收清单逐项验，重点：数百应用量级下切管控页体感、首页对照预览稿、覆盖安装保数据。

## 本轮发版与 CI（真实结果）

- **v0.1.20**（派单目标版本）：Release https://github.com/zjh1934/phone-guard/releases/tag/v0.1.20 ，2026-12-27T12:29:37Z，APK 直链 https://github.com/zjh1934/phone-guard/releases/download/v0.1.20/phone-guard-v0.1.20.apk （3,270,290 字节）。**CI #75 / run 52108283945 三 job 全 success**。但该版模拟器拉起拦截页报「安守 keeps stopping」，截图探测注解实证（详见下）。
- **v0.1.21**（本轮最终可交付修复版）：Release https://github.com/zjh1934/phone-guard/releases/tag/v0.1.21 ，2026-12-27T12:37:18Z，APK 直链 https://github.com/zjh1934/phone-guard/releases/download/v0.1.21/phone-guard-v0.1.21.apk （3,269,362 字节）。**最终 CI #78 / run 52109245799 三 job 全 success**：`Build debug APK`（161128140258）、`Signed release APK + GitHub Release`（161128486777）、`Emulator screenshots (four pages + intercept)`（161129385083）。
- 修复发版提交 `2680054` 带 `[release]`，按既有 tag 补丁位递增机制从 v0.1.20 递增到 v0.1.21；#74（run 52108122945）为 E+G 首发的 debug 编译失败（`ViewPropertyAnimator.setStartOffset` 不存在），由 `1d49750` 改 `setStartDelay` 修复，失败期间未发版未打 tag。
- 收尾文档提交 `ba5e898` 的提交信息含「no [release]」字样，意外命中 CI 发布条件，触发 **#83 / run 52110446605**；在打 tag 前主动取消（三 job 均 cancelled），未产生 v0.1.22，Release 仍停在 v0.1.21。后续文档提交信息不含该触发词。
- **五页截图逐张真实 sha256**（v0.1.21 挂 Release 附件，CI annotations 实测、两两不同）：

| 附件 | 字节 | sha256 |
|---|---|---|
| anshou-v0.1.21-status.png | 237,613 | `acfe877f93797baeb5471b34f63ff75e78f7dbf55f6341306944fca6aec47c88` |
| anshou-v0.1.21-control.png | 445,329 | `6f44e360fd14a29bd9359f663a1b3714a30717394681e987f8531b455c0fe25d` |
| anshou-v0.1.21-instructions.png | 146,999 | `29bf0a7d0f703f7affcafb87ea98b66c5c0ba903c35ef0e81ebc0b819f26bf9b` |
| anshou-v0.1.21-mine.png | 148,169 | `c17f114e10e27b86a2e388fca6a267681dc3351ff9a4ca12fdc1e13a047dda5d` |
| anshou-v0.1.21-intercept.png | 178,470 | `c05e4f16a4a1a2b4fa4a275519a8a2f45b9233e57974cb407c1f2a7edae4205d` |

artifact：`phone-guard-v0.1.20-screenshots` 2,300,153 字节（#75）；#78 的 `phone-guard-v0.1.21-screenshots` 1,105,599 字节、`phone-guard-debug-apk` 3,713,958 字节；v0.1.21 五图哈希自检与 v0.1.9 撞图核实通过。

## M19 逐项结论（E/G 每条）

### E 拦截页全屏视频 + 三角圆钮 —— 已落地（含一次崩溃修复）

- **全屏视频**：`activity_intercept.xml` 重构为全屏 `FrameLayout`，`interceptStage`（`bg_card` 24dp 圆角、`ViewOutlineProvider.BACKGROUND` + `clipToOutline`）内静态图兜底 / `VideoView` 铺满裁剪 / 底部渐变罩；台词字幕与三圆钮浮在上层。
- **三圆钮位置**：左上「知道了」（56dp 毛玻璃）、左下「口令匣」（56dp 毛玻璃）、右下「申请解锁」主钮（64dp 实心蓝），三键 `clipToOutline` 裁圆；字幕区在底部中央按钮之间。
- **点按语义**（严格照 IA-DETAIL）：左上退出拦截回桌面；左下打开口令匣浮层选卡；右下发申请转「等琳琳回应」。
- **长按语义**（严格照 IA-DETAIL）：左上无动作（防误触）；左下直接展开最近一张可用口令卡一键使用；右下紧急呼叫琳琳（`StatusSnapshot.emergency()` 落本地事件 + 通道即时上报状态快照，回应落到字幕区）。
- **播放逻辑与字幕轮换骨架**：进页完整播一遍带语音台词视频（`InterceptMedia.playLineAudio`，六条台词轮换、媒体三层沿用）；播完不停帧由 `startLoopVideo()` 切 `linlin_loop.mp4` 无声循环垫底（无素材主视频循环不息帧）；久留 60 秒后字幕每 30 秒轮换一句；哥哥任何操作 `respondWithVoice()` 立刻切回带语音版本回应；无视频显示固定层图、无音频静默。
- **崩溃修复**：`bg_gradient_bottom.xml` 原以 `<gradient>` 作 drawable 根标签（非法，运行时 inflate 抛异常），改为 `<shape><gradient/></shape>`；#75 注解「安守 keeps stopping」消失，#78 拦截页正常弹出并截到独立画面（178,470 字节，取代 #75 的 1,367,633 字节异常大图）。

### G 蓝球定案 —— 已落地

- **单击**：状态快照上报（今日时长 + 当前前台应用，经既有 `/report` 契约真发一条 `call_linlin` 事件，`StatusSnapshot.build/send` 子线程网络、主线程回调）+ 250ms `bounceBall()` 回弹动画 + 「已告诉琳琳」`showToldLinlin()` 浮层确认。
- **长按**：上行扇形三键 `showFanMenu()`（`view_fan_menu.xml` + `bg_fan_key`，`setStartDelay` 弹性 250ms 展开）——申请解锁 / 用口令（跳口令匣）/ 今日守护（跳今日守护小结页），键位与功能照定稿。
- **呼吸待机**：`startBreathing()` 1.6s 缓慢缩放往复，回弹结束自动恢复。
- **未读留言粉点**：`refreshUnreadDot()` 读 `LinlinWords.unread`，显 `bg_pink_dot` 并轻晃提醒；数据源先本地占位。
- **今日守护小结页**：`TodayGuardActivity` 按 IA-DETAIL 接上——今日娱乐总时长、被拦次数（守护层日志真文件）、用掉的口令（`PasscodeVault`）、琳琳今日留言汇总，只读一页到底。
- **旧语义替换**：点按申请解锁、长按上行菜单（`showActionMenu`）整体删除；`showPasscodeDialog` / `showTodayGuard` 死代码一并清理，不两套并存；申请解锁收进长按菜单与状态页次级按钮。

### 派单与定稿 / 版本机制的冲突点（如实指出）

1. 派单写「圆钮用 clipToOutline 裁圆」，M18 交接书写「`interceptStage` 加 clipToOutline 保 24dp 圆角」，IA 定稿只写「56dp 圆形半透明毛玻璃底」未提 clipToOutline。实现**两者都做**：`interceptStage` 与三圆钮均设 `ViewOutlineProvider.BACKGROUND` + `clipToOutline`，圆底由 oval drawable 提供，不发明新语义。
2. 派单目标版本 v0.1.20、要求 `versionName` 升到 0.1.20；该版已由 [release] 提交发出（#75），但模拟器拦截页崩溃不可用。按既有 CI「从已有 v0.* tag 补丁位递增」机制，修复版只能是 v0.1.21（#78）。故四处同步最终对齐 **0.1.21**，超出派单目标一档，原因如实报告；`versionName=0.1.20` 的中间状态由 545e5ec 提交记录在版本链内。

### 版本与文档四处同步

`app/build.gradle.kts` 默认 `versionName=0.1.21`；`docs/RELEASE_NOTES.md` v0.1.21 正文（E/G + 崩溃修复说明 + 真机清单）；`CODEMAP.md` 增 v0.1.20 结构变化与 v0.1.21 修复两节；`STATUS.md` 本文件回填。

## 硬约束与沿用（未改）

固定包名 `com.zjh1934.phoneguard`、固定签名覆盖安装保数据；Muse 与安守永不拦；娱乐应用自动识别默认管控、哥哥零操作；拦截链路、权限全要集中页九项、热更新三类包、口令匣、守护日志、抽查截图、指令包验签、00:05 固定闹钟、Worker 契约自检与五页模拟器截图哈希断言全部保持；凭据与签名材料不进仓库不回显；界面只做查看与申请。指令页内容层按定案不扩，维持现状。

## keystore 与密钥备份口径（不写口令本身）

- keystore 文件仅在沙盒外置路径 `/data/workspace/release.keystore`，口令与别名信息在沙盒外置 `/data/workspace/.release_signing`；二者均未进入仓库、未回显，且被 `.gitignore` 挡住。
- CI 侧备份即四个 Actions Secrets（`RELEASE_KEYSTORE_BASE64`、`RELEASE_KEYSTORE_PASSWORD`、`RELEASE_KEY_ALIAS`、`RELEASE_KEY_PASSWORD`），只写不可读；重建 CI 时重新写入即可，密钥丢失或换 keystore 即无法覆盖安装升级。
- 通道密钥：服务端 `REPORT_SIGN_KEY` 由总工 `wrangler secret put` 注入；客户端 `BuildConfig.UPLOAD_SIGN_KEY` 由 `ANSHOU_UPLOAD_SIGN_KEY` 环境变量或本地 `local.properties` 构建注入，设备侧覆盖值只存 `SharedPreferences(channel_config)`。**密钥本值不进仓库、不进日志、不进界面回显、不进回传 JSON 与任何 Release 说明**。

## 已验证（本轮）

- 静态检查实测通过：XML 良构、`@string`/`@dimen`/`@color`/`@drawable`/`R.id`/`R.string`/`R.drawable` 引用一致性、workflow YAML 可解析、`scripts/capture_screenshots.sh` 与 `scripts/probe_autostart.sh` 通过 `bash -n`；`server/worker/scripts/contract_test.mjs` 12 项断言四场景全绿、`catalog_report_check.mjs` 目录回传契约核对通过（沿用 M18）。
- 全仓与暂存扫描：密钥本值零命中、未回显；`node_modules/`、`local.properties`、签名材料未进仓库；四处版本号与文档一致。
- CI #78 三 job 全绿：签名 Secrets 校验、`apksigner verify`、同签名同包名比对、tag 递增与 Release 上传；五图哈希两两不同断言与 v0.1.9 撞图核实通过；#78 截图 annotations 无「安守 keeps stopping」、无 ANR 对话框，拦截页探测正常。
- 工作口径：逐文件手写编辑、分批提交推送（37dd104 语义对齐 / 545e5ec 文档 / 2680054 与 2340d2b 崩溃修复 / 本 STATUS 收工回填），发版提交带 `[release]`；验收以仓库、CI、Release 为准。

## 未验证（本轮）

- 真机：覆盖安装 v0.1.20 保数据、拦截页全屏视频与三圆钮点按长按、字幕 60s/30s 轮换、媒体缺失回静态图与无音频静默、蓝球「已告诉琳琳」浮层与状态快照真上报、扇形三键、呼吸待机、未读粉点、今日守护小结页数据；清单见 v0.1.21 Release 正文。
- 五页截图画面内容：Release 附件下载端点在本沙盒被出站策略 403 拒绝，只核到文件名、字节数与 CI annotations 哈希；CI 日志正文下载同样 403，崩溃结论来自 check-run annotations 实证。画面由总工从附件做第三方视角验收。
- 外部实测按总工定案由总工负责，沙盒侧不自行向线上地址发测试请求。
- 未做（等总工另行派单）：第 25 项真机回读、私仓归档、邮件兜底与 ntfy 真实接入、服务端签发口令验签、TUF 完整角色与门限签名、URL 多镜像回退、三类包跨包事务、听本中继网络闭环、`InstructionChannel` 响应体解析与规则落地；脚本引擎与留言/日记下发按 IA-DRAFT 落地顺序属下一里程碑。
- 已知边界：`queryEvents` 历史窗口、部分 ROM 后台启动与无障碍保活限制、`QUERY_ALL_PACKAGES` 隐私管控影响识别覆盖度、`SCHEDULE_EXACT_ALARM` 被撤销时退回固定窗口、Actions v4 系 Node 20 弃用与 `setup-java@v4` 迁移提示（仅告警）；本沙盒 npm registry 被出站策略 403 拒绝，wrangler 本地 `dev`/`deploy` 不可执行。

## 下一步（本轮收工口径）

1. 以「本轮 R20 交付与卡点」的「拿到凭据即可一轮发版」三步为准：推仓 → CI 出 v0.1.26 → 回填回执与真机验收。
2. 第 25 项、私仓归档、邮件兜底与 ntfy、Worker 部署与指令端到端验收按总工另行派单处理，不自行扩范围。
3. 任何结构变化同步 `CODEMAP.md`，每轮收工更新本文件。
