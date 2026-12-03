> [!NOTE]
> **历史归档文件**（原 `docs/UI_I18N_NAME_PREVIEW8.md`）：`preview.8` 阶段性单语言应用名与标题增量记录。当前现行 UI 规范请见 [UI_ARCHITECTURE.md](../zh/UI_ARCHITECTURE.md)。

# preview.8 · 单语言应用名和标题

本轮C Feature Delta，复用已读i18n/Android XML/UX规则，不更新依赖/导航/动效。用户指出中文英文并排太长，实际资源中app_name及fw_brand默认均为“FocusWeave · 焦点织控”。

修改：默认中文app_name为“焦点织控”，values-en保持“FocusWeave”；两种locale的fw_brand均引用@string/app_name，因此桌面/模块管理页label和应用内顶栏不再独立拼双语名。Android按当前应用配置locale解析资源；没有用语言字符串分支硬编码，也没有新增应用内语言选择器。

普通中文分组标题/辅助文案删去重复incoming/outgoing及GAIN/TRANSIENT标题后缀，改为完整中文；说明中的真实API、UID、包名、枚举标识不机械翻译，以免改变技术含义。已有英文资源保持完整英文。第三方应用名继续采用其PackageManager标签，不擅自翻译别的软件。

只改可见资源与version20007/2.0.0-preview.8及资源测试；MainActivity/组件/screens、动效、音频hook/policy/data、schema、scope、权限、桌面图标层和构建依赖原字节保留。不会为截断去缩小字体或添加双语别名。

测试新增7个资源契约检查：中英文名称、共同品牌alias、普通中文标题无重复英文。现1005项UI源资源检查；原2320JDK断言保留。最终Debug/R8/Lint、签名连续性、包级校验及aapt分别解析默认/英文app_name/fw_brand资源值，见同次build-receipt.json。

未自动安装、切换设备语言、改用户配置或重启。系统Launcher或管理器可能缓存旧名称，覆盖更新后何时刷新取决于实际宿主；不以源码资源或aapt解析代替实机locale切换验收。不修改之前已知的receiver启动NPE。
