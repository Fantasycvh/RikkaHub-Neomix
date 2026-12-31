# BiliPai（purebilibili）评估 —— 液态玻璃工程化

> 对应总表 §一 #9。深度：**源码**（本地克隆 `<work>\projects\BiliPai`，2026-10-31 逐文件读核验）。
> 许可：仓库带 `THIRD_PARTY_NOTICES.md`；本次**只取设计不摘代码**（门控层三件为 Kotlin 小件，重写成本低）。
> 本仓对应的自身历史背景：液态玻璃在本仓 2.4.10–2.4.12 时代做过全主题（方案 B），**三版真机闪退后回退**
> （`hazeBlur` 直套 LazyColumn 测量无限高 2147483647 → 固定尺寸 Box 包裹 → blur 容器不能含可滚动子节点 →
> 兄弟层方案存活）。当前 master 保留：ChatList 兄弟层 16dp 磨砂（`enableGlassTheme` 默认关）+
> 输入框 blur + 背景图双 source（`ChatPage.kt:471`）。

## 一句话结论

液态玻璃「工程化最完整」的参照系：官方 haze 2.0.1 API + **自建门控层**（SDK 分级 / 前后台 gate / 后端兼容探针）
+ **可读性一等设置** + 51 个 UI 回归测试。本仓缺的不是效果本身，是这层防线。

## 三方对照（2026-10-31 核验）

| 维度 | 本仓 | 上游 `a5db9c9b7` | BiliPai |
|---|---|---|---|
| haze | **2.0.0-alpha05**（`-material3` 旧 artifact） | **2.0.1 正式** | 2.0.1 正式（build.gradle.kts 内联 val；另有 miuix-blur 个别组件） |
| 铺开 | 聊天列表磨砂 + 输入框 | **仅输入框** | 全 App 组件级（25 文件：HomeChrome 顶栏 / TabRow / 回顶部 / 评论 pager / 播放条 / CoverFlow…） |
| 路线 | 自研兄弟层（踩坑产物） | 官方 `hazeGlass` + `GlassStyle.Material3` | 官方 API + 门控层封装 |
| 防线 | 开关默认关 | 范围克制（一处消费点） | SDK 分级 + 前后台门控 + 回归测试 |
| 可读性 | 未处理 | 铺底 + 0.3 tint | 一等设置 |

## BiliPai 关键设计（`core/ui/blur/RecoverableVisualEffects.kt`）

1. **SDK 分级门控**：RenderEffect 后端 ≥31(S)；RuntimeShader/HazeEffect 后端 ≥33(T)；home chrome 玻璃 ≥33；
   「回前台重建 HazeState」≥36。低版本自动退化为无效果而非闪退。
2. **前后台门控**：`recoverableBlurGates: WeakHashMap<HazeState, MutableState<Boolean>>`——
   进后台关 blur（后台 RenderEffect 失效 = 崩溃源 + 费电），回前台只在 ≥36 重建（进后台重建无收益，
   还把全屏重录成本推到回前台第一帧）。
3. **`hazeSourceCompat`**：后端不允许的 SDK 上 source 侧也不注册，两端成对门控。
4. **可读性**：`LiquidGlassReadabilityMode`（稳定内容色 / 自动适配）存 DataStore
   （`LiquidGlassSettingsStore`）——玻璃上文字可读性当一等设置做。
5. **测试兜底**：`ChromeBackdropSourceUiRegressionTest` / `GlassCommentPagerGestureTest` /
   `BackToTopBackdropUiRegressionTest` 等（全仓 51 个 UiRegressionTest/Glass 测试）。

上游对照：`BackgroundEffectType.BLUR/GLASS` 二选一（默认 BLUR，`Settings.kt:168`），
GLASS 走 `hazeGlass` + `GlassStyle.Material3`（`ChatInputHaze.kt`，铺底 + 30% tint + 暗色适配）。
上游不闪退的秘诀就是「只铺输入框一处」。

## 落地清单（2026-10-31 评估；同日全量落地 ✅，见文末落账）

| # | 项 | 优先级 | 备注 |
|---|---|---|---|
| 1 | haze 2.0.0-alpha05 → **2.0.1** | P2 | ✅ 已落地。同族 API（本仓已在用 `HazeInput.Sources`/`HazeBlurStyle.Material3`），平滑。**勘误**：`haze-blur-material3` 在 2.0.1 仍在 Maven 发布（上游 a5db9c9b7 也继续在用），**无需改名**；`HazeMaterials.*` 在独立 `haze-blur-materials` 里，不改不缺功能。真玻璃在独立 `haze-glass`/`haze-glass-material3`（`hazeGlass` + `GlassStyle.Material3`，`@ExperimentalHazeApi`），本仓已一并引入 |
| 2 | **门控层三件**（SDK 分级 / 前后台 gate / `hazeSourceCompat`） | P2 | ✅ 已落地。`ui/components/haze/RecoverableVisualEffects.kt`（按本仓重写，~150 行）：blur 后端 ≥S(31) / 玻璃后端 ≥T(33) / 回前台重建 ≥36；前后台 gate 用 `ProcessLifecycleOwner`（BiliPai 用自家 BackgroundManager），按 state 存 WeakHashMap；`recoverableHazeBlur` 把 gate 写进 `blurEnabled(...)`。三处消费点（ChatPage 背景双 source + 顶栏、ChatList 兄弟层 + 预览列表、ChatInput）全部挂上 |
| 3 | 上游 `BackgroundEffectType` 二选一模式对照 | P3 | ✅ 已落地（`BackgroundEffectType.BLUR/GLASS`，默认 BLUR，入 DisplaySetting + 设置页 SegmentedPill，开模糊开关才露出）。输入框 GLASS 走 `hazeGlass` + `GlassStyle.Material3`（<T(33) 或后台 gate 关时退回 blur 路线）；**兄弟层未替换**（真机闪退换来的，替换需完整真机回归） |
| 4 | 可读性模式（稳定内容色 / 自动适配） | P3 | ✅ 已落地。`LiquidGlassReadabilityMode.AUTO/STABLE_CONTENT` 入 DisplaySetting（默认 AUTO）；AUTO = 现状 Material3 铺底，STABLE_CONTENT = 兄弟层/顶栏 `containerColor=surfaceContainerHigh` 厚铺底、输入框玻璃 tint 0.3→0.55；设置页在任一效果开启时露出 |
| 5 | 玻璃开关 androidTest 冒烟一条 | P3 | ✅ 已落地。`ui/components/haze/LiquidGlassSmokeTest.kt`：兄弟层开关挂载/卸载 + SDK 分级策略断言（复用 SketchTestHostActivity，低版本设备因门控自动退化同样应过） |

**明确不做**：全 App 组件级铺开（本仓历史已证伪——三版闪退；BiliPai 敢铺是先有门控层和测试才铺的，
顺序不能反）；miuix-blur 引入（多一个 UI 库依赖，haze 已够）。

## 落地勘误与备忘（2026-10-31 实施时核对源码所得）

1. **artifact 结论修正**：评估稿里「material3 改名 materials」只是 BiliPai 的选择（它内联了 `haze-blur-materials`）；
   `haze-blur-material3:2.0.1` 在 Maven 正常发布且只含 `blur.material3` 一个包，与 `haze-glass` 无类冲突，保留可零改动通过升级。
2. **同步后增量**：BiliPai 同日快进 299 提交到 v0.7.1，门控层核心未变，新增 `recoverableBlurEnabledState()`（响应式 gate 读取，
   本仓未搬——消费点已在 `recoverableHazeBlur` 内读 gate，无此需求）；`HazeInput.Backdrop(fallback)` 官方背景采样为清单外增强，暂不采用。
