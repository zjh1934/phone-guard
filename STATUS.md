# STATUS · 工程状态

更新时间：2026-12-26（Asia/Shanghai）
当前阶段：**M1+M2 起步 / 规划与仓库骨架 —— 本轮交付完成**
本轮交付物：**公开仓库 `zjh1934/phone-guard` 骨架落地，CI 打出 debug APK 并上传 artifact**

## 做了什么

- 新建公开仓库 `zjh1934/phone-guard`（`phone-guard` 未重名，无需后缀），初始化 `main` 分支。
- 落地四份文档：`README.md`、`STATUS.md`、`CODEMAP.md`、`docs/ARCHITECTURE.md`，写入架构分层与工程纪律。
- 落地 Android 工程骨架：Kotlin 单 Activity 自检页占位（无业务代码），Gradle 8.9 / AGP 8.6.1 / Kotlin 2.0.20 / JDK 17 / compileSdk 35 / minSdk 26 / 固定包名 `com.zjh1934.phoneguard`。
- 落地 `.github/workflows/android-ci.yml`：`assembleDebug` → `phone-guard-debug-apk` artifact；失败时另传 `ci-build-log`。
- 工作区收到并行追加的 **ntfy 唤醒**架构支路（README / ARCHITECTURE / MainActivity 自检项 / CODEMAP 预留项），非本轮原始传令内容，已一并落盘，未回滚他人工作。
- CI 迭代三次（均为手写逐文件修改，无脚本批量改码）：
  1. `android-actions/setup-android@v3` 步骤失败 → 改用 runner 预置 `sdkmanager`；
  2. `Assemble debug APK` 失败 → 定位为 `gradlew` 在 git 中为 100644（无执行位）→ `git update-index --chmod=+x` 标记 100755，同时 CI 用 `bash ./gradlew` 规避；
  3. 补 `set -o pipefail` + `tee build.log` + 失败日志 artifact，保证构建失败可见且不吞退出码。
- 授权凭据仅存于沙盒外置凭据文件（未入库、未进日志、未进 artifact）；仓库内扫描无凭据命中。

## 验证到哪层

- 凭据范围核验：`repo` + `workflow` 具备，账号 `zjh1934`；建仓、推码、推 workflow 均通过。
- **CI 实跑通过**：
  - run `51972464139`（commit `13c380d`）→ success
  - run `51972506952`（commit `97fe864`）→ success
  - 两次均产出 artifact `phone-guard-debug-apk`（约 2.88 MB，未过期），即 `app/build/outputs/apk/debug/app-debug.apk`。
  - 前两次失败 run：`51971860470`（setup-android 步骤）、`51972024746`（gradlew 执行位），已修复。
- 本地静态核验：目录/文件结构、YAML 语法层自检通过；沙盒仅 JDK 11、无 Android SDK，**未在本地执行 APK 构建**，真实构建验证完全由 CI 承担。
- 环境限制（非仓库/凭据权限）：CI 日志下载端点被出站策略拒绝，定位依据是 job step 结论与修复后实跑验证，未读取到失败步骤日志原文。

## 卡在哪

- 无阻塞性卡点；本轮要求的"CI 能打出 debug APK 并上传 artifact"已实跑通过。
- 本轮明确不写业务代码：Shizuku / 无障碍 / UsageStats / 设备管理员、Workers 中继、邮件兜底、ntfy 唤醒、私有仓归档、指令签名与规则包验签回滚均为规划态。
- 发布签名（固定签名覆盖安装保数据）尚未建立，当前仅 debug 构建。
- 沙盒缺少 Android SDK 35，本地无法复现构建；仅靠 CI 验证。

## 下一步

1. 建立固定发布签名与 CI 签名配置，验证覆盖安装保数据。
2. 设计指令签名规范（签名覆盖字段、nonce / 时间戳 / 序列号、验签失败处置）与规则包验签回滚状态机。
3. 按里程碑接入端侧四大能力，再接 Workers 中继 / 邮件兜底 / ntfy 唤醒 / 私有仓归档。
4. 任何代码结构变化同步更新 `CODEMAP.md`，每轮收工更新本文件。
