# ST 正则语义对齐（Tavern Regex Parity）实施计划

日期：2026-12-07。状态：draft；P0–P3 与首批审查修复已提交，独立正则 JSON 导入/导出批次已实现，全量 JVM 与 IME 验证通过，真机卡片草稿导出 2 项已通过同包隔离宿主验收，系统文件选择器全流程仍待人工验证；D1–D3 已拍板，D4–D6 按建议执行。

下文「现状与缺口」及原定位行号保留为实施前基线，用于说明 P0–P3 的变更动机，不代表当前代码仍有这些缺口。

---

## 参考项目与取证口径

本计划只做「行为对齐」，不复制参考项目代码。两个参考项目均为 AGPL-3.0（MineChat 为分段双重许可中的开源分支）；本仓实现独立编写，引用范围限于字段语义、执行时机与边界条件。

| 项目 | 在本计划中的角色 | 取证位置（公开仓库相对路径） | 许可 |
|---|---|---|---|
| SillyTavern | 语义上游：正则脚本模型、flags、替换串、目的地判定、depth、世界书调用 | `public/scripts/extensions/regex/engine.js`（`getRegexedString` / `runRegexScript`）、`public/scripts/extensions/regex/editor.html`（字段定义）、`public/scripts/world-info.js`（WORLD_INFO 调用） | AGPL-3.0 |
| MineChat | Kotlin 先例：已验证「ST 字段 + 原生执行器 + 多挂点」的可行性 | 公开源码快照 `f9672e7`：`core/tavern/.../regex/RegexSupport.kt`、`data/tavern/pipeline/{TavernDataTypes,TavernRegexParser,TavernRegexRunner,TavernDataLoader,PromptOrderAssembler}.kt`、`data/ai/transformers/TavernRegexOutputTransformer.kt`、`service/ChatService.kt` | AGPL-3.0（分段双重许可的开源分支） |

借鉴其结构：

- SillyTavern：字段集合（`findRegex/replaceString/trimStrings/placement/markdownOnly/promptOnly/substituteRegex/runOnEdit/minDepth/maxDepth`）、三种目的地判定、`/pattern/flags`、`{{match}}` / `$<name>`、depth 语义、发送/显示/组请求/世界书的调用时机。
- MineChat：类型化 Kotlin 模型、ST JSON 解析与 placement 整数映射、执行挂点划分（发送、组 prompt 前、输出、显示、世界书）、分层来源合并、编辑期诊断思路。

明确不照搬：

- 忽略 `g` flag、命名组缺失即整条回退、promptOnly 早跑把消息压成单个 Text、世界书默认脚本被过滤、`runOnEdit` 只解析不接线、core 与 app 双执行器并存、默认 `MULTILINE`。
- 其 release 版从 `raw_json` 列改为结构化列的演进只作为「最终形态」参考；本仓一开始就落结构化字段，不保留 `raw_json` 存储。

脱敏口径：本文只保留公开项目名、公开 commit 与仓库相对路径；不记录本机克隆位置、账号名、构建环境或任何本机绝对路径。

---

## 〇、拍板项（需要确认）

| 编号 | 决策 | 结论 | 影响 |
|---|---|---|---|
| D1 | 全局替换默认值 | **已拍板**：新模型显式 `replaceAll: Boolean = true`；ST 导入按 `/g` 决定；UI 暴露「替换全部」 | 若照 ST「无 g 只替换首处」，存量规则会被静默改变；显式字段可以既保旧行为又兼容 ST |
| D2 | WORLD_INFO 默认脚本 | **已拍板：放宽**。世界书内容允许默认脚本 + promptOnly 执行，不照搬 ST 的「只有 promptOnly 生效」 | ST 源码世界书调用是 `isPrompt=true`，默认脚本会被条件过滤；本仓按用户直觉放宽，需在文档标注与 ST 的差异 |
| D3 | 来源分层一期范围 | **已拍板**：助手级 + ST 预设内嵌 + 角色卡 `regex_scripts`；全局脚本组（MineChat 的 `regex_groups`）排 P4 | 全局组要新增 Room 表与独立管理页，收益低于卡/预设导入 |
| D4 | `SLASH_COMMAND` | 模型保留枚举、解析后标记 inert，不建执行点 | 本仓没有 slash 命令面 |
| D5 | `runOnEdit` | 做，挂 `ChatService.editMessage` / 推理编辑；默认 false | ST 默认 false；MineChat 解析了但没有接线 |
| D6 | 类名 | 沿用 `AssistantRegex`，字段按 ST 命名 | 减少调用面 churn；迁移期保留旧字段 |

