<div align="center">

<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/assets/en/hero-banner-dark.webp">
    <source media="(prefers-color-scheme: light)" srcset="docs/assets/en/hero-banner-light.webp">
    <img alt="FocusWeave — Per-App Android Audio Focus Orchestrator powered by Modern libxposed API 102" src="docs/assets/en/hero-banner-light.webp" width="100%">
  </picture>
</p>

# FocusWeave

**Per-App Android Audio Focus Orchestrator · 焦点织控**

**Let audio sources coexist, rather than breaking audio focus globally.**

A Modern **libxposed API 102** Xposed module for per-app Android audio focus management: it preserves real focus stack semantics and system safety checks, adjusting focus-loss handling inside `system_server` only for explicitly matched apps and sources—never faking global focus grants and never touching DSP, PCM, or volume layers.

[简体中文](./README.md) · **English**

[![CI](https://github.com/Skydomainedge/FocusWeave-Xposed/actions/workflows/ci.yml/badge.svg)](https://github.com/Skydomainedge/FocusWeave-Xposed/actions/workflows/ci.yml)
[![Release](https://img.shields.io/github/v/release/Skydomainedge/FocusWeave-Xposed?color=0ea5e9)](https://github.com/Skydomainedge/FocusWeave-Xposed/releases/latest)
[![License: GPL v3](https://img.shields.io/badge/License-GPLv3-blue.svg)](./LICENSE)
[![Xposed](https://img.shields.io/badge/Xposed-Modern%20API%20102-6366f1.svg)](#architecture)
[![Android](https://img.shields.io/badge/Android-API%2032%E2%80%9336%20%2837%20Exp%29-3ddc84.svg)](#compatibility-status)
[![UI](https://img.shields.io/badge/UI-Compose%20M3E-f59e0b.svg)](./docs/en/UI_ARCHITECTURE.md)
[![AI Collaboration](https://img.shields.io/badge/Vibe%20Coding-Eta%20%2B%20gpt--6.1--sol%20%E2%86%92%20Antigravity%20%2B%20Gemini%204%20Neon%20%28XHigh%29-8b5cf6.svg)](#ai-collaboration)

[Interface Preview](#showcase) · [Features](#features) · [Support & Status](#compatibility-status) · [Architecture](#architecture) · [Quick Start](#quick-start) · [Build & Test](#build-from-source) · [Roadmap](#roadmap) · [Docs](#documentation) · [AI Collaboration](#ai-collaboration) · [License](#attribution-license)

</div>

---

> [!NOTE]
> **Independent Original Project & License (GNU GPLv3 · `io.github.skydomainedge.focusweave`)**  
> **FocusWeave** is a standalone, ground-up Android audio focus orchestrator published under personal package **`io.github.skydomainedge.focusweave`** and the **GNU General Public License v3.0 or later (`GPL-3.0-or-later`)** (`Copyright (C) 2026 Skydomainedge`). Rather than globally short-circuiting `requestAudioFocus` to return `AUDIOFOCUS_REQUEST_GRANTED`, FocusWeave arbitrates per-pair focus loss on `FocusRequester`.

> [!IMPORTANT]
> **Maintainer Note & AI Collaboration Chain (Vibe Coding)**  
> This project originated from the maintainer's **Vibe Coding learning and engineering practice** and is not a commercially certified audio product. Core engineering and the initial `v2.0.0` release (`preview.1`–`v2.0.0`) were assisted by the **Eta Agent platform + `gpt-6.1-sol`**; starting with **`v2.0.1`**, project auditing, runtime/client hardening, cloud-signed CI/CD, bilingual documentation overhaul, standalone repository migration, and ongoing iterations have been **handed over to Google Antigravity + Gemini 4 Neon (XHigh)**. AI assistance, static checks, and passing tests never substitute for independent security review and physical device testing. **The latest formal release is `v2.1.0` (`versionCode 20100`, package `io.github.skydomainedge.focusweave`)—rules are off by default; enable selectively and keep a rollback path.**

<a id="showcase"></a>
## Interface Preview

<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/assets/en/mobile-strip-dark.webp">
    <source media="(prefers-color-scheme: light)" srcset="docs/assets/en/mobile-strip-light.webp">
    <img alt="FocusWeave Per-App Audio Focus Four-Step UI Workflow" src="docs/assets/en/mobile-strip-light.webp" width="100%">
  </picture>
</p>

<a id="features"></a>
## Features

<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/assets/en/bento-grid-dark.webp">
    <source media="(prefers-color-scheme: light)" srcset="docs/assets/en/bento-grid-light.webp">
    <img alt="FocusWeave Precision Focus Engine and Safety Gates Technical Matrix" src="docs/assets/en/bento-grid-light.webp" width="100%">
  </picture>
</p>

- **Per-App Audio Focus Arbitration (No Global Kill Switch)**
  - **Incoming protection**: Independently toggle **ignore permanent loss (`GAIN`)**, **ignore transient interruption (`TRANSIENT`)**, and choose among three **ducking policies (`SYSTEM` / `IGNORE` / `APP_CALLBACK`)** per app;
  - **Source allowlisting (`sources`)**: Restrict incoming protection by real package name and full UID (up to 32 sources per rule). **An empty source list means all eligible ordinary-media and notification-usage sources**; clearing the list or deselecting the final item requires an explicit confirmation dialog;
  - **Outgoing courtesy (`polite`)**: Allow a configured app to yield to other playing media whenever it requests ordinary media focus. Outgoing `polite` takes precedence over incoming rules and is not restricted by `sources`.
- **Strict Safety Gates & Identity Verification**
  - **Safety paths always pass through**: Phone calls, VoIP, alarms, navigation, `CONTENT_TYPE_SPEECH`, `GAIN_TRANSIENT_EXCLUSIVE`, focus locks, `forceDuck`, external `AudioPolicy` / AAOS, and sessions already in loss or fade limbo are always left to Android;
  - **Anti-spoofing & strict config codec**: Only ordinary app UIDs (`appId 10000–19999`) are eligible; same-UID, cross-user, and shared-UID packages are rejected (the source picker also blocks shared-UID additions). Remote configuration uses strict Schema 1 JSON validation, zero hot-path I/O, per-rule identity-mismatch isolation without affecting other valid rules, atomic rollback on install failure, and permanent fail-open `disarm` on runtime contract errors;
  - **Preserves Android 15+ focus eligibility**: `requestAudioFocus` is never hooked, keeping upstream top-app / foreground-service (FGS) eligibility enforcement intact for `targetSdk >= 35` apps.
- **Zero DSP / Low-Level Audio Intrusion**
  - Never mounts or overlays `audio_effects`, `soundfx`, or `audio_policy`, never creates or hijacks `AudioEffect`, never alters PCM, player volume, `VolumeShaper`, or media stream volume, and never restarts or kills `audioserver`;
  - Architecturally separated from software DSP modules such as ViPER4Android (physical-device coexistence testing is still pending; see [DSP Boundaries](./docs/en/DSP_COMPATIBILITY.md)).
- **Material 3 Expressive Client UI**
  - Built purely on official Jetpack Compose Material 3 `1.5.0` (`MaterialExpressiveTheme` dynamic light/dark colors, adaptive `NavigationBar` / `NavigationRail`, dynamic grouped corner shapes, reciprocal horizontal tab slide, and hierarchical parallax motion);
  - O(N) app scanning, package-event-evicted bounded LRU icon cache (`AppIconCache`) & 48-entry bounded `AppMemoriesSaver`, live `ANIMATOR_DURATION_SCALE` reduced-motion observation, inert exit-route input/TalkBack isolation, and complete bilingual resources (English displays **FocusWeave**; Simplified Chinese displays **焦点织控**).

---

<a id="compatibility-status"></a>
## Support Scope & Verification Status

| Target Range | Code Profile / Gate | Static Verification | Physical Device Status |
| --- | --- | --- | --- |
| **Android 12L–14 (API 32–34)** | `API32_34_STABLE_LOSS`, master switch + valid rules | Offline AOSP source assertions pass | Untested |
| **Android 15–16 (API 35–36)** | `API35_36_RETAINS_TOP_FGS_ELIGIBILITY`, keeps top/FGS chain | Offline AOSP loss & eligibility assertions pass | Limited `preview.3` API 36 single-device log evidence (Spotify / Bilibili ordinary `GAIN`); **probe-free `v2.1.0` and full matrix pending independent regression** (Debug P0 telemetry & host oracle tools available) |
| **Android 17 (API 37)** | `API37_EXPERIMENTAL_UNVERIFIED`, **passthrough by default**; requires explicit `experimental37` opt-in + full contract match | No local AOSP release source baseline | Untested (not claimed stable) |
| **DSP Coexistence / Safety Paths / ARMv7a / UI** | Zero audio-layer intrusion; standalone dual-ABI builds | Static audit + zero-telemetry Release DEX gate + 1109 contracts + JVM unit tests | Full physical-device acceptance still pending (see [Compatibility Matrix](./docs/en/COMPATIBILITY.md)) |

> [!WARNING]
> **Boot-Time Notes & Operational Boundaries**  
> 1. On `v2.0.0` (Android 16 hardware), one boot-time `RECEIVER` registration `NullPointerException` was observed and recovered after ~30 seconds. **`v2.0.1` ships `ServiceManager` readiness checks and bounded exponential backoff (`1s → 16s`) verified by production `PolicyRuntimeTest`**, while cross-device cold-boot physical regression is still pending.  
> 2. **Rules affect only subsequent focus events** and never forcibly resume paused or faded playback. "Submitted to the framework" in the UI confirms only remote-preference commit and interface-local cache consistency—not `system_server` receipt or audible output verification.

---

<a id="architecture"></a>
## Architecture & Layer Boundaries

FocusWeave separates its **Android-free pure policy kernel**, **strict `system_server` reflection hook layer**, and **Compose client UI** into clean boundaries (P0 debug telemetry is also strictly compile-time isolated between `src/debug` and `src/release`, leaving zero telemetry classes or strings in Release APKs):

```mermaid
flowchart TB
    subgraph APP["App Process (Configuration & UI)"]
        UI["Compose M3E UI\nMainActivity · OverviewScreens · AppScreens · WeaveComponents · AppIconCache"]
        PURE_UI["Pure Java UI Helpers\nRouteMotion · SourceSelection"]
        REPO["FocusRepository (IO + Mutex) · RepositoryRules\nLocal focusweave_local · O(N) PM Scan · Pkg Eviction · XposedService Sync"]
        UI --> PURE_UI
        UI --> REPO
    end

    subgraph KERNEL["Shared Policy Kernel (policy/, Zero Android Runtime Deps)"]
        CORE["PolicySnapshot (Schema 1) · JsonSyntax · ConfigCodec · FocusPolicy"]
    end

    subgraph SYS["system_server Process (Hook & Enforcement)"]
        HOOK["FocusModule (libxposed API 102)\nDual Hooks: handleFocusLossFromGain + frameworkHandleFocusLoss"]
        ACCESS["FocusAccess (Strict Method/Field Reflection Contract)"]
        RUNTIME["PolicyRuntime (Single HandlerThread)\nBoot Readiness Backoff · Multi-User PM Verify · 30s Zero-Flicker Refresh / 60s Expiry"]
        DIAG["FinalDiagnostics (Bounded Throttled Sync Failure Sink)"]
        HOOK --> ACCESS
        HOOK --> RUNTIME
        HOOK --> DIAG
    end

    REPO -. "RemotePreferences: focusweave / snapshot" .-> RUNTIME
    REPO --> CORE
    RUNTIME --> CORE
    HOOK --> CORE
```

### Module & Package Overview

| Directory / Layer | Language & Runtime | Responsibilities |
| --- | --- | --- |
| `app/.../policy/` | Pure Java 17 (zero Android deps) | `PolicySnapshot`, `JsonSyntax`, `ConfigCodec`, and pure in-memory `FocusPolicy` safety gates & per-rule identity isolation |
| `app/.../hook/` | Java 17 (`libxposed 102`) | `FocusModule` dual-hook pairing, `FocusAccess` exact reflection contract, `PolicyRuntime` zero-flicker refresh & boot backoff, `FinalDiagnostics` |
| `app/.../data/` | Kotlin (`Coroutines`) | `Models` (localized `SnapshotValidationException`), pure `RepositoryRules`, and `FocusRepository` local authority + remote submission |
| `app/.../ui/` | Kotlin (Compose) + Pure Java | Five-screen M3E UI, `AppIconCache` (96-entry LRU + package eviction), 48-entry bounded `AppMemoriesSaver`, `RouteMotion` & `SourceSelection` |
| `app/src/{debug,release}/` | Java 17 + Kotlin | Compile-time variant isolation: `src/debug` provides bounded async P0 telemetry & read-only debug panel; `src/release` uses R8-stripped no-op stubs (zero DEX residue) |
| `app/src/test/`, `tests/` & `tools/` | Java / Kotlin / Python / Shell | Pure JDK backend/runtime/telemetry tests, client JVM Kotlin/JUnit tests, offline AOSP API 32–36 assertions, UI/i18n/doc contracts, strict DEX verifier & host P0 oracle tools |

---

<a id="quick-start"></a>
## Quick Start

### Prerequisites

- **OS**: Android 12L or newer (`API 32+`; `API 37` is passthrough-only by default and experimental).
- **Xposed Framework**: An LSPosed build supporting **Modern Xposed API 102**.

### Download a Standalone APK (Pick One)

Download one APK matching your system's supported app ABI from [GitHub Releases](https://github.com/Skydomainedge/FocusWeave-Xposed/releases) (each release includes `SHA256SUMS` and `build-receipt.json` verification receipts):

| File Suffix | Target Platform | Notes |
| --- | --- | --- |
| `arm64-v8a.apk` | Android supporting 64-bit ARM apps | Recommended for most modern devices |
| `armeabi-v7a.apk` | Android supporting 32-bit ARM apps | Match supported app ABI, not just CPU spec |

> [!TIP]
> Both APKs share the exact same package name (`io.github.skydomainedge.focusweave`), version, and signing certificate—**install either one, never both** (standalone builds, not split-install bundles). No `x86` / `x86_64` APK is included. If migrating from `v2.0.x` (`io.github.focusweave`), uninstall the older package first before installing `v2.1.0`.

### Four-Step Setup

1. **Install & enable**: Install the APK and enable **FocusWeave** in an LSPosed manager supporting **Modern API 102** (do **not** run legacy global focus-bypass modules alongside it).
2. **Select the right scope & reboot**: Check **`system` (`system_server`)**—**not `android`**, and do not check individual media apps. Save and **reboot manually**.
3. **Configure rules**: Open FocusWeave → **Apps** → configure incoming protection, ducking, and sources for your player (or enable outgoing courtesy on an interrupting app) → turn on the per-app switch → return to **Overview** and enable **Local rule control**.
4. **Verify real playback**: Confirm the submission status in Overview, check LSPosed logs (`Hooks installed` on clean load), and verify with actual playback transitions. For recipes and troubleshooting, see [User Guide](./docs/en/USER_GUIDE.md).

<details>
<summary><b>Quick Reference: Gain Matrix, Safety Gates & Schema 1 Bounds</b></summary>

#### Gain Handling Matrix (Evaluated Only After All Safety Gates Pass)
| Incoming Request (`incomingGain`) | Default | Configurable Policy |
| --- | --- | --- |
| `1` (`AUDIOFOCUS_GAIN`) | `SYSTEM` | Loser `ignoreGain` → `KEEP_LOSER` |
| `2` (`AUDIOFOCUS_GAIN_TRANSIENT`) | `SYSTEM` | Loser `ignoreTransient` → `KEEP_LOSER` |
| `3` (`AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK`) | `SYSTEM` | Loser `duck`: `SYSTEM` / `IGNORE` / `APP_CALLBACK` |
| `4` (`AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE`) | **Always passthrough** | Cannot be overridden by any rule, `polite`, or experimental flag |

- **Precedence**: Enabled outgoing `polite` on the winner wins first (`KEEP_LOSER`, ignoring `sources`); otherwise the loser's enabled rule and `sources` list apply.
- **Unconditional Safety Passthrough**: Calls, VoIP, alarms, navigation, `CONTENT_TYPE_SPEECH`, usages outside `MEDIA`/`GAME` (winner also permits ordinary `USAGE_NOTIFICATION`), `forceDuck`, focus locks, nonzero `AudioAttributes` flags, external `AudioPolicy`, same UID, cross-user, non-`10000–19999` UIDs, shared UIDs, and pre-existing loss or fade limbo.
- **Schema 1 Limits**: Max `128` rules, `32` unique sources per rule, `255`-char package names, `65536`-char JSON payload in remote preference `focusweave / snapshot`.

</details>

---

<a id="build-from-source"></a>
## Build & Test from Source

`vendor/maven/` pins `libxposed 102.0.0` AARs and POM metadata; the first local build fetches remaining AndroidX / Kotlin dependencies from Google Maven and Maven Central. Full cross-platform instructions and the GitHub Actions cloud-signing release pipeline are documented in [Development Guide](./docs/en/DEVELOPMENT.md).

| Toolchain / Dependency | Pinned Version |
| --- | --- |
| JDK / Gradle Wrapper | `21` (JVM 17 bytecode target) / `9.5.0` |
| Android Gradle Plugin | `9.3.1` |
| Kotlin / Compose Compiler | `2.4.21` |
| Android SDK / Build Tools | `compileSdk 37` (`android-37.0`) / `37.0.0` |
| Compose UI / Material 3 | `1.12.0` / `1.5.0` |
| `io.github.libxposed` API / Service | `102.0.0` |

```sh
# 1. Static contracts, offline AOSP assertions, host P0 tool self-tests & bilingual doc-link checks
python3 -E tests/verify-aosp.py
python3 -E tests/verify-ui.py
python3 -E tests/test_p0_tools.py
python3 -E tools/verify_docs.py

# 2. Pure JDK backend/codec/hook/production PolicyRuntime/Debug telemetry/UI-logic tests (auto-detects android-37.0)
sh tests/run-tests.sh

# 3. Client JVM Kotlin/JUnit tests, unsigned dual-ABI Debug/Release builds & lint (use .\gradlew.bat on Windows)
./gradlew :app:testDebugUnitTest :app:assembleDebug :app:assembleRelease :app:lintDebug

# 4. Static APK / Release zero-telemetry DEX verifier (keep Python assertions enabled; do not pass -O)
python3 tools/verify_apk.py app/build/outputs/apk/release/*.apk
python3 tools/verify_apk.py --allow-debug-telemetry app/build/outputs/apk/debug/*.apk
```

`:app:assembleRelease` automatically falls back to unsigned dual-ABI APKs when no signing environment variables are set locally. Continuous verification runs via [`.github/workflows/ci.yml`](./.github/workflows/ci.yml), and official releases are built, signed ephemerally from GitHub Secrets, verified with `apksigner verify` + 16 KB `zipalign`, and published draft-first by [`.github/workflows/release.yml`](./.github/workflows/release.yml).

---

<a id="roadmap"></a>
## Roadmap

- [x] **Modern API 102 Core Rewrite**: Dual `FocusRequester` hooks with exact reflection contracts, `ExceptionMode.PASSTHROUGH`, strict Schema 1 codec, offline AOSP API 32–36 assertions, and pure JDK test suite
- [x] **Limited Device Log Verification & Probe Removal (`preview.3`–`preview.4`)**: Single-device Android 16 core `GAIN` evidence, complete removal of temporary probe code, formal bounded `FinalDiagnostics`, and `tools/verify_apk.py`
- [x] **Material 3 Expressive Five-Screen UI & Motion (`preview.5`–`preview.8`)**: Dynamic theming, adaptive rail/bar, grouped corner shapes, reciprocal tab slide, live reduced-motion observer, inert exit isolation, and single-language localized app naming
- [x] **Initial Formal Release & Documentation Overhaul (`v2.0.0`)**: Standalone ARM64/ARMv7a packages, draft-first release workflow, single-source-of-truth docs, and bilingual README portal
- [x] **Runtime Hardening, Client Unit Tests & `v2.0.1` Maintenance Release (Phases 3 & 4)**:
  - GitHub Actions 4-stage CI + ephemeral Secrets cloud-signing release pipeline and `.gitattributes` (LF);
  - Zero-flicker `PolicyRuntime` 30s periodic refresh, boot-time `ServiceManager` readiness check + exponential backoff, per-rule identity isolation, and production `PolicyRuntimeTest`;
  - Shared-UID source blocking, O(N) scan, package-event-evicted `AppIconCache` LRU, 48-entry bounded `AppMemoriesSaver`, unified wide margins, localized `Models.kt` validation errors, and pure JVM Kotlin/JUnit client test suite;
  - Compile-time isolated Debug-only P0 telemetry & host oracle toolchain (with strict Release zero-leakage DEX verification), 1:1 `docs/zh/` & `docs/en/` mirrors, bilingual dual-theme README showcase visuals, and the formal **`v2.0.1`** release.
- [x] **Standalone Repo Migration, Personal Namespace & GPLv3 (`v2.1.0`)**: Detached cleanly from legacy fork into standalone `Skydomainedge/FocusWeave-Xposed`, renamed package to `io.github.skydomainedge.focusweave` (directly compliant with `Xposed-Modules-Repo` auto-verification), adopted standard `GNU GPLv3 (GPL-3.0-or-later)` with SPDX headers across all sources, and refreshed dual-theme visuals.
- [ ] **Upcoming Priorities (see [`docs/en/ROADMAP.md`](./docs/en/ROADMAP.md))**:
  - **P0 Physical-Device Regression**: Probe-free `v2.1.0` audible & cold-boot testing (with optional Debug P0 collector/oracle), gain 2/3/`APP_CALLBACK`/safety paths, ARMv7a, cross-ROM, 4-state DSP coexistence, and TalkBack/RTL/200%-font UI validation.

---

<a id="documentation"></a>
## Documentation

> Complete English documentation lives under [`docs/en/`](./docs/en/), cleanly separated from Simplified Chinese documentation under [`docs/zh/`](./docs/zh/).

| Document | Audience | Summary |
| --- | --- | --- |
| [User Guide & FAQ](./docs/en/USER_GUIDE.md) | Users | Setup, scope troubleshooting, real-world recipes, switch semantics, and FAQ |
| [Audio Focus Design](./docs/en/AUDIO_FOCUS_DESIGN.md) | Architects / Devs | Dual-hook sequence, safety gates, runtime lifecycle, and engineering boundaries |
| [UI Architecture](./docs/en/UI_ARCHITECTURE.md) | Architects / Devs | M3E visual system, state ownership, motion topology, exit isolation, and i18n |
| [Compatibility & Verification](./docs/en/COMPATIBILITY.md) | Users / Testers | API 32–37 matrix, AOSP evidence, test boundaries, and regression checklist |
| [DSP Coexistence Boundaries](./docs/en/DSP_COMPATIBILITY.md) | Power Users / Devs | ViPER4Android / ViPERFX_RE static audit, hard constraints, and coexistence matrix |
| [Debug P0 Telemetry Guide](./docs/en/DEBUG_TELEMETRY.md) | Testers / Devs | Compile-time isolated Debug telemetry, `FW_P0_V1` schema, and host oracle tools |
| [Development & Release Guide](./docs/en/DEVELOPMENT.md) | Contributors | Toolchain baseline, local build/test commands, CI gates, and cloud-signing releases |
| [Roadmap](./docs/en/ROADMAP.md) | Everyone | Completed milestones and P0–P3 engineering priorities |
| [Changelog (ZH)](./CHANGELOG.md) | Everyone | `v2.1.0`, `v2.0.1`, `v2.0.0` history (linking [v2.1.0](./docs/releases/v2.1.0.md) / [v2.0.1](./docs/releases/v2.0.1.md) / [v2.0.0](./docs/releases/v2.0.0.md) Release Notes) |
| [Historical Archive (ZH)](./docs/archive/README.md) | Audit / Provenance | Preserved `preview.3`–`preview.8` and `v2.0.0` process records |

---

<a id="ai-collaboration"></a>
## Development Background & AI Collaboration

- **Vibe Coding Origin & Maintainer Responsibility**: FocusWeave began as part of the maintainer's **Vibe Coding learning journey** into Android audio focus internals, Modern Xposed (API 102), and Jetpack Compose M3E engineering. The maintainer defines goals, reviews trade-offs, and bears full responsibility for releases and maintenance.
- **Multi-Agent Collaboration Handover Chain**:
  - **Phase A · Core Engineering & `v2.0.0` Release (`preview.1` → `v2.0.0`)**: Source research, implementation, testing, analysis, and release preparation were assisted by the **Eta Agent platform** on Android using the **`gpt-6.1-sol`** provider model configuration (not inferring a specific backend deployment version). `v2.0.0` APKs were compiled inside an **Eta Debian chroot** on ARM64 Android (with select x86_64 Android build tools wrapped via QEMU—a build-host detail only, not a runtime dependency).
  - **Phase B · Project Audit, Engineering Hardening & `v2.0.1+` Evolution (`v2.0.1` onward)**: Comprehensive codebase auditing, runtime and client hardening, GitHub Actions cloud-signed CI/CD, Debug P0 telemetry tooling, 1:1 bilingual documentation separation, dual-theme README visual showcase, and standalone migration (`FocusWeave-Xposed` / `io.github.skydomainedge.focusweave` / `GPLv3` / `v2.1.0`) have been carried out by **Google Antigravity + Gemini 4 Neon (XHigh)**.
- **Engineering Guardrails & Honest Boundaries**: To counter the inherent limits of manual and AI-assisted development, the repository maintains pure JDK backend/codec/hook/`PolicyRuntime` unit & fuzz tests, client JVM Kotlin/JUnit tests, offline AOSP API 32–36 source assertions, UI/i18n/doc-link checks, and strict Release zero-telemetry DEX + 16 KB alignment verification. Still, **AI assistance, passing static checks, and documentation never replace independent security audits and physical-device verification**.

---

<a id="contributing"></a>
## Contributing

- **Filing Issues**: Open a [GitHub Issue](https://github.com/Skydomainedge/FocusWeave-Xposed/issues) with your Android / ROM version, LSPosed and API version, package names, rule settings, reproduction steps, and expected vs. actual results. Scrub logs before sharing—**never post tokens, private keys, signing files, track titles, or media URLs**.
- **Pull Requests**: Small, focused PRs are welcome; keep UI, focus-policy, and permission/build changes separate. Report source/JDK tests, static APK verification, and real-device results independently without conflating layers.

---

<a id="attribution-license"></a>
## Credits & License

### Open-Source Credits
- Thanks to [`libxposed`](https://github.com/libxposed) (API / Service / Interface 102.0.0) and Google AndroidX / Jetpack Compose Material 3. See [THIRD_PARTY_NOTICES.md](./THIRD_PARTY_NOTICES.md) for full provenance and checksums.

### License (GNU GPLv3)

```text
FocusWeave — Per-App Android Audio Focus Orchestrator
Copyright (C) 2026 Skydomainedge

This program is free software: you can redistribute it and/or modify
it under the terms of the GNU General Public License as published by
the Free Software Foundation, either version 3 of the License, or
(at your option) any later version.

This program is distributed in the hope that it will be useful,
but WITHOUT ANY WARRANTY; without even the implied warranty of
MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
GNU General Public License for more details.
```

This project is licensed under the **GNU General Public License v3.0 or later (`GPL-3.0-or-later`)**—see [LICENSE](./LICENSE). Third-party dependencies (Apache-2.0) and `tests/aosp/` reference snapshots follow their respective upstream licenses.
