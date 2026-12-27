#!/usr/bin/env bash
# 第 25 项实测依据采集（v0.1.16）：在官方 android-35;google_apis;x86_64 模拟器上
# 逐条试「自启动 / 后台保活」相关接口，把真实输出写成 CI notice 供复盘。
# 注意：这是 AOSP google_apis 镜像，不是 HyperOS；探针只证明接口存在性与权限边界，
# REDMI K80 真机结论以总工实测与小米/Shizuku 官方资料为准，不把模拟器结果冒充真机读数。
set -uo pipefail
PKG="com.zjh1934.phoneguard"

notice() { echo "::notice::item25 $1: $2"; }
notice "环境" "AOSP android-35 google_apis x86_64 模拟器（非 HyperOS，结果不作真机自启动读数）"

ROM=$(adb shell getprop ro.miui.ui.version.name 2>/dev/null | tr -d '\r' || true)
notice "getprop ro.miui.ui.version.name" "${ROM:-<空：非 MIUI/HyperOS>}"

VENDORS=$(adb shell pm list packages 2>/dev/null | tr -d '\r' \
  | grep -E 'com.miui.securitycenter|com.lbe.security.miui.permmgr' || true)
notice "厂商权限组件" "${VENDORS:-<无：AOSP 镜像不含小米安全中心/权限管理>}"

PRIVATE=$(adb shell content query --uri content://com.lbe.security.miui.permmgr/active 2>&1 \
  | tr '\n' ' ' | tr -d '\r' | cut -c1-200 || true)
notice "content query 私有 provider 试探" "${PRIVATE:-<无输出>}"

for op in RUN_IN_BACKGROUND RUN_ANY_IN_BACKGROUND; do
  OUT=$(adb shell cmd appops get "$PKG" "$op" 2>&1 | tr '\n' ' ' | tr -d '\r' | cut -c1-200 || true)
  notice "cmd appops get $op" "${OUT:-<无输出>}（AOSP 后台限制，不等价于小米自启动）"
done

WHITELIST=$(adb shell dumpsys deviceidle whitelist 2>/dev/null | tr -d '\r' \
  | grep -F "$PKG" | tr '\n' ' ' | cut -c1-200 || true)
notice "dumpsys deviceidle whitelist" "${WHITELIST:-<未列入 Doze 白名单>}（公开 Doze 豁免，不是小米省电档位）"

RECEIVERS=$(adb shell dumpsys package "$PKG" 2>/dev/null | tr -d '\r' \
  | grep -E 'BOOT_COMPLETED|Receiver' | head -6 | tr '\n' ' ' | cut -c1-200 || true)
notice "dumpsys package 接收器" "${RECEIVERS:-<无>}（只证明清单注册，不证明自启动开关）"

notice "结论" "仅 AOSP 标准相邻状态可读；小米自启动/省电档位/最近任务锁无可信三方读取接口，客户端按引导+用户确认降级"
