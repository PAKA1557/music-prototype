#!/usr/bin/env bash
# Linux runner for the Robolectric tests (tests/ui/*.java). Needs JDK 21, Maven and the Android SDK (see build.sh).
# Usage: ANDROID_SDK=$HOME/android-sdk tests/run_tests.sh [TestClass]   (default: ParseTest and PrismUiTest)
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
SDK="${ANDROID_SDK:-$HOME/android-sdk}"
W="${PRISM_TEST_WORK:-$HOME/.cache/prism-tests}"
mkdir -p "$W"
cd "$W"
if [ ! -d deps ]; then
  cat > pom.xml <<'POM'
<project xmlns="http://maven.apache.org/POM/4.0.0"><modelVersion>4.0.0</modelVersion><groupId>t</groupId><artifactId>t</artifactId><version>1</version>
<repositories><repository><id>google</id><url>https://dl.google.com/dl/android/maven2/</url></repository></repositories>
<dependencies><dependency><groupId>org.robolectric</groupId><artifactId>robolectric</artifactId><version>4.14.1</version></dependency>
<dependency><groupId>junit</groupId><artifactId>junit</artifactId><version>4.13.2</version></dependency></dependencies></project>
POM
  mvn -q dependency:copy-dependencies -DoutputDirectory=deps
  for f in deps/*.aar; do n=$(basename "$f" .aar); mkdir -p "aar/$n"; unzip -q -o "$f" classes.jar -d "aar/$n"; done
  mkdir -p rdeps
  for v in 14-robolectric-10818077-i7 15-robolectric-12650502-i7; do
    mvn -q dependency:get -Dartifact=org.robolectric:android-all-instrumented:$v
    ln -sf "$HOME/.m2/repository/org/robolectric/android-all-instrumented/$v/android-all-instrumented-$v.jar" rdeps/
  done
fi
PRISM_KEEP="$W/app" ANDROID_SDK="$SDK" "$ROOT/build.sh" >/dev/null
mkdir -p cfg/com/android/tools out tc
printf 'android_merged_manifest=%s\nandroid_resource_apk=%s\nandroid_custom_package=com.oneuibook.prism\n' \
  "$ROOT/app/src/main/AndroidManifest.xml" "$W/app/res.apk" > cfg/com/android/tools/test_config.properties
LIBS="$(ls deps/*.jar | tr '\n' ':')$(ls aar/*/classes.jar | tr '\n' ':')$(cat app/libs.txt):"
javac -nowarn -encoding UTF-8 -cp "app/classes:$SDK/platforms/android-35/android.jar:$LIBS" -d tc "$ROOT"/tests/ui/*.java
for T in ${1:-ParseTest PrismUiTest}; do
  java --add-opens=java.base/java.io=ALL-UNNAMED -Drobolectric.offline=true -Drobolectric.dependency.dir="$W/rdeps" \
    -Dprism.output="$W/out" -cp "app/classes:tc:cfg:$LIBS$SDK/platforms/android-35/android.jar" \
    org.junit.runner.JUnitCore "com.oneuibook.prism.$T"
done
echo "screenshots: $W/out"
