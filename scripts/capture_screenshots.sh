#!/usr/bin/env bash
# 安守 CI 模拟器截图：装 APK → 启动 → 按页签点四页 → 预览拦截页 → screencap 拉回 PNG。
# 由 reactivecircus/android-emulator-runner@v2 的 script 调用，参数为版本 tag（如 v0.1.5）。
set -euo pipefail

# 出站策略不可读 job 日志正文：用阶段标记 + EXIT trap 把失败点转成 check-run annotation
STAGE="init"
on_exit() {
  local code=$?
  if [ "$code" -ne 0 ]; then
    echo "::error::diag(step): 阶段=$STAGE 退出码=$code 失败命令=${BASH_COMMAND:0:200}"
  fi
}
trap on_exit EXIT

VERSION="${1:?usage: capture_screenshots.sh v0.1.5}"
APK="phone-guard-${VERSION}.apk"
OUT="screenshots"
mkdir -p "$OUT"
DUMP="$(mktemp)"

echo "== install $APK =="
adb install -r "$APK"
adb shell settings put global window_animation_scale 0 || true
adb shell settings put global transition_animation_scale 0 || true
adb shell settings put global animator_duration_scale 0 || true

echo "== launch MainActivity =="
# R21 排查：启动前清一次 logcat，保证失败时全量转储里留有完整的 FATAL EXCEPTION 头
adb logcat -c >/dev/null 2>&1 || true
# 先清掉安装/升级残留的既有 task，确保从干净启动态开始切页（v0.1.11 同图疑点加固）
adb shell am force-stop com.zjh1934.phoneguard
adb shell am start -n com.zjh1934.phoneguard/.MainActivity
sleep 3

# 从 uiautomator 层级取当前窗口文本；启动期若被系统窗口（ANR / 权限 / 安装提示）盖住，
# 四个页签文字会全部缺失，此时任何坐标点击都无效 —— 这正是 v0.1.11 四页同图与 v0.1.12
# 自检失败的根因（check-run 注解显示顶层为 package="android" 的对话框窗口）。
dump_now() {
  adb shell uiautomator dump /sdcard/window.xml >/dev/null 2>&1 || true
  adb shell cat /sdcard/window.xml 2>/dev/null | tr -d '\r' || true
}

home_ready() {
  local text="$1"
  for label in 状态 管控 指令 我的; do
    echo "$text" | grep -q "text=\"$label\"" || return 1
  done
  return 0
}

