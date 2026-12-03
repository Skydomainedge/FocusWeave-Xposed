# FocusWeave 兼容性与验证边界

## 1. 声明口径

本文依据当前 backend policy/hook、测试源码及标注来源的 AOSP 快照，不以 UI 状态代替运行证据。
支持范围是设计与版本门范围，不是“所有 ROM 已兼容”；API 32–37 全部尚未真机验证。
`app/build.gradle` 声明 compileSdk=37、targetSdk=37、minSdk=32，Java/Kotlin 字节码目标为 17。
依赖为 `io.github.libxposed:api:102.0.0`（compileOnly）与 `service:102.0.0`。
只提供 Modern API 102 入口，不包含 legacy Xposed 适配；宿主须实际支持该 API。
scope 仅 `system`（Modern API102 的 system_server 虚拟目标），另有系统进程运行时门；不是向每个媒体 App 注入。`android` 对应实际包的其他进程如 system:ui，不能替代 system。

## 2. 逐 API 兼容矩阵

下表“源码已核验”仅表示 AOSP 静态结构和调用语义，不表示对应 ROM 或 LSPosed 运行通过。
SDK 37 的默认观察指策略透传，没有承诺逐事件录制、日志面板或完整遥测能力。

| API | AOSP 基线/系统版本 | 代码 profile 与启用条件 | 静态源码 | 真机 |
|---|---|---|---|---|
| 32 | Android 12L / `android-12.1.0_r1` | `API32_34_STABLE_LOSS`，总开关及有效规则 | 已核验 | 未测 |
| 33 | Android 13 / `android-13.0.0_r1` | `API32_34_STABLE_LOSS`，总开关及有效规则 | 已核验 | 未测 |
| 34 | Android 14 / `android-14.0.0_r1` | `API32_34_STABLE_LOSS`，总开关及有效规则 | 已核验 | 未测 |
| 35 | Android 15 / `android-15.0.0_r1` | `API35_36_RETAINS_TOP_FGS_ELIGIBILITY` | loss 与资格链已核验 | 未测 |
| 36 | Android 16 / `android-16.0.0_r1` | `API35_36_RETAINS_TOP_FGS_ELIGIBILITY` | loss 与资格链已核验 | 未测 |
| 37 | 无本地已核验发布源码基线 | `API37_EXPERIMENTAL_UNVERIFIED`，默认观察/透传 | 未核验 | 未测 |

35–36 也要求总开关与有效规则，不因选用现代 profile 自动启用。
37 另须显式 `experimental37=true`，并满足相同的完整方法、字段及属性 getter 契约。
签名吻合只表示可以进入实验，不证明 37 的内部控制流、OEM 行为或真实效果兼容。
<32、>37 不介入；任何支持范围内的结构不匹配也应回到系统原行为。

## 3. AOSP 证据与官方规则

