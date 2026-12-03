#!/usr/bin/env bash
# Linux port of build.ps1 (aapt2 + javac + d8, no Gradle).
# Usage: ANDROID_SDK=/path/to/sdk ./build.sh   [PRISM_PACKAGE=com.example.id to install side-by-side]
set -euo pipefail
ROOT="$(cd "$(dirname "$0")" && pwd)"
SDK="${ANDROID_SDK:-$HOME/android-sdk}"
BT="$SDK/build-tools/35.0.0"; AJ="$SDK/platforms/android-35/android.jar"
B="$(mktemp -d)"; trap 'rm -rf "$B"' EXIT
APP="$ROOT/app/src/main"; mkdir -p "$B"/{gen,classes,dex} "$ROOT/dist"
echo "[0/5] libraries (deps/mlkit.lock)"
"$ROOT/deps.sh" "$B/deps"
LIBS="$(paste -sd: "$B/deps/jars.txt")"
echo "[1/5] aapt2"
"$BT/aapt2" compile --dir "$APP/res" -o "$B/res.zip"
EXTRA=(); [ -n "${PRISM_PACKAGE:-}" ] && EXTRA=(--rename-manifest-package "$PRISM_PACKAGE")
# library resources go in first; the app's own resources overlay them; every library gets its R class
LRES=(); for z in "$B"/deps/res/*.zip; do LRES+=(-R "$z"); done
"$BT/aapt2" link -I "$AJ" --manifest "$APP/AndroidManifest.xml" --java "$B/gen" "${EXTRA[@]}" --auto-add-overlay \
  --extra-packages "$(paste -sd: "$B/deps/packages.txt")" -o "$B/unsigned.apk" "${LRES[@]}" -R "$B/res.zip"
echo "[2/5] javac"
find "$APP/java" "$B/gen" -name '*.java' > "$B/src.txt"
javac --release 11 -encoding UTF-8 -Xlint:-options -nowarn -cp "$AJ:$LIBS" -d "$B/classes" @"$B/src.txt"
# keep compiled classes + resource APK (+ library jars) for the JVM tests (tests/run_tests.sh)
if [ -n "${PRISM_KEEP:-}" ]; then rm -rf "$PRISM_KEEP"; mkdir -p "$PRISM_KEEP"; cp -r "$B/classes" "$PRISM_KEEP/classes"; cp "$B/unsigned.apk" "$PRISM_KEEP/res.apk"; echo "$LIBS" > "$PRISM_KEEP/libs.txt"; fi
echo "[3/5] d8"
(cd "$B/classes" && jar cf "$B/classes.jar" .)
mapfile -t LJARS < "$B/deps/jars.txt"
"$BT/d8" --release --min-api 31 --lib "$AJ" --output "$B/dex" "$B/classes.jar" "${LJARS[@]}"
echo "[4/5] package"
(cd "$B/dex" && zip -q "$B/unsigned.apk" *.dex)
(cd "$B/deps" && zip -qr "$B/unsigned.apk" lib)
if [ -n "$(ls "$B/deps/services")" ]; then mkdir -p "$B/meta/META-INF"; cp -r "$B/deps/services" "$B/meta/META-INF/"; (cd "$B/meta" && zip -qr "$B/unsigned.apk" META-INF); fi
"$BT/zipalign" -f -P 16 4 "$B/unsigned.apk" "$B/aligned.apk"
echo "[5/5] sign"
KS="${PRISM_KEYSTORE:-$ROOT/keystore.jks}"
[ -f "$KS" ] || keytool -genkeypair -keystore "$KS" -alias prism -keyalg RSA -keysize 2048 -validity 10000 \
  -storepass android -keypass android -dname "CN=Prism Music Mod" 2>/dev/null
"$BT/apksigner" sign --ks "$KS" --ks-key-alias prism --ks-pass pass:android --key-pass pass:android --out "$ROOT/dist/PrismMusic_Android.apk" "$B/aligned.apk"
# NowAndThen-v<build number>.apk: the build number is the manifest's versionCode, shown in Settings as "v<number>"
CODE="$(grep -o 'android:versionCode="[0-9]*"' "$APP/AndroidManifest.xml" | grep -o '[0-9]*')"
grep -q "android:versionName=\"v$CODE\"" "$APP/AndroidManifest.xml" || { echo "versionName must be v$CODE (run bump_version.sh)"; exit 1; }
grep -q "VERSION = \"v$CODE\"" "$APP/java/com/oneuibook/prism/MainActivity.java" || { echo "MainActivity.VERSION must be v$CODE (run bump_version.sh)"; exit 1; }
cp "$ROOT/dist/PrismMusic_Android.apk" "$ROOT/dist/NowAndThen-v$CODE.apk"
echo "BUILD SUCCESSFUL: $ROOT/dist/NowAndThen-v$CODE.apk ($(du -h "$ROOT/dist/PrismMusic_Android.apk" | cut -f1))"
