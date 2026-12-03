> [!NOTE]
> **历史归档文件**（原 `docs/DEVICE_ACCEPTANCE.md`）：记录 `2.0.0-preview.3` 有探针版本的单机核心日志验收与探针拆除约束。当前兼容状态与全量待测矩阵请见 [COMPATIBILITY.md](../zh/COMPATIBILITY.md)。

# preview.3 设备日志有限核心验收

结论：允许依用户本轮指示进入下一版“只移除临时探针、保持现有焦点功能”的维护阶段；不认定全功能、实际听感或完整安全回归通过。后续Skill包更新后的UI规范化另作独立迭代，本次不做视觉重设计。

## 输入与完整性

设备OnePlus PJZ110 Android16 API36，system_server PID3284，安装preview.3/versionCode20002。探针窗口2026-12-02 21:41:16.247–21:56:16.193（Asia/Shanghai），LSPosed模块日志精确tag摘录191行，seq1–191连续，末行DROP=0，正常WINDOW_EXPIRED。

- probe-current.log SHA256：43cf09b5edf51d3f28d25d71f92864dce65d69b28ee4ddc3ed57ad84b00626e7
- audio-current.txt SHA256：97c1721ca78eb4fecfe99b58e4b93a372166c09e4df0ab5368db27a56208c040

当前logcat环形缓冲未命中该tag不等于无日志；以上来自持久LSPosed模块日志。仅保留本模块过滤记录，不归档其他模块全量日志。

## 已验证范围

- MODULE_LOAD isSystemServer=true、SYSTEM_START、INSTALL_OK各1；CONFIG_READY72次，已发布revision13至35的多次快照，身份映射678项。
- KEEP_COMMITTED11次：9次incoming Spotify受B站普通GAIN保护，2次outgoing Spotify请求时礼让B站。
- 9次独立PASS：5次SOURCE_MISMATCH、2次RULE_NOT_ENABLED、2次POLICY_DEFAULT；后续POST_RESULT不能重复算测试次数。
- KEEP全部gain1、loss0、limbo0、forceDuck=false、externalPolicy=false；原失焦链未执行标记明确。
- dumpsys的来源不匹配时间点与Spotify handleLoss吻合，支持这些情况确实交回系统；非无差别全局拦截。
- 无stage=INSTALL_FAIL、DISARM、SYSTEM_THROW；POST_RESULT内默认reason=DISARMED不是真正disarm事件，不能误判。

这证明该设备Spotify/B站普通媒体GAIN核心仲裁与正负对照有效。不能由KEEP推断两路实际听得到、音量正确或长期稳定。

## 已恢复但未解决的启动问题

21:41:16.551首次刷新REFRESH_FAIL member=RECEIVER，InvocationTargetException/rootcauseClass=NullPointerException，已发布FAILED。约30.08秒后原重试恢复CONFIG_READY/READY，后续持续工作。不可声称开机无异常，不凭仅class断言具体根因。下一版保留正式低频错误诊断与原重试，移除临时probe不等于修复该问题；本轮不扩展改系统启动时序。

## 未验证与待办

没有gain2/3、APP_CALLBACK_COMMITTED（摘要=0）、forceDuck、电话/VoIP/闹钟、导航/安全优先级、外部policy、sharedUID/多用户、蓝牙切路由、跨ROM与长期稳定测试证据。总开关全路径关→开→关不完整：这里只能确认规则未启用/默认策略/来源不匹配对照。

22:17:11的最终audio快照晚于探针窗口：Spotify started、B站paused，不能拿它证明每次KEEP实时听感。AudioHardening的would措辞也不能改成已静音或已绕过。

下一版无探针产物仍须独立回归，不能沿用有探针版结果为无探针版已真机通过。用户若后续提供实际听感/安全场景结果，应分别记录，不把UI截图当音频认证。

## 归档和拆除要求

在任何拆除前，preview.3 APK/源码/证据/说明/校验及两份日志已保存至probe-preserved，preservation-receipt.json提供摘要。该归档独立于当前可构建source，不把可运行probe代码留在新APK/主源码或仅隐藏开关。

下一版保留system scope、schema1和用户规则/所有播放策略/紧凑详情卡/矢量底栏/M3E；删除TemporaryProbe、ProbeGuard、probe_enabled处理、临时线程/计数/日志标记、UI开关与分享指引；保留必要正式低频错误诊断。R8产物需检查无探针类及诊断标记字符串。
