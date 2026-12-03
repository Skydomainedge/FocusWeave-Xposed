# FocusWeave Debug-Only P0 On-Device Telemetry & Analysis Guide

[简体中文](../zh/DEBUG_TELEMETRY.md) · **English**

> This is the operational guide for standardized P0 physical-device regression collection and automated oracle verification using FocusWeave's **Debug** variant.  
> **Non-negotiable invariant**: Telemetry is **strictly isolated at compile time inside `app/src/debug/`**. **Release APKs contain 0 telemetry classes, 0 probe strings, and 0 extra hot-path instructions**, enforced by [`tools/verify_apk.py`](../../tools/verify_apk.py) in strict default mode.

---

## 1. Architecture & Five Hard Safety Lines

### Compile-Time Variant Isolation (`src/debug` vs. `src/release`)

| Component | `app/src/release/` (Production Release) | `app/src/debug/` (P0 Device Telemetry) |
| --- | --- | --- |
| Backend telemetry `FocusTelemetry.java` | `static final boolean ENABLED = false;` + empty no-op static methods; `javac` constant folding + R8 pruning leave **zero classes and zero strings in Release DEX** | `static final boolean ENABLED = true;` + bounded non-blocking `ArrayBlockingQueue` (capacity `512`) + lowest-priority daemon thread `FocusWeave-p0log` emitting `FW_P0_V1` JSONL to `Log.d("FocusWeaveP0", ...)` |
| Client read-only panel `DebugTelemetryBridge.kt` | `const val DEBUG_TELEMETRY_UI_ENABLED = false` + empty stub; zero Debug UI classes/resources in Release DEX | Adds a default-collapsed "P0 device diagnostics (Debug only)" read-only card at the bottom of Overview showing a client-side event ring buffer with one-tap clipboard copy |
| Manifest permissions | `android.permission.QUERY_ALL_PACKAGES` only | `android.permission.QUERY_ALL_PACKAGES` only (**zero added permissions**—no `READ_LOGS`, network, or storage) |

### Five Hard Red Lines

1. **Zero Release leakage**: [`app/proguard-rules.pro`](../../app/proguard-rules.pro) explicitly excludes `FocusTelemetry` from keep rules; [`tools/verify_apk.py`](../../tools/verify_apk.py) rejects any `FocusTelemetry`, `ui/debug/`, `FocusWeaveP0`, `FW_P0_V1`, or `FocusWeave-p0log` residue in strict default mode; [`release.yml`](../../.github/workflows/release.yml) builds and verifies clean Release APKs exclusively.
2. **Passive read-only observation (Zero Behavioral Drift)**: Telemetry observes existing inputs and outputs without altering `FocusPolicy.evaluate()`, `FocusModule` return values, `mFocusLossWasNotified` writes, `ExceptionMode.PASSTHROUGH`, or exception propagation.
3. **Zero hot-path blocking**: Audio-focus threads perform only non-blocking in-memory `ArrayBlockingQueue.offer()`. When full, events are dropped immediately and `dropped` increments—never blocking, never throwing, and never doing I/O or `Log` under the audio focus lock.
4. **Minimal privacy allowlist**: Records only package names, UIDs, numeric audio attribute enums (`usage` / `contentType` / `flags` / `gain`), policy `revision`, and decision enums. **Never records** track titles, media metadata, URLs, `clientId`, exception message text, notification content, accounts, tokens, or private keys.
5. **Transparent sandbox boundary**: `system_server` and the client app remain sandbox-isolated. The 7 system-side hook events are collected from `logcat` (tag `FocusWeaveP0`) over host `adb`; the Debug app panel displays only app-owned device/snapshot/sync state and helper commands—never invoking `ProcessBuilder`, `Runtime.getRuntime`, or `ACTION_SEND`.

---

## 2. Structured Event Schema (`FW_P0_V1`)

Each `logcat` entry under tag `FocusWeaveP0` (Debug level) emits a single JSON line prefixed with `FW_P0_V1 {...}`.

### Common Envelope Fields

| Field | Type | Description |
| --- | --- | --- |
| `v` | `int` | Fixed `1` |
| `seq` | `long` | Monotonic sequence number assigned by the single consumer thread (detects `logcat` drops; resets to `1` across device reboot) |
| `monoMs` | `long` | `SystemClock.elapsedRealtime()` monotonic timestamp (ms) |
| `sdk` | `int` | `Build.VERSION.SDK_INT` |
| `event` | `string` | One of the 7 allowlisted event types |
| `dropped` | `long` | Cumulative count of events dropped due to a full queue (should stay `0` normally) |

### Seven Allowlisted Event Types

