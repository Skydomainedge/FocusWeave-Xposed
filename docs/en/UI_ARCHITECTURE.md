# FocusWeave UI Architecture & Interaction Specification

[简体中文](../zh/UI_ARCHITECTURE.md) · **English**

> This document is the **single source of truth** for FocusWeave's client UI, authored directly from `app/src/main/java/io/github/skydomainedge/focusweave/{ui,data}/`, `app/src/main/res/`, and `tests/verify-ui.py`. Historical `preview.5`–`preview.8` incremental records are archived under [docs/archive/](../archive/README.md).

---

## 1. Technical Baseline & Design Boundaries

- **Official UI toolchain**: Built purely on public Google AndroidX Jetpack Compose and Material 3 APIs, without third-party M3E wrappers or external navigation libraries:
  - Kotlin / Compose Compiler `2.4.21`
  - Compose UI / Foundation `1.12.0`
  - Compose Material 3 `1.5.0` (public `MaterialExpressiveTheme` and `MaterialTheme.motionScheme`)
- **Dynamic color**: On `minSdk 32`, `MainActivity` drives `MaterialExpressiveTheme` directly with `dynamicDarkColorScheme(context)` / `dynamicLightColorScheme(context)` and avoids hardcoding business color literals.
- **Opt-In discipline**: File-level `@file:OptIn` is prohibited; narrow `@OptIn(ExperimentalMaterial3Api::class, ...)` annotations are confined to `MainActivity` and `WeaveMotion`, with zero reliance on decorative experimental APIs such as `ExperimentalMaterial3ExpressiveApi`.
- **Honest status reporting**: The UI distinguishes strictly between **local configuration**, **framework-interface commit + local cache consistency**, **`system_server` consumption**, and **audible playback behavior**—never fabricating a "Hook active" meter or a volume-percentage slider.

---

## 2. Information Architecture & State Ownership

### 2.1 Five-Screen Hierarchy & Route Model

The app uses **3 top-level destinations + 2 drill-down screens** with no external navigation dependency. `MainActivity` owns the single immutable route value `RootRoute(page: Int, selected: String?, sources: Boolean)`:

```mermaid
flowchart LR
    T0["Tab 0: Overview\nOverviewScreen (depth=0)"]
    T1["Tab 1: Apps\nAppsScreen (depth=0)"]
    T2["Tab 2: Guide\nGuideScreen (depth=0)"]
    D1["Rule detail\nRuleDetailScreen (depth=1)"]
    D2["Trigger sources\nSourcesScreen (depth=2)"]

    T0 <-->|"Reciprocal horizontal slide (TAB)"| T1
    T1 <-->|"Reciprocal horizontal slide (TAB)"| T2
    T0 -. "Manage apps button" .-> T1
    T1 <-->|"Hierarchical push/pop (FORWARD / BACK)"| D1
    D1 <-->|"Hierarchical push/pop (FORWARD / BACK)"| D2
```

| Screen | Source Entry | Core Responsibilities |
| --- | --- | --- |
| **Overview** | `OverviewScreens.kt` → `OverviewScreen` | Hero master switch (`primaryContainer`), enabled/configured rule counts, framework connection & submission status, expandable technical parameters (Android/API, runtime route distinguishing `SDK == 37` vs `SDK > 37`, verbatim scope, `revision`/`syncedRevision`, scan count, API 37 opt-in switch), safety summary, and Debug-only collapsible P0 diagnostics panel |
| **Apps** | `AppScreens.kt` → `AppsScreen` | Live name/package/UID search, system-app toggle, grouped dynamic-corner lists split into **Configured** and **Other apps**; retains previous list while scanning or on scan errors |
| **Rule detail** | `AppScreens.kt` → `RuleDetailScreen` | Full package/UID/`targetSdk` identity block, per-app enable switch, incoming protection (permanent loss, transient loss, 3-way ducking radio group, trigger sources entry), outgoing courtesy switch, and expandable identity & safety details |
| **Trigger sources** | `AppScreens.kt` → `SourcesScreen` | Real package/UID source selection (cap 32), explicit "empty list = all eligible sources" semantics, shared-UID/same-UID blocking with reasons, and an independent removable group for saved-but-unavailable packages |
| **Guide** | `OverviewScreens.kt` → `GuideScreen` | Three-step quick start, incoming/outgoing option semantics, safety boundaries, and expandable saving/limits/identity/compatibility/DSP details |

