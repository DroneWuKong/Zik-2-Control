#!/usr/bin/env bash
set -euo pipefail
project=$(cd "$(dirname "$0")" && pwd)
: "${ANDROID_HOME:?Set ANDROID_HOME to your Android SDK directory}"
build_tools=${ZIK_BUILD_TOOLS:-$ANDROID_HOME/build-tools/35.0.0}
platform=${ZIK_ANDROID_JAR:-$ANDROID_HOME/platforms/android-35/android.jar}
out=${ZIK_OUT:-$project/build}
mkdir -p "$out/classes" "$out/dex" "$out/tests"
"$build_tools/aapt2" compile --dir "$project/res" -o "$out/resources.zip"
"$build_tools/aapt2" link -A "$project/assets" --manifest "$project/AndroidManifest.xml" -I "$platform" -o "$out/resources.apk" "$out/resources.zip"
mapfile -t java_sources < <(find "$project/src" -name '*.java' | sort)
java -m jdk.compiler/com.sun.tools.javac.Main -source 8 -target 8 -bootclasspath "$build_tools/core-lambda-stubs.jar:$platform" -d "$out/classes" "${java_sources[@]}"
java -m jdk.jartool/sun.tools.jar.Main --create --file "$out/classes.jar" -C "$out/classes" .
java -cp "$build_tools/lib/d8.jar" com.android.tools.r8.D8 --min-api 31 --lib "$platform" --output "$out/dex" "$out/classes.jar"
python3 - "$out" <<'PY'
from pathlib import Path
import sys, zipfile
base=Path(sys.argv[1]); dest=base/'unsigned.apk'; dest.write_bytes((base/'resources.apk').read_bytes())
with zipfile.ZipFile(dest,'a') as apk:
    apk.write(base/'dex'/'classes.dex','classes.dex',zipfile.ZIP_DEFLATED)
PY
"$build_tools/zipalign" -f 4 "$out/unsigned.apk" "$out/aligned.apk"
: "${ZIK_KEYSTORE:?Supply a keystore you own to sign the APK}"
pass_arg=()
if [[ -n ${ZIK_PASSFILE:-} ]]; then pass_arg=(--ks-pass "file:$ZIK_PASSFILE"); fi
java -jar "$build_tools/lib/apksigner.jar" sign --ks "$ZIK_KEYSTORE" "${pass_arg[@]}" --out "$out/zik-2-control.apk" "$out/aligned.apk"
java -jar "$build_tools/lib/apksigner.jar" verify --verbose "$out/zik-2-control.apk"
"$build_tools/zipalign" -c 4 "$out/zik-2-control.apk"
