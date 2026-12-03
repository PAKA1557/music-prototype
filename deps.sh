#!/usr/bin/env bash
# Fetches the libraries pinned in deps/mlkit.lock (ML Kit on-device translation and what it needs), checks each
# file's SHA-256 and unpacks them for build.sh — the build stays Gradle-free.
# Usage: deps.sh <out-dir>   (cache: $PRISM_DEPS, default ~/.cache/prism-deps)
# Writes into <out-dir>: jars.txt (class path), res/<n>.zip (compiled library resources), packages.txt (their
# R packages), lib/arm64-v8a/*.so (native code), services/ (merged META-INF/services).
set -euo pipefail
ROOT="$(cd "$(dirname "$0")" && pwd)"
SDK="${ANDROID_SDK:-$HOME/android-sdk}"
BT="$SDK/build-tools/35.0.0"
OUT="$1"
CACHE="${PRISM_DEPS:-$HOME/.cache/prism-deps}"
ABI=arm64-v8a
mkdir -p "$CACHE/files" "$CACHE/x" "$CACHE/res" "$OUT/res" "$OUT/lib/$ABI" "$OUT/services"
: > "$OUT/jars.txt"; : > "$OUT/packages.txt"

while read -r coord sha repo; do
  case "$coord" in ''|\#*) continue;; esac
  IFS=: read -r g a v e <<< "$coord"
  name="$a-$v.$e"; f="$CACHE/files/$g.$name"
  if [ ! -f "$f" ] || [ "$(sha256sum "$f" | cut -d' ' -f1)" != "$sha" ]; then
    m2="$HOME/.m2/repository/$(echo "$g" | tr . /)/$a/$v/$name"   # already in the local Maven repository?
    if [ -f "$m2" ] && [ "$(sha256sum "$m2" | cut -d' ' -f1)" = "$sha" ]; then cp "$m2" "$f"; fi
  fi
  if [ ! -f "$f" ] || [ "$(sha256sum "$f" | cut -d' ' -f1)" != "$sha" ]; then
    case "$repo" in google) base=https://dl.google.com/dl/android/maven2;; central) base=https://repo1.maven.org/maven2;; *) echo "unknown repo $repo" >&2; exit 1;; esac
    curl -sSfL --retry 5 --retry-delay 5 -o "$f.part" "$base/$(echo "$g" | tr . /)/$a/$v/$name"
    got="$(sha256sum "$f.part" | cut -d' ' -f1)"
    [ "$got" = "$sha" ] || { echo "checksum mismatch: $coord ($got)" >&2; rm -f "$f.part"; exit 1; }
    mv "$f.part" "$f"
  fi
  if [ "$e" = jar ]; then echo "$f" >> "$OUT/jars.txt"; continue; fi
  x="$CACHE/x/$g.$a-$v"
  [ -f "$x/.done" ] || { rm -rf "$x"; mkdir -p "$x"; (cd "$x" && unzip -qo "$f"); touch "$x/.done"; }
  [ -f "$x/classes.jar" ] && echo "$x/classes.jar" >> "$OUT/jars.txt"
  [ -d "$x/libs" ] && find "$x/libs" -name '*.jar' >> "$OUT/jars.txt"
  [ -d "$x/jni/$ABI" ] && cp "$x/jni/$ABI"/*.so "$OUT/lib/$ABI/"
  if [ -d "$x/res" ] && [ -n "$(find "$x/res" -type f | head -1)" ]; then
    z="$CACHE/res/$g.$a-$v.zip"
    [ -f "$z" ] || "$BT/aapt2" compile --dir "$x/res" -o "$z"
    cp "$z" "$OUT/res/$g.$a-$v.zip"
    sed -n 's/.*package="\([^"]*\)".*/\1/p' "$x/AndroidManifest.xml" | head -1 >> "$OUT/packages.txt"
  fi
done < "$ROOT/deps/mlkit.lock"

# ServiceLoader entries (META-INF/services) from the jars, merged by name
while read -r j; do
  for s in $(unzip -Z1 "$j" 2>/dev/null | grep '^META-INF/services/.' || true); do
    unzip -p "$j" "$s" >> "$OUT/services/$(basename "$s")"; echo >> "$OUT/services/$(basename "$s")"
  done
done < "$OUT/jars.txt"
echo "deps: $(wc -l < "$OUT/jars.txt") jars, $(ls "$OUT/res" | wc -l) resource sets, $(ls "$OUT/lib/$ABI" | wc -l) native libs"
