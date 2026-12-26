# SIGNING · 发布签名与覆盖安装核验

本文件只记录**公开**的证书指纹与核验方式。keystore 文件、store/key 口令、别名口令均只存在于 CI Secrets 与沙盒外置凭据文件，不进入本仓库。

## 发布签名证书

- 算法：RSA 2048，有效期 30 年；keystore 类型 JKS。
- 证书 SHA-256 指纹（公开，可用于覆盖安装核验）：

```
3C:46:34:A9:AB:B0:13:79:3C:9A:4C:FD:FD:F2:07:17:DB:B1:F4:0B:40:BF:7D:04:AC:C1:05:43:E2:4A:AC:AB
```

## CI 注入的 Secrets（名称公开，值不公开）

`RELEASE_KEYSTORE_BASE64`、`RELEASE_KEYSTORE_PASSWORD`、`RELEASE_KEY_ALIAS`、`RELEASE_KEY_PASSWORD`。

CI 在 runner 临时目录还原 keystore 后执行 `assembleRelease`，构建结束即随 runner 销毁；`app/build.gradle.kts` 只在环境变量齐备时挂载 `signingConfigs.release`，本地无签名材料也能完成未签名 release 构建。

## 覆盖安装保数据的前提

- 包名固定 `com.zjh1934.phoneguard`，不得变更。
- 每次发版使用同一 keystore 与同一别名；CI 已用两个不同 `versionCode` 的产物比对证书摘要与包名，验证「同签名同包名」。
- 升级路径只用 `adb install -r`（等价覆盖安装），**不要 `adb uninstall`、不要清除应用数据**。

真机核验命令：

```bash
apksigner verify --print-certs phone-guard-v0.1.0.apk
aapt2 dump badging phone-guard-v0.1.0.apk | grep '^package:'
adb install -r phone-guard-v0.1.1.apk
```

若包名或证书指纹不一致，系统会视为新应用，覆盖安装失败或数据不可续用。
