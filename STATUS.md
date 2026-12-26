# STATUS · 工程状态

更新时间：2026-12-26（Asia/Shanghai）
当前阶段：**M1+M2 起步 / 规划与仓库骨架**

## 做了什么

- 新建公开仓库 `zjh1934/phone-guard`（`phone-guard` 未重名，无需后缀），初始化 `main` 分支。
- 落地四份文档：`README.md`、`STATUS.md`、`CODEMAP.md`、`docs/ARCHITECTURE.md`，写入架构与工程纪律。
- 落地 Android 工程骨架：Kotlin 单 Activity 自检页占位（无业务代码），Gradle 8.9 / AGP 8.6.1 / Kotlin 2.0.20 / JDK 17 / compileSdk 35 / minSdk 26 / 固定包名 `com.zjh1934.phoneguard`。
- 落地 `.github/workflows/android-ci.yml`：`assembleDebug` 并以 `phone-guard-debug-apk` 上传 debug APK artifact。
- 授权凭据仅存于沙盒外置凭据文件，未写入仓库任何文件；仓库内无密钥。

## 验证到哪层

- 凭据范围核验：`repo` + `workflow` 具备，账号 `zjh1934`。
- 仓库创建与克隆：通过（空仓 → 首次提交）。
- 本地静态核验：目录/文件结构、YAML 与 Gradle 脚本语法层自检（沙盒仅有 JDK 11、无 Android SDK，**未在本地执行 APK 构建**）。
- **CI 实跑：已触发，结果待本轮收工回填。**

## 卡在哪

- 沙盒无 Android SDK 35，本地无法出 APK；真实构建验证完全依赖 GitHub Actions。
- 本轮明确不写业务代码，端侧四大能力、Workers 中继、邮件兜底、私有仓归档、签名与规则包验签回滚均为规划态，未接入。
- 发布签名（固定签名覆盖安装保数据）尚未建立，当前仅 debug 构建。

## 下一步

1. 回填本文件 CI 实跑结论与 run 地址。
2. 建立固定发布签名与 CI 签名配置，验证覆盖安装保数据。
3. 设计指令签名规范（签名覆盖字段、nonce/时间戳/序列号、验签失败处置）与规则包验签回滚状态机。
4. 按里程碑接入端侧四大能力，同步更新 `CODEMAP.md`。
