# FocusWeave 音频焦点设计

**简体中文** · [English](../en/AUDIO_FOCUS_DESIGN.md)

## 1. 目标与证据边界

本文依据 `app/src/main/java/io/github/focusweave/{policy,hook}/` 实际源码与 `tests/` 测试集编写，描述 `v2.0.0` 当前实现的音频焦点仲裁与安全边界。

- **设计目标**：仅对可验证身份的普通应用焦点损失配对（loser / winner）实施精细规则，而非全局禁用音频焦点。
- **目标范围**：Android SDK 32–37（`minSdk 32` / `compileSdk 37` / `targetSdk 37`）、Modern **libxposed API 102**。
- **证据边界**：AOSP 静态源码核验、JDK 单元测试和模拟 Hook 链测试均不等于跨 ROM 或全场景真机认证。截至 `v2.0.0`，仅有 `preview.3`（API 36 单机）对普通媒体 `GAIN` 核心路径与放行对照的有限日志证据，`v2.0.0` 无探针产物与完整场景矩阵仍待真机回归，详见 [COMPATIBILITY.md](COMPATIBILITY.md)。

---

## 2. 系统行为与旧实现的差异

官方 [Manage audio focus](https://developer.android.com/media/optimize/audio-focus) 定义了系统自动 duck、条件性 fade/mute 与应用回调语义：
- Android 8 起具备系统自动 duck；Android 12 起在特定条件下已存在系统 fade/mute（并非始于 Android 15）。
- 来电静音、系统衰减与播放器自身响应可能来自不同路径，跳过一次 loss 通知并不承诺音频永不静音或永不暂停。
- [Android 15 音频焦点请求资格限制](https://developer.android.com/about/versions/15/behavior-changes-15#restrictions-audio-focus) 约束 `targetSdk >= 35` 的请求方应用，要求其为顶部应用或运行前台服务（FGS）；模块自身 `targetSdk = 37` 不会改变第三方音源应用的 `targetSdk`。

原上游基线为 [auag0/DisableAudioFocus (`66a2f4078d89816f15319a49c06813cb09ea9af8`)](https://github.com/auag0/DisableAudioFocus/tree/66a2f4078d89816f15319a49c06813cb09ea9af8)。其 `MainHook.kt` 使用 legacy Xposed `hookAllMethods` 拦截 `MediaFocusControl.requestAudioFocus`，除 `USAGE_VOICE_COMMUNICATION` 外直接短路返回 `AUDIOFOCUS_REQUEST_GRANTED`。该方式会绕过焦点栈仲裁与系统资格检查；FocusWeave 不沿用此路径，也不 Hook `requestAudioFocus`。

---

## 3. Modern Xposed 入口与严格反射契约

### 3.1 模块声明与进程门控

- `META-INF/xposed/java_init.list`：`io.github.focusweave.hook.FocusModule`
- `META-INF/xposed/module.prop`：`minApiVersion=102`、`targetApiVersion=102`、`staticScope=true`、`autoHotReload=false`
- `META-INF/xposed/scope.list`：仅 `system`（Modern API 102 的 `system_server` 虚拟目标；`android` 对应 `system:ui` 等其他进程，不能替代 `system`）
- 运行时进一步校验 `ModuleLoadedParam.isSystemServer()`，仅在 `onSystemServerStarting()` 内安装 Hook。

### 3.2 精确结构契约与原子回滚（`FocusAccess`）

[`FocusAccess`](../../app/src/main/java/io/github/focusweave/hook/FocusAccess.java) 不按方法名遍历重载、不凭参数个数猜测绑定，而是对 `com.android.server.audio.FocusRequester`、`MediaFocusControl` 与 `AudioAttributes` 执行严格签名、返回类型与修饰符（`static` / `private` / `final`）校验：

- **外层 Hook 目标**：包可见实例方法 `boolean FocusRequester.handleFocusLossFromGain(int, FocusRequester, boolean)`
- **内层 Hook 目标**：私有实例方法 `boolean FocusRequester.frameworkHandleFocusLoss(int, FocusRequester, boolean)`
- **属性与字段契约**：核验 `AudioAttributes.getSystemUsage()` / `getAllFlags()`，以及 `mPackageName`、`mCallingUid`、`mAttributes`、`mFocusGainRequest`、`mGrantFlags`、`mClientId`、`mFocusController`、`mFocusLossReceived`、`mFocusLossWasNotified`、`mFocusLossFadeLimbo`、`mFocusPolicy`、`mNotifyFocusOwnerOnDuck`、`mContext`。

两处 Hook 均以 `XposedInterface.ExceptionMode.PASSTHROUGH` 安装（避免原链抛异常时被框架捕获并重放导致原方法执行两次）。仅当两处 Hook 与 `PolicyRuntime` 全部初始化成功后才将 `armed` 置为 `true`；若任一步骤失败则立即对已装句柄执行 `unhook()` 回滚并透传。运行期若反射读写发生异常，模块调用 `disarm()` 永久解除策略效力并恢复系统原行为。

---

## 4. 决策范围：先安全门，再规则

[`FocusPolicy.evaluate`](../../app/src/main/java/io/github/focusweave/policy/FocusPolicy.java) 为纯内存、零 I/O 决策函数，任何不满足安全门的条件一律返回 `Action.SYSTEM`（原样透传）：

1. **全局与空值门**：`Verified` 快照启用且 `loser` / `winner` 均非空。
2. **外部与强制门**：`forceDuck == false`，且 `externalOrMismatched == false`（要求双方 `mFocusController` 非空且为同一实例、`mFocusPolicy == null` 且 `mNotifyFocusOwnerOnDuck == true`）。
3. **Gain 合法与独占门**：`incomingGain`、`loser.gain`、`winner.gain` 均须属于 `{1, 2, 3}` 且 `incomingGain == winner.gain`；`AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE (4)` 或任意未知值一律透传。
4. **安全属性门（`safe()`）**：
   - 双方均为普通应用 UID（`uid >= 0` 且 `appId = uid % 100000` 位于 `10000–19999`，排除系统、isolated 与 SDK sandbox）；
   - `clientId` 非空且不等于系统电话标识 `AudioFocus_For_Phone_Ring_And_Calls`；
   - `grantFlags` 仅允许低两位（`(flags & ~3) == 0`，排除焦点锁与未知标志位）；
   - `AudioAttributes.getAllFlags() == 0`；
   - `contentType` 仅接受 `0..4` 且明确排除 `CONTENT_TYPE_SPEECH (1)`。
5. **Usage 配对门**：
   - `loser.usage` 仅限 `USAGE_MEDIA (1)`、`USAGE_GAME (14)`；
   - `winner.usage` 仅限 `USAGE_MEDIA (1)`、`USAGE_GAME (14)`、普通 `USAGE_NOTIFICATION (5)`（不含铃声/通话/闹钟/导航等）。
6. **隔离与身份验证门**：
   - 排除同 UID（`loser.uid == winner.uid`）与跨用户（`loser.uid / 100000 != winner.uid / 100000`）；
   - 双方 `(uid, packageName)` 必须与后台 PM 验证快照完全一致。
7. **运行态前置门（`FocusModule.fromGain`）**：
   - 满足 `FocusPolicy.supportsSdk(snapshot, Build.VERSION.SDK_INT)`；
   - `loser.mFocusLossReceived == 0` 且双方 `mFocusLossFadeLimbo == false`（不介入已失焦或正在淡出过渡中的会话，不撤销已有系统衰减）。

---

## 5. Gain 矩阵与规则优先级

所有用户规则均位于安全门之后，任何规则选项（含 `polite` 或 `experimental37`）都无法扩大适用 usage 或绕过上述安全门。

| `incomingGain` | 默认行为 | 可选策略 |
| --- | --- | --- |
| `1` (`AUDIOFOCUS_GAIN`) | `SYSTEM` | loser 开启 `ignoreGain` → `KEEP_LOSER` |
| `2` (`AUDIOFOCUS_GAIN_TRANSIENT`) | `SYSTEM` | loser 开启 `ignoreTransient` → `KEEP_LOSER` |
| `3` (`AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK`) | `SYSTEM` | loser 的 `duck`：`SYSTEM` / `IGNORE` (`KEEP_LOSER`) / `APP_CALLBACK` |
| `4` (`AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE`) | **一律透传** | 不可覆盖（双方已持有的 gain 为 4 时同样透传） |

**规则命中优先级**：
1. 若 `winner` 存在已启用规则且 `polite == true`，优先返回 `KEEP_LOSER`（主动礼让其他媒体，**不受** `loser` 或 `winner` 自身的 `sources` 白名单限制）。
2. 否则查找 `loser` 的已启用规则：若其 `sources` 非空，必须包含 `winner.packageName`；`sources` 为空表示允许所有通过安全门的合格来源。

---

## 6. 两处 Hook 的协作时序

```mermaid
sequenceDiagram
    participant MFC as MediaFocusControl
    participant Outer as handleFocusLossFromGain (Hook 1)
    participant Policy as FocusPolicy.evaluate()
    participant Inner as frameworkHandleFocusLoss (Hook 2)
    participant App as Loser App

    MFC->>Outer: handleFocusLossFromGain(gain, winner, forceDuck)
    Outer->>Policy: 纯内存评估 (Verified 快照 + 反射字段)
    alt KEEP_LOSER (且 SDK 允许、loss==0、limbo==0)
        Outer->>Outer: 写入 mFocusLossWasNotified = false
        Outer-->>MFC: 返回 false (保留栈项，不发 LOSS)
    else APP_CALLBACK (仅 gain==3 且 duck==APP_CALLBACK)
        Outer->>Outer: ThreadLocal 压入 Ticket(loser, winner, verified)
        Outer->>Inner: chain.proceed() 进入 AOSP 原链
        Inner->>Inner: 核验同线程/同对象/同快照/loss==-3/非forceDuck/无外部策略
        Inner-->>Outer: 返回 false (跳过框架自动 duck)
        Outer->>App: 原链派发 AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK
        Outer->>Outer: finally 弹出并恢复嵌套 Ticket
    else SYSTEM / 异常 / 未就绪
        Outer->>MFC: chain.proceed() 原样透传
    end
```

- **`KEEP_LOSER` 语义**：
  - 在确认 `KEEP_LOSER` 后先将 `loser.mFocusLossWasNotified` 置为 `false`，再直接返回 `false`。
  - AOSP 将 `handleFocusLossFromGain` 返回 `true` 视为 definitive loss 并把该 requester 移出焦点栈，因此返回 `false` 可在不直接修改焦点栈的前提下保留 loser 的栈项与后续 `abandon` / Binder death 生命周期。
  - 将 `mFocusLossWasNotified` 置为 `false` 可防止 `winner` 稍后 `abandon` 时 AOSP 向未曾收到 `LOSS` 的 loser 补发不配对的 `GAIN`，同时完整保留原链的 `restoreVShapedPlayers`。若该字段写入失败，模块立即 `disarm(FIELD_WRITE)` 并将 `action` 降级为 `SYSTEM` 后执行一次原链。
- **`APP_CALLBACK` 语义**：
  - 外层不短路，通过 `ThreadLocal<Ticket>` 记录本次 `(loser, winner, Verified)` 快照引用并执行原链；`finally` 恢复嵌套前的 `Ticket`。
  - 内层 `frameworkHandleFocusLoss` 仅在同线程、`armed == true`、当前快照引用未变更、`loser/winner` 对象精确一致、参数 `focusLoss == -3`、`!forceDuck`、`mFocusLossReceived == -3` 且无外部策略时返回 `false`。
  - 返回 `false` 会使 AOSP `handleFocusLoss` 继续分发正常的 `AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK` 给应用回调；应用可能自行降音、暂停或忽略，**不是**精确音量百分比控制。非配对的直接或延迟调用不改写。

---

## 7. 配置传输、身份验证与运行态已知边界

### 7.1 严格配置编解码（`ConfigCodec` + `JsonSyntax`）

- 读取远程 `SharedPreferences("focusweave")` 中的单个字符串键 `"snapshot"`，当前 `schema = 1`。
- [`JsonSyntax`](../../app/src/main/java/io/github/focusweave/policy/JsonSyntax.java) 先于 `org.json` 执行严格 JSON 语法验证，拒绝注释、未加引号键、重复键、嵌套深度 `> 8` 与 token 数 `> 16384`。
- [`ConfigCodec`](../../app/src/main/java/io/github/focusweave/policy/ConfigCodec.java) 拒绝未知键与隐式类型强转；边界上限为 **65536 字符 / 128 条规则 / 每条 32 个唯一来源 / 255 字符包名 / 非负整数 revision**。任何非法输入均整份退回 `PolicySnapshot.DISABLED`。

### 7.2 后台运行态与 PM 身份校验（`PolicyRuntime`）

[`PolicyRuntime`](../../app/src/main/java/io/github/focusweave/hook/PolicyRuntime.java) 由单条名为 `FocusWeave-policy` 的 `HandlerThread` 独占全部远程偏好读取、系统 `Context` 获取、广播监听与 `PackageManager` 查询：

- **多用户 PM 验证**：按已启用规则涉及的 `userId = uid / 100000` 创建对应用户 `Context`（上限 `16` 个用户、累计 `8192` 个包项），对每个普通 UID 调用 `pm.getPackagesForUid(uid)`，仅当唯一对应当前包名时才写入不可变 `identities` 映射；所有共享 UID 包均被排除。
- **启动就绪探测与退避重试**：在注册全用户包/用户广播接收器前，通过 `ServiceManager.checkService("activity" / "package")` 检查核心系统服务是否已发布；未就绪或早期 `RECEIVER` 注册失败时采用有界指数退避（`1s → 2s → 4s → 8s → 16s`，之后汇入 30s 正常周期），且仅在 `PREF` 阶段故障时重置 `preferences` 监听，避免开机竞态拖延至 30 秒。
- **双路径刷新与并发防覆盖**：
  - **失效重载（`invalidateAndReload()`）**：由偏好变更或包/用户广播触发，立即将 `live` 置空确保身份变更瞬时安全；
  - **周期保活刷新（`periodicRefresh()`）**：由 30 秒定时器触发，后台验证期间保留未过期 `live` 快照避免瞬时透传闪烁，完成后按 `generation == expected` 原子替换（若刷新失败或超过 `60` 秒 `MAX_AGE_MS`，仍降级为 `Verified.EMPTY`）。

### 7.3 当前实现的工程边界

以下行为已在当前源码中确认并保持诚实边界：

1. **单规则身份安全隔离**：`FocusPolicy.Verified` 构造时仍要求 `identities` 仅含唯一普通 UID 且排除共享 UID；当某条已启用规则因对应应用卸载、重装变 UID 或变为共享 UID 而身份失配时，该条规则会被安全隔离跳过并经 `FinalDiagnostics.Stage.RULE_ISOLATED` 低频告警，不再牵连同一快照中的其余正常应用规则。
2. **前后端用户范围不对称**：后端支持最多 16 个 Android user 验证，但客户端 UI 仅扫描当前用户且写入单份 `focusweave / snapshot`；客户端来源选择器现已在 UI 与 Repository 层同步拦截共享 UID 来源（与后端一致）。
3. **运行态真机验证边界**：`PolicyRuntime` 状态机（含无闪烁周期刷新、开机退避与单规则隔离）已由 [`tests/PolicyRuntimeTest.java`](../../tests/PolicyRuntimeTest.java) 在 JVM 上确定性覆盖，但跨 ROM 真机冷启动复测仍待执行。

---

## 8. 热路径性能、诊断日志、版本路由与非目标

- **正常热路径零 I/O**：正常焦点决策只读取不可变 `Verified` 引用、`SystemClock.elapsedRealtime()`、已缓存反射 `Field` 与纯内存策略逻辑，不执行磁盘、偏好、PM、网络、Root Shell 或 `dumpsys` I/O。
- **有界错误诊断（`FinalDiagnostics`）**：[`FinalDiagnostics`](../../app/src/main/java/io/github/focusweave/hook/FinalDiagnostics.java) **不维护后台线程**，也不记录媒体标题、曲目或常规焦点事件。仅在安装成功时记录一次 `Hooks installed`，在安装/刷新/运行期契约异常时通过限频（同 `stage:class` 60 秒 1 次、最多 64 键）的尽力同步接收器输出 `stage`、`class` 与 `rootcauseClass` 到 `Log` 与 `XposedModule.log`，并吞掉自身一切异常以免影响宿主。
- **API 路由策略**：
  - SDK `32–34`：`API32_34_STABLE_LOSS`
  - SDK `35–36`：`API35_36_RETAINS_TOP_FGS_ELIGIBILITY`（完整保留上游 `AudioService` / `HardeningEnforcer` / `OP_TAKE_AUDIO_FOCUS` 资格链）
  - SDK `37`：`API37_EXPERIMENTAL_UNVERIFIED`（默认仅透传；须显式 `experimental37 = true` 且完整反射契约匹配方可实验，未认证兼容）
  - SDK `< 32` 或 `> 37`：拒绝安装 Hook，完全透传。
- **严格非目标**：不触碰 PCM、播放器音量、媒体流总音量、`VolumeShaper`、`AudioFlinger`、HAL、DSP、路由或 `audio_effects` 挂载；不重启或终止 `audioserver`；不创建或抢占 `AudioEffect` 会话。详见 [DSP_COMPATIBILITY.md](DSP_COMPATIBILITY.md)。
