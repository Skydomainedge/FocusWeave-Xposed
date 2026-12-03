# FocusWeave 演进路线图（Roadmap）

> **当前基线**：`v2.0.0`（`versionCode 20008`，首个正式 Release，提供独立的 `arm64-v8a` 与 `armeabi-v7a` APK）。  
> 本文档汇总已完成里程碑与后续迭代优先级；历史 `preview` 阶段记录已归档至 [docs/archive/](archive/README.md)。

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

### P1 · 后端运行态稳定性修复（源码实审发现项）

- [ ] **根治开机 `RECEIVER` 注册 NPE**：调查 `onSystemServerStarting` 过早调用 `registerReceiverAsUser` 触发首次 `NullPointerException`（当前约 30 秒后重试恢复）的精确启动时序，改为在系统服务就绪后注册或采用退避重试，同时避免失败分支不必要地重置 `preferences`。
- [ ] **消除每 30 秒周期刷新的短暂策略清空窗口**：当前 `PolicyRuntime` 周期刷新复用 `requestReload()` 会先将 `live` 置为 `Verified.EMPTY` 再枚举 PM；计划区分“变更失效立即清空”与“周期保活原子替换”，避免 30 秒间隔的瞬时透传毛刺。
- [ ] **评估单规则身份失效的隔离粒度**：当前任一已启用规则因卸载/UID 变化失效会导致整份 `Verified` 快照降级为空；计划评估是否保持全局保守降级并在 UI/文档中强化提醒，或改为单条失效规则隔离并上报明确诊断状态。

### P2 · 前后端一致性与客户端体验打磨

- [ ] **来源选择器拦截或标注共享 UID 应用**：在 `SourcesScreen` 与 `FocusRepository.updateRule()` 中同步后端策略，禁止将共享 UID 应用静默选入触发来源或明确提示其运行时不会被匹配。
- [ ] **UI 细节对齐与本地化完善**：
  - 统一 `OverviewScreen` 与 `GuideScreen` 在宽屏（`>= 840dp`）下的 `32dp` 水平边距；
  - 在概览技术参数页区分 `SDK == 37`（实验）与 `SDK > 37`（不支持）；
  - 将 `Models.kt` 中硬编码的中文配置校验异常迁移为结构化错误或本地化资源，消除英文界面混出中文提示的问题。
- [ ] **扫描性能优化**：优化 `FocusRepository.scanLocked()` 每次 `onResume()` / 包广播时全量同步加载全部应用图标与重复调用 `getPackagesForUid()` 的开销，改为按需懒加载或增量缓存。

### P3 · 工程基建与跨平台自动化

- [x] **文档体系阶段一与阶段二重构**：已归档历史过程稿，统一设计/兼容/UI/DSP 权威规范，重写 `README.md` 与 `README_EN.md`，补全 `docs/USER_GUIDE.md`、`docs/DEVELOPMENT.md` 与 `CHANGELOG.md`。
- [ ] **跨平台开发与 CI 门禁**：补充 `.gitattributes` 锁定 LF 行尾、修复 `tests/verify-ui.py` 在 Windows 下的 UTF-8 读取与行尾敏感问题、解耦过于僵化的历史源码冻结哈希，并新增 GitHub Actions PR/Push 自动测试与静态校验工作流。
