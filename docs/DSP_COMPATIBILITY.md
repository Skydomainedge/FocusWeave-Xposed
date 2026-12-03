# FocusWeave·焦点织控：DSP 共存审计与验收边界

本文是基于固定源码提交的静态审计及产品约束，不是真机兼容性证明。FocusWeave 采用现代 libxposed API 102，目标是在 framework 焦点损失决策处实施精细规则，与 ViPER 的音效注册及 PCM 处理层保持分离。**实现有效性、音量行为及 DSP 共存均尚未通过真机验证。**

## 1. 审计基准与方法

| 工程 | 固定提交 | 本地研究目录 |
|---|---|---|
| ViPER4Android | [`f10281cc4d4a79f48e8418d827f3eb35f9824341`](https://github.com/likelikeslike/ViPER4Android/commit/f10281cc4d4a79f48e8418d827f3eb35f9824341) | `/workspace/focus-guard/research/viper4android` |
| ViPERFX_RE（默认 dev） | [`92327edca1600b6f7fe574856450dbda6f764140`](https://github.com/likelikeslike/ViPERFX_RE/commit/92327edca1600b6f7fe574856450dbda6f764140) | `/workspace/focus-guard/research/viperfx-re` |
| ViPERDSP（父工程锁定子模块） | [`f515736383586c6cc62990a517b8d1b809b92d03`](https://github.com/likelikeslike/ViPERDSP/commit/f515736383586c6cc62990a517b8d1b809b92d03) | 上述目录的 `ViPERDSP` |

只读克隆、读取 Git 对象及源码，未执行仓库安装/构建脚本，未安装模块，未重启 Android 音频进程。另读取 ViPERFX_RE `rewrite-continued` 分支对象 `eb65772bb01ef9040f8be034bd9315460f31394c`，未切换工作树；其目录仍为 legacy 插件结构，不能用作新版 AIDL 服务实现的证据。审计结束时两工程及 DSP 子模块工作树均干净。

## 2. ViPER 的真实工程链路

### 2.1 注册的是 audio_effects，不是焦点策略或 audio_policy

ViPERFX_RE 安装器首先检测 `android.hardware.audio.effect.IFactory`，发现 AIDL effect HAL 时拒绝当前 legacy 安装并要求换包：[`module/common/install.sh:1–4`](https://github.com/likelikeslike/ViPERFX_RE/blob/92327edca1600b6f7fe574856450dbda6f764140/module/common/install.sh#L1-L4)。

安装器将架构对应库复制到模块内的 `lib/soundfx`、`lib64/soundfx`，扫描 `/odm /system /vendor` 下的 audio_effects 配置，复制至模块目录并用 sed 修改副本：[`module/common/install.sh:10–34`](https://github.com/likelikeslike/ViPERFX_RE/blob/92327edca1600b6f7fe574856450dbda6f764140/module/common/install.sh#L10-L34)。注册内容为：

- library：`v4a_re`，文件 `libv4a_re.so`；
- effect：`v4a_standard_re`；
- implementation UUID：`90380da3-8536-4744-a6a3-5731970e640f`。

Android API ≥26 时该安装配置选择 vendor 库路径，否则选择 system：[`module/common/functions.sh:146–159`](https://github.com/likelikeslike/ViPERFX_RE/blob/92327edca1600b6f7fe574856450dbda6f764140/module/common/functions.sh#L146-L159)。

这是一份完整配置文件的安装时快照加补丁，不是运行时多模块合并协议。当前审阅代码没有证据表明 ViPER 修改 `audio_policy_configuration.xml`、接管 MediaFocusControl 或调用 requestAudioFocus 管理其他 App。

### 2.2 挂载实际面：包含目录级覆盖与 namespace 差异

| 路径/阶段 | 已观察行为 | 冲突面 |
|---|---|---|
| KernelSU/APatch 安装 | 创建 `skip_mount`、`skip_mountify`，改由模块自行挂载 | 与管理器/其他挂载模块的顺序相关 |
| Magisk 安装 | 删除上述标记，交给管理器正常挂载模块树 | 同目标文件的最终可见内容取决于组合方式 |
| service 阶段 soundfx | 将目标目录复制到工作目录，加入自己的库，再把整个工作目录 bind 到目标 | 不是只挂单个 .so；快照可能遮蔽其他模块后续新增文件 |
| service 阶段配置 | 将模块配置副本 bind 到原 audio_effects 配置 | 后挂载的完整文件可能覆盖先前注册项 |
| post-fs-data ODM | 对模块 ODM 配置设置 label 并额外 bind | 启动阶段与 namespace 可见性影响最终内容 |

证据：

- [`module/customize.sh:59–64`](https://github.com/likelikeslike/ViPERFX_RE/blob/92327edca1600b6f7fe574856450dbda6f764140/module/customize.sh#L59-L64)：管理器分支与标记。
- [`module/service.sh:6–10`](https://github.com/likelikeslike/ViPERFX_RE/blob/92327edca1600b6f7fe574856450dbda6f764140/module/service.sh#L6-L10)：优先进入 PID 1 mount namespace，失败后回退当前 namespace。
- [`module/service.sh:13–37`](https://github.com/likelikeslike/ViPERFX_RE/blob/92327edca1600b6f7fe574856450dbda6f764140/module/service.sh#L13-L37)：复制整个 soundfx 目录并 bind；目标已有 `libv4a_re.so` 时跳过；配置比较后按需 bind。
- [`module/service.sh:50–62`](https://github.com/likelikeslike/ViPERFX_RE/blob/92327edca1600b6f7fe574856450dbda6f764140/module/service.sh#L50-L62)：覆盖 `/vendor/{lib,lib64}/soundfx`、`/system/{lib,lib64}/soundfx` 及找到的配置。
- [`module/post-fs-data.sh:4–14`](https://github.com/likelikeslike/ViPERFX_RE/blob/92327edca1600b6f7fe574856450dbda6f764140/module/post-fs-data.sh#L4-L14)：ODM label/bind；原目标含 `v4a_re` 则跳过。

因此“没有同名库”不足以证明不冲突。FocusWeave 应完全不参与这些挂载面。

### 2.3 audioserver 与 native effect

self-mount 完成后，脚本按名称搜索 `audioserver`、`audiohalservice` 并发送普通 kill：[`module/service.sh:40–47`](https://github.com/likelikeslike/ViPERFX_RE/blob/92327edca1600b6f7fe574856450dbda6f764140/module/service.sh#L40-L47)、[`64`](https://github.com/likelikeslike/ViPERFX_RE/blob/92327edca1600b6f7fe574856450dbda6f764140/module/service.sh#L64)。这会使已有播放会话和服务连接失效；名称匹配也不能保证覆盖所有 OEM HAL。FocusWeave 不得为刷新规则复制此做法。

native 侧是标准 audio effect 插件，而非替代 AudioFlinger：

- [`src/ViPER4Android.cpp:12–21`](https://github.com/likelikeslike/ViPERFX_RE/blob/92327edca1600b6f7fe574856450dbda6f764140/src/ViPER4Android.cpp#L12-L21)：固定 UUID、insert-last 描述符。INPUT/OUTPUT_DIRECT 是 effect buffer 标志，不等于强制播放器 DIRECT 输出或硬件 offload。
- [`src/ViPER4Android.cpp:63–79`](https://github.com/likelikeslike/ViPERFX_RE/blob/92327edca1600b6f7fe574856450dbda6f764140/src/ViPER4Android.cpp#L63-L79)、[`101–110`](https://github.com/likelikeslike/ViPERFX_RE/blob/92327edca1600b6f7fe574856450dbda6f764140/src/ViPER4Android.cpp#L101-L110)：创建 context，导出标准 effect library 入口。
- [`CMakeLists.txt:19–31`](https://github.com/likelikeslike/ViPERFX_RE/blob/92327edca1600b6f7fe574856450dbda6f764140/CMakeLists.txt#L19-L31)：构建 `v4a_re` shared library 并链接 ViPERDSP。
- [`src/ViperContext.cpp:128–218`](https://github.com/likelikeslike/ViPERFX_RE/blob/92327edca1600b6f7fe574856450dbda6f764140/src/ViperContext.cpp#L128-L218)：验证匹配的输入输出配置、立体声和 PCM16/PCM32/float；配置变化时重置 DSP。
- [`src/ViperContext.cpp:534–619`](https://github.com/likelikeslike/ViPERFX_RE/blob/92327edca1600b6f7fe574856450dbda6f764140/src/ViperContext.cpp#L534-L619)：PCM 转 float、调用软件 DSP、转换输出；禁用时返回 `-ENODATA`。
- [`ViPERDSP/viper/ViPER.cpp:132–215`](https://github.com/likelikeslike/ViPERDSP/blob/f515736383586c6cc62990a517b8d1b809b92d03/viper/ViPER.cpp#L132-L215)：卷积、EQ、动态处理、混响等算法链。这里的 DSP 是软件处理库，不能推断为接管 SoC 硬件 DSP 固件。

### 2.4 App 控制面及会话生命周期

[`ViperEffect.kt:15–48`](https://github.com/likelikeslike/ViPER4Android/blob/f10281cc4d4a79f48e8418d827f3eb35f9824341/app/src/main/java/com/llsl/viper4android/viper/ViperEffect.kt#L15-L48)、[`61–94`](https://github.com/likelikeslike/ViPER4Android/blob/f10281cc4d4a79f48e8418d827f3eb35f9824341/app/src/main/java/com/llsl/viper4android/viper/ViperEffect.kt#L61-L94) 通过 AudioEffect 构造器反射创建指定 UUID 的实例，并管理参数、enabled 和 release。

[`EffectRegistry.kt:14–58`](https://github.com/likelikeslike/ViPER4Android/blob/f10281cc4d4a79f48e8418d827f3eb35f9824341/app/src/main/java/com/llsl/viper4android/viper/EffectRegistry.kt#L14-L58) 显示 global 模式使用 session 0，per-session 模式按播放器 session 创建及释放 effect。

[`AudioSessionMonitor.kt:23–45`](https://github.com/likelikeslike/ViPER4Android/blob/f10281cc4d4a79f48e8418d827f3eb35f9824341/app/src/main/java/com/llsl/viper4android/audio/AudioSessionMonitor.kt#L23-L45)、[`123–160`](https://github.com/likelikeslike/ViPER4Android/blob/f10281cc4d4a79f48e8418d827f3eb35f9824341/app/src/main/java/com/llsl/viper4android/audio/AudioSessionMonitor.kt#L123-L160) 使用播放回调；系统权限路径读取隐藏 session/UID/player ID，其他路径通过 Root dumpsys 解析播放器。

因此即使没有挂载冲突，伪造播放配置、丢弃回调或破坏播放器生命周期仍会破坏 ViPER per-session 工作。

## 3. AIDL 服务源码未取得的明确界限

ViPERFX_RE [`README.md:12–22`](https://github.com/likelikeslike/ViPERFX_RE/blob/92327edca1600b6f7fe574856450dbda6f764140/README.md#L12-L22) 同时描述 legacy/AIDL 发布包，但本次取得并审阅的默认 dev 构建目标、native 源码和安装器是 legacy 路径。未取得并核实发布 AIDL 包对应的完整 HAL 服务实现、启动注册和挂载脚本，亦未下载审计发布 ZIP。不能以 README 或发布包名称替代服务端源码证据。

已取得的 App 客户端确实使用 `viper.control`，descriptor 为 `viper.fx.IViperControl`，通过 ServiceManager 获取 Binder 并发送自定义参数事务：[`ViperControlClient.kt:9–20`](https://github.com/likelikeslike/ViPER4Android/blob/f10281cc4d4a79f48e8418d827f3eb35f9824341/app/src/main/java/com/llsl/viper4android/viper/ViperControlClient.kt#L9-L20)、[`29–85`](https://github.com/likelikeslike/ViPER4Android/blob/f10281cc4d4a79f48e8418d827f3eb35f9824341/app/src/main/java/com/llsl/viper4android/viper/ViperControlClient.kt#L29-L85)。这能证明客户端控制协议，不能证明服务端的具体部署或安全策略。

上游 [`README.md:60–61`](https://github.com/likelikeslike/ViPERFX_RE/blob/92327edca1600b6f7fe574856450dbda6f764140/README.md#L60-L61) 声明 AIDL 包与 AudioModificationLibrary 不兼容；这是上游声明，本次未复现。README 排障描述中的 live SELinux policy injection 也不能代替当前脚本事实：审阅的 post-fs-data 只有 ODM label/bind，未见该注入实现。

HAL 类型应根据设备实际实现辨别，不能只凭 Android 大版本。官方 [AIDL Audio HAL](https://source.android.com/docs/core/audio/aidl-implement) 说明 Android 14+ 的 Stable AIDL、Core/Effects HAL 分离、Effects 的 IFactory/IEffect 及 policy 配置迁移。FocusWeave 不依赖具体 DSP HAL 类型来执行焦点规则。

## 4. FocusWeave 的硬约束

以下是产品设计边界，不代表当前实现已全部通过验收。

### 4.1 唯一策略边界：FocusRequester 的焦点损失处理

- 使用现代 **libxposed API 102**；精细 hook `com.android.server.audio.FocusRequester` 的 `handleFocusLossFromGain` 与 `frameworkHandleFocusLoss`。
- 两个方法名是目标契约，不是跨所有 ROM 不变的签名保证。加载前须核对类、完整参数类型、返回类型及可用性；不匹配时不安装该 hook，保留系统行为并给出诊断，禁止按参数数量猜测绑定。
- 保留原始 `requestAudioFocus` 资格检查、请求结果语义、焦点栈管理、abandon、Binder death 清理及系统焦点 owner。不得通过直接返回 GRANTED、伪造 owner 或常驻虚假焦点请求绕过仲裁。
- 仅在目标方法上下文确实足以识别请求双方和规则时干预；无法可靠确定 UID/包、增益类型或系统保护场景时原样放行。不得仅凭目标方法名推断其执行时总含完整请求方身份。
- 两处 hook 可能位于同一损失处理调用链，须防止重复决策和相互矛盾；局部上下文必须按线程/调用生命周期清理，不保存过期 FocusRequester 作为永久身份。
- 任何短路均须遵循目标方法真实返回契约，并核验 loss/gain 回调及框架内部状态的一致性；不声称“跳过 loss 就完全不降音量”。不改原焦点栈仍可能带来 App 自身播放状态与系统 owner 的差异，必须纳入测试。
- 通话、紧急场景、闹钟、导航/语音、瞬时/独占焦点、焦点锁等默认维持系统行为；具体可放行范围需有显式规则与测试证据，不能为了多 App 同播全局屏蔽所有 loss。
- 热路径使用内存规则快照，不执行 Root shell、dumpsys、网络或同步磁盘 I/O；异常与不支持版本必须 fail-open，不让策略错误传播到系统音频线程。

### 4.2 不进入挂载、PCM、volume 或 native 层

- 不创建或覆盖 `/system`、`/vendor`、`/odm` 中 audio_effects、audio_policy、soundfx、HAL、init 或 VINTF 的文件，不 bind/overlay 这些路径。
- 不替换 AudioService，不全局代理 ServiceManager/Binder.transact，不注册或替换 `viper.control`、IFactory、IEffect。
- 不创建相同 UUID 的 AudioEffect 作为探针，不抢 effect priority，不 hook AudioEffect 的构造、参数、enabled/release，不改变 session ID。
- 不修改 PCM、播放器 volume、stream volume、VolumeShaper、native mixer 或 DSP 参数；不以补偿音量来抵消系统 duck/fade。
- 不注入或 hook audioserver、AudioFlinger、libaudiohal、dlopen、effect process/command/createEffect，不重启/kill 音频服务。
- 不通过 AudioSystem/AudioManager.setParameters、setForceUse、setDeviceConnectionState、setMode、setCommunicationDevice、setSpeakerphoneOn 或 startBluetoothSco 实现焦点规则；不改 offload/deep-buffer/采样率属性，不全局放宽 SELinux。
- 不伪造或过滤播放配置回调、player 状态或 dumpsys 内容，不干预 ViPER 的会话发现与服务重连。

这些约束降低直接资源冲突概率，不构成共存保证。官方 [Manage audio focus](https://developer.android.com/media/optimize/audio-focus) 说明 Android 8+ 自动 duck、Android 12+ 特定条件下系统 fade/mute，以及 target Android 15+ 请求资格限制。焦点策略仍可能通过系统行为或 App 自身响应间接改变 DSP 输入。若两个目标方法不足以达成特定 ROM 上的产品效果，应报告能力限制，不扩展到 PCM/volume/native 层规避。

## 5. 待测矩阵

以下全部为**待测**；不需要为本文补写测试脚本。每次实测需记录 ROM/build fingerprint、Android/API、LSPosed/libxposed 版本、模块 APK/源码提交、命中的完整方法签名、DSP 包版本及 legacy/AIDL 类型、输出设备、规则与复现步骤。通过结论只适用于该组合。

| 场景 | 必须观察的结果与不变量 | 当前状态 |
|---|---|---|
| 无 DSP：FocusWeave 关闭/启用但无规则 | 请求返回值、焦点栈、loss/gain、播放与系统基线一致 | 待测 |
| 不支持的 ROM/签名、hook 安装失败、规则异常 | 安全回退系统原行为；无 system_server 崩溃或循环失败 | 待测 |
| ViPER legacy global session 0 | 同一音源下 effect 保持可用，处理帧推进；无额外 effect 实例抢权 | 待测 |
| ViPER legacy per-session | 开始/停止/重建播放器时 session effect 正确建立释放，无漏报回调 | 待测 |
| ViPER AIDL | 先确认实际包和服务；Binder 控制、处理状态及焦点行为正常；不得外推 legacy 结果 | 待测，服务端源码审计亦未完成 |
| 两媒体 App：允许/拒绝 loss 规则及反向次序 | 两处 hook 决策一致；请求资格和栈仍由系统管理；记录实际回调及播放状态 | 待测 |
| transient / may-duck / exclusive、speech 内容 | 区分 App 自降音量与系统 duck/fade；不宣称无 loss 回调就无衰减 | 待测 |
| 来电、通话、闹钟、导航、紧急及焦点锁 | 默认系统保护不被规则绕过；结束后恢复符合系统行为 | 待测 |
| 请求方不满足资格、延迟焦点、目标 API 35+ 后台请求 | 原 requestAudioFocus 的拒绝/延迟条件不被提升或绕过 | 待测 |
| abandon、进程死亡、Binder death、重复请求 | 无残留策略上下文；焦点栈清理与 gain 恢复无异常 | 待测 |
| 扬声器/有线/USB/蓝牙 A2DP 切换，SCO 通话 | FocusWeave 不改 route；DSP 会话重建无额外破坏 | 待测 |
| offload / direct / 高采样率 / 非立体声 | 区分 DSP 本身路径/格式限制与 FocusWeave 回归，不强制降级 native 路径 | 待测 |
| Magisk 与 KSU/APatch 的 ViPER 启动挂载 | FocusWeave 不新增音频挂载或配置变化，不触发音频进程重启 | 待测 |
| 高频焦点切换、多用户、共享 UID、App 升级 | 规则身份隔离、并发一致性和热路径性能符合预期 | 待测 |
| 规则热更新、停用/卸载/重启 | 恢复系统原行为；无持久系统音频修改 | 待测 |

建议对比同一设备、同一音源和输出路由下的四组状态：无 FocusWeave 基线、仅 FocusWeave、仅 ViPER、两者共存。只在诊断阶段采集有界焦点/播放器/音效状态，不在 hook 热路径调用 dumpsys。记录静音、衰减、爆音、卡顿、进程重启及 DSP processed frames；单有 UI 显示“已启用”不算 DSP 通过，单次听感正常也不算完整共存通过。

## 6. 当前结论

源码显示两者可在职责上分离：ViPER 负责音效注册、实例和 PCM 软件 DSP，FocusWeave 只在指定 FocusRequester 焦点损失方法实施规则。保持零挂载、零 volume/PCM/native 修改并保留 requestAudioFocus 资格与焦点栈，是降低直接冲突的设计依据。**本文件不宣称 FocusWeave 已实现全部约束，不宣称任何 DSP/ROM 共存已真机通过。**
