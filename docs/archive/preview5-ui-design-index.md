> [!NOTE]
> **历史归档文件**（原 `docs/UI_DESIGN.md`）：`preview.5/6` 时期的过渡索引。当前现行 UI 规范已整合至 [UI_ARCHITECTURE.md](../zh/UI_ARCHITECTURE.md)。

# UI设计当前入口

preview.5使用已导入m3e-dev-orchestrator与m3e-tactile-ui v2，经Brownfield分诊重构五页。不是换一套背景色，也不改动焦点后端。

完整决策、产品尺寸与官方角色的区分、UI流程/取消/返回、本地化、可访问性及NOT RUN矩阵见[preview5-ui-m3e-v2.md](preview5-ui-m3e-v2.md)。编码前的业务冻结合同见[preview5-ui-brownfield-contract.md](preview5-ui-brownfield-contract.md)，懒加载顺序和版本指纹见[ui-skill-load.json](ui-skill-load.json)。

主题继续使用Google官方AndroidX Compose Material3 1.5.0，无第三方m3e组件库或新Gradle依赖。默认简中/英文资源；包名/UID显示方向不改变真实匹配键。全局开关、API37实验选项、全部单App控制、来源名单、系统参数和错误重试仍可达。

真机截图、字体2x、TalkBack、RTL、横屏/分屏、IME返回以及新版本音频验证必须单列实测；本轮没有自动安装应用或用旧版画面伪装新UI截图。

preview.6局部圆角/关系动效已补，当前决策与回归门转见[preview6-ui-motion.md](preview6-ui-motion.md)。preview.5的“未新增自定义动画”是历史范围，不代表当前仍无动效。
