# 会话配置盒模式开关：盒呈现 + 附件面板/输入栏合并 · 立项方案

> **状态**：**已实施**（2026-12-06 第二版 + 七项裁决，P0–P4 均已落地；状态行与冲突结论已于 2026-12-31 IA-RoundA 校准）。本文件保留 2026-12-06 立项与真机验收现场，**现行开关位置、群聊面板规则、弹窗命名与作用域图例以紧随其后的「现行 IA 校准（2026-12-31 IA-RoundA）」及当前代码为准**。

> **七项裁决**（2026-12-06，用户拍板，见 §十四）：模型不进盒 / 默认开 / 不加上下文读数 /
> 开态面板不留压缩与预览 / 开关原裁决放「常规」页（现正名为「聊天与输入」，见顶部校准） / 盒标题「会话配置盒」 / 关态形状 = pre-box（不补工具入口）。
> **一句话**：一个显示开关决定「会话配置盒模式」——**开 = 盒呈现**，并把散在「+」附件面板与输入栏里的
> **配置类**入口收进盒；**关 = 盒完全不呈现（连入口一起消失）**，所有入口回到无盒的经典形态。
>
> **与第一版的关键差异（2026-12-06 追加约束）**：盒的**呈现**也归这个开关管。因此「关」不再等于
> 「今天的 3 件薄盒」，而是回到**薄盒上线之前**（`ba5cd61a0a` 前）的经典形态。3 件薄盒不再是可达状态。

> ---
>
> ### 现行 IA 校准（2026-12-31 IA-RoundA）
>
> 以下为**当前代码事实**，正文 §一～§十五 中与之冲突的 2026-12-06 原始表述仅作立项历史留档（原文处已就近加注）：
>
> 1. **开关位置与所在页正名**：开关 `chatInputConfigBox`（标题资源 `setting_display_page_chat_config_box_title`）现位于 **设置首页 → 聊天与输入**（原「常规」；页标题资源改为 `setting_chat_input_title`「聊天与输入」，宿主路由 `Screen.SettingPreferencesGeneral` 不变，宿主文件 [SettingPreferencesGeneralPage.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/SettingPreferencesGeneralPage.kt)）的**未折叠主卡第 2 行**（锚点 `chat.config_box`，紧随「回车发送」`chat.send_on_enter` 之后，见 [GeneralPageSections.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/GeneralPageSections.kt) 的 `chatInputMainItems` 与 [ChatInputPageSpec.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/ChatInputPageSpec.kt)）。「常规」「general」等旧叫法保留在搜索别名 `KW_CHAT_INPUT_PAGE` 中，搜索可直接定位 `chat.config_box` 并高亮。开关写回目标不变，仍是 `DisplaySetting.chatInputConfigBox`。
> 2. **群聊与面板瘦身规则修正（B4 独立 fix `a42b04e795`）**：盒本身仍按 `configBoxOwnsConfig(configBox, groupChat) = configBox && !groupChat` 判定——**群聊不渲染会话配置盒、输入栏不出盒入口**（这条未变，见 [ChatInputSlotPolicy.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/ai/ChatInputSlotPolicy.kt)）。变化的是 **`+` 附件面板纯附件化条件**：现行为 `(chatInputInteractionMode == HUB_RING || chatInputConfigBox) && assistant.groupChatContext == null`（`pureAttachmentsOnly`，见 [FilesPicker.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/ai/FilesPicker.kt)）。即 **单聊**在开配置盒或圆环模式下只留 6 个附件来源按钮；**群聊**下 `pureAttachmentsOnly` 恒为 `false`，经典面板配置行完整保留，不再因圆环模式或盒开关被整体隐藏（消除了群聊圆环/面板组合下的入口缺口）。
> 3. **群聊两个弹窗正名与互注（B4-4C `61e9a7290e`）**：`group_config_sheet_title` 改为「**群聊发言与规则**」（`GroupConfigSheet`，成员发言与群规则），`grp_cap_title` 改为「**群聊能力与扩展**」（`GroupCapabilitiesSheet`，能力/工具/扩展配置；圆环在群聊下的配置扇区无障碍标签 `ChatHubRingBar` 也使用该标题）。两处文案互相注明对方入口，消除原先两个同名/近似「群聊配置」弹窗的心智混淆。
> 4. **作用域徽标与四类存储图例（B4-4B `a9782a2900`）**：配置盒及搜索/思考/权限/记忆/工作区/扩展子页统一使用非点击徽标 `SettingScopeBadge`（[SettingScopeBadge.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/ui/SettingScopeBadge.kt)，非 `FilterChip`，避免读屏误报为可切换控件）：`INHERITED`（继承助手默认）、`SESSION_OVERRIDE`（本会话已覆写）、`SESSION_LOCAL`（仅本会话）、`ASSISTANT`（助手级）、`GLOBAL`（全局）、`MODEL_BUILTIN_GLOBAL`（全局（模型内置））。内置搜索按真实写回通道区分：订阅/支持会话回调的内置搜索标「仅本会话」，非订阅写全局 `Model.tools` 的内置搜索标「全局（模型内置）」并附提示「会修改此模型在所有会话中的内置搜索工具」，**不再用「聊天模型」冒充作用域**。页底图例（`session_control_scope_note`）明确四类存储：**会话覆写**（仅搜索、思考、本地工具、MCP、技能 5 类，顶部「恢复助手默认」也只重置这 5 类）· **仅本会话**（权限模式、记忆开关、CWD 目录等，不受「恢复助手默认」影响）· **助手级**（默认模板与工作区绑定，换绑工作区会清空本会话 CWD）· **全局**（模型内置搜索与默认搜索服务）。`SearchPicker` 顶部标明「选择默认搜索服务（全局生效）」，`ExtensionSelector` 顶部横幅按 Tab 动态标注作用域。
> 5. **配置盒小圆点只按会话偏离点亮（B4 独立 fix `f6131b5fe5`）**：入口小圆点谓词收敛为 `hasSessionConfigDeviations`（`hasSessionOverrides || memoryDisabled || permissionModeDeviated`），只反映「本会话偏离助手默认」，不再混入继承生效的搜索开/思考档位/内置搜索挂载状态（修复了默认即非纯自动时圆点恒亮的问题）。

