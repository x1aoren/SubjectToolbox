#!/usr/bin/env bash
# 把本地文件推进应用的「内容覆盖层」，让 WebView 立刻用新版本，不必重装 APK。
# 用法：tools/perf/push_overlay.sh <本地文件> <content 下的相对路径>
#   tools/perf/push_overlay.sh /tmp/x.js wedulab/assets/Page-DyP6Ndsv.js
set -e
export MSYS_NO_PATHCONV=1
ADB=${ADB:-/h/android-sdk/platform-tools/adb.exe}
PKG=${PKG:-cn.stb.subjecttoolbox}
src="$1"
rel="$2"
# MSYS 的路径转换会把 /data/... 改写成 Windows 路径，所以这里统一用双斜杠转义
tmp="/data/local/tmp/stb_overlay_$(basename "$rel")"
"$ADB" push "$src" "$tmp" >/dev/null
dir="files/content/$(dirname "$rel")"
"$ADB" shell "run-as $PKG mkdir -p $dir"
"$ADB" shell "run-as $PKG cp $tmp $dir/$(basename "$rel")"
echo "overlay: files/content/$rel"
