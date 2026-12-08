#!/usr/bin/env bash
set -euo pipefail
project=$(cd "$(dirname "$0")" && pwd)
out=$(mktemp -d)
trap 'rm -rf "$out"' EXIT
pkg=dev/jeremiah/zik2
java -m jdk.compiler/com.sun.tools.javac.Main -source 8 -target 8 -Xlint:-options -d "$out" \
  "$project/src/$pkg/SmartRules.java" "$project/src/$pkg/Soundstage.java" "$project/src/$pkg/ThumbWheel.java" "$project/src/$pkg/Headset.java" "$project/src/$pkg/DemoLink.java" "$project/src/$pkg/NoiseShortcuts.java" \
  "$project/src/$pkg/HeadsetInspector.java" "$project/src/$pkg/ZikProtocol.java" "$project/src/$pkg/Parametric.java" "$project"/test/"$pkg"/*.java
for suite in ProtocolTest HeadsetTest ParametricTest ThumbWheelTest PresetBypassTest SmartRulesTest DeviceToolsTest SoundstageStageTest; do
  java -cp "$out" "dev.jeremiah.zik2.$suite"
done
