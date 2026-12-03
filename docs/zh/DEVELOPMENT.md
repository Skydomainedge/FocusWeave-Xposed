# FocusWeave 开发、构建与发布手册

**简体中文** · [English](../en/DEVELOPMENT.md)

> 本文档面向开发者与项目维护者，说明工具链版本、本地构建、四层自动化测试、APK 静态验包以及 GitHub Actions CI/CD 云端签名发布流水线。

---

## 1. 固定工具链与依赖基线

当前仓库在 [`build.gradle`](../../build.gradle)、[`app/build.gradle`](../../app/build.gradle)、[`gradle/wrapper/gradle-wrapper.properties`](../../gradle/wrapper/gradle-wrapper.properties) 与 [`settings.gradle`](../../settings.gradle) 中固定以下版本：

| 工具 / 依赖 | 固定版本 | 说明 |
| --- | --- | --- |
| JDK / Bytecode Target | `21` / `Java 17` | 编译宿主建议 JDK 21；Java 与 Kotlin 字节码目标均为 JVM 17 |
| Gradle Wrapper | `9.5.0` | `gradle.properties` 配置 `-Xmx2048m`、`workers.max=2` |
| Android Gradle Plugin | `9.3.1` | `android.builtInKotlin=false`、`android.newDsl=false` |
| Kotlin / Compose Compiler | `2.4.21` | `kotlin-stdlib`、`kotlin-android`、`plugin.compose` 对齐版本 |
| Android SDK / Build Tools | `compileSdk 37` (`android-37.0`) / `37.0.0` | `minSdk 32`、`targetSdk 37`；`sdkmanager` 包名为 `platforms;android-37.0` 与 `build-tools;37.0.0` |
| Compose UI / Foundation | `1.12.0` | 配套 `activity-compose 1.10.1`、`core-ktx 1.16.0` |
| Compose Material 3 | `1.5.0` | 使用公共 `MaterialExpressiveTheme` 与 `motionScheme` |
| `io.github.libxposed` | `102.0.0` | `api` 为 `compileOnly`，`service` 与 `interface` 锁定于 `vendor/maven/` |

- **Vendored libxposed 工件**：`vendor/maven/` 内保存了 `api`、`service`、`interface` `102.0.0` 的 AAR 与 POM 元数据，校验和记录在 [THIRD_PARTY_NOTICES.md](../../THIRD_PARTY_NOTICES.md)。其余 AndroidX / Kotlin 依赖从 `google()` 与 `mavenCentral()` 解析。
- **跨平台行尾规范**：仓库根目录已配置 [`.gitattributes`](../../.gitattributes) 锁定全仓文本文件为 LF（仅 `*.bat` 使用 CRLF），Windows / Linux / macOS 克隆后行为一致。

---

## 2. 本地构建与产物说明

确保本地已配置 JDK 21、Android SDK `platforms;android-37.0` 与 `build-tools;37.0.0`（可通过 `ANDROID_HOME`、`ANDROID_SDK_ROOT` 或 `local.properties` 指定）：

```sh
# 1. 构建未签名独立 Release ABI APK + Debug Lint 检查
./gradlew :app:assembleRelease :app:lintDebug

# 2. 构建 Debug 包
./gradlew :app:assembleDebug
```

Windows PowerShell 下将 `./gradlew` 替换为 `.\gradlew.bat`。

### 条件发布签名（环境变量驱动）

[`app/build.gradle`](../../app/build.gradle) 通过环境变量条件挂载 `signingConfigs.release`：
- **未设置环境变量时**：自动回退为未签名 Release 构建（外部贡献者零门槛构建验证）。
- **同时提供全部 4 个环境变量时**：自动签名输出 `app-arm64-v8a-release.apk` 与 `app-armeabi-v7a-release.apk`：
  - `SIGNING_KEYSTORE_PATH`
  - `SIGNING_STORE_PASSWORD`
  - `SIGNING_KEY_ALIAS`
  - `SIGNING_KEY_PASSWORD`
