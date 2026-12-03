# FocusWeave Audio Focus Design

[简体中文](../zh/AUDIO_FOCUS_DESIGN.md) · **English**

## 1. Goals & Evidence Boundaries

This document describes FocusWeave's audio focus arbitration architecture and safety boundaries directly from `app/src/main/java/io/github/skydomainedge/focusweave/{policy,hook}/` and `tests/`.

- **Design goal**: Arbitrate focus-loss pairs (`loser` / `winner`) only for ordinary applications whose identities are strictly verified, rather than disabling audio focus globally.
- **Target range**: Android SDK 32–37 (`minSdk 32` / `compileSdk 37` / `targetSdk 37`), Modern **libxposed API 102**.
- **Evidence boundary**: Offline AOSP source assertions, pure JDK unit tests, and simulated hook-chain tests do not substitute for cross-ROM or full-matrix physical-device validation. As of `v2.0.0`, only limited single-device API 36 log evidence (`preview.3`, ordinary media `GAIN` and passthrough controls) exists; probe-free builds and the full scenario matrix remain pending physical regression (see [COMPATIBILITY.md](COMPATIBILITY.md)).

---

## 2. Android Focus Behavior & Differences From Legacy Modules

Official [Manage audio focus](https://developer.android.com/media/optimize/audio-focus) defines automatic ducking, conditional system fade/mute, and app callback semantics:
- System auto-ducking has existed since Android 8; conditional system fade/mute has existed since Android 12 (not starting in Android 15).
- Call muting, system attenuation, and player-side reactions can originate from separate paths—skipping a loss notification does not guarantee audio will never mute or pause.
- [Android 15 audio focus request restrictions](https://developer.android.com/about/versions/15/behavior-changes-15#restrictions-audio-focus) require `targetSdk >= 35` requesters to be the top app or run a qualifying foreground service (FGS). FocusWeave's own `targetSdk = 37` does not alter any third-party audio app's `targetSdk`.

Traditional global audio-focus bypass modules typically use legacy Xposed `hookAllMethods` on `MediaFocusControl.requestAudioFocus` to short-circuit nearly all requests (except `USAGE_VOICE_COMMUNICATION`) by returning `AUDIOFOCUS_REQUEST_GRANTED`. That bypasses focus-stack arbitration and platform eligibility checks. FocusWeave is an independent ground-up implementation that rejects that approach entirely and never hooks `requestAudioFocus`.

---

## 3. Modern Xposed Entry & Strict Reflection Contract

### 3.1 Module Metadata & Process Gating

- `META-INF/xposed/java_init.list`: `io.github.skydomainedge.focusweave.hook.FocusModule`
- `META-INF/xposed/module.prop`: `minApiVersion=102`, `targetApiVersion=102`, `staticScope=true`, `autoHotReload=false`
- `META-INF/xposed/scope.list`: strictly `system` (the Modern API 102 virtual target for `system_server`; `android` targets processes such as `system:ui` and cannot substitute for `system`)
- At runtime, `FocusModule` further verifies `ModuleLoadedParam.isSystemServer()` and installs hooks exclusively inside `onSystemServerStarting()`.

### 3.2 Exact Structural Contract & Atomic Rollback (`FocusAccess`)

[`FocusAccess`](../../app/src/main/java/io/github/skydomainedge/focusweave/hook/FocusAccess.java) never scans methods by name or guesses overloads by arity. It validates exact declaring classes, parameter types, return types, and modifiers (`static` / `private` / `final`) on `com.android.server.audio.FocusRequester`, `MediaFocusControl`, and `AudioAttributes`:

- **Outer hook target**: package-private instance method `boolean FocusRequester.handleFocusLossFromGain(int, FocusRequester, boolean)`
- **Inner hook target**: private instance method `boolean FocusRequester.frameworkHandleFocusLoss(int, FocusRequester, boolean)`
- **Attribute & field contract**: verifies `AudioAttributes.getSystemUsage()` / `getAllFlags()`, plus `mPackageName`, `mCallingUid`, `mAttributes`, `mFocusGainRequest`, `mGrantFlags`, `mClientId`, `mFocusController`, `mFocusLossReceived`, `mFocusLossWasNotified`, `mFocusLossFadeLimbo`, `mFocusPolicy`, `mNotifyFocusOwnerOnDuck`, and structural presence of `mContext`.

Both hooks are installed with `XposedInterface.ExceptionMode.PASSTHROUGH` so exceptions thrown by the original AOSP chain propagate once and are never replayed by framework recovery. `armed` flips to `true` only after both hooks and `PolicyRuntime` initialize cleanly; any partial failure invokes `unhook()` on already-installed handles and falls back to passthrough. Any runtime reflection read/write error invokes `disarm()`, permanently returning all traffic to Android.

---

## 4. Decision Scope: Safety Gates First, User Rules Second

[`FocusPolicy.evaluate`](../../app/src/main/java/io/github/skydomainedge/focusweave/policy/FocusPolicy.java) is a pure in-memory, zero-I/O function. Failing any safety gate unconditionally returns `Action.SYSTEM`:

1. **Global & null gate**: `Verified` snapshot must be enabled and both `loser` and `winner` non-null.
2. **External & forced gate**: `forceDuck == false`, and `externalOrMismatched == false` (both `mFocusController` references non-null and identical, `mFocusPolicy == null`, and `mNotifyFocusOwnerOnDuck == true`).
3. **Gain validity & exclusive gate**: `incomingGain`, `loser.gain`, and `winner.gain` must each be in `{1, 2, 3}` with `incomingGain == winner.gain`. `AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE (4)` or any unknown value always passes through.
4. **Safety attribute gate (`safe()`)**:
   - Both UIDs must be ordinary app UIDs (`uid >= 0` and `appId = uid % 100000` within `10000–19999`, excluding system, isolated, and SDK sandbox UIDs);
   - `clientId` non-empty and not `AudioFocus_For_Phone_Ring_And_Calls`;
   - `grantFlags` restricted to the lowest two bits (`(flags & ~3) == 0`, excluding focus locks and unknown flags);
   - `AudioAttributes.getAllFlags() == 0`;
   - `contentType` within `0..4` and explicitly excluding `CONTENT_TYPE_SPEECH (1)`.
5. **Usage pairing gate**:
   - `loser.usage` restricted to `USAGE_MEDIA (1)` or `USAGE_GAME (14)`;
   - `winner.usage` restricted to `USAGE_MEDIA (1)`, `USAGE_GAME (14)`, or ordinary `USAGE_NOTIFICATION (5)` (never ringtone, call, alarm, navigation, etc.).
6. **Isolation & identity gate**:
   - Excludes same-UID (`loser.uid == winner.uid`) and cross-user (`loser.uid / 100000 != winner.uid / 100000`) pairs;
   - Both `(uid, packageName)` pairs must match the background PM-verified identity map.
7. **Runtime pre-gate (`FocusModule.fromGain`)**:
   - `FocusPolicy.supportsSdk(snapshot, Build.VERSION.SDK_INT)` must hold;
   - `loser.mFocusLossReceived == 0` and neither requester is in `mFocusLossFadeLimbo` (never interferes with sessions already in loss or mid-fade).

---

## 5. Gain Matrix & Rule Precedence

All user rules are evaluated strictly after every safety gate passes. Neither `polite` nor `experimental37` can widen usage eligibility or bypass safety gates.

| `incomingGain` | Default | Configurable Policy |
| --- | --- | --- |
| `1` (`AUDIOFOCUS_GAIN`) | `SYSTEM` | Loser `ignoreGain` → `KEEP_LOSER` |
| `2` (`AUDIOFOCUS_GAIN_TRANSIENT`) | `SYSTEM` | Loser `ignoreTransient` → `KEEP_LOSER` |
| `3` (`AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK`) | `SYSTEM` | Loser `duck`: `SYSTEM` / `IGNORE` (`KEEP_LOSER`) / `APP_CALLBACK` |
| `4` (`AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE`) | **Always passthrough** | Cannot be overridden (also passthrough when either existing holder has gain 4) |

**Rule precedence**:
1. If `winner` has an enabled rule with `polite == true`, `KEEP_LOSER` wins immediately (**not** restricted by either app's `sources` list).
2. Otherwise, check `loser`'s enabled rule: if `sources` is non-empty, it must contain `winner.packageName`; an empty `sources` list allows all eligible sources that passed the safety gates.

---

## 6. Dual-Hook Collaboration Sequence

```mermaid
sequenceDiagram
    participant MFC as MediaFocusControl
    participant Outer as handleFocusLossFromGain (Hook 1)
    participant Policy as FocusPolicy.evaluate()
    participant Inner as frameworkHandleFocusLoss (Hook 2)
    participant App as Loser App

    MFC->>Outer: handleFocusLossFromGain(gain, winner, forceDuck)
    Outer->>Policy: Pure in-memory evaluation (Verified snapshot + reflected fields)
    alt KEEP_LOSER (and SDK allowed, loss==0, limbo==0)
        Outer->>Outer: Set mFocusLossWasNotified = false
        Outer-->>MFC: Return false (keep stack entry, no LOSS dispatched)
    else APP_CALLBACK (gain==3 and duck==APP_CALLBACK only)
        Outer->>Outer: Push ThreadLocal Ticket(loser, winner, verified)
        Outer->>Inner: chain.proceed() into original AOSP flow
        Inner->>Inner: Verify same thread/objects/snapshot, loss==-3, !forceDuck, no external policy
        Inner-->>Outer: Return false (skip framework auto-duck)
        Outer->>App: Original chain dispatches AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK
        Outer->>Outer: finally restores previous nested Ticket
    else SYSTEM / error / not ready
        Outer->>MFC: chain.proceed() unmodified
    end
```

- **`KEEP_LOSER` semantics**:
  - Once `KEEP_LOSER` is chosen, `loser.mFocusLossWasNotified` is set to `false` before returning `false`.
  - AOSP treats `handleFocusLossFromGain(...) == true` as definitive loss and removes the requester from the focus stack; returning `false` keeps the stack entry and all subsequent `abandon` / Binder death lifecycle intact without mutating the stack directly.
  - Setting `mFocusLossWasNotified = false` prevents AOSP from later dispatching an unpaired `GAIN` when `winner` abandons focus, while leaving `restoreVShapedPlayers` untouched in the original gain chain. If that field write fails, the module immediately calls `disarm(FIELD_WRITE)`, downgrades `action` to `SYSTEM`, and proceeds once through the original chain.
- **`APP_CALLBACK` semantics**:
  - The outer hook does not short-circuit; it binds a `ThreadLocal<Ticket>` carrying `(loser, winner, Verified)` and calls `chain.proceed()`, restoring any outer nested `Ticket` in `finally`.
  - The inner `frameworkHandleFocusLoss` returns `false` only when on the same thread, `armed == true`, current snapshot reference matches `ticket.policy`, `loser`/`winner` object identities match, `focusLoss == -3`, `!forceDuck`, `mFocusLossReceived == -3`, and no external policy is active.
  - Returning `false` instructs AOSP `handleFocusLoss` to dispatch the normal `AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK` callback to the app. The app may duck, pause, or ignore it; this is **not** percentage volume control. Direct or delayed unpaired calls are never modified.

---

## 7. Configuration Transport, Identity Verification & Runtime Boundaries

### 7.1 Strict Configuration Codec (`ConfigCodec` + `JsonSyntax`)

- Reads a single string key `"snapshot"` (`schema = 1`) from remote `SharedPreferences("focusweave")`.
- [`JsonSyntax`](../../app/src/main/java/io/github/skydomainedge/focusweave/policy/JsonSyntax.java) validates strict RFC-8259 syntax before `org.json` parses it, rejecting comments, unquoted keys, duplicate keys, nesting depth `> 8`, and token count `> 16384`.
- [`ConfigCodec`](../../app/src/main/java/io/github/skydomainedge/focusweave/policy/ConfigCodec.java) rejects unknown keys and implicit type coercions, enforcing hard bounds of **65536 chars / 128 rules / 32 unique sources per rule / 255-char package names / non-negative integer `revision`**. Any invalid payload degrades cleanly to `PolicySnapshot.DISABLED`.

### 7.2 Background Runtime & PM Identity Verification (`PolicyRuntime`)

[`PolicyRuntime`](../../app/src/main/java/io/github/skydomainedge/focusweave/hook/PolicyRuntime.java) dedicates a single `HandlerThread` (`FocusWeave-policy`) to all remote preference reads, system `Context` lookups, broadcast registration, and `PackageManager` queries:

- **Multi-user PM verification**: Creates per-user contexts for each `userId = uid / 100000` referenced by enabled rules (capped at `16` users and `8192` packages total). Calls `pm.getPackagesForUid(uid)` on each ordinary UID and inserts `(uid -> packageName)` into the immutable `identities` map only when uniquely owned by that single package; all shared-UID packages are excluded.
- **Boot readiness check & exponential backoff**: Before calling `registerReceiverAsUser`, checks `ServiceManager.checkService("activity" / "package")` for core service availability. When services are not yet published—or if early `RECEIVER` registration fails—it schedules bounded exponential backoff (`1s → 2s → 4s → 8s → 16s`, then hands off to the 30-second periodic timer) and resets `preferences` only on genuine `Stage.PREF` failures, avoiding 30-second boot delays.
- **Dual-path refresh & generation guard**:
  - **Invalidating reload (`invalidateAndReload()`)**: Triggered by preference changes or package/user broadcasts; clears `live` immediately for instant safety on identity changes.
  - **Periodic keep-alive refresh (`periodicRefresh()`)**: Triggered every 30 seconds; preserves the unexpired `live` snapshot while verifying PM in the background, then swaps atomically when `generation == expected` (still failing safe to `Verified.EMPTY` on error or once `MAX_AGE_MS = 60000` elapses).

### 7.3 Current Engineering Boundaries

The following behaviors are verified in source and explicitly bounded:

1. **Single-rule identity isolation**: `FocusPolicy.Verified` still requires `identities` to contain only unique ordinary UIDs with shared UIDs excluded. If a single enabled rule's `(uid, packageName)` no longer matches (app uninstalled, reinstalled under a new UID, or converted to a shared UID), only that rule is safely skipped and reported via throttled `FinalDiagnostics.Stage.RULE_ISOLATED`, keeping all other valid rules active.
2. **Multi-user asymmetry**: The backend supports verifying up to 16 Android users, whereas the client UI currently scans only the current Android user and writes a single `focusweave / snapshot` key. Shared-UID source blocking is aligned across both client (`SourcesScreen` / `FocusRepository`) and backend (`PolicyRuntime`).
3. **Device verification boundary**: The production `PolicyRuntime` state machine (zero-flicker periodic refresh, boot readiness backoff, generation races, and single-rule isolation) is deterministically covered on JVM by [`tests/PolicyRuntimeTest.java`](../../tests/PolicyRuntimeTest.java), while cross-ROM cold-boot hardware regression remains pending.

---

## 8. Hot-Path Performance, Diagnostics, API Routing & Non-Goals

- **Zero hot-path I/O**: Normal focus decisions read only an immutable `Verified` reference, `SystemClock.elapsedRealtime()`, cached reflection `Field`s, and pure in-memory policy logic—performing zero disk, preference, PM, network, root shell, or `dumpsys` I/O.
- **Bounded error diagnostics (`FinalDiagnostics`)**: [`FinalDiagnostics`](../../app/src/main/java/io/github/skydomainedge/focusweave/hook/FinalDiagnostics.java) maintains **no background thread** and never logs media titles, track info, or routine focus events. It logs `Hooks installed` once upon clean installation and uses a bounded, rate-limited (once per 60 seconds per `stage:class`, max 64 keys) best-effort synchronous sink to emit only `stage`, `class`, and `rootcauseClass` to `Log` and `XposedModule.log`, swallowing all internal exceptions to protect the host.
- **API routing profiles**:
  - SDK `32–34`: `API32_34_STABLE_LOSS`
  - SDK `35–36`: `API35_36_RETAINS_TOP_FGS_ELIGIBILITY` (preserves upstream `AudioService` / `HardeningEnforcer` / `OP_TAKE_AUDIO_FOCUS` eligibility chain)
  - SDK `37`: `API37_EXPERIMENTAL_UNVERIFIED` (passthrough by default; requires explicit `experimental37 = true` and exact contract match; unverified)
  - SDK `< 32` or `> 37`: refuses hook installation and stays completely passthrough.
- **Strict non-goals**: Never touches PCM, player volume, media stream volume, `VolumeShaper`, `AudioFlinger`, HAL, DSP, routing, or `audio_effects` mounts; never restarts or kills `audioserver`; never creates or preempts `AudioEffect` sessions (see [DSP_COMPATIBILITY.md](DSP_COMPATIBILITY.md)).
