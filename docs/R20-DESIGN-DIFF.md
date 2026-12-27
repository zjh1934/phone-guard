# R20 · 设计还原差异清单 + 管控页卡顿深挖（元宝主开发）

更新：2026-12-27（Asia/Shanghai）。基准：`docs/ia-preview.html`（R20 对照基准）、`docs/UI_SPEC.md`、`docs/IA-DETAIL.md`、仓库 HEAD `2d57e81`。本轮目标版本 tag **v0.1.26**，CI 按 tag 补丁位递增、versionCode 自动推导，均不手改。

## 1. 逐项差异清单与结论

| 项 | 预览稿基准 | 接手时实现 | R20 处理 | 结论 |
|---|---|---|---|---|
| 状态页卡片顺序 | 时长 → 守护状态 → 琳琳的话 → 当前规则 → 申请解锁 | 守护状态 → 时长 → 琳琳的话 → 当前规则 | `page_status.xml` 整页按稿重排 | 改齐 |
| 时长大数字 | 34px 蓝色 hero + 一行模式/限额说明 | 17sp 深灰普通文本 + 单独「当前管控模式」标签行 | `todayUsage` 用 `text_hero`(34sp) + `primary_blue`；`currentMode` 合并为按 `GuardRules` 真值出的一句人话 | 改齐 |
| 守护状态卡 | 「正在守护中」+ 绿胶囊小卡 | 顶部大卡：图标块 + 人话 + 胶囊 + 拦截说明小字 | 降为第二张卡，版式与胶囊保留；`guardInterceptHint` 跟随真实决策的 v0.2.2 文案逻辑**一个字未动** | 层级改齐、文案未动 |
| 琳琳的话 | 正文 +「守护日记 · 更新时间」小字 | 标题行 + 正文 + 本地占位胶囊，无时间行 | 加 `linlinWordsTime`；`sentAt` 为空写「守护日记 · 昨夜写下」，有值写真实值，不编造时刻 | 改齐 |
| 当前规则卡 | 三行右对齐值、行间分隔线 | 三行无分隔线 + 页脚说明 | 行间加 1dp `divider`，三行继续读 `GuardRules` 真值 | 改齐 |
| 申请解锁 | 页面底部居中小药丸 | 时长卡内小键 | `statusUnlockEntry` 移到状态页末尾居中，点击逻辑不变 | 改齐 |
| 顶部标题栏 | 预览稿 UI 无「状态」标题 + 右上「···」圆钮 | 有标题行（真机截图要点之一） | 删除标题行；`setupNavigation` 同步去掉 `titles` 与 `headerTitle` 赋值；四页由底栏胶囊标识 | 删除 |
| 底栏蓝球 | 白胶囊四页签 + 右侧同排蓝球写「守」 | 白胶囊 + 右侧蓝色**锁图标** ImageButton（`ic_fab_lock`） | `mainAction` 改 TextView「守」，`bg_fab` 蓝圆底；单击喊话 / 长按扇形 / 呼吸 / 粉点全部沿用 | 改齐 |
| 管控页 | 三 chip + 4 列宫格 + 页脚说明 | 形态已一致，宫格一次性构建整棵树 | 形态不动，宫格换 RecyclerView 回收结构（见 §2） | 形态通过、性能重做 |
| 指令页 / 我的页 | 人话行卡片 + 空状态；两组四行 | 已按稿落地 | 核对，不改 | 通过 |
| 拦截页 | 全屏形象 + 三角圆钮（两字） | 已按 IA-DETAIL 落地 | 本轮边界外，沿用 | 沿用 |

预览稿没覆盖的细节按 `UI_SPEC.md` 设计语言补齐（36dp 图标块、13sp 胶囊、24dp 白卡、12dp 卡间距），未发明新结构。

## 2. 管控页卡顿：重新深挖（不沿用上一轮判断）

### 已知事实
四页同处一个 `ScrollView`，靠 `visibility` GONE/VISIBLE 切换；管控页数百应用格；旧实现 `renderAppGrid()` 一次构建整棵宫格 View 树（每格 5–6 个 View、每行再套一层 LinearLayout）；v0.2.2 加 `gridBuilt` 让同一份数据只建一次树，真机仍反馈「第二页切过去还是卡」。

### 根因（按证据链，不猜）
1. **首显整树 measure/layout/draw**：`ScrollView` 对 `wrap_content` 的 `pageContainer` 全量测量，GONE→VISIBLE 要对整棵宫格树集中遍历一次；`gridBuilt` 只省了 `addView`（构建），没省这次遍历。数百格 × 每格多层 View，成本随格数线性增长。
2. **视图动画放大掉帧**：`select()` 用 `AnimationSet`(Alpha+Translate) 做 250ms 淡入，视图动画期间每帧 `invalidate` 整棵页面树重绘；数百格参与绘制时是集中掉帧放大器。
3. **每次 onResume 无条件重建**：`loadGridDataAsync()` 在 `onCreate` 与每次 `onResume` 都全量重扫，回调里无条件 `gridBuilt=false; renderAppGrid()` 在主线程 `removeAllViews` + 全量重建；从任意二级页返回再切管控页必命中一次整树重建。叠加 `setupControlChips()` 的 `select(0)` 与 `onCreate` 的 `renderAppGrid()`，开机后短时间内就有「空树 + 全量树」两次构建。
4. **绘制常驻成本**：数百个 `pm.getApplicationIcon` 图标 Drawable 常驻，受管图标还带 `colorFilter`，每帧绘制成本随格数上升。

