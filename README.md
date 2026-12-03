# FocusWeave

**让音源共存，而不是让所有焦点失效。**

[![Release](https://img.shields.io/github/v/release/Skydomainedge/FocusWeave)](https://github.com/Skydomainedge/FocusWeave/releases/latest)
[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)

焦点织控是一个按应用管理 Android 音频焦点的 Modern Xposed 模块，基于 [auag0/DisableAudioFocus](https://github.com/auag0/DisableAudioFocus) 的技术原理重新设计。它保留真实焦点请求与系统校验，只对明确命中的应用和来源调整失焦处理，不全局伪造焦点授权。

## 功能

- **按应用控制**：永久失焦保护、短暂打断保护，以及请求焦点时礼让其他媒体。
- **三种压低策略**：系统处理、忽略压低、交给播放器回调。回调可能导致暂停，不提供音量百分比保证。
- **来源限制**：扫描当前用户应用，以包名和 UID 校验身份；共享 UID 拒绝独立启用。空来源名单表示所有合格来源。
- **Material 3 Expressive**：动态明暗色、分组圆角、层级进退与底栏横滑；中文显示「焦点织控」，英文显示「FocusWeave」。
- **不接管 DSP**：不挂载音频配置，不创建 AudioEffect，不修改 HAL、PCM 或媒体流总音量，不重启 audioserver。

## 安装

从 [Releases](https://github.com/Skydomainedge/FocusWeave/releases) 下载一个独立 APK：

| 文件后缀 | 对应平台 |
| --- | --- |
| `arm64-v8a.apk` | 64 位 ARM Android；多数较新设备 |
| `armeabi-v7a.apk` | 支持 32 位 ARM 应用的 Android |

按系统支持的应用 ABI 选择，不只看 CPU 型号。两个 APK 具有相同包名、版本和签名，**任选一个安装即可**，不是需要同时安装的 split-install 组合。包体分架构不代表全部设备已测试；此发布不包含 x86/x86_64。

1. 安装 APK，在支持 **Modern API 102** 的 LSPosed 中启用模块。
2. 作用域选择 **`system`（system_server）**，不是 `android`；手动重启后检查配置。
3. 为播放器设置选项，启用该应用规则与总开关，按实际包名选择触发来源。
4. 检查配置提交结果，再用真实播放行为验证。提交成功不等于 Hook 接收或最终音频效果已通过。

不要同时启用旧 DisableAudioFocus：其全局短路与本项目的真实焦点栈语义不同。配置只影响之后的焦点事件，不强制恢复已经暂停或淡出的声音。

## 支持边界

- 构建目标：`minSdk 32 / compileSdk 37 / targetSdk 37`，框架 API `102.0.0`。
- API 32–34 与 API 35–36 自动选择对应适配；保留 Android 15+ 对目标 App 的 top／前台服务请求资格限制。
- **API 37 默认透传**；需显式开启实验选项，且完整签名匹配才可尝试，未宣称稳定支持。
- 通话、闹钟、导航、语音内容、强制 duck、焦点锁、exclusive gain、身份不明等路径优先保留系统行为。外部 AudioPolicy／AAOS 不在支持范围。
- 已有单机 Spotify／B站普通媒体 GAIN 核心路径及放行对照证据；完整听感、安全场景、跨 ROM、v7a 真机与 DSP 共存仍未全部验收。
- 已观察到一次开机接收器注册异常，约 30 秒重试后恢复，根因尚未修复。

**v2.0.0 是首个正式 Release，不等于所有组合均获得稳定性认证。** 默认规则关闭，按需启用，保留回退方案。详见[兼容矩阵](docs/COMPATIBILITY.md)与[设备证据](docs/DEVICE_ACCEPTANCE.md)。

## 开发与 Vibe Coding 声明

本项目发起于作者的 **Vibe Coding 学习过程**，用于学习 Android 音频焦点、Modern Xposed 与 Compose UI 工程实践，并非经过完整产品认证的商业音频方案。

开发过程中使用 **Eta（运行在 Android 设备上的 Agent 平台）**协助源码研究、代码迭代、测试、构建与问题分析；主要使用的模型配置为 **`gpt-6.1-sol`**（GPT 6.1 Sol，服务商配置名称，不据此推断具体部署版本）。项目由维护者提出目标、审阅取舍并承担发布与维护责任。AI 协助、测试通过或文档声明均不替代独立安全审查和真实设备验证。

编译在 Android ARM64 设备上的 **Eta Debian chroot** 环境完成，Android 系统诊断与 Linux 构建环境分离：

| 工具／依赖 | 固定版本 |
| --- | --- |
| JDK / Gradle | 21 / 9.5.0 |
| Android Gradle Plugin | 9.3.1 |
| Kotlin / Compose Compiler | 2.4.21 |
| SDK / Build Tools | 37 / 36.0.0 |
| Compose UI / Material3 | 1.12.0 / 1.5.0 |
| libxposed API / Service | 102.0.0 |

ARM64 构建宿主的部分官方 x86_64 Android 工具经 QEMU 包装运行；这属于构建环境，不是 APK 运行依赖。未声称双构建字节可复现。

```sh
# 已配置 JDK 21、Android SDK 37 和匹配的构建工具
./gradlew :app:assembleRelease :app:lintDebug

# Android SDK 37 的实际 android.jar 路径可由 ANDROID_JAR 指定
sh tests/run-tests.sh
python3 -E tests/verify-ui.py
```

`assembleRelease` 输出两个独立的未签名 ABI APK；签名材料不在仓库。公开发布沿用本项目此前预览版证书，不使用上游签名。`vendor/maven` 保留固定的 libxposed 工件及其元数据；首次本地构建仍需准备其他依赖。

## 反馈与贡献

[提交 Issue](https://github.com/Skydomainedge/FocusWeave/issues)时附 Android／ROM、LSPosed 版本、应用包名、规则设置、复现步骤与预期／实际结果。分享日志前检查隐私，**不要提交 Token、私钥、签名文件、曲目或媒体地址**。

欢迎小而明确的 PR；UI、焦点策略与权限改动尽量分开。源码测试、APK 静态检查与真机验收请分别报告，不以一个层级代替另一个。

## 文档与许可

[焦点设计](docs/AUDIO_FOCUS_DESIGN.md) · [DSP 边界](docs/DSP_COMPATIBILITY.md) · [UI 规范](docs/UI_M3E_V2.md) · [动效](docs/UI_MOTION_PREVIEW6.md) · [验收](docs/ACCEPTANCE.md)

继承上游基线 `66a2f4078d89816f15319a49c06813cb09ea9af8`，保留作者署名与 [MIT License](LICENSE)。第三方依赖遵循各自许可，见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。
