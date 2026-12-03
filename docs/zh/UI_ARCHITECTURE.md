# FocusWeave UI 架构与交互规范

**简体中文** · [English](../en/UI_ARCHITECTURE.md)

> 本文档为 `v2.0.0` 现行客户端界面的**单一权威规范**，直接依据 `app/src/main/java/io/github/focusweave/{ui,data}/`、`app/src/main/res/` 及 `tests/verify-ui.py` 当前源码编写。历史 `preview.5`–`preview.8` 阶段性过程记录已归档至 [docs/archive/](../archive/README.md)。

---

## 1. 技术基线与设计边界

- **官方 UI 工具链**：完全基于 Google AndroidX Jetpack Compose 与 Material 3 公共 API，不引入第三方 M3E 封装库或额外导航框架：
  - Kotlin / Compose Compiler `2.4.21`
  - Compose UI / Foundation `1.12.0`
  - Compose Material 3 `1.5.0`（含官方 `MaterialExpressiveTheme` 与 `MaterialTheme.motionScheme`）
- **动态色彩**：`MainActivity` 在 `minSdk 32` 上直接使用 `dynamicDarkColorScheme(context)` / `dynamicLightColorScheme(context)` 驱动 `MaterialExpressiveTheme`，不写死字面量业务色值。
- **Opt-In 约束**：严禁文件级 `@file:OptIn`，仅在 `MainActivity` 与 `WeaveMotion` 按需使用最小范围的 `@OptIn(ExperimentalMaterial3Api::class, ...)`，不依赖实验性装饰 API（如 `ExperimentalMaterial3ExpressiveApi`）。
- **状态诚实原则**：UI 只展示**本地配置状态**与**框架远程接口提交状态**，明确区分「本地保存」「接口 commit 成功」「system_server 实际消费」与「真实听感效果」，不展示虚假的“Hook 正在运行”仪表盘或音量百分比滑块。

---

## 2. 信息架构与状态所有权

### 2.1 五页结构与路由模型

界面采用 **3 个顶层目的地 + 2 层下钻页面** 的极简结构，无外部 Navigation 依赖，由 `MainActivity` 统一持有不可变路由标识 `RootRoute(page: Int, selected: String?, sources: Boolean)`：

```mermaid
flowchart LR
    T0["Tab 0: 概览\nOverviewScreen (depth=0)"]
    T1["Tab 1: 应用\nAppsScreen (depth=0)"]
    T2["Tab 2: 指南\nGuideScreen (depth=0)"]
    D1["规则详情\nRuleDetailScreen (depth=1)"]
    D2["触发来源选择\nSourcesScreen (depth=2)"]

    T0 <-->|"双向整页横滑 (TAB)"| T1
    T1 <-->|"双向整页横滑 (TAB)"| T2
    T0 -. "管理应用按钮" .-> T1
    T1 <-->|"层级进退 (FORWARD / BACK)"| D1
    D1 <-->|"层级进退 (FORWARD / BACK)"| D2
```

| 页面 | 源码入口 | 核心职责 |
| --- | --- | --- |
| **概览** | `OverviewScreens.kt` → `OverviewScreen` | 本地总开关 Hero 区（`primaryContainer`）、已开启/已配置规则计数、框架连接与接口提交状态、可展开技术参数（Android/API、运行路线、作用域原文、revision/syncedRevision、扫描数、API 37 实验开关）与安全边界摘要 |
| **应用** | `AppScreens.kt` → `AppsScreen` | 名称/包名/UID 实时搜索、系统应用筛选；按「已配置」与「其他应用」分为两组连续圆角列表；加载中与扫描失败时均保留上次列表 |
| **规则详情** | `AppScreens.kt` → `RuleDetailScreen` | 完整包名/UID/targetSdk 身份块、单应用规则开关、受打断保护（永久失焦、短暂打断、三选一压低策略、触发来源入口）、主动请求礼让开关、可展开身份与安全边界披露区 |
| **触发来源** | `AppScreens.kt` → `SourcesScreen` | 按真实包名和 UID 选择触发来源（上限 32），明示“空名单 = 所有合格来源”，已保存但当前扫描不可用的包保留在独立分组供移除 |
| **指南** | `OverviewScreens.kt` → `GuideScreen` | 三步开始指引、受打断/礼让选项语义、安全边界说明，以及可展开的保存/限制/身份/版本路线/DSP 细节 |

### 2.2 状态持久化、宽屏适配与返回顺序