3. **BiliPai 未用 hazeGlass**（2.0.1 下），全 App 玻璃实际仍是 haze-blur 材质；真玻璃（RuntimeShader）只有上游在输入框一处用了，
   本仓 #3 的 GLASS 路线即对齐上游实现（含 `appearanceResponse` 明暗预设写法）。
4. **兄弟层已退役（2026-10-31 实验）**：本仓评估稿里「不用 hazeGlass 替换兄弟层（真机闪退换来的）」的禁令针对的是 haze 2.0.0-alpha05
   时代的父子拓扑闪退；haze 2.0.1 + 门控层下把 ChatList 玻璃层改回**父子层**（blur 挂包含 LazyColumn 的父容器，仍只采背景），
   真机初测无闪退——「blur 容器不能含可滚动子节点」约束疑似已解除。观察期后若稳定，2.4.10~2.4.12 的历史教训应改写为「alpha05 时代的约束」。
5. 真机验证待办：blur/glass 在 ≥31 真机冒烟一遍（后台→回前台往返是历史闪退场景，重点回归）；父子层玻璃同样需过这轮。

## 2026-10-31 → 11-02 增量评估（2026-11-03，`8486dbf7d..7fec7694`，50 提交）

50 条中 38 条为 B 站播放器/信息流/评论/空间域（不适用）；路径过滤命中 12 条玻璃/动效/门控，精读 6 条。**门控层核心 `core/ui/blur/RecoverableVisualEffects.kt` 本批未变**。总评：**吸收 1 / 候选 1 / 其余不适用**。

- **吸收：`ReduceMotion.kt` + `VisualWorkPolicy.kt`**（`67a81ff4f` 等批次使用）。前者 40 行读 `Settings.Global.ANIMATOR_DURATION_SCALE` 并用 `ContentObserver` 实时跟随（注册后再同步一次防窗口期漏变）；后者 20 行纯函数 `shouldRunVisualWork(pageActive, resumed, focused)`，消费方 `DecorativeAnimationGate` 组合「组件开关 && !系统减弱动效 && 窗口聚焦 && 可视」。本仓 `ui/components/haze/RecoverableVisualEffects.kt:55-60` 只有 `userEnabled && !background`，全仓无「系统移除动画」/窗口焦点判断（grep 零命中）。建议：`ReduceMotion` 整件移植；焦点 gate 先只用于装饰动效、模糊侧观察一版再加（避免焦点抖动闪断）；补一条 gate 组合表纯 JVM 单测。**✅ 已落地 `3254e33b0`（2026-11-03）：`ui/components/motion/{ReduceMotion,VisualWorkPolicy}.kt`，接入渐变背景装饰动效；模糊侧仍保守未接。**
- **候选：玻璃参数实时预览**（`LiquidGlassLivePreview` 同面板调参 + 当前参数渲染）。本仓玻璃设置页 5 组，改完要退出看聊天页；建议预览用静态采样背景，不新增 HazeState 消费点。
- **不适用**：弹性弹窗 / 液态形变（`5c44a5a45` `ElasticPopupMotion.kt` 156 行）· 同窗玻璃弹窗（`71892cc2c`，玻璃弹窗必须同 Window 才能采到 Activity 内容）· 联动玻璃底栏（`f57790887` 386 行）· 重力高光传感器（`0ecc4146c`）· 手写渐进模糊 `RenderEffect`（`OfficialProgressiveTopBlur.kt`——**本仓三版闪退坑族**，只在将来做顶栏渐进模糊时参考其 shader/效果缓存写法）。

## 2026-11-02 → 11-08 增量评估（2026-11-08，`7fec7694..f87566b86`，108 提交）

108 条中约 85 条为播放器/弹幕/直播/番剧/评论/搜索/WBI 签名/官方消息 API/图标与发版本（不适用）。**门控层核心 `core/ui/blur/` 本批零改动，无需跟进**。总评：**吸收 0 / 候选 2 / 判据记账 8 / 不适用其余**。

### 候选（2）

1. **动效令牌收口（`d271384dc`/`e214b59df`/`f4dd3bf62` 批次，`AppMotionTokens.kt:85-189`）**——形状：`object AppMotionTokens` + 顶层 tween 工厂（emphasizedEnter/Exit/continuity/iosMorph）+ 命名 spring 族（softLanding/interactiveSnap）+ `resolveXxxSpec(uiStyle)` 按 MIUIX/M3 双风格分支、时长单源。本仓 grep 核实：**全仓零中央动效令牌**（无任何 `CubicBezier`/命名 easing，`tween(` 散落 ~8+ 组件各写各的）。对本仓不必抄双风格分支，抄「object + @Composable accessor + 命名时长/弹簧」形状即可，~0.5 天，属于设计卫生件——聊天 App 动效面小，优先级低于 nmoi 候选池。
2. **TextFieldState 单向同步纪律（`0125561e6`，SearchScreen.kt:699/1150）**——判据四条：编辑态唯一权威是 `TextFieldState`（VM 字段只是投影）；`snapshotFlow { text }` 单向同步；程序化写入先比较再 `setTextAndPlaceCursorAtEnd`；**绝不向活跃 IME 会话回写**。与本仓 AGENTS.md「TextField Host Rules」同族但互补——那是宿主拓扑规范，这是**状态流向**规范（本仓历史坑「input text 丢字符」「整对象写丢更新」即同族病）。建议沉淀为 AGENTS.md 规范第 4 条扩展判据，不移植代码。

### 判据记账（不立项，备查）

- **玻璃预设配方 progress 曲线 + 一键预设原子提交**（`0e1871492`，`LiquidGlassTuning.kt:14-40/107-124`）：20+ 参数不各存各的预设值，而是收成 progress 三锚点（start/mid/stop）曲线上的一个锚位（CLASSIC_FROSTED=0.85、BALANCED=0.5）；纪律 = 一键预设**同时**提交材质 progress + 高级参数（`setLiquidGlassAdvancedSettings(presetProgress:)`），防「半套配方」。本仓若将来开玻璃调参面板（上次候选的 LivePreview），用这套曲线 + 原子提交。
- **场景选择与总开关解耦 + 迁移位**（`7ddad7215`，`AppLiquidGlassSettings.kt:4-33`）：8 场景 Int 位掩码独立保存，总开关关闭不清空场景选择；迁移位 `SPLIT_SCENES_SAVED` 防旧值覆盖。本仓三场景粒度已等价，判据只在「迁移位防覆盖」。
- **MaterialBackdropBlur 磨砂参数**（`MaterialBackdropBlur.kt:14-28`）：经典磨砂强制 `downscaleFactor=1`、sigma=radius×0.45、padding=3σ，避免大半径降采样放大滚动闪烁。对磨砂档通用，本仓 ChatList 磨砂若出现滚动闪烁可对照。
- **转场位图坑族**（`SystemVideoCardTransition.kt` 系列，对任何做位图快照的 App 通用）：① HARDWARE 位图进软件 Canvas 直接 IAE → 建同配置 HARDWARE 目标+硬件画布（`8e4139272`）；可变位图建不了 HARDWARE → 反向 `PixelCopy` 落软件（`69b43674d`），PixelCopy 位图重载 API29+ 且 SAM 推断失败 → `source.copy(ARGB_8888,false)`（`482f6a6d0`）；② 引擎放大透明位图透出双层内容 → 先 drawColor 来源页底色再 drawBitmap（`d6af1f95c`）；③ **渐进模糊首帧闪烁**：恒定半径模糊只靠 layerAlpha 淡入时来源页不先 drawContent，开场 alpha≈0 透出窗口底色 → 锐利原层按 (1-blurAlpha) 垫底参与混合，两层均录 GPU 层（`ab16ad9c4`，`VideoCardTransitionSnapshotLayer.kt:203`）——对 haze 转场最有价值的一条；④ 软件化/合成失败一律 `rejected("source_pixels_unavailable")` 显式降级回窗口内导航，不硬崩。
- **KILL 前快照结构**（`f12f263a9`/`a1b9ced97`，`FairMemoryReceiver.kt:23-55`）：依赖 ITGSA 厂商广播不可移植，但结构判据通用——终止前 2.5s 预算内（goAsync+FLAG_ONEWAY）只采「导航栈取有 windowFocus 的 activity + 滚动锚点 + 播放断点」；快照带 processSessionId/账号 mid 校验防串号、consume 一次性消费、恢复前先清旧请求态。可对照本仓后台任务与对话恢复。
- **FirstFrameTracker**（`0205f28dc`）：首帧归属 player 而非页面（WeakHashMap<Player,StateFlow<Boolean>>，mediaItemTransition 非 REPEAT/STATE_IDLE 复位），跨页面复用真实首帧不回落封面。本仓暂无视频场景，做附件媒体预览时可迁移。
- **FormatUtils 收口**（`b6c1aa081`）：数量/相对时间格式化单源、真实 0 与未知占位区分（净删 188 行）。卫生判据，本仓将来 i18n 盘点时顺手对照。
- **磨砂 fallback 判据**（`084389cd0`）：关玻璃后悬浮底栏 fallback 由壳层 Modifier 画磨砂、内部 Transparent。本仓可读性模式已等价，仅记形状。