# 按窗口层级里的文字定位并点击按钮中心；用于消掉 ANR 对话框（返回键对其无效）
tap_window_text() {
  local label="$1" pos
  adb shell cat /sdcard/window.xml > "$DUMP" 2>/dev/null || true
  pos="$(python3 - "$label" "$DUMP" <<'PY'
import re, sys
label, path = sys.argv[1], sys.argv[2]
try:
    data = open(path, encoding='utf-8', errors='ignore').read()
except OSError:
    data = ''
for tag in re.findall(r'<node[^>]*>', data):
    t = re.search(r'text="([^"]*)"', tag)
    b = re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', tag)
    if t and b and t.group(1) == label:
        x1, y1, x2, y2 = map(int, b.groups())
        print('%d %d' % ((x1 + x2) // 2, (y1 + y2) // 2))
        break
PY
)"
  if [ -n "$pos" ]; then
    # shellcheck disable=SC2086
    adb shell input tap $pos
    return 0
  fi
  return 1
}

# 消掉系统 ANR / 崩溃对话框：优先 Close app 关掉卡住的桌面（主界面是我们自己的 app，不依赖桌面），
# 其次 Wait；返回键对这类窗口无效。
dismiss_system_dialog() {
  local text="$1"
  if echo "$text" | grep -q "isn't responding\|Close app\|has stopped"; then
    echo "::notice::检测到系统 ANR/崩溃对话框，点击 Close app 或 Wait"
    tap_window_text "Close app" || tap_window_text "Wait" || true
    sleep 2
    return 0
  fi
  return 1
}

# R21 排查：CI 出站策略不可读 job 日志正文时，把启动期崩溃堆栈转成 check-run annotations 供 API 查询
# GitHub 每 step 最多 10 条 error annotation：只发「异常头 + 关键帧」，不发整段堆栈，
# 否则先输出的 logcat 栈帧会把配额打满、真正的 FATAL EXCEPTION 与 crash 层日志被丢掉。
logcat_fatal_annotations() {
  adb root >/dev/null 2>&1 || true
  # 1) GuardApp 写进应用私有目录的 crash 层日志：一次崩溃 = 1 行异常头 + 30 行栈，取最后一次的前 6 行
  adb shell 'cat /data/data/com.zjh1934.phoneguard/files/logs/crash-*.log 2>/dev/null' 2>/dev/null \
    | grep -v "^$" | tail -31 | head -6 \
    | while IFS= read -r line; do echo "::error::diag(crash): ${line:0:400}"; done || true
  # 2) logcat 里 AndroidRuntime 的异常消息行（排除 at 栈帧），取最后 4 行
  adb logcat -d 2>/dev/null \
    | grep "E AndroidRuntime" \
    | grep -E "FATAL EXCEPTION|Caused by|Binary XML|InflateException|Resources.NotFoundException|java\.lang\.|Exception:" \
    | grep -v "	at " | tail -4 \
    | while IFS= read -r line; do echo "::error::diag(logcat): ${line:0:400}"; done || true
}

wait_home() {
  local text
  for attempt in $(seq 1 12); do
    text="$(dump_now)"
    if home_ready "$text"; then
      echo "主界面就绪（第 $attempt 次探测）"
      return 0
    fi
    echo "::notice::主界面未就绪（第 $attempt 次），窗口文字：$(echo "$text" | grep -o 'text="[^"]*"' | head -20 | tr '\n' ' ')"
    # ANR/崩溃对话框必须点按钮才能消（返回键无效）
    if dismiss_system_dialog "$text"; then
      text="$(dump_now)"
      if home_ready "$text"; then
        echo "关闭系统对话框后主界面就绪"
        return 0
      fi
    fi
    adb shell input keyevent 4 >/dev/null 2>&1 || true
    sleep 1
    # 重启应用再等；系统对话框消失后 MainActivity 才能到前台
    adb shell am force-stop com.zjh1934.phoneguard
    adb shell am start -n com.zjh1934.phoneguard/.MainActivity >/dev/null 2>&1 || true
    sleep 2
  done
  echo "::error::主界面多次探测仍未就绪，保留现场截图供排查"
  logcat_fatal_annotations
  mkdir -p diagnostics
  adb shell screencap -p /sdcard/anshou.png
  adb pull /sdcard/anshou.png "diagnostics/home-not-ready.png" >/dev/null || true
  adb shell cat /sdcard/window.xml > "diagnostics/window.xml" 2>/dev/null || true
  return 1
}

STAGE="install+launch+wait_home"
wait_home
echo "::notice::diag(step): 主界面就绪，开始逐页截图"
STAGE="capture-pages"

# 从 uiautomator 层级中找底栏页签文字（取 y 最大者，避开顶部标题同名文字）
center_of() {
  local label="$1"
  adb shell uiautomator dump /sdcard/window.xml >/dev/null 2>&1 || true
  adb shell cat /sdcard/window.xml > "$DUMP" 2>/dev/null || true
  python3 - "$label" "$DUMP" <<'PY'
import re, sys
label, path = sys.argv[1], sys.argv[2]
try:
    data = open(path, encoding='utf-8', errors='ignore').read()
except OSError:
    data = ''
best = None
for tag in re.findall(r'<node[^>]*>', data):
    t = re.search(r'text="([^"]*)"', tag)
    b = re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', tag)
    if t and b and t.group(1) == label:
        x1, y1, x2, y2 = map(int, b.groups())
        c = (y1, (x1 + x2) // 2, (y1 + y2) // 2)
        if best is None or c[0] > best[0]:
            best = c
print('%d %d' % (best[1], best[2]) if best else '')
PY
}

# uiautomator 取不到时按布局尺寸推算四个 tab 中心（与 activity_main.xml 的 16/24/56/12dp 对应）
fallback_center() {
  local index="$1"
  python3 - "$index" <<'PY'
import re, subprocess, sys
i = int(sys.argv[1])
out = subprocess.check_output(['adb', 'shell', 'wm', 'size'], text=True, errors='ignore')
size = [l for l in out.splitlines() if 'size:' in l.lower()][-1]
w, h = [int(x) for x in re.findall(r'(\d+)x(\d+)', size)[-1]]
d = 2.75  # pixel_5 密度 440dpi
bar = 16 * d
bottom = 24 * d
ball = 56 * d
gap = 12 * d
capsule = w - 2 * bar - ball - gap
x = bar + (i + 0.5) * capsule / 4
y = h - bottom - ball / 2
print('%d %d' % (x, y))
PY
}

LAST_HASH=""

capture() {
  local label="$1" slug="$2" pos out hash
  STAGE="capture:$slug"
  out="$OUT/anshou-${VERSION}-${slug}.png"
  for attempt in 1 2 3; do
    pos="$(center_of "$label")"
    if [ -z "$pos" ]; then
      pos="$(fallback_center "$3")"
      echo "fallback coordinate for $label: $pos"
    fi
    # shellcheck disable=SC2086
    adb shell input tap $pos
    sleep 2
    adb shell screencap -p /sdcard/anshou.png
    rm -f "$out"
    adb pull /sdcard/anshou.png "$out" >/dev/null
    hash="$(sha256sum "$out" | cut -d' ' -f1)"
    # 与上一张同图说明这次点击没切页：重新 dump、换坐标再点一次
    if [ -n "$LAST_HASH" ] && [ "$hash" = "$LAST_HASH" ]; then
      echo "::notice::$label 第 $attempt 次截图与上一张相同，重试切页"
      LAST_HASH="$hash"
      adb shell am force-stop com.zjh1934.phoneguard
      adb shell am start -n com.zjh1934.phoneguard/.MainActivity >/dev/null 2>&1 || true
      sleep 2
      wait_home || return 1
      continue
    fi
    LAST_HASH="$hash"
    echo "captured $label -> anshou-${VERSION}-${slug}.png (tap $pos, attempt $attempt)"
    return 0
  done
  echo "::error::$label 多次重试后仍与上一张同图"
  return 1
}

capture 状态 status 0
capture 管控 control 1
capture 指令 instructions 2
capture 我的 mine 3

# 第五张：拦截页。adb 只能启动 exported 的 MainActivity，由应用内部拉起非导出拦截页。
# 先 force-stop 清掉既有 task，避免 am start 复用「我的」页实例导致截图重复画面；
# 再 force-stop 后重截一次，确认不是首次启动的残留画面（v0.1.10 落实「force-stop 后重截」）。
echo "::notice::diag(step): 四页截图完成，进入拦截页预览"
STAGE="capture-intercept"
echo "== capture intercept page (CI preview entry, force-stop then re-capture) =="
for pass in 1 2; do
  adb shell am force-stop com.zjh1934.phoneguard
  adb shell am start -n com.zjh1934.phoneguard/.MainActivity --ez ci_preview_intercept true
  sleep 4
  # 预览入口同样可能被系统窗口挡住：探测拦截页特征文字，缺失则按返回键后重来
  for probe in 1 2 3; do
    TEXT="$(dump_now)"
    if echo "$TEXT" | grep -q 'text="申请解锁"'; then break; fi
    echo "::notice::拦截页第 $pass 遍第 $probe 次探测未见申请解锁按钮，窗口文字：$(echo "$TEXT" | grep -o 'text="[^"]*"' | head -20 | tr '\n' ' ')"
    dismiss_system_dialog "$TEXT" || true
    adb shell input keyevent 4 >/dev/null 2>&1 || true
    sleep 1
  done
  adb shell screencap -p /sdcard/anshou.png
  rm -f "$OUT/anshou-${VERSION}-intercept.png"
  adb pull /sdcard/anshou.png "$OUT/anshou-${VERSION}-intercept.png" >/dev/null
  echo "captured intercept (pass $pass) -> anshou-${VERSION}-intercept.png"
done

# 防撞图自检（v0.1.12 加固）：五张都非空、**两两哈希都不同**，sha256 相同即让截图 job 失败，
# 不把重复画面悄悄挂到 Release 附件上；哈希同时写成 notice 供 API 查询（日志正文不可读时）。
echo "::notice::diag(step): 拦截页完成，进入撞图自检"
STAGE="integrity-check"
echo "== screenshot integrity check =="
HASHES=""
for f in "$OUT"/anshou-"${VERSION}"-*.png; do
  [ -s "$f" ] || { echo "::error::empty screenshot $f"; exit 1; }
  h=$(sha256sum "$f" | cut -d' ' -f1)
  echo "$(basename "$f") $h"
  echo "::notice::$(basename "$f") $h"
  HASHES="$HASHES$h\n"
done
DUP=$(printf '%b' "$HASHES" | sort | uniq -d)
if [ -n "$DUP" ]; then
  echo "::error::duplicate screenshots detected: $DUP"
  exit 1
fi
H_INTERCEPT=$(sha256sum "$OUT/anshou-${VERSION}-intercept.png" | cut -d' ' -f1)
H_MINE=$(sha256sum "$OUT/anshou-${VERSION}-mine.png" | cut -d' ' -f1)
echo "intercept=$H_INTERCEPT mine=$H_MINE"
[ "$H_INTERCEPT" != "$H_MINE" ] || { echo "::error::intercept and mine screenshots are identical"; exit 1; }
echo "screenshot integrity OK: five distinct pages"

rm -f "$DUMP"
ls -l "$OUT"
