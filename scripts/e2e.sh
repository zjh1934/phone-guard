#!/usr/bin/env bash
# 模拟器端到端自测：装调试包 → 开守护 → 配对 → 拦截 → 口令放行 → 遥控会话 → 各页面截图
# 在 CI 里由 android-emulator-runner 调起；本机 8787 端口要先有中继（wrangler dev），还要 python3 + cryptography。
set -uo pipefail

PKG=com.zjh1934.phoneguard
SVC="$PKG/$PKG.GuardAccessibilityService"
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
# 按钮坐标由调试包打到日志里（不用 uiautomator：它会把无障碍服务顶掉）
press() {
  local xy
  xy=$(e2elog | grep "btn:$1 " | tail -1 | awk '{print $(NF-1), $NF}')
  if [ -z "$xy" ]; then echo "没找到按钮 $1"; return 1; fi
  adb shell input tap $xy
}
count_shown() { e2elog | grep -c "overlay:shown" || true; }

# 无论怎么退出都把系统日志带出来
finish() {
  adb logcat -d -v time > "$WORK/logcat-full.txt" 2>/dev/null
  grep -E "AndroidRuntime|FATAL|phoneguard|ANSHOU|Accessibility" "$WORK/logcat-full.txt" | tail -800 > shots/logcat.txt
  adb shell dumpsys accessibility > shots/a11y.txt 2>/dev/null
  cp "$WORK/relay.log" shots/relay.log 2>/dev/null
  cp e2e.log shots/e2e-log.txt 2>/dev/null
}
trap finish EXIT
# 关键步骤失败就停：打印诊断，别让后面的步骤一个个超时
stop() {
  bad "$1"
  echo "::notice::enabled=$(adb shell settings get secure enabled_accessibility_services)"
  adb logcat -d -v brief | grep -E "FATAL|AndroidRuntime|Exception|phoneguard" | grep -vE "chatty" | head -60 | while IFS= read -r l; do echo "::notice::${l:0:300}"; done
  adb shell dumpsys accessibility | grep -iE "Bound|Crashed|Binding|Enabled services" | head -8 | while IFS= read -r l; do echo "::notice::${l:0:300}"; done
  exit 1
}

echo "== 中继（由 CI 在上一步启动）"
check "本机中继起来了" wait_for 'curl -s -m 2 http://127.0.0.1:8787/ | grep -q rekanbridge' 90

echo "== 安装与授权"
adb wait-for-device
# boot_completed 之后用户可能还没解锁完，这时开无障碍会被系统悄悄丢掉
wait_for '[ "$(adb shell getprop sys.user.0.ce_available | tr -d "\r")" = true ]' 90
sleep 20
adb shell svc power stayon true
adb shell wm dismiss-keyguard
adb install -r -g "$APK" || exit 1
adb shell appops set $PKG GET_USAGE_STATS allow
adb shell pm grant $PKG android.permission.WRITE_SECURE_SETTINGS
adb logcat -c
# 先打开一次应用（新装的应用处于「已停止」状态），再开守护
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
ok "手机连上中继"
CODE=$(e2elog | grep -o 'pair:AS2\.[A-Za-z0-9_.-]*' | tail -1 | cut -c6-)
"${CLI[@]}" pair "$CODE" --relay http://127.0.0.1:8787 || stop "配对失败"
ok "配对"
shot 01-home 3

echo "== 拦截"
TARGET=""
for p in com.android.chrome com.google.android.youtube com.google.android.calendar com.google.android.apps.photos com.android.camera2 com.android.gallery3d; do
  adb shell cmd package resolve-activity --brief -c android.intent.category.LAUNCHER "$p" | grep -q / && { TARGET=$p; break; }
done
echo "拿 $TARGET 当娱乐应用"
check "下发受管名单" "${CLI[@]}" manage --add "$TARGET"
check "开专注" "${CLI[@]}" focus 15
adb shell am start -a android.intent.action.MAIN -c android.intent.category.HOME >/dev/null
sleep 2
adb shell monkey -p "$TARGET" -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1
check "打开受管应用时弹出拦截页" wait_for '[ "$(count_shown)" -ge 1 ]' 20
shot 02-intercept 3
shot 02b-intercept-later 6
check "点「知道」" press 知道
sleep 2
check "回到桌面" in_focus launcher

echo "== 口令"
check "签发并放进口令匣" "${CLI[@]}" pass --minutes 5 --title 自测奖励 --send
BEFORE=$(count_shown)
adb shell monkey -p "$TARGET" -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1
check "再次拦下" wait_for "[ \"\$(count_shown)\" -gt $BEFORE ]" 20
sleep 2
check "点「口令」" press 口令
shot 03-pass-sheet 2
check "点「用」" press 用
sleep 4
check "口令放行后回到应用" in_focus "$TARGET"
shot 04-after-pass 1

echo "== 遥控会话"
adb shell am start -a android.intent.action.MAIN -c android.intent.category.HOME >/dev/null
check "没会话时拒绝看屏" bash -c '! '"${CLI[*]}"' screen -o shots/should-not-exist.jpg'
check "请求会话" "${CLI[@]}" session request
shot 05-consent 3
check "点「同意」" press 同意
sleep 2
check "会话已生效" bash -c "${CLI[*]} status | grep -q '\"session\": \"active\"'"
check "看屏幕" "${CLI[@]}" screen -o shots/06-remote-view.jpg
check "读界面" "${CLI[@]}" tree
check "打开设置" bash -c "${CLI[*]} open com.android.settings | grep -q '\"opened\": true'"
sleep 2
"${CLI[@]}" tree > "$WORK/tree1.json"
check "上滑" "${CLI[@]}" swipe 270 900 270 300
sleep 2
"${CLI[@]}" tree > "$WORK/tree2.json"
check "滑动确实滚动了页面" bash -c "! cmp -s $WORK/tree1.json $WORK/tree2.json"
shot 07-session-pill 1
check "按返回" "${CLI[@]}" key home
check "点「停」结束会话" press 停
sleep 2
check "会话已结束" bash -c "${CLI[*]} status | grep -q '\"session\": \"none\"'"

echo "== 回传与下发"
"${CLI[@]}" report > "$WORK/report.json"
check "记录里有拦截和口令" bash -c "grep -q 拦下 $WORK/report.json && grep -q 用了口令 $WORK/report.json"
check "给他发话" "${CLI[@]}" say "今天辛苦了，十一点前放下手机。"
check "下发睡觉时段" "${CLI[@]}" rules --schedule 睡觉=00:00-23:59 --limit 90
adb shell cmd statusbar collapse
adb shell am start -n $PKG/.MainActivity --es page home >/dev/null
shot 08-home-guarding 3
check "清掉时段" "${CLI[@]}" rules --clear-schedules --limit 0 --clear-focus

echo "== 各页面"
for page in apps pass her; do
  adb shell am start -n $PKG/.MainActivity --es page $page >/dev/null
  shot "09-$page" 4
done
adb shell cmd uimode night yes
adb shell am start -n $PKG/.MainActivity --es page home >/dev/null
shot 10-home-dark 4
adb shell cmd uimode night no

echo "== 崩溃检查"
adb logcat -d -b crash > "$WORK/crash.log"
if grep -q "$PKG" "$WORK/crash.log"; then
  bad "应用崩溃过"
  grep -A20 "FATAL" "$WORK/crash.log" | head -40 | while IFS= read -r l; do echo "::notice::${l:0:300}"; done
else
  ok "没有崩溃"
fi
e2elog | tail -40
exit $FAILED
