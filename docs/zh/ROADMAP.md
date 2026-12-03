# FocusWeave 演进路线图（Roadmap）

**简体中文** · [English](../en/ROADMAP.md)

> **当前基线**：`v2.0.1`（`versionCode 20009`，提供独立的 `arm64-v8a` 与 `armeabi-v7a` APK，基于 GitHub Actions 四层 CI 与云端签名发布流水线）。  
> 本文档汇总已完成里程碑与后续迭代优先级；历史 `preview` 阶段记录已归档至 [docs/archive/](../archive/README.md)。

---

## 已完成里程碑（截至 `v2.0.0`）

- [x] **核心引擎与 Modern API 102 重写**：基于 `libxposed 102.0.0` 实现 `system` 作用域双 Hook（`handleFocusLossFromGain` / `frameworkHandleFocusLoss`）、严格反射契约、`ExceptionMode.PASSTHROUGH`、Schema 1 严格 JSON 编解码与纯 JDK 测试套件（`PolicyTest` / `CodecTest` / `HookFlowTest` / `DiagnosticsTest`），固化 AOSP API 32–36 离线源码断言。
- [x] **有限真机核心验证与探针拆除（`preview.3` → `preview.4`）**：在 Android 16 (API 36) 单机取得普通媒体 `GAIN` 核心路径与放行对照日志证据，完整移除临时探针类与开关，保留有界同步错误诊断 `FinalDiagnostics` 并引入 `tools/verify_apk.py` 静态 DEX 验包。
- [x] **Material 3 Expressive 界面与交互演进（`preview.5`–`preview.8`）**：完成五页重构、动态明暗色、宽窄屏底栏/侧栏自适应、动态分组圆角、底栏双向整页横滑与层级视差动效、系统动画缩放 `0` 实时监听、退场页输入与无障碍隔离、来源末项清空确认 Dialog 及单语言双语命名（中文「焦点织控」/ 英文「FocusWeave」）。
- [x] **首个正式 Release 与文档体系现代化（`v2.0.0`）**：拆分独立 `arm64-v8a` 与 `armeabi-v7a` 包体，建立本地签名 + SHA-256 哈希核验 + Draft-First 发布流水线；完成文档单一真相源重构、历史归档、双语 README 门户及用户/开发手册补全。

---

## 后续迭代优先级

### P0 · 真机实测回归与验证补齐（最高优先）

- [ ] **`v2.0.0` 无探针包同机与跨机音频回归**：不在新版本沿用 `preview.3` 探针版结果，独立核验实际双路听感与 `v2.0.0` 运行稳定性。
- [ ] **关键焦点与安全场景矩阵补测**：重点覆盖 `gain 2`（短暂打断）、`gain 3`（`SYSTEM` / `IGNORE` / `APP_CALLBACK`）、`gain 4` 独占透传、来电/VoIP/闹钟/导航/speech/`forceDuck` 安全路径、API 35–36 后台 FGS 资格链、蓝牙路由切换及 ARMv7a 真机。
- [ ] **DSP 共存四组对照实测**：按 [DSP_COMPATIBILITY.md](DSP_COMPATIBILITY.md) 在实机完成无模块 / 仅 FocusWeave / 仅 DSP（如 ViPER legacy/AIDL）/ 两者共存对照验收。
- [ ] **UI 与无障碍真机验收**：实测动态明暗色、200% 大字体、长英文折行、RTL / 伪语言、TalkBack 读屏、键盘焦点、窄窗/分屏与宽屏 `NavigationRail`、IME 返回顺序、底栏横滑与快速反转、动画缩放 `0` 切换及多 Launcher 图标遮罩。

### P1 · 后端运行态稳定性修复（已完成代码与单测，待真机冷启动复测）

