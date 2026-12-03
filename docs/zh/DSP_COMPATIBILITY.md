# FocusWeave DSP 共存审计与验收边界

**简体中文** · [English](../en/DSP_COMPATIBILITY.md)

本文档基于固定上游源码提交的静态审计与产品硬约束，**不是真机共存兼容性证明**。FocusWeave 采用 Modern libxposed API 102，仅在 framework 焦点损失决策处实施精细规则，与 ViPER 等音效模块的注册、挂载及 PCM 软件处理层保持职责分离。**截至 `v2.0.0`，所有 DSP 共存场景及完整听感均尚未通过真机验证。**

---

## 1. 审计基准与方法

| 工程 | 固定提交 | 上游仓库 |
| --- | --- | --- |
| ViPER4Android | [`f10281cc4d4a79f48e8418d827f3eb35f9824341`](https://github.com/likelikeslike/ViPER4Android/commit/f10281cc4d4a79f48e8418d827f3eb35f9824341) | [likelikeslike/ViPER4Android](https://github.com/likelikeslike/ViPER4Android) |
| ViPERFX_RE（默认 `dev`） | [`92327edca1600b6f7fe574856450dbda6f764140`](https://github.com/likelikeslike/ViPERFX_RE/commit/92327edca1600b6f7fe574856450dbda6f764140) | [likelikeslike/ViPERFX_RE](https://github.com/likelikeslike/ViPERFX_RE) |
| ViPERDSP（锁定子模块） | [`f515736383586c6cc62990a517b8d1b809b92d03`](https://github.com/likelikeslike/ViPERDSP/commit/f515736383586c6cc62990a517b8d1b809b92d03) | [likelikeslike/ViPERDSP](https://github.com/likelikeslike/ViPERDSP) |

审计方式为只读克隆并查阅 Git 对象与源码，未执行安装/构建脚本、未安装模块、未重启 Android 音频进程。另只读检查了 ViPERFX_RE `rewrite-continued` 分支对象 `eb65772bb01ef9040f8be034bd9315460f31394c`，其目录仍为 legacy 插件结构，不能用作新版 AIDL 服务端实现的证据。FocusWeave 仓库不复制 ViPER 源码，也不打包任何 ViPER 原生库。

---

## 2. ViPER 的真实工程链路

### 2.1 注册的是 `audio_effects`，不是焦点策略或 `audio_policy`

ViPERFX_RE 安装器首先检测 `android.hardware.audio.effect.IFactory`，发现 AIDL effect HAL 时拒绝 legacy 安装并提示换包：[`module/common/install.sh:1–4`](https://github.com/likelikeslike/ViPERFX_RE/blob/92327edca1600b6f7fe574856450dbda6f764140/module/common/install.sh#L1-L4)。

安装器将对应架构的库复制到模块内 `lib/soundfx`、`lib64/soundfx`，扫描 `/odm`、`/system`、`/vendor` 下的 `audio_effects` 配置，复制副本并用 `sed` 修补：[`module/common/install.sh:10–34`](https://github.com/likelikeslike/ViPERFX_RE/blob/92327edca1600b6f7fe574856450dbda6f764140/module/common/install.sh#L10-L34)。注册项为：
- library：`v4a_re`，文件 `libv4a_re.so`；
- effect：`v4a_standard_re`；
- implementation UUID：`90380da3-8536-4744-a6a3-5731970e640f`。

Android API >= 26 时选择 vendor 库路径，否则选择 system：[`module/common/functions.sh:146–159`](https://github.com/likelikeslike/ViPERFX_RE/blob/92327edca1600b6f7fe574856450dbda6f764140/module/common/functions.sh#L146-L159)。这是一份安装时完整配置文件快照加补丁，而非多模块运行时合并协议。所审阅代码未修改 `audio_policy_configuration.xml`，未接管 `MediaFocusControl`，也不代其他 App 调用 `requestAudioFocus`。

### 2.2 挂载实际面：包含目录级覆盖与 namespace 差异

| 路径 / 阶段 | 已观察行为 | 潜在冲突面 |
| --- | --- | --- |
| KernelSU / APatch 安装 | 创建 `skip_mount`、`skip_mountify`，由模块自行挂载 | 与管理器或其他挂载模块顺序相关 |
| Magisk 安装 | 删除上述标记，交由管理器正常挂载模块树 | 同目标文件最终可见内容取决于叠加顺序 |
| `service` 阶段 `soundfx` | 复制目标目录到工作目录、加入自身 `.so` 后将整个目录 bind 到目标 | 并非单文件挂载，快照可能遮蔽其他模块后续新增库 |
| `service` 阶段配置 | 将修补后的完整 `audio_effects` 配置副本 bind 到原路径 | 后挂载的完整文件可能覆盖先前注册项 |
| `post-fs-data` ODM | 对 ODM 配置设置 label 并额外 bind | 启动阶段与 mount namespace 可见性影响最终结果 |

关键源码位置：
- [`module/customize.sh:59–64`](https://github.com/likelikeslike/ViPERFX_RE/blob/92327edca1600b6f7fe574856450dbda6f764140/module/customize.sh#L59-L64)：管理器分支与标记。
- [`module/service.sh:6–10`](https://github.com/likelikeslike/ViPERFX_RE/blob/92327edca1600b6f7fe574856450dbda6f764140/module/service.sh#L6-L10)：优先切入 PID 1 mount namespace，失败回退当前 namespace。
- [`module/service.sh:13–37`](https://github.com/likelikeslike/ViPERFX_RE/blob/92327edca1600b6f7fe574856450dbda6f764140/module/service.sh#L13-L37)、[`50–62`](https://github.com/likelikeslike/ViPERFX_RE/blob/92327edca1600b6f7fe574856450dbda6f764140/module/service.sh#L50-L62)：复制整个 `soundfx` 目录与配置文件并按需 bind。
- [`module/post-fs-data.sh:4–14`](https://github.com/likelikeslike/ViPERFX_RE/blob/92327edca1600b6f7fe574856450dbda6f764140/module/post-fs-data.sh#L4-L14)：ODM label / bind。

因此仅凭“没有同名库”不足以证明无挂载冲突；FocusWeave 选择完全不介入任何音频文件挂载面。

### 2.3 `audioserver` 重启与 Native Effect

self-mount 完成后，脚本按名称搜索 `audioserver`、`audiohalservice` 并发送普通 kill：[`module/service.sh:40–47`](https://github.com/likelikeslike/ViPERFX_RE/blob/92327edca1600b6f7fe574856450dbda6f764140/module/service.sh#L40-L47)、[`64`](https://github.com/likelikeslike/ViPERFX_RE/blob/92327edca1600b6f7fe574856450dbda6f764140/module/service.sh#L64)。这会使既有播放会话失效；FocusWeave 绝不为刷新规则复制此行为。

Native 侧为标准 audio effect 插件，而非替代 `AudioFlinger`：
- [`src/ViPER4Android.cpp:12–21`](https://github.com/likelikeslike/ViPERFX_RE/blob/92327edca1600b6f7fe574856450dbda6f764140/src/ViPER4Android.cpp#L12-L21)、[`63–79`](https://github.com/likelikeslike/ViPERFX_RE/blob/92327edca1600b6f7fe574856450dbda6f764140/src/ViPER4Android.cpp#L63-L79)、[`101–110`](https://github.com/likelikeslike/ViPERFX_RE/blob/92327edca1600b6f7fe574856450dbda6f764140/src/ViPER4Android.cpp#L101-L110)：固定 UUID 与 insert-last 描述符，导出标准 effect library 入口（`INPUT/OUTPUT_DIRECT` 为 effect buffer 标志，不等于强制播放器 DIRECT 输出或硬件 offload）。
- [`CMakeLists.txt:19–31`](https://github.com/likelikeslike/ViPERFX_RE/blob/92327edca1600b6f7fe574856450dbda6f764140/CMakeLists.txt#L19-L31)：构建 `v4a_re` 并链接 ViPERDSP。
- [`src/ViperContext.cpp:128–218`](https://github.com/likelikeslike/ViPERFX_RE/blob/92327edca1600b6f7fe574856450dbda6f764140/src/ViperContext.cpp#L128-L218)、[`534–619`](https://github.com/likelikeslike/ViPERFX_RE/blob/92327edca1600b6f7fe574856450dbda6f764140/src/ViperContext.cpp#L534-L619)：校验立体声与 PCM16/PCM32/float 格式，转换 PCM 调用软件 DSP，禁用时返回 `-ENODATA`。
- [`ViPERDSP/viper/ViPER.cpp:132–215`](https://github.com/likelikeslike/ViPERDSP/blob/f515736383586c6cc62990a517b8d1b809b92d03/viper/ViPER.cpp#L132-L215)：卷积、EQ、动态处理、混响等软件算法链（非 SoC 硬件 DSP 固件）。

### 2.4 App 控制面与会话生命周期

- [`ViperEffect.kt:15–48`](https://github.com/likelikeslike/ViPER4Android/blob/f10281cc4d4a79f48e8418d827f3eb35f9824341/app/src/main/java/com/llsl/viper4android/viper/ViperEffect.kt#L15-L48)、[`61–94`](https://github.com/likelikeslike/ViPER4Android/blob/f10281cc4d4a79f48e8418d827f3eb35f9824341/app/src/main/java/com/llsl/viper4android/viper/ViperEffect.kt#L61-L94)：通过反射构造指定 UUID 的 `AudioEffect` 实例并管理参数与释放。
- [`EffectRegistry.kt:14–58`](https://github.com/likelikeslike/ViPER4Android/blob/f10281cc4d4a79f48e8418d827f3eb35f9824341/app/src/main/java/com/llsl/viper4android/viper/EffectRegistry.kt#L14-L58)：global 模式使用 session `0`，per-session 模式按播放器 session 建释 effect。
- [`AudioSessionMonitor.kt:23–45`](https://github.com/likelikeslike/ViPER4Android/blob/f10281cc4d4a79f48e8418d827f3eb35f9824341/app/src/main/java/com/llsl/viper4android/audio/AudioSessionMonitor.kt#L23-L45)、[`123–160`](https://github.com/likelikeslike/ViPER4Android/blob/f10281cc4d4a79f48e8418d827f3eb35f9824341/app/src/main/java/com/llsl/viper4android/audio/AudioSessionMonitor.kt#L123-L160)：通过播放回调及隐藏字段（或 Root `dumpsys`）跟踪播放器 session。

因此即便不存在挂载冲突，任何伪造播放配置、截断播放回调或破坏播放器生命周期的行为都会影响 ViPER per-session 工作。

---

## 3. AIDL 服务端源码未取得的界限

ViPERFX_RE [`README.md:12–22`](https://github.com/likelikeslike/ViPERFX_RE/blob/92327edca1600b6f7fe574856450dbda6f764140/README.md#L12-L22) 同时提及 legacy 与 AIDL 发布包，但本审计取得的默认 `dev` 源码仅对应 legacy 路径，未取得发布 AIDL 包对应的完整 HAL 服务实现与挂载脚本。

已审计的 App 客户端确已包含 `viper.control`（descriptor `viper.fx.IViperControl`）Binder 控制代码：[`ViperControlClient.kt:9–20`](https://github.com/likelikeslike/ViPER4Android/blob/f10281cc4d4a79f48e8418d827f3eb35f9824341/app/src/main/java/com/llsl/viper4android/viper/ViperControlClient.kt#L9-L20)、[`29–85`](https://github.com/likelikeslike/ViPER4Android/blob/f10281cc4d4a79f48e8418d827f3eb35f9824341/app/src/main/java/com/llsl/viper4android/viper/ViperControlClient.kt#L29-L85)。客户端协议存在不能替代服务端实现审计；上游声明 AIDL 包与 AudioModificationLibrary 不兼容（[`README.md:60–61`](https://github.com/likelikeslike/ViPERFX_RE/blob/92327edca1600b6f7fe574856450dbda6f764140/README.md#L60-L61)）也仅作引用，未作复现。

设备实际 HAL 类型应以实机为准，不能单凭 Android 大版本推断（参考官方 [AIDL Audio HAL](https://source.android.com/docs/core/audio/aidl-implement)）。FocusWeave 本身不依赖具体 DSP HAL 类型执行焦点策略。

---

## 4. FocusWeave 的硬约束

### 4.1 唯一策略边界：`FocusRequester` 焦点损失处理

- 使用 Modern **libxposed API 102**，仅在校验完整类、参数、返回类型与修饰符后 Hook `FocusRequester.handleFocusLossFromGain` 与 `frameworkHandleFocusLoss`；不匹配则拒绝安装并透传。
- 完整保留 `requestAudioFocus` 资格检查、返回值、焦点栈管理、`abandon`、Binder death 清理与系统焦点 owner；绝不伪造 `GRANTED`。
- 两处 Hook 通过 `ThreadLocal` 生命周期票据协同并及时清理，防止重复决策或上下文泄露。
- 始终优先保护通话、紧急场景、闹钟、导航/语音、speech、`GAIN_TRANSIENT_EXCLUSIVE`、焦点锁、强制 duck 与外部策略；异常与不支持版本严格 fail-open。
- 正常焦点热路径零 I/O，不调用 Root Shell、`dumpsys`、网络或同步磁盘读写。

### 4.2 严禁触碰挂载、PCM、音量与 Native 层

- 不创建、覆盖、bind 或 overlay `/system`、`/vendor`、`/odm` 下任何 `audio_effects`、`audio_policy`、`soundfx`、HAL、init 或 VINTF 文件。
- 不替换 `AudioService`，不全局代理 `ServiceManager` / `Binder.transact`，不注册或劫持 `viper.control`、`IFactory`、`IEffect`。
- 不创建探针 `AudioEffect`、不抢占 effect priority、不 Hook `AudioEffect` 生命周期、不篡改 session ID。
- 不修改 PCM、播放器 volume、stream volume、`VolumeShaper`、native mixer 或 DSP 参数；不以补偿音量抵消系统 duck/fade。
- 不注入或 Hook `audioserver`、`AudioFlinger`、`libaudiohal`、`dlopen` 或 effect 进程，不重启/kill 音频服务。
- 不调用 `AudioSystem` / `AudioManager` 路由或模式接口（`setParameters`、`setForceUse`、`setMode`、`setCommunicationDevice` 等）变相实现焦点规则；不修改 offload/deep-buffer/采样率属性；不放宽 SELinux。
- 不伪造或过滤播放配置回调、player 状态或 `dumpsys` 输出，不干扰 DSP 的会话发现与服务重连。

> [!NOTE]
> 以上约束显著降低直接资源冲突概率，但**不构成共存保证**。焦点策略仍可能通过系统行为或播放器自身响应间接改变 DSP 输入。若两处 Hook 不足以满足特定 ROM 需求，应如实声明能力边界，绝不向 PCM/volume/native 层扩张。

---

## 5. DSP 共存待测矩阵

以下全部为**待测**。每次实测需记录 ROM / Build Fingerprint、Android/API、LSPosed 与框架 API 版本、FocusWeave 构建标识、DSP 包版本及 legacy/AIDL 类型、输出设备、规则配置与复现步骤；通过结论仅适用于对应组合。

| 测试场景 | 必须观察的结果与不变量 | 当前状态 |
| --- | --- | --- |
| 无 DSP：FocusWeave 关闭 / 启用无规则 | 请求返回值、焦点栈、loss/gain、播放与系统基线一致 | 待测 |
| 不支持 ROM/签名、Hook 安装失败、规则异常 | 安全回退系统原行为；无 `system_server` 崩溃或循环失败 | 待测 |
| ViPER legacy global (session 0) | 同一音源下 effect 保持可用、处理帧推进；无额外 effect 抢权 | 待测 |
| ViPER legacy per-session | 开始/停止/重建播放器时 session effect 正常建释，无漏报回调 | 待测 |
| ViPER AIDL | 先确认实际包与服务；Binder 控制、处理状态与焦点行为正常；不外推 legacy 结果 | 待测（服务端源码亦未审计） |
| 双媒体 App 正反向焦点切换 | 两处 Hook 决策一致；请求资格与栈由系统维护；记录实际回调与听感 | 待测 |
| transient / may-duck / exclusive 与 speech | 区分 App 自降音与系统 duck/fade；不宣称无 loss 回调即无衰减 | 待测 |
| 通话、闹钟、导航、紧急与焦点锁 | 系统安全路径不被绕过；结束后恢复正常 | 待测 |
| `targetSdk >= 35` 后台无 FGS / 延迟焦点 | 原 `requestAudioFocus` 拒绝/延迟语义不被提升或绕过 | 待测 |
| `abandon`、进程死亡、Binder death、重复请求 | 无残留策略上下文；焦点栈清理与 gain 恢复正常 | 待测 |
| 扬声器 / 有线 / USB / 蓝牙 A2DP / SCO 通话切换 | FocusWeave 不改路由；DSP 会话重建无额外破坏 | 待测 |
| offload / direct / 高采样率 / 非立体声 | 区分 DSP 自身格式限制与 FocusWeave 回归，不强制降级路径 | 待测 |
| Magisk / KernelSU / APatch 下 ViPER 启动挂载 | FocusWeave 不新增挂载或配置变更，不触发音频服务重启 | 待测 |
| 高频切换、多用户、共享 UID、App 升级 | 身份隔离、并发一致性与热路径延迟符合预期 | 待测 |
| 规则热更新、停用、卸载、重启 | 恢复系统原行为，无持久系统音频修改 | 待测 |

建议在同一设备、同一音源与输出路由下对比四组状态：**无 FocusWeave 基线 / 仅 FocusWeave / 仅 ViPER / 两者共存**。诊断阶段可采集有界状态，严禁在 Hook 热路径调用 `dumpsys`。单凭 UI 显示“已启用”不算 DSP 通过，单次听感正常也不算完整共存通过。

---

## 6. 当前结论

静态源码审计表明，FocusWeave 与 ViPER 等软件 DSP 方案在架构职责上完全可分离：ViPER 负责音效注册、实例管理与 PCM 软件算法链，FocusWeave 仅在 `FocusRequester` 焦点损失决策点按规则仲裁。坚持零挂载、零 volume/PCM/native 干预并保留 `requestAudioFocus` 资格与焦点栈，是降低直接冲突的设计依据。**本文不宣称任何 DSP/ROM 共存已通过真机验证。**
