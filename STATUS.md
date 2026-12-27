# STATUS · 工程状态

更新时间：2026-12-27（Asia/Shanghai）
当前阶段：**第十八轮（M18）：信息架构 v2.2 样式与页面落地 —— 发版进行中，最终 CI 与 Release 地址在收工回填提交补齐**
上一轮收工：**v0.1.18 已发布** —— https://github.com/zjh1934/phone-guard/releases/tag/v0.1.18 ，APK 直链 https://github.com/zjh1934/phone-guard/releases/download/v0.1.18/phone-guard-v0.1.18.apk （3,237,710 字节），CI #60 / run 52090975365 三 job 全绿；总工审查修复 `5220397` 仍在版本链内。

## M18 九项逐项结论（按派单 A–I）

| 项 | 结论 |
|---|---|
| A 样式同步 | **已落地**：色板 `#F5F7FA`/`#2563EB`/`#EFF6FF`、卡片 24dp、胶囊 999dp、字号 17/15/13 不变、`circle_button_size` 36dp、fab 60dp、`card_padding` 20、`row_padding` 12、新增 `bg_dialog_card`（居中弹窗卡底）。XML 只改样式属性，控件 ID 与层级按项重写时同步。 |
| B 首页瘦身 | **已落地**：删四项能力卡与服务自检独立卡；新增「琳琳的话」卡（`LinlinWords` 本地占位 + 下发字段预留）与「当前规则」只读小卡（模式/每日限额/专注时段读 GuardRules 真值）；守护状态改「在守/休息中」人话，首页不提权限。 |
| C 管控页宫格 | **已落地**：`InstalledAppCatalog.scan()` 真抓图标/应用名/今日时长（`AppUsage.minutesFor` 走 queryEvents 按包配对）；4 列宫格、受管红锁角标 + 降饱和 + 时长标红、三 chip 筛选；点格子进只读 `AppDetailActivity`（本周时长、状态、历史被拦次数与最近拦截时间读守护日志真文件）；删页内加应用/改规则编辑入口与规则组。 |
| D 我的页瘦身 | **已落地**：两组四行（口令匣/特权口令；权限全要/关于），9 项运维入口行从界面删除、功能保留在代码与自动流程；测试拦截行由 `SHOW_TEST_INTERCEPT` 代码开关控制、默认隐藏。 |
| E 拦截页全屏视频 + 三角圆钮 | **本轮未落地**：左上知道了 / 左下口令匣 / 右下申请解锁三点按长按语义、圆钮规格、`clipToOutline`、播放逻辑与字幕轮换骨架均未动；留待下一轮派单，未写成已修。 |
| F 居中弹窗 | **已落地**：`makeBottomSheet` 四处（MainActivity 3 + PasscodeVaultActivity 1）→ `makeCenteredDialog`（Gravity.CENTER + `bg_dialog_card`）；grep 零引用后删 `bg_sheet.xml`、`sheet_radius`、`sheet_scrim`。 |
| G 蓝球定案 | **本轮未落地**：单击快照上报 + 回弹与「已告诉琳琳」浮层、长按扇形三键、呼吸待机、未读留言粉点、今日守护小结页均未动；当前蓝球仍是旧语义（点按申请解锁、长按上行菜单）。留待下一轮派单，未写成已修。 |
| H 目录回传（验收硬项） | **客户端骨架与契约级核对已落地**：`CatalogReport.submitOnce()` 挂既有 00:05 闹钟，把目录与今日时长经 `HttpsUploader` 上报；CI 新增 `catalog_report_check.mjs`，本地实跑核对 /report 契约——响应码 200、HMAC 验签通过、1 条 report 事件、`installed_apps=4`、`installed_count=4`、`default_managed_count=2`、`today_usage_minutes=42`、回执 sha256 `a87569a1520c4c0d0abcf23ede89a443594d669494343012961ad2dc10443373` 与本地 digest 一致、KV 归档键原文一致。**线上真回传一次由总工侧实测负责**（M17 定案：外部实测由总工负责，沙盒侧不复测），本文件不编造线上请求/响应数字。 |
| I 体验基线 | **已落地**：`Haptic`（点按 10ms 短震、关键动作双段震，VIBRATE 权限、无硬件静默失败）、页面切换与蓝球菜单 250ms 动画（200–300ms 区间）；按钮点击逐处挂 `Haptic.tap` / `Haptic.key`。 |

## 硬约束与沿用（未改）