| `event` | Trigger Point | Key Fields | Target P0 Scenarios |
| --- | --- | --- | --- |
| `HOOK_INSTALL` | `FocusModule.onSystemServerStarting` | `ok`, `profile`, `stage`, `errClass`, `rootCause` | P0-01 (API 32–37 contract & rollback) |
| `BOOT_READINESS` | `PolicyRuntime.reload` | `ready`, `retryIdx`, `delayMs`, `prefsKept`, `stage`, `errClass` | P0-01 (cold-boot readiness & `1s→16s` backoff) |
| `POLICY_REFRESH` | `PolicyRuntime.reload` completion | `trigger` (`INVALIDATE`/`PERIODIC`/`BOOT_RETRY`), `status`, `rev`, `enabled`, `exp37`, `identities`, `activeRules`, `skippedRules`, `durationMs`, `liveKept` | P0-02, P0-03 |
| `RULE_ISOLATED` | `PolicyRuntime.reload` | `rev`, `activeRules`, `skippedRules` | P0-03 (single-rule isolation) |
| `FOCUS_EVAL` | `FocusModule.fromGain` | `rev`, `sdkAllowed`, `incomingGain`, `forceDuck`, `externalPolicy`, `loser{pkg,uid,usage,ct,gain,flags,aFlags,loss,limbo}`, `winner{pkg,uid,usage,ct,gain,flags,aFlags}`, `action`, `reason`, `outcome` (`KEEP_FALSE`/`CALLBACK_TICKET`/`PROCEED`) | P0-04 – P0-09 |
| `CALLBACK_INNER` | `FocusModule.frameworkLoss` | `ticketMatched`, `focusLoss`, `forceDuck`, `loserLoss`, `external`, `outcome` (`BYPASS_DUCK_FALSE`/`PROCEED`) | P0-06 (`APP_CALLBACK` pairing & isolation) |
| `DISARM` | `FocusModule.disarm` | `stage`, `errClass`, `rootCause` | Permanent fail-open passthrough on runtime error |

---

## 3. On-Device Collection & Automated Oracle Analysis Workflow

### 3.1 Obtain the Debug P0 APK

- **Option A (recommended)**: Download `app-arm64-v8a-debug.apk` (or `app-armeabi-v7a-debug.apk`) from the `focusweave-ci-apks-<run>` artifact of the latest green GitHub Actions `CI` run.
- **Option B (local build)**:
  ```sh
  ./gradlew :app:assembleDebug
  python3 tools/verify_apk.py --allow-debug-telemetry app/build/outputs/apk/debug/app-arm64-v8a-debug.apk
  ```
- Install on the test device and check only `system` scope in LSPosed (note: Debug builds use a different signature than Release builds—back up/uninstall the mismatched build first, and always switch back to a clean Release build after testing).

### 3.2 Host-Side Collection (`tools/collect_p0_log.py`)

Zero third-party dependencies (Python 3 standard library only), works identically across Windows, Linux, and macOS:

```sh
# 1. Cold boot (P0-01 — do NOT pass --clear-logcat; run as soon as ADB comes online after reboot)
python3 tools/collect_p0_log.py --scenario P0-01 --duration 60

# 2. Zero-flicker 30s periodic refresh (P0-02 — run >= 75s to cover at least 2 PERIODIC ticks)
python3 tools/collect_p0_log.py --scenario P0-02 --clear-logcat --duration 80

# 3. Interactive scenarios (P0-03 – P0-09 — press Ctrl+C when finished)
python3 tools/collect_p0_log.py --scenario P0-06 --clear-logcat

# 4. DSP 4-state comparison (P0-10)
python3 tools/collect_p0_log.py --scenario P0-10 --label dsp-coexist --clear-logcat
```

Artifacts are saved under `p0-artifacts/<timestamp>-<device>-<scenario>/` (git-ignored in [`.gitignore`](../../.gitignore); never commit device logs), containing:
- `env.json`: scrubbed device fingerprint plus FocusWeave version, debuggable flag, and granted/declared permissions;
- `events.jsonl`: structured `FW_P0_V1` event stream (with built-in secret/token pattern rejection);
- `audio_focus_before.txt` / `audio_focus_after.txt`: AudioFocus stack and policy slices extracted from `dumpsys audio` (stripping unrelated notification/media metadata and redacting Bluetooth MACs);
- `raw_focusweave.log`: standard `FocusWeave` tag install/error lines.

> [!TIP]
> On the test device, you can also expand **P0 device diagnostics (Debug only)** at the bottom of Overview in the Debug app to copy the client-side state snapshot (`p0-client-snapshot/v1`) or ready-to-run `adb` commands.

### 3.3 Automated Oracle Verification & Report Generation (`tools/analyze_p0_session.py`)