## 一、问题（三条症状，均有代码证据）

> 时点说明：本节表格与下文行号引用均为 **2026-12-06 立项时点**的代码快照（行号未随后续重构回改），用于追溯立项依据；现行槽位条件以 `ChatInputSlotPolicy` 与 `FilesPicker` 的 `pureAttachmentsOnly` 为准。

| # | 症状 | 证据 |
|---|---|---|
| S1 | **附件面板语义混杂**：6 个「产生附件」的按钮之后，还挂着 7 个配置/诊断/跳转行 | 按钮行 [FilesPicker.kt:165-178](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/ai/FilesPicker.kt#L165)；配置行 [184-319](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/ai/FilesPicker.kt#L184)。`docs/research/ui-simplification-proposal.md` §2.7 已记「压缩上下文/提示词预览混在附件语义里」 |
| S2 | **职责重叠、同一件事两个入口**：压缩在薄盒与面板各一处；思考档位在输入栏与薄盒各一处；记忆/上下文只在输入栏，工作区/MCP/扩展只在面板 | 压缩 [ChatConfigSheet.kt:118-127](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/chat/ChatConfigSheet.kt#L118) vs [FilesPicker.kt:258-272](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/ai/FilesPicker.kt#L258)；思考 [ChatInput.kt:391-407](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/ai/ChatInput.kt#L391) vs [ChatConfigSheet.kt:66-88](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/chat/ChatConfigSheet.kt#L66) |
| S3 | **输入栏图标拥挤且部分不可达**：低频组 4 个 + 常驻组 2 个，行内 `horizontalScroll` 兜底 | 图标装配 [ChatInput.kt:361-443](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/ai/ChatInput.kt#L361)、行 [610-654](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/ai/ChatInput.kt#L610)。pill + `chatInputIconFade` 开启时非输入态整组淡出（`alpha=0` + 屏蔽语义树）→ **连盒入口一起不可达**（[409-420](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/ai/ChatInput.kt#L409) 在 `inputFadeItems` 里） |

结论：这不是「密度优化」——把 4 个图标换成 1 个 chip 并不会明显变窄。它买到的是**语义分家**
（面板只放内容、配置集中在唯一入口）与**去重**。按「省宽度」验收会失望。

## 二、范围

**做**
1. 开关 `chatInputConfigBox`（建议默认**开**，见 D3）：
   - **开**：渲染全量盒；面板只留 6 个内容按钮；输入栏的 搜索 / 思考 / 记忆 收进盒。
   - **关**：**不渲染盒、不渲染盒入口**；输入栏恢复 模型 / 搜索 / 思考 / 上下文环 / 记忆；
     面板恢复 13 行（含压缩、提示词预览）；8 个本地工具只在助手设置页可改（见 D4 与 R9）。
2. 盒按「生成 / 会话 / 环境 / 工具」四组重排，环境与工具默认收起。
3. 面板在开态只保留：拍照 / 相册 / 画板 / 视频 / 音频 / 文件。

**不做**（明确排除）
- **不保留中间态**：不存在「无合并但仍显示 3 件薄盒」这一档。若日后需要，把开关升级成三态枚举
  （经典 / 薄盒 / 合并），届时另立方案。
- 不动：模型选择器、上下文占用圆环、`+` 按钮、ASR、发送/停止、待发引用、消息队列、附件预览行、`/` 快捷消息。
- 不新增会话级覆盖语义：写回沿用现有通道（助手 / 会话 / 全局），不引入第二套优先级。
- 不改群聊形态（`GroupChatControls` 有自己的入口组，见 D7；**2026-12-06 立项原约束**，群聊入口命名与面板规则现行口径见顶部校准第 2–3 条）。
- 不做盒内搜索与盒内文本输入（后者会踩 AGENTS IME 规则，且无需求）。
- 不合并「附件预览 / 队列 / 引用」进盒——它们是「下一条消息的内容」，不是配置。

## 三、决策

| # | 决策 | 备选与否决理由 |
|---|---|---|
| **D1** | **合并边界 = 语义分家**：面板 = 产生附件；盒 = 会话配置与对会话发起的动作 | 备选「按频率分」：频率因人而异，无法稳定裁决，且会把压缩这类动作留在两处 |
| **D2** | **模型选择器留在输入栏**；**上下文圆环保留**（开关两态都留） | 两者都自带二级面板（`ModelListSheet` / `ContextCapacitySheet`），搬进盒会形成 sheet 叠 sheet；且分别是「当前用什么模型」的高频动作与常驻读数 |
| **D3** | 开关 = 单布尔 `DisplaySetting.chatInputConfigBox`，**默认 `true`** | 语义是「盒模式」而非「是否合并」，默认关 = 把刚上线（2026-11-30）的盒默认撤掉，属于功能回收。默认开 = 新形态即默认，随时可一键回经典。代价：升级即变样，需要一条首次升级提示（§九） |
| **D4** | **盒只有一个形态**（全量四组）；关态走**经典装配**，不是「窄盒」 | 若保留 3 件薄盒作关态，等于同一个开关要表达三种形态，状态与验收都翻倍。D4 的代价写在 R9：关态下工具快捷入口消失，只能在助手设置页改 |
| **D5** | **宿主上提**：sheet 从 `ChatInput` 内部提到 `ChatPage` 渲染（与 `ChatFilesPickerSheet` 同级）。`ChatInput` 只收 `configBox: Boolean` 与 `onOpenConfigSheet: () -> Unit` | 盒扩容后需要 workspace/MCP/扩展/定时/导航等一堆回调；若继续走 `ChatInput` 参数，等于再给一个 60 参函数加 10 个参 |
| **D6** | **二级面板叠加上限 1 层**：盒内某行若要开二级 sheet，先关盒再开；模型因此不进盒（D2） | 现状已有 2 层先例（面板 → 扩展 sheet），3 层（盒 → 模型列表 → 提供商）返回手势与 scrim 归属都会含糊 |
| **D7** | **群聊回退**（原裁决 + 现行校准）：盒仍按 `configBox && !groupChat`（`configBoxOwnsConfig`）不渲染；面板是否瘦身**现行看** `pureAttachmentsOnly`——在「HUB_RING 或开配置盒」且 `groupChatContext == null` 时为 true，**群聊恒保留完整面板** | 原裁决担心「群聊无盒，面板再瘦身则配置入口一个不剩」；B4 修复 `a42b04e795` 正是落实这一兜底，补上 `HUB_RING` 下群聊面板被误瘦身的缺口；弹窗命名见校准第 3 条 |
| **D8** | **视觉语言**：动作行复用 `CompactPickerListItem`（44dp，`surfaceContainer` + large 圆角）；开关行用 `CardGroup`；组标题 `titleSmall` + 折叠箭头 | 全用 `CardGroup` 的话 11 个动作行 + 7 个开关 ≈ 900dp，面板要长滚；混排形成层级：动作 = 列表，开关 = 卡片组 |

## 四、槽位总表（三列对照）

| # | 槽位 | 今天 | 关（经典形态） | 开（盒形态） |
|---|---|---|---|---|
| 1 | 拍照 / 相册 / 画板 / 视频 / 音频 / 文件 | 面板 | **面板** | **面板**（仅此 6 项） |
| 2 | 工作区（绑定态） | 面板 184-204 | 面板 | 盒·环境 |
| 3 | 工作区 CWD | 面板 285-319 | 面板 | 盒·环境（并入工作区行副标题，点击改目录） |
| 4 | MCP（含同步进度圈） | 面板 206-230 | 面板 | 盒·环境 |
| 5 | 为此会话创建定时任务 | 面板 206-230 同行 | 面板 | 盒·会话 |
| 6 | 扩展（快捷消息/注入/技能，带计数） | 面板 232-256 | 面板 | 盒·环境 |
| 7 | 压缩上下文（带消息条数） | 面板 **+** 盒（重复） | 面板（唯一） | 盒·会话（唯一） |
| 8 | 拼装后提示词预览 | 面板 274-283 | 面板 | 盒·会话 |
| 9 | 模型选择 | 输入栏 362-375 | 输入栏 | 输入栏 |
| 10 | 搜索开关 | 输入栏 376-390 | 输入栏 | 盒·生成 |
| 11 | 思考档位 | 输入栏 **+** 盒（重复） | 输入栏（完整思考面板，唯一） | 盒·生成（唯一） |
| 12 | 盒入口 | 输入栏（淡出组内） | **不存在** | 输入栏常驻组 |
| 13 | 上下文占用圆环 | 输入栏 424-429 | 输入栏 | 输入栏 |
| 14 | 记忆（隐身 / 固化） | 输入栏 430-442 | 输入栏 | 盒·会话 |
| 15 | `+` 按钮 | 输入栏 656-663 | 输入栏 | 输入栏 |
| 16 | ASR / 发送 / 停止 | 输入栏 665-787 | 输入栏 | 输入栏 |
| 17 | 8 个本地工具开关 | 盒（聊天内唯一入口） | **无聊天内入口 → 助手设置页** | 盒·工具 |

净效果：
- **关**：盒消失；每个能力恰好一个入口（压缩/思考的重复天然消失）；输入栏 5 图标 + 面板 13 行。
- **开**：盒 4 组；面板 6 个按钮；输入栏 模型 / 盒入口 / 环 + `+` / ASR / 发送。

## 五、盒的信息架构（仅开态存在）

```
会话配置盒                                     [行尾标：助手级 / 本会话]
──────────────────────────────────────────────
生成
  网络搜索   [图标=当前搜索方式 · 副标题=已开启/已关闭 · 服务名 · Switch]   助手级
  推理       [ReasoningScale · 模型不支持时一行说明]                        助手级
会话
  本对话不使用记忆  [Switch]                                            本会话
  ┌──────────────┬──────────────┐   两列 tile（ConfigTileGrid，chunked(2)）
  │ 本对话固化记忆 │ 压缩历史（N 条）│
  │ 请求内容       │ 定时任务        │
  └──────────────┴──────────────┘
环境 ▾（默认收起）
  ┌──────────────┬──────────────┐
  │ 工作区（名称）  │ 目录 /workspace│   ← 未绑定 / 未就绪时右格留白
  ├──────────────┼──────────────┤
  │ MCP（已启用 n）│ 扩展（n 项生效）│    ← 状态落副标题，无进度圈位
  └──────────────┴──────────────┘
工具 ▾（默认收起，标题带 n/8 已开）
  8 件本地工具 [Switch × 8]（整行：Switch 挤进半格易误触）
──────────────────────────────────────────────
注脚：助手级改动对该助手全部会话生效；本会话级只影响这条对话
```

实现与稿的差异（记录，不是待办）：动作行落地为**两列 tile**而不是 action row——四行动作
竖排会把视口顶到 60% 上限，且每行只有一个动词、并排后仍一眼可读；开关类（记忆、8 件工具）
与路径类（工作区、目录）保持整行。

**来源层徽标**：每行 trailing 前置小号 `labelSmall`（「助手」/「会话」/「全局」），沿用现有
`chat_config_sheet_scope_note` 的口径（[ChatConfigSheet.kt:129-134](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/chat/ChatConfigSheet.kt#L129)），
不新造措辞体系。扩展行标「助手/会话」——作用面由 `allowConversationPromptInjection` 决定。

**宿主与滚动**：`AppModalBottomSheet` + `Column + verticalScroll`（`CardGroup` 是 Column 实现），
无文本框，符合 AGENTS 规则 2；折叠段用 `if (expanded)` 包 `CardGroup`，不做 Lazy 列表。

**状态不落副本**：所有值直接投影 `settings` / `conversation` / `assistant` 的 Flow，盒内不持本地
`remember` 值。生成中、压缩中、别处改设置时，盒开着也自更新。

## 六、输入栏与面板的变化

| | 今天 | 关 | 开 |
|---|---|---|---|
| 低频组 | 模型 · 搜索 · 思考 · 盒入口 | 模型 · 搜索 · 思考 | 模型 |
| 常驻组 | 上下文环 · 记忆 | 上下文环 · 记忆 | **盒入口** · 上下文环 |
| `iconFade` | 低频组非输入态淡出 | 语义不变 | **仅模型淡出，盒入口恒显**（否则配置不可达） |
| `+` 面板 | 13 行 | 13 行（不变） | 6 个按钮 + 分隔线 |

**状态可见性补偿（仅开态）**：搜索开 / 记忆关这类「看不见就会忘」的状态，由盒入口图标的
`BadgedBox` 小圆点承担（任一非默认态显示小点，`contentDescription` 带具体状态：
「会话配置（联网搜索已开）」）。不做文字摘要 chip——宽度收益为负，且要多一套文案。

**关态需要核对的一条**：输入栏与面板逐项等于 `ba5cd61a0a^` 的装配（即薄盒出现之前）。验收时以该提交
的形状为基准，而不是以今天为基准。

## 七、代码改造清单

| 文件 | 改动 | 估算 |
|---|---|---|
| `data/datastore/DisplaySettings.kt` | +1 字段 `chatInputConfigBox: Boolean = true`（放 `chatInputIconFade` 旁，KDOC 写清「关 = 无盒」） | +10 |
| `ui/pages/setting/SettingPreferencesGeneralPage.kt` | 输入栏分组 +1 个 Switch 行（与 `chatInputFloatingPill` 同级） | +16 |
| `ui/pages/chat/ChatConfigSheet.kt` | **删除 3 件薄版**，重写为全量盒；抽出 `ReasoningSection` / `ToolsSection` 供两个调用点复用 | ±90 |
| **新增** `ui/pages/chat/ChatConfigSheetSections.kt` | 生成 / 会话 / 环境 / 工具四组；组标题 + 折叠容器 + 来源徽标 | +300 |
| **新增** `ui/pages/chat/ChatWorkspaceSection.kt` | 从 `FilesPicker.kt` **平移** `WorkspacePickerListItem`（338-402）与 CWD 行（285-319），`private → internal`，副标题补 CWD | 平移 ~90 |
| `ui/components/ai/FilesPicker.kt` | 7 行包进 `if (!configBox)`；删已平移代码；保留 6 按钮 + 分隔线 | −120 / +12 |
| `ui/components/ai/ChatInput.kt` | 读 `configBox`；关态无盒入口且搜索/思考/记忆在原位；开态按 §六 装配；盒 sheet 调用移除（D5） | −45 / +20 |
| `ui/pages/chat/ChatPage.kt` | 承接 `showConfigSheet` 与 `ChatConfigSheet` 渲染，且**仅在开态渲染**；传 `configBox` 给 `ChatInput` / `ChatFilesPickerSheet` | +40 |
| **新增** `ui/components/ai/ChatInputSlotPolicy.kt` | 纯函数：`resolveChatInputSlots(configBox, groupChat, reasoningSupported, hasMemory, hasContextUsage)` → `ChatInputSlots`（含 `boxEntry` 与 `boxEntryInFadeGroup`） | +45 |
| **新增** 单测 `ChatInputSlotPolicyTest.kt` | 矩阵见 §十二 | +80 |
| `res/values{,-zh,-zh-rTW}/strings.xml` | ~20 key × 3 | +60 |

**长文件门禁**：`ChatInput.kt` 现 1047 行（阈值 800，未裁决）。本次把槽位装配与图标行拆到
`ChatInputSlotPolicy.kt` + `ChatInputIconRow.kt`，**目标净减**；若仍超标，按 `scripts/longfile_decisions.json`
走 `split` 而非 `keep`。

## 八、写回语义（沿用现有通道，不新增层级）

| 盒内行 | 写回 | 作用域 | 备注 |
|---|---|---|---|
| 联网搜索 | `assistant.copy(enableWebSearch=…)` → `vm.updateAssistantControls` | 助手 | 订阅对话另有 `setBuiltInSearch` 分支，沿用 [ChatPage.kt:1288-1292](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/chat/ChatPage.kt#L1288) |
| 思考档位 | `reasoningLevel` + 清 `reasoningPresetId` | 助手 | 与输入栏 `ReasoningButton` 语义一致 |
| 记忆隐身 | `vm.setMemoryDisabled(conversation, …)` | 会话 | |
| 固化记忆 | `vm.freezeMemoryAnchors(conversation)` → toast 锚点数 | 会话 | 需返回值，toast 留页面层 |
| 立即压缩 | `showCompressDialog = true`（盒先关） | 会话动作 | 与面板同一对话框 |
| 提示词预览 | `navController.navigate(Screen.PromptInspect(id))`（盒先关） | 会话动作 | |
| 定时任务 | `vm.saveConversationNow()` → navigate | 会话动作 | **必须先落库**，同 [ChatPage.kt:1683-1696](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/chat/ChatPage.kt#L1683) |
| 工作区 | `assistant.copy(workspaceId=…)`；换绑清 `conversation.workspaceCwd` | 助手 + 会话 | 现有 [FilesPicker.kt:385-392](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/ai/FilesPicker.kt#L385) 原样平移 |
| CWD | `conversation.copy(workspaceCwd=…)` → `vm.setWorkspaceCwd` | 会话 | **不能**整对象替换（会覆盖流式消息） |
| MCP | `assistant.copy(mcpServers=…)` | 助手 | 保留同步中进度圈 |
| 扩展 | `onUpdateAssistant` / `onUpdateConversation` 双通道 | 助手/会话 | 复用 `ExtensionSelector` |
| 8 个工具 | `assistant.copy(localTools=…)` | 助手 | 集合沿用 `thinConfigurableTools` |

## 九、开关本体

- 位置（2026-12-31 现行）：**设置首页 → 聊天与输入（原「常规」，宿主路由 `Screen.SettingPreferencesGeneral`）** 未折叠首个 `CardGroup` 第 2 行（锚点 `chat.config_box`），不进折叠段；同页 `chat.input_mode_shell` 折叠内另有 `chat.im_mode_link` 跳主壳模式设置。
- 原 2026-12-06 历史落点（存档）：原「设置 → 偏好设置 → 常规（General）」首个 `CardGroup`「启动时新建会话」与「回车发送」之间；后随 IA-RoundA「聊天与输入」重组，`createNewConversationOnStart` 已移入同页 `chat.reading_details` 折叠，本开关前移为紧随「回车发送」的第 2 行。
- 键名：`setting_display_page_chat_config_box_title` / `_desc`
  - 标题：`会话配置盒模式`
  - 描述：`在输入栏显示会话配置盒，并把“+”面板与输入栏里的配置（工作区、MCP、扩展、压缩、搜索、思考、记忆）收进盒。
    关闭后配置盒不再显示，这些入口回到输入栏与“+”面板。本地工具开关届时只在助手设置页。`
- 与相邻开关的关系（不互相禁用，只做说明）：

| 组合 | 行为 |
|---|---|
| 开 + pill 开 + iconFade 开 | 仅模型图标淡出；盒入口常驻 |
| 开 + pill 关 | 两组恒显 |
| 关（任意 pill/iconFade 组合） | 无盒、无盒入口；输入栏按经典装配，`iconFade` 语义与今天一致（低频组=模型/搜索/思考） |
| 群聊（任意开关值） | 无会话配置盒（`configBoxOwnsConfig` 恒 false）；`+` 面板恒保留完整配置行（`pureAttachmentsOnly` 群聊恒 false）；配置走「群聊发言与规则」「群聊能力与扩展」 |

- 首次呈现（升级后首次进入聊天页）：一条一次性 toast「会话配置已并入配置盒；点输入栏滑块图标查看，
  可在设置→显示里关闭」。不做引导层，不做持久标记（用现有 `settings` 里的一次性提示位若无则不加）。

## 十、i18n（新增 key，三语）

`chat_config_sheet_group_generation`、`_conversation`、`_environment`、`_tools`、
`chat_config_sheet_search`、`chat_config_sheet_memory_off`、`chat_config_sheet_workspace`、`chat_config_sheet_cwd`、
`chat_config_sheet_mcp`、`chat_config_sheet_extensions`、`chat_config_sheet_prompt_inspect`、
`chat_config_sheet_scheduled_task`、`chat_config_sheet_scope_assistant`、`_scope_conversation`、`_scope_both`、
`chat_config_sheet_tools_count`（`%1$d/%2$d`）、`chat_config_sheet_configBox_toast`、
`setting_display_page_chat_config_box_title/_desc`。
**优先复用**：压缩、思考、记忆（含固化）、工具名、扩展、预览、定时任务已有 key。

## 十一、风险与对策

| # | 风险 | 对策 |
|---|---|---|
| R1 | **可发现性**：配置藏进盒，用户找不到 | 盒入口常驻 + 非默认态小圆点 + 首次提示；设置项描述写明「关闭即回到输入栏/面板」 |
| R2 | **回归基准移动**：关态不是「今天」，是 pre-box | 验收以 `ba5cd61a0a^` 的形状为对照；文档里删除「回滚=关开关即今天」的说法，改写为「关 = 无盒经典形态；要回到今天的 3 件薄盒只能 git revert」 |
| R3 | **二级 sheet 叠加与返回手势** | 上限 1 层（D6）：盒内开二级面板前先关盒；真机验返回键顺序与遮罩归属 |
| R4 | **状态不同步**（盒开着时生成/压缩改变状态） | 盒内不持本地副本，全投影 Flow |
| R5 | **群聊死路** | 现行：盒对群聊不渲染，且 `pureAttachmentsOnly` 在群聊恒 `false`（B4 修复 `a42b04e795`），面板配置行完整保留；两个群聊弹窗正名「群聊发言与规则」「群聊能力与扩展」并互注（原 D7「两态都无盒」一刀切中的面板部分已按此修正） |
| R6 | **编辑态 / 语音态 / 生成中** | 盒与这些态正交（无输入框、无发送按钮）；生成中开盒只读+改配置不打断生成（现状即可改） |
| R7 | **长文件门禁** | 拆 `ChatInput.kt`（§七） |
| R8 | **备份/导入兼容** | 新字段有默认值；旧备份解码为默认 `true`（`def2c143d1` 宽松多态解码），无 DB 迁移 |
| R9 | **关态工具快捷入口消失**（今天盒内 8 个开关在聊天内可直接改） | 接受，指向助手设置页（文案在开关描述里写明）；若不接受，见 §十四 Q7 的两个补法 |
| R10 | **升级即变样**（默认开） | 首次提示 + 设置项可一键回经典；release note 写明 |

## 十二、验收

> 以下为 **2026-12-06 立项验收清单**（其中第 7 条群聊表述与部分输入栏图标断言已被 HUB_RING 引入及 IA-RoundA B4 修正演进，现行口径见顶部校准；本节保留作历史验收依据）。

**单测（纯函数）**：`resolveChatInputSlots` 矩阵
`configBox × groupChat × reasoningSupported × hasMemory × hasContextUsage` 共 32 组。断言：
- `configBox=false`：`boxEntry == false`，`search/reasoning/memory/contextRing` 全为 `true`（经典装配）；
- `configBox=true && groupChat=false`：`search/reasoning/memory == false`，`boxEntry == true`，`boxEntryInFadeGroup == false`；
- `groupChat=true`：任意 `configBox` 下 `boxEntry == false`，其余与经典一致。

**脚本**：`python scripts/audit_ime_trap.py`（无新增 A/A' 命中）；`python scripts/audit_longfile.py`
（`ChatInput.kt` 不增行）；`python scripts/test_audit_ime_trap.py`。

**真机清单**
1. **开**：盒 4 组；面板 6 按钮；输入栏 = 模型 / 盒入口 / 上下文环 / `+` / ASR / 发送。
2. **关**：无盒、无盒入口；输入栏 = 模型 / 搜索 / 思考 / 环 / 记忆；面板 13 行（含压缩、预览）。
3. 关态下工具只能从 助手设置→本地工具 改（记录为已知差异，不算缺陷）。
4. 开关来回切 3 次：输入文本不丢、附件不丢、无残留图标、无孤儿 sheet。
5. 盒内每行各触发一次：搜索 toast、思考档位即时生效、记忆 toast、固化锚点数、压缩对话框、预览页、定时任务页（新会话先落库不崩）、工作区换绑清 CWD、CWD 改目录、MCP 同步进度圈、扩展面板（盒先收）、8 个工具逐个切换。
6. 开 + pill + iconFade：非输入态模型淡出、盒入口仍可点；关态三组图标行为与今天一致。
7. 群聊：任意开关值都无盒，面板配置行齐全。
8. 返回键：盒 → 二级面板 → 返回顺序正确，无空遮罩残留。

**回滚**：关开关 = 无盒经典形态；要硬回滚代码，revert `ChatConfigSheet.kt` 与两个新文件即可。

## 十三、分期（每期可独立验证、独立提交）

| 期 | 内容 | 验收 |
|---|---|---|
| P0 | 提取：`ChatWorkspaceSection` / `ChatInputSlotPolicy` + 单测。**无 UI 变化**（纯平移 + characterization test） | 现状截图零差异；单测绿 |
| P1 | 加字段 + 设置项 + 盒骨架（先接「搜索 / 记忆」两行）+ **关态经典装配** | 两态可切、无崩溃；关态逐项等于 pre-box |
| P2 | 盒补齐环境组与动作行；面板开态瘦身 | 面板/盒逐项对照表 |
| P3 | 输入栏收敛（开态）+ 盒入口移常驻组 + 非默认态圆点 | 真机清单 1、4、6 |
| P4 | 文案三语、首次提示、折叠动效、验收记录写 `docs/design/verification/` | 全清单 + 脚本 |

## 十四、裁决记录（2026-12-06，已定）

| # | 议题 | 裁决 | 落点 |
|---|---|---|---|
| 1 | 模型选择器是否进盒 | **不进**（高频 + 自带 `ModelListSheet`，避免 sheet 叠层） | §四 行 9、D2 |
| 2 | 默认值 | **开（`true`）** | `DisplaySettings.chatInputConfigBox`、P1 已落 |
| 3 | 盒内是否加上下文占用读数 | **不加**（常驻圆环已是唯一读数） | §五 未含该行 |
| 4 | 开态面板是否留「压缩 / 提示词预览」快捷 | **不留**（关态必须留，那时是唯一入口） | §四 行 7/8、P2 |
| 5 | 开关归属页 | 原裁决：**偏好设置 → 常规（General）**，主组内，不进外观高级折叠；**现行（IA-RoundA B3-3A）**：设置首页 → **聊天与输入**（`Screen.SettingPreferencesGeneral`）未折叠主卡第 2 行 `chat.config_box` | §九 |
| 6 | 盒标题 | **「会话配置盒」**（三语同步：Session config box / 會話配置盒） | `chat_config_sheet_title` 改值 |
| 7 | 关态工具入口 | **不补**：保持关态形状 = pre-box，工具只在助手设置页 | R9 按「接受」处理 |
| 8 | 是否要三态（经典 / 3 件薄盒 / 合并） | **不做** | §二「不做」 |

## 十五、实施进度

> 本节表格为 **2026-12-06 各分期落地当日的进度记录**（行数、文件列表与「常规页」页名为当时时点）；后续 HUB_RING 与 IA-RoundA 的调整见顶部「现行 IA 校准」与 `ChatInputSlotPolicy` 现状。

| 期 | 状态 | 落点 |
|---|---|---|
| P0 | **已落（2026-12-06）** | `ui/pages/chat/ChatWorkspaceSection.kt`（`ChatWorkspaceRow` / `ChatWorkspaceCwdRow`，自 `FilesPicker` 平移 67+35 行，`private → internal`，副标题补 CWD 仍留给 P2）；`ui/components/ai/ChatInputSlotPolicy.kt` + `ChatInputSlotPolicyTest`（5 用例含 32 组矩阵，钉住改动前语义）；`ChatInput` 装配改用 `slots`，行为不变。`FilesPicker.kt` 641 → 542 行，`ChatInput.kt` 1057 → 1067 行（策略块引入，P3 拆 `ChatInputIconRow` 时回收） |
| P1 | **已落（2026-12-06）** | `DisplaySettings.chatInputConfigBox = true`；常规页开关（三语）；`ChatInput` 按开关决定盒入口（挪常驻组）与盒渲染；`chat_config_sheet_title` 改为「会话配置盒」（2026-12-06 时点记录：当时写「常规页开关」，该页现名「聊天与输入」，开关行锚点 `chat.config_box`） |
| P2 | **已落（2026-12-06，`90ef474338`）** | 盒四组齐；会话组动作块两列、环境组工作区+目录 / MCP+扩展两列（`ChatConfigTile` / `McpTile` / `ChatExtensionsTile` / `ChatWorkspace*Tile`）；面板 `if (!configBox)` 包住原 7 行，开态只剩 6 个附件按钮；`showInjectionSheet` 参数链移除，扩展改 `ChatExtensionsRow` |
| P3 | **已落（2026-12-06，`e02c930270` + `f97b599b9d`）** | 槽位表翻转（开盒时 search/reasoning/memory 全归盒）；盒·生成组补「网络搜索」整行（状态图标 + 服务名 + Switch + 点开服务面板 `SearchPickerSheet`）；盒入口 7dp 小圆点（`hasConfigOverrides`）；单测 8 用例 |
| P4 | **已落（2026-12-06，`e02c930270`）** | 环境/工具折叠 `AnimatedVisibility`（时长走 `LocalMotionTokens`）；首次提示 `chatInputConfigBoxHintShown` + toast（群聊不弹）；验收记录见 §十六 |

## 十六、验收记录（2026-12-06，真机 PJX110 / `app.androidrik.rikkahub.debug`）

**构建与静态检查**

| 项 | 结果 |
|---|---|
| `./gradlew :app:assembleDebug` | BUILD SUCCESSFUL（P2 / P3 / P4 每轮均通过） |
| `:app:testDebugUnitTest --tests ChatInputSlotPolicyTest` | tests=8 failures=0 errors=0（含 32 组矩阵、4 组圆点判定、`configBoxOwnsConfig`） |
| `python -B scripts/audit_ime_trap.py` | A=0 A'=0（无新增阻断项；B=1 C=40 E=29 均为存量告警） |
| `python -B scripts/audit_longfile.py` | 无新增超阈值文件；`ChatInput.kt` 1073 行仍是**存量**待裁决项（改造前 1047） |

**真机逐项**（只记本轮亲眼确认的；未跑的不写成通过）

| 清单 | 结果 |
|---|---|
| 1 开态形状 | 已验证：盒四组可见（生成/会话/环境/工具）；输入栏 = 盒入口（恒显、可点）+ 上下文环 + `+` + 语音 + 发送，模型非输入态淡出；`+` 面板开态只剩附件按钮（P2 装机时确认） |
| 2 关态形状 | **未验证**：需关开关后复核 pre-box 装配（搜索/思考/记忆回输入栏、面板 13 行）；代码路径由单测矩阵覆盖 |
| 5 盒内逐行 | **部分验证**：搜索开关+服务面板、思考档位显示、记忆开关、动作 tile 排版已看；固化/压缩/预览/定时/工作区/MCP/扩展/8 件工具的逐一触发**未跑** |
| 6 pill + iconFade 非输入态 | 已验证：非输入态模型淡出、盒入口仍可点；小圆点已亮（当时搜索开 + 推理非自动） |
| 首次提示 | 已验证：进会话弹「会话配置已集中到配置盒…」；重新装机后再次出现，符合「每条安装一次」 |
| 搜索行状态显示 | 已验证：开 = 秘塔图标 + `已开启 · 秘塔`；关 = 放大镜 + `已关闭 · 秘塔`（关闭态仍能看到会用哪个服务） |
| 7 群聊 | **未验证**：代码路径已隔离（`configBoxOwnsConfig` = 开盒且非群聊），单测覆盖 2 组；真机群聊未跑 |
| 8 返回键 | 已验证：盒 → 搜索面板 → 返回回到盒（再返回收盒）；无空遮罩残留 |

**已知未做 / 已知差异**

- `ChatInput.kt` 仍在 800 门禁上（1073 行）：本次把装配收敛到纯函数、净增 26 行；真正降到 800 以下需要拆 `ChatInputIconRow`（参数 ~15 个），留作独立重构。
- 关态下 8 件本地工具只能在助手设置页改（裁决 7 已接受）。
- 盒内搜索服务选择复用 0.7 屏高的 `SearchPickerSheet`：盒与它叠两层 sheet，返回顺序已在真机确认。