### 不适用

播放器域（竖屏精简/UP 主信息/弹幕样式/耳机 HOOK/媒体键/片尾恢复/直播分块/番剧改版/听视频胶囊）、评论楼中楼与 gRPC、搜索联想隔离重构、WBI key 刷新（`e0306d0cf`）、官方未读 API（`d5c8572b6`）、图标探索归档（`82d037c0f` 等）、发版与致谢件。

> 判决汇总：[docs/peer-verdicts-2026-11-08.md](../../research/peer-verdicts-2026-11-08.md)

## 2026-11-08 → 11-10 增量评估（`f87566b86..05c4e2ac5`，35 提交）

35 条里 8 merge、3 发版、13 条播放器/弹幕/字幕/评论/动态/搜索/分享/厂商转场/网格列数域（不适用）；UI/动效/导航面 11 条精读。**haze 门控层本批零改动**（`git log f87566b86..origin/main -- '*blur/RecoverableVisualEffects.kt' '*VisualWorkPolicy.kt' '*motion/ReduceMotion.kt'` 空），不重复立项。**总评：吸收 0 / 候选 5（P3×5）/ 已有等价 1 / 判据记账 5（4 条）/ 不适用 24。**

### 候选（均 P3）

**① 弹窗与玻璃菜单的预测返回**（`e763dcedb`，10 文件 +514/−36，`design-system/src/main/java/com/android/purebilibili/core/ui/AppDialogPredictiveBack.kt:31-161`）
三条判据：**手势只做预览**——`seek()` 把手势进度压到 25%（`:45-47`），完整退出仍走落定动画（两条路径各用一套时长会互相打架）；**完成回调可能被业务校验拒绝**（表单没改完/保存失败），窗口仍在时必须 `settle(0f)` 复位 `isCompleting` 与可交互外观（`:102-125`，注释原话「关闭请求可能被业务校验保留」），`isCompleting` 期间另用 `blockAppDialogExitInput` 挡二次点击（`:140`）；**模态优先取自己窗口的** `NavigationEventDispatcher`（`findViewTreeNavigationEventDispatcherOwner`，`:77-79`），只有菜单退回所在导航作用域。
本仓：`app/src/main/AndroidManifest.xml:70` 已开 `enableOnBackInvokedCallback="true"`，但**全仓零 `navigationevent` 引用**；9 处 `BackHandler` 均二元收/放（`WebViewPage.kt:80`、`SettingFilesPage.kt:101`、`MediaCreationPage.kt:112`、`ImgGenPage.kt:133`、`WorkspaceDetailPage.kt:296,298`、`AssistantExtensionsPage.kt:65`、`ExtensionSelector.kt:90`、`ChatScalingDrawer.kt:74`），无手势进度。**量级 M（约 1 天）**：引 `navigationevent-compose`（nav3 传递依赖已有该 artifact，先核版本）→ 状态机 + handler → 8–9 处 `Modifier.appDialogBackMotion`（scale 0.8 / alpha / ≤8dp blur）。

**② 图片预览交接**（`4fad6f30b`，9 文件 +419/−29，`feature/dynamic/components/ImagePreviewDialog.kt` + `ZoomableImage.kt`）
四条判据：**来源图等到预览真有像素才撤**——`onImageDrawn` → `pageDrawIdentity` 只认当前页本次展示 → **再跨一个 `withFrameNanos` 帧边界**才 `updateActiveSourceRect`（`:596-612`、`:1280-1290`，「让来源图先留在原窗口承接预览首帧」）；**来源身份/矩形与请求一起提交**，翻页后身份只对起始页有效（`:282`）；**冷加载先用缩略图种子建真实 Fit 几何**再允许绘出（`ZoomableImage.kt:76-97`、`ImagePreviewDialog.kt:783-790`），首帧不用未知尺寸错缩放；**展开会话内只启动一次**——`LaunchedEffect(requestToken)` 等到 `openingHasDrawable || previewLoadFailed` 后一次 `animateTo`，来源隐藏/加载态/重组不得取消（`:815-830`），系统减弱动效时 `tween(0)`/`snapTo(1f)` 直接落位。
本仓：`ui/components/ui/ImagePreviewDialog.kt:69-102` 是 `Dialog { ImagePager }`（jvziyaoyao `scale-image-pager`），无来源矩形、无展开/关闭位移动画、无 draw 握手；7 处调用点（`richtext/ZoomableAsyncImage.kt:79`、`ImgGenPage.kt:301,804`、`MediaCreationRecordItem.kt:190`、`WorkspaceDetailPage.kt:713`、`AttachmentChips.kt:144`）全部从 0 弹窗。**量级 M（约 1 天）**：点击处抓来源矩形 + 预览侧加一层 overlay 控制器，pager 本体不动。

**③ 规则插件编辑：实时校验 + 样例试跑**（`3be8ef6c5`，10 文件 +1333/−796，`core/plugin/json/JsonRuleAuthoring.kt:8-97`、`feature/settings/screen/JsonRuleSourceEditorScreen.kt:89-190`）
判据：编辑器**只接受引擎实际支持的字段/操作符/值**（白名单直接引自引擎字段表与操作符集合，正则先编译一次、报错带 JSON path）——否则「错误规则显示为测试通过」；**试跑走正式引擎**（`previewJsonRules` 调 `RuleEngine`）但只预览草稿：不发统计、不改插件开关；输入 250ms 防抖 + 诊断 `takeIf(checkedSource == source)`；**保存 gate 在 `checkedSource == source`**（校验过的源码 == 当前源码），防"改了没校验就装"。
本仓：`ui/pages/plugins/PluginEditorPage.kt:143-150` 只有裸文本框（仅 debug 可达），`data/plugin/rules/JsonRuleDefinition.kt:44` 有 `validate()` 却无 UI 呈现与试跑；规则插件只能导入 URL/正文（`ui/pages/plugins/PluginsPage.kt:164-200`）。**量级 M（约 1 天；规则引擎是纯函数，喂一条样例 user/assistant 消息即可）**。前提：插件编辑走出 debug 构建。

