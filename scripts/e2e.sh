#!/usr/bin/env bash
# 模拟器端到端自测：装安守和 Shizuku → 开守护 → 配对 → 拦截 → 兑换码卡券 → 授权
# → 看屏幕 → 后台屏操作（含填字和「发送」确认）→ 悬浮形象和停止 → 各页面和日志导出。
# 由 android-emulator-runner 调起；8787 端口先起好本机中继，当前目录有 shizuku.apk。
set -u  # 不开 pipefail：有些检查正是要看控制端报的拒绝原因

PKG=com.zjh1934.phoneguard
SVC="$PKG/$PKG.GuardAccessibilityService"
SHIZUKU=moe.shizuku.privileged.api
APK=${APK:-app-debug.apk}
WORK=${RUNNER_TEMP:-/tmp}
CLI=(python3 tools/anshou.py --home "$WORK/anshou" --wait 45)
mkdir -p shots
FAILED=0

ok()   { echo "✅ $1"; }
bad()  { echo "❌ $1"; echo "::error::e2e: $1"; FAILED=1; }
check() { local name=$1; shift; if "$@"; then ok "$name"; else bad "$name"; fi; }
shot() { sleep "${2:-2}"; adb exec-out screencap -p > "shots/$1.png"; }
e2elog() { adb logcat -d -s ANSHOU_E2E:I; }
focused() { adb shell dumpsys window | grep -m1 mCurrentFocus; }
in_focus() { focused | grep -q "$1"; }
wait_for() { local i; for i in $(seq 1 "${2:-30}"); do eval "$1" && return 0; sleep 1; done; return 1; }
count_shown() { e2elog | grep -c "overlay:shown" || true; }
# 按钮坐标由调试包打到日志里（不用 uiautomator：它会把无障碍服务顶掉）
press() {
  local xy
  xy=$(e2elog | grep "btn:$1 " | tail -1 | awk '{print $(NF-1), $NF}')
  if [ -z "$xy" ]; then echo "没找到按钮 $1"; return 1; fi
  adb shell input tap $xy
}
longpress() {
  local xy
  xy=$(e2elog | grep "btn:$1 " | tail -1 | awk '{print $(NF-1), $NF}')
  if [ -z "$xy" ]; then echo "没找到按钮 $1"; return 1; fi
  adb shell input swipe $xy $xy 700
}
says() { "${CLI[@]}" "${@:2}" 2>&1 | tee "$WORK/last.out" | grep -q -- "$1"; }
page() { adb shell am start -n $PKG/.MainActivity --es page "$1" >/dev/null; sleep 2; }
home_screen() { adb shell am start -a android.intent.action.MAIN -c android.intent.category.HOME >/dev/null; sleep 2; }

finish() {
  adb logcat -d -v time > "$WORK/logcat-full.txt" 2>/dev/null
  grep -E "AndroidRuntime|FATAL|phoneguard|ANSHOU|Accessibility|Shizuku|shizuku|DisplayManager|VirtualDisplay" \
    "$WORK/logcat-full.txt" | tail -1200 > shots/logcat.txt
  cp "$WORK/relay.log" shots/relay.log 2>/dev/null
  cp e2e.log shots/e2e-log.txt 2>/dev/null
}
trap finish EXIT
stop() {
  bad "$1"
  adb logcat -d -v brief | grep -E "FATAL|AndroidRuntime|phoneguard" | head -40 | while IFS= read -r l; do echo "::notice::${l:0:300}"; done
  exit 1
}

echo "== 等系统就绪"
check "本机中继在跑" wait_for 'curl -s -m 2 http://127.0.0.1:8787/ | grep -q rekanbridge' 90
adb wait-for-device
wait_for '[ "$(adb shell getprop sys.user.0.ce_available | tr -d "\r")" = true ]' 90
sleep 20
adb shell svc power stayon true
adb shell wm dismiss-keyguard

echo "== 安装与授权"
adb install -r -g "$APK" || stop "安守装不上"
adb install -r -g shizuku.apk || stop "Shizuku 装不上"
adb shell appops set $PKG GET_USAGE_STATS allow
adb shell pm grant $PKG android.permission.WRITE_SECURE_SETTINGS
adb shell pm grant $PKG moe.shizuku.manager.permission.API_V23
# 起 Shizuku 服务（和手机上「无线调试启动」同一个启动器）
SZ_APK=$(adb shell pm path $SHIZUKU | head -1 | sed 's/package://' | tr -d '\r')
SZ_LIB="$(dirname "$SZ_APK")/lib/x86_64/libshizuku.so"
if adb shell "ls $SZ_LIB" >/dev/null 2>&1; then
  adb shell "$SZ_LIB" | tail -5
