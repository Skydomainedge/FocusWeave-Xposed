# FocusWeave Roadmap

[简体中文](../zh/ROADMAP.md) · **English**

> **Current baseline**: `v2.0.1` (`versionCode 20009`, standalone `arm64-v8a` and `armeabi-v7a` APKs built and released via GitHub Actions 4-stage CI and cloud-signing release pipeline).  
> This document tracks completed milestones and remaining engineering priorities. Historical `preview` records are archived under [docs/archive/](../archive/README.md).

---

## Completed Milestones (Through `v2.0.0`)

- [x] **Modern API 102 Core Rewrite**: Built on `libxposed 102.0.0` with `system`-scoped dual hooks (`handleFocusLossFromGain` / `frameworkHandleFocusLoss`), exact reflection contracts, `ExceptionMode.PASSTHROUGH`, strict Schema 1 JSON codec, pure JDK test suite (`PolicyTest` / `CodecTest` / `HookFlowTest` / `DiagnosticsTest`), and offline AOSP API 32–36 source assertions.
- [x] **Limited Device Log Verification & Probe Removal (`preview.3` → `preview.4`)**: Captured single-device Android 16 (API 36) core `GAIN` & passthrough log evidence, removed all temporary probe classes/toggles, retained bounded synchronous `FinalDiagnostics`, and introduced static DEX verification (`tools/verify_apk.py`).
- [x] **Material 3 Expressive Five-Screen UI & Motion (`preview.5`–`preview.8`)**: Delivered dynamic light/dark theming, adaptive `NavigationBar` / `NavigationRail`, dynamic grouped corner shapes, reciprocal horizontal tab slide, hierarchical parallax motion, live `ANIMATOR_DURATION_SCALE = 0` observation, inert exit isolation, source-clear confirmation dialog, and single-language localized naming (**FocusWeave** / **焦点织控**).
- [x] **Initial Formal Release & Documentation Modernization (`v2.0.0`)**: Standalone `arm64-v8a` and `armeabi-v7a` packages, draft-first verified release workflow, single-source-of-truth documentation restructure, archive isolation, and bilingual README portal.

---

## Ongoing & Upcoming Priorities

### P0 · Physical-Device Regression & Acceptance (Highest Priority)

- [ ] **Probe-free audible & runtime regression**: Verify real dual-stream audio and stability independently on probe-free builds rather than carrying over `preview.3` log evidence.
- [ ] **Full focus & safety scenario matrix**: Cover `gain 2` (transient), `gain 3` (`SYSTEM` / `IGNORE` / `APP_CALLBACK`), `gain 4` exclusive passthrough, calls/VoIP/alarms/navigation/speech/`forceDuck`, API 35–36 background FGS eligibility, Bluetooth routing transitions, and ARMv7a hardware.
- [ ] **4-state DSP coexistence testing**: Complete physical-device comparison across Baseline / FocusWeave-only / DSP-only (ViPER legacy/AIDL) / Both per [DSP_COMPATIBILITY.md](DSP_COMPATIBILITY.md).
- [ ] **Physical-device UI & accessibility acceptance**: Verify dynamic theming, 200% font scaling, long English wrapping, RTL / pseudolocales, TalkBack, physical keyboard traversal, split-screen vs. wide `NavigationRail`, IME back-order, horizontal tab-slide reversals, live animator-scale `0` toggling, and launcher adaptive/monochrome icon masks.

### P1 · Backend Runtime Stability Hardening (Code & Unit Tests Done; Cold-Boot Device Retest Pending)

- [x] **Eliminate boot-time `RECEIVER` registration NPE race**: Added `ServiceManager.checkService("activity" / "package")` readiness probing and bounded exponential backoff (`1s → 2s → 4s → 8s → 16s`) in `PolicyRuntime`, resetting `preferences` only on `Stage.PREF` failures (covered by `PolicyRuntimeTest`).
- [x] **Eliminate 30-second periodic refresh policy flicker**: Split `invalidateAndReload()` (immediate clear on preference/package changes) from `periodicRefresh()` (keeps unexpired snapshot live during background PM verification and swaps atomically via `generation`).
- [x] **Single-rule identity isolation**: `FocusPolicy.Verified` retains strict unique-UID enforcement and shared-UID exclusion while isolating only individual unverified rules via throttled `FinalDiagnostics.Stage.RULE_ISOLATED`, leaving all other valid rules active.

### P2 · Client Consistency, Performance & Polish (Completed)

- [x] **Block & explain shared-UID candidates in Trigger sources**: Synchronized `SourceSelection`, `SourcesScreen`, and `FocusRepository.updateRule()` with backend shared-UID exclusion while keeping legacy saved entries removable.
- [x] **Layout consistency & complete localization**:
  - Unified `OverviewScreen` and `GuideScreen` wide-screen horizontal margins (`32.dp` at `>= 840.dp`) with `AppScreens`;
  - Distinguished `SDK == 37` (experimental) vs. `SDK > 37` (unsupported) in Overview technical parameters;
  - Replaced hardcoded Chinese exceptions in `Models.kt` with typed `SnapshotValidationException` / `SnapshotError` mapped to bilingual resources, and consolidated duplicate block-reason logic into `BlockReason`.
- [x] **Scan & icon performance**: Replaced N per-app `getPackagesForUid()` IPCs in `FocusRepository.scanLocked()` with single-pass O(N) UID grouping; moved `AppAvatar` decoding to async `Dispatchers.IO` backed by a 96-entry `LruCache`.

### P3 · Engineering Infrastructure & Cross-Platform Automation (Completed)

- [x] **Documentation Phases 1 & 2**: Archived historical process records, established single-source-of-truth technical specs, rewrote `README.md` / `README_EN.md`, and created user/development/changelog docs.
- [x] **Cross-platform tooling & GitHub Actions CI/CD (Phase 3)**: Added `.gitattributes` (LF), repaired the corrupted POSIX `gradlew` script, decoupled `verify-ui.py` from legacy preview.4 byte hashes with explicit UTF-8, standardized SDK auto-detection in `run-tests.sh`, added `tools/verify_docs.py`, upgraded `buildToolsVersion = '37.0.0'` with conditional env signing, and launched `.github/workflows/ci.yml` and `.github/workflows/release.yml`.
- [x] **Client boundary hardening & Debug-only P0 telemetry toolchain (Phase 4)**:
  - Extracted `AppIconCache` with package-update eviction and epoch guards, and capped `AppMemoriesSaver` at 48-entry LRU;
  - Extracted pure Kotlin `RepositoryRules.kt` and wired pure-JVM Kotlin/JUnit unit tests (`ModelsTest`, `FocusRepositoryRulesTest`, `ClientBoundaryTest`, `DebugClientLogTest`) into `ci.yml` and `release.yml`;
  - Delivered compile-time isolated `FocusTelemetry` (`src/release` no-op stubs pruned to zero DEX residue; `src/debug` bounded non-blocking queue emitting `FW_P0_V1` JSONL), Debug-only read-only UI diagnostics card, strict `tools/verify_apk.py` zero-leak gating, host P0 collection/oracle tools (`tools/collect_p0_log.py`, `tools/analyze_p0_session.py`), and [DEBUG_TELEMETRY.md](DEBUG_TELEMETRY.md).
- [x] **Full English documentation parity**: Separated detailed docs cleanly into `docs/zh/` and `docs/en/` (zero language mixing in directories) with 1:1 mirror coverage across all 8 detailed guides and automated parity checks in `tools/verify_docs.py`.
