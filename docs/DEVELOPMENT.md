# FocusWeave 开发、构建与发布手册

> 本文档面向开发者与项目维护者，说明工具链版本、本地构建、离线测试套件、APK 静态验包、跨平台注意事项以及安全发版流水线。

---

## 1. 固定工具链与依赖基线

当前仓库在 [`build.gradle`](../build.gradle)、[`app/build.gradle`](../app/build.gradle)、[`gradle/wrapper/gradle-wrapper.properties`](../gradle/wrapper/gradle-wrapper.properties) 与 [`settings.gradle`](../settings.gradle) 中固定以下版本：

| 工具 / 依赖 | 固定版本 | 说明 |
| --- | --- | --- |
| JDK / Bytecode Target | `21` / `Java 17` | 编译宿主建议 JDK 21；Java 与 Kotlin 字节码目标均为 JVM 17 |
| Gradle Wrapper | `9.5.0` | `gradle.properties` 配置 `-Xmx2048m`、`workers.max=2` |
| Android Gradle Plugin | `9.3.1` | `android.builtInKotlin=false`、`android.newDsl=false` |
| Kotlin / Compose Compiler | `2.4.21` | `kotlin-stdlib`、`kotlin-android`、`plugin.compose` 对齐版本 |
| Android SDK / Build Tools | `compileSdk 37` / `36.0.0` | `minSdk 32`、`targetSdk 37`；构建工具使用 `36.0.0` |
| Compose UI / Foundation | `1.12.0` | 配套 `activity-compose 1.10.1`、`core-ktx 1.16.0` |
| Compose Material 3 | `1.5.0` | 使用公共 `MaterialExpressiveTheme` 与 `motionScheme` |
| `io.github.libxposed` | `102.0.0` | `api` 为 `compileOnly`，`service` 与 `interface` 锁定于 `vendor/maven/` |

- **Vendored libxposed 工件**：`vendor/maven/` 内保存了 `api`、`service`、`interface` `102.0.0` 的 AAR 与 POM 元数据，校验和记录在 [THIRD_PARTY_NOTICES.md](../THIRD_PARTY_NOTICES.md)。其余 AndroidX / Kotlin 依赖在首次本地构建时从 `google()` 与 `mavenCentral()` 解析。
- **官方历史构建环境说明**：`v2.0.0` 发布包在 Android ARM64 宿主上的 **Eta Debian chroot** 环境中完成编译（部分官方 x86_64 Android 工具经 QEMU 包装运行，仅属构建宿主环境，不是 APK 运行依赖；不宣称双构建字节级可复现）。

---

## 2. 本地构建与产物说明

确保本地已配置 JDK 21、Android SDK 37 与 Build Tools `36.0.0`（可通过 `ANDROID_HOME` 或 `local.properties` 指定 `sdk.dir`）：

```sh
# 1. 构建未签名独立 Release ABI APK + Debug Lint 检查
./gradlew :app:assembleRelease :app:lintDebug

# 2. 若需本地调试包
./gradlew :app:assembleDebug
```

Windows PowerShell 下将 `./gradlew` 替换为 `.\gradlew.bat`。

### ABI 拆分产物说明

`app/build.gradle` 启用了 `splits.abi`（`include 'arm64-v8a', 'armeabi-v7a'`，`universalApk false`）：
- `:app:assembleRelease` 会在 `app/build/outputs/apk/release/` 下输出两个独立的未签名 APK（分别仅打包对应架构的 UI 原生依赖 `libandroidx.graphics.path.so`）。
- 这是**构建期按架构生成的独立安装包**，用户只需任选其一安装，并非安装时需组合安装的 Split APK。
- 仓库不包含任何签名密钥或 Keystore 文件（`.jks` / `.keystore` / `.signing/` 均已列入 `.gitignore`）。

---

## 3. 自动化测试与静态验证套件

仓库测试与验收分为 4 个独立层级，**每一层级只证明其自身边界，不互相替代**：

### 3.1 纯 JDK 后端、编解码、模拟 Hook 与 UI 逻辑测试

```sh
# Linux / macOS / Git Bash：通过 ANDROID_JAR 指定本地 Android 37 android.jar
ANDROID_JAR="$ANDROID_HOME/platforms/android-37.0/android.jar" sh tests/run-tests.sh
```

`tests/run-tests.sh` 在不依赖 Gradle 和真机的情况下依次执行：
1. **生产源码编译检查**：用 `javac -proc:none --release 17 -Xlint:all,-classfile` 对 `policy/*.java` 与 `hook/*.java` 针对 `libxposed api 102` + `android.jar` 全量编译；
2. **`PolicyTest`**：纯 JDK（无 `android.jar`、无 `org.json`）验证安全门、gain 1–4、polite、sources、不可变快照与 `JsonSyntax`；
3. **`CodecTest`**：使用锁定 SHA-256 的 `tests/lib/android-json-0.0.20131108.vaadin1.jar` 验证 Schema 1 严格解码与 2000 组畸形 JSON 模糊测试；
4. **`HookFlowTest` & `DiagnosticsTest`**：使用 `tests/fixtures/` 模拟 `FocusRequester` / `MediaFocusControl` 与测试替身 `PolicyRuntime`，验证双 Hook 链、安装回滚、写/读失败永久 disarm、异常单次传播及 60 秒限频日志；
5. **`SourceSelectionTest` & `RouteMotionTest`**：纯 Java 验证来源增删防误空及路由拓扑与 RTL 方向符号；
6. **`tests/verify-aosp.py`**：对 `tests/aosp/` 中的 API 32–36 官方源码快照执行离线结构断言。

