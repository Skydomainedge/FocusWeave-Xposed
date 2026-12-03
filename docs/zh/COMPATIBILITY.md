# FocusWeave 兼容性与验证边界

**简体中文** · [English](../en/COMPATIBILITY.md)

## 1. 声明口径

本文档汇总 `v2.0.0` 当前的 API 适配矩阵、AOSP 静态源码证据、自动化测试覆盖范围与真机验证状态，作为项目兼容声明的**单一权威依据**。

- **构建目标**：`minSdk 32` / `compileSdk 37` / `targetSdk 37`，Java/Kotlin 字节码目标 `17`。
- **框架依赖**：`io.github.libxposed:api:102.0.0`（`compileOnly`，打包不进入 DEX）与 `io.github.libxposed:service:102.0.0`（运行时依赖）。仅支持 Modern Xposed API 102，不含 legacy Xposed 适配。
- **作用域**：仅 `system`（`system_server` 虚拟目标），辅以 `isSystemServer()` 运行时门控；`android` 对应 `system:ui` 等进程，不能替代 `system`。
- **关键边界**：支持版本范围代表代码门控与设计目标，**不代表所有 ROM 或全功能组合已通过真机认证**；单机有限日志验证不能外推为跨版本、跨 ROM、完整听感或安全场景已通过。

---

## 2. 逐 API 兼容与验证矩阵

> [!NOTE]
> 表中“静态源码已核验”仅表示对应 AOSP 发布标签下 `FocusRequester` / `MediaFocusControl` / `AudioAttributes`（及 35–36 的 `AudioService` / `HardeningEnforcer`）的结构与调用语义已通过离线断言，不代表 OEM 修改 ROM 或真实运行通过。

| API | AOSP 基线 / 系统版本 | 代码 Profile 与启用条件 | 静态源码 | 真机验证状态 |
| --- | --- | --- | --- | --- |
| `32` | Android 12L (`android-12.1.0_r1`) | `API32_34_STABLE_LOSS`，总开关 + 有效规则 | 已核验 | 未测 |
| `33` | Android 13 (`android-13.0.0_r1`) | `API32_34_STABLE_LOSS`，总开关 + 有效规则 | 已核验 | 未测 |
| `34` | Android 14 (`android-14.0.0_r1`) | `API32_34_STABLE_LOSS`，总开关 + 有效规则 | 已核验 | 未测 |
| `35` | Android 15 (`android-15.0.0_r1`) | `API35_36_RETAINS_TOP_FGS_ELIGIBILITY`，总开关 + 有效规则 | loss 与资格链已核验 | 未测 |
| `36` | Android 16 (`android-16.0.0_r1`) | `API35_36_RETAINS_TOP_FGS_ELIGIBILITY`，总开关 + 有效规则 | loss 与资格链已核验 | **有限核心日志已验（`preview.3` 单机）**；`v2.0.0` 无探针包待独立回归 |
| `37` | 暂无本地发布源码基线 | `API37_EXPERIMENTAL_UNVERIFIED`，默认透传，须显式开启 `experimental37` 且完整契约匹配 | 未核验 | 未测 |
| `< 32` / `> 37` | 超出目标范围 | `FocusAccess` 直接拒绝安装，完全透传；UI 技术参数页明确区分 `SDK == 37`（实验）与 `SDK > 37`（不支持） | — | 不支持 |

### 已有单机有限证据摘要（API 36 · `preview.3`）

在 OnePlus PJZ110（Android 16 / API 36，`2.0.0-preview.3` / `versionCode 20002`）上曾通过临时探针采集到连续 15 分钟无丢行的持久模块日志（详细归档见 [preview3-device-acceptance.md](../archive/preview3-device-acceptance.md)）：

