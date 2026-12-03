# Changelog

本文件记录 FocusWeave（焦点织控）的主要版本发布与关键演进里程碑。

---

## [Unreleased]

### Documentation
- **文档体系重构（阶段一 & 阶段二）**：
  - 归档 9 份 `preview` 阶段历史过程记录、内部合同与 Skill 日志至 [`docs/archive/`](docs/archive/README.md)；
  - 整合 `preview.5`–`preview.8` 零散增量文档为单一权威规范 [`docs/UI_ARCHITECTURE.md`](docs/UI_ARCHITECTURE.md)；
  - 勘误并同步 [`docs/AUDIO_FOCUS_DESIGN.md`](docs/AUDIO_FOCUS_DESIGN.md)（修正 `FinalDiagnostics` 为同步限频模型、补充双 Hook 时序图与实审工程边界）、[`docs/COMPATIBILITY.md`](docs/COMPATIBILITY.md)（统一 API 36 有限验证状态与完整测试套件表）、[`docs/DSP_COMPATIBILITY.md`](docs/DSP_COMPATIBILITY.md)（清理本机绝对路径）及 [`docs/ROADMAP.md`](docs/ROADMAP.md)；
  - 新增用户指南 [`docs/USER_GUIDE.md`](docs/USER_GUIDE.md)、开发与发版手册 [`docs/DEVELOPMENT.md`](docs/DEVELOPMENT.md) 与本变更日志；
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

---

## Upstream Baseline

- 概念与初始仓史继承自 [`auag0/DisableAudioFocus`](https://github.com/auag0/DisableAudioFocus)（MIT License，提交 `66a2f4078d89816f15319a49c06813cb09ea9af8`）。
