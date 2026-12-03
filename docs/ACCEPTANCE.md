# preview.8 单语言命名验收边界

本次为资源文案增量：app_name中文/英文单语言，fw_brand引用app_name，普通中文分组不再重复incoming/outgoing或标题GAIN/TRANSIENT。新增资源契约7项，总1005项；JDK断言2320保持。最终测试/构建/签名/资源打包验收结果见同次build-receipt.json。

全部生产Java/Kotlin、Manifest/META、权限、动画/图标和数据层冻结，app/build.gradle只改版本20007/preview.8。Debug/R8/Lint、全部DEX无probe、同签名、构建输出散列/ZIP成员和资源表alias检查另验。

本轮没有自动安装或切换系统/应用locale，Launcher/LSPosed缓存名称刷新及中文/英文实际屏幕仍NOT RUN。没有新增App语言设置页；跟随Android现有资源配置。新版本音频也未重验，既有启动receiver NPE未修。