else
  adb shell am start -n $SHIZUKU/moe.shizuku.manager.MainActivity >/dev/null; sleep 8
  adb shell sh /sdcard/Android/data/$SHIZUKU/start.sh | tail -5
fi
check "Shizuku 服务在跑" wait_for 'adb shell ps -A | grep -q shizuku_server' 20

adb logcat -c
adb shell am start -W -n $PKG/.MainActivity --es relay http://10.0.2.2:8787 --es e2e pair --es page home >/dev/null
sleep 3
for try in 1 2 3; do
  adb shell settings put secure enabled_accessibility_services "$SVC"
  adb shell settings put secure accessibility_enabled 1
  wait_for 'e2elog | grep -q guard:connected' 25 && break
  echo "第 $try 次没起来，关掉重开"
  adb shell settings delete secure enabled_accessibility_services
  sleep 8
done
e2elog | grep -q guard:connected || stop "守护服务没起来"
ok "守护服务起来了"
adb shell am start -W -n $PKG/.MainActivity --es e2e pair --es page home >/dev/null
wait_for 'e2elog | grep -q link:registered' 60 || stop "手机没连上中继"
CODE=$(e2elog | grep -o 'pair:AS2\.[A-Za-z0-9_.-]*' | tail -1 | cut -c6-)
"${CLI[@]}" pair "$CODE" --relay http://127.0.0.1:8787 || stop "配对失败"
ok "配对"
check "Shizuku 已连上安守" says '"shizuku": true' status
shot 01-home 3

echo "== 拦截"
TARGET=""
for p in com.android.chrome com.google.android.calendar com.google.android.apps.photos com.android.camera2; do
  adb shell cmd package resolve-activity --brief -c android.intent.category.LAUNCHER "$p" | grep -q / && { TARGET=$p; break; }
done
echo "拿 $TARGET 当娱乐应用"
check "下发受管名单" "${CLI[@]}" manage --add "$TARGET"
check "开专注" "${CLI[@]}" focus 15
home_screen
adb shell monkey -p "$TARGET" -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1
check "打开受管应用时弹出拦截页" wait_for '[ "$(count_shown)" -ge 1 ]' 20
shot 02-intercept 3
check "点「知道」回桌面" press 知道
sleep 2
check "回到桌面" in_focus launcher

echo "== 兑换码卡券"
"${CLI[@]}" coupon --minutes 5 --title 自测奖励 > "$WORK/coupon.out" 2>&1
CODE8=$(grep -o '兑换码：[A-Z0-9-]*' "$WORK/coupon.out" | head -1 | sed 's/兑换码：//; s/-//')
check "发出一张兑换码券" test -n "$CODE8"
page wallet
shot 03-wallet-empty 2
check "点兑换框" press 兑换框
sleep 1
adb shell input text "$CODE8"
sleep 1
check "点添加" press 添加券
sleep 2
shot 04-wallet-added 1
check "兑换成功记在日志里" says 兑换了 report
home_screen
BEFORE=$(count_shown)
adb shell monkey -p "$TARGET" -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1
check "再次拦下" wait_for "[ \"\$(count_shown)\" -gt $BEFORE ]" 20
sleep 2
check "点「口令」" press 口令
shot 05-intercept-coupons 2
check "点「用」" press 用
sleep 4
check "用券后回到应用" in_focus "$TARGET"

echo "== 授权"
home_screen
check "没授权时不给看屏幕" says not_authorized peek
check "请求授权" "${CLI[@]}" authorize
shot 06-authorize 3
check "点「同意」" press 同意
sleep 2
check "授权生效" says '"authorized": true' status
check "看当前屏幕" "${CLI[@]}" peek -o shots/07-peek.jpg

