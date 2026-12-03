> [!NOTE]
> **历史归档文件**（原 `docs/UI_M3E_V2.md`）：`preview.5` 阶段性重构记录（其中关于不新增动画的描述已被 `preview.6/7` 替代）。当前现行 UI 规范请见 [UI_ARCHITECTURE.md](../zh/UI_ARCHITECTURE.md)。

# preview.5 · M3E v2 全页面重构决策与交付

## 分诊与边界

采用 m3e-dev-orchestrator 的 B Brownfield 剧本，显式覆盖现有五页的内容布局/组件，但不更换根 MaterialExpressiveTheme、repository 单例或 route/state 所有权。编码前已保存86文件的before-source.zip与SHA清单；可从本轮证据归档回退UI，不回滚用户数据。

已读取安装的专家2.0.0指纹 M3E-V2-20261202-S5-C14-436903cdc170，与中枢expert-index绑定一致。主lane为官方 androidx.compose.material3:material3:1.5.0，项目原有Kotlin2.4.21/Compose1.12.0/SDK37不升级。不从参考App继承其minSdk/targetSDK。Skill内容按动作逐文件读取，未读整个source-citations或整个Skill库；读取回执见UI_SKILL_LOAD.json。

## 信息架构和容器

概览/应用/指南仍为三个顶层目的地；应用→详情→来源为原有两个下钻状态，不新增导航依赖。来源是需要反复检查包名的持续选择任务，因此保留页面而不是挤入sheet；清空名单将从受限来源扩大到所有合格来源，使用明确确认Dialog。取消/返回不写入，其他选择按原即时保存。

- 概览：单个primaryContainer本地主控区域，规则计数和管理应用入口，框架连接/配置接口提交，技术参数展开。不是“Hook工作正常”仪表盘。
- 应用：名称/包名/UID搜索、系统应用筛选；已配置和其他应用分组，用连续surface行而非逐项大卡片。空结果、加载、扫描失败与旧列表可同时表达。
- 规则：紧凑身份区、此应用开关、incoming保护、duck单选、来源入口、outgoing礼让；身份和安全说明按需展开。所有策略、UID限制和schema保持。
- 来源：当前计数、空名单语义、包名UID的真实选择、32上限、不可用已保存项可移除。同名App不互通，不自动改source别名。
- 指南：三个开始步骤，控制含义、边界及可展开技术细节；不再把全部说明放成同款圆角卡墙。

## 设计值分类

| 选择 | 归属 | 本项目表达 | 依据/边界 |
|---|---|---|---|
| 色彩/文字/圆角 | 官方公共API角色 | MaterialTheme.colorScheme/typography/shapes | 官方Material3 1.5.0，不引用internal token或自称精确全局视觉token |
| 根主题/动态明暗色 | 既有公共接缝 | MaterialExpressiveTheme + dynamicLight/DarkColorScheme | minSdk32已具动态色API，不顺手改其他系统主题 |
| 主要内容间距 | 产品选择 | compact20dp，宽区32dp候选，section24/inner16/row64dp | 不声称是Google通用间距规范；各页面实际值以源码为准 |
| 触区 | Android适用指南+产品实现 | row min64dp，标准IconButton/TextButton最低目标 | SRC:touch-target-minimum；源码不等于实机点击范围验证 |
| 阅读宽度/rail断点 | 产品选择 | 840dp，按真实可用BoxWithConstraints宽度 | 不是未经验证的官方WindowSizeClass阈值；无新adaptive库 |
| 图标 | 产品自有vector+已有导航资产 | 24dp导航/动作，48dp应用图标；返回autoMirrored | logo不全镜像；不宣称新图标来自下载的官方Symbols包 |
| 动画/触觉 | 明确不新增 | 仅组件既有反馈，没有自编spring/无限morph/振动 | 无参数API冲突，不加载无关跨Web/KMP台账章节 |

## 状态和HCI

route仍由根page/selected/sources拥有；搜索/系统筛选移至同一根saveable位置，五页滚动状态根持有。窄/宽bar/rail共用page，不复制业务状态。普通返回首先关闭IME，再来源→详情→应用列表；这里只用受支持BackHandler，不冒称预测返回进度动画。

Scaffold消费一次系统insets，内容owner处理IME，列表不再各自重复预留。搜索IME Search只关闭输入，不提交重复策略写入。Switch/Radio/Checkbox由外层行拥有唯一回调和语义，内部装饰控制清理重复语义。API37实验开关和总开关在错误后仍能重试，不因localError锁死；保存失败保留repository既有保护。

来源更新以执行时current.sources计算，独立纯Java SourceSelection保证重复选中满额时幂等。未确认的最后一项取消不允许写空；确认清空才扩大范围。与preview.4相比，这是明确的UI防误操作增量，不是后端策略变化。新增12个JDK断言验证实际helper，不把Python模拟当Android触摸通过。

## i18n/l10n与可访问性

Android XML路线，默认简体中文，values-en为新增UI完整英文；所有新UI可见短句、状态和a11y操作进入资源，位置参数和plurals quantity/插值分别核对。包名/UID使用BidiFormatter包装显示，真实key不改变。数值技术值使用Locale格式化。repository只是文案资源化，仍按稳定system/android字符串判断scope，不根据译文决定业务。

冻结Models中的内部validation异常仍为原中文，系统/模型异常e.message可能作为本地化外层的详情显示，因此不声称全应用包括所有内部错误已完整英文或翻译人工审校。没有加语言切换/持久化locale功能。真正locale切换、英文压力、en-XA/ar-XB、字体2x、TalkBack/键盘/RTL都需设备验收，不能由XML存在推断通过。

## 冻结和回归

hook/**、policy/**、FocusAccess、Models/编码、META-INF scope system、manifest/权限、构建依赖/Gradle设置均逐字节或依赖声明冻结。repository的身份/数量/来源新增/扫描/commit/重试顺序保持，只有字符串资源和等价blockedReason展示映射改动。不恢复探针、不自动安装、不改管理器作用域或用户规则。

测试分层：UI源码/资源合同、SourceSelection JVM、既有2269后端断言、Gradle Debug/R8/Lint、最终APK元数据/全DEX无探针/签名连续性/归档校验。精确结果在同次build-receipt.json。首次集成编译通过但Lint发现缺少launcher/description英文，已补；审查发现错误后主开关锁死/满额重复选择反转，已修。首次诊断产物不作为最终交付。

## UX矩阵与未测边界

| 场景 | 本轮层级 |
|---|---|
| 五页路由/原策略映射/所有参数可查看 | 源码检查，最终构建另验 |
| 所有新增资源/占位符/复数other/唯一ID | XML与源码检查 |
| 空来源扩大确认/满额幂等/排队取消 | JVM实际helper测试+界面接线源码；Dialog触摸NOT RUN |
| 默认/暗色动态色、真实窗口resize | 实机NOT RUN |
| IME返回/字体2x/英文长文/RTL/TalkBack/单手 | 实机NOT RUN |
| 新版音频行为 | NOT RUN；后端冻结不代替版本真机回归 |
| 源码/签名/全DEX无探针 | 本轮构建验包回执 |

没有自动安装UI或生成伪造真机截图。UI重构“已编译”不等于视觉/无障碍验收；建议更新后先审概览、搜索返回、规则页和来源清空取消，再做字体/方向压力回归。

来源：安装专家references/visual-and-layout.md、ux-flows-and-hci.md、i18n-and-l10n.md、component-recipes.md、motion-and-morph.md和Android resource template/usage；官方 https://developer.android.com/develop/ui/compose/designsystems/material3 与固定release source。SRC是静态依据锚点，不是产品认证。
