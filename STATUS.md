# STATUS · 工程状态

更新时间：2026-12-26（Asia/Shanghai）
当前阶段：**M1+M2 起步 / 规划与仓库骨架（本轮收工）**

## 做了什么

- 公开仓库 `zjh1934/phone-guard`：创建时目标名未被占用，**未重名、无需后缀**；`main` 分支。
- 落地四份文档：`README.md`、`STATUS.md`、`CODEMAP.md`、`docs/ARCHITECTURE.md`，写入架构与工程纪律；按本轮指令把 **ntfy 唤醒** 纳入架构分层（架构文档 1.5 节、里程碑 M4、风险边界，自检页占位同步列出）。
- 落地 Android 工程骨架：Kotlin 单 Activity 自检页占位（Shizuku / 无障碍 / UsageStats / 设备管理员四项状态），Gradle 8.9 / AGP 8.6.1 / Kotlin 2.0.20 / JDK 17 / compileSdk 35 / minSdk 26 / 固定包名 `com.zjh1934.phoneguard`；无业务代码、无权限声明、无网络访问。
- 落地 `.github/workflows/android-ci.yml`：push / PR 到 `main` 或手动触发 → `assembleDebug` → 上传 `phone-guard-debug-apk`。
- CI 修复经过（四次实跑：前两次失败、后两次成功）：
  1. `ef8c779` / run 51971860470：`android-actions/setup-android@v3` 在 "Set up Android SDK" 失败 → 改用 runner 预置 `sdkmanager` 装 platform 35 / build-tools 35。
  2. `ab0957a` / run 51972024746：`Assemble debug APK` 以 exit code 126 失败（wrapper 脚本在仓库索引中无执行位）→ 改为 `bash ./gradlew` 显式调用，并加 `--stacktrace | tee build.log` 与失败日志 artifact。
  3. `13c380d` / run 51972464139：补 `set -o pipefail` 防止 `tee` 吞掉构建失败（假绿），**CI 成功**，`phone-guard-debug-apk` artifact 已产出。
  4. `97fe864` / run 51972506952：给 `gradlew` 补 `100755` 执行位、同步 `CODEMAP.md` / `README.md` 版本与 CI 链路描述，CI 再次成功；`bash ./gradlew` 与执行位形成双保险。
- 凭据仅用于本工程 GitHub 操作，未写入仓库任何文件；提交前已核验 diff 无凭据串。

## 验证到哪层

- 凭据范围：账号 `zjh1934`，含 `repo` + `workflow`；`/user`、仓库与 Actions 读写核验通过。
- 仓库/提交：4 个功能/修复 commit 落盘 `main`（`ef8c779` → `ab0957a` → `13c380d` → `97fe864`），外加本文件收工回填；此后每次 push 到 `main` 由同一 workflow 自动复验构建。
- **CI 实跑：成功** —— run 51972464139（https://github.com/zjh1934/phone-guard/actions/runs/51972464139）与 run 51972506952 均 `completed / success`，`Assemble debug APK`、`Upload debug APK artifact` 全 success，artifact `phone-guard-debug-apk` 已产出（约 2.75 MB）。
- 本地静态核验：YAML / Gradle 脚本 / Kotlin 与资源文件的结构与引用自检；沙盒仅 JDK 11、无 Android SDK 且出口策略禁止 Gradle / Google / Maven 域名，**未在本地执行 APK 构建**，真实构建验证完全由 CI 承担。
- 文档与代码结构一致性：`README.md` / `docs/ARCHITECTURE.md` / `CODEMAP.md` / `STATUS.md` 与实际工程、CI 链路逐项对齐。

## 卡在哪

- 沙盒无法本地复现 APK 构建（无 Android SDK 35、无 JDK 17、构建域名不可达）；构建问题只能靠 CI 迭代验证。
- 本轮明确不写业务代码：端侧四大能力、Workers 中继、邮件兜底、ntfy 唤醒、私有仓归档、指令签名与规则包验签回滚均为**规划态**。
- 发布签名（固定签名覆盖安装保数据）尚未建立，当前仅 debug 构建；签名材料需经 CI Secrets 注入。
- CI 中 `actions/checkout@v4` / `actions/setup-java@v4` / `gradle/actions/setup-gradle@v4` 被 runner 强制到 Node.js 24（Node 20 弃用告警，setup-java v4 亦标记弃用），当前仅告警、不影响构建，后续应升级 v5 系。

## 下一步

1. 建立固定发布签名与 CI 签名配置，验证覆盖安装保数据（不卸载、不清数据）。
2. 设计指令签名规范（签名覆盖字段、nonce / 时间戳 / 序列号、验签失败处置）与规则包验签回滚状态机。
3. 按里程碑接入 Shizuku / 无障碍 / UsageStats / 设备管理员，自检页从占位改为真实状态读取；同步更新 `CODEMAP.md`。
4. 接入 Workers 实时中继、邮件兜底、ntfy 唤醒与私有仓状态归档；每条链路落地时同步更新 `STATUS.md` 与 `CODEMAP.md`。