echo "== 后台屏"
check "后台打开设置" says '"using"' open com.android.settings
sleep 2
check "主屏没被抢" says '"front": "com.google.android.apps.nexuslauncher"' status
check "后台屏截图" "${CLI[@]}" screen -o shots/08-background.jpg
"${CLI[@]}" tree > "$WORK/tree1.json" 2>&1
check "读到后台屏内容" grep -q '"t"' "$WORK/tree1.json"
check "点「Network」" "${CLI[@]}" tap --text Network
sleep 2
check "进到网络设置" says Internet tree
check "后台返回" "${CLI[@]}" back
sleep 1
check "后台上滑" "${CLI[@]}" swipe 270 900 270 300
sleep 1
shot 09-operating 1
ID=$("${CLI[@]}" status 2>/dev/null | python3 -c 'import sys,json;print(json.load(sys.stdin)["background"]["id"])')
adb shell am start --display "$ID" -n $PKG/.DebugActivity >/dev/null
sleep 3
check "测试页开在后台屏" says 普通按钮 tree
check "后台填中文" "${CLI[@]}" type "你好安守"
sleep 1
check "字填进去了" says 你好安守 tree
check "点普通按钮" "${CLI[@]}" tap --text 普通按钮
sleep 1
check "普通按钮直接点得了" says 点了普通按钮 tree
check "点「发送」要他确认" says needs_confirm tap --text 发送
shot 10-confirm 2
check "他点「允许」" press 允许
sleep 2
check "确认后点得了" "${CLI[@]}" tap --text 发送
sleep 1
check "发出去了" says 已发送 tree
check "后台屏截图2" "${CLI[@]}" screen -o shots/11-background-debug.jpg

echo "== 系统不让注入时改走无障碍手势（模拟小米）"
adb shell am start --display "$ID" -n $PKG/.DebugActivity --es gesture 1 >/dev/null
sleep 3
check "手势点后台屏" "${CLI[@]}" tap --text 普通按钮
sleep 1
check "手势点到了" says 点了普通按钮 tree

echo "== 悬浮窗双形态与停止"
python3 - <<'PY'
from PIL import Image, ImageDraw
frames = []
for i in range(12):
    im = Image.new("RGBA", (180, 240), (0, 0, 0, 0))
    d = ImageDraw.Draw(im)
    d.ellipse((30, 20 + i % 6 * 4, 150, 140 + i % 6 * 4), fill=(46, 120, 110, 255))
    d.rounded_rectangle((45, 130, 135, 230), 30, fill=(212, 134, 28, 255))
    frames.append(im)
frames[0].save("presence-test.webp", save_all=True, append_images=frames[1:], duration=90, loop=0)
PY
check "分块上传悬浮形象" "${CLI[@]}" media presence-test.webp presence
check "悬浮窗配置可调" says widthDp "${CLI[@]}" presence --set widthDp=96
check "操作一下切到后台屏缩略" "${CLI[@]}" swipe 270 600 270 800
shot 12-presence 2
check "点缩略放大" press 后台屏
sleep 1
shot 13-presence-expanded 1
check "再点收回" press 后台屏
sleep 1
check "长按出菜单" longpress 后台屏
sleep 1
shot 13-presence-menu 1
check "点停止" press 停止
sleep 2
check "停止后拒绝操作" says stopped screen

echo "== 记录与日志"
check "拉记录" "${CLI[@]}" report
check "完整日志存成 MD" "${CLI[@]}" logs -o shots/remote-log.md
check "日志里有拦截和兑换" bash -c "grep -q 拦下 shots/remote-log.md && grep -q 兑换了 shots/remote-log.md"
check "给他发话" "${CLI[@]}" say "今天辛苦了，十一点前放下手机。"
check "下发睡觉时段" "${CLI[@]}" rules --schedule 睡觉=00:00-23:59 --limit 90
adb shell cmd statusbar collapse

echo "== 各页面"
page home; shot 14-home-guarding 3
adb shell input swipe 540 1900 540 600 300; shot 15-home-lower 2
page apps; shot 16-apps 3
page wallet; shot 17-wallet 3
page ai; shot 18-ai 3
page logs; shot 19-logs 2
check "点导出" press 导出
sleep 2
check "导出的 MD 在下载目录" bash -c "adb shell ls /sdcard/Download/安守/ | grep -q anshou-log"
adb shell cmd uimode night yes
page home; shot 20-home-dark 4
page ai; shot 21-ai-dark 3
adb shell cmd uimode night no
check "清掉时段" "${CLI[@]}" rules --clear-schedules --limit 0 --clear-focus

echo "== 崩溃检查"
adb logcat -d -b crash > "$WORK/crash.log"
if grep -q "$PKG" "$WORK/crash.log"; then
  bad "应用崩溃过"
  grep -A20 "FATAL" "$WORK/crash.log" | head -40 | while IFS= read -r l; do echo "::notice::${l:0:300}"; done
else
  ok "没有崩溃"
fi
e2elog | tail -30
exit $FAILED