- **已观察通过的核心路径**：`isSystemServer=true`、`INSTALL_OK`、远程配置多次发布与身份映射加载正常；Spotify 与 B 站之间普通媒体 `GAIN` 的 `KEEP_COMMITTED`（11 次，含受打断保护 9 次与主动礼让 2 次）及独立放行对照 `PASS`（9 次，涵盖 `SOURCE_MISMATCH` / `RULE_NOT_ENABLED` / `POLICY_DEFAULT`）与 `dumpsys` 记录吻合；全程无 `INSTALL_FAIL`、`DISARM` 或 `SYSTEM_THROW`。
- **已观察到的启动异常**：`preview.3` / `v2.0.0` 开机首次刷新曾触发 `RECEIVER` 阶段 `InvocationTargetException(NullPointerException)` 并于约 30 秒后自动恢复；当前源码已通过系统服务就绪探测与 `1s→16s` 退避重试在单元测试层修复，仍待真机冷启动复测。
- **未涵盖部分**：实际双路听感、gain 2/3、`APP_CALLBACK`、`forceDuck`、通话/VoIP/闹钟/导航/speech、外部策略、共享 UID/多用户、蓝牙路由、ARMv7a 真机、跨 ROM、DSP 共存、UI 渲染/无障碍/动效以及 `v2.0.0` 无探针包独立回归**均尚未验证**。

---

## 3. AOSP 静态源码证据与官方规范

`tests/aosp/` 保存了带首行 `SOURCE` URL 的 AOSP 源码快照，由 [`tests/verify-aosp.py`](../../tests/verify-aosp.py) 执行离线断言。以下链接均指向固定 release tag 下的 `services/core/java/com/android/server/audio/`：

