<div align="center">

<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/assets/zh/hero-banner-dark.webp">
    <source media="(prefers-color-scheme: light)" srcset="docs/assets/zh/hero-banner-light.webp">
    <img alt="FocusWeave（焦点织控）— 基于 Modern libxposed API 102 的按应用 Android 音频焦点仲裁模块" src="docs/assets/zh/hero-banner-light.webp" width="100%">
  </picture>
</p>

# FocusWeave

**Per-App Android Audio Focus Orchestrator · 焦点织控**

**让音源共存，而不是让所有焦点失效。**

基于 Modern **libxposed API 102** 的按应用 Android 音频焦点管理模块：保留真实焦点栈与系统安全校验，仅在 `system_server` 中对明确命中的应用与来源调整失焦处理，绝不全局伪造焦点授权，绝不触碰 DSP / PCM / 音量层。

**简体中文** · [English](./README_EN.md)

[![CI](https://github.com/Skydomainedge/FocusWeave-Xposed/actions/workflows/ci.yml/badge.svg)](https://github.com/Skydomainedge/FocusWeave-Xposed/actions/workflows/ci.yml)
[![Release](https://img.shields.io/github/v/release/Skydomainedge/FocusWeave-Xposed?color=0ea5e9)](https://github.com/Skydomainedge/FocusWeave-Xposed/releases/latest)
[![License: GPL v3](https://img.shields.io/badge/License-GPLv3-blue.svg)](./LICENSE)
[![Xposed](https://img.shields.io/badge/Xposed-Modern%20API%20102-6366f1.svg)](#architecture)
[![Android](https://img.shields.io/badge/Android-API%2032%E2%80%9336%20%2837%20Exp%29-3ddc84.svg)](#compatibility-status)
[![UI](https://img.shields.io/badge/UI-Compose%20M3E-f59e0b.svg)](./docs/zh/UI_ARCHITECTURE.md)
[![AI Collaboration](https://img.shields.io/badge/Vibe%20Coding-Eta%20%2B%20gpt--6.1--sol%20%E2%86%92%20Antigravity%20%2B%20Gemini%204%20Neon%20%28XHigh%29-8b5cf6.svg)](#ai-collaboration)

[界面一览](#showcase) · [核心特性](#features) · [支持与验证状态](#compatibility-status) · [架构设计](#architecture) · [快速上手](#quick-start) · [源码构建](#build-from-source) · [路线图](#roadmap) · [文档导航](#documentation) · [协作声明](#ai-collaboration) · [开源协议](#attribution-license)

</div>

---

> [!NOTE]
> **独立原创项目声明（GNU GPLv3 · `io.github.skydomainedge.focusweave`）**  
> **FocusWeave（焦点织控）** 是完全从零独立编写的现代 Android 音频焦点仲裁模块，以独立包名 **`io.github.skydomainedge.focusweave`** 与标准 **GNU General Public License v3.0 or later（GPL-3.0-or-later）** 协议（`Copyright (C) 2026 Skydomainedge`）开源发布：摒弃传统全局短路 `requestAudioFocus` 并伪造 `AUDIOFOCUS_REQUEST_GRANTED` 的做法，改为在 `FocusRequester` 失焦链路按应用配对实施精细仲裁。

> [!IMPORTANT]
> **维护者自述与 AI 协作链路声明（Vibe Coding）**  
> 本项目发起于维护者的 **Vibe Coding 学习与工程实践过程**，并非经过完整产品认证的商业音频方案。项目由 **Eta Agent 平台 + `gpt-6.1-sol`** 完成 `preview.1`–`v2.0.0` 核心研发与首次发布，**自 `v2.0.1` 起由 Google Antigravity（反重力）Agent 底座 + Gemini 4 Neon (XHigh) 接手**全面审查、运行态加固、CI/CD 云端发版、双语文档重构、独立仓库迁移与后续迭代。AI 协助、静态检查或自动化测试通过均不替代独立安全审查与真机验证；**当前最新正式版本为 `v2.1.0`（`versionCode 20100`，新包名 `io.github.skydomainedge.focusweave`），默认规则关闭，请按需启用并保留回退方案。**

<a id="showcase"></a>
## 界面一览

<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/assets/zh/mobile-strip-dark.webp">
    <source media="(prefers-color-scheme: light)" srcset="docs/assets/zh/mobile-strip-light.webp">
    <img alt="FocusWeave 四步按应用音频焦点编排界面总览" src="docs/assets/zh/mobile-strip-light.webp" width="100%">
  </picture>
</p>

<a id="features"></a>
## 核心特性

<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/assets/zh/bento-grid-dark.webp">
    <source media="(prefers-color-scheme: light)" srcset="docs/assets/zh/bento-grid-light.webp">
    <img alt="FocusWeave 精准仲裁内核与严苛安全边界特性矩阵" src="docs/assets/zh/bento-grid-light.webp" width="100%">
  </picture>
</p>

- **精细化按应用音频焦点仲裁（非全局短路）**
  - **受打断保护（Incoming）**：支持按应用分别配置**忽略永久失焦（`GAIN`）**、**忽略短暂打断（`TRANSIENT`）**与三种**压低策略（`SYSTEM` 系统处理 / `IGNORE` 忽略压低 / `APP_CALLBACK` 交给应用回调）**；
  - **触发来源限制（`sources`）**：按真实包名与完整 UID 限定打断来源（每条规则最多 32 个），**空名单表示所有合格普通媒体与普通通知来源**；清空或取消最后一项时强制二次确认防误扩大；
  - **主动礼让（`polite` / Outgoing）**：允许指定应用在主动请求普通媒体焦点时礼让其他正在播放的媒体，优先级高于受打断规则且不受来源列表约束。
- **严苛安全门与身份验证边界**
  - **高优先安全路径强制透传**：电话、VoIP、闹钟、导航、语音内容（`CONTENT_TYPE_SPEECH`）、`GAIN_TRANSIENT_EXCLUSIVE`、焦点锁、`forceDuck`、外部 `AudioPolicy` / AAOS 策略与已失焦/淡出过渡（fade limbo）路径一律交回系统处理；
  - **身份防伪与严格配置校验**：仅允许 `appId 10000–19999` 的普通应用 UID，排除同 UID、跨用户与共享 UID（来源选择器同步拦截共享 UID）；远程配置采用 Schema 1 严格 JSON 语法验证，热路径零 I/O，单条规则身份失配安全隔离而不牵连其他正常应用，反射契约不匹配即原子回滚或永久 `disarm` 透传；
  - **保留 Android 15+ 焦点请求资格**：不 Hook `requestAudioFocus`，完整保留系统对 `targetSdk >= 35` 应用的顶部 / 前台服务（FGS）请求资格检查。
- **零侵入 DSP 与音频底层隔离**
  - 不挂载 `/system`、`/vendor`、`/odm` 的 `audio_effects` / `soundfx` / `audio_policy`，不创建或劫持 `AudioEffect`，不修改 PCM、播放器音量、`VolumeShaper` 或媒体流总音量，不重启或终止 `audioserver`；
  - 仅在焦点损失决策点工作，从架构职责上与 ViPER4Android 等软件 DSP 保持隔离（共存实测仍待验证，详见 [DSP 边界](./docs/zh/DSP_COMPATIBILITY.md)）。
- **Material 3 Expressive 现代客户端界面**
  - 完整采用官方 Jetpack Compose Material 3 `1.5.0`（`MaterialExpressiveTheme` 动态明暗色、宽窄屏底栏/侧栏自适应、动态分组圆角、底栏双向整页横滑与层级视差动效）；
  - 内置 O(N) 应用扫描、包更新即时驱逐的有界 LRU 图标缓存与 48 项页面状态 LRU、系统动画缩放 `0` 实时监听、退场页输入与 TalkBack 无障碍隔离，以及完整中英双语资源（中文显示「焦点织控」，英文显示「FocusWeave」）。

---

<a id="compatibility-status"></a>
## 支持范围与当前验证状态

| 目标范围 | 代码 Profile / 策略 | 静态核验 | 当前真机验证状态 |
| --- | --- | --- | --- |
| **Android 12L–14（API 32–34）** | `API32_34_STABLE_LOSS`，总开关 + 有效规则 | AOSP 源码契约已离线断言 | 未测 |
| **Android 15–16（API 35–36）** | `API35_36_RETAINS_TOP_FGS_ELIGIBILITY`，保留 top/FGS 资格链 | AOSP loss 与资格链已断言 | API 36 有 `preview.3` 单机 Spotify/B站普通 `GAIN` 有限日志证据；**`v2.1.0` 正式无探针包及完整场景待独立回归**（可借助 Debug P0 采集包开展回归） |
| **Android 17（API 37）** | `API37_EXPERIMENTAL_UNVERIFIED`，**默认仅透传**，需显式开启 `experimental37` 且契约全匹配 | 暂无发布源码基线（未核验） | 未测（未宣称稳定支持） |
| **DSP 共存 / 安全场景 / ARMv7a / UI 验收** | 零音频层侵入；独立双 ABI 分发 | 静态审计 + Release 零遥测 DEX 验包 + 1109 项契约 + JVM 单测 | 均未完成实机全量验收（详见 [兼容矩阵](./docs/zh/COMPATIBILITY.md)） |

> [!WARNING]
> **已知启动期边界与使用说明**  
> 1. 在 `v2.0.0`（Android 16 真机）上曾观察到一次开机 `RECEIVER` 注册 `NullPointerException` 并在 ~30 秒后自动恢复；**`v2.0.1` 已发布 `ServiceManager` 系统服务就绪探测与 `1s→16s` 有界指数退避重试修复，并由生产 `PolicyRuntimeTest` 单元测试覆盖**，跨机冷启动真机复测仍待执行；  
> 2. **配置仅作用于后续焦点事件**，不会强行恢复已经暂停或淡出的播放；UI 显示的「已提交至框架」仅表示远程偏好接口 commit 与缓存一致，不代表 `system_server` Hook 接收或真实听感回执。

---

<a id="architecture"></a>
## 架构设计与模块分层

项目通过严格的分层隔离，将**零 Android 依赖的纯策略引擎**、**system_server 反射 Hook 层**与**客户端 Compose 配置层**彻底解耦（P0 调试遥测亦按 `src/debug` 与 `src/release` 编译期彻底隔离，正式 Release APK 零遥测类与零字符串残留）：

```mermaid
flowchart TB
    subgraph APP["App 进程（配置与交互面）"]
        UI["Compose M3E 界面\nMainActivity · OverviewScreens · AppScreens · WeaveComponents · AppIconCache"]
        PURE_UI["纯 Java UI 逻辑\nRouteMotion · SourceSelection"]
        REPO["FocusRepository (IO + Mutex) · RepositoryRules\n本地 focusweave_local · O(N) PM 扫描 · 包更新驱逐 · XposedService 同步"]
        UI --> PURE_UI
        UI --> REPO
    end

    subgraph KERNEL["共享策略内核 (policy/, 零 Android 运行时依赖)"]
        CORE["PolicySnapshot (Schema 1) · JsonSyntax · ConfigCodec · FocusPolicy"]
    end

    subgraph SYS["system_server 进程（Hook 与决策面）"]
        HOOK["FocusModule (libxposed API 102)\n双 Hook: handleFocusLossFromGain + frameworkHandleFocusLoss"]
        ACCESS["FocusAccess (严格方法/字段反射契约)"]
        RUNTIME["PolicyRuntime (单 HandlerThread)\n开机服务探测退避 · 多用户 PM 校验 · 30s 无闪烁刷新 / 60s 过期"]
        DIAG["FinalDiagnostics (有界限频同步错误日志)"]
        HOOK --> ACCESS
        HOOK --> RUNTIME
        HOOK --> DIAG
    end

    REPO -. "RemotePreferences: focusweave / snapshot" .-> RUNTIME
    REPO --> CORE
    RUNTIME --> CORE
    HOOK --> CORE
```

### 代码分层与职责边界

| 目录 / 模块 | 语言与环境 | 职责边界 |
| --- | --- | --- |
| `app/.../policy/` | 纯 Java 17（零 Android 依赖） | `PolicySnapshot`、`JsonSyntax`、`ConfigCodec`、`FocusPolicy` 纯内存决策、安全门与单规则身份失效隔离 |
| `app/.../hook/` | Java 17 (`libxposed 102`) | `FocusModule` 双 Hook 协同、`FocusAccess` 精确反射契约、`PolicyRuntime` 后台无闪烁刷新与退避、`FinalDiagnostics` 限频日志 |
| `app/.../data/` | Kotlin (`Coroutines`) | `Models`（结构化 `SnapshotValidationException` 双语校验）、`RepositoryRules` 纯规则与 `FocusRepository` 本地权威存储/远端提交 |
| `app/.../ui/` | Kotlin (Compose) + 纯 Java | M3E 五页界面、`AppIconCache`（96 项 LRU + 包级驱逐）、48 项有界 `AppMemoriesSaver`、`RouteMotion` 与 `SourceSelection` |
| `app/src/{debug,release}/` | Java 17 + Kotlin | 编译期变体隔离：`src/debug` 提供 P0 有界异步遥测与只读诊断面板；`src/release` 为常量空桩，经 R8 裁剪实现 DEX 零残留 |
| `app/src/test/`、`tests/` & `tools/` | Java / Kotlin / Python / Shell | 纯 JDK 后端/运行态/遥测单测、客户端 JVM Kotlin/JUnit 单测、AOSP API 32–36 离线断言、UI/双语/文档契约、严格 DEX 验包与主机 P0 对账工具 |

---

<a id="quick-start"></a>
## 快速上手

### 环境要求

- **系统版本**：Android 12L 及以上（`API 32+`；`API 37` 默认透传，仅实验）。
- **Xposed 框架**：支持 **Modern Xposed API 102** 的 LSPosed 管理器。

### 下载独立 APK（二选一）

从 [GitHub Releases](https://github.com/Skydomainedge/FocusWeave-Xposed/releases) 下载匹配设备应用 ABI 的单个安装包（每次发布附带 `SHA256SUMS` 与 `build-receipt.json` 校验回执）：

| 安装包后缀 | 适用平台 | 说明 |
| --- | --- | --- |
| `arm64-v8a.apk` | 支持 64 位 ARM 应用的 Android | 绝大多数较新设备首选 |
| `armeabi-v7a.apk` | 支持 32 位 ARM 应用的 Android | 按系统实际支持的应用 ABI 选择，不只看 CPU 型号 |

> [!TIP]
> 两个 APK 拥有相同包名（`io.github.skydomainedge.focusweave`）、版本号和签名，**任选一个安装即可**，不是需要同时安装的 Split APK 组合。本发布不包含 `x86` / `x86_64`。若此前安装过旧版 `v2.0.x`（包名 `io.github.focusweave`），请先卸载旧包再安装 `v2.1.0`。

### 四步启用流程

1. **安装并启用模块**：安装 APK，在支持 **Modern API 102** 的 LSPosed 中启用「焦点织控 / FocusWeave」（**不要**同时启用旧版全局短路音频焦点模块）。
2. **正确勾选作用域并重启**：作用域勾选 **`system`（`system_server`）**，**不是 `android`**，也无需勾选具体音乐/视频应用；保存后**手动重启设备**。
3. **配置应用规则**：打开应用 → 进入「应用」为播放器设置受打断保护、压低策略与触发来源（或为干扰源开启主动礼让）→ 开启单应用规则开关 → 返回「概览」开启**本地规则总开关**。
4. **验证实际行为**：核对概览页「配置接口提交」状态与 LSPosed 日志（正常加载后可见 `Hooks installed`），再以真实播放切换验证效果。更多场景配方与排障见 [用户使用指南](./docs/zh/USER_GUIDE.md)。

<details>
<summary><b>展开速查：焦点 Gain 策略矩阵、安全门与 Schema 1 限制</b></summary>

#### Gain 处理矩阵（全部位于安全门之后）
| 焦点请求 (`incomingGain`) | 默认行为 | 可选策略 |
| --- | --- | --- |
| `1` (`AUDIOFOCUS_GAIN`) | `SYSTEM` | loser 开启 `ignoreGain` → `KEEP_LOSER` |
| `2` (`AUDIOFOCUS_GAIN_TRANSIENT`) | `SYSTEM` | loser 开启 `ignoreTransient` → `KEEP_LOSER` |
| `3` (`AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK`) | `SYSTEM` | loser `duck`：`SYSTEM` / `IGNORE` / `APP_CALLBACK` |
| `4` (`AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE`) | **强制透传** | 任何规则、礼让或实验开关均不可覆盖 |

- **优先级**：若请求方（winner）启用了 `polite`，优先返回 `KEEP_LOSER`（不受 `sources` 限制）；否则按被影响方（loser）规则与 `sources` 匹配。
- **始终透传的安全门**：通话、VoIP、闹钟、导航、`CONTENT_TYPE_SPEECH`、非 `MEDIA/GAME`（winner 另允普通 `USAGE_NOTIFICATION`）、`forceDuck`、焦点锁、非零 `AudioAttributes` flags、外部 `AudioPolicy`、同 UID、跨用户、非 `10000–19999` 普通 UID、共享 UID、已失焦或处于 fade limbo。
- **Schema 1 配置上限**：最多 `128` 条规则、每条最多 `32` 个唯一来源、包名最长 `255` 字符、JSON 最长 `65536` 字符；远程键为 `focusweave / snapshot`。

</details>

---

<a id="build-from-source"></a>
## 源码构建与测试

仓库 `vendor/maven/` 已锁定 `libxposed 102.0.0` 工件及元数据；首次本地构建仍需在线拉取 AndroidX / Kotlin 依赖。完整跨平台构建与发版指引请参阅 [开发与发布手册](./docs/zh/DEVELOPMENT.md)。

| 工具 / 依赖 | 固定版本 |
| --- | --- |
| JDK / Gradle Wrapper | `21`（字节码目标 JVM 17） / `9.5.0` |
| Android Gradle Plugin | `9.3.1` |
| Kotlin / Compose Compiler | `2.4.21` |
| Android SDK / Build Tools | `compileSdk 37` (`android-37.0`) / `37.0.0` |
| Compose UI / Material 3 | `1.12.0` / `1.5.0` |
| `io.github.libxposed` API / Service | `102.0.0` |

```sh
# 1. 静态契约、AOSP 离线断言、P0 主机工具自测与双语文档链接检查
python3 -E tests/verify-aosp.py
python3 -E tests/verify-ui.py
python3 -E tests/test_p0_tools.py
python3 -E tools/verify_docs.py

# 2. 纯 JDK 后端/编解码/模拟 Hook/生产 PolicyRuntime/Debug 遥测/UI 逻辑单测（自动探测 ANDROID_HOME 下的 android-37.0）
sh tests/run-tests.sh

# 3. 客户端 JVM Kotlin/JUnit 单测、未签名双 ABI Release/Debug 构建与 Lint（Windows 请用 .\gradlew.bat）
./gradlew :app:testDebugUnitTest :app:assembleDebug :app:assembleRelease :app:lintDebug

# 4. 静态 DEX / Release 零遥测门禁验包（须开启断言，勿加 -O）
python3 tools/verify_apk.py app/build/outputs/apk/release/*.apk
python3 tools/verify_apk.py --allow-debug-telemetry app/build/outputs/apk/debug/*.apk
```

`:app:assembleRelease` 在本地未设置签名环境变量时自动输出未签名双 ABI APK；持续集成由 [`.github/workflows/ci.yml`](./.github/workflows/ci.yml) 执行四层全量门禁，正式版本通过 [`.github/workflows/release.yml`](./.github/workflows/release.yml) 经 GitHub Secrets 云端临时签名、`apksigner verify` 校验与 16 KB 对齐检查后以 Draft-First 方式发布。

---

<a id="roadmap"></a>
## 演进路线图（Roadmap）

- [x] **Modern API 102 重写与核心引擎**：双 Hook 精确反射契约、`ExceptionMode.PASSTHROUGH`、Schema 1 严格编解码、AOSP API 32–36 离线断言与纯 JDK 测试套件
- [x] **有限真机日志验证与探针拆除（`preview.3`–`preview.4`）**：Android 16 单机核心路径对照验证、彻底移除临时探针、保留 `FinalDiagnostics` 并建立 `verify_apk.py` DEX 静态验包
- [x] **Material 3 Expressive 五页重构与动效打磨（`preview.5`–`preview.8`）**：动态明暗色、宽窄屏自适应、动态分组圆角、底栏整页横滑、减动效实时监听、退场隔离与单语言双语命名
- [x] **首个正式 Release 与文档体系现代化（`v2.0.0`）**：独立 ARM64 / ARMv7a 分发、安全发版流水线、文档单一真相源重构与双语门户建设
- [x] **运行态加固、客户端单测与 `v2.0.1` 维护发布（阶段三 & 阶段四）**：
  - GitHub Actions 四层 CI 门禁与云端 Secrets 签名发布流水线、`.gitattributes`（LF）；
  - 修复 `PolicyRuntime` 30s 周期无闪烁刷新与开机 `RECEIVER` 服务探测/指数退避重试、单规则身份失配安全隔离与生产 `PolicyRuntimeTest`；
  - 共享 UID 来源拦截、O(N) 扫描、`AppIconCache` 包事件驱逐 LRU、48 项有界 `AppMemoriesSaver`、宽屏边距统一、`Models.kt` 校验双语本地化与客户端纯 JVM Kotlin/JUnit 单测套件；
  - 编译期隔离的 Debug 专用 P0 遥测与主机预言机对账工具链（Release 经严格零泄漏 DEX 门禁校验）、`docs/zh/` 与 `docs/en/` 1:1 英文文档镜像与双语双主题 README 视觉套件，并正式发布 **`v2.0.1`**。
- [x] **独立仓库迁移、个人包名与 GPLv3 许可确立（`v2.1.0`）**：彻底脱离历史 Fork 迁入自立仓库 `Skydomainedge/FocusWeave-Xposed`、全量重命名包名为 `io.github.skydomainedge.focusweave`（直接满足 `Xposed-Modules-Repo` 自动录入规范）、确立 `GNU GPLv3 (GPL-3.0-or-later)` 开源许可并同步全仓 SPDX 许可头与双语宣传图。
- [ ] **下一阶段重点演进（详见 [`docs/zh/ROADMAP.md`](./docs/zh/ROADMAP.md)）**：
  - **P0 真机回归矩阵**：基于 `v2.1.0` 正式无探针包及 Debug P0 采集工具完成独立听感与冷启动回归、gain 2/3/`APP_CALLBACK`/安全场景、ARMv7a、跨 ROM、DSP 四组对照与 UI 无障碍实测。

---

<a id="documentation"></a>
## 文档导航

> 中文详尽文档位于 [`docs/zh/`](./docs/zh/)，英文完整镜像位于 [`docs/en/`](./docs/en/)，中英目录严格分离。

| 文档 | 受众 | 内容概要 |
| --- | --- | --- |
| [使用指南与排障手册](./docs/zh/USER_GUIDE.md) | 用户 | 安装配置、典型场景配方、开关语义与常见问题排查 |
| [音频焦点设计](./docs/zh/AUDIO_FOCUS_DESIGN.md) | 架构 / 开发者 | 双 Hook 协作时序、安全门、配置与运行态工程边界 |
| [UI 架构与交互规范](./docs/zh/UI_ARCHITECTURE.md) | 架构 / 开发者 | M3E 视觉、五页状态所有权、动效拓扑、退场隔离与双语规范 |
| [兼容性与验证边界](./docs/zh/COMPATIBILITY.md) | 用户 / 测试者 | API 32–37 适配矩阵、AOSP 证据、测试边界与待测清单 |
| [DSP 共存审计与边界](./docs/zh/DSP_COMPATIBILITY.md) | 进阶用户 / 开发者 | ViPER4Android / ViPERFX_RE 静态审计、零侵入硬约束与待测矩阵 |
| [Debug 专用 P0 采集手册](./docs/zh/DEBUG_TELEMETRY.md) | 测试者 / 开发者 | 编译期隔离 Debug 遥测、`FW_P0_V1` Schema 与主机预言机对账工具 |
| [开发、构建与发布手册](./docs/zh/DEVELOPMENT.md) | 贡献者 / 维护者 | 工具链基线、本地构建/测试命令、CI 门禁与云端签名发版流程 |
| [演进路线图](./docs/zh/ROADMAP.md) | 全部读者 | 已完成里程碑与 P0–P3 后续优先级规划 |
| [变更日志](./CHANGELOG.md) | 全部读者 | `v2.1.0`、`v2.0.1`、`v2.0.0` 演进记录（含 [v2.1.0](./docs/releases/v2.1.0.md) / [v2.0.1](./docs/releases/v2.0.1.md) / [v2.0.0](./docs/releases/v2.0.0.md) Release Notes） |
| [历史过程文档归档](./docs/archive/README.md) | 审计 / 溯源 | `preview.3`–`preview.8` 及 `v2.0.0` 阶段性历史验收与过程回执 |

---

<a id="ai-collaboration"></a>
## 开发背景与 AI 协作声明

- **Vibe Coding 学习背景与维护责任**：本项目发起于维护者的 **Vibe Coding 学习与工程实践过程**，用于探索 Android 音频焦点机制、Modern Xposed（API 102）与 Jetpack Compose M3E 实践。项目由维护者提出目标、审阅架构取舍并承担发布与维护责任。
- **跨 Agent 协作交接链路**：
  - **阶段 A · 核心研发与 `v2.0.0` 发布（`preview.1` → `v2.0.0`）**：在 Android 设备上通过 **Eta Agent 平台** 协助源码研究、代码实现、测试编写、问题分析与发布准备，主要模型配置为 **`gpt-6.1-sol`**（GPT 6.1 Sol，服务商配置名称，不据此推断具体部署版本）；`v2.0.0` 二进制包在 Android ARM64 设备的 **Eta Debian chroot** 环境完成编译（部分官方 x86_64 Android 工具经 QEMU 包装运行，仅属构建环境，非 APK 运行依赖）。
  - **阶段 B · 架构审计、工程加固与 `v2.0.1+` 演进（`v2.0.1` 起持续）**：由 **Google Antigravity（反重力）Agent 底座** 搭配 **Gemini 4 Neon (XHigh)** 模型接手项目全面审查、运行态/客户端加固、GitHub Actions 云端签名发版流水线、Debug P0 采集工具链、中英分目录文档重构、双语 README 宣传视觉体系建设，以及独立仓库迁移（`FocusWeave-Xposed` / `io.github.skydomainedge.focusweave` / `GPLv3`）与 `v2.1.0` 发布筹备。
- **质量兜底与诚实边界**：为弥补人工审查与 AI 协作的固有局限，仓库配套了纯 JDK 决策/编解码/模拟 Hook/生产 `PolicyRuntime` 单测、客户端 JVM Kotlin/JUnit 单测、AOSP API 32–36 离线源码契约、UI/双语/文档链接检查及 Release 零遥测 DEX 与 16 KB 对齐验包门禁。但 **AI 协助、静态检查通过或文档声明均不替代独立安全审查与真实设备验证**。

---

<a id="contributing"></a>
## 参与贡献

- **反馈 Issue**：请前往 [GitHub Issues](https://github.com/Skydomainedge/FocusWeave-Xposed/issues) 并附上 Android 版本 / ROM、LSPosed 与框架 API 版本、涉及应用包名、规则配置、复现步骤以及预期/实际表现。分享日志前务必检查隐私，**切勿提交 Token、私钥、签名文件、曲目名或媒体链接**。
- **提交 PR**：欢迎小而聚焦的 Pull Request；建议将 UI 改动、焦点策略改动与权限/构建改动拆分开来。请在描述中分别报告“源码/JDK 测试”“APK 静态检查”与“真机实测”结果，不以一个层级代替另一个层级。

---

<a id="attribution-license"></a>
## 致谢与开源协议

### 开源生态致谢
- 感谢 [`libxposed`](https://github.com/libxposed)（API / Service / Interface 102.0.0）与 Google AndroidX / Jetpack Compose Material 3 开源生态。完整第三方组件与校验信息见 [THIRD_PARTY_NOTICES.md](./THIRD_PARTY_NOTICES.md)。

### 许可证（GNU GPLv3）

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

本项目遵循 **GNU General Public License v3.0 or later（`GPL-3.0-or-later`）**，完整条款请参阅 [LICENSE](./LICENSE)。第三方依赖（Apache-2.0）及 `tests/aosp/` 静态研究快照各自遵循其上游许可协议。