**④ 可见性动效门控的组合形态**（`05c4e2ac5`，37 文件 +427/−780，`core/ui/DecorativeAnimationGate.kt:17-50`）
门控单元 = `inViewport && resumed && allowed`，自带 `Modifier.onVisibilityChanged(minFractionVisible = 0f)`（`:23`）——**保留在 pager/折叠组里的离屏页，前后台与窗口焦点 gate 管不到**；`respectComponentMotion`/`respectSystemReduceMotion` 两个独立开关把"用户触发的有限动作"与"卡片进场设置"解耦；消费侧把 `animated` 当参数传（`rememberContentSkeletonPulseState(animated = …)`），组件不自查设置；`AnimatedCountText` 顺带给出"首次强调只播一次、后续从当前值接续、不越过真实计数"与"关动效即 snapTo"。
本仓：零件已齐（`ui/components/motion/ReduceMotion.kt:42`、`VisualWorkPolicy.kt:28`），缺三样：组合门控、**视口可见性**（全仓 `onVisibilityChanged` 零命中）、消费点接入（仅 `pages/chat/MeshGradientBackground.kt:58`；`ui/modifier/Shimmer.kt:53`、`ui/components/ui/DotLoading.kt:30`、`ui/hooks/AvatarShape.kt:17`、`components/message/ChatMessageTranslation.kt:263`、`components/ai/AsrButton.kt:130` 的 `rememberInfiniteTransition` 全无条件跑）。**量级 M（0.5–1 天）**：加组合门控 + 逐消费点加 `animated` 参数 + 一条组合表纯函数单测。

**⑤ 剪贴板/系统能力读取兜底**（`371166ba2`，4 文件 +113，`build-logic/src/main/java/com/android/purebilibili/build/ComposeClipboardReadGuard.java:44-71`）
BiliPai 用 AGP `AsmClassVisitorFactory` 给 Compose 库内 `AndroidClipboardManager.hasText()` 织 `catch(SecurityException) → false`，并带两条 **fail-closed 断言**：目标方法签名变了 / 方法整个不见了 → `IllegalStateException` 让构建失败，防库升级后补丁静默失效。
本仓：崩点在库内（无 build-logic 插件体系，应用层兜不住），但自有读取点该兜：`utils/ContextUtil.kt:36-41` 的 `readClipboardText()` **无 runCatching**（同文件 `writeClipboardText` 有，`:66-76`），被 `data/ai/tools/local/ClipboardTool.kt:52` 直调；`pages/translator/TranslatorPage.kt:165`、`ProcessTextTranslatorWindow.kt:87` 亦直读。**量级 S（约 30 分钟）**。

### 判据记账（5 提交 / 4 条）

- **材质统一与采样不能同批改**（`9b7b88cdb` → `a7c5f1b3e`，两提交互为逆：`git diff 9b7b88cdb^ a7c5f1b3e` 除版本号外净零，各 9 文件 ±219/200）：统一 dock/搜索玻璃材质顺手改了横屏设置页采样，beta.7 整体回滚。判据：玻璃"材质配方"与"采样源"分两次提交，否则回归无法二分归因。
- **返回身份 = 导航键的规范化映射，不可表达则 null**（`c910ab9cb`，5 文件 +41/−12）：`navigation3/SystemWindowCardSource.kt:47-62` 把 article/dynamic/space/live_area/web 逐类映射成 `类型_id`，外开 URL 返回 null 而不伪造；返回落点按该身份校验。配 **部分可见的整卡也要参与转场与返回落点**（`f558f91ed`，12 文件 +249/−68：`CardPositionManager.kt` 增"部分可见"判定，不因卡片被裁一点就丢掉转场）。
- **自研跨 Activity 一镜到底该删就删**（`19d51d19d`，41 文件 +170/−1480）：删 `AppVideoActivity.kt` 471 行、`AppVideoCardWindow.kt` 78 行、`VideoTransitionMode` 设置项与搜索索引，统一回系统转场 + 普通回退。判据：跨窗口动画要自管窗口生命周期、返回会话、位图交接与预测返回，收益低于"系统协议优先"；**删功能要连带删设置项与搜索索引**（`SettingsSearchPolicy.kt`、`AnimationSettingsScreen.kt` 同步改，未留孤儿入口）。

### 已有等价（1）

- `8a3d8956f`（`feature/home/HomePagerPageWork.kt:25-30`：`collectUpdates` 从 `exposed && updatesAllowed` 改为 `visible && updatesAllowed`，只让"主动工作/预取"继续吃焦点与遮挡门控）：本仓这条判据已内建——`ui/components/motion/VisualWorkPolicy.kt:13-14` 写明"只门控装饰性工作，**绝不**门控音频/下载/持久化/生成"，`pages/chat/MeshGradientBackground.kt:58-70` 只门控自身光斑动画。无缺口。

### 不适用（24）

- 播放器域（`9e54ce072` 倍速弹幕时钟与跳转字幕残留、`cd4155c31` 内联字幕与全屏菜单交接、`d044bfdc3` 横屏返回先看评论、`60f2745bd` 横屏退出全屏按钮、`01712e7d7` 剧集系统转场、`90d36c50c` 竖屏直达开关、`871cc3ace` 三家厂商系统转场）：无播放器窗口、无厂商转场协议。
- 评论域（`72fcdd2c8`、`108d62390` 根评论不可读时改为直接展示目标所在对话并高亮；对应 merge `049283f6e`、`1c8f38de4`）：本仓消息树在本地 Room 全量可读，无"目标不可达"形态。**留一句判据**：目标定位不可达时降级为"直接展示目标所在上下文 + 高亮"，不报错、不空白。
- B 站业务面（`4e8f35460` 预约请求格式、`628aef7ed` 搜索卡片底部对齐与菜单/统计间距、`96626579b` 转发与分享弹层底部控件对齐）。
- 网格列数记忆（`cd8ff198f`，21 文件 +244/−41）：本仓无信息流网格，设置页/表情/生图为固定 2–4 列或 `GridCells.Adaptive`，没有"用户可调列数 + 横竖屏分别记忆"这一层。
- 发版与合并：`55a0dc795`、`0b9ab7a77`、`6fff91ff8` 及 8 条 merge（`049283f6e`、`d9cf8d101`、`03b087f93`、`b0906af4d`、`5b005207e`、`e7894a27d`、`2854e4431`、`1c8f38de4`）。

> 本节判决按「提交数」计（35 = 候选 5 + 已有等价 1 + 记账 5 + 不适用 24）；候选汇总见上文「候选」小节。

## 2026-11-08 → 11-14 增量评估（2026-11-14，`f87566b86..bb8b97369`，57 提交，beta.6 → 0.8.0）

约 40 条播放器/弹幕/评论/番剧/动态/直播/插件规则域（不适用）。**门控层 `core/ui/blur/` 仍零改动**（仅 app 模块新增 25 行 `ProgressiveBlurRendererPreference.kt` 渲染方案分发）。总评：**吸收 0 / 候选 1 / 判据记账 6 / 不适用其余**。

