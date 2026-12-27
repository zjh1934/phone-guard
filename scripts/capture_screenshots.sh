#!/usr/bin/env bash
# 安守 CI 模拟器截图：装 APK → 启动 → 按页签点四页 → 预览拦截页 → screencap 拉回 PNG。
# 由 reactivecircus/android-emulator-runner@v2 的 script 调用，参数为版本 tag（如 v0.1.5）。
set -euo pipefail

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
adb shell am start -n com.zjh1934.phoneguard/.MainActivity
sleep 5
adb shell uiautomator dump /sdcard/window.xml >/dev/null 2>&1 || true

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

capture() {
  local label="$1" slug="$2" pos
  pos="$(center_of "$label")"
  if [ -z "$pos" ]; then
    pos="$(fallback_center "$3")"
    echo "fallback coordinate for $label: $pos"
  fi
  # shellcheck disable=SC2086
  adb shell input tap $pos
  sleep 2
  adb shell screencap -p /sdcard/anshou.png
  adb pull /sdcard/anshou.png "$OUT/anshou-${VERSION}-${slug}.png" >/dev/null
  echo "captured $label -> anshou-${VERSION}-${slug}.png (tap $pos)"
}

capture 状态 status 0
capture 管控 control 1
capture 指令 instructions 2
capture 我的 mine 3

# 第五张：拦截页。adb 只能启动 exported 的 MainActivity，由应用内部拉起非导出拦截页。
# 先 force-stop 清掉既有 task，避免 am start 复用「我的」页实例导致截图重复画面；
# 再 force-stop 后重截一次，确认不是首次启动的残留画面（v0.1.10 落实「force-stop 后重截」）。
echo "== capture intercept page (CI preview entry, force-stop then re-capture) =="
for pass in 1 2; do
  adb shell am force-stop com.zjh1934.phoneguard
  adb shell am start -n com.zjh1934.phoneguard/.MainActivity --ez ci_preview_intercept true
  sleep 4
  adb shell screencap -p /sdcard/anshou.png
  rm -f "$OUT/anshou-${VERSION}-intercept.png"
  adb pull /sdcard/anshou.png "$OUT/anshou-${VERSION}-intercept.png" >/dev/null
  echo "captured intercept (pass $pass) -> anshou-${VERSION}-intercept.png"
done

# 防撞图自检：五张都非空，且 intercept 与 mine 不得为同一画面（sha256 相同即让 CI 失败，
# 不把重复画面悄悄挂到 Release 附件上）。
echo "== screenshot integrity check =="
for f in "$OUT"/anshou-"${VERSION}"-*.png; do
  [ -s "$f" ] || { echo "::error::empty screenshot $f"; exit 1; }
  sha256sum "$f"
done
H_INTERCEPT=$(sha256sum "$OUT/anshou-${VERSION}-intercept.png" | cut -d' ' -f1)
H_MINE=$(sha256sum "$OUT/anshou-${VERSION}-mine.png" | cut -d' ' -f1)
echo "intercept=$H_INTERCEPT mine=$H_MINE"
[ "$H_INTERCEPT" != "$H_MINE" ] || { echo "::error::intercept and mine screenshots are identical"; exit 1; }
echo "screenshot integrity OK: intercept != mine"

rm -f "$DUMP"
ls -l "$OUT"