- 若仅配置了其中部分环境变量或密钥文件不存在，Gradle 将直接失败阻断，防止静默产出未签名包。
- 仓库不包含任何签名密钥或 Keystore 文件（`*.jks` / `*.keystore` / `.signing/` / `*.pem` / `*.key` 均已列入 [`.gitignore`](../../.gitignore)）。

### ABI 拆分产物说明

`app/build.gradle` 启用了 `splits.abi`（`include 'arm64-v8a', 'armeabi-v7a'`，`universalApk false`）：
- `:app:assembleRelease` 会在 `app/build/outputs/apk/release/` 下输出两个独立安装包（分别仅打包对应架构的 UI 原生依赖 `libandroidx.graphics.path.so`）。
- 用户只需按设备架构任选其一安装，并非安装时需组合安装的 Split APK。

---

## 3. 四层自动化测试与静态验证套件

仓库测试与验收分为 4 个独立层级，**每一层级只证明其自身边界，不互相替代**，且已全部接入 [`.github/workflows/ci.yml`](../../.github/workflows/ci.yml)：

### 3.1 静态契约、AOSP 断言、P0 工具单测与文档链接检查

```sh
python3 -E tests/verify-aosp.py
python3 -E tests/verify-ui.py
python3 -E tests/test_p0_tools.py
python3 -E tools/verify_docs.py
```

- [`tests/verify-aosp.py`](../../tests/verify-aosp.py)：对 `tests/aosp/` 中的 API 32–36 官方源码快照执行离线结构断言。
- [`tests/verify-ui.py`](../../tests/verify-ui.py)：校验 Modern Xposed API 102 元数据（`scope.list=system`、`ExceptionMode.PASSTHROUGH`、无 `requestAudioFocus` Hook、无探针残留、单权限 `QUERY_ALL_PACKAGES`）、Release 编译期空桩隔离、路由与状态所有权、退场隔离、动效与圆角、自适应图标以及 `src/main` 与 `src/debug` 中英双语资源键与占位符 100% 对齐。
- [`tests/test_p0_tools.py`](../../tests/test_p0_tools.py)：校验主机侧 [`tools/collect_p0_log.py`](../../tools/collect_p0_log.py) 脱敏/过滤与 [`tools/analyze_p0_session.py`](../../tools/analyze_p0_session.py) 流完整性、安全门预言机及 `P0-01`~`P0-10` 判定逻辑。
- [`tools/verify_docs.py`](../../tools/verify_docs.py)：校验 `docs/zh/` 与 `docs/en/` 严格分离且 1:1 文件名对齐、禁止 `docs/` 根目录散落 `.md`，并检查活跃 Markdown 文档中的全部相对链接有效性。

### 3.2 纯 JDK 后端、编解码、模拟 Hook、Debug 遥测与 UI 逻辑测试

```sh
# Linux / macOS / Git Bash（自动探测 ANDROID_HOME / ANDROID_SDK_ROOT 下的 platforms/android-37.0/android.jar）
sh tests/run-tests.sh
```

如需手动指定路径，可通过 `ANDROID_JAR=/path/to/android-37.0/android.jar sh tests/run-tests.sh` 覆盖。`tests/run-tests.sh` 依次执行：
1. **生产与 Debug 后端双变体编译检查**：`javac -encoding UTF-8 -proc:none --release 17 -Xlint:all,-classfile` 分别针对 `src/release` 空桩与 `src/debug` 遥测实现编译全部 `policy/*.java` 与 `hook/*.java`；
2. **`PolicyTest`**：纯 JDK（无 `android.jar`、无 `org.json`）验证安全门、gain 1–4、polite、sources、不可变快照与 `JsonSyntax`；
3. **`CodecTest`**：使用锁定 SHA-256 的 `tests/lib/android-json-0.0.20131108.vaadin1.jar` 验证 Schema 1 严格解码与 2000 组畸形 JSON 模糊测试；
4. **`HookFlowTest` & `DiagnosticsTest`**：验证双 Hook 链、安装回滚、字段读写失败永久 disarm、异常单次传播及 60 秒限频日志；
5. **`PolicyRuntimeTest`**：直接运行生产 `PolicyRuntime` 状态机（确定性假时钟 / 调度器 / 系统桥），覆盖开机就绪检查与 `1s→16s` 指数退避、`RECEIVER` NPE 不销毁 `preferences`、30s 周期刷新无闪烁原子替换、变更/广播立即失效、代际防覆盖、60s 过期与时钟回拨及单规则安全隔离诊断；
6. **`FocusTelemetryTest`**：直接测试 `app/src/debug/.../FocusTelemetry.java` 的 7 类白名单 JSONL 编码、严格转义、单调 `seq`、有界队列满队非阻塞丢弃（`dropped` 递增）与隐私边界；
7. **`SourceSelectionTest` & `RouteMotionTest`**：纯 Java 验证来源增删防误空（含共享 UID 拦截）及路由拓扑与 RTL 方向符号；
8. **`tests/verify-aosp.py`**：复核离线 AOSP 结构契约。

