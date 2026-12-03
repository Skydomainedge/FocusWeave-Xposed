#!/bin/sh
# Plain JDK checks, no Gradle, no Android device modification. Run from project root.
set -eu
cd "$(dirname "$0")/.."

if [ -z "${PYTHON:-}" ]; then
    if command -v python3 >/dev/null 2>&1 && python3 -c "import sys" >/dev/null 2>&1; then
        PYTHON=python3
    elif command -v python >/dev/null 2>&1 && python -c "import sys" >/dev/null 2>&1; then
        PYTHON=python
    else
        echo 'Python 3 interpreter not found; set PYTHON=/path/to/python3' >&2
        exit 1
    fi
fi

case "$(uname -s 2>/dev/null || echo unknown)" in
    CYGWIN*|MINGW*|MSYS*) CP_SEP=';' ;;
    *) CP_SEP=':' ;;
esac

mkdir -p tests/out/inputs
if [ -z "${API_JAR:-}" ]; then
    API_JAR=tests/out/inputs/api-102.0.0-classes.jar
    "$PYTHON" - <<'PY'
import hashlib, pathlib, zipfile
p = pathlib.Path('vendor/maven/io/github/libxposed/api/102.0.0/api-102.0.0.aar')
assert hashlib.sha256(p.read_bytes()).hexdigest() == '423484a6e1807e7a423c4b88fcd8176d104318259d91791877fed88fe91479d0'
b = zipfile.ZipFile(p).read('classes.jar')
assert hashlib.sha256(b).hexdigest() == 'a515dd7a53cd7a47c05e101dff77d61acb3091a97b20a885b9ea3494412db985'
pathlib.Path('tests/out/inputs/api-102.0.0-classes.jar').write_bytes(b)
PY
fi

if [ -z "${ANDROID_JAR:-}" ]; then
    for sdk_root in "${ANDROID_HOME:-}" "${ANDROID_SDK_ROOT:-}" "$HOME/Android/Sdk" "$HOME/Library/Android/sdk" "/workspace/eta-android-toolchain-modern/sdk"; do
        if [ -n "$sdk_root" ] && [ -f "$sdk_root/platforms/android-37.0/android.jar" ]; then
            ANDROID_JAR="$sdk_root/platforms/android-37.0/android.jar"
            break
        fi
    done
fi
if [ -z "${ANDROID_JAR:-}" ] || [ ! -f "$ANDROID_JAR" ]; then
    echo 'Set ANDROID_JAR or ANDROID_HOME/ANDROID_SDK_ROOT containing platforms/android-37.0/android.jar' >&2
    exit 1
fi

JSON_JAR=tests/lib/android-json-0.0.20131108.vaadin1.jar
POLICY=app/src/main/java/io/github/skydomainedge/focusweave/policy
HOOK=app/src/main/java/io/github/skydomainedge/focusweave/hook
REL_TELEMETRY=app/src/release/java/io/github/skydomainedge/focusweave/hook/FocusTelemetry.java
DBG_TELEMETRY=app/src/debug/java/io/github/skydomainedge/focusweave/hook/FocusTelemetry.java

# Refresh only this test run's class outputs; never reuse stale classfiles.
rm -rf tests/out/production tests/out/debug-production tests/out/pure tests/out/codec tests/out/hooks tests/out/runtime tests/out/telemetry tests/out/ui
mkdir -p tests/out/production tests/out/debug-production tests/out/pure tests/out/codec tests/out/hooks tests/out/runtime tests/out/telemetry tests/out/ui

printf "Commands: javac -encoding UTF-8 -proc:none --release 17 (all compile stages)\n"
printf "ANDROID_JAR=%s\n" "$ANDROID_JAR"
java -version

