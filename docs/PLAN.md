# 项目地图与规划

## 结构

```
app/src/main/java/com/zjh1934/phoneguard
  core/    纯逻辑：判定规则、卡券与兑换码、分块、对外动作词、坐标换算、加密（单测覆盖）
  guard/   拦截页、授权与确认卡片、悬浮形象、应用清单
  remote/  中继长轮询、指令、回传、看屏、后台屏（VirtualScreen）、确认
  sys/     权限与一键开通、Shizuku（含虚拟屏服务）、自更新、后台检查
  ui/      守护 / 应用 / 卡券 / AI 四页和日志页（代码画的，没有 XML 布局）
relay/       中继服务端副本（线上已部署在机主的 Cloudflare 上，一般不用动）
tools/       控制端 anshou.py
media/       素材；intercept/ 里的 mp4 构建时自动打包
scripts/     模拟器端到端自测 e2e.sh（装真的 Shizuku 测后台屏）
```

## 发版流程

1. 改代码，推 main：CI 跑单测、编调试包、在模拟器里走全流程
2. 到 `ci-preview` 预发布里逐张看截图
3. 改 `VERSION` 和 `docs/RELEASE_NOTES.md`，提交说明带 `[release]`

约定：版本号只认 `VERSION`（机主手机上装过 Muse 做的 2.2.0，之后版本号要一直往上）；
中继地址在仓库 Secret `ANSHOU_RELAY_URL`，不写进代码；签名密钥在 Secrets，一直同一把。

## 现状（3.1）

3.0 按机主 2026-12-30 的真机反馈重做：长期授权代替每次同意、后台虚拟屏操作、对外动作确认、卡券包与兑换码、
分块回执、日志页与导出、首页集中常用项。3.1 悬浮窗双形态（常驻形象 ⇄ 后台屏实时缩略，参数远端可调、
多套素材），后台屏画面通路换 Mika 同款（ImageReader 在 App 进程，shell 只拿 Surface 建屏，见 NOTICE）。
core/PresenceCfg 是纯逻辑配置模型（单测覆盖），悬浮窗本体在 guard/Presence，帧在 remote/VirtualScreen。

## 下一步

1. 真机（REDMI K80 / 澎湃）：Shizuku 一键开通、虚拟屏能不能建、应用分身里打开、后台耗电
2. 招聘、购物类应用在虚拟屏上的兼容性和风控；确认词表按真实页面补
3. 手机重启后 Shizuku 要手动再启动（官方版限制）；考虑像米卡那样自己管无线调试
4. 悬浮窗真机验：缩略画面帧率/耗电、放大预览、配置热更新
