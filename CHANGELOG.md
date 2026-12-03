# Changelog

本文件记录 FocusWeave（焦点织控）的主要版本发布与关键演进里程碑。

---

## [Unreleased]

---

## [v2.1.0] - 2026-12-03

> 详细发布说明见 [`docs/releases/v2.1.0.md`](docs/releases/v2.1.0.md)（`versionCode 20100`）。

### Standalone Repository, Package Namespace & GPLv3 License
- **独立自立仓库迁移（`Skydomainedge/FocusWeave-Xposed`）**：鉴于全部代码均为从零原创重写，彻底脱离历史 Fork 关系与无关提交历史，建立独立仓库并保留 FocusWeave 自身演进记录；同步迁移 [`.github/workflows/release.yml`](.github/workflows/release.yml) 与全仓文档链接。
- **Breaking Change · 规范化个人包名**：将 `applicationId`、`namespace`、全量源码目录、ProGuard 规则、Xposed 入口元数据、测试及静态验包工具统一重命名为 **`io.github.skydomainedge.focusweave`**，直接通过 LSPosed 官方模块仓库（`Xposed-Modules-Repo`）自动命名空间审核（旧 `io.github.focusweave` 用户需先卸载再安装）。
- **GNU GPLv3 开源许可（`GPL-3.0-or-later`）**：确立标准 GNU General Public License v3.0 or later（`Copyright (C) 2026 Skydomainedge`），全部源码文件补齐 SPDX 许可头，更新 [`LICENSE`](LICENSE)、[`THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md) 及双语 README 与 Promo Studio 宣传图。

---

## [v2.0.1] - 2026-12-03

> 详细发布说明见 [`docs/releases/v2.0.1.md`](docs/releases/v2.0.1.md)（`versionCode 20009`）。

### Documentation (Bilingual Detailed Docs)
- **详尽文档中英分目录与完整英文镜像**：
  - 将全部 8 篇详尽中文文档迁入 [`docs/zh/`](docs/zh/)，并在 [`docs/en/`](docs/en/) 补齐 1:1 完整英文镜像（`USER_GUIDE.md`、`AUDIO_FOCUS_DESIGN.md`、`UI_ARCHITECTURE.md`、`COMPATIBILITY.md`、`DSP_COMPATIBILITY.md`、`DEBUG_TELEMETRY.md`、`DEVELOPMENT.md`、`ROADMAP.md`），彻底避免中英文文档混杂在同一目录；
  - 为双语文档页首补充互切导航，更新 [`README.md`](README.md)、[`README_EN.md`](README_EN.md) 与 [`docs/archive/`](docs/archive/README.md) 链接；
  - 升级 [`tools/verify_docs.py`](tools/verify_docs.py) 强制校验 `docs/` 根目录无散落 `.md`、`docs/zh/` 与 `docs/en/` 文件集 1:1 对齐及全仓文档相对链接有效性。

### Client Hardening & Kotlin JUnit Suite (Phase 4A)
- **客户端微边界加固**：
  - 抽离共享有界 LRU 图标缓存 [`AppIconCache.kt`](app/src/main/java/io/github/skydomainedge/focusweave/ui/components/AppIconCache.kt) 并在 `FocusRepository` 的 `ACTION_PACKAGE_REPLACED` / `ACTION_PACKAGE_REMOVED` / `ACTION_PACKAGE_ADDED` 广播接收中按包名驱逐且递增版本 epoch，确保应用原地升级（同 UID）更换图标后界面即时刷新且并发旧解码不会回写污染；
  - 为 `MainActivity.kt` 的 `AppMemoriesSaver` 增加 48 项有界 LRU 上限（访问序淘汰与保存/恢复双重截断），防止长时间连续浏览应用详情导致 `savedInstanceState` 膨胀；
  - 适度清理 [`tests/verify-ui.py`](tests/verify-ui.py) 中与单行代码字面量过度耦合的断言，完整保留 Modern Xposed API 102、权限、状态所有权、无障碍、退场隔离与双语资源不变量。
- **客户端纯 JVM Kotlin/JUnit 单测体系并入 CI**：
  - 抽离纯 Kotlin 业务规则 [`RepositoryRules.kt`](app/src/main/java/io/github/skydomainedge/focusweave/data/RepositoryRules.kt)，新增 `ModelsTest.kt`、`FocusRepositoryRulesTest.kt`、`ClientBoundaryTest.kt`（零 Robolectric，复用仓库锁定 `android-json` JAR）；
  - 将 `:app:testDebugUnitTest` 正式接入 [`.github/workflows/ci.yml`](.github/workflows/ci.yml) 与 [`.github/workflows/release.yml`](.github/workflows/release.yml) 门禁。

### Debug-Only P0 On-Device Telemetry & Host Analysis Toolchain (Phase 4B)
- **严格编译期隔离的 Debug P0 遥测实现**：
  - 按 `src/release`（`static final boolean ENABLED = false` 空桩 + `proguard-rules.pro` 精准裁剪，Release DEX 零类/零字符串残留）与 `src/debug`（容量 512 非阻塞 `ArrayBlockingQueue` + 最低优先级守护线程 `FocusWeave-p0log` 异步输出 `FW_P0_V1` JSONL 至 `FocusWeaveP0`）落地 [`FocusTelemetry.java`](app/src/debug/java/io/github/skydomainedge/focusweave/hook/FocusTelemetry.java)，被动只读观测 `HOOK_INSTALL`、`BOOT_READINESS`、`POLICY_REFRESH`、`RULE_ISOLATED`、`FOCUS_EVAL`、`CALLBACK_INNER`、`DISARM` 七类白名单事件；
  - 新增仅在 Debug 变体编译存在的 [`DebugTelemetryBridge.kt`](app/src/debug/java/io/github/skydomainedge/focusweave/ui/debug/DebugTelemetryBridge.kt) 及双语 Debug 字符串资源，在概览页底部提供默认折叠的只读应用侧状态/事件环形缓冲预览与剪贴板一键复制（零新增权限、零 `ProcessBuilder`/`ACTION_SEND`），并补齐 `FocusTelemetryTest.java` 与 `DebugClientLogTest.kt`。
- **Release 零泄漏硬门禁与主机 P0 对账工具链**：
  - 升级 [`tools/verify_apk.py`](tools/verify_apk.py)：默认严格模式强制拦截 Release APK 中任何 `FocusTelemetry`、`ui/debug/`、`FocusWeaveP0`、`FW_P0_V1`、`FocusWeave-p0log` 残留并校验编译期二进制清单无权限扩张；新增显式 `--allow-debug-telemetry` 仅用于 `ci.yml` 校验 Debug 采集包；
  - 新增零第三方依赖主机采集脚本 [`tools/collect_p0_log.py`](tools/collect_p0_log.py)、离线预言机对账与 `P0-01`~`P0-10` 报告生成器 [`tools/analyze_p0_session.py`](tools/analyze_p0_session.py)、工具自测 [`tests/test_p0_tools.py`](tests/test_p0_tools.py) 及正式操作手册 [`docs/zh/DEBUG_TELEMETRY.md`](docs/zh/DEBUG_TELEMETRY.md)，同步更新 [`docs/zh/DEVELOPMENT.md`](docs/zh/DEVELOPMENT.md)、[`docs/zh/COMPATIBILITY.md`](docs/zh/COMPATIBILITY.md) 与 [`docs/zh/ROADMAP.md`](docs/zh/ROADMAP.md)。

### CI/CD & Tooling (Phase 3A)
- **GitHub Actions 四层 CI 与云端签名发布流水线**：
  - 新增 [`.github/workflows/ci.yml`](.github/workflows/ci.yml)：在每次 `master` 推送与 PR 自动安装 `platforms;android-37.0` 与 `build-tools;37.0.0`，依次执行静态契约/文档链接检查 → 纯 JDK 单测 → Debug/Release/Lint 构建 → `tools/verify_apk.py` 与 `zipalign -c -P 16 -v 4` 16 KB 对齐校验并上传制品；
  - 新增 [`.github/workflows/release.yml`](.github/workflows/release.yml)（退役旧 `publish-release.yml`）：支持 Tag 发布与无密钥手动演练，全门禁通过后由 GitHub Secrets 临时解码签名（构建后 `shred -u` + `always()` 擦除）、执行 `apksigner verify` 与可选 `SIGNING_CERT_SHA256` 证书指纹锁定、生成 `build-receipt.json` 与 `SHA256SUMS` 并 Draft-First 发布；
  - 在 [`app/build.gradle`](app/build.gradle) 升级 `buildToolsVersion = '37.0.0'` 并新增环境变量驱动的条件 `signingConfigs.release`（本地无密钥自动回退未签名构建）；
  - 新增 [`.gitattributes`](.gitattributes) 锁定 LF 行尾，修复上游历史损坏的 POSIX [`gradlew`](gradlew) 启动脚本，重构 [`tests/verify-ui.py`](tests/verify-ui.py)（显式 UTF-8、移除阻碍演进的 preview.4 逐字节冻结哈希、强化 Modern Xposed API 102 与安全红线不变量），标准化 [`tests/run-tests.sh`](tests/run-tests.sh) 跨平台 SDK 自动探测，新增 [`tools/verify_docs.py`](tools/verify_docs.py)。

### Runtime Stability & Backend Tests (Phase 3B)
- **消除 `PolicyRuntime` 每 30 秒周期刷新策略闪烁**：区分变更/广播触发的 `invalidateAndReload()`（立即清空）与周期保活触发的 `periodicRefresh()`（保持未过期快照运行，后台验证完毕后按 `generation` 原子替换）。
- **根治开机 `RECEIVER` 注册 NPE 竞态**：新增 `ServiceManager`（`activity` / `package`）系统服务就绪检查与 `1s → 2s → 4s → 8s → 16s` 有界指数退避重试，仅在 `PREF` 阶段故障时重置 `preferences` 监听。
- **单条规则身份失效安全隔离**：`FocusPolicy.Verified` 保留严格唯一 UID 校验与共享 UID 排除，将身份失配的单条启用规则安全隔离并经 `FinalDiagnostics.Stage.RULE_ISOLATED` 低频告警，不再牵连其余正常应用的规则。
- **补齐生产 `PolicyRuntime` 单元测试**：新增 [`tests/PolicyRuntimeTest.java`](tests/PolicyRuntimeTest.java) 并纳入 `tests/run-tests.sh` 与 CI 门禁，清理 `FocusPolicy.Reason` 历史遗留枚举项与 `FocusAccess` 冗余字段引用。

### Client Consistency, Performance & Polish (Phase 3C)
- **来源选择器拦截共享 UID**：在 `SourceSelection`、`SourcesScreen` 与 `FocusRepository.updateRule()` 统一阻止新增共享 UID 触发来源并给出双语提示（已保存旧项仍可取消）。
- **扫描与图标性能优化**：`FocusRepository.scanLocked()` 改用单次 O(N) 按 UID 分组替代 N 次 `getPackagesForUid()` IPC；`AppAvatar` 改为 `Dispatchers.IO` 按可见项异步解码图标并配 96 项 `LruCache`。
- **界面一致性与完整本地化**：统一 `OverviewScreen` / `GuideScreen` 在 `>= 840dp` 下的 `32dp` 宽屏边距；概览页明确区分 `SDK == 37`（实验）与 `SDK > 37`（不支持）；将 `Models.kt` 校验异常改为结构化 `SnapshotValidationException` 并完整接入中英双语资源，以 `BlockReason` 枚举消除三处重复逻辑。

### Documentation
- **文档体系重构（阶段一 & 阶段二）**：
  - 归档 9 份 `preview` 阶段历史过程记录、内部合同与 Skill 日志至 [`docs/archive/`](docs/archive/README.md)；
  - 整合 `preview.5`–`preview.8` 零散增量文档为单一权威规范 [`docs/zh/UI_ARCHITECTURE.md`](docs/zh/UI_ARCHITECTURE.md)；
  - 勘误并同步 [`docs/zh/AUDIO_FOCUS_DESIGN.md`](docs/zh/AUDIO_FOCUS_DESIGN.md)（修正 `FinalDiagnostics` 为同步限频模型、补充双 Hook 时序图与实审工程边界）、[`docs/zh/COMPATIBILITY.md`](docs/zh/COMPATIBILITY.md)（统一 API 36 有限验证状态与完整测试套件表）、[`docs/zh/DSP_COMPATIBILITY.md`](docs/zh/DSP_COMPATIBILITY.md)（清理本机绝对路径）及 [`docs/zh/ROADMAP.md`](docs/zh/ROADMAP.md)；
  - 新增用户指南 [`docs/zh/USER_GUIDE.md`](docs/zh/USER_GUIDE.md)、开发与发版手册 [`docs/zh/DEVELOPMENT.md`](docs/zh/DEVELOPMENT.md) 与本变更日志；
  - 重构 [`README.md`](README.md) 并同步新增英文主页 [`README_EN.md`](README_EN.md)，补充完整的 AI 协作交接链路声明。

---

## [v2.0.0] - 2026-12-03

> 详细发布说明见 [`docs/releases/v2.0.0.md`](docs/releases/v2.0.0.md)（`versionCode 20008`）。

### Added
- **独立 ARM 架构分发包**：通过 Gradle ABI 拆分分别产出 `FocusWeave-v2.0.0-arm64-v8a.apk` 与 `FocusWeave-v2.0.0-armeabi-v7a.apk`（任选其一安装，同签名可覆盖更新）。
- **本地签名 + Draft-First 发布工作流**：新增 `.github/workflows/publish-release.yml`，支持通过临时 `release-bundles/<tag>` 分支做全量 SHA-256 与源码 Tag 核验后发布，签名私钥永不入库。

### Summary of `2.0.0-preview.1` – `preview.8` Milestones Included in `v2.0.0`
- **Modern Xposed API 102 核心重写（`preview.1`–`preview.3`）**：
  - 从 `auag0/DisableAudioFocus` 概念出发彻底重写，采用 `libxposed 102.0.0`、`scope.list = system` 与 `ExceptionMode.PASSTHROUGH`；
  - 精确反射契约校验并双 Hook `FocusRequester.handleFocusLossFromGain` 与 `frameworkHandleFocusLoss`，实现受打断保护（永久失焦 / 短暂打断 / 三选一压低策略 / 来源白名单）与主动礼让（`polite`），严格保护通话、闹钟、导航、speech、独占焦点、`forceDuck` 与 Android 15+ top/FGS 资格链；
  - 引入 Schema 1 严格 JSON 编解码、单 `HandlerThread` 后台多用户 PM 验证及 AOSP API 32–36 离线源码断言；
  - 在 OnePlus PJZ110（Android 16 / API 36）完成 `preview.3` 普通媒体 `GAIN` 核心路径与放行对照有限日志验证（见 [`docs/archive/preview3-device-acceptance.md`](docs/archive/preview3-device-acceptance.md)）。
- **探针移除与正式诊断（`preview.4`）**：
  - 彻底移除临时探针类、开关与日志标记，保留有界限频同步错误诊断 `FinalDiagnostics`，引入 `tools/verify_apk.py` 静态 DEX 验包。
- **Material 3 Expressive 界面与交互演进（`preview.5`–`preview.8`）**：
  - `preview.5`：基于 Compose Material3 1.5.0 完成五页重构（概览 / 应用 / 规则详情 / 触发来源 / 指南），支持宽窄屏自适应导航、来源清空二次确认 Dialog 与中英双语资源；
  - `preview.6`：新增动态分组圆角、搜索胶囊聚焦边框、自适应/单色桌面图标、层级进退 1/5 视差动效、系统动画缩放 0 实时监听与退场页交互/读屏隔离；
  - `preview.7`：顶层底栏目的地切换由 Crossfade 升级为无淡入淡出的双向整页横滑；
  - `preview.8`：按系统 Locale 显示单语言应用名（中文「焦点织控」、英文「FocusWeave」），精简重复英文标题后缀。

