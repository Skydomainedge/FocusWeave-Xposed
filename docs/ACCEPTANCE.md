# v2.0.0 首个正式 Release：验收边界

发布版本为2.0.0/versionCode20008，建立在preview.8现有功能上，生产Java/Kotlin、scope system及权限不变；只调整版本和原生UI依赖的ABI打包。分别输出arm64-v8a与armeabi-v7a独立APK，无universal/x86包。两者同版本同证书，任选一个安装。

## 必需验证

原2320个JDK断言和1005项UI源码资源检查、Debug与R8 Release/Lint、两个ABI包全部DEX/现代入口/无probe/Manifest、仅对应ABI的libandroidx.graphics.path.so、同预览版证书、签名及16KB zip对齐、输出清单和SHA256校验。准确执行结果以本次build-receipt.json和独占构建目录日志为准。build.gradle的ABI拆分是构建配置，不是安装时多split组合。

## 已知边界

正式Release是版本发布状态，不是宣称所有设备/安全场景已稳定认证。既有preview.3仅单机Spotify/B站普通GAIN核心路径有证据；v7a真机、跨ROM、电话/闹钟/VoIP、duck/callback、DSP共存、UI动效/locale切换仍未完整验收。API37默认透传，实验选项不代表已验证兼容。receiver开机注册曾一次NPE约30秒后恢复，根因未修。

本轮未自动安装、修改设备规则、改框架scope或重启；未双独立构建比较二进制，不宣称严格可复现。APK沿用项目先前证书，私钥不提交、不上传至GitHub Actions。

## 发布方式

SSH Deploy key只能推送Git，不能直接调用Releases API。仓库workflow在临时release-bundles分支收到已签名、已验证的文件和来源commit/摘要后，用仓库GITHUB_TOKEN创建draft、上传指定资产、再发布。只有public API回读确认非draft且下载资产散列一致才报告成功。若Actions被禁用或无写权限，则停止于候选包/源码已准备，不冒称GitHub Release已发布。传输分支完成后删除；正式tag保留并指向源码提交，而不是包含APK的传输commit。
