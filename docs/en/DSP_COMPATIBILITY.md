# FocusWeave DSP Coexistence Audit & Acceptance Boundaries

[简体中文](../zh/DSP_COMPATIBILITY.md) · **English**

This document presents a static source audit against fixed upstream commits together with FocusWeave's hard product constraints—it is **not physical-device coexistence certification**. FocusWeave uses Modern libxposed API 102 and arbitrates strictly at framework focus-loss decision points, maintaining clean separation from software DSP registration, file mounts, and PCM processing layers. **As of `v2.0.0`, no DSP coexistence scenario or full audible test has been verified on hardware.**

---

## 1. Audit Baseline & Methodology

| Project | Pinned Commit | Upstream Repository |
| --- | --- | --- |
| ViPER4Android | [`f10281cc4d4a79f48e8418d827f3eb35f9824341`](https://github.com/likelikeslike/ViPER4Android/commit/f10281cc4d4a79f48e8418d827f3eb35f9824341) | [likelikeslike/ViPER4Android](https://github.com/likelikeslike/ViPER4Android) |
| ViPERFX_RE (default `dev`) | [`92327edca1600b6f7fe574856450dbda6f764140`](https://github.com/likelikeslike/ViPERFX_RE/commit/92327edca1600b6f7fe574856450dbda6f764140) | [likelikeslike/ViPERFX_RE](https://github.com/likelikeslike/ViPERFX_RE) |
| ViPERDSP (pinned submodule) | [`f515736383586c6cc62990a517b8d1b809b92d03`](https://github.com/likelikeslike/ViPERDSP/commit/f515736383586c6cc62990a517b8d1b809b92d03) | [likelikeslike/ViPERDSP](https://github.com/likelikeslike/ViPERDSP) |

Auditing was performed exclusively via read-only clones and Git object inspection—no install/build scripts were executed, no modules were installed, and no Android audio process was restarted. The ViPERFX_RE `rewrite-continued` commit `eb65772bb01ef9040f8be034bd9315460f31394c` was also inspected read-only; its tree still reflects the legacy plugin layout and cannot serve as evidence for newer AIDL server implementations. FocusWeave copies zero ViPER source code and bundles zero ViPER native libraries.

---

## 2. ViPER's Actual Engineering Surface

### 2.1 Registers `audio_effects`, Not Focus Policy or `audio_policy`

The ViPERFX_RE installer first probes for `android.hardware.audio.effect.IFactory`; when an AIDL effect HAL is detected, it refuses legacy installation and prompts for the AIDL build: [`module/common/install.sh:1–4`](https://github.com/likelikeslike/ViPERFX_RE/blob/92327edca1600b6f7fe574856450dbda6f764140/module/common/install.sh#L1-L4).

It copies architecture-matched `.so` files into module `lib/soundfx` / `lib64/soundfx`, scans `/odm`, `/system`, and `/vendor` for `audio_effects` configs, duplicates them, and patches them with `sed`: [`module/common/install.sh:10–34`](https://github.com/likelikeslike/ViPERFX_RE/blob/92327edca1600b6f7fe574856450dbda6f764140/module/common/install.sh#L10-L34). Registered identifiers:
- library: `v4a_re`, file `libv4a_re.so`;
- effect: `v4a_standard_re`;
- implementation UUID: `90380da3-8536-4744-a6a3-5731970e640f`.

On Android API `>= 26` it selects the vendor library path, otherwise system: [`module/common/functions.sh:146–159`](https://github.com/likelikeslike/ViPERFX_RE/blob/92327edca1600b6f7fe574856450dbda6f764140/module/common/functions.sh#L146-L159). This is an install-time full config snapshot + patch rather than a multi-module runtime merge protocol. Audited code does not modify `audio_policy_configuration.xml`, does not take over `MediaFocusControl`, and does not call `requestAudioFocus` on behalf of other apps.

### 2.2 Real Mount Footprint: Directory-Level Overlays & Mount Namespaces

| Path / Phase | Observed Behavior | Potential Conflict Surface |
| --- | --- | --- |
| KernelSU / APatch install | Creates `skip_mount`, `skip_mountify` and performs self-mounting | Sensitive to ordering against managers or other mount modules |
| Magisk install | Removes those markers and relies on Magisk module-tree mounting | Final file contents depend on overlay stacking order |
| `service` phase `soundfx` | Copies target directory into a staging directory, adds its `.so`, and bind-mounts the entire directory back | Not a single-file mount; snapshot can hide libraries added later by other modules |
| `service` phase config | Bind-mounts the patched full `audio_effects` copy over the original file | Later full-file mounts can clobber earlier effect registrations |
| `post-fs-data` ODM | Sets SELinux labels and adds extra bind mounts on ODM configs | Boot timing and mount namespace visibility affect final state |

Key source locations:
- [`module/customize.sh:59–64`](https://github.com/likelikeslike/ViPERFX_RE/blob/92327edca1600b6f7fe574856450dbda6f764140/module/customize.sh#L59-L64): root-manager branching and markers.
- [`module/service.sh:6–10`](https://github.com/likelikeslike/ViPERFX_RE/blob/92327edca1600b6f7fe574856450dbda6f764140/module/service.sh#L6-L10): enters PID 1 mount namespace first, falling back to current namespace.
- [`module/service.sh:13–37`](https://github.com/likelikeslike/ViPERFX_RE/blob/92327edca1600b6f7fe574856450dbda6f764140/module/service.sh#L13-L37), [`50–62`](https://github.com/likelikeslike/ViPERFX_RE/blob/92327edca1600b6f7fe574856450dbda6f764140/module/service.sh#L50-L62): copies entire `soundfx` directory and configs, then bind-mounts.
- [`module/post-fs-data.sh:4–14`](https://github.com/likelikeslike/ViPERFX_RE/blob/92327edca1600b6f7fe574856450dbda6f764140/module/post-fs-data.sh#L4-L14): ODM labeling and bind mounting.

Consequently, "no conflicting library filename" alone is insufficient to prove mount safety—FocusWeave therefore abstains from **all** audio file mounts entirely.

### 2.3 `audioserver` Restarts & Native Effect Processing

After self-mounting, the script locates `audioserver` and `audiohalservice` by name and kills them: [`module/service.sh:40–47`](https://github.com/likelikeslike/ViPERFX_RE/blob/92327edca1600b6f7fe574856450dbda6f764140/module/service.sh#L40-L47), [`64`](https://github.com/likelikeslike/ViPERFX_RE/blob/92327edca1600b6f7fe574856450dbda6f764140/module/service.sh#L64). This invalidates live playback sessions; FocusWeave never restarts audio services to apply rule updates.

On the native side, ViPER is a standard audio effect plugin rather than an `AudioFlinger` replacement:
- [`src/ViPER4Android.cpp:12–21`](https://github.com/likelikeslike/ViPERFX_RE/blob/92327edca1600b6f7fe574856450dbda6f764140/src/ViPER4Android.cpp#L12-L21), [`63–79`](https://github.com/likelikeslike/ViPERFX_RE/blob/92327edca1600b6f7fe574856450dbda6f764140/src/ViPER4Android.cpp#L63-L79), [`101–110`](https://github.com/likelikeslike/ViPERFX_RE/blob/92327edca1600b6f7fe574856450dbda6f764140/src/ViPER4Android.cpp#L101-L110): fixed UUID and insert-last descriptor exporting standard effect library entry points (`INPUT/OUTPUT_DIRECT` are effect buffer flags, not forced player DIRECT output or hardware offload).
- [`CMakeLists.txt:19–31`](https://github.com/likelikeslike/ViPERFX_RE/blob/92327edca1600b6f7fe574856450dbda6f764140/CMakeLists.txt#L19-L31): builds `v4a_re` linked with ViPERDSP.
- [`src/ViperContext.cpp:128–218`](https://github.com/likelikeslike/ViPERFX_RE/blob/92327edca1600b6f7fe574856450dbda6f764140/src/ViperContext.cpp#L128-L218), [`534–619`](https://github.com/likelikeslike/ViPERFX_RE/blob/92327edca1600b6f7fe574856450dbda6f764140/src/ViperContext.cpp#L534-L619): validates stereo PCM16/PCM32/float buffers, runs software DSP, and returns `-ENODATA` when disabled.
- [`ViPERDSP/viper/ViPER.cpp:132–215`](https://github.com/likelikeslike/ViPERDSP/blob/f515736383586c6cc62990a517b8d1b809b92d03/viper/ViPER.cpp#L132-L215): software convolution, EQ, dynamics, and reverb chain (not SoC hardware DSP firmware).

### 2.4 App Control Plane & Session Lifecycle

- [`ViperEffect.kt:15–48`](https://github.com/likelikeslike/ViPER4Android/blob/f10281cc4d4a79f48e8418d827f3eb35f9824341/app/src/main/java/com/llsl/viper4android/viper/ViperEffect.kt#L15-L48), [`61–94`](https://github.com/likelikeslike/ViPER4Android/blob/f10281cc4d4a79f48e8418d827f3eb35f9824341/app/src/main/java/com/llsl/viper4android/viper/ViperEffect.kt#L61-L94): instantiates `AudioEffect` by UUID via reflection and manages parameters/release.
- [`EffectRegistry.kt:14–58`](https://github.com/likelikeslike/ViPER4Android/blob/f10281cc4d4a79f48e8418d827f3eb35f9824341/app/src/main/java/com/llsl/viper4android/viper/EffectRegistry.kt#L14-L58): attaches to session `0` in global mode or creates/releases effects per player audio session.
- [`AudioSessionMonitor.kt:23–45`](https://github.com/likelikeslike/ViPER4Android/blob/f10281cc4d4a79f48e8418d827f3eb35f9824341/app/src/main/java/com/llsl/viper4android/audio/AudioSessionMonitor.kt#L23-L45), [`123–160`](https://github.com/likelikeslike/ViPER4Android/blob/f10281cc4d4a79f48e8418d827f3eb35f9824341/app/src/main/java/com/llsl/viper4android/audio/AudioSessionMonitor.kt#L123-L160): tracks sessions via playback configuration callbacks and hidden fields (or root `dumpsys`).

Even without mount conflicts, forging playback configurations, dropping playback callbacks, or breaking player lifecycles would break ViPER per-session mode.

---

## 3. Unaudited AIDL Server Boundary

ViPERFX_RE [`README.md:12–22`](https://github.com/likelikeslike/ViPERFX_RE/blob/92327edca1600b6f7fe574856450dbda6f764140/README.md#L12-L22) mentions both legacy and AIDL releases, but the audited default `dev` tree covers only the legacy path—complete AIDL HAL server code and mount scripts were not available in this audit.

The audited client app does contain `viper.control` (`viper.fx.IViperControl`) Binder client logic: [`ViperControlClient.kt:9–20`](https://github.com/likelikeslike/ViPER4Android/blob/f10281cc4d4a79f48e8418d827f3eb35f9824341/app/src/main/java/com/llsl/viper4android/viper/ViperControlClient.kt#L9-L20), [`29–85`](https://github.com/likelikeslike/ViPER4Android/blob/f10281cc4d4a79f48e8418d827f3eb35f9824341/app/src/main/java/com/llsl/viper4android/viper/ViperControlClient.kt#L29-L85). Client protocol code cannot substitute for server auditing, and the upstream notice that AIDL builds conflict with AudioModificationLibrary ([`README.md:60–61`](https://github.com/likelikeslike/ViPERFX_RE/blob/92327edca1600b6f7fe574856450dbda6f764140/README.md#L60-L61)) is cited without reproduction.

Actual HAL type must be verified on each target device rather than guessed from major Android version (see [AIDL Audio HAL](https://source.android.com/docs/core/audio/aidl-implement)). FocusWeave's focus policy does not depend on DSP HAL type.

---

## 4. FocusWeave's Hard Architectural Constraints

### 4.1 Single Policy Boundary: `FocusRequester` Focus-Loss Handling

- Uses Modern **libxposed API 102**, hooking `FocusRequester.handleFocusLossFromGain` and `frameworkHandleFocusLoss` only after validating exact declaring class, parameters, return type, and modifiers; mismatches abort installation and stay passthrough.
- Preserves `requestAudioFocus` eligibility checks, return codes, focus-stack management, `abandon`, Binder death cleanup, and system focus ownership; never fakes `GRANTED`.
- Coordinates both hooks via a `ThreadLocal` ticket cleaned up in `finally` to prevent double decisions or cross-call leakage.
- Always protects calls, emergency audio, alarms, navigation/voice, speech, `GAIN_TRANSIENT_EXCLUSIVE`, focus locks, forced ducking, and external policies; errors and unsupported SDKs fail open strictly.
- Performs zero I/O on normal focus hot paths—no root shell, `dumpsys`, network, or synchronous disk access.

### 4.2 Strict Prohibition on Mounts, PCM, Volume & Native Layers

- Never creates, overwrites, bind-mounts, or overlays any `audio_effects`, `audio_policy`, `soundfx`, HAL, init, or VINTF files under `/system`, `/vendor`, or `/odm`.
- Never replaces `AudioService`, globally proxies `ServiceManager` / `Binder.transact`, or hijacks `viper.control`, `IFactory`, or `IEffect`.
- Never creates probe `AudioEffect`s, preempts effect priority, hooks `AudioEffect` lifecycle, or tampers with audio session IDs.
- Never modifies PCM, player volume, stream volume, `VolumeShaper`, native mixer, or DSP parameters, and never compensates volume to mask system duck/fade.
- Never injects into or hooks `audioserver`, `AudioFlinger`, `libaudiohal`, `dlopen`, or effect processes, and never restarts/kills audio daemons.
- Never abuses `AudioSystem` / `AudioManager` routing or mode APIs (`setParameters`, `setForceUse`, `setMode`, `setCommunicationDevice`, etc.) to emulate focus rules; never alters offload/deep-buffer/sample-rate properties; never weakens SELinux.
- Never fabricates or filters playback configuration callbacks, player states, or `dumpsys` output that DSP session monitors rely on.

> [!NOTE]
> These constraints sharply reduce direct resource conflicts, but **do not guarantee coexistence**. Focus decisions can still indirectly affect DSP input via Android or player-side reactions. Where the two focus-loss hooks are insufficient for a particular OEM ROM, FocusWeave documents the boundary honestly instead of expanding into PCM, volume, or native layers.

---

## 5. Pending DSP Coexistence Test Matrix

All scenarios below are **pending**. Record ROM / Build Fingerprint, Android/API, LSPosed & API version, FocusWeave build ID, DSP package version and legacy/AIDL variant, output device, rule settings, and reproduction steps for every run; results apply only to the tested combination.

| Test Scenario | Required Observations & Invariants | Current Status |
| --- | --- | --- |
| No DSP: FocusWeave off / enabled with no rules | Request returns, focus stack, loss/gain, and playback match system baseline | Pending |
| Unsupported ROM/signature, hook install failure, rule error | Safe fallback to system defaults; zero `system_server` crashes or failure loops | Pending |
| ViPER legacy global (session 0) | Effect remains active and advancing frames under same audio source; no priority preemption | Pending |
| ViPER legacy per-session | Session effects create/release cleanly as players start/stop/recreate; no missed callbacks | Pending |
| ViPER AIDL | Confirm actual package/service first; verify Binder control, processing state, and focus; never extrapolate from legacy | Pending (server unaudited) |
| Two media apps bidirectional focus switching | Both hooks decide consistently; system maintains eligibility & stack; record real callbacks and audio | Pending |
| Transient / may-duck / exclusive & speech | Distinguish app self-ducking vs. system duck/fade; never assume no loss callback means no attenuation | Pending |
| Calls, alarms, navigation, emergency & focus locks | Safety paths never bypassed; normal behavior resumes afterward | Pending |
| `targetSdk >= 35` background (no FGS) / delayed focus | Original `requestAudioFocus` denial/delay semantics preserved | Pending |
| `abandon`, process death, Binder death, duplicate requests | Zero stale policy context; focus-stack cleanup and gain restoration normal | Pending |
| Speaker / wired / USB / Bluetooth A2DP / SCO transitions | FocusWeave does not alter routing; DSP session rebuild remains undamaged | Pending |
| Offload / direct / high sample rate / non-stereo | Separate DSP format limits from FocusWeave regressions; never force downgrade | Pending |
| Magisk / KernelSU / APatch boot mounting with ViPER | FocusWeave adds zero mounts, config edits, or audio-service restarts | Pending |
| Rapid switching, multi-user, shared UID, app upgrades | Identity isolation, concurrency consistency, and hot-path latency stay bounded | Pending |
| Live rule update, disable, uninstall, reboot | Clean reversion to Android defaults with zero persistent system audio changes | Pending |

Test four comparison states on the same device, audio sources, and output route: **Baseline (no modules) / FocusWeave only / ViPER only / Both active**. Bounded diagnostics may be collected outside the focus hot path, never via `dumpsys` inside hooks. Neither an "Enabled" UI toggle nor one audible clip constitutes full DSP acceptance.

---

## 6. Current Conclusion

Static source auditing confirms clean architectural separation between FocusWeave and software DSP modules such as ViPER: ViPER owns effect registration, session management, and software PCM processing, whereas FocusWeave arbitrates strictly at `FocusRequester` focus-loss decision points. Zero mounts, zero PCM/volume/native intervention, and untouched `requestAudioFocus` eligibility & stack management form the design basis for minimal conflict. **This document makes no claim that any DSP/ROM coexistence combination has passed physical-device verification.**