- **候选：玻璃剪贴板崩溃守卫（`371166ba2`）**——Android 13+「允许粘贴」被拒后 `AndroidClipboardManager.hasText()`（无障碍粘贴可用性查询路径）读剪贴板抛异常，崩在 Compose Foundation 内部、App 层无法 try/catch，BiliPai 用 ASM 插桩（`ComposeClipboardReadGuard.java`）改字节码让 `hasText()` 被拒时返回 false。**本仓聊天输入栏同样中招面**——先真机复现确认（拒绝粘贴权限 + 输入栏触发 hasText 路径），复现则抄同款插桩（build-logic ASM ~100 行）或等 Compose 升级修复。~0.5 天（复现前提下）。
- **撤自研一镜到底（`19d51d19d`）——归档判据验证**：整删 `AppVideoActivity.kt`（471 行自研形变+RenderEffect 窗口模糊+物理弹簧），设置改为「系统一镜到底，不可用回退普通转场」。撤改原因 = 自研与系统转场双轨维护成本过高。**验证我们上一轮「不投自研位图/形变转场、只押系统预测返回」的方向判据正确**——转场位图坑族判据降级为「仅当走系统转场路线遇到问题时备查」。
- **判据记账**：① **LiquidLensEffectCache**（`082b4fb76`）——缓存 **RenderEffect 对象（参数化效果+合成链）不缓存像素**，按降采样档位 6 槽（1/2/4/8/16，其余共用末槽），参数 FloatArray 全 NaN 才重建，ThreadLocal+WeakHashMap 按 scope 持有；本仓三处玻璃消费点若各自构造 RenderEffect 可复用该形状。② 多玻璃组件订阅同一设置项收敛为**单一 CompositionLocal** 分发（ProgressiveBlurRendererPreference.kt）。③ 门控新增两轴：`respectComponentMotion=false`（用户触发的有限反馈无视组件级动效开关但仍守系统减弱动效）+ **骨架屏源头断供**（gate 关时无限动画 Flow 根本不启动，非冻结 modifier）——本仓 VisualWorkPolicy 三维齐全，这两轴是真增量。④ 玻璃弹窗预测返回：Dialog 无自己的返回分发，`findViewTreeNavigationEventDispatcherOwner()` 优先取**窗口级 dispatcher**，进度只预览 25% 退出、取消从当前画面续接（AppDialogPredictiveBack.kt）。⑤ **WebView 绝不入玻璃采样集**（`52f0a87ef`）——从「仅玻璃开时排除」改为**无条件** `contentBackdropEnabled=false`（回归测试断言三风格×玻璃开关 captureRequests==0）；采样停止后 `backdrop` 必须置 null 不持陈旧引用——对本仓 web 模块（内置浏览器页）是直接适用的坑判据。⑥ 侧滑返回：系统取消触摸表现为「已消费的抬起」，`forceCancel = change.isConsumed` 不得提交返回（NavSwipeDismiss.kt:306）。
- **不适用**：横竖屏网格列数记忆、合作视频作者合并、章节进度填充、播放地址过期重取、评论区对话恢复、键鼠快捷键（仅记「次键=右键返回上级」）等域内件。

> 判决汇总见 [docs/peer-verdicts-2026-11-08.md](../../research/peer-verdicts-2026-11-08.md) §五 2026-11-14 轮。

## 2026-11-14 晚增量评估（`bb8b97369..ad20fff82^`，5 提交，0.8.0 后）

> 同步方式：本地克隆直连 fetch。5 提交全量读 message + stats。

| 提交 | 实质 | 判定 |
|---|---|---|
| `ad20fff82` | release：0.8.0 汇总 + versionCode 575 | 不适用 |
| `9856a0a4d` | fix(miuix)：原生搜索/菜单/选择控件/弹窗交互完善（HomeHeader/AdaptiveDialog/AppSheet 等 8 文件） | 不适用（BiliPai 自维护 miuix 兼容层；本仓 M3 Expressive 自有体系） |
| `623c548bf` | fix(player)：分栏全屏/折叠交接/竖屏背景采集 | 不适用（视频播放域） |
| `79b29da02` | feat(message)：**前台订阅消息并同步未读角标与会话**（`ForegroundMessageSync` 138 行 + `MessageBadgeNewMessageTest`/`ForegroundMessageSyncTest`） | 不适用（B 站私信域）。形态记账：前台服务数据同步必配双测试（同步逻辑 + 角标状态机） |
| `af8826d73` | fix(home)：**推荐请求页大小跟随网格列数**并修正刷新标记（`HomeFeedRequestPolicy`） | 判据记账：请求页大小与视口布局列数耦合，避免拉取量/渲染量错配（本仓聊天无 feed 网格，适用面低） |

> 判决汇总见 [docs/peer-verdicts-2026-11-08.md](../../research/peer-verdicts-2026-11-08.md) §八。

## 2026-11-17 → 11-18 增量评估（`1637adcbe..18c4d30ab`，6 提交，v0.8.6）

> fetch：SSH（`ssh-fresh/main`）。11-17 轮判决记 §九，本节起锚点 `1637adcbe`。

| 提交 | 实质 | 判定 |
|---|---|---|
| `35ca60a83` | **帧率与首帧按输出面管理**：偏好帧率投给实际输出面；环境光、直播弹幕等装饰性工作**后台处理不抢首帧** | 判据记账 2：① 帧率偏好必须投到真实输出面而非全局（多 surface 应用通用）；② **首帧前只做首帧必需的工作，装饰性计算一律让路后台**——与本仓液态玻璃「兄弟层磨砂不进滚动容器」的取舍同族（首帧预算纪律） |
| `9c1c58be9` | 统一预测返回（predictive back）与弹窗交互，详情播放器提前准备 | 记账：预测返回手势与自绘弹层的返回语义要统一收口，防手势被弹层吞掉；本仓弹层走 Compose ModalBottomSheet 体系，当前无此问题，挂账观察 |
| `a359237d1` / `7a2851d4c` | PCDN 地址导致播放与固定线路失效，修 CDN 地址候选 | 不适用（视频播放域） |
| `d0f4e8f23` | 顶栏底栏交互优化 + 硬核会员标识 | 不适用（B 站产品域） |
| `18c4d30ab` | bump 0.8.6（589） | 不适用（版本号） |

**总评：吸收 0 / 候选 0 / 判据记账 3。** 首帧预算纪律是本轮唯一可迁移动作（若本仓后续做玻璃首帧优化时对照）。

> 判决汇总见 [docs/peer-verdicts-2026-11-08.md](../../research/peer-verdicts-2026-11-08.md) §十。

## 2026-11-18 → 11-23 增量评估（`18c4d30ab..1cc395bb7`，117 提交，v0.8.6 → v0.9.6）

> fetch：本轮起 https/gh-proxy 代理均不可用，改走 SSH（`git@github.com:jay3-yy/BiliPai.git`）。117 条中约 100 条为播放器/弹幕/直播/动态/评论/番剧/首页/搜索/发版域（不适用——B 站视频产品域）。**门控层本批仅 `b7887faaa` 触及 `motion/ReduceMotion.kt`（复用减弱动效监听与缓动令牌——判据记账，见下）**。总评：**吸收 0 / 候选 1 / 判据记账 4 / 已有等价 1 / 不适用其余**。

### 候选（1）

**Navigation3 伴窗状态管理基建**（`52ad02c3a` 引入 Navigation3 导航基础设施与伴窗状态管理 + 后续 6 个 navigation fix：`857ce3594` 防卡片窗口嵌套并绑定 pager 入口、`d6abac850` 首页底栏一级入口优先切应用内 Pager 并隔离独立卡片窗口底栏、`3b99c04e9` `SettingsSharedTransitionLayout` 固定槽位避免横竖屏切换触发 `SaveableStateHolder` 重复键闪退、`114dc07b6` 保留首页头像卡片转场、`7056fa8a6`/`6c40f2b70` 返回门控与刷新卡死修复）

判据：BiliPai 从零接 Navigation3 的伴窗（companion window）/双窗口状态管理踩坑集——**固定槽位防 SaveableStateHolder 重复键**（横竖屏/折叠态切换时 shared transition 容器不能跟着布局重挂）、卡片窗口与主窗口的底栏/导航栈隔离、返回门控失效时独立计时兜底。本仓同样用 Navigation 3 但**无伴窗场景**，平板/双栏/多窗口形态未做。**量级 M 起；前提：立项伴窗支持时先读这批 fix**，现在不动。

### 判据记账（4 条）