- **单一业务数据源**：`FocusRepository` 单例在 `Dispatchers.IO + Mutex` 上串行执行本地 `focusweave_local` 持久化、PM 扫描与 `XposedService` 远程提交，并通过 `StateFlow<UiState>` 向 UI 暴露不可变状态；`MainActivity.onResume()` 与包变更广播触发 `repository.refresh()`。
- **路由与滚动状态提升**：
  - `MainActivity` 通过 `rememberSaveable` 持有 `page`、`selected`、`sources`、`appQuery`、`appSystem`；
  - 三个顶层页各自持有独立的 `LazyListState`（`overviewScroll` / `appScroll` / `guideScroll`）；
  - 下钻页面按包名通过自定义 `AppMemoriesSaver` 持久化 `AppUiMemory(query, system, detailScroll, sourceScroll)`，配合 `rememberSaveableStateHolder` 以 `route.key` 隔离页面内部保存态（注：该映射随访问过的应用数增长，尚未做超大量历史压力测试）。
- **宽窄屏导航自适应**：
  - 以 `WeaveLayout.railThreshold = 840.dp`（产品选型断点，基于 `BoxWithConstraints` 真实可用宽度）在窄屏 `NavigationBar` 与宽屏 `NavigationRail` 之间切换；两者共享同一 `page` 状态，仅在 `route.depth == 0` 时显示。
  - 内容区统一限定最大阅读宽度 `WeaveLayout.readingWidth = 840.dp`；`Scaffold` 仅消费一次系统 insets，内容容器唯一挂载 `.consumeWindowInsets(padding).imePadding()`。
- **返回键优先级**：`BackHandler` 按 **关闭键盘并清除焦点（若 IME 可见） → 退出触发来源页 → 退出规则详情页 → 交给系统** 顺序执行；这里使用标准 `BackHandler`，不包含预测性返回（Predictive Back）手势进度动画。

---

## 3. 视觉系统、组件契约与图标

### 3.1 官方角色与产品选型的区分

| 设计维度 | 归属 | 现行实现 |
| --- | --- | --- |
| 色彩 / 字阶 / 圆角基准 | Material 3 1.5.0 公共角色 | `MaterialTheme.colorScheme`、`MaterialTheme.typography`、`MaterialTheme.shapes` |
| 布局尺寸常量 | 产品选型（`WeaveLayout`） | `gutter = 20.dp`、`wideGutter = 32.dp`、`sectionGap = 24.dp`、`itemGap = 12.dp`、`inset = 16.dp`、`rowMinimum = 64.dp`、`readingWidth / railThreshold = 840.dp` |
| 最小触控区域 | Android 指南 + 产品余量 | 交互行最小高度 `64.dp`（高于 48dp 基线），图标按钮/文本按钮 ≥ `48.dp` |

> [!NOTE]
> **响应式水平边距统一**：五页（`OverviewScreen`、`GuideScreen`、`AppsScreen`、`RuleDetailScreen`、`SourcesScreen`）统一按 `BoxWithConstraints` 可用宽度在 `>= WeaveLayout.railThreshold (840.dp)` 时切换为 `WeaveLayout.wideGutter (32.dp)`，窄屏保持 `WeaveLayout.gutter (20.dp)`。

### 3.2 分组圆角与核心公共组件

- **动态分组圆角（`GroupedRowShape.kt`）**：`groupedRowShape(index, count)` 依据 `MaterialTheme.shapes.large`（外角）与 `extraSmall`（内角）在每个真实过滤分组内动态计算圆角（使用 `topStart / topEnd / bottomStart / bottomEnd` 适配 RTL）：
  - 单项：四角 `large`；
  - 首项：上 `large` / 下 `extraSmall`；
  - 中项：四角 `extraSmall`；
  - 末项：上 `extraSmall` / 下 `large`；
  - 组内列表项间距 `2.dp`；外层 `Surface` 与内部点击容器共享同一 `shape` 且先 `.clip(shape)` 再 `.clickable/.toggleable`，确保水波纹不越界。
