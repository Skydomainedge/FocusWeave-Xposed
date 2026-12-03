# FocusWeave Development, Build & Release Guide

[简体中文](../zh/DEVELOPMENT.md) · **English**

> This guide is written for contributors and maintainers, covering pinned toolchain versions, local builds, the four-stage automated verification suite, static APK verification, and the GitHub Actions CI/CD cloud-signing release pipeline.

---

## 1. Pinned Toolchain & Dependency Baseline

Exact versions are locked in [`build.gradle`](../../build.gradle), [`app/build.gradle`](../../app/build.gradle), [`gradle/wrapper/gradle-wrapper.properties`](../../gradle/wrapper/gradle-wrapper.properties), and [`settings.gradle`](../../settings.gradle):

| Tool / Dependency | Pinned Version | Notes |
| --- | --- | --- |
| JDK / Bytecode Target | `21` / `Java 17` | JDK 21 recommended on host; Java & Kotlin both target JVM 17 bytecode |
| Gradle Wrapper | `9.5.0` | `gradle.properties` sets `-Xmx2048m`, `workers.max=2` |
| Android Gradle Plugin | `9.3.1` | `android.builtInKotlin=false`, `android.newDsl=false` |
| Kotlin / Compose Compiler | `2.4.21` | Aligned across `kotlin-stdlib`, `kotlin-android`, `plugin.compose` |
| Android SDK / Build Tools | `compileSdk 37` (`android-37.0`) / `37.0.0` | `minSdk 32`, `targetSdk 37`; `sdkmanager` package IDs are `platforms;android-37.0` and `build-tools;37.0.0` |
| Compose UI / Foundation | `1.12.0` | Paired with `activity-compose 1.10.1`, `core-ktx 1.16.0` |
| Compose Material 3 | `1.5.0` | Uses public `MaterialExpressiveTheme` and `motionScheme` |
| `io.github.libxposed` | `102.0.0` | `api` is `compileOnly`; `service` and `interface` are vendored under `vendor/maven/` |

- **Vendored libxposed artifacts**: `vendor/maven/` stores `api`, `service`, and `interface` `102.0.0` AARs and POM metadata with checksums documented in [THIRD_PARTY_NOTICES.md](../../THIRD_PARTY_NOTICES.md). Remaining AndroidX / Kotlin dependencies resolve from `google()` and `mavenCentral()`.
- **Cross-platform line endings**: [`.gitattributes`](../../.gitattributes) enforces LF for all repository text files (with CRLF restricted to `*.bat`), ensuring consistent clones across Windows, Linux, and macOS.

---

## 2. Local Builds & Outputs

Ensure JDK 21, Android SDK `platforms;android-37.0`, and `build-tools;37.0.0` are installed locally (via `ANDROID_HOME`, `ANDROID_SDK_ROOT`, or `local.properties`):

```sh
# 1. Build unsigned standalone ABI Release APKs + Debug Lint
./gradlew :app:assembleRelease :app:lintDebug

# 2. Build Debug APKs
./gradlew :app:assembleDebug
```

On Windows PowerShell, substitute `.\gradlew.bat` for `./gradlew`.

### Environment-Driven Conditional Release Signing

[`app/build.gradle`](../../app/build.gradle) mounts `signingConfigs.release` conditionally from environment variables:
- **When unset**: falls back seamlessly to unsigned release builds (zero barrier for external contributors).
- **When all 4 variables are provided**: signs both standalone ABI release APKs (`app-arm64-v8a-release.apk` and `app-armeabi-v7a-release.apk`):
  - `SIGNING_KEYSTORE_PATH`
  - `SIGNING_STORE_PASSWORD`
  - `SIGNING_KEY_ALIAS`
  - `SIGNING_KEY_PASSWORD`
- **Fail-fast protection**: setting only a subset of the 4 variables—or pointing to a nonexistent keystore file—aborts the Gradle build immediately so misconfiguration never silently emits unsigned APKs.
- No signing keys or keystores ever enter the repository (`*.jks` / `*.keystore` / `.signing/` / `*.pem` / `*.key` are ignored in [`.gitignore`](../../.gitignore)).

### Standalone ABI Splits

`app/build.gradle` configures `splits.abi` (`include 'arm64-v8a', 'armeabi-v7a'`, `universalApk false`):
- `:app:assembleRelease` produces two independent APKs under `app/build/outputs/apk/release/`, each bundling only its architecture's `libandroidx.graphics.path.so`.
- Users install **one** matching APK—these are standalone builds, not multi-APK Split bundles.

---

## 3. Four-Stage Automated Test & Static Verification Suite

Verification is split into four explicit layers—**each proves only its own boundary and never substitutes for another**—all wired into [`.github/workflows/ci.yml`](../../.github/workflows/ci.yml):

### 3.1 Static Contracts, Offline AOSP Assertions, P0 Tool Tests & Doc Links

```sh
python3 -E tests/verify-aosp.py
python3 -E tests/verify-ui.py
python3 -E tests/test_p0_tools.py
python3 -E tools/verify_docs.py
```

