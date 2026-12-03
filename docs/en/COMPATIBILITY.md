# FocusWeave Compatibility & Verification Boundaries

[简体中文](../zh/COMPATIBILITY.md) · **English**

## 1. Scope of Claims

This document is the **single authoritative reference** for FocusWeave's API compatibility matrix, offline AOSP source evidence, automated test boundaries, and physical-device verification status.

- **Build targets**: `minSdk 32` / `compileSdk 37` / `targetSdk 37`, Java/Kotlin bytecode target `17`.
- **Framework dependency**: `io.github.libxposed:api:102.0.0` (`compileOnly`, never bundled into DEX) and `io.github.libxposed:service:102.0.0` (runtime dependency). Modern Xposed API 102 only—no legacy Xposed adapter.
- **Scope**: Strictly `system` (the `system_server` virtual target), reinforced at runtime by `isSystemServer()`. `android` targets processes such as `system:ui` and cannot substitute for `system`.
- **Critical boundary**: Listed API ranges reflect code gating and engineering targets—**not physical-device certification across all ROMs or scenarios**. Limited single-device log evidence must never be extrapolated to cross-API, cross-ROM, audible, or safety-path certification.

---

## 2. Per-API Compatibility & Verification Matrix

> [!NOTE]
> "Static source verified" means offline assertions passed against the fixed upstream AOSP release-tag sources for `FocusRequester`, `MediaFocusControl`, and `AudioAttributes` (plus `AudioService` / `HardeningEnforcer` on API 35–36). It does not certify OEM-modified ROMs or runtime behavior.

| API | AOSP Baseline / OS | Code Profile & Gate | Static Source | Physical-Device Status |
| --- | --- | --- | --- | --- |
| `32` | Android 12L (`android-12.1.0_r1`) | `API32_34_STABLE_LOSS`, master switch + valid rules | Verified | Untested |
| `33` | Android 13 (`android-13.0.0_r1`) | `API32_34_STABLE_LOSS`, master switch + valid rules | Verified | Untested |
| `34` | Android 14 (`android-14.0.0_r1`) | `API32_34_STABLE_LOSS`, master switch + valid rules | Verified | Untested |
| `35` | Android 15 (`android-15.0.0_r1`) | `API35_36_RETAINS_TOP_FGS_ELIGIBILITY`, master switch + valid rules | Loss + eligibility verified | Untested |
| `36` | Android 16 (`android-16.0.0_r1`) | `API35_36_RETAINS_TOP_FGS_ELIGIBILITY`, master switch + valid rules | Loss + eligibility verified | **Limited core log evidence (`preview.3` single device)**; probe-free release pending independent regression |
| `37` | No local release source baseline | `API37_EXPERIMENTAL_UNVERIFIED`, passthrough by default; requires explicit `experimental37` opt-in + exact contract match | Unverified | Untested |
| `< 32` / `> 37` | Out of range | `FocusAccess` refuses installation (full passthrough); UI technical panel distinguishes `SDK == 37` (experimental) vs `SDK > 37` (unsupported) | — | Unsupported |

### Summary of Existing Single-Device Evidence (API 36 · `preview.3`)

On OnePlus PJZ110 (Android 16 / API 36, `2.0.0-preview.3` / `versionCode 20002`), 15 continuous minutes of gap-free module logs were collected via temporary diagnostic probes (archived in [preview3-device-acceptance.md](../archive/preview3-device-acceptance.md)):

