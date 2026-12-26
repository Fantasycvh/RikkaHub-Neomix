# chart_display 完整 ChatPage 隔离验收（端到端工具流、IME、旋转、长历史与 PNG）

2026-12-27 01:15–01:17（UTC+8）实测通过，测试源码基线 `d8d4a8ad3a` 之上新增 `ChartFullChatPageDeviceTest`。对应[设计 §11.5–§11.7](../drafts/design-interactive-cards-and-selection-quote-2026-12-26.md)。本轮补齐 [C2 补充场景验证](chart-display-c2-lifecycle-2026-12-26.md#仍未覆盖与放行边界) 第 1 点中「完整 `ChatPage`」缺口的主要部分。**未改生产源码；普通构建默认后端仍为原生，C3 正式默认切换、C4 烘烤与 C5 原生退场仍未放行。**

## 测试环境与隔离边界

- 构建方式：`scripts/verification/chart_c1/build_chatpage_host.py` 复用 `build_group_chat_g01_host.build_host`，把测试类 `app/src/androidTest/java/app/androidrik/rikkahub/ui/pages/chat/ChartFullChatPageDeviceTest.kt` 编译进**隔离 debug 包** `app.androidrik.rikkahub.nativeverification.debug`（`-PnativeIsolatedTests=true`），并在 manifest 中合并 instrumentation 声明使其作为同包 instrumentation 测试运行。
- 运行内容：真实 `RikkaHubApp` 启动 + Koin + Room `ConversationRepository` + `RouteActivity` + `ChatPage` + `ChatInput` + `ChatList` + `ChatService`。每个用例在 `finally` 中停止本会话生成、删除本会话 Room 行并恢复进入用例前的完整 `Settings` 快照。
- 模型响应来源：设备本地 `127.0.0.1` 回环 `ServerSocket` 提供 OpenAI 兼容 SSE（`baseUrl = http://127.0.0.1:<port>/v1`）。debug 包保留 `INTERNET` 权限用于本机回环 socket，但流量只走回环、不连接任何外部地址；`providers` 仅设置这一个测试供应商，`enableAutoTitle = false`、`enableSuggestion = false` 关闭后台附带模型调用。隔离包设置中全局 `allowHtmlCardExternalResources = false`、`enableHtmlCardInteraction = false`。
- 设备与 WebView：PJX110（序列号 `6c841f95`），Android 15 / API 35，系统 WebView `130.0.6723.58`（本轮重新核实）。
- 与用户应用隔离：脚本断言所装 APK 的 `applicationId == app.androidrik.rikkahub.nativeverification.debug` 后才安装。设备上用户的正式包 `app.androidrik.rikkahub` 及普通 debug 包均未被覆盖或写入数据。测试专用包 `nativeverification.debug` 在测试前已存在于该设备，测完保留安装不卸载，仅清理本轮写入的数据与设置。

## 五个用例与实测指标

| 用例 | 覆盖链路 | 实测指标日志（logcat `ChartFullChat`） |
|---|---|---|
| `endToEndToolCallStreamsAndRendersWebChartInChatPage` | 在真实输入框输入并点击发送 → 回环 SSE 下发 `chart_display` `tool_calls` → 本地工具真实执行 → 带结果发起第 2 轮续跑 → 消息折叠为 `ChartBlock` 并在真实 `ChatPage` 内挂载 `HostedChartBlock`/`WebView` → Room 落库校验 | `requests=2 readyDelta=1 fallbackDelta=0 attachedWebViews=1`。两次请求恰为工具调用与工具结果续跑；Web 图表绘制完成并经合成帧确认，窗口像素检出蓝柱，无原生兜底。 |
| `longHistoryMixedPoolAndSlicingInRealChatPage` | Room 预置 32 条 `ChatRenderIndex` 行（含多张柱/折线 `chart_display`、4 处 `html-card` 围栏、约 25KB 长文本触发切片路径），`maxActiveHtmlCards = 2`，`BOTTOM` 模式；跨行 `ScrollToIndex` 跳转、真实手势 `swipeUp` 及系统性全表扫视 | `itemCount=32 maxAttachedWebViews=1 limit=2 fallbackDelta=0 readyDelta=9`。视图中挂载的 WebView 峰值未超池上限（最高 1，上限 2），池休眠/离屏零原生兜底；扫视中检测到非空 Canvas 墨水像素，`card_states` 目录为空。 |
| `imePopupAndRotationKeepChartInRealChatPage` | 真实 `ChatInput` 点击聚焦弹出系统软键盘保持约 4.6s 后按 Back 收起并清焦点，再在 `RouteActivity`（`configChanges` 原地处理）上竖屏→横屏→竖屏旋转；每次旋转后精确 `performScrollTo` 到该图表的 `chat_row` | `maxImePx=1069 rotations=2 fallbackDelta=0 ready=13`。软键盘弹出/收起及两次横竖屏切换全程 `fallbackDelta=0`；横屏与切回竖屏后均重新精确滚到图表行并校验 Web 图表 Canvas 有绘制墨水像素；旋转前后键盘保持关闭。 |
| `disabledAssistantOrCardsOffUsesNativeInRealChatPage` | 在 `chartBackend = WEB` 显式偏好下，分别设置助手 `htmlCardMode = DISABLED` 与全局 `enableHtmlCards = false` 两个真实 `ChatPage` 会话 | `NATIVE_ASSISTANT_DISABLED_METRICS webViews=0 fallback=0`、`NATIVE_GLOBAL_OFF_METRICS webViews=0`。两种关闭条件均显示原生 Compose 图表标题、挂载 WebView 数为 0，原生绘制不被误计为兜底。 |
| `persistedConversationMultiPagePngKeepsConversationUnchanged` | Room 真实会话（12 个不同 `chart_display` + 文本说明）经 `chartSnapshots` 串行离屏预热，再用与生产 `exportToImage` 一致的 `BitmapComposer` 和**真实 `PAGE_CAPTURE_HEIGHT_PX = 15_000`** 页高分页捕获 | `charts=12 totalHeightPx=16988 pageCount=2 checkedPages=2 pageHeightPx=15000`。12 张快照全部就绪、无缺项；16,988px 按 15,000px 页高切成 2 页，逐页编码 PNG 解码后非空白；导出前后 Room 消息 id 与数量完全一致（不改写会话、不存展示状态）。 |

单轮连跑结果：Instrumentation 输出 `OK (5 tests)`（5 个用例一次全部通过）。为收齐被 logcat 环形缓冲覆盖的早期指标，随后又对其中 3 个用例单独重跑采集指标，均再次 `OK (1 test)` 通过。

## 测试夹具踩坑与修正（记录以免复现）

1. **收键盘未清焦点导致横屏自动重弹**：首轮旋转失败时 `webViews=0` 且 `fallback=0`，原因是夹具用 `hideSoftInputFromWindow` 只隐藏键盘而未清 `ChatInput` 焦点，旋转重排时系统按残留焦点自动重弹软键盘挤占了横屏列表。改为在键盘显示期间发送 Back 由输入法消费，再清 `activity.currentFocus`，并在每次旋转前断言 `imeHeight == 0`。这是测试操作顺序问题，不是卡片池缺陷——修正后键盘保持关闭、图表正常重绘。
2. **`ScrollToIndex(count - 1)` 不一定落在图表行**：列表尾部还有非图表行且横屏视口较矮，直接跳最后一行会把图表挤出可视区。改为按 `MessageNode.id` 对应的 `chat_row` tag 查找所在行后 `performScrollTo()` 精确滚动。
3. **JUnit4 `should be void`**：`fun x() = runBlocking { ... }` 在 `try` 块末尾放 `Log.i`（返回 `Int`）会让方法推断为非 `Unit` 返回值。所有 `@Test` 已显式声明 `: Unit`。

## 仍未覆盖与放行边界

1. **群聊多发言助手组合未在本轮真机覆盖**：本轮覆盖单助手 `ChatPage` 与助手级/全局开关优先级。`groupSpeakerId` 对应的 `allowsSpeakerCharts` 群聊发言权限路由未在真实群聊 `ChatPage` 下做多发言者组合测试（合成宿主与 JVM 侧覆盖有限）。其他系统 WebView 版本亦未覆盖。
2. **PNG 系统相册写入链路未直接执行**：与隔离原则一致，PNG 用例验证了生产 `chartSnapshots` 预热与 `BitmapComposer` 15,000px 分页捕获像素及「不改写会话」，未调用会写系统相册 `Pictures` 的 `exportToImage` 尾段（`context.exportImage`），分享 Action 亦未在真机点击。
3. **线上规模门禁仍未满足**：仍缺受控发布周期、至少 2,000 次真实有效 Web 图表挂载与原生兜底率 ≤0.5% / 终端不可读率 ≤0.1% 统计。普通版本默认继续原生；C3 默认切换、C4 发布观察与 C5 原生删除仍须按设计 §11.5 单独决策。

## 复现

```powershell
python -B scripts/verification/chart_c1/build_chatpage_host.py
python -B scripts/verification/chart_c1/run_chatpage_device.py --serial <serial>
```

注意：`build_chatpage_host.py` 会把 `app/src/androidTest/.../ChartFullChatPageDeviceTest.kt` 复制到 `build/chart-full-chatpage/host/` 后编译，改动测试源码后必须重新执行该脚本（不可直接重跑旧 APK）。运行脚本 `--methods <方法名>` 可只跑指定用例。注意首次带 `--offline` 构建隔离 release 若缺 `androidx.webkit:webkit:1.17.0` 缓存，本脚本使用 `offline=False` 在线解析依赖。
