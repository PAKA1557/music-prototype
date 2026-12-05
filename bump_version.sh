#!/usr/bin/env bash
# Raises the build number by one: versionCode, versionName "v<n>" and MainActivity.VERSION together.
# Every APK handed out gets its own number; the file is dist/NowAndThen-v<n>.apk.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")" && pwd)"
M="$ROOT/app/src/main/AndroidManifest.xml"; J="$ROOT/app/src/main/java/com/oneuibook/prism/MainActivity.java"
OLD="$(grep -o 'android:versionCode="[0-9]*"' "$M" | grep -o '[0-9]*')"; NEW=$((OLD + 1))
sed -i "s/android:versionCode=\"$OLD\"/android:versionCode=\"$NEW\"/; s/android:versionName=\"v$OLD\"/android:versionName=\"v$NEW\"/" "$M"
sed -i "s/VERSION = \"v$OLD\"/VERSION = \"v$NEW\"/" "$J"
echo "v$OLD -> v$NEW"