- [`tests/verify-aosp.py`](../../tests/verify-aosp.py): offline structural assertions against AOSP API 32–36 release snapshots in `tests/aosp/`.
- [`tests/verify-ui.py`](../../tests/verify-ui.py): verifies Modern Xposed API 102 metadata (`scope.list=system`, `ExceptionMode.PASSTHROUGH`, zero `requestAudioFocus` hooks, zero probe residue, single `QUERY_ALL_PACKAGES` permission), Release no-op telemetry isolation, route/state ownership, exit isolation, motion & grouped shapes, adaptive icons, and 100% bilingual string/placeholder parity across `src/main` and `src/debug`.
- [`tests/test_p0_tools.py`](../../tests/test_p0_tools.py): verifies host-side [`tools/collect_p0_log.py`](../../tools/collect_p0_log.py) scrubbing/filtering and [`tools/analyze_p0_session.py`](../../tools/analyze_p0_session.py) stream integrity, safety-gate oracle checks, and `P0-01`–`P0-10` grading.
- [`tools/verify_docs.py`](../../tools/verify_docs.py): verifies strict `docs/zh/` ↔ `docs/en/` separation & 1:1 filename parity, forbids stray Markdown files directly under `docs/`, and validates every relative link across active documentation.

### 3.2 Pure JDK Backend, Codec, Hook, Telemetry & UI-Logic Tests

```sh
# Linux / macOS / Git Bash (auto-detects platforms/android-37.0/android.jar via ANDROID_HOME / ANDROID_SDK_ROOT)
sh tests/run-tests.sh
```

Override SDK detection if needed via `ANDROID_JAR=/path/to/android-37.0/android.jar sh tests/run-tests.sh`. `tests/run-tests.sh` runs:
1. **Dual-variant backend `javac`**: compiles all `policy/*.java` and `hook/*.java` with `javac -encoding UTF-8 -proc:none --release 17 -Xlint:all,-classfile` against both `src/release` no-op stubs and `src/debug` telemetry;
2. **`PolicyTest`**: pure JDK (no `android.jar`, no `org.json`) covering safety gates, gain 1–4, `polite`, `sources`, single-rule isolation, immutable snapshots, and `JsonSyntax`;
3. **`CodecTest`**: strict Schema 1 codec + 2000 malformed JSON fuzz cases using checksum-pinned `tests/lib/android-json-0.0.20131108.vaadin1.jar`;
4. **`HookFlowTest` & `DiagnosticsTest`**: dual-hook flow, install rollback, permanent `disarm` on read/write failures, single exception propagation, and 60s diagnostic throttling;
5. **`PolicyRuntimeTest`**: executes the **real production `PolicyRuntime`** state machine with deterministic fake clock/scheduler/bridge covering boot readiness + `1s→16s` exponential backoff, `RECEIVER` NPE preserving `preferences`, zero-flicker 30s periodic atomic swap, instant broadcast/pref invalidation, generation races, 60s expiry/clock rollback, and `RULE_ISOLATED` diagnostics;
6. **`FocusTelemetryTest`**: directly tests `app/src/debug/.../FocusTelemetry.java` 7-event JSONL encoding, escaping, monotonic `seq`, non-blocking bounded queue drops (`dropped`), and privacy boundaries;
7. **`SourceSelectionTest` & `RouteMotionTest`**: pure Java tests for source-selection broadening & shared-UID guards plus route topology and RTL directional signs;
8. **`tests/verify-aosp.py`**: re-verifies offline AOSP source contracts.

### 3.3 Gradle Client Kotlin/JUnit Tests, Builds & Lint

```sh
./gradlew :app:testDebugUnitTest :app:assembleDebug :app:assembleRelease :app:lintDebug
```

- `:app:testDebugUnitTest` runs pure JVM JUnit tests using the vendored `android-json` JAR (zero Robolectric overhead): `ModelsTest` (round-trip encoding, all 6 `SnapshotError`s, `BlockReason` precedence, `Rule.customized`), `FocusRepositoryRulesTest` (error mapping, `updateRule` validation, O(N) scan grouping, uninstall/UID cleanup, scope classification), `ClientBoundaryTest` (`AppIconCache` eviction/LRU, 48-entry `AppMemoriesSaver` LRU), and `DebugClientLogTest` (Debug client ring buffer and scrubbed snapshot JSON).

### 3.4 Static APK / DEX Verification & 16 KB Alignment

Run static bytecode, permission, metadata, and 16 KB page-alignment checks on Release APKs (strict zero-telemetry default) and Debug builds (`--allow-debug-telemetry`), **keeping Python assertions enabled (never pass `-O`)**:

```sh
# Release APKs: strict default mode — zero tolerance for Debug telemetry classes or strings
python3 tools/verify_apk.py path/to/FocusWeave-arm64-v8a.apk path/to/FocusWeave-armeabi-v7a.apk
"$ANDROID_HOME/build-tools/37.0.0/zipalign" -c -P 16 -v 4 path/to/FocusWeave-arm64-v8a.apk
"$ANDROID_HOME/build-tools/37.0.0/zipalign" -c -P 16 -v 4 path/to/FocusWeave-armeabi-v7a.apk

# Debug P0 build (CI & local device regression only; never used in release.yml)
python3 tools/verify_apk.py --allow-debug-telemetry app/build/outputs/apk/debug/app-arm64-v8a-debug.apk app/build/outputs/apk/debug/app-armeabi-v7a-debug.apk
```

[`tools/verify_apk.py`](../../tools/verify_apk.py) verifies unique ZIP entries, path-traversal safety, ZIP CRC integrity, binary `AndroidManifest.xml` permission freeze (`QUERY_ALL_PACKAGES` only), `META-INF/xposed/{java_init.list,scope.list,module.prop}`, absence of `assets/xposed_init`, all `classes*.dex` (confirming `FocusModule extends XposedModule` with a public no-arg constructor, zero `libxposed/api` or `de/robv/android/xposed` classes, zero historical probe leaks, strict zero `FocusTelemetry`/`ui/debug`/`FocusWeaveP0`/`FW_P0_V1` in Release), and native library whitelist (`libandroidx.graphics.path.so` only).

> For full Debug P0 on-device collection and oracle analysis workflows (`tools/collect_p0_log.py`, `tools/analyze_p0_session.py`), see **[DEBUG_TELEMETRY.md](DEBUG_TELEMETRY.md)**.

---

## 4. GitHub Actions CI/CD & Cloud-Signing Release Pipeline

Local ARM64 chroot builds and temporary binary transport branches have been retired in favor of two GitHub Actions workflows:

- **Continuous Integration ([`.github/workflows/ci.yml`](../../.github/workflows/ci.yml))**: Triggers on pushes to `master`, pull requests, and `workflow_dispatch`; installs `platforms;android-37.0` and `build-tools;37.0.0`, executes all four verification stages, and uploads APK & Lint artifacts.
- **Cloud-Signed Releases ([`.github/workflows/release.yml`](../../.github/workflows/release.yml))**: Triggers on version tags (`v*.*.*`) or manual `workflow_dispatch` (supports unsigned dry-runs when `publish=false`).

### 4.1 Repository Secrets Specification

Configure these Secrets under **Settings → Secrets and variables → Actions** (signing keys must never be committed or printed to logs):

| Secret Name | Required | Purpose |
| --- | --- | --- |
| `SIGNING_KEYSTORE_BASE64` | Required to publish | Base64-encoded release keystore (`.jks` / `.p12`), decoded ephemerally into `$RUNNER_TEMP` (`chmod 600`) for `:app:assembleRelease` and wiped immediately via `shred -u` + `if: always()` |
| `SIGNING_STORE_PASSWORD` | Required to publish | Keystore password |
| `SIGNING_KEY_ALIAS` | Required to publish | Signing key alias |
| `SIGNING_KEY_PASSWORD` | Required to publish | Signing key password |
| `SIGNING_CERT_SHA256` | Optional (strongly recommended) | 64-hex-char release certificate SHA-256 fingerprint (colons/spaces allowed); when configured, strictly verified against `apksigner verify --print-certs` to protect upgrade signature continuity |

### 4.2 Dry-Run & Formal Release Flow

1. **Keyless dry-run (`workflow_dispatch`, `publish=false`)**: Runs all verification gates, unsigned release assembly, `verify_apk.py`, and 16 KB `zipalign` checks and uploads test artifacts without creating a GitHub Release—works even before Secrets are configured.
2. **Formal release**:
   - Bump `versionCode` / `versionName` in [`app/build.gradle`](../../app/build.gradle), update [`CHANGELOG.md`](../../CHANGELOG.md), and optionally add `docs/releases/v<version>.md`;
   - Push a source tag matching `versionName` (e.g., `git tag -s v2.1.0 && git push origin v2.1.0`);
   - `release.yml` verifies tag format, `versionName` match, and non-existence of an existing release → runs all verification gates (static contracts, pure JDK tests, `:app:testDebugUnitTest`, `:app:lintDebug`) → ephemerally decodes the keystore and builds signed dual-ABI Release APKs → wipes the keystore → runs strict `verify_apk.py`, `zipalign -c -P 16 -v 4`, and `apksigner verify --verbose --print-certs` (plus optional fingerprint lock) → generates `build-receipt.json` and `SHA256SUMS` → creates a draft release, uploads verified assets, and publishes.

---

## 5. Contribution Conventions

- **Respect layer boundaries**: Split UI, audio-focus policy, and permission/build changes into small, focused PRs.
- **Do not expand non-goals**: Never add permissions, never hook `requestAudioFocus`, never touch mounts/PCM/volume/DSP layers, and never allow diagnostic code to leak into Release builds.
- **Report verification layers honestly**: State source/JDK tests, static APK verification, and physical-device test results separately (including ROM, API, and package names) without conflating one layer for another.