printf '\n== Full production javac against API102 + Android37 (release & debug telemetry variants) ==\n'
# Classfile annotation dependencies are compile-only metadata, absent in the extracted API jar.
javac -encoding UTF-8 -proc:none --release 17 -Xlint:all,-classfile -cp "${API_JAR}${CP_SEP}${ANDROID_JAR}" -d tests/out/production "$POLICY"/*.java "$HOOK"/*.java "$REL_TELEMETRY"
javac -encoding UTF-8 -proc:none --release 17 -Xlint:all,-classfile -cp "${API_JAR}${CP_SEP}${ANDROID_JAR}" -d tests/out/debug-production "$POLICY"/*.java "$HOOK"/*.java "$DBG_TELEMETRY"
printf 'PASS production javac (release no-op & debug telemetry backend sources)\n'

printf '\n== Pure JDK engine ==\n'
javac -encoding UTF-8 -proc:none --release 17 -Xlint:all -d tests/out/pure "$POLICY/PolicySnapshot.java" "$POLICY/FocusPolicy.java" "$POLICY/JsonSyntax.java" tests/PolicyTest.java
java -cp tests/out/pure io.github.skydomainedge.focusweave.policy.PolicyTest

printf '\n== Strict wire codec (Android-derived test org.json jar) ==\n'
"$PYTHON" - <<'PY'
import hashlib, pathlib
p = pathlib.Path('tests/lib/android-json-0.0.20131108.vaadin1.jar')
assert hashlib.sha256(p.read_bytes()).hexdigest() == 'dfb7bae2f404cfe0b72b4d23944698cb716b7665171812a0a4d0f5926c0fac79'
print('tests/lib/android-json-0.0.20131108.vaadin1.jar: OK')
PY
javac -encoding UTF-8 -proc:none --release 17 -Xlint:all -cp "$JSON_JAR" -d tests/out/codec "$POLICY"/*.java tests/CodecTest.java
java -cp "tests/out/codec${CP_SEP}${JSON_JAR}" io.github.skydomainedge.focusweave.policy.CodecTest

printf '\n== Simulated hook chain and installation rollback ==\n'
# Test double replaces ONLY PolicyRuntime; production PolicyRuntime is tested directly in the next stage.
javac -encoding UTF-8 -proc:none --release 17 -Xlint:all,-classfile -cp "${API_JAR}${CP_SEP}${ANDROID_JAR}" -d tests/out/hooks $(find tests/fixtures -name '*.java') "$POLICY/PolicySnapshot.java" "$POLICY/FocusPolicy.java" "$HOOK/FocusAccess.java" "$HOOK/FocusModule.java" "$HOOK/FinalDiagnostics.java" "$REL_TELEMETRY" tests/HookFlowTest.java tests/DiagnosticsTest.java
java -cp "tests/out/hooks${CP_SEP}${API_JAR}${CP_SEP}${ANDROID_JAR}" io.github.skydomainedge.focusweave.hook.HookFlowTest
java -cp "tests/out/hooks${CP_SEP}${API_JAR}${CP_SEP}${ANDROID_JAR}" io.github.skydomainedge.focusweave.hook.DiagnosticsTest

printf '\n== Production PolicyRuntime state machine ==\n'
# Place test org.json ahead of android.jar so production ConfigCodec runs real JSON parsing on JVM.
javac -encoding UTF-8 -proc:none --release 17 -Xlint:all,-classfile -cp "${JSON_JAR}${CP_SEP}${ANDROID_JAR}" -d tests/out/runtime "$POLICY"/*.java "$HOOK/FinalDiagnostics.java" "$HOOK/PolicyRuntime.java" "$REL_TELEMETRY" tests/PolicyRuntimeTest.java
java -cp "tests/out/runtime${CP_SEP}${JSON_JAR}${CP_SEP}${ANDROID_JAR}" io.github.skydomainedge.focusweave.hook.PolicyRuntimeTest

printf '\n== Debug P0 telemetry JSONL encoder & bounded non-blocking queue ==\n'
javac -encoding UTF-8 -proc:none --release 17 -Xlint:all,-classfile -cp "${JSON_JAR}${CP_SEP}${ANDROID_JAR}" -d tests/out/telemetry "$POLICY/PolicySnapshot.java" "$POLICY/FocusPolicy.java" "$DBG_TELEMETRY" tests/FocusTelemetryTest.java
java -cp "tests/out/telemetry${CP_SEP}${JSON_JAR}${CP_SEP}${ANDROID_JAR}" io.github.skydomainedge.focusweave.hook.FocusTelemetryTest

printf '\n== UI source-selection and route-motion transitions ==\n'
javac -encoding UTF-8 -proc:none --release 17 -Xlint:all -d tests/out/ui app/src/main/java/io/github/skydomainedge/focusweave/ui/SourceSelection.java app/src/main/java/io/github/skydomainedge/focusweave/ui/RouteMotion.java tests/SourceSelectionTest.java tests/RouteMotionTest.java
java -cp tests/out/ui io.github.skydomainedge.focusweave.ui.SourceSelectionTest
java -cp tests/out/ui io.github.skydomainedge.focusweave.ui.RouteMotionTest

printf '\n== Offline AOSP release source checks ==\n'
"$PYTHON" tests/verify-aosp.py
printf '\nALL CHECKS PASSED. No Gradle/APK build, install, device hooks, or system changes performed.\n'
