# AppSkin 组件覆盖清单

由 `python scripts/audit_app_skin.py --write-report` 生成。策略和逐项理由保存在
`scripts/app_skin_coverage_exceptions.json`。仅在审计通过后更新本地清单。

## 基础控件入口

| 控件 | AppSkin 调用 | 保留原生调用 |
| --- | ---: | ---: |
| Button | 119 | 1 |
| OutlinedButton | 59 | 2 |
| TextButton | 699 | 6 |
| FilledTonalButton | 17 | 1 |
| OutlinedTextField | 348 | 0 |
| TextField | 27 | 0 |

调用名允许通过 import alias 保持原样；审计根据导入目标判定。统一封装内部的 Material 委托不计入页面调用。

| 区域 | AppSkin 调用 | 保留原生调用 |
| --- | ---: | ---: |
| startup/other | 3 | 5 |
| ui/activity | 7 | 5 |
| ui/components/ai | 51 | 0 |
| ui/components/cards | 4 | 0 |
| ui/components/charts | 4 | 0 |
| ui/components/files | 4 | 0 |
| ui/components/message | 38 | 0 |
| ui/components/richtext | 1 | 0 |
| ui/components/search | 5 | 0 |
| ui/components/security | 5 | 0 |
| ui/components/sketch | 5 | 0 |
| ui/components/ui | 32 | 0 |
| ui/components/webview | 1 | 0 |
| ui/components/workspace | 4 | 0 |
| ui/floating | 9 | 0 |
| ui/pages/agentrun | 8 | 0 |
| ui/pages/assistant | 143 | 0 |
| ui/pages/backup | 79 | 0 |
| ui/pages/chat | 148 | 0 |
| ui/pages/debug | 17 | 0 |
| ui/pages/extensions | 125 | 0 |
| ui/pages/favorite | 10 | 0 |
| ui/pages/history | 4 | 0 |
| ui/pages/home | 5 | 0 |
| ui/pages/imggen | 5 | 0 |
| ui/pages/log | 1 | 0 |
| ui/pages/mediacreation | 22 | 0 |
| ui/pages/plugins | 20 | 0 |
| ui/pages/search | 3 | 0 |
| ui/pages/setting | 475 | 0 |
| ui/pages/stats | 2 | 0 |
| ui/pages/subagent | 7 | 0 |
| ui/pages/taskcenter | 6 | 0 |
| ui/pages/translator | 13 | 0 |
| ui/theme | 3 | 0 |

## 继承 MaterialTheme 的宿主

这些宿主默认读取全局形状、字体、配色；数量不代表其所有内部样式已可配置。
显式形状优先，固定圆角另见下面的逐项清单。

| 宿主 | 调用数 |
| --- | ---: |
| Card | 136 |
| OutlinedCard | 18 |
| ElevatedCard | 1 |
| DropdownMenu | 1 |
| ExposedDropdownMenu | 2 |
| AlertDialog | 146 |
| BasicAlertDialog | 4 |
| ModalBottomSheet | 98 |
| TopAppBar | 19 |
| CenterAlignedTopAppBar | 1 |
| LargeTopAppBar | 0 |
| MediumTopAppBar | 0 |
| LargeFlexibleTopAppBar | 67 |
| MediumFlexibleTopAppBar | 0 |
| IconButton | 280 |
| FilledIconButton | 18 |
| FilledTonalIconButton | 13 |
| OutlinedIconButton | 0 |
| FilterChip | 117 |
| AssistChip | 4 |
| InputChip | 4 |
| SuggestionChip | 1 |
| ListItem | 42 |
| Slider | 37 |
| Switch | 239 |

## 已接入的共享宿主

共享宿主使用全局或子域 token；宿主行为、显式覆写和最小触控尺寸继续由组件控制。

| 宿主 | 调用数 |
| --- | ---: |
| CardGroup | 93 |
| FormItem | 200 |
| Select | 28 |
| SelectTextField | 17 |
| SegmentedPill | 33 |
| Tag | 47 |
| ToggleSurface | 5 |
| ExpressivePopup | 33 |
| ErrorCard | 2 |
| ChartCard | 5 |
| CodeHighlightText | 3 |
| HighlightCodeBlock | 8 |
| DiffView | 6 |

## 保留的形状及原生控件

每项注明来源、表达式和保留理由。新增或增加同类绕过会使审计失败；删除条目后也必须清理过期例外。