---

## 一、现状与缺口

现状（4 个挂点 + 3 类诊断）：

| 位置 | 行为 |
|---|---|
| `app/src/main/java/app/androidrik/rikkahub/data/model/Assistant.kt:503-557` | `AssistantRegex` 7 字段：`name/enabled/findRegex/replaceString/affectingScope/visualOnly`；作用域只有 USER / ASSISTANT；`replaceRegexes()` 用 `Regex.replace(String)` |
| `app/src/main/java/app/androidrik/rikkahub/service/ChatMessagePreprocessing.kt:45-62` | USER 非仅显示：发送时执行一次并落库，随后截断 200k |
| `app/src/main/java/app/androidrik/rikkahub/data/ai/transformers/RegexOutputTransformer.kt:10-76` | ASSISTANT 非仅显示：每个工具步/流式块执行，结果回填并落库；只处理 Text / Reasoning |
| `app/src/main/java/app/androidrik/rikkahub/ui/components/message/ChatMessage.kt:1124-1128`、`ChatMessageReasoning.kt:211-222` | 仅显示规则：渲染时从落库原文现算 |
| `app/src/main/java/app/androidrik/rikkahub/data/model/AssistantRegexDiagnosis.kt` | 编辑期诊断：非法正则 / 未勾作用域 / 自我放大 |

缺口：

- 没有 `placement` 细分：推理与世界书无法独立开关，也没有 slash（本仓无此面）。
- 没有 `trimStrings`、`substituteRegex`、`minDepth/maxDepth`、`runOnEdit`、`promptOnly`。
- 没有 `/pattern/flags` 解析，也没有「无 g 只替换首处」语义（当前永远全量替换）。
- 替换串只支持 Java/Kotlin 语法；`{{match}}`、`$<name>`、未知组容错都不支持。
- ST 角色卡 `data.extensions.regex_scripts` 与 ST 预设内嵌脚本不导入。
- 没有 prompt-only 旁路（「只改本次请求、不动历史」）。

必须保留的既有资产：编译结果缓存（`Assistant.kt:520-531`）、非视觉写回的空内容守卫（`RegexOutputTransformer.kt:66-76`）、编辑期诊断、TextField 宿主与 IME 规范（AGENTS.md）。

---

## 二、目标 / 非目标

目标：

1. ST 正则脚本 JSON 可直接导入并运行（D2/D4 范围内的 placement）。
2. 三种目的地语义与 ST 一致：默认改存储、`markdownOnly` 只改显示、`promptOnly` 只改组请求。
3. 支持 flags、`trimStrings`、`substituteRegex`、depth、`runOnEdit`、宏。
4. 迁存量规则时行为等价，不静默改用户输出。
5. 执行器对坏脚本「单条失败、不吞整轮」，不抛异常到生成链。

非目标：

- 不嵌入 JS 引擎（Rhino/QuickJS/J2V8）；ST 脚本只是 pattern + replace，不需要执行代码。
- 不支持 ST 明确不支持的 `$&` / `$'` / `$``；不支持 Overlay 策略。
- 不承诺变长 lookbehind 全兼容：编译失败走诊断；P4 再评估历史模拟器。
- 不做全局脚本组与 slash 执行点（D3/D4）。
- 不改 Web 设置 DTO：`WebSettingsDto` 继续排除 `regexes`。

---

## 三、数据模型与迁移

### 3.1 新模型

`AssistantRegex` 扩展为：

```kotlin
enum class RegexPlacement { USER_INPUT, AI_OUTPUT, REASONING, WORLD_INFO, SLASH_COMMAND }

enum class RegexSubstitute { NONE, RAW, ESCAPED }

