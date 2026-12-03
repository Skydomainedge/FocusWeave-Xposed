# FocusWeave Debug 专用 P0 实机信息采集与分析手册

**简体中文** · [English](../en/DEBUG_TELEMETRY.md)

> 本文档为 FocusWeave（焦点织控）Debug 变体 P0 真机回归采集与自动化对账的正式操作手册。  
> **核心铁律**：采集能力**严格按编译期变体隔离在 `app/src/debug/`**；**Release APK 100% 零遥测类、零探针字符串、零热路径额外指令**，并由 [`tools/verify_apk.py`](../../tools/verify_apk.py) 默认严格模式强制门禁。

---

## 1. 架构与安全红线

### 编译期变体隔离（`src/debug` vs `src/release`）

| 组件 | `app/src/release/`（正式发布） | `app/src/debug/`（P0 实机采集） |
| --- | --- | --- |
| 后端观测桩 `FocusTelemetry.java` | `static final boolean ENABLED = false;` + 全空静态方法；经 `javac` 常量折叠与 R8 裁剪后 **Release DEX 零类、零字符串残留** | `static final boolean ENABLED = true;` + 容量 `512` 的非阻塞 `ArrayBlockingQueue` + 最低优先级守护线程 `FocusWeave-p0log` 异步输出 `FW_P0_V1` JSONL 至 `Log.d("FocusWeaveP0", ...)` |
| 客户端只读面板 `DebugTelemetryBridge.kt` | `const val DEBUG_TELEMETRY_UI_ENABLED = false` + 空桩；Release DEX 零 Debug UI 类与资源 | 概览页底部新增默认折叠的「P0 实机采集诊断（仅 Debug）」只读面板，展示应用侧状态/事件环形缓冲并提供剪贴板一键复制 |
| 权限清单 | 仅 `android.permission.QUERY_ALL_PACKAGES` | 仅 `android.permission.QUERY_ALL_PACKAGES`（**零新增权限**，无 `READ_LOGS`、无网络/存储权限） |

### 五条硬性红线

1. **Release 零污染**：[`app/proguard-rules.pro`](../../app/proguard-rules.pro) 明确不保留 `FocusTelemetry`，[`tools/verify_apk.py`](../../tools/verify_apk.py) 默认严格模式拦截任何 `FocusTelemetry`、`ui/debug/`、`FocusWeaveP0`、`FW_P0_V1`、`FocusWeave-p0log` 残留；[`release.yml`](../../.github/workflows/release.yml) 永远只构建并严格校验纯净 Release APK。
2. **只读被动观测（Zero Behavioral Drift）**：采集代码仅观测已有决策输入与输出，不改变 `FocusPolicy.evaluate()`、`FocusModule` 返回值、`mFocusLossWasNotified` 写入、`ExceptionMode.PASSTHROUGH` 或任何异常传播语义。
3. **热路径零阻塞**：音频焦点线程只做 `ArrayBlockingQueue.offer()` 内存入队；满队直接丢弃并递增 `dropped`，永不阻塞、永不抛异常、永不在焦点锁内做 I/O 或 `Log`。
4. **隐私最小化白名单**：严格仅采集包名、UID、音频属性数值枚举（`usage` / `contentType` / `flags` / `gain`）、策略 `revision` 与决策枚举；**严禁采集**曲目名、媒体标题、URL、`clientId`、异常消息正文、通知正文、账号、Token 或私钥。
5. **沙箱边界透明**：`system_server` 进程与 App 进程受 Android 沙箱隔离。系统侧 7 类 Hook 事件通过 `logcat`（Tag `FocusWeaveP0`）由主机 `adb` 采集；Debug App 内只读面板仅展示本侧已授权持有的设备/快照/同步状态与常用命令复制，不执行 `ProcessBuilder` / `Runtime.getRuntime` / `ACTION_SEND`。

---

## 2. 结构化事件 Schema（`FW_P0_V1`）

每条 `logcat` 日志以 `FocusWeaveP0`（Debug 级）输出单行 JSON：`FW_P0_V1 {...}`。

### 公共信封字段

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `v` | `int` | 固定为 `1` |
| `seq` | `long` | 单消费者线程单调递增序号（用于检测 `logcat` 丢行；设备重启归 `1`） |
| `monoMs` | `long` | `SystemClock.elapsedRealtime()` 单调时间戳（毫秒） |
| `sdk` | `int` | `Build.VERSION.SDK_INT` |
| `event` | `string` | 7 类白名单事件枚举之一 |
| `dropped` | `long` | 截至当前因队列满而丢弃的事件累计值（正常应恒为 `0`） |

### 七类白名单事件