- **设置流订阅合并 + 同步初值缓存**（`c801c04b6`、`3b31db45d`）：多个设置流订阅合并为单订阅 + 初值同步缓存，防冷启动 N 个 flow 各自重放全量设置。本仓 `SettingsStore` 单 flow 体系暂无此病，多页同启出现订阅爆炸时对照。
- **还原 M3 官方形状与 HCT 配色角色**（`1892f8711`）：主题魔改过头后回官方语义（形状 token 不自创、颜色角色走 HCT）。本仓 M3 主题贴官方，判据只在「形状/颜色角色别自创语义」。
- **内存 trim 系列**（`04b9f91ea` 后台立即裁剪图片缓存、`b9ae62582` 释放脱离的音视频资源、`924f0aeda` 按需捕获位图层、`a4996bb9a` 解耦高频状态）：对聊天图片缓存与消息渲染位图层通用——上游 #2365（发图 OOM）同族病，本仓出现图片内存压力时对照。
- **装饰动画门控延续 + baseline profile**（`bd1456364` 门控页面装饰动画与列表重排并补齐基准配置文件导航用例）：11-10 批候选 ④（可见性动效门控 `05c4e2ac5`）的延续实施。本仓该候选仍未实施，届时把「baseline profile 导航用例」一并记入验收面。

### 已有等价（1）

- **测试源集修复**（`a22a8113c` kotlin.test 换 JUnit4 让 Robolectric 生效、`28de946d3` mock NetworkCapabilities）：本仓测试源集已统一 JUnit4，无混用问题。

### 不适用

播放器大功能批（A-B 循环/弹幕偏移与导出/自由缩放/横屏顶栏自定义/AI 总结面板 `b555c736d`；自定义快捷键/外部拖放/平板剧场模式 `cfcf6855a`；自定义更多菜单 `a3134717c`）、动态类型持久化过滤与翻译（`6d545c142`）、精细关键词过滤升级（`fa510216e`）、镜像源开关与 GitHub Release 下载镜像（`372da0ce0`、`d3e7617a7`——本仓无应用内更新下载链路）、首启向导（`b9b4bec31`、`3cd7ecf74`）、设置共享容器转场与搜索定位（`de6942b57`）、楼中楼树状显示（`0518a2e0f`）、公开链接预览与文章解析（`1ccf76afd`）、弹幕/直播/番剧/评论/WBI/图标与发版件。

## 2026-11-23 → 11-24 增量评估（`1cc395bb7..7a1ce1ef7`，26 提交，v0.9.6 → v0.10.0）

> fetch：SSH。26 条中 19 条为播放器/手柄/TV 登录/评论性别/歌词/发版域（不适用）。**门控层本批 `9d2816df6` 触及 `NavigationBlurBlend`/`BlurRenderEffectCache`/`VideoCardNativeSnapshot`/`BottomBarScrollHidePolicy` 等玻璃与转场核心**。总评：**吸收 0 / 候选 0 / 判据记账 5 / 不适用其余**。

### 判据记账（5 条）

- **统一液态玻璃组件与共享容器转场**（`9d2816df6`）：玻璃弹窗宿主、导航模糊混合、BlurRenderEffectCache、视频卡片快照层与底栏滚动隐藏策略一起收口到统一玻璃组件体系。对本仓判据：① **BlurRenderEffectCache 的复用面**——本仓玻璃磨砂已有缓存，扩页面时对照「同一 renderEffect 不重复分配」；② **共享容器转场与模糊混合分层**——本仓若做页面级共享转场（如抽屉→详情）时对照其 blur blend 分层方案。不直接吸收（BiliPai 的 video card snapshot 场景本仓没有）。
- **菜单滚动提示与边缘回弹统一**（`95da5daaf`，新增 `AppMenuScrollHint.kt` 231 行）：玻璃弹窗与交互式菜单共用同一滚动提示几何——顶/底继续拖动按**力度收缩**、松手弹簧回弹、贴齐菜单右侧安全边距。本仓弹出菜单/抽屉列表如做拖拽手感，对照该几何（力度→收缩量的映射 + 弹簧参数）。
- **主题切换转场与外观快切**（`e67da543d`）：切主题时做视觉过渡而非瞬切 + 外观长按快切。本仓外观切换为瞬切；若用户反馈生硬可对照（量级 M，暂无诉求）。
- **DNS 缓存 / 播放预取 / 后台内存回收**（`1bb0ed3d5`）：`BackgroundMemoryTrimPolicy` 阈值调整 + 重磅 baseline profiles（13.6 万行）+ 入口播放预取策略。延续昨日 trim 系列判据；**baseline profile 随大版本回填**的做法与本仓「bd1456364 判据」同源——本仓若启用 baseline profile，验收面里加导航用例。
- **测试基建回归**（`5d64b1665`）：昨日刚统一 JUnit4，今天就出现 `MenuScrollHintGeometryTest` 误用 JUnit 4 导入导致 PerfGuard 编译失败。教训判据：**导入规范类回归要靠门禁测试在编译期兜住**，与本仓 `PagingFlowGuardsTest` 源码扫描守卫同思路——本仓测试源集若有新引入 runner，同样加导入门禁。

### 不适用

播放手势/进度条/待播队列（`f81f96aea`）、边缘手势与计数弹幕与大屏影院（`5a46492a9`）、顶部操作栏拖拽裁切修复（`e9acfd758`）、手柄控制引擎与设置模块（`74b4f144f`、`247b183db`）、TV 扫码登录与首启登录入口（`959d3330e`）、新手推荐插件组合与插件卡片玻璃背景（`f2e4cd47b`）、收缩圆钮跟随页图标（`8dd253195`）、聚合视频时长（`fa0068dd3`）、弧面歌词与听视频库筛选（`85994e927`）、播完定时关闭（`b5c5524b5`）、评论性别三连（`52d07a02f`、`a406b4a23`、`7fe9f8ba8`）、两个 release 件与两个 merge 件。

## 2026-11-25 增量评估（`7a1ce1ef7..origin/main`，15 提交，v0.10.1 → v0.10.2）

> fetch：SSH。**门控层零触及**。15 条中 8 条为播放器/下载/插件/文档站/发版域（不适用）。总评：**吸收 0 / 候选 0 / 判据记账 5 / 不适用其余**。

### 判据记账（5 条）

- **共享元素转场稳定性 + 首帧闪黑**（`ac70777c6` 强化系统金标与安卓共享元素转场稳定性并修复首帧闪黑）：首帧闪黑根因与「转场快照层首帧未就绪即上屏」同族——本仓液态玻璃/抽屉若引入共享元素转场，把首帧就绪判定记入验收面。
- **自研共享元素转场修复 + 离线播放与网页共享容器**（`726c767e2`）：延续 `9d2816df6`（11-24 判据）的伴窗/共享容器落地修补——若本仓立项伴窗，两批一起读。
- **底部弹窗重做 + 预测性返回默认接入**（`13cea9c92`）：自绘弹窗统一接入预测性返回手势（延续 11-17 `9c1c58be9` 判据，从「挂账观察」进入「实施参考」——实施时以其为样板）。
- **多账号会话隔离 + 在途请求合并**（`72e08701c`）：多账号下请求归属与会话隔离、相同在途请求合并去重。本仓单账号暂无此病，判据挂账。
- **状态管理与并发优化双 refactor**（`0e1a118b0` 消息/搜索/关注/登录/评论/备份分享、`74f00fa27` 首页/动态/个人主页/空间/设计系统）：高频页并发状态收口——延续 11-24「设置流订阅合并」判据族。

### 不适用

长按无极调速与模糊倍速动效（`f56e4159b`）、离线缓存搜索排序与番剧/直播/听视频优化（`3273a16a0`）、竖屏连播预取与音视频轨性能（`86dd55d77`）、听视频返回按钮避让与振动/后台内存/更新弹窗渠道（`6c5cf90d7`）、BPX 扩展工坊与装扮皮肤亮度采样（`224568f0b`）、文档站部署两连（`fd1073241`、`3c4d59bcd`）、两个 release 件。

### 借鉴判定细化（11-26 复核：吸收 0 维持，5 条判据的实施面核实）

逐条读了实际提交，结论：**均无本仓近期实施面**，但手法价值分级如下——