@Serializable
data class AssistantRegex(
    val id: Uuid = Uuid.random(),
    val name: String = "",
    val enabled: Boolean = true,
    val findRegex: String = "",
    val replaceString: String = "",
    val trimStrings: List<String> = emptyList(),
    val placement: Set<RegexPlacement> = emptySet(),
    val markdownOnly: Boolean = false,
    val promptOnly: Boolean = false,
    val substituteRegex: RegexSubstitute = RegexSubstitute.NONE,
    val runOnEdit: Boolean = false,
    val minDepth: Int? = null,
    val maxDepth: Int? = null,
    /** 显式全局替换；ST 导入按 /g 决定，存量迁移为 true。 */
    val replaceAll: Boolean = true,
    // 迁移期保留，转换完成后删除
    @Deprecated val affectingScope: Set<AssistantAffectScope> = emptySet(),
    @Deprecated val visualOnly: Boolean = false,
)
```

`placement` 为空 = 永不命中（沿用现有诊断 `NO_SCOPE`）；新建规则 UI 默认 `{USER_INPUT, AI_OUTPUT}`（对齐 MineChat 新规则默认 `[1,2]`，避免「新建了但不生效」）。

### 3.2 存量映射

| 旧 | 新 |
|---|---|
| `affectingScope` 含 `USER` | `placement += USER_INPUT` |
| `affectingScope` 含 `ASSISTANT` | `placement += AI_OUTPUT`、`REASONING`（保持当前推理也走同一规则） |
| `visualOnly = true` | `markdownOnly = true`，`promptOnly = false` |
| `visualOnly = false` | `markdownOnly = false`、`promptOnly = false`、`replaceAll = true` |
| `findRegex` / `replaceString` | 旧裸斜杠模式按需包非捕获组；替换串保留原文，并设置 `legacyJavaReplacement=true`，由 Java 替换器继续处理数字组、命名组和转义 |
| `name` / `enabled` / `id` | 原样 |

迁移落点：`data/datastore/migration/SettingsJsonMigrator.kt`（该文件已有迁移链先例）。Assistant 存在 `Settings.assistants`（`Settings.kt:176`），**不需要 Room 迁移**；旧备份包恢复时同样经过该迁移器。

迁移写回后清空旧字段，但保留独立的 `legacyJavaReplacement` 执行模式，不能随旧字段一起删除。新建或普通 ST 导入默认使用 ST 模式。自有备份保留该字段；独立脚本 JSON 以可选扩展 `rikkaLegacyJavaReplacement=true` 保留本仓再次导入时的行为，普通 ST 脚本不输出扩展。外部 ST 实现若忽略该扩展，仍按它自己的替换语义执行。

2026-12-10 修复边界：此前 V7 已把旧字段删除、且没有记录替换模式的规则，与新建 ST 规则无法可靠区分，不能自动全部改为 Java 模式。重新导入含旧字段的迁移前备份可恢复来源并保留原语义；已有明确 ST placement 的规则继续保持其模式。未迁移的旧对象在运行时也使用 Java 模式。

### 3.3 ST JSON 编解码

新增独立编解码器（不把 `raw_json` 当存储）：

- `RegexScriptJson.parse(node)`：兼容 camelCase / snake_case；placement 整数 1/2/3/5/6 → 枚举；`markdownOnly|only_format_display`、`promptOnly|only_format_prompt`；`substituteRegex` 0/1/2；`trimStrings`；`minDepth/maxDepth`；`runOnEdit`；`/pattern/flags` → `replaceAll`。
- `RegexScriptJson.serialize(script)`：写回 ST 字段，`replaceAll` 写进 `g` flag，保证往返可被 ST 读取。
- 旧整数 0/4（MD_DISPLAY / 旧 sendAs）忽略；无效 placement 记录诊断而不静默变成「全作用域」。

---

## 四、兼容层（引擎）

新增包 `app/src/main/java/app/androidrik/rikkahub/data/ai/regex/`：

| 文件 | 职责 |
|---|---|
| `TavernRegexModels.kt` | `RegexPlacement` / `RegexSubstitute` / 运行时 `CompiledRegexScript` |
| `TavernRegexFlags.kt` | `/pattern/flags` 解析与 Kotlin `Regex` 编译 |
| `TavernRegexReplacement.kt` | 替换串展开、trim、宏后处理 |
| `TavernRegexRunner.kt` | 条件判定、单条执行、失败隔离 |
| `TavernRegexDiagnosis.kt` | 现有 `AssistantRegexDiagnosis` 的扩展或迁入 |

### 4.1 flags 与编译

- `/pattern/flags`：`g`→`replaceAll`；`i`→`IGNORE_CASE`；`m`→`MULTILINE`；`s`→`DOT_MATCHES_ALL`；`u`→接受并重写 `\u{...}` → `\x{...}`。
- 无 `/.../` 形式：pattern 原样，**不默认 MULTILINE**（ST 的普通 RegExp 也不是 multiline；不要照抄 MineChat 的默认 `MULTILINE`）。
- 不支持 `y`/`d`/`v`，未知 flag 直接判非法并进诊断。
- 缓存 key = pattern + flags；替换走现有 10 分钟 LRU 思路，保留编译失败缓存，避免流式期间反复构造异常。
- 编译失败：单条跳过 + 诊断，不影响其他规则。

### 4.2 替换串展开（ST 语义）

用 `Regex.replace(input) { match -> ... }`（lambda 版）自己展开，**不用字符串版 `Regex.replace`**：

| 写法 | 语义 |
|---|---|
| `{{match}}` | 整个匹配（ST 在替换前转成 `$0`） |
| `$0` | 整个匹配 |
| `$1`…`$n` | 第 n 组；越界 → 空串（ST 的 `args[n]` 语义） |
| `$<name>` | 命名组；不存在 → 空串，**不抛异常** |
| `${name}` | 旧规则兼容别名：命名组存在则取值，否则空串 |
| `\$` / `\\` | 字面 `$` / `\` |
| 其它 `\X` | 原样保留（不折叠，避免毁掉替换串里的 JS 正则字面量） |
| 字面 `$` | 原样 |

顺序：`{{match}}` → 组展开 → `trimStrings`（只作用于捕获组的值，trim 串自身先做宏替换）→ 宏替换。
`$&` / `$'` / `$`` / `$$` 不处理（ST 用 function 回调，本来也不特殊处理）。

