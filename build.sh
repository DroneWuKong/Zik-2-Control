#!/usr/bin/env bash
set -euo pipefail
# ZIK_STANDALONE=1 builds a separate install with its own Android app data.
# Use --unsigned to produce aligned.apk for either package.
if (( $# > 1 )) || [[ ${1:-} != "" && ${1:-} != "--unsigned" ]]; then
  echo "Usage: bash build.sh [--unsigned]" >&2
  exit 2
fi
project=$(cd "$(dirname "$0")" && pwd)
: "${ANDROID_HOME:?Set ANDROID_HOME to your Android SDK directory}"
build_tools=${ZIK_BUILD_TOOLS:-$ANDROID_HOME/build-tools/35.0.0}
platform=${ZIK_ANDROID_JAR:-$ANDROID_HOME/platforms/android-35/android.jar}
manifest=$project/AndroidManifest.xml
case ${ZIK_STANDALONE:-0} in
  0) default_out=$project/build; apk_name=zik-2-control.apk ;;
  1) default_out=$project/build/standalone; apk_name=zik-2-control-clean.apk ;;
  *) echo "ZIK_STANDALONE must be 0 or 1" >&2; exit 2 ;;
esac
out=${ZIK_OUT:-$default_out}
mkdir -p "$out"
stage=$(mktemp -d "$out/compile.XXXXXXXX")
trap 'rm -rf -- "$stage"' EXIT
mkdir -p "$stage/classes" "$stage/dex"
if [[ ${ZIK_STANDALONE:-0} == 1 ]]; then
  python3 - "$manifest" "$stage/AndroidManifest.xml" <<'PYTHON'
import sys
from xml.etree import ElementTree

android = "http://schemas.android.com/apk/res/android"
ElementTree.register_namespace("android", android)
doc = ElementTree.parse(sys.argv[1])
root = doc.getroot()
base = root.attrib["package"]
root.set("package", base + ".clean")
app = root.find("application")
app.set(f"{{{android}}}label", "Zik 2 Control Clean")
for activity in app.findall("activity"):
    name = activity.attrib[f"{{{android}}}name"]
    if name.startswith("."):
        activity.set(f"{{{android}}}name", base + name)
doc.write(sys.argv[2], encoding="utf-8", xml_declaration=True)
PYTHON
  manifest=$stage/AndroidManifest.xml
fi
"$build_tools/aapt2" compile --dir "$project/res" -o "$stage/resources.zip"
"$build_tools/aapt2" link -A "$project/assets" --manifest "$manifest" -I "$platform" -o "$stage/resources.apk" "$stage/resources.zip"
mapfile -t java_sources < <(find "$project/src" -name '*.java' | sort)
java -m jdk.compiler/com.sun.tools.javac.Main -source 8 -target 8 -bootclasspath "$build_tools/core-lambda-stubs.jar:$platform" -d "$stage/classes" "${java_sources[@]}"
java -m jdk.jartool/sun.tools.jar.Main --create --file "$stage/classes.jar" -C "$stage/classes" .
java -cp "$build_tools/lib/d8.jar" com.android.tools.r8.D8 --min-api 31 --lib "$platform" --output "$stage/dex" "$stage/classes.jar"
python3 - "$stage" <<'PY'
from pathlib import Path
import sys, zipfile
base=Path(sys.argv[1]); dest=base/'unsigned.apk'; dest.write_bytes((base/'resources.apk').read_bytes())
with zipfile.ZipFile(dest,'a') as apk:
    apk.write(base/'dex'/'classes.dex','classes.dex',zipfile.ZIP_DEFLATED)
PY
"$build_tools/zipalign" -f 4 "$stage/unsigned.apk" "$out/aligned.apk"
if [[ ${1:-} == "--unsigned" ]]; then
  "$build_tools/zipalign" -c 4 "$out/aligned.apk"
  echo "Unsigned APK: $out/aligned.apk"
  exit 0
fi
: "${ZIK_KEYSTORE:?Supply a keystore you own to sign the APK}"
pass_arg=()
if [[ -n ${ZIK_PASSFILE:-} ]]; then pass_arg=(--ks-pass "file:$ZIK_PASSFILE"); fi
java -jar "$build_tools/lib/apksigner.jar" sign --ks "$ZIK_KEYSTORE" "${pass_arg[@]}" --out "$out/$apk_name" "$out/aligned.apk"
java -jar "$build_tools/lib/apksigner.jar" verify --verbose "$out/$apk_name"
"$build_tools/zipalign" -c 4 "$out/$apk_name"
