#!/usr/bin/env bash
# Desktop tests of the launcher's plain-Java helpers (no Android, no phone): compiled with the desktop JDK at the
# Android source level and run with java. Exit code: 0 when every test passes.
#   android/tests/run.sh
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
cd "$ROOT"
export JAVA_HOME="$(cygpath -u "${JAVA_HOME:-C:/Program Files/Microsoft/jdk-21.0.12.101-hotspot}" 2>/dev/null || echo "$JAVA_HOME")"
export PATH="$JAVA_HOME/bin:$PATH"
OUT=build-android-tests
rm -rf "$OUT"
mkdir -p "$OUT"
J=android/java/io/github/flipendo/spike
javac -Xlint:-options -source 8 -target 8 -d "$OUT" $J/Hp3Setup.java $J/UpdateRules.java $J/Ps1DiscConverter.java $J/Ps1DiscCheck.java $J/Ps1PadLayout.java $J/Ps1Setup.java $J/Ps2Setup.java $J/IniRepair.java $J/GamePacks.java $J/HdPack.java $J/SaveSets.java $J/GameFiles.java \
	android/tests/Hp3SetupTest.java android/tests/UpdateRulesTest.java android/tests/Ps1DiscConverterTest.java android/tests/Ps1DiscCheckTest.java android/tests/Ps1PadLayoutTest.java android/tests/Ps1SetupTest.java \
	android/tests/Ps2SetupTest.java android/tests/IniRepairTest.java android/tests/GamePacksTest.java android/tests/HdPackTest.java android/tests/SaveSetsTest.java android/tests/GameFilesTest.java
java -cp "$OUT" io.github.flipendo.spike.Hp3SetupTest
java -cp "$OUT" io.github.flipendo.spike.IniRepairTest
java -cp "$OUT" io.github.flipendo.spike.GamePacksTest
java -cp "$OUT" io.github.flipendo.spike.HdPackTest
java -cp "$OUT" io.github.flipendo.spike.SaveSetsTest
java -cp "$OUT" io.github.flipendo.spike.GameFilesTest
java -cp "$OUT" io.github.flipendo.spike.UpdateRulesTest
java -cp "$OUT" io.github.flipendo.spike.Ps1DiscConverterTest
java -cp "$OUT" io.github.flipendo.spike.Ps1DiscCheckTest
java -cp "$OUT" io.github.flipendo.spike.Ps1PadLayoutTest
java -cp "$OUT" io.github.flipendo.spike.Ps1SetupTest
java -cp "$OUT" io.github.flipendo.spike.Ps2SetupTest