### 3.2 离线 AOSP 源码断言（跨平台可直接运行）

```sh
python3 tests/verify-aosp.py
```

### 3.3 UI 源码与双语资源契约检查

```sh
python3 -E tests/verify-ui.py
```

校验路由/状态所有权、无探针与权限冻结、圆角/动效/退场隔离接线、自适应图标结构、中英双语资源键与占位符完全对齐，以及 `tests/ui-frozen-contract.json` 中的基准文件哈希。

> [!WARNING]
> **Windows 开发者注意事项**：
> 1. 当前仓库尚未配置 `.gitattributes` 锁定 LF 行尾；在 Windows 上若开启了 `core.autocrlf=true`，克隆后 `tests/ui-frozen-contract.json` 的逐字节 SHA-256 校验会因 CRLF 转换而失败。建议在克隆或本地校验时使用 `git clone -c core.autocrlf=false ...`，或在 WSL / Linux 环境下运行 `tests/run-tests.sh` 与 `tests/verify-ui.py`。
> 2. 在中文 Windows 控制台运行 Python 脚本时，建议设置 `PYTHONUTF8=1`（`python -X utf8 tests/verify-ui.py`），避免默认 GBK 编码读取中文 XML/源码出错。
> 3. `tests/run-tests.sh` 为 POSIX Shell 脚本且类路径分隔符使用 `:`，在 Windows 上建议通过 WSL 运行。

### 3.4 最终 APK / DEX 静态验包

对签名或未签名 APK 执行静态字节码与元数据核验（**须保持 Python 断言开启，勿传 `-O`**）：

```sh
python3 tools/verify_apk.py path/to/FocusWeave-v2.0.0-arm64-v8a.apk path/to/FocusWeave-v2.0.0-armeabi-v7a.apk
```

校验内容包括：ZIP 成员无重复且无路径穿越、ZIP CRC 完整、`META-INF/xposed/{java_init.list,scope.list,module.prop}` 严格匹配、`assets/xposed_init` 不存在、解析全部 `classes*.dex` 确认 `FocusModule` 继承 `XposedModule` 且具公开无参构造、无 `libxposed/api` 或 `de/robv/android/xposed` 类被误打包、无历史临时探针类或字符串残留、原生库仅允许 `libandroidx.graphics.path.so`。

---

## 4. 安全发版流程（本地签名 + Draft-First Workflow）

为了确保**签名私钥永不进入 Git 仓库或 GitHub Actions**，仓库在 [`.github/workflows/publish-release.yml`](../.github/workflows/publish-release.yml) 实现了严格的本地签名 + 哈希校验发布机制：

1. **源码打标**：在已通过全量测试、Lint 与审核的源码提交上创建正式版本 Tag（如 `v2.0.0`），正式 Tag 始终指向源码提交，而非包含二进制 APK 的传输提交。
2. **本地签名与验包**：在离线/本地环境用项目发布证书签名两个独立 ABI APK（保持 16 KB zip 对齐与签名连续性），运行 `tools/verify_apk.py` 确认全部静态检查通过，并生成：
   - `release-bundle/FocusWeave-<tag>-arm64-v8a.apk`
   - `release-bundle/FocusWeave-<tag>-armeabi-v7a.apk`
   - `release-bundle/RELEASE_NOTES.md`
   - `release-bundle/SHA256SUMS`
   - `release-bundle/build-receipt.json`
   - `release-bundle/publication.json`（含 `tag`、`source_commit` 40 位哈希与上述 5 个文件的精确 `sha256` 映射）
3. **临时传输分支触发发布**：将 `release-bundle/` 推送至临时分支 `release-bundles/<tag>`。GitHub Actions 会自动执行：
   - 严格校验 `release-bundle/` 文件集合精确匹配且无符号链接；
   - 校验全部文件 `sha256` 与 `publication.json` 及 `SHA256SUMS` 完全一致；
   - 调用 GitHub API 核验正式 Tag 所指向的 Commit 精确等于 `source_commit`；
   - 拒绝覆盖同名已存在的 Release；
   - 先创建 `--draft` Release → 上传 2 个 APK + `SHA256SUMS` + `build-receipt.json` → 转为正式公开 Release。
4. **收尾清理**：确认公开 Release 资产散列一致后，删除临时的 `release-bundles/<tag>` 传输分支。

---

## 5. 代码贡献约定

- **保持职责边界**：UI 变更、焦点策略变更、权限/契约变更尽量拆分为小而独立的 PR，避免混改。
- **不扩大非目标面**：不引入新的系统权限、不 Hook `requestAudioFocus`、不触碰音频挂载/PCM/音量/DSP 层、不重新引入可运行的探针代码。
- **分层如实汇报验证**：提交 PR 时分别写明“源码/JDK 单测”“APK 静态验包”“真机实测（附 ROM/API/包名）”三类结果，不以其中一层代替另一层。
