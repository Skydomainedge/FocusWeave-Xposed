#!/bin/sh
# Plain JDK checks, no Gradle, no Android device modification. Run from project root.
set -eu
cd "$(dirname "$0")/.."
mkdir -p tests/out/inputs
if [ -z "${API_JAR:-}" ]; then
    API_JAR=tests/out/inputs/api-102.0.0-classes.jar
    python3 - <<'PY'
import hashlib, pathlib, zipfile
p = pathlib.Path('vendor/maven/io/github/libxposed/api/102.0.0/api-102.0.0.aar')
assert hashlib.sha256(p.read_bytes()).hexdigest() == '423484a6e1807e7a423c4b88fcd8176d104318259d91791877fed88fe91479d0'
b = zipfile.ZipFile(p).read('classes.jar')
assert hashlib.sha256(b).hexdigest() == 'a515dd7a53cd7a47c05e101dff77d61acb3091a97b20a885b9ea3494412db985'
pathlib.Path('tests/out/inputs/api-102.0.0-classes.jar').write_bytes(b)
PY
fi
ANDROID_JAR=${ANDROID_JAR:-${ANDROID_HOME:-/workspace/eta-android-toolchain-modern/sdk}/platforms/android-37.0/android.jar}
[ -f "$ANDROID_JAR" ] || { echo 'Set ANDROID_JAR to an installed Android37 android.jar' >&2; exit 1; }
JSON_JAR=tests/lib/android-json-0.0.20131108.vaadin1.jar
POLICY=app/src/main/java/io/github/focusweave/policy
HOOK=app/src/main/java/io/github/focusweave/hook
# Refresh only this test run's class outputs; never reuse stale classfiles.
rm -rf tests/out/production tests/out/pure tests/out/codec tests/out/hooks
mkdir -p tests/out/production tests/out/pure tests/out/codec tests/out/hooks
printf "Commands: javac -proc:none --release 17 (all compile stages)\n"
java -version
printf '\n== Full production javac against API102 + Android37 ==\n'
# Classfile annotation dependencies are compile-only metadata, absent in the extracted API jar.
javac -proc:none --release 17 -Xlint:all,-classfile -cp "$API_JAR:$ANDROID_JAR" -d tests/out/production "$POLICY"/*.java "$HOOK"/*.java
printf 'PASS production javac (all backend sources)\n'
printf '\n== Pure JDK engine ==\n'
javac -proc:none --release 17 -Xlint:all -d tests/out/pure "$POLICY/PolicySnapshot.java" "$POLICY/FocusPolicy.java" "$POLICY/JsonSyntax.java" tests/PolicyTest.java
java -cp tests/out/pure io.github.focusweave.policy.PolicyTest
printf '\n== Strict wire codec (Android-derived test org.json jar) ==\n'
printf '%s  %s\n' dfb7bae2f404cfe0b72b4d23944698cb716b7665171812a0a4d0f5926c0fac79 "$JSON_JAR" | sha256sum -c -
javac -proc:none --release 17 -Xlint:all -cp "$JSON_JAR" -d tests/out/codec "$POLICY"/*.java tests/CodecTest.java
java -cp "tests/out/codec:$JSON_JAR" io.github.focusweave.policy.CodecTest
printf '\n== Simulated hook chain and installation rollback ==\n'
# Test double replaces ONLY PolicyRuntime; production PolicyRuntime compiled above, not executed here.
javac -proc:none --release 17 -Xlint:all,-classfile -cp "$API_JAR:$ANDROID_JAR" -d tests/out/hooks $(find tests/fixtures -name '*.java') "$POLICY/PolicySnapshot.java" "$POLICY/FocusPolicy.java" "$HOOK/FocusAccess.java" "$HOOK/FocusModule.java" "$HOOK/FinalDiagnostics.java" tests/HookFlowTest.java tests/DiagnosticsTest.java
java -cp "tests/out/hooks:$API_JAR:$ANDROID_JAR" io.github.focusweave.hook.HookFlowTest
java -cp "tests/out/hooks:$API_JAR:$ANDROID_JAR" io.github.focusweave.hook.DiagnosticsTest
printf '\n== UI source-selection transition ==\n'
mkdir -p tests/out/ui
javac -proc:none --release 17 -Xlint:all -d tests/out/ui app/src/main/java/io/github/focusweave/ui/SourceSelection.java app/src/main/java/io/github/focusweave/ui/RouteMotion.java tests/SourceSelectionTest.java tests/RouteMotionTest.java
java -cp tests/out/ui io.github.focusweave.ui.SourceSelectionTest
java -cp tests/out/ui io.github.focusweave.ui.RouteMotionTest
printf '\n== Offline AOSP release source checks ==\n'
python3 tests/verify-aosp.py
printf '\nALL CHECKS PASSED. No Gradle/APK build, install, device hooks, or system changes performed.\n'