- **Observed passing core paths**: `isSystemServer=true`, `INSTALL_OK`, multiple remote configuration updates and PM identity refreshes succeeded; ordinary media `GAIN` pairs between Spotify and Bilibili logged `KEEP_COMMITTED` (11 events: 9 incoming, 2 outgoing `polite`) alongside independent passthrough controls `PASS` (9 events covering `SOURCE_MISMATCH`, `RULE_NOT_ENABLED`, `POLICY_DEFAULT`) matching `dumpsys`, with zero `INSTALL_FAIL`, `DISARM`, or `SYSTEM_THROW`.
- **Observed boot anomaly**: `preview.3` / `v2.0.0` hit a first-boot `RECEIVER` `InvocationTargetException(NullPointerException)` that recovered after ~30 seconds. The current codebase addresses this with `ServiceManager` readiness probing and `1s → 16s` exponential backoff verified by unit tests, pending cold-boot hardware re-testing.
- **Not covered**: Real dual-stream audible checks, gain 2/3, `APP_CALLBACK`, `forceDuck`, calls/VoIP/alarms/navigation/speech, external policies, shared UID / multi-user, Bluetooth routing, ARMv7a hardware, cross-ROM testing, DSP coexistence, UI rendering/accessibility/motion, and independent probe-free regression all **remain untested**.

---

## 3. Offline AOSP Source Evidence & Official References

`tests/aosp/` stores source snapshots tagged with first-line `SOURCE` URLs, verified offline by [`tests/verify-aosp.py`](../../tests/verify-aosp.py). All snapshots derive from `services/core/java/com/android/server/audio/` at fixed AOSP release tags:

