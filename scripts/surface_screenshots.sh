#!/usr/bin/env bash
# R27：把 CI 截图以缩略 JPEG 的 base64 输出成 notice annotations。
# 动机：Release 附件在部分网络出口被策略拒绝，导致"图挂上了但从来没人真的看过"。
# 每张图压到 320px 宽的小 JPEG，一条 annotation 一张，供开发方解码后逐张打开核对画面内容。
# 只用 runner 常见工具（ffmpeg / python3+Pillow / 原图分块兜底），不装任何依赖。
set -uo pipefail

OUT_DIR="${RUNNER_TEMP:-/tmp}/anshou-thumbs"
mkdir -p "$OUT_DIR"

for f in screenshots/*.png; do
  [ -f "$f" ] || continue
  n=$(basename "$f" .png)
  thumb="$OUT_DIR/$n.jpg"
  made=0
  if command -v ffmpeg >/dev/null 2>&1; then
    ffmpeg -hide_banner -loglevel error -y -i "$f" -vf "scale=320:-2" -q:v 8 "$thumb" >/dev/null 2>&1 && made=1
  fi
  if [ "$made" -eq 0 ] && python3 -c 'import PIL' >/dev/null 2>&1; then
    python3 - "$f" "$thumb" <<'PY' && made=1
import sys
from PIL import Image
im = Image.open(sys.argv[1]).convert("RGB")
w = 320
im = im.resize((w, max(1, im.height * w // im.width)))
im.save(sys.argv[2], "JPEG", quality=55)
PY
  fi
  if [ "$made" -eq 1 ] && [ -s "$thumb" ]; then
    echo "::notice::SHOT|$n.jpg|$(base64 -w0 "$thumb")"
  else
    # 兜底：原 PNG 分块，60k 字符一块，避免单条 annotation 过长
    base64 -w0 "$f" | fold -w 60000 | while IFS= read -r chunk; do
      echo "::notice::CHUNK|$n.png|$chunk"
    done
  fi
done