- `ac70777c6`（转场稳定性 + 首帧闪黑）：**手法可复用**。(a) closeDetail/openDetail 的 `sessionToken`（op token 防过期协程写回）与本仓「清理竞态防护」同族（如 `ManualCompressionRegistry` 的条件化注销），可作为通用并发范式随手引用；(b) 首帧就绪门控（`detailContentReady` 先 false、转场完成才放行真内容）——本仓未引入共享元素转场，仅记验收面。
- `13cea9c92`（底部弹窗 + 预测性返回）：**实施面为零**。其手法建立在自绘弹窗（AppWindow + window 级 `NavigationBackHandler` + progress 驱动 graphicsLayer）之上；本仓弹窗是 M3 `ModalBottomSheet`（material3 1.5.0-rc01，预测性返回已内置）。「实施参考」的意义仅在于：**若本仓未来某弹窗因 IME 协调/窗口化需求脱离 M3 体系自绘**，以其为样板——手势帧 `snap()` 跟手、收尾 spring 分层、`try/finally` 保证 dismiss 收尾。
- `726c767e2`（伴窗修补）：本仓无伴窗立项，挂账不变（立项时与 `9d2816df6` 合并阅读）。
- `72e08701c`（多账号隔离/在途请求合并）：本仓单账号，无此病。「相同在途请求合并去重」本仓已有同构机制（`AuxJobRegistry` 单飞 + deferred 合并），无需动。
- `0e1a118b0`/`74f00fa27`（双 refactor，共 113 文件 ±7000 行）：BiliPai 域特定（消息/评论/首页/动态），与本仓页面域无交集；「高频页并发状态收口」手法延续 11-24「设置流订阅合并」判据族，本仓当前无同病页面，吸收面为零。

## 2026-11-28 增量评估（`13cea9c92..5e17eea67`，55 提交，v0.10.2 → v0.10.7）

> fetch：SSH（`ssh-fresh/main`）。上轮 11-25 已评至 `13cea9c92`，本节锚点从其后起算（`7a1ce1ef7..HEAD` 全量 70 减去上轮 15）。**门控层零触及**（玻璃组件改动在上游参考实现侧，不在本仓门控面）。总评：**吸收 0 / 候选 0 / 判据记账 5 / 不适用其余（~50：Wear OS 手表协同+微件+磁贴、Media3 Cast 投屏、画面识字/批注/片段剪辑、软硬解策略、剧场/直播/动态/番剧域、发版与文档站）**。

### 判据记账（5 条）

- **液态玻璃透镜与提色缓存复用**（`2d0e27d97` 复用液态玻璃透镜与封面提色缓存并优化动态解码）：玻璃效果组件与采样/提色结果复用而非每处重建——本仓液态玻璃观察期中，若性能面出问题先查这里。
- **超长组合宿主拆分**（`a3ac6b569` 拆分超长组合宿主并优化番剧选集交互）：与 11-07 起的 longfile 台账互证——Compose 超长宿主是编译期/重组期的双重债务，拆分纪律两家一致。
- **独立 SurfaceView 弹幕宿主 + 自适应帧率 + 特效热控限频**（`217c33726`）：自适应帧率与 NMoi D360「滑动 120 帧」、11-24「帧率投真实输出面」三源互证——帧率偏好挂高刷面、按内容热度限特效，进 §二 帧率判据族。
- **多节点并行分块下载 + 自适应并发调度**（`a4095e284`）：自适应并发（按节点健康调并发数）与本仓工具车道并行（批内连续并行上限 4）同族——并发上限应随对端/资源状态浮动，记判据。
- **全端软解过载与弱网一键降级提示**（`d2b19dd2b`）：过载/弱网时给用户显式降级入口——诚实降级族（本仓失败阶梯同域互证：降级是可选项要外显，不是静默兜底）。

## 2026-11-28 → 12-19 性能专项增量评估（2026-12-20，`5e17eea67..e44cced2a`，391 提交，v0.10.7 → v0.14.6）

> 同步方式：本地克隆 `F:\build\projects\BiliPai` 直连 `fetch`（`-c http.proxy= -c https.proxy=`），`main` 从 `f87566b86`（v0.7.9-beta.5）快进 **732 提交**至 `e44cced2a`（v0.14.6，旧分支 `ssh-fresh/main` 停在 `5e17eea67` 原样保留）。本节承接上节 11-28 锚点 `5e17eea67`（+391 提交），补做 12-06 / 12-12 / 12-20 标题级复检未深读的 17+ 条 `perf(...)` 源码级精读，并结合本仓源码与现有 Release DEX（`classes.dex` / `classes2.dex` / `classes3.dex`）实测核验。
> **总评：已吸收 10（P1×3 + P2×3 + P3×4，Batch 1–5 全部落地并真机验收）/ 已有等价 3 / 不适用其余。** 分批排期与契约红线见 [design-bilipai-perf-adoption-2026-12-20.md](../../design/completed/design-bilipai-perf-adoption-2026-12-20.md)，Batch 1–4 验收见 [bilipai-perf-adoption-2026-12-20.md](../../design/verification/bilipai-perf-adoption-2026-12-20.md)（Primary DEX `app/androidrik` 0→352 / 78.7%、冷启 `TotalTime` P50 1,132.5→819.5 ms、超大方法 35,800→<4,550），Batch 5 验收见 [bilipai-perf-batch5-2026-12-20.md](../../design/verification/bilipai-perf-batch5-2026-12-20.md)（冷启 `TotalTime` P50 再降至 795.5 ms / P90 821.4 ms、`gfxinfo` P90–P99 400 ms、设置页玻璃滚动 jank 2.23%）。

### 候选（P1×3 + P2×3）