### 4.3 条件判定（与 ST 对齐）

```text
run = enabled
  && (placement 为空 || 当前 placement ∈ placement)
  && (!isEdit || runOnEdit)
  && (depth == null || (minDepth 检查通过 && maxDepth 检查通过))
  && when {
      markdownOnly && promptOnly -> isMarkdown || isPrompt   // ST 的 || 条件
      markdownOnly               -> isMarkdown
      promptOnly                 -> isPrompt
      else                       -> !isMarkdown && !isPrompt
  }
```

`depth`：0 = 最新一条非 SYSTEM 消息；在「非 SYSTEM 消息列表」上按「该消息之后还有多少条」计算。depth 为 null 时不检查 min/max（ST 行为）。`makeDepth` 只对默认上下文与 prompt/display 生效；其中 `markdownOnly`/`promptOnly` 分支是否检查 depth 按 ST 源码顺序保留（先目的地、后 depth）。

### 4.4 宏

新增 `RegexMacroResolver` 适配层：

- 静态占位符：复用 `PlaceholderTransformer` 的键表（`{{user}}` / `{{char}}` / `{{time}}` 等），抽成纯函数。
- 动态宏：复用 `TavernMacroSemantics.resolve(text, vars)`；一次装配共享一个 `vars` map，`setvar/getvar/addvar` 按 ST 的「本请求内顺序可见」语义。
- find 端 `substituteRegex`：NONE 不替换；RAW 直接替换宏；ESCAPED 替换后按 ST 的 `sanitizeRegexMacro` 转义正则元字符。
- replace 端在组展开与 trim 之后做宏替换（ST 的 `substituteParams` 时机）。
- 显示路径只做静态占位符；动态宏的变量不跨请求持久（沿用现有 `TavernMacroTransformer` 的保守语义）。

### 4.5 诊断扩展

在现有三类之外增加：

- 非法 flags / 不支持的 JS 独有语法（`$&`、`\u{...}`、`v` 集合运算等）→ 给出替代写法。
- `minDepth > maxDepth`。
- placement 为空（沿用 NO_SCOPE）。
- WORLD_INFO 已按 D2 放宽，默认脚本与 promptOnly 均生效，不再提示「必须 promptOnly」。
- 保留 `AMPLIFIES_OUTPUT`，并把 `replaceAll` 也纳入判据。

---

## 五、执行挂点与顺序（契约）