### 2.2 State Persistence, Adaptive Layout & Back Priority

- **Single business data source**: The `FocusRepository` singleton serializes local `focusweave_local` commits, O(N) UID-grouped PM scans, and `XposedService` remote submissions on `Dispatchers.IO + Mutex`, exposing immutable `StateFlow<UiState>`. `MainActivity.onResume()` and package-change broadcasts trigger `repository.refresh()`.
- **Hoisted route & scroll state**:
  - `MainActivity` owns `page`, `selected`, `sources`, `appQuery`, and `appSystem` via `rememberSaveable`;
  - Top-level destinations keep independent `LazyListState` instances (`overviewScroll` / `appScroll` / `guideScroll`);
  - Drill-down screens persist per-package `AppUiMemory(query, system, detailScroll, sourceScroll)` via a bounded 48-entry LRU `AppMemoriesSaver` alongside `rememberSaveableStateHolder` keyed by `route.key`.
- **Window-aware adaptive navigation**:
  - Switches between narrow `NavigationBar` and wide `NavigationRail` at `WeaveLayout.railThreshold = 840.dp` (measured via `BoxWithConstraints`); both share the same `page` state and render only at `route.depth == 0`.
  - Content width is capped at `WeaveLayout.readingWidth = 840.dp`, with a single `.consumeWindowInsets(padding).imePadding()` inset owner inside the `Scaffold` content container.
- **Back priority**: Standard `BackHandler` resolves in strict order: **dismiss IME & clear focus (if IME visible) → exit Trigger sources → exit Rule detail → hand back to Android** (no custom predictive-back progress animation).

---

## 3. Visual System, Component Contracts & Icons

### 3.1 Official Material Roles vs. Product Layout Constants

| Dimension | Ownership | Current Implementation |
| --- | --- | --- |
| Color / Typography / Shapes | Public Material 3 1.5.0 roles | `MaterialTheme.colorScheme`, `MaterialTheme.typography`, `MaterialTheme.shapes` |
| Layout metrics | Product choices (`WeaveLayout`) | `gutter = 20.dp`, `wideGutter = 32.dp`, `sectionGap = 24.dp`, `itemGap = 12.dp`, `inset = 16.dp`, `rowMinimum = 64.dp`, `readingWidth / railThreshold = 840.dp` |
| Minimum touch targets | Android guideline + product reserve | Interactive rows `>= 64.dp` (above 48dp minimum), icon/text buttons `>= 48.dp` |

> [!NOTE]
> **Unified responsive horizontal margins**: All five screens (`OverviewScreen`, `GuideScreen`, `AppsScreen`, `RuleDetailScreen`, and `SourcesScreen`) inspect `BoxWithConstraints` available width and switch uniformly between `WeaveLayout.wideGutter (32.dp)` at `>= WeaveLayout.railThreshold (840.dp)` and `WeaveLayout.gutter (20.dp)` on narrower panes.

### 3.2 Grouped Row Shapes & Shared Components

- **Dynamic grouped corners (`GroupedRowShape.kt`)**: `groupedRowShape(index, count)` computes RTL-safe corners (`topStart / topEnd / bottomStart / bottomEnd`) from `MaterialTheme.shapes.large` (outer) and `extraSmall` (inner) across each filtered group:
  - Single item: `large` on all four corners;
  - First item: top `large` / bottom `extraSmall`;
  - Middle item: `extraSmall` on all four corners;
  - Last item: top `extraSmall` / bottom `large`;
  - Rows use `2.dp` spacing; outer `Surface` and inner interactive container share the same clipped silhouette (`.clip(shape)` before `.clickable` / `.toggleable`) so ripples stay bounded.