| `event` | 触发点 | 核心字段 | 对应 P0 场景 |
| --- | --- | --- | --- |
| `HOOK_INSTALL` | `FocusModule.onSystemServerStarting` | `ok`, `profile`, `stage`, `errClass`, `rootCause` | P0-01（API 32–37 契约与回滚） |
| `BOOT_READINESS` | `PolicyRuntime.reload` | `ready`, `retryIdx`, `delayMs`, `prefsKept`, `stage`, `errClass` | P0-01（冷启动服务就绪与 `1s→16s` 退避） |
| `POLICY_REFRESH` | `PolicyRuntime.reload` 完成 | `trigger` (`INVALIDATE`/`PERIODIC`/`BOOT_RETRY`), `status`, `rev`, `enabled`, `exp37`, `identities`, `activeRules`, `skippedRules`, `durationMs`, `liveKept` | P0-02、P0-03 |
| `RULE_ISOLATED` | `PolicyRuntime.reload` | `rev`, `activeRules`, `skippedRules` | P0-03（单规则失配隔离） |
| `FOCUS_EVAL` | `FocusModule.fromGain` | `rev`, `sdkAllowed`, `incomingGain`, `forceDuck`, `externalPolicy`, `loser{pkg,uid,usage,ct,gain,flags,aFlags,loss,limbo}`, `winner{pkg,uid,usage,ct,gain,flags,aFlags}`, `action`, `reason`, `outcome` (`KEEP_FALSE`/`CALLBACK_TICKET`/`PROCEED`) | P0-04 ~ P0-09 |
| `CALLBACK_INNER` | `FocusModule.frameworkLoss` | `ticketMatched`, `focusLoss`, `forceDuck`, `loserLoss`, `external`, `outcome` (`BYPASS_DUCK_FALSE`/`PROCEED`) | P0-06（`APP_CALLBACK` 配对与防串扰） |
| `DISARM` | `FocusModule.disarm` | `stage`, `errClass`, `rootCause` | 异常永久 fail-open 透传 |

---

## 3. 实机采集与 Agent 自动对账流程

### 3.1 获取 Debug P0 采集包

- **方式 A（推荐）**：从 GitHub Actions 最新全绿的 `CI` 运行页下载 `focusweave-ci-apks-<run>` 制品中的 `app-arm64-v8a-debug.apk`（或 `app-armeabi-v7a-debug.apk`）。
- **方式 B（本地编译）**：
  ```sh
  ./gradlew :app:assembleDebug
  python3 tools/verify_apk.py --allow-debug-telemetry app/build/outputs/apk/debug/app-arm64-v8a-debug.apk
  ```
- 安装到测试机并在 LSPosed 中仅勾选 `system` 作用域（注意：Debug 包签名与 Release 正式包不同，安装前请先备份/卸载异签名版本；验证完毕后务必换回纯净 Release 包）。

### 3.2 主机采集（`tools/collect_p0_log.py`）

零第三方依赖（仅 Python 3 标准库），跨 Windows / Linux / macOS 可直接运行：

```sh
# 1. 冷启动场景（P0-01，切勿加 --clear-logcat，设备重启完成后尽早执行）
python3 tools/collect_p0_log.py --scenario P0-01 --duration 60

# 2. 30 秒周期刷新无闪烁（P0-02，建议采集 75 秒以上覆盖至少 2 次 PERIODIC）
python3 tools/collect_p0_log.py --scenario P0-02 --clear-logcat --duration 80

# 3. 交互式场景采集（P0-03 ~ P0-09，手动操作完毕后按 Ctrl+C 结束）
python3 tools/collect_p0_log.py --scenario P0-06 --clear-logcat

# 4. DSP 四组对照（P0-10）
python3 tools/collect_p0_log.py --scenario P0-10 --label dsp-coexist --clear-logcat
```

采集输出默认保存至 `p0-artifacts/<timestamp>-<device>-<scenario>/`（已加入 [`.gitignore`](../../.gitignore)，严禁提交真机日志入库），包含：
- `env.json`：脱敏设备指纹与 FocusWeave 版本/调试标志/权限列表；
- `events.jsonl`：结构化 `FW_P0_V1` 事件流（内置可疑密钥/Token 模式扫描拦截）；
- `audio_focus_before.txt` / `audio_focus_after.txt`：仅提取 `dumpsys audio` 中的 AudioFocus 栈与策略片段（剔除无关通知/媒体元数据并脱敏蓝牙 MAC）；
- `raw_focusweave.log`：`FocusWeave` Tag 常规安装/错误诊断行。

> [!TIP]
> 在测试机上也可打开 Debug 版 FocusWeave → 概览页底部展开「P0 实机采集诊断（仅 Debug）」，一键复制应用侧状态 JSON（`p0-client-snapshot/v1`）或 `adb` 命令，辅助定位配置同步与权限边界问题。

### 3.3 自动对账与报告生成（`tools/analyze_p0_session.py`）