1. **P1 · 重建并净化 Baseline Profile & Startup Profile**（BiliPai `110428904`：`capture_manual_baseline_profile.sh` 严格拆分冷启/全路径，剔除 Firebase/GMS/tracing/`ProfileInstallerInitializer` 等非热路径噪音并带 `check` 覆盖报告）。
   - 本仓实证：[baseline-prof.txt](../../../app/src/release/generated/baselineProfiles/baseline-prof.txt) 与 [startup-prof.txt](../../../app/src/release/generated/baselineProfiles/startup-prof.txt) 仍停留在 **2026-10-11** 改包名前，两者完全等大（各 57,410 行 / 6.2 MB），含 **10,333 条失效的 `me/rerere/` 规则**，而 **`app/androidrik/` 为 0 条**。
   - 现有 Release DEX 实扫（`app/build/intermediates/dex/release/minifyReleaseWithR8/` 下三个 `classes*.dex`）：Primary DEX（`classes.dex`，4.2 MB）里 `app/androidrik/` 业务类数为 **0**，全部 1,703 个业务类被挤进 15.7 MB 的 `classes2.dex`（外加 `classes3.dex` 6 个）。[BaselineProfileGenerator.kt](../../../app/baselineprofile/src/main/java/app/androidrik/baselineprofile/BaselineProfileGenerator.kt#L37-L59) 当前单条 `includeInStartupProfile = true` 混采冷启与发消息滚动，需拆分纯冷启与全路径并在重构热路径后重采。
2. **P1 · Release DEX 超大方法体积门禁 + 拆分 `GenerationHandler` 超大协程状态机**（BiliPai `27b316aa1` / `2009565ab`：`check_dex_method_size.py` 盯 ART `huge-method-max-instructions` 默认 10,000 Dalvik code units 阈值与 16,384 编译器上限，配基线棘轮）。
   - 本仓实证（实扫现有 Release DEX + `mapping.txt` 反查）：检出 **2 个超过 10,000 阈值的方法**，居首即最热业务循环 `GenerationHandler$generateText$1.invokeSuspend$runLoop`（54 个捕获参数，混淆名 `rx5.w`），高达 **35,800 code units**（3.58× ART 跳过 AOT 阈值、2.18× 编译器上限）；次为三方 `Html5EscapeSymbolsInitializer.initializeHtml5`（`pk0.I`，14,303）。逼近阈值有 `AppDatabase_Impl...onValidateSchema`（8,707）、`LanFamilyStore.apply`（7,408）、`MhchemParser.<clinit>`（5,386）、`SettingSearchIndex.<clinit>`（4,885）。
   - 拟在 [verify_r8_output.py](../../../scripts/verify_r8_output.py) 体系旁增补 DEX 超大方法扫描棘轮，并将 [GenerationHandler.kt](../../../app/src/main/java/app/androidrik/rikkahub/data/ai/GenerationHandler.kt#L529) 的 `runLoop` 拆压回 10,000 以下。
3. **P1 · WebView 移出玻璃采样源 + 生命周期与定时器租约暂停**（BiliPai `52f0a87ef` + `7ca6b2c2a` `WebViewProcessTimerBudget.kt`）。
   - 本仓实证：[WebViewPage.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/webview/WebViewPage.kt#L89-L161) 直接使用 [GlassTopBarScaffold.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/haze/GlassTopBarScaffold.kt#L101-L108)，页面玻璃开启时 `WebView` 被无条件包进 `hazeSourceCompat`；[WebView.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/webview/WebView.kt#L179-L315)（服务全屏页、文件预览与聊天内联图表，上限 2 槽）未接 `onPause`/`onResume` 及租约化 `pauseTimers`/`resumeTimers`。
   - **关键红线**：[JsPluginRuntime.kt](../../../app/src/main/java/app/androidrik/rikkahub/data/plugin/js/JsPluginRuntime.kt#L179) 与 `WebViewJsSyntaxChecker` 也在同进程创建 `WebView`，`pauseTimers()` 为进程级全局开关，必须一并纳入租约表防止离开 UI 误冻住后台 JS 插件。暂不跟进 BiliPai 的独立 `:web` 进程隔离。
4. **P2 · 后台内存收敛窗口对齐 Cached Apps Freezer + 非侵入 PSS 采样**（BiliPai `7ca6b2c2a` + `27198dfc0` `background_pss.py`）。
   - 本仓实证：[BackgroundMemoryTrimPolicy.kt](../../../app/src/main/java/app/androidrik/rikkahub/utils/BackgroundMemoryTrimPolicy.kt#L32-L34) 仍为 `BACKGROUND_IMAGE_TRIM_DELAY_MS = 45_000L`、轻剪 64 MiB / 深剪 32 MiB，晚于 Android 12+ Cached Apps Freezer（5–10s 冻结窗口）。拟收紧至 ~6s + 深剪 12–16 MiB 并连带释放可重建派生缓存（`BubbleShaderTiles` / `GlassStyleCache`），配不触发 GC 的 PSS 采样脚本对照验收。
5. **P2 · Coil 图片客户端与 LLM 主 `OkHttpClient` 连接池/调度器隔离**（BiliPai `73e70a4ed`）。
   - 本仓实证：[StartupGate.kt](../../../app/src/main/java/app/androidrik/rikkahub/StartupGate.kt#L55-L74) 将 [DataSourceModule.kt](../../../app/src/main/java/app/androidrik/rikkahub/di/DataSourceModule.kt#L276-L359) 唯一 `OkHttpClient`（10 分钟读超时，挂 `RequestLoggingInterceptor` / `AIRequestInterceptor` / JSON `Content-Type` 改写拦截器）直喂 Coil，与长寿命 LLM SSE/MCP 争用连接池与 `Dispatcher` 并污染请求日志环。拟派生专用图片客户端（保留两层代理与协议设置，独立连接池/调度器/30s 超时，剥离业务与请求日志拦截器）并纳入后台空闲连接回收。
6. **P2 · Shimmer 零分配 Shader 缓存 + `DotLoading` 消除逐帧重组**（BiliPai `570fe5559` `SkeletonBreathing.kt`）。
   - 本仓实证：[Shimmer.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/modifier/Shimmer.kt#L46-L126) 虽已接视口门控，但仍使用 `composed {}`、`onGloballyPositioned` 写尺寸状态，且在 `drawWithContent` 中每帧新建 `Brush.linearGradient`；[DotLoading.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/ui/DotLoading.kt#L34-L54) 用 `.alpha(alpha)` 在组合阶段读取动画值引发逐帧重组。拟改 `drawWithCache` 缓存单个 `LinearGradient` + 复用 `Matrix.setTranslate`/`setLocalMatrix`，并将 `DotLoading` 的 `.alpha` 移入 `graphicsLayer { alpha = ... }`。

### 已落地原 P3 池（4 项，原按需观察 → 已在 `B2-5` 与 Batch 5 全部吸收）

- **#7 液态玻璃滚动期降负 & 运行时掉帧/温控守卫**（BiliPai `b6a320999` / `8e7cbcab6` / `a70dd7271`）：对照 [GlassStyleCache.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/haze/GlassStyleCache.kt) 与 [RecoverableVisualEffects.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/haze/RecoverableVisualEffects.kt)，当前未做滚动期降采样/色散退避与 `State<Boolean>` 零重组降级通道；建议先借 BiliPai `manual_perf_probe.py`（`401df43a4`）真机采四处玻璃同开的 P95/Jank 再定。
- **#8 设置全局搜索索引预解析缓存**（BiliPai `1e37d37ae`）：[SettingGlobalSearchPage.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/search/SettingGlobalSearchPage.kt#L77-L84) 当前每次键入 `query` 都全量调用 `resources.getString()` 与 `lowercase` 规范化，改为按 `(configuration, resources, taskCenterEnabled)` 预解析缓存约 15 行。
- **#9 冷启动 `postReadyInit` 后台任务错峰**（BiliPai `34c73bfe6` / `35ca60a83`）：[RikkaHubApp.kt](../../../app/src/main/java/app/androidrik/rikkahub/RikkaHubApp.kt#L527-L680) 在 Ready 瞬间并发起十余条磁盘清理/迁移/同步协程（叠加 [DataSourceModule.kt](../../../app/src/main/java/app/androidrik/rikkahub/di/DataSourceModule.kt#L372) 的 `createdAtStart = true`），待冷启基线数据出来后再决定将非首帧维护任务后移 2–3s。
- **#10 Kotlin Daemon G1GC 与空闲超时**（BiliPai `2009565ab`）：[gradle.properties](../../../gradle.properties) 可按需补充 `kotlin.daemon.jvmargs`（G1GC + 16m Region + `SoftRefLRUPolicyMSPerMB=50`）与 `org.gradle.daemon.idletimeout=1800000`，缓解长会话多轮 Compose 增量编译堆碎片。

### 已有等价与不适用

- **流式 JSON 解码**（`73e70a4ed`）：本仓最大静态 JSON [ModelsDevCatalog.kt](../../../ai/src/main/java/app/androidrik/ai/registry/ModelsDevCatalog.kt#L58) 已用 `decodeFromStream`，聊天流走 SSE 且未用 Retrofit；仅超大模型目录时按需替换。
- **装饰动效视口门控与根级 `ReduceMotion`**（`05c4e2ac5` / `a7f934d50`）：[DecorativeAnimationGate.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/motion/DecorativeAnimationGate.kt) 与 [ReduceMotion.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/motion/ReduceMotion.kt) 已落地（顺注：11-14 候选的剪贴板 ASM 守卫亦已落地为 `rikkahub.clipboard.guard`）。
- **设置多流去重**（`a70dd7271`）：本仓为单 `SettingsStore` 架构，不适用。
- **其余域外**：视频播放器 / 弹幕 / 封面可见键预取 / 共享容器跟手返回 / CDN 测速与 Cronet / BPX v2 插件运行时。