```sh
# Generate <session_dir>/p0-regression-report.md automatically
python3 tools/analyze_p0_session.py p0-artifacts/<session_dir>

# Strict gate mode (exits non-zero on any lost seq, dropped>0, DISARM, oracle violation, or FAIL scenario)
python3 tools/analyze_p0_session.py p0-artifacts/<session_dir> --strict --json-out summary.json
```

The analyzer runs three verification layers automatically:
1. **Stream integrity**: `malformedLines == 0`, `maxDropped == 0`, contiguous `seq` (recognizing reboot resets to `1`), and `DISARM == 0`;
2. **Safety-gate oracle**: Re-evaluates every `FOCUS_EVAL` and `CALLBACK_INNER` event—flagging any improper override on `forceDuck`, `externalPolicy`, `gain == 4`, same UID, cross-user, speech, non-media usage, or unpaired `CALLBACK_INNER` as a **Critical Oracle Violation**;
3. **`P0-01`–`P0-10` grading**: Generates a structured Markdown report aligned with [COMPATIBILITY.md](COMPATIBILITY.md) for maintainer or AI Agent review.

---

## 4. `P0-01` – `P0-10` Regression Scenario Matrix

| Scenario ID | Objective | Key Actions | Expected Automated Invariants |
| --- | --- | --- | --- |
| **P0-01** | Cold boot & `RECEIVER` backoff | Enable master switch & rules, reboot device, collect immediately | `HOOK_INSTALL.ok=true`; if services not yet ready, `prefsKept=true`, backoff delays in `{1,2,4,8,16}s`, fast recovery to `POLICY_REFRESH.status=READY` |
| **P0-02** | Zero-flicker 30s periodic refresh | Play media for 75s+ while interleaving focus competition | `>= 2` `trigger=PERIODIC` `POLICY_REFRESH` events with `status=READY`, `liveKept=true`, zero `DISABLED_EMPTY` glitches |
| **P0-03** | Single-rule isolation | Configure apps A & B, uninstall/disable A, verify B's protection | `RULE_ISOLATED` + `POLICY_REFRESH(status=READY, skippedRules>=1, activeRules>=1)`; app B continues producing `KEEP_FALSE` |
| **P0-04** | Gain 1 (`GAIN` & `polite`) | Exercise incoming `ignoreGain`, outgoing `polite`, and passthrough controls | Matched pairs emit `INCOMING_KEEP` / `OUTGOING_KEEP` → `KEEP_FALSE`; controls emit `PROCEED` |
| **P0-05** | Gain 2 (`TRANSIENT`) | Trigger `AUDIOFOCUS_GAIN_TRANSIENT` audio and control | `ignoreTransient=true` → `KEEP_FALSE`; `false` → `PROCEED` |
| **P0-06** | Gain 3 ducking matrix | Test `SYSTEM` / `IGNORE` / `APP_CALLBACK` in turn | `SYSTEM` → `PROCEED`; `IGNORE` → `KEEP_FALSE`; `APP_CALLBACK` → `CALLBACK_TICKET` followed by `CALLBACK_INNER(ticketMatched=true, outcome=BYPASS_DUCK_FALSE)`, zero unpaired overrides |
| **P0-07** | Gain 4 exclusive passthrough | Trigger `GAIN_TRANSIENT_EXCLUSIVE` (e.g., voice recording/dictation) | Always `INVALID_GAIN_EXCLUSIVE` + `PROCEED`, even with rules and `polite` enabled |
| **P0-08** | Full safety-gate sweep | Test calls, alarms, navigation, `SPEECH`, `forceDuck`, same-UID | All `Action.SYSTEM` + `PROCEED` |
| **P0-09** | Android 15–16 background FGS eligibility | Trigger background focus from `targetSdk>=35` app without FGS on API 35–36 | Upstream `AudioService` keeps original denial semantics; cross-check with `audio_focus_*.txt` |
| **P0-10** | DSP 4-state comparison | Execute 4 states per [DSP_COMPATIBILITY.md](DSP_COMPATIBILITY.md) | Zero `DISARM`, zero `audioserver` restarts, paired with audible sign-off |

---

## 5. Release Zero-Leak Verification Command

Before any merge or release, verify Release APKs in strict default mode (never pass `--allow-debug-telemetry` and never pass Python `-O`):

```sh
./gradlew :app:assembleRelease
python3 tools/verify_apk.py \
  app/build/outputs/apk/release/app-arm64-v8a-release-unsigned.apk \
  app/build/outputs/apk/release/app-armeabi-v7a-release-unsigned.apk
```

Confirm every Release APK entry in the JSON output reports `"debug_telemetry": "absent_verified"`.
