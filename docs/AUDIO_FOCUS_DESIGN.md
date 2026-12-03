# FocusWeave 音频焦点设计

## 1. 目标与证据边界

本文依据 `app/src/main/java/io/github/focusweave/{policy,hook}/` 实际实现及 `tests/` 源码。
模块只对可验证的普通应用焦点损失配对实施规则，不是全局禁用音频焦点。
范围为 SDK 32–37、现代 libxposed API 102；compileSdk/targetSdk 为 37，minSdk 为 32。
源码核验、JDK 编译和模拟测试不是 ART 注入或真机兼容性证明；当前各 API 真机均未测。

## 2. 系统行为与旧实现的差别

官方 [Manage audio focus](https://developer.android.com/media/optimize/audio-focus) 说明自动 duck、fade、静音及应用回调语义。
Android 8 起有系统自动 duck；Android 12 起在特定条件下已有系统 fade，不是 Android 15 才开始。
来电静音、系统衰减与 App 自身暂停可能来自不同路径，拦截一处 loss 不代表永不静音。
[Android 15 焦点资格限制](https://developer.android.com/about/versions/15/behavior-changes-15#restrictions-audio-focus) 针对 targetSdk ≥35 的请求应用。
这类应用须为顶部应用或运行前台服务才能请求焦点；不满足时系统可以拒绝。
模块自身 targetSdk=37 不会把所有音源 App 的 targetSdk 改成 37。

原上游为 [DisableAudioFocus 固定提交](https://github.com/auag0/DisableAudioFocus/tree/66a2f4078d89816f15319a49c06813cb09ea9af8)。
其 `MainHook.kt` 用 legacy `hookAllMethods` 替换 `MediaFocusControl.requestAudioFocus`。
仅当首参数 usage 为 `USAGE_VOICE_COMMUNICATION` 时调用原方法；其余直接返回 `AUDIOFOCUS_REQUEST_GRANTED`。
这不是按 loser/winner 配对的策略，也不等于真实完成焦点栈仲裁；本工程不沿用该短路。

## 3. Modern 入口与完整契约

`META-INF/xposed/java_init.list` 指向 `io.github.focusweave.hook.FocusModule`。
`module.prop` 的 minApiVersion/targetApiVersion 均为 102；`scope.list` 仅 `system`（system_server 虚拟目标）。早期 preview.1/2 错写 android，preview.3 已修复；android 包的 system:ui 不是目标系统进程。
运行时另检查 `isSystemServer()`，只在 `onSystemServerStarting` 安装 hook。
`FocusAccess` 精确解析 `com.android.server.audio.FocusRequester` 的两个实例方法：
- 包可见 `boolean handleFocusLossFromGain(int, FocusRequester, boolean)`。
- 私有 `boolean frameworkHandleFocusLoss(int, FocusRequester, boolean)`。
还核验字段类型、static/private/final 属性，以及 `AudioAttributes.getSystemUsage/getAllFlags`。
不按方法名遍历重载、不靠参数数量猜签名；两处 hook 均安装成功后才 armed。
安装失败回滚已装 hook；运行时反射契约失败后永久解除策略效力并透传。
使用 API 102 的 `ExceptionMode.PASSTHROUGH`；原链异常不捕获重试，避免原方法执行两次。

## 4. 决策范围：先保护，再规则

`FocusPolicy.decide` 是纯内存决策；不可信或不满足条件一律 `SYSTEM`。
loser 仅限 `USAGE_MEDIA(1)`、`USAGE_GAME(14)`。
winner 仅限 MEDIA、GAME、普通 `USAGE_NOTIFICATION(5)`，不含铃声通知 usage。
双方须为普通应用 appId 10000–19999、不同完整 UID、同一 Android user。
双方 UID/包名必须与后台 PM 验证快照一致，clientId 必须非空且非系统电话 clientId。
双方 contentType 只接受 0–4 且排除 `CONTENT_TYPE_SPEECH(1)`。
双方 grant flags 仅接受低两位；焦点锁或未知位透传，所有非零 AudioAttributes flags 也透传。
通话、闹钟、voice communication、speech、导航等不属于普通配对，保留系统处理。
`forceDuck`、外部 AudioPolicy、外部 duck 策略、controller 不同或缺失均透传。
loser 已失焦、任一方处于 fade limbo 时不介入，不撤销此前系统衰减。

## 5. gain 与规则语义

所有选项均须先通过上述安全门；规则不能扩大适用 usage 或覆盖安全门。

| incoming gain | 默认 | 可选行为 |
|---|---|---|
| 1 `AUDIOFOCUS_GAIN` | SYSTEM | loser 的 `ignoreGain` 可 KEEP_LOSER |
| 2 `AUDIOFOCUS_GAIN_TRANSIENT` | SYSTEM | loser 的 `ignoreTransient` 可 KEEP_LOSER |
| 3 `AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK` | SYSTEM | duck 可选 SYSTEM / IGNORE / APP_CALLBACK |
| 4 `AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE` | 一律透传 | 无规则、polite 或实验开关可覆盖 |

gain4 不只检查 incoming：任一方保存的 gain 为 4 也不通过安全门；incoming 须等于 winner.gain。
其他未知 gain 同样透传，不能将 exclusive 描述成可忽略的普通 transient。
安全门之后，winner 的已启用 `polite` 优先 KEEP_LOSER，不受 loser 的 sources 列表约束。
否则按 loser 的启用规则处理；sources 为空表示不额外限制，非空必须包含 winner 包名。

## 6. 两处 hook 如何配对

KEEP_LOSER 在外层 `handleFocusLossFromGain` 原方法前返回 `false`，不发送本次 loss。
AOSP 将该方法返回 `true` 视为 definitive loss 并移除对应 requester，因此不能错误返回 `true`。
模块不直接编辑焦点栈；该返回值保留 loser 的现有栈项与后续 death/abandon 生命周期。
这不代表 loser 仍是唯一栈顶 owner，也不保证应用一定继续播放。
APP_CALLBACK 让外层原链执行一次，并以 ThreadLocal Ticket 记录同次 loser、winner、策略快照。
只在同线程、同对象配对、快照仍一致、loss 为 -3、非 forceDuck 且外部策略仍不存在时，内层返回 `false`。
此时 AOSP 继续正常 `AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK` 分发，而非框架自动处理 duck。
App 可自行降音量、暂停、不响应或没有 listener；APP_CALLBACK 不是精确音量比例控制。
Ticket 在 finally 清理并恢复嵌套上下文；直接或延迟进入内层的非配对调用不改写。
模块不合成 gain、不补发回调、不伪造 GRANTED，也不 hook requestAudioFocus 或资格检查。

## 7. 配置与身份生命周期

`ConfigCodec` 读取 remote preferences `focusweave` 中的字符串 `snapshot`，schema 为 1。
配置默认关闭；严格 JSON 拒绝未知/重复键与类型强转，异常退回整个 DISABLED 快照。
限制为 65536 字符、128 条规则、每条 32 个唯一来源、255 字符包名及非负整数 revision。
`PolicyRuntime` 的独立 HandlerThread 处理偏好读取、监听、系统 Context、PM 与广播。
它按启用规则涉及的 user 建立 Context，验证当前安装包与完整 UID；不是只查 user 0。
`getPackagesForUid` 必须恰好返回唯一对应包；shared UID 的来源被排除，启用规则若身份不明则整份禁用。
同 UID、跨 user、伪造包名、未缓存身份、isolated/SDK sandbox 均不能命中。
枚举最多涉及 16 个 user、累计 8192 个包项；越界或读取失败不发布部分成功策略。
全用户包变更及用户 removed/stopped/unlocked 广播触发失效；每 30 秒刷新，超过 60 秒快照不用。
重新加载先发布 EMPTY，再以 generation 防止旧任务覆盖新状态；不承诺包变更与广播处理间零竞态。

## 8. 热路径、版本及非目标

正常焦点热路径零 I/O：只读不可变内存快照、时钟、反射字段及纯策略，不读偏好、PM、磁盘或网络。
契约故障诊断投递后台处理，不在焦点链执行日志 I/O；不调用 Root Shell 或 dumpsys。
SDK 32–34 使用旧 loss profile；35–36 使用现代 profile，原 target35+ top/FGS 资格链完整保留。
SDK 37 默认仅透传/观察，必须显式 `experimental37=true` 并完整签名匹配才能实验，仍未证实兼容。
SDK <32 或 >37 不介入；具体源码证据与逐 API 待测矩阵见 [COMPATIBILITY.md](COMPATIBILITY.md)。
不碰 PCM、player/stream volume、VolumeShaper、AudioFlinger、HAL、DSP、路由或音效配置挂载。
不杀 audioserver，不伪造播放配置或 AudioEffect 会话；职责分层不等于 DSP 共存已通过。
