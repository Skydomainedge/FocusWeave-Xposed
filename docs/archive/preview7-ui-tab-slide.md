> [!NOTE]
> **历史归档文件**（原 `docs/UI_TAB_SLIDE_PREVIEW7.md`）：`preview.7` 阶段性底栏横滑增量记录。当前现行 UI 规范请见 [UI_ARCHITECTURE.md](../zh/UI_ARCHITECTURE.md)。

# preview.7 · 底栏目的地对应整页横滑

用户实机反馈preview.6底栏切页更像卡片闪烁。复核确认旧代码将TAB分支落入crossfade，确实没有横向位移。这是原选型未符合本次目标，不归因设备关闭动画。

本次仍是m3e-dev-orchestrator C Feature Delta，复用已读M3E v2同哈希的visual/UX/motion/API规则，不重载整包，不升级依赖。

## 最小更改

- RootRoute深度同为0、tab序号改变时，整页做互为相反方向的水平移动，双方使用相同public MaterialTheme.motionScheme.defaultSpatialSpec<IntOffset>。
- LTR从较小序号点到较大序号：新页从右进入，旧页向左退出；逆向相反。RTL将物理方向反转。跨过中间tab仍只移动一个实际视口，不装成经过多个中间页面。
- TAB分支不再叠fadeIn/fadeOut，页面保持原透明度；避免整页先淡没、再出现的闪换观感。
- 内容裁剪到viewport，不滑出内容区遮挡底栏；底栏三目的地位置固定，保留Material自身选中反馈。
- 顶栏标题按route.depth而不是每个tab的完整route触发crossfade，因此相同顶层标题不会每次换页重复淡出。
- detail/source的层级进退、不同App替换、RTL、退场输入/实时owner guard、query/scroll保存及缩放0即时完成全部保留。不是增加swipe手势导航，也不是predictive-back进度实现。

这是按本产品目的地顺序的滑动选择，不声称Google规定所有顶层页面必须横滑。图标、列表圆角、搜索、所有音频后端/data/schema/scope/权限原样保留。

## 验证门

RouteMotionTest原19断言加20个tab方向/重复/跳级测试，共39；全JDK回归预计2320断言。UI源码资源原993增加5项：TAB双向slide/noalpha、index顺序、viewport clip与稳定title，共998。实际运行及构建结果以本次build-receipt.json为准。

固定输入新目录执行Debug/R8/Lint、签名连续性、现代元信息/全DEX无probe、scope仅system、manifest和依赖冻结及归档逐字节校验。旧诊断产物不发布。

## 尚未执行

未自动安装APK、改系统动画缩放、改用户规则或重启。实机滑动观感/帧率/快速反向和长列表性能、RTL/键盘/读屏、动画缩放实时切换及新音频回归仍需独立验证；单张截图不能证明动画过程，本次不伪造已录屏或目视验收。

回退输入保存在before-source.zip，证据另附preview6-to-preview7差异。发生问题仅回退UI/版本补丁，不清空用户配置。