| # | 时机 | 入口 | placement | isMarkdown | isPrompt | depth | 是否落库 |
|---|---|---|---|---|---|---|---|
| 1 | 发送 | `ChatService.preprocessUserInputParts` | USER_INPUT | false | false | null | 是（默认脚本） |
| 2 | 生成/每步 | `RegexOutputTransformer.transform`（新） | AI_OUTPUT / REASONING | false | false | null | 是（默认脚本） |
| 3 | 流式展示 | `RegexOutputTransformer.visualTransform` | AI_OUTPUT / REASONING | true | false | 计算 | 否 |
| 4 | 消息渲染 | `ChatMessage` / `ChatMessageReasoning` | 按角色 | true | false | 计算 | 否 |
| 5 | 组请求 | 新 `TavernRegexPromptTransformer`（InputMessageTransformer） | 按角色 | false | true | 计算 | **否** |
| 6 | 世界书 | `PromptInjectionTransformer` | WORLD_INFO | false | true | `injectDepth` | 否（prompt 内容；默认脚本 + promptOnly 均生效，D2） |
| 7 | 编辑 | `ChatService.editMessage` / `updateMessageReasoning` | 按角色 | false | false | null | 仅 `runOnEdit` |

顺序与位置：

- 输入链：`builtin.placeholder`、`builtin.tavern_macro` 之后，`builtin.workspace_reminder` 之前注册 `builtin.tavern_regex_prompt`（`TransformerChainRegistry.kt:134-158`）。理由：正则替换里可能出现宏，先让占位符/宏展开；同时必须在 finalizer 之前。
- 输出链：保持 `builtin.regex_output` 在 `CORE` 段、`think_tag` 与 `base64_image` 之后（`TransformerChainRegistry.kt:117-123`）。
- 世界书：`PromptInjectionTransformer` 中在 `limitByTokenBudget` **之前**对 `entry.content` 应用正则，保证预算估算基于最终文本（`PromptInjectionTransformer.kt:122-155`）。
- 渲染深度：`ChatList.kt:859-909` 已按 `pathNodes()` 迭代，新增 `depth` 参数传入 `ChatMessage` → `MessagePartsBlock` → `messageMarkdownText` / `ChatMessageReasoning`；depth 在「非 SYSTEM、非压缩检查点」消息上计算，避免检查点插队造成偏移。

---

## 六、分阶段实施

### P0 兼容层 + 测试（小-中）

产出：`data/ai/regex/` 五个文件、诊断扩展、纯函数测试。

验收：

- flags 表驱动测试（g/i/m/s/u、非法 flag、无 slash 形式）。
- 替换串表驱动测试（`{{match}}`、`$0/$1/$<name>/${name}`、越界、缺名组、反斜杠、`${i + 4}` 模板串不炸）。
- 条件判定测试（三种目的地、depth、runOnEdit、placement 空）。
- 编译失败与单条失败隔离测试。

### P1 模型迁移 + 现有挂点替换（中）

产出：模型字段、`SettingsJsonMigrator` 迁移、`AssistantPromptPage` 编辑器扩展、4 个旧挂点切到新 runner。

验收：

- 黄金等价：旧 `visualOnly=false` ASSISTANT 规则、旧 USER 规则在样例文本上的输出与旧实现一致。
- 仅显示规则仍只影响渲染、不落库。
- 空内容守卫仍在（非视觉写回不允许把整条消息变空）。
- 备份导出/导入、ST 卡导入（旧字段）不丢规则。

### P2 promptOnly / depth / runOnEdit / 世界书（中-大）

产出：新输入转换器、depth 贯通、编辑重跑、WORLD_INFO 应用、诊断补充。

验收：

- `promptOnly` 规则只出现在请求消息里，会话 JSON 前后一致（用 PromptInspector / 单测断言）。
- depth 窗口在显示与请求两侧一致；0 = 最新。
- `runOnEdit` 关闭时编辑不重跑，开启时只重跑该条。
- 世界书规则在预算裁剪前生效；默认脚本与 promptOnly 均跑通（D2 放宽），并有与 ST 行为差异的注释。

### P3 导入与预设内嵌（中）

产出：

- `AssistantImporter` 解析角色卡 `data.extensions.regex_scripts`。
- `parseSillyTavernPreset` 增加 `extensions.regex_scripts`（以及可选的 `extensions.SPreset.RegexBinding.regexes`），存到 `PromptPreset.regexScripts`；运行时按「预设 → 助手」合并（ST 顺序是 GLOBAL → PRESET → SCOPED，本仓无 global 层）。
- ST JSON 往返序列化；导入去重键 = `name + findRegex + replaceString + placement`。

