# FocusWeave · 焦点织控

基于 [auag0/DisableAudioFocus](https://github.com/auag0/DisableAudioFocus) 技术原理重新设计的按应用音频焦点管理器。新名称意为「将多个音源的焦点关系织成明确规则」，不再全局禁用 AudioFocus。

**当前是 2.0.0-preview.8 开发预览，不是完成真机认证的稳定版。默认所有策略关闭。**

## preview.8：应用名按语言单独显示

中文名称“焦点织控”，英文名称“FocusWeave”。顶栏品牌和桌面/管理器label共用app_name语言资源，不再中英并排。普通中文分组标题去掉重复英文，保留准确技术标识；第三方App名称不改。

不新增语言选择器，不改动效/焦点/数据/权限/图标/依赖。详见[单语言命名说明](docs/UI_I18N_NAME_PREVIEW8.md)，实际设备语言切换仍待验收。

## 变化

- 迁移到 `io.github.libxposed:api:102.0.0`，现代入口和元数据，无 legacy API。
- Android 构建目标：`minSdk 32 / compileSdk 37 / targetSdk 37`。API 32–34 与 API 35–36 自动选择不同平台 profile；35+ 原请求资格不绕过。API 37 默认透传，需要明确实验开关及完整结构契约匹配，仍未经真机验证。
- 仅在 `system_server` 中精细处理 `FocusRequester` 的 winner/loser 配对。真实 request、abandon、死亡清理仍走系统。不伪造 GRANTED，不全局关闭焦点。
- 当前用户应用扫描、包名/完整 UID 校验、共享 UID 拒绝、安装状态检查、来源白名单。
- 单应用永久失焦保护、短暂失焦保护、三种 duck 策略和请求方礼让策略。
- Google 官方 [AndroidX Compose Material 3 Expressive](https://github.com/androidx/androidx/tree/androidx-main/compose/material3)，固定 Material3 `1.5.0`；动态颜色、明暗主题、状态参数列表。
- 不挂载音频配置、不创建 AudioEffect、不修改 HAL、DSP、PCM 或媒体流总音量、不重启 audioserver。

## 策略含义

| 控件 | 实际作用 |
|---|---|
| 忽略普通媒体永久失焦 | 合格来源请求 GAIN 时，保留当前选定媒体的播放与焦点栈条目 |
| 忽略短暂打断 | 合格来源请求 TRANSIENT 时，不进入该配对的失焦处理 |
| 系统压低 | 完全保留系统处理 |
| 忽略压低 | 阻止该配对的系统 duck 和 CAN_DUCK 回调 |
| 交给 App 回调 | 禁止该配对系统 duck，交给 App 处理 CAN_DUCK；App 也可能暂停 |
| 来源免打扰 | 选定 App 作为请求方时礼让其他合格媒体，不伪造请求成功 |
| 触发来源白名单 | 仅约束 incoming；空表示所有经过安全门的普通来源 |

**不提供音量百分比调节。** 系统 duck 作用于符合条件的 UID 播放器，并非整个媒体流总音量；回调模式由播放器自行决定，不能保证任意 App 只降低某一条源的响度。没有调用 `setStreamVolume`。

安全门优先于所有开关：电话、闹钟、导航、通信、SPEECH、强制 duck、焦点锁、exclusive gain、外部 AudioPolicy、同 UID/跨用户和身份未知情况透传。普通通知仅指 `USAGE_NOTIFICATION`；不是所有通知都会请求焦点。AAOS/外部策略不在支持范围。

## 使用

1. 安装自己构建或已核验的开发预览 APK，先保持总开关关闭。
2. 在支持 Modern API 102 的 LSPosed 中启用模块，作用域仅勾选系统进程 `system`（system_server）。应用列表里的规则不是 LSPosed 注入作用域。
3. 手动重启设备，查看状态页的框架、作用域和运行目标信息。
4. 为需要的 App 设置规则，开启单 App 规则和总开关，检查框架配置提交。
5. 使用测试音源确认实际效果并检查 LSPosed 日志。**服务已连接、配置已提交、进程已加载均不等于 Hook 行为已经通过验证。**

配置变化只影响之后的焦点事件，不会粗暴恢复已暂停/淡出的音频。若要停用，先关闭总开关并确认同步；框架注入变更仍需要重启。没有自动操作管理器或重启设备。

## 构建

固定版本：JDK 21、Gradle 9.5.0、AGP 9.3.1、Kotlin/Compose compiler 2.4.21、Android SDK 37、Build Tools 36.0.0、Compose 1.12.0、Material3 1.5.0、libxposed API/service 102.0.0。

标准环境使用 Gradle wrapper；本机已核验入口：

```sh
/workspace/eta-android-toolchain-modern/bin/eta-gradle \
  --offline --no-daemon --max-workers=2 --console=plain \
  :app:assembleDebug :app:assembleRelease :app:lintDebug
sh tests/run-tests.sh
```

release 开启 R8，不配置私钥，标准任务产生未签名 release。交付的 preview 安装包使用开发测试签名，不是上游签名，包名 `io.github.focusweave`，不会覆盖原模块。不要同时启用旧 DisableAudioFocus：它的全局短路会破坏本模块的真实焦点栈语义。

`QUERY_ALL_PACKAGES` 仅用于当前用户应用列表和 UID 检查；没有 INTERNET 权限。若考虑商店发布，需单独审核包可见性政策。只保存少量用户配置，规则上限 128 条，单规则来源上限 32。

## 文档与证据

- [焦点机制与适配设计](docs/AUDIO_FOCUS_DESIGN.md)
- [兼容范围和逐版本验收](docs/COMPATIBILITY.md)
- [ViPER 挂载、DSP 与服务冲突审计](docs/DSP_COMPATIBILITY.md)
- [界面语言与交互规范](docs/UI_DESIGN.md)
- [preview.3设备日志有限核心验收](docs/DEVICE_ACCEPTANCE.md)
- [当前UI迭代与后续验收](docs/ROADMAP.md)
- [M3E v2决策和验证矩阵](docs/UI_M3E_V2.md)
- [本轮验收状态](docs/ACCEPTANCE.md)
- `tests/`：纯 Java 规则、严格 JSON、模拟 Hook、AOSP 源码契约检查。模拟测试不替代 ART/LSPosed/ROM 验证。

上游基线 `66a2f4078d89816f15319a49c06813cb09ea9af8`，原 MIT License 保留；重写代码继续以 MIT 许可。第三方库保留各自许可。原仓库的 keystore 未用于此项目，也不会随交付源码打包。