- [x] **根治开机 `RECEIVER` 注册 NPE**：在 `PolicyRuntime` 引入 `ServiceManager.checkService("activity" / "package")` 启动就绪探测与 `1s → 2s → 4s → 8s → 16s` 有界指数退避重试，且仅在 `PREF` 阶段故障时重置 `preferences`（已由 `PolicyRuntimeTest` 覆盖）。
- [x] **消除每 30 秒周期刷新的短暂策略清空窗口**：拆分 `invalidateAndReload()`（变更/广播立即清空）与 `periodicRefresh()`（保活期间维持未过期快照、后台校验后按 `generation` 原子替换），消除 30 秒间隔的瞬时透传毛刺。
- [x] **单条启用规则身份失效安全隔离**：`FocusPolicy.Verified` 保留严格唯一 UID 验证与共享 UID 排除，但仅跳过身份失效的单条启用规则并经 `FinalDiagnostics.Stage.RULE_ISOLATED` 低频告警，不牵连其余正常应用。

### P2 · 前后端一致性与客户端体验打磨（已完成）

- [x] **来源选择器拦截并提示共享 UID 应用**：在 `SourceSelection`、`SourcesScreen` 与 `FocusRepository.updateRule()` 同步禁止新增共享 UID 来源并展示明确原因（已保存旧项仍允许取消）。
- [x] **UI 细节对齐与本地化完善**：
  - 统一 `OverviewScreen` 与 `GuideScreen` 在宽屏（`>= 840dp`）下的 `32dp` 水平边距；
  - 在概览技术参数页区分 `SDK == 37`（实验）与 `SDK > 37`（不支持）；
  - 将 `Models.kt` 配置校验异常改造为结构化 `SnapshotValidationException` / `SnapshotError` 并经 `FocusRepository` 双语本地化，同时以 `BlockReason` 枚举收拢三处重复的阻断原因判定。
- [x] **扫描性能优化**：`FocusRepository.scanLocked()` 改为单次 O(N) 遍历按 UID 分组替代 N 次 `getPackagesForUid()` IPC；`AppAvatar` 改为按可见项在 `Dispatchers.IO` 异步解码图标并配 96 项 `LruCache`。

### P3 · 工程基建与跨平台自动化（已完成）

- [x] **文档体系阶段一与阶段二重构**：已归档历史过程稿，统一设计/兼容/UI/DSP 权威规范，重写 `README.md` 与 `README_EN.md`，补全 `docs/USER_GUIDE.md`、`docs/DEVELOPMENT.md` 与 `CHANGELOG.md`。
- [x] **跨平台开发与 GitHub Actions CI/CD 流水线（阶段三）**：新增 `.gitattributes` 锁定 LF、修复 `gradlew` POSIX 脚本、重构 `verify-ui.py`（显式 UTF-8 与结构不变量）与 `run-tests.sh`（自动探测 `android-37.0`）、新增 `tools/verify_docs.py`、在 `app/build.gradle` 升级 `buildToolsVersion = '37.0.0'` 并支持环境变量条件签名，建立 `.github/workflows/ci.yml` 四层自动门禁与 `.github/workflows/release.yml` 云端 Secrets 签名发布流水线。
- [x] **纯代码工程补强与 Debug 专用 P0 采集工具链（阶段四）**：
  - 抽离 `AppIconCache` 并接入包更新/卸载驱逐与版本号重载，`AppMemoriesSaver` 增加 48 项有界 LRU 上限；
  - 抽离 `RepositoryRules.kt` 并新增纯 JVM Kotlin/JUnit 单测套件（`ModelsTest` / `FocusRepositoryRulesTest` / `ClientBoundaryTest` / `DebugClientLogTest`）接入 `ci.yml` 与 `release.yml` 门禁；
  - 落地编译期变体隔离的 `FocusTelemetry`（`src/release` 常量空桩 + R8 零残留，`src/debug` 有界非阻塞队列 + `FW_P0_V1` JSONL）、Debug App 只读诊断/复制面板、`tools/verify_apk.py` 严格零泄漏门禁、主机采集分析工具（`tools/collect_p0_log.py` / `tools/analyze_p0_session.py`）与 [DEBUG_TELEMETRY.md](DEBUG_TELEMETRY.md) 操作手册。
- [x] **详尽文档完整英文镜像与分目录隔离**：将 8 篇详尽文档按语言严格分离至 `docs/zh/` 与 `docs/en/`（禁止中英文件混放同目录），补齐 1:1 英文版并在 `tools/verify_docs.py` 中增加双语文件集一致性与全链路链接门禁。
