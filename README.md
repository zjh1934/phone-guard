# 安守

装在自己手机上的自律守护：到点拦住娱乐应用，做成了正经事拿口令放行；机主同意时，AI 可以远程看屏幕、帮着操作。

- 默认什么都不拦。时段、每日时长、专注，命中才拦；微信、支付宝、电话、短信、地图永远不拦
- 拦截页是视频和三个钮：知道 / 口令 / 申请
- 放行靠卡券：控制端发到手机，或给 8 位兑换码；手机自己造不出来
- 机主授权后，AI 能看当前屏幕、在后台虚拟屏里操作应用（要 Shizuku）；发送、付款类动作要机主确认
- 内容端到端加密，中继只存密文

## 装机

1. 下载最新发布里的 `anshou-x.y.z.apk` 安装（老版本直接覆盖装）
2. 打开安守，按首页提示开权限；装了 Shizuku 可以一键开齐
3. 「应用」页确认哪些受管，首页添加时段
4. 要让 AI 帮忙：AI 页复制配对码给它，再点「授权 AI」

## 控制端

见 [docs/CONTROLLER.md](docs/CONTROLLER.md)。

## 开发

见 [docs/PLAN.md](docs/PLAN.md)。

## 致谢

- 中继与遥控写法参考 [rootremon/RekanBridge](https://github.com/rootremon/RekanBridge)（MIT，`relay/` 内附其许可）
- 提权通道 [RikkaApps/Shizuku](https://github.com/RikkaApps/Shizuku)（MIT）