### 3.3 Gradle 客户端 Kotlin/JUnit 单测、构建与 Lint 检查

```sh
./gradlew :app:testDebugUnitTest :app:assembleDebug :app:assembleRelease :app:lintDebug
```

- `:app:testDebugUnitTest` 采用纯 JVM JUnit + 仓库锁定 `android-json` JAR（零 Robolectric 开销），覆盖 `ModelsTest`（`Snapshot` 编解码往返、全部 6 种 `SnapshotError`、`BlockReason` 优先级、`Rule.customized`）、`FocusRepositoryRulesTest`（错误映射、`updateRule` 校验、O(N) 扫描分组、卸载/UID 变更清理与作用域分类）、`ClientBoundaryTest`（`AppIconCache` 包驱逐与 LRU、`AppMemoriesSaver` 48 项有界 LRU）及 `DebugClientLogTest`（Debug 客户端事件环形缓冲与脱敏诊断 JSON）。

### 3.4 最终 APK / DEX 静态验包与 16 KB 对齐校验

对 Release APK（默认严格零遥测模式）与 Debug 采集包（显式 `--allow-debug-telemetry`）分别执行静态字节码、权限、元数据与 16 KB 页对齐核验（**须保持 Python 断言开启，勿传 `-O`**）：

```sh
# Release APK：默认严格模式，0 容忍任何 Debug 遥测类或字符串残留
python3 tools/verify_apk.py path/to/FocusWeave-arm64-v8a.apk path/to/FocusWeave-armeabi-v7a.apk
"$ANDROID_HOME/build-tools/37.0.0/zipalign" -c -P 16 -v 4 path/to/FocusWeave-arm64-v8a.apk
"$ANDROID_HOME/build-tools/37.0.0/zipalign" -c -P 16 -v 4 path/to/FocusWeave-armeabi-v7a.apk

# Debug P0 采集包（仅 CI 与本地真机回归使用，绝不用于 release.yml）
python3 tools/verify_apk.py --allow-debug-telemetry app/build/outputs/apk/debug/app-arm64-v8a-debug.apk app/build/outputs/apk/debug/app-armeabi-v7a-debug.apk
```

[`tools/verify_apk.py`](../../tools/verify_apk.py) 校验：ZIP 成员无重复且无路径穿越、ZIP CRC 完整、二进制 `AndroidManifest.xml` 无违规权限扩张（仅保留 `QUERY_ALL_PACKAGES`）、`META-INF/xposed/{java_init.list,scope.list,module.prop}` 严格匹配、`assets/xposed_init` 不存在、解析全部 `classes*.dex` 确认 `FocusModule` 继承 `XposedModule` 且具公开无参构造、无 `libxposed/api` 或 `de/robv/android/xposed` 类被误打包、无历史临时探针残留、Release 包 100% 零 `FocusTelemetry`/`ui/debug`/`FocusWeaveP0`/`FW_P0_V1` 残留、原生库仅允许 `libandroidx.graphics.path.so`。