- [API 32 FocusRequester (`android-12.1.0_r1`)](https://raw.githubusercontent.com/aosp-mirror/platform_frameworks_base/android-12.1.0_r1/services/core/java/com/android/server/audio/FocusRequester.java)
- [API 33 FocusRequester (`android-13.0.0_r1`)](https://raw.githubusercontent.com/aosp-mirror/platform_frameworks_base/android-13.0.0_r1/services/core/java/com/android/server/audio/FocusRequester.java)
- [API 34 FocusRequester (`android-14.0.0_r1`)](https://raw.githubusercontent.com/aosp-mirror/platform_frameworks_base/android-14.0.0_r1/services/core/java/com/android/server/audio/FocusRequester.java)
- [API 35 FocusRequester (`android-15.0.0_r1`)](https://raw.githubusercontent.com/aosp-mirror/platform_frameworks_base/android-15.0.0_r1/services/core/java/com/android/server/audio/FocusRequester.java)
- [API 36 FocusRequester (`android-16.0.0_r1`)](https://raw.githubusercontent.com/aosp-mirror/platform_frameworks_base/android-16.0.0_r1/services/core/java/com/android/server/audio/FocusRequester.java)

离线断言覆盖的关键机制：
1. `MediaFocusControl` 根据 `handleFocusLossFromGain` 的 `boolean` 返回值决定是否执行 definitive loss 移栈（`clientsToRemove` / `removeFocusStackEntry`）。
2. `FocusRequester.handleFocusLoss` 在 `frameworkHandleFocusLoss` 返回 `false` 时继续正常派发 `dispatchAudioFocusChange(mFocusLossReceived, mClientId)`；`handleFocusGain` 依据 `mFocusLossWasNotified` 决定是否派发 `GAIN` 并无条件调用 `restoreVShapedPlayers`。
3. API 35/36 的 `AudioService` 与 [`HardeningEnforcer`](https://raw.githubusercontent.com/aosp-mirror/platform_frameworks_base/android-15.0.0_r1/services/core/java/com/android/server/audio/HardeningEnforcer.java) 在进入 `MediaFocusControl.requestAudioFocus` 之前通过 `OP_TAKE_AUDIO_FOCUS` 与 `VANILLA_ICE_CREAM` 门控校验 top / FGS 请求资格；模块不干预此链路。

相关官方文档：
- [Manage audio focus（Android Developers）](https://developer.android.com/media/optimize/audio-focus)：说明 Android 8+ 自动 duck 与 Android 12+ 条件性系统 fade/mute。
- [Android 15 音频焦点行为变更](https://developer.android.com/about/versions/15/behavior-changes-15#restrictions-audio-focus)：说明 `targetSdk >= 35` 应用的 top / FGS 请求资格限制。

---

## 4. 仓库内自动化测试与静态检查边界

以下均为当前仓库自带的可执行测试与校验脚本（详细运行方式与跨平台注意事项见 [DEVELOPMENT.md](DEVELOPMENT.md)）：

| 检查项 | 源文件 | 证明范围 | 不可据此推断 |
| --- | --- | --- | --- |
| 生产后端编译检查 | `tests/run-tests.sh` (`javac --release 17`) | 全部 `policy/*.java` 与 `hook/*.java` 对 API 102 + Android 37 `android.jar` 无警告编译通过 | Gradle 打包、R8 混淆或 ART 注入成功 |
| 策略决策单测 | `tests/PolicyTest.java` | gain 1–3、`gain 4` 透传、polite、sources、speech/usage/flags/身份门控、不可变快照与 `JsonSyntax` | 真实系统音频服务或第三方播放器响应 |
| 编解码与模糊测试 | `tests/CodecTest.java` | Schema 1 严格解码、越界/重复键/非法类型全盘降级、2000 组畸形输入鲁棒性 | `RemotePreferences` 跨进程同步与监听 |
| 模拟 Hook 链测试 | `tests/HookFlowTest.java` | 双 Hook 配对、`mFocusLossWasNotified` 语义、`APP_CALLBACK` ThreadLocal 隔离与嵌套恢复、安装回滚、写失败/读失败永久 disarm、原链异常仅传播一次 | 真实 ART Hook、生产 `PolicyRuntime` worker/PM/广播生命周期 |
| 诊断限频测试 | `tests/DiagnosticsTest.java` | 仅输出 `stage/class/rootcauseClass`、60s 限频、时钟回拨、异常吞没与环状 cause 防护 | Android `Log` / LSPosed 日志通道可用性 |
| 生产运行态单测 | `tests/PolicyRuntimeTest.java` | 真实生产 `PolicyRuntime` 状态机：开机服务未就绪与 `1s→16s` 退避、`RECEIVER` NPE 保留 `preferences`、30s 周期无闪烁原子替换、广播/偏好立即失效、代际防覆盖、60s 过期、单规则隔离与 `RULE_ISOLATED` 告警 | 真实 `system_server` AMS/PMS 交互与跨 ROM 冷启动时序 |
| Debug 遥测队列单测 | `tests/FocusTelemetryTest.java`、`tests/test_p0_tools.py` | `src/debug` 7 类白名单 JSONL 编码、RFC 8259 转义、单调 `seq`、有界队列满队非阻塞丢弃（`dropped`）、主机侧采集脱敏与 `P0-01`~`P0-10` 预言机对账 | 真机 `logcat` 缓冲区容量或真实音频焦点栈表现 |
| 客户端 Kotlin/JUnit 单测 | `app/src/test/`、`app/src/testDebug/` | `Snapshot` 往返与全部 6 种 `SnapshotError`、`BlockReason` 优先级、`Rule.customized`、`RepositoryRules` 校验与 O(N) 扫描/清理、`AppIconCache` 驱逐、`AppMemoriesSaver` 48 项 LRU 及 Debug 客户端诊断缓冲 | Android `PackageManager`/`SharedPreferences` 实机行为与 Compose 渲染 |
| UI 纯逻辑单测 | `tests/SourceSelectionTest.java`、`tests/RouteMotionTest.java` | 来源增删幂等/满额/共享 UID 拦截/末项防误空、路由拓扑与 LTR/RTL 符号方向 | Compose 渲染、触摸命中与动画帧率 |
| AOSP 离线断言 | `tests/verify-aosp.py` | API 32–36 公开 AOSP 源码方法/字段/调用契约 | OEM 魔改 ROM、API 37 或运行时兼容 |
| 源码与资源契约 | `tests/verify-ui.py`、`tools/verify_docs.py` | Modern Xposed API 102 元数据与安全红线、Release 遥测空桩隔离、路由/状态所有权、无探针/无额外权限、圆角/动效/图标结构、`src/main` 与 `src/debug` 中英资源与占位符对齐及文档链接有效性 | 视觉观感、大字体、TalkBack、RTL 或 Locale 实机切换 |
| APK 静态验包 | `tools/verify_apk.py` | ZIP/CRC、二进制清单权限校验、Modern Xposed 元数据、入口类无参构造、无框架/旧版 API 打包、无历史探针残留、Release 严格零 `FocusTelemetry`/`ui/debug`/`FW_P0_V1` 残留（Debug 变体显式 `--allow-debug-telemetry`）、原生库仅含 `libandroidx.graphics.path.so` | 设备安装兼容、运行稳定性与真实听感 |

---

## 5. 各 API 须执行的真机回归矩阵

以下场景需在 API 32–37 分别验证；API 37 须先验证默认透传，再在明确实验条件下单独评估，结果不得外推为稳定支持。可使用编译期隔离的 Debug P0 采集包与主机脚本执行标准化采集与预言机对账，操作步骤见 **[DEBUG_TELEMETRY.md](DEBUG_TELEMETRY.md)**。

| 回归场景 | 必须核对的不变量 | 当前状态 |
| --- | --- | --- |
| 总开关关闭、无规则、无效配置、过期快照 | 与系统基线一致，无旧策略残留 | API 36 有部分未启用/默认策略对照；其余未测 |
| `gain 1` (`GAIN`) 的 system / ignore / polite | 仅允许配对跳过 loss；请求与 abandon/death 保持原链 | API 36 `preview.3` 有单机 Spotify/B站日志证据；`v2.0.0` 及实际听感待测 |
| `gain 2` (`TRANSIENT`) 的 system / ignore | 仅对普通媒体生效，不越过安全路径 | 全部未测 |
| `gain 3` (`MAY_DUCK`) 的 `SYSTEM` / `IGNORE` / `APP_CALLBACK` | 区分系统 duck、正常回调、播放器暂停或无响应 | 全部未测 |
| `gain 4` (`EXCLUSIVE`) 任一方或 incoming 出现 | 即使开启 polite 与 ignore 仍一律透传 | 全部未测 |
| 通话、VoIP、闹钟、导航、voice、speech | 始终保留系统优先级与安全处理 | 全部未测 |
| `forceDuck`、焦点锁、外部 AudioPolicy / duck 策略 | 完整透传；不误触内层 Ticket | 全部未测 |
| 已失焦、fade limbo、直接/延迟内层调用 | 不恢复旧失焦，不撤销已有 fade，不误配对 | 全部未测 |
| `targetSdk >= 35` 后台无 FGS / 顶部 / 具备 FGS | 原请求资格与拒绝/延迟语义完整保留（API 35/36 重点） | 全部未测 |
| 当前用户、次用户、同 UID、跨用户、共享 UID | 完整 UID 校验准确，模糊身份保守拒绝 | 全部未测 |
| 包增删改、应用卸载、用户停止/删除/解锁 | 广播失效、30s 无闪烁刷新、60s 过期与单规则失效隔离行为 | 全部未测 |
| 请求交错、嵌套、异常、进程死亡、`abandon` | 原链执行一次、Ticket 清理、栈生命周期正常 | 全部未测 |
| 签名不符、安装半途失败、运行期契约失败 | 原子回滚 / 永久 disarm 透传，无 `system_server` 崩溃 | 全部未测 |
| 开机冷启动与 `RECEIVER` 注册恢复 | 验证服务就绪探测与 `1s→16s` 退避修复后是否消除首次 NPE 并缩短恢复时延 | 已有代码修复与单测，待跨 ROM 实机复测 |
| 扬声器 / 有线 / USB / 蓝牙及 DSP 共存 | 无新增路由、PCM、volume、音效会话干预 | 全部未测 |
| ARMv7a（32 位）设备与独立包安装 | ABI 匹配、UI 渲染与 Hook 正常 | 全部未测 |

---

## 6. 结果记录规范与不支持边界

提交真机验证或 Issue 反馈时，建议记录：
- Android 版本 / API、ROM 与 Build Fingerprint、LSPosed 与框架 API 版本、FocusWeave 版本号与 ABI 包；
- 涉及双方的包名、完整 UID、`targetSdk`、AudioAttributes（usage / contentType / flags）、gain 类型、输出路由、规则配置与复现步骤；
- 若涉及 DSP，按“无模块基线 / 仅 FocusWeave / 仅 DSP / 两者共存”四组对照记录，并在分享日志前移除私密信息（曲目、媒体 URL、Token、私钥等）。

**明确不在支持范围内**：
- 外部 `AudioPolicy` / AAOS 车机策略；
- 以 `APP_CALLBACK` 实现精确百分比音量控制（回调后播放器可能暂停或无响应）；
- 对共享 UID、系统/isolated UID、特殊 usage/flags 或 `GAIN_TRANSIENT_EXCLUSIVE` 绕过安全门；
- 通过新增 `requestAudioFocus` Hook、伪造 `GRANTED`、音量补偿或修改 PCM/native 层规避 OEM ROM 差异。

具体焦点策略设计见 [AUDIO_FOCUS_DESIGN.md](AUDIO_FOCUS_DESIGN.md)，DSP 职责边界与共存待测项见 [DSP_COMPATIBILITY.md](DSP_COMPATIBILITY.md)。