本地 `tests/aosp/` 文件首行 `SOURCE` 保存原始 URL，`tests/verify-aosp.py` 做离线断言。
各 API 的 `FocusRequester.java`、`MediaFocusControl.java` 与 `AudioAttributes` 摘录为主要证据。
以下链接均指固定 release tag 下的 `services/core/java/com/android/server/audio/`：
- [API 32 FocusRequester](https://raw.githubusercontent.com/aosp-mirror/platform_frameworks_base/android-12.1.0_r1/services/core/java/com/android/server/audio/FocusRequester.java)。
- [API 33 FocusRequester](https://raw.githubusercontent.com/aosp-mirror/platform_frameworks_base/android-13.0.0_r1/services/core/java/com/android/server/audio/FocusRequester.java)。
- [API 34 FocusRequester](https://raw.githubusercontent.com/aosp-mirror/platform_frameworks_base/android-14.0.0_r1/services/core/java/com/android/server/audio/FocusRequester.java)。
- [API 35 FocusRequester](https://raw.githubusercontent.com/aosp-mirror/platform_frameworks_base/android-15.0.0_r1/services/core/java/com/android/server/audio/FocusRequester.java)。
- [API 36 FocusRequester](https://raw.githubusercontent.com/aosp-mirror/platform_frameworks_base/android-16.0.0_r1/services/core/java/com/android/server/audio/FocusRequester.java)。
每个 tag 的同目录 `MediaFocusControl.java` 证明 definitive loss 返回值决定移除栈项。
`FocusRequester` 证明内层返回 false 会继续正常 CAN_DUCK 回调；这不是模拟测试自行定义的语义。
API 35/36 另含 `AudioService-excerpts.txt` 与 `HardeningEnforcer.java.txt`，核验原资格检查入口。
例如 [API 35 HardeningEnforcer](https://raw.githubusercontent.com/aosp-mirror/platform_frameworks_base/android-15.0.0_r1/services/core/java/com/android/server/audio/HardeningEnforcer.java) 使用 `OP_TAKE_AUDIO_FOCUS` 与 target35 门。
`AudioService` 可先拒绝请求，再进入 `MediaFocusControl.requestAudioFocus`；模块不 hook 这条链。

[官方焦点指南](https://developer.android.com/media/optimize/audio-focus) 说明 Android 12 已存在条件性系统 fade/mute。
不能把系统 fade 的起点写成 Android 15；自动 duck 则更早见于 Android 8。
[Android 15 行为变更](https://developer.android.com/about/versions/15/behavior-changes-15#restrictions-audio-focus) 说明 targetSdk≥35 的请求 App 须为顶部应用或运行 FGS。
35–36 profile 保留原 top/FGS/AppOps 资格；本模块不提升失败请求为 GRANTED。

## 4. 已有本地测试究竟证明什么

`tests/run-tests.sh` 使用 `javac --release 17`，不是 Gradle 或 Android 仪器测试。
已有 `tests/test-output.txt` 与 `backend-verification.txt` 记录以下通过结果；本文编辑未重跑编译。

| 检查 | 记录结果 | 不能据此推断 |
|---|---|---|
| backend 对 API102 + Android37 jar 编译 | PASS | APK 构建、安装、混淆后入口或真实注入成功 |
| `PolicyTest` | 128 assertions | Android 音频服务或真实 App 行为正确 |
| `CodecTest` | 2047 assertions | remote preferences 发布、连接、监听已实测 |
| `HookFlowTest` | 29 assertions | ART hook、生产 worker、PM 权限或广播生命周期已验证 |
| `verify-aosp.py` | API 32–36 PASS | OEM 修改、其他 tag、API37 或运行时兼容 |

策略测试覆盖 gain1/2/3、gain4 透传、polite、sources、speech、forceDuck 与身份边界。
HookFlowTest 使用小型 Android/AOSP fixtures 和替代 PolicyRuntime，验证链只执行一次、配对与安装回滚。
配置/身份真实实现虽参加生产编译，但模拟 hook 测试不执行生产 PM/偏好/worker 生命周期。
`tests/backend-inputs.sha256` 用于输入追溯；旧输出只能证明其对应输入，不替代当前完整构建验收。

## 5. 各 API 均须执行的真机回归矩阵

以下每项均需在 API 32、33、34、35、36、37 分别验证；当前六个 API 的每项均未测。
37 先测默认透传，再在明确实验条件下测试，结果不得外推为稳定支持。

| 场景 | 必须核对 | 当前状态 |
|---|---|---|
| 总开关关闭、无规则、无效配置、过期快照 | 与系统基线一致，无旧策略残留 | 全部未测 |
| gain1/2 的 system 与 ignore | 仅允许配对改变 loss；请求、abandon/death 保持原链 | 全部未测 |
| gain3 的 SYSTEM / IGNORE / APP_CALLBACK | 区分系统 duck、正常回调、App 暂停或无响应 | 全部未测 |
| gain4 任一方或 incoming 出现 | 包括 polite 与其他 ignore 开启时仍一律透传 | 全部未测 |
| 通话、闹钟、voice、speech、导航 | 不越过普通 MEDIA/GAME/NOTIFICATION 配对限制 | 全部未测 |
| forceDuck、lock、外部焦点/duck 策略 | 完整透传；不误触内层 Ticket | 全部未测 |
| 已失焦、fade limbo、直接/延迟内层调用 | 不恢复旧失焦，不撤销已有 fade，不误配对 | 全部未测 |
| target35+ 后台无 FGS、顶部、具备 FGS | 保留系统原资格与请求结果，35/36 重点核验 | 全部未测 |
| 当前用户、次用户、同 UID、跨用户、shared UID | 正确验证完整 UID；模糊身份保守拒绝 | 全部未测 |
| 包更新/删除/重装、用户停止/删除/解锁 | 广播失效、30秒刷新、60秒过期与竞态边界 | 全部未测 |
| 请求交错、嵌套、异常、进程死亡、abandon | 原链一次、上下文清理、栈生命周期正确 | 全部未测 |
| 签名不符、安装半途失败、运行契约失败 | 回滚/失效后透传，无 system_server 崩溃 | 全部未测 |
| 高频切换与偏好快速变更 | 热路径零 I/O、快照一致、无音频线程阻塞 | 全部未测 |
| 扬声器/耳机/USB/蓝牙及 DSP 共存 | 无新增路由、PCM、volume、音效会话干预 | 全部未测 |

## 6. 结果记录与不支持情形

每次记录 API、ROM/build fingerprint、LSPosed/API 版本、模块构建标识与实际完整签名。
同时记录双方包名/完整 UID/targetSdk、usage/content/gain/flags、规则、输出路由、步骤与预期。
对照模块关闭、仅模块、仅 DSP、模块与 DSP 共存；采集有界焦点/播放器/音效状态及异常。
APP_CALLBACK 不保证 listener 存在，不保证只降不暂停，更不是指定百分比音量的能力。
shared UID、未知身份、特殊 usage/flags、外部 AudioPolicy 属于透传边界，不应标成策略失效后绕过。
不以额外 request hook、假 GRANTED、音量补偿或 PCM/native 修改“修复”ROM 不兼容。
与旧上游的具体差异及返回值设计见 [AUDIO_FOCUS_DESIGN.md](AUDIO_FOCUS_DESIGN.md)。
DSP 职责分离与额外待测项见 [DSP_COMPATIBILITY.md](DSP_COMPATIBILITY.md)，不据此宣称共存已通过。
