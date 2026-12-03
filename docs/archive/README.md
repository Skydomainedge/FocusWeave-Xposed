# 历史过程文档归档（Archive）

> [!NOTE]
> 本目录仅用于保留 `v2.0.0` 正式版发布前各 `preview` 迭代的阶段性验收记录、UI 冻结合同与增量交付回执，以便审计与历史溯源。  
> **本目录内的内容可能已被后续迭代推翻，请勿作为当前实现规范。**

## 当前权威文档入口

| 主题 | 请阅读当前权威文档 |
| --- | --- |
| 用户安装、配置配方与排障 | [docs/zh/USER_GUIDE.md](../zh/USER_GUIDE.md) |
| 音频焦点机制与双 Hook 设计 | [docs/zh/AUDIO_FOCUS_DESIGN.md](../zh/AUDIO_FOCUS_DESIGN.md) |
| UI 架构、动效、圆角与国际化现行规范 | [docs/zh/UI_ARCHITECTURE.md](../zh/UI_ARCHITECTURE.md) |
| API 兼容矩阵、测试边界与实机验证状态 | [docs/zh/COMPATIBILITY.md](../zh/COMPATIBILITY.md) |
| DSP 共存审计与硬约束 | [docs/zh/DSP_COMPATIBILITY.md](../zh/DSP_COMPATIBILITY.md) |
| 源码构建、测试与发布工程手册 | [docs/zh/DEVELOPMENT.md](../zh/DEVELOPMENT.md) |
| 版本规划与后续待办 | [docs/zh/ROADMAP.md](../zh/ROADMAP.md) |

## 归档清单

| 文件 | 对应阶段 | 原始用途 | 现行替代文档 |
| --- | --- | --- | --- |
| [v2.0.0-acceptance.md](v2.0.0-acceptance.md) | `v2.0.0` | 首个正式 Release 验收与发布流程备忘 | [DEVELOPMENT.md](../zh/DEVELOPMENT.md) · [COMPATIBILITY.md](../zh/COMPATIBILITY.md) |
| [preview3-device-acceptance.md](preview3-device-acceptance.md) | `2.0.0-preview.3` | OnePlus PJZ110 (Android 16 / API 36) 探针日志有限核心验收与探针拆除要求 | [COMPATIBILITY.md](../zh/COMPATIBILITY.md) |
| [preview5-ui-design-index.md](preview5-ui-design-index.md) | `2.0.0-preview.5` | 历史 UI 文档过渡索引 | [UI_ARCHITECTURE.md](../zh/UI_ARCHITECTURE.md) |
| [preview5-ui-brownfield-contract.md](preview5-ui-brownfield-contract.md) | `2.0.0-preview.5` | M3E v2 Brownfield 编码前业务冻结合同 | [UI_ARCHITECTURE.md](../zh/UI_ARCHITECTURE.md) |
| [preview5-ui-m3e-v2.md](preview5-ui-m3e-v2.md) | `2.0.0-preview.5` | 五页全页面重构交付决策记录（注：其中“不新增动画”已被后续版本替代） | [UI_ARCHITECTURE.md](../zh/UI_ARCHITECTURE.md) |
| [preview6-ui-motion.md](preview6-ui-motion.md) | `2.0.0-preview.6` | 搜索胶囊、分组圆角、自适应图标与关系动效增量（注：顶层 Tab 动效已被 preview.7 替代） | [UI_ARCHITECTURE.md](../zh/UI_ARCHITECTURE.md) |
| [preview7-ui-tab-slide.md](preview7-ui-tab-slide.md) | `2.0.0-preview.7` | 底栏目的地双向整页横滑增量记录 | [UI_ARCHITECTURE.md](../zh/UI_ARCHITECTURE.md) |
| [preview8-ui-i18n-name.md](preview8-ui-i18n-name.md) | `2.0.0-preview.8` | 单语言应用名与中文标题去重增量记录 | [UI_ARCHITECTURE.md](../zh/UI_ARCHITECTURE.md) |
| [ui-skill-load.json](ui-skill-load.json) | `preview.5–7` | 研发期 AI Skill 懒加载哈希审计日志 | 仅作历史审计留存 |