固定包名 `com.zjh1934.phoneguard`、固定签名覆盖安装保数据；Muse 与安守永不拦；娱乐应用自动识别默认管控、哥哥零操作；拦截链路（相对锁 + 六条台词轮换 + 形象视频位）、权限全要集中页九项、热更新三类包（TUF Canonical JSON + Chromium 状态机 + Omaha 三段式 + OkHttp/Okio + AtomicFile + Zip Slip 防护）、口令匣、守护日志、抽查截图、指令包验签、00:05 固定闹钟、Worker 契约自检与五页模拟器截图哈希断言全部保持；凭据与签名材料不进仓库不回显；用户界面只做查看与申请。指令页内容层按定案不扩，维持现状。

## keystore 与密钥备份口径（不写口令本身）

- keystore 文件仅在沙盒外置路径 `/data/workspace/release.keystore`，口令与别名信息在沙盒外置 `/data/workspace/.release_signing`；二者均未进入仓库、未回显，且被 `.gitignore` 挡住。
- CI 侧备份即四个 Actions Secrets（`RELEASE_KEYSTORE_BASE64`、`RELEASE_KEYSTORE_PASSWORD`、`RELEASE_KEY_ALIAS`、`RELEASE_KEY_PASSWORD`），只写不可读；重建 CI 时重新写入即可，密钥丢失或换 keystore 即无法覆盖安装升级。
- 通道密钥：服务端 `REPORT_SIGN_KEY` 由总工 `wrangler secret put` 注入；客户端 `BuildConfig.UPLOAD_SIGN_KEY` 由 `ANSHOU_UPLOAD_SIGN_KEY` 环境变量或本地 `local.properties` 构建注入，设备侧覆盖值只存 `SharedPreferences(channel_config)`。**密钥本值不进仓库、不进日志、不进界面回显、不进回传 JSON 与任何 Release 说明**。

## 已验证（本轮，发版前）

- 静态检查实测通过：XML 良构、`@string`/`@dimen`/`@color`/`@drawable`/`R.id`/`R.string`/`R.drawable` 引用一致性、workflow YAML 可解析、`scripts/capture_screenshots.sh` 与 `scripts/probe_autostart.sh` 通过 `bash -n`；`server/worker/scripts/contract_test.mjs` **12 项断言、四场景全绿**，`server/worker/scripts/catalog_report_check.mjs` 目录回传契约核对全部断言通过。
- 全仓与暂存扫描确认：密钥本值零命中、未回显；`node_modules/`、`local.properties`、签名材料未进仓库；默认 `versionName=0.1.19` 与 `app/build.gradle.kts`、`docs/RELEASE_NOTES.md`、`CODEMAP.md` 一致。
- 工作口径：所有改动逐文件手写编辑、分 A+F / B / D / C 四批提交推送，发版提交带 `[release]`；验收以仓库、CI、Release 为准。

## 未验证（本轮）

- 真机：覆盖安装 v0.1.18 保数据、首页三卡两卡人话与真值、管控宫格真图标/筛选/点格进详情页、我的页两组四行与测试拦截默认隐藏、居中弹窗四处、震动与 250ms 动画、00:05 目录回传本地日志与线上侧核对；清单见 v0.1.19 Release 正文。
- 五页截图画面内容：Release 附件下载端点在本沙盒被出站策略 403 拒绝，只核到文件名、字节数与 CI notice 哈希，画面由总工从附件做第三方视角验收。
- 外部实测按总工定案由总工负责，沙盒侧不自行向线上地址发测试请求；服务端 KV 写入与端到端请求数字由总工提供结论，本文件不编造。
- 未落地项：E 拦截页全屏视频 + 三角圆钮、G 蓝球定案（见逐项表）；邮件兜底与 ntfy 真实账号、GitHub 私有仓归档、第 25 项真机回读口径、TUF 完整角色与门限签名、URL 多镜像回退、三类包跨包事务、听本中继网络闭环、服务端签发口令验签、`InstructionChannel` 响应体解析与规则落地。
- 已知边界：`queryEvents` 历史窗口、部分 ROM 后台启动与无障碍保活限制、`QUERY_ALL_PACKAGES` 隐私管控影响识别覆盖度、`SCHEDULE_EXACT_ALARM` 被撤销时退回固定窗口、Actions v4 系 Node 20 弃用与 `setup-java@v4` 迁移提示（仅告警）；本沙盒 npm registry 被出站策略 403 拒绝，wrangler 本地 `dev`/`deploy` 不可执行。

## 下一步（等总工验收，不自行开下一轮）

1. 总工从 v0.1.19 Release 附件做五页截图第三方视角验收；真机按 Release 正文清单逐项验证，重点覆盖安装保数据。
2. E 拦截页全屏视频 + 三角圆钮、G 蓝球定案两项按下一轮派单处理；第 25 项真机回读、私仓归档、邮件兜底与 ntfy 真实接入等总工下发口径与权限后按轮次处理。
3. 任何结构变化同步 `CODEMAP.md`，每轮收工更新本文件。
