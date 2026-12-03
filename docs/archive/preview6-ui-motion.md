> [!NOTE]
> **历史归档文件**（原 `docs/UI_MOTION_PREVIEW6.md`）：`preview.6` 阶段性动效增量记录（其中顶层 Tab 的 crossfade 方案已被 `preview.7` 替换为整页横滑）。当前现行 UI 规范请见 [UI_ARCHITECTURE.md](../zh/UI_ARCHITECTURE.md)。

# preview.6 · 搜索、分组圆角、图标与关系动效

## 分诊/来源

本次为m3e-dev-orchestrator C Feature Delta，不重新做全页面Brownfield。沿用preview.5的主题/route业务所有权/数据/资源与后端冻结，增量仅在圆角、页面视觉关系、披露区和图标。

已读同指纹缓存：专家2.0.0 M3E-V2-20261202-S5-C14-436903cdc170、version-lock、visual/layout、motion、UX与交付审计规则。另按需读取C剧本和AndroidX Material3 1.5.0官方MotionScheme.kt公共接口段；该源文件返回被截断，仅确认公共default/fast spatial/effects接口，不宣称全文件读完。Kotlin最终编译验证实际消费版本，未升级依赖、不使用internal或伪造LocalMotionScheme。

官方原源码依据：Material3 1.5.0 sources JAR SHA256 d389bb542a1637dc202e715b279a178be1b0d51886234fe2810a92427c07b2a6；MotionScheme的空间/透明度职责分别说明于public函数注释。

## 圆角规则

- 搜索：公共CircleShape表达full corner，使用TextField保留label/IME/清空/输入焦点。外层tonal Surface与边框明确聚焦状态，非聚焦1dp、聚焦2dp为本产品选型，颜色走主题角色，不称官方固定边框值。颜色使用fastEffectsSpec，系统禁用动画时snap。
- 列表：每个真实过滤分组独立判断。单项四角large；首项top large/bottom extraSmall；中项四角extraSmall；末项top extraSmall/bottom large。来自MaterialTheme.shapes公共corner size，非一张自编dp圆角表。保留2dp组内间距；截图不能替代点击边界测试。
- 配置/其他App两组、可见/不可用已保存来源两组，各按实际count/index生成，搜索结果改变后重新正确识别组首末。
- Surface与点击行同shape，clip在clickable/toggleable之前，ripple不应越过圆角。已选来源secondaryContainer/onSecondaryContainer，未选surfaceContainer/onSurface；checked语义、32上限、last removal确认原逻辑保持。
- AppAvatar图像/品牌在UI中按主题medium裁剪；不再只给缺省占位符圆角。

## 图标

Manifest改用mipmap/ic_launcher和roundIcon/ic_launcher_round。v26目录提供背景/前景自适应图层，v33增加monochrome供桌面主题图标使用。品牌路径限制在安全中心区域；fallback/ic_focusweave本身具有透明圆角外轮廓。

桌面的最终轮廓由Launcher的adaptive mask决定，可能是圆/圆角矩形/设备自定义形状。不能声称App可强制所有Launcher显示相同半径；in-app logo则由自身vector+Compose clip明确保证圆角。没有新增权限或更改launcher入口/包名。

## 路由动效关系

| 路径 | 视觉关系 | 来源/产品裁决 |
|---|---|---|
| 概览/应用/指南顶层切换 | 同级crossfade，不装成push/pop | 产品IA选择；alpha用主题effects |
| 应用列表→规则→来源 | 新页从逻辑end进入，旧页向start轻移并淡出 | offset方向按真实LayoutDirection；旧页1/5宽位移是产品幅度，非官方token |
| 来源→规则→应用列表 | 上述方向反向，退出页向end离开 | 与层级返回一致，无修改音频业务 |
| 不同App详情替换 | crossfade，不假装跨App父子 | RouteMotion.REPLACE |
| 标题/返回icon | 路由内容crossfade | 当前按钮再做实时owner校验 |
| 底栏/侧栏出现消失 | 纵向/横向展开收起+fade | 同一窗口只选一种navigation chrome处理insets |
| 技术/指南/身份安全区 | expand/shrink+fade，纵向Column保持多子内容布局 | WeaveDisclosure；不让AnimatedVisibility默认Box重叠 |
| Switch/Radio/Dialog点击 | 继续Material内建反馈，数据动作即时 | 不以动画结束回调保存数据，不自编haptic/无限形变 |

所有自定义动画使用MaterialTheme.motionScheme的defaultSpatialSpec与default/fastEffectsSpec；空间不能借用alpha spec或相反。不硬编码毫秒、不把spring伪装成固定settling时间。

## 动态效果关闭与异常

WeaveMotion通过只读ContentObserver观察系统ANIMATOR_DURATION_SCALE，兼顾ValueAnimator.areAnimatorsEnabled；0时route None/snap、披露直接显示隐藏、搜索颜色snap。非0的时间缩放交给平台Compose，不双重乘缩放。

设置读取/observer注册/回调/注销分别保护RuntimeException（含SecurityException），不可用时保守关动画，不阻止UI使用、不修改系统设置。observer随Composition注册/释放，无常驻Root服务或新权限。

## 动画期间的数据与输入

AnimatedContent的目标是不可变RootRoute(page/package/depth)，每份进/退内容从targetRoute查真实App和状态，不能从外层新selected把旧页面画成新App。root仍持有page/selected/sources，没有新增导航库/业务backstack。

AppUiMemory按package保存query/system/detailScroll/sourceScroll，并用Saver恢复；屏幕内部saveable按route key保存。返回不依赖退场结束后才恢复。已访问很多App时此内存/Bundle可能变大，未做压力测试，不承诺无限历史。

退场RouteInteraction：清除accessibility子语义、指针Initial-pass隔离、preview-key消费和focusGroup进入取消；LocalWeaveInteractionAllowed在事件执行时读取isCurrent(targetRoute)，公共switch/radio、来源编辑、clear确认、Overview主控均guard。它只阻止未接受的旧页事件，已被用户接受并排队的正常repository变更仍按原串行保存。

IME返回顺序仍先隐藏输入、再sources→detail→list；根refresh保留单入口，异常或动画中断不重放业务写入。没有触碰scope、Snapshot模型/serializer、UID/名单校验、hook、policy或正式错误诊断。

## 验证与NOT RUN

新增RouteMotionTest19断言：同路由/重复tab/同级tab/两层前进返回/不同Appreplace/RTL符号。原2281JDK断言保持，总2300（最终实数以同次回执为准）。源码/资源合同新增motion、形状、ownerguard和adaptive icon检查，Manifest只允许icon/roundIcon变化，其余声明对比冻结。

两轮集成Debug/Lint通过；最终冻结Debug/R8/Lint/同证书签名/全DEX无探针/产物CRC和成员逐字节检查另附回执。

本轮未安装、未修改系统动画值、未更改用户规则或重启；真实帧率/快速切页A-B-A/RTL/缩放0/桌面图标遮罩/键盘与读屏及新版本音频NOT RUN。普通BackHandler+关系动画不是predictive back手势进度支持，不能混称。

回滚：证据包含本次before-source.zip及preview5→preview6差异；仅退UI/icon补丁，不清除用户schema1配置。
