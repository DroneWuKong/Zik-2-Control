#!/usr/bin/env bash
set -euo pipefail
project=$(cd "$(dirname "$0")" && pwd)
out=$(mktemp -d)
trap 'rm -rf "$out"' EXIT
pkg=dev/jeremiah/zik2
java -m jdk.compiler/com.sun.tools.javac.Main -source 8 -target 8 -Xlint:-options -d "$out" \
  "$project/src/$pkg/PresetRecall.java" \
  "$project/src/$pkg/OnboardPreset.java" \
  "$project/src/$pkg/ThumbWheel.java" "$project/src/$pkg/Headset.java" "$project/src/$pkg/DemoLink.java" "$project/src/$pkg/NoiseShortcuts.java" \
  "$project/src/$pkg/SmartRules.java" "$project/src/$pkg/Soundstage.java" "$project/src/$pkg/HeadsetInspector.java" "$project/src/$pkg/HeadsetReadout.java" "$project/src/$pkg/FirmwareInfo.java" "$project/src/$pkg/ZikProtocol.java" "$project/src/$pkg/Parametric.java" "$project"/test/"$pkg"/*.java
for test_source in "$project/test/$pkg"/*Test.java; do
  suite=$(basename "$test_source" .java)
  java -cp "$out" "dev.jeremiah.zik2.$suite"
done