- [API 32 FocusRequester (`android-12.1.0_r1`)](https://raw.githubusercontent.com/aosp-mirror/platform_frameworks_base/android-12.1.0_r1/services/core/java/com/android/server/audio/FocusRequester.java)
- [API 33 FocusRequester (`android-13.0.0_r1`)](https://raw.githubusercontent.com/aosp-mirror/platform_frameworks_base/android-13.0.0_r1/services/core/java/com/android/server/audio/FocusRequester.java)
- [API 34 FocusRequester (`android-14.0.0_r1`)](https://raw.githubusercontent.com/aosp-mirror/platform_frameworks_base/android-14.0.0_r1/services/core/java/com/android/server/audio/FocusRequester.java)
- [API 35 FocusRequester (`android-15.0.0_r1`)](https://raw.githubusercontent.com/aosp-mirror/platform_frameworks_base/android-15.0.0_r1/services/core/java/com/android/server/audio/FocusRequester.java)
- [API 36 FocusRequester (`android-16.0.0_r1`)](https://raw.githubusercontent.com/aosp-mirror/platform_frameworks_base/android-16.0.0_r1/services/core/java/com/android/server/audio/FocusRequester.java)

Key invariants asserted offline:
1. `MediaFocusControl` uses the `boolean` return value of `handleFocusLossFromGain` to decide whether to remove a requester on definitive loss (`clientsToRemove` / `removeFocusStackEntry`).
2. `FocusRequester.handleFocusLoss` dispatches `dispatchAudioFocusChange(mFocusLossReceived, mClientId)` when `frameworkHandleFocusLoss` returns `false`; `handleFocusGain` consults `mFocusLossWasNotified` before dispatching `GAIN` and unconditionally runs `restoreVShapedPlayers`.
3. On API 35/36, `AudioService` and [`HardeningEnforcer`](https://raw.githubusercontent.com/aosp-mirror/platform_frameworks_base/android-15.0.0_r1/services/core/java/com/android/server/audio/HardeningEnforcer.java) enforce top-app / FGS request eligibility via `OP_TAKE_AUDIO_FOCUS` and `VANILLA_ICE_CREAM` before entering `MediaFocusControl.requestAudioFocus`; FocusWeave never interferes with this chain.

Official documentation references:
- [Manage audio focus (Android Developers)](https://developer.android.com/media/optimize/audio-focus): Android 8+ automatic ducking and Android 12+ conditional system fade/mute.
- [Android 15 audio focus behavior changes](https://developer.android.com/about/versions/15/behavior-changes-15#restrictions-audio-focus): Top-app / FGS request eligibility restrictions for `targetSdk >= 35`.

---

## 4. In-Repository Automated Tests & Static Check Boundaries

All executable verification scripts in the repository (usage details in [DEVELOPMENT.md](DEVELOPMENT.md)):

| Check | Source Files | What It Proves | What Cannot Be Inferred |
| --- | --- | --- | --- |
| Backend dual-variant javac | `tests/run-tests.sh` (`javac --release 17`) | All `policy/*.java` and `hook/*.java` compile warning-free against API 102 + Android 37 `android.jar` for both `src/release` and `src/debug` | Gradle packaging, R8 shrinking, or ART injection |
| Policy unit tests | `tests/PolicyTest.java` | Gain 1–3, gain 4 passthrough, `polite`, `sources`, speech/usage/flags/identity gates, immutable snapshots, single-rule isolation, `JsonSyntax` | Real system audio service or third-party player behavior |
| Codec & fuzz tests | `tests/CodecTest.java` | Strict Schema 1 decoding, whole-snapshot rejection on out-of-bounds/duplicate/wrong-type inputs, 2000 malformed JSON fuzz cases | `RemotePreferences` cross-process transport & listeners |
| Simulated hook-chain tests | `tests/HookFlowTest.java` | Dual-hook pairing, `mFocusLossWasNotified` semantics, `APP_CALLBACK` ThreadLocal isolation & nesting, install rollback, permanent `disarm` on read/write failure, single exception propagation | Real ART hooking or production `PolicyRuntime` lifecycle |
| Diagnostic throttling tests | `tests/DiagnosticsTest.java` | Formal `stage/class/rootcauseClass`-only output, 60s throttling, clock rollback, exception swallowing, cyclic-cause bounding | Live Android `Log` / LSPosed log delivery |
| Production runtime state-machine tests | `tests/PolicyRuntimeTest.java` | Real production `PolicyRuntime`: boot service readiness + `1s→16s` backoff, `RECEIVER` NPE preserving `preferences`, zero-flicker 30s periodic atomic swap, instant broadcast/pref invalidation, generation guards, 60s expiry, single-rule isolation + `RULE_ISOLATED` warning | Real `system_server` AMS/PMS timing across OEM ROMs |
| Debug telemetry & P0 tools tests | `tests/FocusTelemetryTest.java`, `tests/test_p0_tools.py` | `src/debug` 7-event JSONL encoding, RFC-8259 escaping, monotonic `seq`, bounded non-blocking queue drops (`dropped`), host scrubbing & `P0-01`–`P0-10` oracle checks | Physical `logcat` ring-buffer retention or live audio stack state |
| Client Kotlin/JUnit tests | `app/src/test/`, `app/src/testDebug/` | `Snapshot` round-trip & all 6 `SnapshotError`s, `BlockReason` precedence, `Rule.customized`, `RepositoryRules` guards & O(N) scan/cleanup, `AppIconCache` eviction, 48-entry `AppMemoriesSaver` LRU, Debug client ring buffer | Live `PackageManager` / `SharedPreferences` or Compose rendering |
| Pure UI logic tests | `tests/SourceSelectionTest.java`, `tests/RouteMotionTest.java` | Source cap/idempotency/shared-UID blocking/broadening guard; route topology & LTR/RTL directional signs | Compose layout, touch hitboxes, or frame rate |
| Offline AOSP assertions | `tests/verify-aosp.py` | Method/field/call contracts in public AOSP API 32–36 sources | OEM-modified ROMs, API 37, or runtime compatibility |
| Source, resource & doc contracts | `tests/verify-ui.py`, `tools/verify_docs.py` | Modern API 102 metadata & safety lines, Release telemetry no-op isolation, state ownership, zero probes/extra permissions, grouped shapes/motion/icons, bilingual `src/main` & `src/debug` catalog parity, doc link & `docs/zh`↔`docs/en` parity | Visual quality, large fonts, TalkBack, RTL, or live locale switching |
| Static APK / DEX verification | `tools/verify_apk.py` | ZIP/CRC integrity, binary manifest permission audit, Modern Xposed metadata, public no-arg `FocusModule`, zero framework/legacy API or probe leaks, strict zero `FocusTelemetry`/`ui/debug`/`FW_P0_V1` in Release (explicit `--allow-debug-telemetry` for Debug), native library whitelist (`libandroidx.graphics.path.so` only) | Installability across devices, stability, or audible output |

---

## 5. Physical-Device Regression Matrix (Per API 32–37)

Each scenario below must be executed per target API 32–37. On API 37, verify default passthrough first, then evaluate `experimental37` separately without extrapolating to stable support. Standardized collection and oracle auditing are available via the compile-time isolated Debug P0 build and host scripts—see **[DEBUG_TELEMETRY.md](DEBUG_TELEMETRY.md)**.

| Regression Scenario | Required Invariants | Current Status |
| --- | --- | --- |
| Master switch off, no rules, invalid config, expired snapshot | Matches system baseline with zero stale rule residue | Partial default controls on API 36; otherwise untested |
| `gain 1` (`GAIN`) system / ignore / polite | Only matched pairs skip loss; request & abandon/death follow original chain | Limited `preview.3` API 36 log evidence; probe-free & audible untested |
| `gain 2` (`TRANSIENT`) system / ignore | Applies only to eligible ordinary media within safety gates | Untested |
| `gain 3` (`MAY_DUCK`) `SYSTEM` / `IGNORE` / `APP_CALLBACK` | Distinguish system duck, normal callback, player pause, or no-op | Untested |
| `gain 4` (`EXCLUSIVE`) on either side or incoming | Always passthrough even with `polite` and ignore enabled | Untested |
| Calls, VoIP, alarms, navigation, voice, speech | System priority and safety handling remain intact | Untested |
| `forceDuck`, focus locks, external AudioPolicy / duck policy | Full passthrough; never triggers inner `Ticket` | Untested |
| Pre-existing loss, fade limbo, direct/delayed inner calls | Never undoes existing loss/fade or mispairs callbacks | Untested |
| `targetSdk >= 35` background (no FGS) / top / with FGS | Original rejection/delay eligibility semantics preserved (API 35/36 focus) | Untested |
| Primary user, secondary user, same UID, cross-user, shared UID | Full UID verification exact; ambiguous identities conservatively rejected | Untested |
| Package add/replace/remove, uninstall, user stop/remove/unlock | Broadcast invalidation, zero-flicker 30s refresh, 60s expiry, single-rule isolation | Untested |
| Interleaved/nested requests, exceptions, process death, `abandon` | Original chain runs once, `Ticket` cleaned, focus-stack lifecycle intact | Untested |
| Signature mismatch, partial install failure, runtime contract error | Atomic rollback / permanent `disarm` passthrough; zero `system_server` crash | Untested |
| Cold boot & `RECEIVER` registration recovery | Confirm readiness probe + `1s→16s` backoff eliminates first-boot NPE and cuts delay | Code-fixed & unit-tested; cross-ROM cold boot pending |
| Speaker / wired / USB / Bluetooth & DSP coexistence | Zero added routing, PCM, volume, or audio-effect session interference | Untested |
| ARMv7a (32-bit) hardware & standalone APK install | ABI match, UI rendering, and hooks work cleanly | Untested |

---

## 6. Reporting Guidelines & Explicit Non-Support Boundaries

When submitting device test results or issues, include:
- Android version / API, ROM and Build Fingerprint, LSPosed & framework API version, FocusWeave version and ABI package;
- Both apps' package names, full UIDs, `targetSdk`, `AudioAttributes` (`usage` / `contentType` / `flags`), gain type, output route, rule configuration, and reproduction steps;
- For DSP scenarios, test the 4-state matrix ("no modules / FocusWeave only / DSP only / both") and scrub all private data (track titles, media URLs, tokens, private keys) before sharing logs.

**Explicitly unsupported**:
- External `AudioPolicy` / AAOS automotive policies;
- Using `APP_CALLBACK` for exact percentage volume control (players may pause or ignore callbacks);
- Bypassing safety gates for shared UIDs, system/isolated UIDs, protected usages/flags, or `GAIN_TRANSIENT_EXCLUSIVE`;
- Adding `requestAudioFocus` hooks, faking `GRANTED`, compensating volume, or patching PCM/native layers to work around OEM ROM differences.

For focus arbitration details see [AUDIO_FOCUS_DESIGN.md](AUDIO_FOCUS_DESIGN.md); for DSP boundaries see [DSP_COMPATIBILITY.md](DSP_COMPATIBILITY.md).