验收：

- 真实 ST 卡/预设样本导入后规则可见、可运行、二次导入不重复。
- 预设规则与助手规则合并顺序有断言；`enabled=false` 与非法规则不阻断导入。
- 本轮不复制 MineChat 的 `raw_json` 存储方案，直接落结构化字段。

### P3.1 独立正则 JSON 导入 / 导出（独立批次，2026-12-07 确认）

- 入口位于助手提示词页「消息正则」区域：导入 JSON、导出全部 JSON；展开的单条规则提供导出 JSON。沿用原生 Material 3 与系统文件选择器，不新增管理页。
- 导入支持 ST 裸单条对象与裸数组，复用 `RegexScriptJson` 字段映射；不把角色卡、预设或 RikkaHub 备份外壳误作脚本。输入仅本地解析，不执行脚本；文件读取限 4 MiB，IO/解析在后台。
- 导入追加到当前助手自己的规则，不展开预设继承层；沿用 `name + findRegex + replaceString + placement` 去重键。既有列表（含已有重复项）保持原样与顺序，输入内及与既有规则重复的项跳过；不同脚本发生 ID 冲突时为新增项重新生成 ID，保证编辑器稳定身份。
- 格式错误或全部条目无效时不写设置；混合数组可导入有效项并报告跳过数。未知 placement、仅 slash 等兼容性警告有可见反馈；坏正则语法保留给现有编辑器诊断，不在导入时运行正则。
- VM 在设置原子变换中基于最新助手规则合并，持久化成功后才报告新增/跳过数；不使用组合期整对象快照写回。
- 单条导出为 ST 裸对象，全部导出为按当前顺序排列的裸数组，均复用 `RegexScriptJson.serialize`，不套备份外壳。导出读取本地编辑草稿（含去抖窗口未落库内容），系统保存对话框期间固定导出快照；取消不写，失败可见。

验收：单条/数组/BOM、字段往返、无效根与混合数组、重复导入、ID 冲突与既有顺序、去抖窗口草稿导出单测；相关正则回归、原生 Compose 草稿导出设备验收与 IME 审计。此批不改变正则运行时语义，不新增全局脚本组或批量勾选。

2026-12-07 本批验证记录：
- `:app:testDebugUnitTest` 全量 `BUILD SUCCESSFUL`：4573 tests、0 failures、2 skipped；新增独立文件与草稿快照测试已包含在内。
- `audit_ime_trap.py` 通过（A/A′ 均为 0）；审计自测 15 项通过。
- 隔离包下 `compileDebugAndroidTestKotlin` 与 APK 打包通过。初次 PJX110 / Android 15 跨包 connected 任务虽返回成功，XML 为 0 tests，直接运行报 `Unable to find instrumentation info`；此结果不算通过。随后复用仓内已验证的同包隔离宿主方案（见 [native-16kb 验收](../verification/native-16kb-alignment.md)、[既有 IME 宿主构建脚本](../../../scripts/verification/build_ime_anchor_host.py)，对应提交 `f7ab8cd9a5` / `2957e52852`），不再把它当作不可解决的设备限制。
- 使用 [正则 JSON 同包宿主构建脚本](../../../scripts/verification/build_regex_json_host.py)，只在 `build/regex-json-host/` 生成临时源码、清单和 Gradle init，把原测试与 AndroidJUnitRunner 编入 `app.androidrik.rikkahub.nativeverification.debug` 同一个 APK，保留真实 Application。安装前同时核对 output metadata、APK 包名与 instrumentation target，仅以 `install -r -t` 覆盖隔离包；日常应用数据与通用 manifest 未改。真机执行 `RegexJsonExportDeviceTest`：**OK (2 tests)，6.452s，INSTRUMENTATION_CODE=-1**；展开卡片未落库草稿导出、折叠/重开后草稿导出均通过。该证据只覆盖真实 Compose 卡片/草稿回调，不替代系统 SAF 文件选择器完整导入/保存/取消的端到端验收。
- 复现：先 `python -B scripts/verification/build_regex_json_host.py`，核对隔离包身份后安装 arm64 APK，再运行 `adb shell am instrument -w -r -e class app.androidrik.rikkahub.ui.pages.assistant.detail.RegexJsonExportDeviceTest app.androidrik.rikkahub.nativeverification.debug/androidx.test.runner.AndroidJUnitRunner`；以非零测试数及 JUnit 完成结果验收，不能只看 shell 退出码。完成后无 init script 构建普通 Debug，避免误分发同包验收 APK。
- 系统回收页面/进程后，待处理文件快照不做跨进程恢复；返回选择结果若操作状态已失效会明确提示重试，不报告成功。导出文件可能已由系统选择器创建，需重试保存；不把大 JSON 放进 saved-state Bundle。