> Debug 专用 P0 实机信息采集与自动化对账工具（[`tools/collect_p0_log.py`](../../tools/collect_p0_log.py)、[`tools/analyze_p0_session.py`](../../tools/analyze_p0_session.py)）的详细操作步骤请参阅 **[DEBUG_TELEMETRY.md](DEBUG_TELEMETRY.md)**。

---

## 4. GitHub Actions CI/CD 与云端签名发布流水线

仓库已全面迁移至 **GitHub Actions** 双工作流，彻底告别本地 chroot 手工构建与临时二进制传输分支：

- **持续集成 [`.github/workflows/ci.yml`](../../.github/workflows/ci.yml)**：在每次向 `master` 推送、提 PR 或手动触发时，自动安装 `platforms;android-37.0` 与 `build-tools;37.0.0`，串联执行全部四层验证并上传测试 APK 与 Lint 报告制品。
- **云端签名发布 [`.github/workflows/release.yml`](../../.github/workflows/release.yml)**：支持推送版本 Tag（`v*.*.*`）自动发布或 `workflow_dispatch` 手动演练/发布。

### 4.1 仓库 Secrets 配置规范

在 GitHub 仓库 **Settings → Secrets and variables → Actions** 中配置以下 Secrets（签名私钥严禁写入仓库或打印至日志）：

| Secret 名称 | 必需性 | 说明 |
| --- | --- | --- |
| `SIGNING_KEYSTORE_BASE64` | 正式发布必需 | Base64 编码的发布 Keystore（`.jks` / `.p12`），仅在构建步骤临时解码至 `$RUNNER_TEMP`（权限 `0600`），构建结束后立即通过 `shred -u`（及 `if: always()` 步骤）擦除 |
| `SIGNING_STORE_PASSWORD` | 正式发布必需 | Keystore 密码 |
| `SIGNING_KEY_ALIAS` | 正式发布必需 | 签名密钥别名 |
| `SIGNING_KEY_PASSWORD` | 正式发布必需 | 签名密钥密码 |
| `SIGNING_CERT_SHA256` | 可选（强烈推荐） | 64 位十六进制发布证书 SHA-256 指纹（可含冒号或空格）；配置后发布流水线会强制核对 `apksigner verify --print-certs` 输出，防止误配证书破坏覆盖安装连续性 |

### 4.2 发布与演练流程

1. **无密钥手动演练（Dry-Run）**：在 Actions 页面手动触发 `Release` 工作流并保持 `publish=false`；即使尚未配置签名 Secrets，也会执行全量门禁、未签名编译、`verify_apk.py` 与 16 KB 对齐校验并上传演练制品，不会创建 GitHub Release。
2. **正式版本发版**：
   - 更新 [`app/build.gradle`](../../app/build.gradle) 的 `versionCode` / `versionName`、[`CHANGELOG.md`](../../CHANGELOG.md) 以及可选的 `docs/releases/v<version>.md`；
   - 推送与 `versionName` 严格匹配的源码 Tag（如 `git tag -s v2.1.0 && git push origin v2.1.0`）；
   - `release.yml` 自动完成：校验 Tag 格式与 `versionName` 一致且不覆盖已有 Release → 全量门禁（静态契约 + 纯 JDK 单测 + Lint）→ 临时解码 Keystore 并签名编译双 ABI Release APK → 立即擦除临时密钥 → `verify_apk.py` + `zipalign -c -P 16 -v 4` + `apksigner verify --verbose --print-certs`（与可选指纹锁定）→ 生成 `build-receipt.json` 与 `SHA256SUMS` → Draft-First 创建 Release 并上传全部校验资产后转正发布。

---

## 5. 代码贡献约定

- **保持职责边界**：UI 变更、焦点策略变更、权限/契约变更尽量拆分为小而独立的 PR，避免混改。
- **不扩大非目标面**：不引入新的系统权限、不 Hook `requestAudioFocus`、不触碰音频挂载/PCM/音量/DSP 层、不重新引入可运行的探针代码。
- **分层如实汇报验证**：提交 PR 时分别写明“源码/JDK 单测”“APK 静态验包”“真机实测（附 ROM/API/包名）”三类结果，不以其中一层代替另一层。