- **搜索胶囊（`WeaveComponents.kt` → `SearchField`）**：使用 `CircleShape` + 主题色边框（非聚焦 `1.dp outlineVariant`，聚焦 `2.dp primary`，颜色走 `fastEffectsSpec`）；IME 动作设为 `ImeAction.Search`，仅收起键盘并清除焦点，不触发多余配置写入。
- **公共组件集（`WeaveComponents.kt`）**：统一暴露 `PageTitle`、`SectionTitle`、`GroupSurface`、`SettingSwitch`、`ChoiceRow`、`Notice`、`AppAvatar`（按可见项在 `Dispatchers.IO` 异步解码图标并配 96 项 `LruCache`，按 `MaterialTheme.shapes.medium` 裁剪）、`appBlockReason`（基于 `Models.kt` 的唯一 `BlockReason` 枚举映射）、`MetaRow`、`SearchField`、`StateNotices`。
- **图标体系**：
  - 桌面图标通过 `mipmap-anydpi-v26` 提供前景/背景自适应图层，在 `mipmap-anydpi-v33` 补充 `monochrome` 图层以支持 Android 13+ 主题图标；最终外轮廓由系统 Launcher 遮罩决定。
  - 应用内品牌标识 `drawable/ic_focusweave.xml` 自带透明圆角轮廓，不在 RTL 下镜像；仅方向性返回图标 `ic_ui_back.xml` 开启 `autoMirrored="true"`。

---

## 4. 动效拓扑、系统减动效与退场隔离

### 4.1 路由转场拓扑（`RouteMotion.java` + `MainActivity.kt`）

所有自定义转场均使用 `MaterialTheme.motionScheme` 公共接口（空间位移用 `defaultSpatialSpec`，透明度/颜色用 `defaultEffectsSpec` / `fastEffectsSpec`），不硬编码毫秒时长：

| 拓扑类型（`RouteMotion`） | 触发场景 | 现行视觉效果 |
| --- | --- | --- |
| `TAB` | 同在 `depth == 0` 切换顶层目的地（概览 / 应用 / 指南） | 整页按目的地顺序做**双向等宽水平横滑**（`±width`，RTL 自动反转），**不叠加淡入淡出**避免页面闪烁；跨两格仍只移动一个视口；顶栏标题按 `route.depth` 触发，同级切换不重播标题 Crossfade |
| `FORWARD` | 列表 → 规则详情 → 触发来源 | 新页从逻辑 `end` 滑入并淡入；旧页向逻辑 `start` 移动 `1/5` 宽视差并快速淡出 |
| `BACK` | 触发来源 → 规则详情 → 列表 | 与 `FORWARD` 严格对称反向 |
| `REPLACE` | 跨不同应用包名直接切换详情/来源页 | 纯净 Crossfade，不伪装成父子层级 |
| `NONE` | 重复当前路由 | `EnterTransition.None togetherWith ExitTransition.None` |

- **展开与收起（`WeaveDisclosure`）**：技术参数、指南细节、详情安全区及底栏显示/隐藏使用 `expandVertically / shrinkVertically + fadeIn / fadeOut`，并显式包裹纵向 `Column(spacedBy(16.dp))` 防止子项重叠；宽屏侧栏使用 `expandHorizontally / shrinkHorizontally + fade`。

### 4.2 减动效实时监听（`WeaveMotion.kt`）

- 通过 `ContentObserver` 只读监听系统 `Settings.Global.ANIMATOR_DURATION_SCALE`，同时检查 `ValueAnimator.areAnimatorsEnabled()`。
- 当动画缩放为 `0`、系统关闭动画或读取/注册出现 `RuntimeException`（含 `SecurityException`）时，保守置 `LocalWeaveReduceMotion = true`：路由转场切换为 `None / snap`，披露区直接显隐，搜索框颜色使用 `snap()`。非零缩放交由平台 Compose 原生处理，不重复乘算。

### 4.3 退场页输入与无障碍隔离（`RouteInteraction`）

在转场动画期间，退场页与非当前内容会被彻底去活化，防止快速连点触发旧页面误写：
1. **无障碍隔离**：非当前页挂载 `.clearAndSetSemantics {}`，避免 TalkBack 聚焦退场节点；
2. **指针拦截**：非当前页覆盖 `matchParentSize()` 并在 `PointerEventPass.Initial` 阶段消费全部指针事件；
3. **键盘与焦点隔离**：`.onPreviewKeyEvent { !allowed() }` + `.focusProperties { onEnter = { if (!allowed()) cancelFocusChange() } }.focusGroup()`；
4. **事件时二次校验**：通过 `LocalWeaveInteractionAllowed` 在事件执行瞬间重新比对 `isCurrent(targetRoute)`，覆盖总开关、规则开关、单选、来源勾选、清空确认与导航点击。

---

## 5. 来源选择安全交互与当前已知边界