| 来源 | 表达式 | 理由 |
| --- | --- | --- |
| [StartupGate.kt:197](../../../app/src/main/java/app/androidrik/rikkahub/StartupGate.kt#L197) | `Button(...)` | Startup/recovery runs before settings are available; GateTheme must not depend on AppSkin loading. |
| [StartupGate.kt:118](../../../app/src/main/java/app/androidrik/rikkahub/StartupGate.kt#L118) | `TextButton(...)` | GateTheme handles restore expiry, downgrade and recovery confirmations before settings and skin loading. |
| [StartupGate.kt:135](../../../app/src/main/java/app/androidrik/rikkahub/StartupGate.kt#L135) | `TextButton(...)` | GateTheme handles restore expiry, downgrade and recovery confirmations before settings and skin loading. |
| [StartupGate.kt:158](../../../app/src/main/java/app/androidrik/rikkahub/StartupGate.kt#L158) | `TextButton(...)` | GateTheme handles restore expiry, downgrade and recovery confirmations before settings and skin loading. |
| [StartupGate.kt:167](../../../app/src/main/java/app/androidrik/rikkahub/StartupGate.kt#L167) | `TextButton(...)` | GateTheme handles restore expiry, downgrade and recovery confirmations before settings and skin loading. |
| [ui/activity/RecoveryExport.kt:162](../../../app/src/main/java/app/androidrik/rikkahub/ui/activity/RecoveryExport.kt#L162) | `OutlinedButton(...)` | Startup/recovery runs before settings are available; GateTheme must not depend on AppSkin loading. |
| [ui/activity/RecoveryExport.kt:170](../../../app/src/main/java/app/androidrik/rikkahub/ui/activity/RecoveryExport.kt#L170) | `OutlinedButton(...)` | Startup/recovery runs before settings are available; GateTheme must not depend on AppSkin loading. |
| [ui/activity/SafeModeActivity.kt:292](../../../app/src/main/java/app/androidrik/rikkahub/ui/activity/SafeModeActivity.kt#L292) | `TextButton(...)` | Crash recovery runs under GateTheme before AppSkin settings are guaranteed available. |
| [ui/activity/SafeModeActivity.kt:314](../../../app/src/main/java/app/androidrik/rikkahub/ui/activity/SafeModeActivity.kt#L314) | `TextButton(...)` | Crash recovery runs under GateTheme before AppSkin settings are guaranteed available. |
| [ui/activity/SafeModeActivity.kt:225](../../../app/src/main/java/app/androidrik/rikkahub/ui/activity/SafeModeActivity.kt#L225) | `FilledTonalButton(...)` | Crash recovery runs under GateTheme before AppSkin settings are guaranteed available. |
| [ui/components/ai/AsrButton.kt:222](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/ai/AsrButton.kt#L222) | `RoundedCornerShape(barWidth / 2)` | Audio waveform bar caps follow the bar width; these are visualization geometry. |
| [ui/components/charts/ChartCard.kt:157](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/charts/ChartCard.kt#L157) | `RoundedCornerShape(2.dp)` | Legend color mark geometry, independent of the surrounding skinned chart card. |
| [ui/components/charts/ChartTable.kt:142](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/charts/ChartTable.kt#L142) | `RoundedCornerShape(2.dp)` | Table column color mark geometry; does not control the skinned container. |
| [ui/components/drawer/ChatScalingDrawer.kt:208](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/drawer/ChatScalingDrawer.kt#L208) | `RoundedCornerShape(ChatDrawerSpec.CORNER_RADIUS_END * p)` | Gesture progress drives the outer navigation transform; drawer content has its own AppSkin slot. |
| [ui/components/message/ChatBubbleSurface.kt:71](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/message/ChatBubbleSurface.kt#L71) | `RoundedCornerShape( topStart = radius, topEnd = radius, bottomStart = radius, bottomEnd = tail, )` | Already reads the ChatAppearance bubble radius and tailCornerDp geometry. |
| [ui/components/message/ChatBubbleSurface.kt:73](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/message/ChatBubbleSurface.kt#L73) | `RoundedCornerShape( topStart = radius, topEnd = radius, bottomStart = tail, bottomEnd = radius, )` | Already reads the ChatAppearance bubble radius and tailCornerDp geometry. |
| [ui/components/message/ChatBubbleSurface.kt:76](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/message/ChatBubbleSurface.kt#L76) | `RoundedCornerShape(radius)` | Already reads the ChatAppearance bubble radius and continuous slice edges. |
| [ui/components/message/ChatBubbleSurface.kt:77](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/message/ChatBubbleSurface.kt#L77) | `RoundedCornerShape( topStart = if (segment.first) radius else 0.dp, topEnd = if (segment.first) radius else 0.dp, bottomStart = if (segment.last) radius else 0.dp, bottomEnd = if (segment.last) radius else 0.dp, )` | Already reads the ChatAppearance bubble radius and continuous slice edges. |
| [ui/components/message/MessageQuoteCard.kt:79](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/message/MessageQuoteCard.kt#L79) | `RoundedCornerShape(2.dp)` | Thin quote accent bar cap, retained as a structural marker. |
| [ui/components/ui/AppSkinComponents.kt:89](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/ui/AppSkinComponents.kt#L89) | `RoundedCornerShape(radius.dp)` | Token-to-shape adapter; values come from AppSkin, not a fixed host style. |
| [ui/components/ui/AppSkinComponents.kt:89](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/ui/AppSkinComponents.kt#L89) | `RoundedCornerShape((radius * .7f).dp)` | Token-to-shape adapter; values come from AppSkin, not a fixed host style. |
| [ui/components/ui/CardGroup.kt:243](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/ui/CardGroup.kt#L243) | `RoundedCornerShape(topStart = top, topEnd = top, bottomStart = bottom, bottomEnd = bottom)` | Already reads grouped-card tokens and animates the resolved corners. |
| [ui/components/ui/CardGroup.kt:317](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/ui/CardGroup.kt#L317) | `RoundedCornerShape(0.dp)` | Non-flat group item delegates outer corner clipping to the enclosing CardGroup container. |
| [ui/components/ui/CardGroup.kt:430](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/ui/CardGroup.kt#L430) | `RoundedCornerShape( topStart = topCorner, topEnd = topCorner, bottomStart = bottomCorner, bottomEnd = bottomCorner, )` | Already reads grouped-card tokens and animates the resolved corners. |
| [ui/components/ui/ChainOfThought.kt:101](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/ui/ChainOfThought.kt#L101) | `RoundedCornerShape(it.dp)` | Explicit reasoning appearance override; otherwise uses global shape tokens and the reasoning panel slot. |
| [ui/components/ui/Favicon.kt:29](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/ui/Favicon.kt#L29) | `RoundedCornerShape(25)` | Site identity image mask; an explicit caller shape remains supported. |
| [ui/components/ui/ImagePreviewDialog.kt:174](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/ui/ImagePreviewDialog.kt#L174) | `RoundedCornerShape(50)` | Image-viewer counter contrast capsule; content overlay geometry is retained. |
| [ui/components/ui/Switch.kt:108](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/ui/Switch.kt#L108) | `RoundedCornerShape(50)` | Switch track geometry stays proportional to the thumb and track dimensions. |
| [ui/pages/chat/ContextCapacitySheet.kt:237](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/chat/ContextCapacitySheet.kt#L237) | `RoundedCornerShape(50)` | Progress track end caps; action surfaces already use AppSkin button shapes. |
| [ui/theme/AppSkinPanel.kt:58](../../../app/src/main/java/app/androidrik/rikkahub/ui/theme/AppSkinPanel.kt#L58) | `RoundedCornerShape(it.dp)` | Already reads the requested panel radius; host fallback applies only when it is absent. |
| [ui/theme/AppSkinTheme.kt:58](../../../app/src/main/java/app/androidrik/rikkahub/ui/theme/AppSkinTheme.kt#L58) | `RoundedCornerShape(it.dp)` | Global token-to-Material shape adapter via shapeForRadius(), including derived Expressive tiers. |
| [ui/theme/BuiltinChatAppearancePlugin.kt:85](../../../app/src/main/java/app/androidrik/rikkahub/ui/theme/BuiltinChatAppearancePlugin.kt#L85) | `RoundedCornerShape(24.dp)` | Demonstration plugin renderer explicitly owns this badge shape; plugin renderers can override host defaults. |
| [ui/theme/SmoothCornerShape.kt:95](../../../app/src/main/java/app/androidrik/rikkahub/ui/theme/SmoothCornerShape.kt#L95) | `RoundedCornerShape(topStart, topEnd, bottomEnd, bottomStart)` | CornerBasedShape.lerp() fallback to standard rounded-corner interpolation during shape transitions. |

## 审计边界与剩余项目

- 本清单检查应用 Kotlin 源码的六类基础控件入口与直接 RoundedCornerShape 构造；不把调用比例当成整个应用完成度。
- 页面结构尺寸、触控最小尺寸、语义状态色和内容数据保持宿主控制；不能把全部 dp/颜色机械改成皮肤参数。
- 自有 HTML、终端默认色/字号与画布工作区/新画纸已接入 embedded 契约，详见 [嵌入式渲染器说明](design-app-skin-embedded.md)。
- 远程网页、作者 CSS、ANSI/OSC 显式配色、已有画纸/笔画及公式/SVG 图形颜色保留自身内容协议。
- 自定义插件渲染器可显式覆盖形状/字体；只能约束已采用契约的宿主，不能强制未知插件遵守。
- 已提供 [本地资源包 v1](design-skin-packages.md)：字体、应用内 Logo、默认聊天背景和槽位纹理的安装/升级/卸载。
- 已提供 [全局试穿、一步撤销及包版本回滚](design-skin-trials-and-rollback.md)。
- 已提供 [明暗、大字体、对比度与性能验收基线](design-skin-acceptance.md)，逐路由结果见其生成矩阵；不等同于所有皮肤/状态的无障碍认证。
- 全局图标集合、全页面壁纸、资源回收、跨进程设置撤销、发布版及更多设备的性能测量仍待完成。