- **Search capsule (`WeaveComponents.kt` → `SearchField`)**: Uses `CircleShape` with focus-aware border (`1.dp outlineVariant` unfocused, `2.dp primary` focused, animated via `fastEffectsSpec` with `snap()` fallback). `ImeAction.Search` dismisses the keyboard and clears focus without triggering redundant rule writes.
- **Shared component set (`WeaveComponents.kt`)**: `PageTitle`, `SectionTitle`, `GroupSurface`, `SettingSwitch`, `ChoiceRow`, `Notice`, `AppAvatar` (asynchronously decodes visible app icons on `Dispatchers.IO` backed by `AppIconCache`—a 96-entry LRU cache with package-update eviction and epoch guards—clipped to `MaterialTheme.shapes.medium`), `appBlockReason` (exhaustive mapping over `Models.kt`'s `BlockReason` enum), `MetaRow`, `SearchField`, and `StateNotices`.
- **Icons**:
  - Launcher icons use `mipmap-anydpi-v26` adaptive foreground/background layers plus `mipmap-anydpi-v33` `monochrome` layers for Android 13+ themed icons; final outer masks belong to the launcher.
  - In-app logo `drawable/ic_focusweave.xml` carries transparent rounded corners and is never mirrored in RTL; only the directional back arrow `ic_ui_back.xml` sets `autoMirrored="true"`.

---

## 4. Motion Topology, Reduced Motion & Exit Isolation

### 4.1 Route Motion Topology (`RouteMotion.java` + `MainActivity.kt`)

All route and component animations consume public `MaterialTheme.motionScheme` specs (`defaultSpatialSpec`, `defaultEffectsSpec`, `fastEffectsSpec`) rather than hardcoded millisecond durations:

| Topology (`RouteMotion`) | Trigger | Visual Behavior |
| --- | --- | --- |
| `TAB` | Switching top-level tabs at `depth == 0` (Overview / Apps / Guide) | Reciprocal full-viewport horizontal slide (`±width`, RTL-aware) with **no opacity fade** so pages never flash; jumping two tabs still travels one viewport width; top-bar title crossfade keys on `route.depth` so sibling tabs do not restart it |
| `FORWARD` | Apps → Rule detail → Trigger sources | Incoming screen slides from logical `end` + fades in; outgoing screen slides `1/5` width toward logical `start` + fast fades out |
| `BACK` | Trigger sources → Rule detail → Apps | Exact symmetric reverse of `FORWARD` |
| `REPLACE` | Direct jump between unrelated package routes | Pure crossfade without faking parent-child depth |
| `NONE` | Identical route | `EnterTransition.None togetherWith ExitTransition.None` |

- **Disclosures (`WeaveDisclosure`)**: Expandable technical, guide, detail-safety, and bottom-bar sections use `expandVertically / shrinkVertically + fadeIn / fadeOut` wrapping a vertical `Column(spacedBy(16.dp))`; wide `NavigationRail` uses `expandHorizontally / shrinkHorizontally + fade`.

### 4.2 Live Reduced-Motion Observation (`WeaveMotion.kt`)

- Registers a read-only `ContentObserver` on `Settings.Global.ANIMATOR_DURATION_SCALE` alongside `ValueAnimator.areAnimatorsEnabled()`.
- When scale is `0`, system animators are disabled, or reading/observing settings throws `RuntimeException` (including `SecurityException`), `LocalWeaveReduceMotion` conservatively resolves to `true`, switching route transitions to `None / snap`, disclosures to instant show/hide, and search field colors to `snap()`. Non-zero scales remain delegated to Android Compose natively.

### 4.3 Outgoing Input & Accessibility Isolation (`RouteInteraction`)

During animated route transitions, exiting content is completely neutralized so queued taps cannot mutate stale targets:
1. **Accessibility isolation**: Non-current content applies `.clearAndSetSemantics {}` so TalkBack cannot focus exiting nodes;
2. **Pointer shield**: Non-current content overlays a `matchParentSize()` `PointerEventPass.Initial` consumer;
3. **Keyboard & focus shield**: `.onPreviewKeyEvent { !allowed() }` + `.focusProperties { onEnter = { if (!allowed()) cancelFocusChange() } }.focusGroup()`;
4. **Event-time ownership check**: `LocalWeaveInteractionAllowed` re-evaluates `isCurrent(targetRoute)` at callback execution time across master switches, rule switches, radio choices, source checkboxes, clear-confirm dialogs, and navigation items.

---

## 5. Source Selection Safety & Shared-UID Consistency

- **Empty list semantics & broadening guard**: An empty `sources` list means "all eligible ordinary-media and notification-usage sources", not "none". [`SourceSelection.java`](../../app/src/main/java/io/github/skydomainedge/focusweave/ui/SourceSelection.java) guarantees:
  - Re-selecting an already selected item at the 32-source cap stays idempotent and never inverts to deselection;
  - Same-UID and shared-UID apps cannot be added;
  - Deselecting the last item (including rapid queued removals) never writes an empty list silently—only explicitly confirming the `AlertDialog` writes `emptyList()`, while dismissing or canceling writes nothing.
- **Saved unavailable entries**: Uninstalled or scan-absent saved sources stay visible and removable in a separate group, with no automatic package alias substitution.
- **Shared-UID parity**: `SourceSelection.update`, `SourcesScreen`, and `FocusRepository.updateRule()` uniformly block adding shared-UID apps as trigger sources and explain why (while keeping legacy saved entries removable), matching `PolicyRuntime.verify()`.

---

## 6. Internationalization, BiDi & Accessibility

- **Complete bilingual catalogs**: Simplified Chinese (`res/values/`) and English (`res/values-en/`) maintain 100% key and positional-placeholder parity across both `src/main` and `src/debug`, prefixed by area (`fw_`, `ov_`, `al_`, `rd_`, `sp_`, `gd_`, `dt_`, `dbg_`). Hardcoded business text in UI, `FocusRepository.kt`, and `Models.kt` is forbidden and enforced by `tests/verify-ui.py`.
- **Single-language app name**: Displays `焦点织控` in Chinese and `FocusWeave` in English; toolbar `fw_brand` references `@string/app_name` directly so Android resolves the locale automatically without an in-app language switcher.
- **Placeholders, plurals & BiDi**: All formatted strings use explicit positional specifiers (e.g. `%1$d`), all counts use `<plurals>` (`one`/`other` in English, `other` in Chinese), package names and UIDs wrap with `BidiFormatter.getInstance().unicodeWrap(...)` for display only, and technical integers format via `NumberFormat.getIntegerInstance(locale)`.
- **Typed validation errors & block reasons**: [`Models.kt`](../../app/src/main/java/io/github/skydomainedge/focusweave/data/Models.kt) uses `SnapshotValidationException(SnapshotError)` and `BlockReason` so all user-visible error messages localize cleanly across locales.
- **Accessibility semantics**:
  - `SettingSwitch`, `ChoiceRow`, `SourceChoice`, and Overview's master control row each expose a single outer interactive row with the appropriate semantic role (`Role.Switch` / `Role.RadioButton` / `Role.Checkbox`) while inner decorative controls clear duplicate semantics;
  - Ducking radio rows live inside `selectableGroup()`;
  - `PageTitle` and `SectionTitle` mark `heading()`; error `Notice` cards mark `LiveRegionMode.Polite`; disclosure headers expose `stateDescription` for expanded/collapsed states.

---

## 7. Verification Coverage & Physical-Device Boundaries

| Layer | Automated Check | What It Proves | What It Does NOT Prove |
| --- | --- | --- | --- |
| Pure Java UI helpers | `tests/SourceSelectionTest.java`, `tests/RouteMotionTest.java` | Source cap/idempotency/shared-UID guard/broadening safety; route topology & LTR/RTL signs | Compose rendering, touch hitboxes, or frame pacing |
| Kotlin JVM JUnit suite | `app/src/test/`, `app/src/testDebug/` | `Models` round-trip & all 6 `SnapshotError`s, `BlockReason`, `RepositoryRules`, `AppIconCache` eviction/LRU, `AppMemoriesSaver` 48-entry LRU, Debug client ring buffer | Live `PackageManager` / `SharedPreferences` behavior or Compose layout |
| Source & resource contracts | `tests/verify-ui.py`, `tools/verify_docs.py` | Route/state ownership, API 102 metadata, zero probes/extra permissions, grouped shapes, motion/exit-isolation wiring, bilingual key & placeholder parity, adaptive icons, doc links | Visual polish, real-device typography, TalkBack speech, or runtime locale switching |
| Gradle build & APK verifier | `:app:assemble*`, `:app:lintDebug`, `tools/verify_apk.py` | R8 shrinking, single-ABI native whitelist, zero framework/legacy API or telemetry leaks in Release DEX | Physical-device ergonomics, large fonts, or smooth animations |

**Still pending physical-device UI acceptance (NOT RUN)**: Dynamic light/dark theming, 200% font scale and long English wrapping, RTL / pseudolocale layout, TalkBack and physical keyboard traversal, split-screen vs. wide `NavigationRail`, IME back-order, rapid horizontal tab-slide reversals, live `ANIMATOR_DURATION_SCALE = 0` toggling, and OEM launcher adaptive/monochrome icon masking.