### 本轮改法
- `controlAppGrid` 改 `RecyclerView` + `GridLayoutManager(this, 4)` + 固定高度视窗（`grid_height=420dp`、`nestedScrollingEnabled=false`）：只 layout 可见约十余格，切页不再有整树测量；单格模板 `item_grid_cell.xml` + `GridAdapter`/`CellHolder` 回收复用。
- 数据 / 筛选变化只 `adapter.submit(...)`（notifyDataSetChanged 只重绑可见格），不再重建 View 树；`gridBuilt` 整套作废。
- `loadGridDataAsync(force)` 加 10 分钟节流窗口；后台完成先比对包名清单与今日时长表，未变化连 notify 都不做；只有用户主动下拉刷新才 `force=true` 越过窗口。**v0.2.1 换来的后台备数据结构（GridData / 后台扫描 + 图标预加载 + 时长一次聚合）原样保留，不退回主线程同步调用。**
- 切页动画换 `ViewPropertyAnimator` 的 alpha 淡入（250ms 口径不变），只动容器 RenderNode，不触发子 View 重绘。
- `onResume` 保留一次轻量 `bindGrid()`，让热更新改名单时能刷新受管角标，成本只是一次可见格重绑。

### 测量方法与数据（如实）
- 代码埋三条守护层日志打点，真机可从本地日志直接读：
  - `宫格后台备数据 Nms · M 个应用`（后台线程起止）
  - `切页首帧 Nms · 页 X · 应用格 M`（`Choreographer.postFrameCallback`，从 `select()` 到下一帧）
  - `bindGrid()` 的 adapter `itemCount` 随第二条一起记录
- **本轮沙盒无 Android SDK 35 / JDK 17，Gradle 与 Maven 端点出站 403，无法本地构建与跑模拟器；真机帧耗时数值、CI 编号、Release 地址与五页截图结论都由发版后的真实 CI 与哥哥真机给出，测不到的不写数。**
- 验收口径：数百应用量级真机切到管控页无明显卡顿感；模拟器应用少测不出该卡顿，不作为通过依据。

## 3. 发版回执（v0.1.26，逐字抄真实页面）

- 差异清单：§1 逐项结论（本文件）。
- 卡顿根因与测量数据：§2 根因四条 + 三条打点日志口径已落码；**真机帧耗时数值仍待哥哥真机读取守护层日志，本轮回执不编造数值**。
- **CI**：run 52133068403（HEAD `0bd17b1`），三 job 全 success：`Build debug APK` / `Signed release APK + GitHub Release` / `Emulator screenshots (four pages + intercept)`。此前 `5cc05d7` 的 debug 编译失败（`ShortcutRegistry.kt` 的 `const val Regex`），由 `f848806` 修复并复跑通过（run 52134540066，属 R21 提交链，不影响本版 tag）。
- **Release**：https://github.com/zjh1934/phone-guard/releases/tag/v0.1.26 ；APK 直链 https://github.com/zjh1934/phone-guard/releases/download/v0.1.26/phone-guard-v0.1.26.apk （3,430,081 字节）。
- **五页截图逐张 sha256**（CI annotations 实测、两两不同，挂 Release 附件）：
  - `anshou-v0.1.26-status.png`：`8bcfb011c5cee563005398bb50eac89d5d06f6a67b81f08c25ee425c76527893`
  - `anshou-v0.1.26-control.png`：`da537a1cba10525b7190ad272acce8c3268e044c007e7fb2331be82032442f1d`
  - `anshou-v0.1.26-instructions.png`：`1236ec65b82131948b39ff3c85167f8cf17c9fd4d10b9b1f9c63d0d1fd6032c9`
  - `anshou-v0.1.26-mine.png`：`433378e67113f2b8e2ebe00a4bc58e2f985775da57161d0cb78380d08e8cdcc5`
  - `anshou-v0.1.26-intercept.png`：`587c8e3d8bffacad77fba0164bf38259bd1f20dbdcf24143deb9ced1726572b6`
  - 拦截器截图探测两遍均见「申请」按钮文案（窗口文字含「知道」「口令」「申请」），无崩溃对话框；CI 另输出 v0.1.9 基线哈希供撞图核对。
- 环境说明：CI 截图跑在 AOSP android-35 google_apis x86_64 模拟器（非 MIUI/HyperOS），第 25 项厂商权限组件读数不作真机结论。
- 未验证项：真机覆盖安装保数据、切管控页体感、宫格滚动与点格进详情、hero 大数字与「守」字球观感、琳琳的话时间行、居中申请解锁按钮、三条打点日志的真机数值。

## 4. 边界

只拦娱乐应用；Muse 与安守本身永不拦；界面只做查看与申请。Worker 部署、指令端到端验收、TUF 门限签名、三类包跨包事务均不在本轮；指令包 v2 与 root-02 信任根契约字段一个不改。