### P4 可选 / 挂账（小-中）

- 全局脚本组（Room `regex_groups` + 管理页）。
- 变长 lookbehind 模拟器（历史 `5fdb74bc0` 已有实现可参考）。
- slash 执行点（等本仓出现 slash 面再做）。
- 每条规则「测试输入 → 输出」预览面板。

---

## 七、契约红线

1. **默认脚本只在发送/生成时落库一次，显示与 prompt-only 永不写回历史**；不得让 promptOnly 结果进入会话 JSON。
2. **单条脚本失败不影响其他脚本，也不抛到生成链**；坏 flags、坏组引用、编译失败都按「该条不生效」处理并留诊断。
3. **替换展开不得抛异常**：缺名组、越界组、`${...}` 模板串一律按 ST 空串语义；反斜杠只认 `\$` 与 `\\`。
4. **正则只处理 Text / Reasoning Part**：不得像 MineChat 的早跑那样把消息压成单个 Text，丢失图片/工具/文档 Part。
5. **顺序稳定**：规则按列表顺序执行；跨层按「预设 → 助手」；输入链注册位置与输出链 CORE 段顺序不得变化（用顺序断言测试，不用快照）。
6. **世界书正则在预算裁剪前应用**，预算按最终文本估算。
7. **depth 只在非 SYSTEM 消息上计算**；压缩检查点、合成消息、工具消息不参与 depth。
8. **迁移期行为等价**：存量 `visualOnly=false` 规则迁移后 `replaceAll=true`；`visualOnly=true` 只映射 `markdownOnly`，不得变成 prompt-only 或默认脚本。
9. **保留空内容守卫**：assistant 非视觉写回若把非空消息整体替换为空白，回退原文。
10. **UI 遵守 TextField 宿主规则**：多字段编辑不得内联在 Lazy item；用独立页或 `Column + verticalScroll + imePadding` 的 sheet，提交走 `rememberPersistedTextFieldState`。

---

## 八、测试与验收清单

单元（JVM）：

- `TavernRegexFlagsTest`：flags、无 slash、非法 flag、`u` 重写。
- `TavernRegexReplacementTest`：ST 替换语义全表 + 历史三坑回归（`${i + 4}`、缺名组、反斜杠）。
- `TavernRegexRunnerTest`：目的地三态、depth、runOnEdit、placement、单条失败隔离。
- `AssistantRegexMigrationTest`：旧字段 → 新字段映射；幂等。
- `RegexPromptTransformerTest`：promptOnly 只改请求副本、不落库。
- `WorldInfoRegexTest`：预算前应用、depth 取 `injectDepth`、默认脚本与 promptOnly 均生效。
- `SillyTavernCardRegexImportTest` / `SillyTavernPresetRegexImportTest`：真实样本、去重、坏规则不阻断。
- 黄金等价：旧规则输出快照（按文本比较，不按规则对象快照）。

设备（androidTest / 真机）：

- Android ICU 与桌面 JVM 差异：变长 lookbehind、`\p{...}`、`\u{...}`；必须「诊断 + 降级/拒绝」，不能崩溃。
- 长消息（>100KB）流式期间正则的耗时与内存；编译缓存命中。
- 编辑器中文 IME 输入、光标、键盘弹出；`python scripts/audit_ime_trap.py` 通过。
- 真机导入 ST 卡后规则列表、开关、拖拽顺序、显示/提示词旁路逐项验证。

检查命令：

```bash
./gradlew :app:testDebugUnitTest
python scripts/audit_ime_trap.py
python -B scripts/test_audit_ime_trap.py
```

---

## 九、风险与未决