```sh
# 针对采集目录自动生成 <session_dir>/p0-regression-report.md
python3 tools/analyze_p0_session.py p0-artifacts/<session_dir>

# 严格门禁模式（任意丢行、dropped>0、DISARM、安全门预言机违例或场景 FAIL 时返回非零退出码）
python3 tools/analyze_p0_session.py p0-artifacts/<session_dir> --strict --json-out summary.json
```

分析脚本自动执行三层校验：
1. **流完整性检查**：`malformedLines == 0`、`maxDropped == 0`、`seq` 严格连续（自动识别重启归 `1` 边界）、`DISARM == 0`；
2. **策略安全门预言机对账**：逐条复核 `FOCUS_EVAL` 与 `CALLBACK_INNER`，一旦出现 `forceDuck` / `externalPolicy` / `gain == 4` / 同 UID / 跨用户 / speech / 非媒体 usage / 未配对 `CALLBACK_INNER` 发生误放行或误改写，立即标为 **Critical Oracle Violation**；
3. **P0-01 ~ P0-10 自动切片判定**：按 [COMPATIBILITY.md](COMPATIBILITY.md) 的 P0 回归矩阵输出结构化 Markdown 报告，可直接交由维护者或 AI Agent 审阅定界。

---

## 4. P0-01 ~ P0-10 回归场景清单

| 场景 ID | 测试目标 | 关键操作 | 预期自动化不变量 |
| --- | --- | --- | --- |
| **P0-01** | 冷启动与 `RECEIVER` 退避 | 开启总开关与规则后重启设备，开机即采集 | `HOOK_INSTALL.ok=true`；若遇服务未就绪则 `prefsKept=true`、退避属 `{1,2,4,8,16}s` 且快速恢复 `POLICY_REFRESH.status=READY` |
| **P0-02** | 30s 周期刷新无闪烁 | 保持播放 75s+ 并穿插焦点竞争 | 连续 `≥ 2` 次 `trigger=PERIODIC` 的 `POLICY_REFRESH` 满足 `status=READY`、`liveKept=true`，无 `DISABLED_EMPTY` 闪烁 |
| **P0-03** | 单规则失效隔离 | 配置应用 A、B 后卸载/停用 A，验证 B 焦点行为 | `RULE_ISOLATED` 与 `POLICY_REFRESH(status=READY, skippedRules>=1, activeRules>=1)`，应用 B 仍正常 `KEEP_FALSE` |
| **P0-04** | Gain 1（永久失焦与礼让） | 测受保护 `ignoreGain`、主动 `polite` 及对照组 | 命中组 `INCOMING_KEEP` / `OUTGOING_KEEP` → `KEEP_FALSE`；对照组 `PROCEED` |
| **P0-05** | Gain 2（短暂打断） | 触发 `AUDIOFOCUS_GAIN_TRANSIENT` 音频与对照 | 开启 `ignoreTransient` → `KEEP_FALSE`，未开启 → `PROCEED` |
| **P0-06** | Gain 3 压低三策略矩阵 | 分别设为 `SYSTEM` / `IGNORE` / `APP_CALLBACK` | `SYSTEM` → `PROCEED`；`IGNORE` → `KEEP_FALSE`；`APP_CALLBACK` → `CALLBACK_TICKET` 后紧随 `CALLBACK_INNER(ticketMatched=true, outcome=BYPASS_DUCK_FALSE)`，且无非配对误改 |
| **P0-07** | Gain 4 独占透传 | 触发 `GAIN_TRANSIENT_EXCLUSIVE`（如录音/语音输入） | 即使开启规则与 `polite`，一律 `INVALID_GAIN_EXCLUSIVE` + `PROCEED` |
| **P0-08** | 安全门全量验证 | 实测来电、闹钟、导航、`SPEECH`、`forceDuck`、同 UID | 全部 `Action.SYSTEM` + `PROCEED` |
| **P0-09** | Android 15–16 后台 FGS 资格 | 在 API 35–36 复核 `targetSdk>=35` 后台无 FGS 请求 | 上游 `AudioService` 保持原拒绝语义，结合 `audio_focus_*.txt` 人工核对 |
| **P0-10** | DSP 共存四组对照 | 按 [DSP_COMPATIBILITY.md](DSP_COMPATIBILITY.md) 执行四组对照 | 全程零 `DISARM`、无 `audioserver` 重启、结合实际听感完成签收 |

---

## 5. Release 零泄漏复核命令

发版或合入前务必执行以下默认严格模式验包（禁止传 `--allow-debug-telemetry`，且禁止传 Python `-O`）：

```sh
./gradlew :app:assembleRelease
python3 tools/verify_apk.py \
  app/build/outputs/apk/release/app-arm64-v8a-release-unsigned.apk \
  app/build/outputs/apk/release/app-armeabi-v7a-release-unsigned.apk
```

确认输出 JSON 中每个 Release APK 均报告 `"debug_telemetry": "absent_verified"`。