- **空名单语义与防误扩大**：空 `sources` 名单代表“所有合格普通媒体与普通通知来源”，而非“不选任何来源”。[`SourceSelection.java`](../../app/src/main/java/io/github/focusweave/ui/SourceSelection.java) 保证：
  - 达到 32 上限时重复选中同一项保持幂等，不会反转为取消；
  - 同 UID 不可新增；
  - 取消最后一项（或快速连点排队取消至空）不会静默写空，必须弹出 `AlertDialog` 经用户明确确认「使用所有合格来源」后才写入 `emptyList()`；取消或关闭对话框不产生任何配置写入。
- **已保存不可用项**：已卸载或当前扫描未命中的历史来源会归入独立分组，保持包名可见并允许移除，不做自动替换或别名迁移。
- **共享 UID 一致性拦截**：`SourceSelection.update`、`SourcesScreen` 与 `FocusRepository.updateRule()` 同步禁止新增共享 UID 应用作为触发来源，并在候选列表中置灰展示明确原因（已保存的历史旧项仍允许取消勾选），与后端 `PolicyRuntime.verify()` 行为完全对齐。

---

## 6. 国际化、BiDi 与无障碍实现

- **双语资源体系**：默认简体中文（`res/values/`）与完整英文（`res/values-en/`）一一对应，按职责划分前缀（`fw_`、`ov_`、`al_`、`rd_`、`sp_`、`gd_`、`dt_`），严禁在 UI、Repository 与 `Models.kt` 代码中硬编码业务字符串（已由 `tests/verify-ui.py` 强制校验）。
- **单语言应用名**：中文 `app_name = 焦点织控`，英文 `app_name = FocusWeave`，顶栏 `fw_brand` 直接引用 `@string/app_name`，由系统按应用 Locale 自动解析，无应用内语言切换器。
- **占位符、复数与 BiDi**：全部格式化参数使用显式位置占位符（如 `%1$d`），所有计数使用 `plurals`（英文提供 `one/other`，中文提供 `other`）；包名与 UID 经 `BidiFormatter.getInstance().unicodeWrap(...)` 包装展示而不改变真实匹配键；技术数字经 `NumberFormat.getIntegerInstance(locale)` 格式化。
- **结构化校验错误与阻断原因**：[`Models.kt`](../../app/src/main/java/io/github/focusweave/data/Models.kt) 使用 `SnapshotValidationException(SnapshotError)` 与 `BlockReason` 枚举向 `FocusRepository` 与 UI 传递类型化错误，全部展示文案均经双语资源本地化。
- **无障碍语义**：
  - `SettingSwitch`、`ChoiceRow`、`SourceChoice` 与概览主控行均由外层整行持有唯一交互回调与语义角色（`Role.Switch` / `Role.RadioButton` / `Role.Checkbox`），内部装饰控件清除重复语义（`clearAndSetSemantics`）；
  - `ChoiceRow` 压低策略组包裹 `selectableGroup()`；
  - `PageTitle`、`SectionTitle` 标记 `heading()`；错误提示 `Notice(isError = true)` 标记 `LiveRegionMode.Polite`；折叠标题通过 `stateDescription` 播报展开/收起状态。

---

## 7. 验证覆盖与实机待测边界

| 验证层级 | 现有自动化手段 | 证明范围 | 不可据此推断 |
| --- | --- | --- | --- |
| 纯逻辑单测 | `tests/SourceSelectionTest.java`、`tests/RouteMotionTest.java` | 来源增删幂等/满额/末项防误空、路由拓扑分类与 LTR/RTL 符号 | 实际 Compose 渲染、触摸命中或动画帧率 |
| 源码与资源契约 | `tests/verify-ui.py`（注：默认假定 LF 与 UTF-8 环境） | 路由与状态所有权、无探针/无额外权限、圆角/动效/退场隔离接线、双语资源键与占位符完全对齐、图标结构 | 视觉观感、真机排版、无障碍朗读或 Locale 实际切换 |
| 构建与 APK 静态检验 | Gradle Debug/Release/Lint + `tools/verify_apk.py` | R8 混淆、资源收缩、单 ABI 原生库白名单、全 DEX 无探针与框架 API 打包 | 真机 UI 交互、大字体、横竖屏与动效流畅度 |

**以下实机 UI 验收项仍为待测（NOT RUN）**：真实设备动态明暗色、200% 大字体与长英文折行、RTL / 伪语言布局、TalkBack 读屏与物理键盘遍历、窄窗/分屏与宽屏 `NavigationRail` 切换、IME 弹出与返回顺序、底栏横滑与快速反转帧率、系统动画缩放 0 实时切换、各 OEM Launcher 自适应/单色图标遮罩。