- **行为变化面**：新 ST 规则的 `g` 默认、反斜杠、未知组与旧 Java 替换不同；有来源的旧规则通过 `replaceAll=true` 与 `legacyJavaReplacement=true` 保留原行为，不交给 ST 展开器猜测兼容。
- **跨工具步重复应用**：当前 `RegexOutputTransformer` 在每个工具步对整条消息重跑；本计划 P1 保持该时序以免行为漂移，P2 再评估「一次写回」。若做一次写回，属于独立功能提交，必须用顺序断言测试（AGENTS 第 2 条）。
- **Android ICU vs 桌面 JVM**：单元测试通过不代表真机通过；所有新语法必须有设备用例或显式诊断。
- **宏可用性**：显示路径没有请求级 `vars`；动态宏只在请求/生成路径生效，显示只做静态占位符。需要在 UI 与文档中说明。
- **世界书语义**：ST 的默认脚本在世界书调用里会被过滤；本仓已决定放宽（D2）。这是与 ST 的显式差异，必须在设计文档与发布说明中标注，并用测试锁定，避免被后续「对齐 ST」误改回去。
- **群聊 / 子代理**：`TransformerContext.assistant` 是当前发言助手；群聊多助手脚本的归属需要单独拍板，本期按「当前助手」执行，不改群聊装配。
- **性能**：规则数无上限时，长文本 × 多规则可能拖慢流式；先加编译缓存与单条失败隔离，必要时在 P4 加规则数/单条文本长度护栏。

## 十、候选（暂缓，未实施）：ST 卡内 HTML 正则自动转换

2026-12-10 决定：暂缓实现，仅保留方案记录。触发场景是真实卡 `直播界面`：替换串为 ` ```html ` 完整文档，脚本依赖酒馆助手桥 `getChatMessages/getCurrentMessageId` 与 jQuery `$`，本仓 WebView 没有这些环境，预览停在“正在加载…”。

结论：只做**有边界的自动转换**，不做任意 ST JS 的通用转译。

- **可转换家族**：替换串以 ` ```html ` 或 HTML 文档开头，脚本只引用 `getChatMessages` / `getCurrentMessageId`，数据靠“回读当前消息”获得；允许极简 `$`（仅 `$(fn)` 等入口形态）。
- **转换方式（导入时一次性）**：检测到上述符号后，保持原 HTML/CSS/JS 不变，在文档最前面注入 polyfill（`getChatMessages` 返回含当前匹配原文的消息、`getCurrentMessageId` 返回 0、极简 `$`），并把匹配原文以 base64 放进页面；卡内脚本自行解析 `[画面描述|…]`、`[弹幕|…]`。
- **需要的新引擎能力**：替换串宏增加 `{{match_base64}}`（避免引号与 `</script>` 转义问题）；ST 宏替换设置不变。
- **拒绝转换的条件**：出现 `eventOn`、变量系统、网络请求、依赖 ST 主题/布局变量，或任何未列入白名单的全局；此时保留原规则并给导入诊断，不静默改写。
- **明确不做**：渲染层统一注入（代码块预览拿不到消息上下文，需要把规则/消息接进 `HighlightCodeBlock`，架构改动大于导入时转换）；不改写用户 JS 逻辑。
- **风险**：伪转换后卡仍可能失败（JS 仍属任意代码）；白名单只能降低概率，不能保证；需要在导入处同时给出“已转换/未转换”的可回退提示。

重新评估的入口：出现第二张同类真实卡，或用户明确要求把该 `直播界面` 卡跑起来。

**华灯参考边界（2026-12-10）**：本地 clone `rikkahub-sillytavern-android` 的 `CardHostShim`/`CardHostBridge` 证明「不转译卡代码、只重建宿主 API」可行——垫片在卡片内容前注入 `eventOn / window.generate / setChatMessages / getChatMessages / setChatMessage / Mvu / getVariables / toastr`，消息上下文由 Kotlin 侧提供，异步结果走 JS→Kotlin 单向 + 轮询（`ok:\0body` / `err:\0msg`），页面随带 jQuery 与 toastr，桥对象命名避让高度上报（`rikkaHostGen`）。对本候选的约束：只借这个接口形状，不复制代码（AGPL）；`setChatMessages`/`generate`/`Mvu`/变量写入属于会改状态或发起生成的能力，RikkaHub 预览 WebView 没有 Kotlin 桥，命中即判「不可转换」；`$` 不能只做 `$(fn)`，要么随页带 jQuery，要么把用法列入白名单；整条 WebView 消息区仍按 `docs/references/other projects/huadeng.md` 的结论不跟。
